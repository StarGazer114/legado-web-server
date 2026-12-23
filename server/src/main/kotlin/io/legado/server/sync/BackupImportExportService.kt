package io.legado.server.sync

import io.legado.app.constant.AppLog
import io.legado.app.data.entities.*
import io.legado.app.help.book.ContentProcessor
import io.legado.app.model.localBook.LocalBook
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonArray
import io.legado.server.cache.BookCacheService
import io.legado.server.config.ServerRuntime
import io.legado.server.data.appDb
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupImportSummary(
    val booksImported: Int = 0,
    val booksUpdated: Int = 0,
    val bookSourcesImported: Int = 0,
    val rssSourcesImported: Int = 0,
    val replaceRulesImported: Int = 0,
    val bookGroupsImported: Int = 0,
    val txtTocRulesImported: Int = 0,
    val readRecordsImported: Int = 0,
)

object BackupImportExportService {

    fun importBackupZip(
        zipFile: File,
        includeReadRecord: Boolean = ServerRuntime.externalWebDavConfig.autoSyncReadRecord,
    ): BackupImportSummary {
        return zipFile.inputStream().use { importBackupZip(it, includeReadRecord) }
    }

    fun importBackupZip(
        inputStream: InputStream,
        includeReadRecord: Boolean = ServerRuntime.externalWebDavConfig.autoSyncReadRecord,
    ): BackupImportSummary {
        var booksImported = 0
        var booksUpdated = 0
        var bookSourcesImported = 0
        var rssSourcesImported = 0
        var replaceRulesImported = 0
        var bookGroupsImported = 0
        var txtTocRulesImported = 0
        var readRecordsImported = 0

        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val fileName = entry.name.substringAfterLast('/')
                    val content = zis.readBytes().toString(Charsets.UTF_8)
                    when (fileName) {
                        "bookshelf.json" -> {
                            val list = GSON.fromJsonArray<Book>(content).getOrNull().orEmpty()
                            list.forEach { incoming ->
                                incoming.upType()
                                val existing = appDb.bookDao.getBook(incoming.bookUrl)
                                    ?: appDb.bookDao.getBook(incoming.name, incoming.author)
                                if (existing != null) {
                                    // Smart merge: keep whichever reading progress is further ahead / newer
                                    val incomingAhead = ProgressSyncCoordinator.isIncomingPreferred(
                                        currentIndex = existing.durChapterIndex,
                                        currentPos = existing.durChapterPos,
                                        currentTime = existing.durChapterTime,
                                        incomingIndex = incoming.durChapterIndex,
                                        incomingPos = incoming.durChapterPos,
                                        incomingTime = incoming.durChapterTime,
                                        allowRollbackIfNewer = false,
                                    )
                                    if (!incomingAhead) {
                                        incoming.durChapterIndex = existing.durChapterIndex
                                        incoming.durChapterPos = existing.durChapterPos
                                        incoming.durChapterTitle = existing.durChapterTitle
                                        incoming.durChapterTime = existing.durChapterTime
                                    }
                                    // Preserve valid server-extracted covers if incoming backup has Android local path
                                    if (!LocalBook.isReachableCoverPath(incoming.coverUrl)) {
                                        if (LocalBook.isReachableCoverPath(existing.coverUrl)) {
                                            incoming.coverUrl = existing.coverUrl
                                        } else {
                                            LocalBook.ensureLocalCover(incoming, autoDownload = false)
                                        }
                                    }
                                    if (!incoming.customCoverUrl.isNullOrBlank() &&
                                        !LocalBook.isReachableCoverPath(incoming.customCoverUrl)
                                    ) {
                                        incoming.customCoverUrl = existing.customCoverUrl
                                            ?.takeIf { LocalBook.isReachableCoverPath(it) }
                                    }
                                    if (existing.isLocal && !incoming.isLocal) {
                                        // keep both if one is local and one is online
                                        appDb.bookDao.upsert(incoming)
                                        BookCacheService.onBookAdded(incoming)
                                        booksImported++
                                    } else {
                                        if (existing.bookUrl == incoming.bookUrl) {
                                            incoming.syncTime = maxOf(existing.syncTime, incoming.syncTime)
                                            appDb.bookDao.upsert(incoming)
                                        } else {
                                            existing.durChapterIndex = incoming.durChapterIndex
                                            existing.durChapterPos = incoming.durChapterPos
                                            existing.durChapterTitle = incoming.durChapterTitle
                                            existing.durChapterTime = incoming.durChapterTime
                                            LocalBook.ensureLocalCover(existing, autoDownload = false)
                                            appDb.bookDao.upsert(existing)
                                        }
                                        booksUpdated++
                                    }
                                } else {
                                    LocalBook.ensureLocalCover(incoming, autoDownload = false)
                                    appDb.bookDao.upsert(incoming)
                                    BookCacheService.onBookAdded(incoming)
                                    booksImported++
                                }
                            }
                        }

                        "bookSource.json" -> {
                            val list = GSON.fromJsonArray<BookSource>(content).getOrNull().orEmpty()
                                .filter { it.bookSourceUrl.isNotBlank() && it.bookSourceName.isNotBlank() }
                            if (list.isNotEmpty()) {
                                appDb.bookSourceDao.insert(*list.toTypedArray())
                                bookSourcesImported = list.size
                            }
                        }

                        "rssSources.json" -> {
                            val list = GSON.fromJsonArray<RssSource>(content).getOrNull().orEmpty()
                                .filter { it.sourceUrl.isNotBlank() && it.sourceName.isNotBlank() }
                            if (list.isNotEmpty()) {
                                appDb.rssSourceDao.insert(*list.toTypedArray())
                                rssSourcesImported = list.size
                            }
                        }

                        "replaceRule.json" -> {
                            val list = GSON.fromJsonArray<ReplaceRule>(content).getOrNull().orEmpty()
                                .filter { it.pattern.isNotBlank() }
                            if (list.isNotEmpty()) {
                                appDb.replaceRuleDao.insert(*list.toTypedArray())
                                ContentProcessor.upReplaceRules()
                                replaceRulesImported = list.size
                            }
                        }

                        "bookGroup.json" -> {
                            val list = GSON.fromJsonArray<BookGroup>(content).getOrNull().orEmpty()
                            if (list.isNotEmpty()) {
                                appDb.bookGroupDao.insert(*list.toTypedArray())
                                bookGroupsImported = list.size
                            }
                        }

                        "txtTocRule.json" -> {
                            val list = GSON.fromJsonArray<TxtTocRule>(content).getOrNull().orEmpty()
                            if (list.isNotEmpty()) {
                                appDb.txtTocRuleDao.insert(*list.toTypedArray())
                                txtTocRulesImported = list.size
                            }
                        }

                        "readRecord.json" -> {
                            if (includeReadRecord) {
                                val list = GSON.fromJsonArray<ReadRecord>(content).getOrNull().orEmpty()
                                list.forEach { rec ->
                                    if (appDb.readRecordDao.mergeRecord(rec)) {
                                        readRecordsImported++
                                    }
                                }
                            }
                        }

                        "readRecordDetail.json" -> {
                            if (includeReadRecord) {
                                val list = GSON.fromJsonArray<ReadRecordDetail>(content).getOrNull().orEmpty()
                                list.forEach { detail ->
                                    appDb.readRecordDao.mergeDetail(detail)
                                }
                            }
                        }

                        "readRecordSession.json" -> {
                            if (includeReadRecord) {
                                val list = GSON.fromJsonArray<ReadRecordSession>(content).getOrNull().orEmpty()
                                list.forEach { session ->
                                    appDb.readRecordDao.mergeSession(session)
                                }
                            }
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val summary = BackupImportSummary(
            booksImported = booksImported,
            booksUpdated = booksUpdated,
            bookSourcesImported = bookSourcesImported,
            rssSourcesImported = rssSourcesImported,
            replaceRulesImported = replaceRulesImported,
            bookGroupsImported = bookGroupsImported,
            txtTocRulesImported = txtTocRulesImported,
            readRecordsImported = readRecordsImported,
        )
        AppLog.put("备份导入完成: $summary")
        return summary
    }

    fun exportBackupZipBytes(
        includeReadRecord: Boolean = ServerRuntime.externalWebDavConfig.autoSyncReadRecord,
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun addJson(name: String, data: List<Any>) {
                if (data.isEmpty()) return
                zos.putNextEntry(ZipEntry(name))
                zos.write(GSON.toJson(data).toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            addJson("bookshelf.json", appDb.bookDao.all)
            addJson("bookSource.json", appDb.bookSourceDao.all)
            addJson("rssSources.json", appDb.rssSourceDao.all)
            addJson("replaceRule.json", appDb.replaceRuleDao.all)
            addJson("bookGroup.json", appDb.bookGroupDao.all)
            addJson("txtTocRule.json", appDb.txtTocRuleDao.all)
            if (includeReadRecord) {
                addJson("readRecord.json", appDb.readRecordDao.all)
                addJson("readRecordDetail.json", appDb.readRecordDao.allDetail)
                addJson("readRecordSession.json", appDb.readRecordDao.allSession)
            }
        }
        return baos.toByteArray()
    }
}
