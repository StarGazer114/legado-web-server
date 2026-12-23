package io.legado.server.sync

import com.google.gson.JsonParser
import io.legado.app.constant.AppLog
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookProgress
import io.legado.app.lib.webdav.Authorization
import io.legado.app.lib.webdav.WebDav
import io.legado.app.lib.webdav.WebDavFile
import io.legado.app.utils.AlphanumComparator
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonObject
import io.legado.app.utils.isJson
import io.legado.server.config.ExternalWebDavConfig
import io.legado.server.config.ServerRuntime
import io.legado.server.data.appDb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SyncResult(
    val syncedBooks: Int = 0,
    val pushedBooks: Int = 0,
    val booksImported: Int = 0,
    val readRecordsImported: Int = 0,
    val importedBackupName: String? = null,
    val message: String = "ok",
)

object ProgressSyncCoordinator {

    private const val SETTINGS_KEY_EXT_WEBDAV = "external_webdav_config"
    private const val SETTINGS_KEY_ACTIVE_WEBDAV_SUBDIR = "builtin_webdav_active_subdir"
    private const val SETTINGS_KEY_LAST_AUTO_BACKUP_SIG = "external_webdav_last_auto_backup_sig"
    private const val SETTINGS_KEY_LAST_AUTO_BACKUP_NAME = "external_webdav_last_auto_backup_name"
    private const val SETTINGS_KEY_LAST_AUTO_BACKUP_TIME = "external_webdav_last_auto_backup_time"

    @Volatile
    var lastSyncTime: Long = 0L
        private set

    @Volatile
    var lastSyncMessage: String = "尚未同步"
        private set

    val lastAutoBackupName: String
        get() = runCatching { appDb.settingsDao.get(SETTINGS_KEY_LAST_AUTO_BACKUP_NAME) }.getOrNull().orEmpty()

    val lastAutoBackupTime: Long
        get() = runCatching { appDb.settingsDao.get(SETTINGS_KEY_LAST_AUTO_BACKUP_TIME)?.toLongOrNull() }.getOrNull() ?: 0L

    private val externalMutex = Mutex()
    private var periodicJob: Job? = null

    fun loadPersistedConfig() {
        appDb.settingsDao.get(SETTINGS_KEY_EXT_WEBDAV)?.let { json ->
            runCatching {
                val obj = JsonParser.parseString(json).asJsonObject
                val parsed = GSON.fromJsonObject<ExternalWebDavConfig>(json).getOrNull() ?: return@runCatching
                // Protect against Gson setting missing booleans to false on legacy persisted configs
                val safe = parsed.copy(
                    autoSyncBackup = if (obj.has("autoSyncBackup")) obj.get("autoSyncBackup").asBoolean else true,
                    autoSyncReadRecord = if (obj.has("autoSyncReadRecord")) obj.get("autoSyncReadRecord").asBoolean else true,
                )
                ServerRuntime.externalWebDavConfig = safe
            }
        }
    }

    fun getLastAutoBackupSig(): String? = appDb.settingsDao.get(SETTINGS_KEY_LAST_AUTO_BACKUP_SIG)

    fun recordAutoBackupImported(sig: String, fileName: String, nowMs: Long = System.currentTimeMillis()) {
        appDb.settingsDao.put(SETTINGS_KEY_LAST_AUTO_BACKUP_SIG, sig)
        appDb.settingsDao.put(SETTINGS_KEY_LAST_AUTO_BACKUP_NAME, fileName)
        appDb.settingsDao.put(SETTINGS_KEY_LAST_AUTO_BACKUP_TIME, nowMs.toString())
    }

    fun saveExternalConfig(cfg: ExternalWebDavConfig) {
        ServerRuntime.externalWebDavConfig = cfg
        appDb.settingsDao.put(SETTINGS_KEY_EXT_WEBDAV, GSON.toJson(cfg))
    }

    fun recordBuiltInSubDir(subDir: String) {
        val clean = subDir.trim().trim('/')
        appDb.settingsDao.put(SETTINGS_KEY_ACTIVE_WEBDAV_SUBDIR, clean)
    }

    /**
     * All directories under built-in WebDAV root where bookProgress/ lives
     * (handles both empty subdir `/dav/bookProgress/` and configured subdir like `/dav/legado/bookProgress/`).
     */
    fun resolveBuiltInProgressDirs(): List<File> {
        val root = ServerRuntime.paths.webDavRootDir
        val dirs = LinkedHashSet<File>()
        val activeSub = appDb.settingsDao.get(SETTINGS_KEY_ACTIVE_WEBDAV_SUBDIR)
        if (activeSub != null) {
            val base = if (activeSub.isEmpty()) root else File(root, activeSub)
            dirs.add(File(base, "bookProgress"))
        }
        val defaultSub = ServerRuntime.config.webDavDefaultDir.trim().trim('/')
        if (defaultSub.isNotEmpty()) {
            dirs.add(File(File(root, defaultSub), "bookProgress"))
        }
        dirs.add(File(root, "bookProgress"))
        // Also scan any existing first-level subdir containing bookProgress/
        root.listFiles()?.filter { it.isDirectory && File(it, "bookProgress").isDirectory }?.forEach {
            dirs.add(File(it, "bookProgress"))
        }
        return dirs.toList()
    }

    fun isIncomingPreferred(
        currentIndex: Int,
        currentPos: Int,
        currentTime: Long,
        incomingIndex: Int,
        incomingPos: Int,
        incomingTime: Long,
        allowRollbackIfNewer: Boolean,
    ): Boolean {
        if (incomingIndex > currentIndex) return true
        if (incomingIndex == currentIndex && incomingPos > currentPos) return true
        if (allowRollbackIfNewer && incomingTime > currentTime &&
            (incomingIndex != currentIndex || incomingPos != currentPos)
        ) {
            return true
        }
        return false
    }

    /**
     * Called when Web UI saves reading progress (POST /saveBookProgress or POST /saveBook).
     * 1. Writes JSON immediately into built-in WebDAV `/dav/.../bookProgress/` with fresh mtime.
     * 2. If External WebDAV is configured, pushes progress to external WebDAV.
     */
    suspend fun onWebProgressSaved(book: Book, progress: BookProgress) {
        val now = System.currentTimeMillis()
        if (ServerRuntime.config.webDavServerEnabled) {
            writeProgressToBuiltInWebDav(progress, now)
        }
        val ext = ServerRuntime.externalWebDavConfig
        if (ext.isConfigured && ext.syncBookProgress) {
            runCatching {
                ExternalWebDavSyncService.uploadBookProgress(ext, progress)
                book.syncTime = System.currentTimeMillis()
                appDb.bookDao.update(book)
            }.onFailure {
                AppLog.put("推送进度到外部 WebDAV 失败: ${it.message}", it)
            }
        }
        lastSyncTime = now
        lastSyncMessage = "已同步《${progress.name}》第 ${progress.durChapterIndex + 1} 章"
    }

    fun writeProgressToBuiltInWebDav(progress: BookProgress, timestampMs: Long = System.currentTimeMillis()) {
        val json = GSON.toJson(progress)
        val rawName = ProgressFileNaming.rawFileName(progress.name, progress.author)
        val targets = resolveBuiltInProgressDirs()
        targets.forEach { dir ->
            dir.mkdirs()
            val file = File(dir, rawName)
            file.writeText(json, Charsets.UTF_8)
            file.setLastModified(timestampMs)
        }
    }

    /**
     * Called in real time when Android App sends PUT /dav/.../bookProgress/{file}.json.
     */
    fun onBuiltInWebDavProgressUploaded(rawJson: String, fileLastModified: Long): Boolean {
        if (!rawJson.isJson()) return false
        val progress = GSON.fromJsonObject<BookProgress>(rawJson).getOrNull() ?: return false
        val books = appDb.bookDao.getBooksByNameAndAuthor(progress.name, progress.author)
        if (books.isEmpty()) return false
        var updatedAny = false
        for (book in books) {
            val allowRollback = ServerRuntime.externalWebDavConfig.syncBookProgressPlus
            val shouldUpdate = isIncomingPreferred(
                currentIndex = book.durChapterIndex,
                currentPos = book.durChapterPos,
                currentTime = book.durChapterTime,
                incomingIndex = progress.durChapterIndex,
                incomingPos = progress.durChapterPos,
                incomingTime = progress.durChapterTime,
                allowRollbackIfNewer = allowRollback,
            )
            if (shouldUpdate) {
                book.durChapterIndex = progress.durChapterIndex
                book.durChapterPos = progress.durChapterPos
                book.durChapterTitle = progress.durChapterTitle ?: book.durChapterTitle
                book.durChapterTime = maxOf(progress.durChapterTime, fileLastModified)
                book.syncTime = System.currentTimeMillis()
                appDb.bookDao.update(book)
                updatedAny = true
            }
        }
        if (updatedAny) {
            lastSyncTime = System.currentTimeMillis()
            lastSyncMessage = "收到 App 进度《${progress.name}》第 ${progress.durChapterIndex + 1} 章"
            // Propagate to external WebDAV if also enabled
            val ext = ServerRuntime.externalWebDavConfig
            if (ext.isConfigured && ext.syncBookProgress) {
                CoroutineScope(Dispatchers.IO).launch {
                    runCatching { ExternalWebDavSyncService.uploadBookProgress(ext, progress) }
                }
            }
        }
        return updatedAny
    }

    /**
     * Pull latest progress from both built-in WebDAV directory AND external WebDAV (if configured).
     */
    suspend fun pullAllProgress(force: Boolean = false): SyncResult = externalMutex.withLock {
        var synced = 0
        // 1. Scan built-in WebDAV progress files
        if (ServerRuntime.config.webDavServerEnabled) {
            resolveBuiltInProgressDirs().forEach { dir ->
                dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }?.forEach { file ->
                    runCatching {
                        if (onBuiltInWebDavProgressUploaded(file.readText(Charsets.UTF_8), file.lastModified())) {
                            synced++
                        }
                    }
                }
            }
        }
        // 2. Pull from external WebDAV if configured
        var booksImported = 0
        var readRecordsImported = 0
        var importedBackupName: String? = null
        val ext = ServerRuntime.externalWebDavConfig
        if (ext.isConfigured) {
            if (ext.autoSyncBackup) {
                runCatching {
                    ExternalWebDavSyncService.syncLatestBackupIfNeeded(ext, force = force)
                }.onFailure {
                    AppLog.put("自动监测外部 WebDAV 备份包失败: ${it.message}", it)
                }.getOrNull()?.let { (backupName, summary) ->
                    importedBackupName = backupName
                    booksImported = summary.booksImported
                    readRecordsImported = summary.readRecordsImported
                }
            }
            if (ext.syncBookProgress || force) {
                val extSynced = ExternalWebDavSyncService.downloadAllBookProgress(ext, force = force)
                synced += extSynced
            }
        }
        lastSyncTime = System.currentTimeMillis()
        lastSyncMessage = buildString {
            if (importedBackupName != null) {
                append("已合并最新备份「$importedBackupName」")
                if (booksImported > 0) append("（新增 $booksImported 本书")
                else append("（书架已最新")
                if (readRecordsImported > 0) append("，阅读记录 $readRecordsImported 条")
                append("）· ")
            }
            append("进度更新 $synced 本")
        }
        SyncResult(
            syncedBooks = synced,
            booksImported = booksImported,
            readRecordsImported = readRecordsImported,
            importedBackupName = importedBackupName,
            message = lastSyncMessage,
        )
    }

    /**
     * Push all bookshelf books' progress to built-in WebDAV & external WebDAV (if configured).
     */
    suspend fun pushAllProgress(): SyncResult = externalMutex.withLock {
        val books = appDb.bookDao.all
        val now = System.currentTimeMillis()
        var pushed = 0
        val ext = ServerRuntime.externalWebDavConfig
        for (book in books) {
            val progress = BookProgress(book)
            if (ServerRuntime.config.webDavServerEnabled) {
                writeProgressToBuiltInWebDav(progress, now)
            }
            if (ext.isConfigured) {
                runCatching {
                    ExternalWebDavSyncService.uploadBookProgress(ext, progress)
                    book.syncTime = System.currentTimeMillis()
                    appDb.bookDao.update(book)
                }
            }
            pushed++
        }
        lastSyncTime = now
        lastSyncMessage = "已推送 $pushed 本书的阅读进度"
        SyncResult(pushedBooks = pushed, message = lastSyncMessage)
    }

    fun startPeriodicExternalSync(scope: CoroutineScope) {
        periodicJob?.cancel()
        periodicJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val intervalSec = ServerRuntime.externalWebDavConfig.syncIntervalSeconds.coerceAtLeast(30)
                delay(intervalSec * 1000L)
                val ext = ServerRuntime.externalWebDavConfig
                if (ext.isConfigured && (ext.syncBookProgress || ext.autoSyncBackup)) {
                    runCatching { pullAllProgress(force = false) }
                        .onFailure { AppLog.putDebug("定时外部 WebDAV 同步失败: ${it.message}", it) }
                }
            }
        }
    }
}

object ExternalWebDavSyncService {
    private const val DEFAULT_WEBDAV_URL = "https://dav.jianguoyun.com/dav/"

    fun buildRootUrl(cfg: ExternalWebDavConfig): String {
        var url = cfg.url.trim().ifEmpty { DEFAULT_WEBDAV_URL }
        if (!url.endsWith("/")) url += "/"
        val dir = cfg.dir.trim().trim('/')
        if (dir.isNotEmpty()) url += "$dir/"
        return url
    }

    private fun auth(cfg: ExternalWebDavConfig) = Authorization(cfg.account.trim(), cfg.password)

    suspend fun testConnection(cfg: ExternalWebDavConfig): Pair<Boolean, String> {
        if (cfg.account.isBlank() || cfg.password.isBlank()) {
            return false to "账号或密码为空"
        }
        val root = buildRootUrl(cfg)
        val a = auth(cfg)
        return runCatching {
            val ok = WebDav(root, a).check()
            if (!ok) return false to "WebDAV 鉴权失败（请检查账号密码或应用密码）"
            WebDav(root, a).makeAsDir()
            WebDav("${root}bookProgress/", a).makeAsDir()
            WebDav("${root}books/", a).makeAsDir()
            true to "WebDAV 连接成功: $root"
        }.getOrElse { false to (it.message ?: "连接失败") }
    }

    suspend fun uploadBookProgress(cfg: ExternalWebDavConfig, progress: BookProgress) {
        val root = buildRootUrl(cfg)
        val a = auth(cfg)
        val url = "${root}bookProgress/${ProgressFileNaming.urlEncodedFileName(progress.name, progress.author)}"
        val json = GSON.toJson(progress)
        WebDav(url, a).upload(json.toByteArray(Charsets.UTF_8), "application/json")
    }

    suspend fun downloadAllBookProgress(cfg: ExternalWebDavConfig, force: Boolean = false): Int {
        val root = buildRootUrl(cfg)
        val a = auth(cfg)
        val progressDirUrl = "${root}bookProgress/"
        val files = runCatching { WebDav(progressDirUrl, a).listFiles() }.getOrElse { return 0 }
        val fileMap = HashMap<String, WebDavFile>()
        files.forEach { f ->
            fileMap[f.displayName] = f
            fileMap[f.urlName.substringAfterLast('/')] = f
        }
        var updatedCount = 0
        for (book in appDb.bookDao.all) {
            val rawName = ProgressFileNaming.rawFileName(book.name, book.author)
            val encName = ProgressFileNaming.urlEncodedFileName(book.name, book.author)
            val remoteFile = fileMap[rawName] ?: fileMap[encName] ?: continue
            if (!force && remoteFile.lastModify > 0 && remoteFile.lastModify <= book.syncTime) continue
            val bytes = runCatching {
                WebDav("${progressDirUrl}$encName", a).download()
            }.getOrNull() ?: continue
            val json = String(bytes, Charsets.UTF_8)
            if (!json.isJson()) continue
            val progress = GSON.fromJsonObject<BookProgress>(json).getOrNull() ?: continue
            val shouldUpdate = ProgressSyncCoordinator.isIncomingPreferred(
                currentIndex = book.durChapterIndex,
                currentPos = book.durChapterPos,
                currentTime = book.durChapterTime,
                incomingIndex = progress.durChapterIndex,
                incomingPos = progress.durChapterPos,
                incomingTime = progress.durChapterTime,
                allowRollbackIfNewer = cfg.syncBookProgressPlus || force,
            )
            if (shouldUpdate) {
                book.durChapterIndex = progress.durChapterIndex
                book.durChapterPos = progress.durChapterPos
                book.durChapterTitle = progress.durChapterTitle ?: book.durChapterTitle
                book.durChapterTime = progress.durChapterTime
                book.syncTime = System.currentTimeMillis()
                appDb.bookDao.update(book)
                if (ServerRuntime.config.webDavServerEnabled) {
                    ProgressSyncCoordinator.writeProgressToBuiltInWebDav(progress, book.syncTime)
                }
                updatedCount++
            }
        }
        return updatedCount
    }

    suspend fun listBackups(cfg: ExternalWebDavConfig): List<String> {
        val root = buildRootUrl(cfg)
        val a = auth(cfg)
        return WebDav(root, a).listFiles()
            .sortedWith { o1, o2 -> AlphanumComparator.compare(o1.displayName, o2.displayName) }
            .reversed()
            .map { it.displayName }
            .filter { it.startsWith("backup") && it.endsWith(".zip", ignoreCase = true) }
    }

    /**
     * Checks external WebDAV for any backup*.zip newer than the last auto-imported snapshot
     * (excluding server-uploaded `*-server.zip` files) and merges bookshelf + optional read records.
     */
    suspend fun syncLatestBackupIfNeeded(
        cfg: ExternalWebDavConfig,
        force: Boolean = false,
    ): Pair<String, BackupImportSummary>? {
        if (!cfg.isConfigured || !cfg.autoSyncBackup) return null
        val root = buildRootUrl(cfg)
        val a = auth(cfg)
        val files = WebDav(root, a).listFiles()
            .filter { f ->
                val name = f.displayName
                name.startsWith("backup", ignoreCase = true) &&
                    name.endsWith(".zip", ignoreCase = true) &&
                    !name.endsWith("-server.zip", ignoreCase = true)
            }
        if (files.isEmpty()) return null

        val latest = files.maxWithOrNull(
            compareBy<WebDavFile> { it.lastModify }
                .thenComparator { o1, o2 -> AlphanumComparator.compare(o1.displayName, o2.displayName) }
        ) ?: return null

        val sig = "${latest.displayName}|${latest.lastModify}|${latest.size}"
        val lastSig = ProgressSyncCoordinator.getLastAutoBackupSig()
        val needsReadRecordBootstrap = cfg.autoSyncReadRecord && appDb.readRecordDao.all.isEmpty()
        if (sig == lastSig && !needsReadRecordBootstrap) {
            return null
        }

        AppLog.put("检测到外部 WebDAV 新备份包，开始自动合并: ${latest.displayName} (force=$force)")
        val bytes = WebDav("$root${latest.displayName}", a).download()
        val summary = BackupImportExportService.importBackupZip(
            bytes.inputStream(),
            includeReadRecord = cfg.autoSyncReadRecord,
        )
        ProgressSyncCoordinator.recordAutoBackupImported(sig, latest.displayName)
        return latest.displayName to summary
    }

    suspend fun restoreBackup(cfg: ExternalWebDavConfig, fileName: String): BackupImportSummary {
        val root = buildRootUrl(cfg)
        val a = auth(cfg)
        val bytes = WebDav("$root$fileName", a).download()
        return BackupImportExportService.importBackupZip(
            bytes.inputStream(),
            includeReadRecord = cfg.autoSyncReadRecord,
        )
    }

    suspend fun uploadBackup(cfg: ExternalWebDavConfig): String {
        val root = buildRootUrl(cfg)
        val a = auth(cfg)
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val fileName = "backup$date-server.zip"
        val bytes = BackupImportExportService.exportBackupZipBytes(
            includeReadRecord = cfg.autoSyncReadRecord,
        )
        WebDav("$root$fileName", a).upload(bytes, "application/zip")
        return fileName
    }
}
