package io.legado.server.web

import com.google.gson.JsonParser
import io.ktor.http.*
import io.ktor.http.content.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.utils.io.readAvailable
import io.legado.app.api.ReturnData
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonObject
import io.legado.server.auth.AuthManager
import io.legado.server.cache.BookCacheService
import io.legado.server.config.ExternalWebDavConfig
import io.legado.server.config.ServerRuntime
import io.legado.server.data.appDb
import io.legado.server.explore.ExploreBookInfoRequest
import io.legado.server.explore.ExploreService
import io.legado.server.sync.BackupImportExportService
import io.legado.server.sync.ExternalWebDavSyncService
import io.legado.server.sync.HomeDashboardPrefs
import io.legado.server.sync.ProgressSyncCoordinator
import io.legado.server.sync.ReadingStatsService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LoginRequest(val username: String = "", val password: String = "")

data class ChangePasswordRequest(
    val currentPassword: String = "",
    val newPassword: String = "",
    val newUsername: String? = null,
)

data class ReadingHeartbeatRequest(
    val bookUrl: String? = null,
    val durationMs: Long = 0L,
)

data class ReadingGoalRequest(val minutes: Int = 30)

data class ExploreBooksRequest(
    val sourceUrl: String = "",
    val exploreUrl: String = "",
    val page: Int = 1,
)

data class ExploreSearchSourceRequest(
    val sourceUrl: String = "",
    val keyword: String = "",
    val page: Int = 1,
)

data class ExploreActionRequest(
    val sourceUrl: String = "",
    val title: String = "",
    val action: String? = null,
    val values: Map<String, String> = emptyMap(),
)

data class ExploreSourceTargetRequest(
    val sourceUrl: String = "",
)

data class BookCacheTargetRequest(
    val bookUrl: String? = null,
)

data class FontInfo(
    val name: String,
    val fileName: String,
    val url: String,
    val format: String,
)

fun Route.serverApiRoutes(authManager: AuthManager) {
    // Public health & auth status/login routes
    get("/api/server/health") {
        call.respond(
            ReturnData().setData(
                mapOf(
                    "status" to "ok",
                    "books" to appDb.bookDao.all.size,
                    "bookSources" to appDb.bookSourceDao.all.size,
                    "webDavEnabled" to ServerRuntime.config.webDavServerEnabled,
                )
            )
        )
    }

    get("/api/server/auth/status") {
        call.respond(
            ReturnData().setData(
                mapOf(
                    "authEnabled" to authManager.isEnabled,
                    "authenticated" to authManager.isCallAuthenticated(call),
                    "username" to if (authManager.isCallAuthenticated(call)) authManager.activeUsername else "",
                    "hasCustomPassword" to authManager.hasCustomPassword,
                )
            )
        )
    }

    post("/api/server/auth/login") {
        val text = call.receiveText()
        val req = GSON.fromJsonObject<LoginRequest>(text).getOrNull()
        if (req == null || !authManager.verifyCredentials(req.username, req.password)) {
            call.respond(HttpStatusCode.Unauthorized, ReturnData().setErrorMsg("用户名或密码错误"))
            return@post
        }
        val token = authManager.issueToken(req.username)
        call.response.cookies.append(
            Cookie(
                name = AuthManager.SESSION_COOKIE_NAME,
                value = token,
                httpOnly = true,
                path = "/",
                maxAge = 30 * 24 * 3600,
                extensions = mapOf("SameSite" to "Lax"),
            )
        )
        call.respond(ReturnData().setData(mapOf("token" to token, "username" to req.username)))
    }

    post("/api/server/auth/logout") {
        call.response.cookies.append(
            Cookie(
                name = AuthManager.SESSION_COOKIE_NAME,
                value = "",
                httpOnly = true,
                path = "/",
                maxAge = 0,
            )
        )
        call.respond(ReturnData().setData(true))
    }

    // Custom fonts in /data/fonts/
    get("/api/server/fonts") {
        val fonts = ServerRuntime.paths.fontsDir.listFiles()
            ?.filter {
                it.isFile && it.extension.lowercase() in setOf("woff2", "woff", "ttf", "otf")
            }
            ?.sortedBy { it.name }
            ?.map { f ->
                val fmt = when (f.extension.lowercase()) {
                    "woff2" -> "woff2"
                    "woff" -> "woff"
                    "otf" -> "opentype"
                    else -> "truetype"
                }
                FontInfo(
                    name = f.nameWithoutExtension,
                    fileName = f.name,
                    url = "/fonts/${f.name.encodeURLPathPart()}",
                    format = fmt,
                )
            }
            .orEmpty()
        call.respond(ReturnData().setData(fonts))
    }

    get("/fonts/{fileName}") {
        val name = call.parameters["fileName"] ?: return@get call.respond(HttpStatusCode.NotFound)
        val root = ServerRuntime.paths.fontsDir.canonicalFile
        val file = File(root, name).canonicalFile
        if (!file.path.startsWith(root.path) || !file.isFile) {
            return@get call.respond(HttpStatusCode.NotFound)
        }
        val ct = when (file.extension.lowercase()) {
            "woff2" -> ContentType("font", "woff2")
            "woff" -> ContentType("font", "woff")
            "otf" -> ContentType("font", "otf")
            else -> ContentType("font", "ttf")
        }
        val etag = "\"${file.length()}-${file.lastModified()}\""
        call.response.header(HttpHeaders.ETag, etag)
        call.response.header(HttpHeaders.CacheControl, "public, max-age=31536000, immutable")
        if (call.request.header(HttpHeaders.IfNoneMatch) == etag) {
            call.respond(HttpStatusCode.NotModified)
        } else {
            call.respondBytes(withContext(Dispatchers.IO) { file.readBytes() }, ct)
        }
    }

    // Protected server management & sync APIs
    route("/api/server") {
        intercept(ApplicationCallPipeline.Plugins) {
            val path = call.request.path()
            if (path == "/api/server/auth/status" ||
                path == "/api/server/auth/login" ||
                path == "/api/server/auth/logout" ||
                path == "/api/server/health" ||
                path == "/api/server/fonts"
            ) {
                return@intercept
            }
            if (!authManager.isCallAuthenticated(call)) {
                call.respond(HttpStatusCode.Unauthorized, ReturnData().setErrorMsg("请先登录"))
                finish()
            }
        }

        post("/auth/changePassword") {
            val req = GSON.fromJsonObject<ChangePasswordRequest>(call.receiveText()).getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("请求参数错误"))
            val result = authManager.changePassword(
                currentPassword = req.currentPassword,
                newPassword = req.newPassword,
                newUsername = req.newUsername,
            )
            result.fold(
                onSuccess = { (newUser, freshToken) ->
                    call.response.cookies.append(
                        Cookie(
                            name = AuthManager.SESSION_COOKIE_NAME,
                            value = freshToken,
                            httpOnly = true,
                            path = "/",
                            maxAge = 30 * 24 * 3600,
                            extensions = mapOf("SameSite" to "Lax"),
                        )
                    )
                    call.respond(ReturnData().setData(mapOf("username" to newUser, "token" to freshToken)))
                },
                onFailure = { err ->
                    call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg(err.message ?: "修改密码失败"))
                },
            )
        }

        get("/home/dashboard") {
            val data = withContext(Dispatchers.IO) { ReadingStatsService.getHomeDashboard() }
            call.respond(ReturnData().setData(data))
        }

        post("/home/heartbeat") {
            val req = GSON.fromJsonObject<ReadingHeartbeatRequest>(call.receiveText()).getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("参数错误"))
            val (todayMs, totalMs) = withContext(Dispatchers.IO) {
                ReadingStatsService.recordHeartbeat(req.durationMs, req.bookUrl)
            }
            call.respond(ReturnData().setData(mapOf("todayReadTimeMillis" to todayMs, "totalReadTimeMillis" to totalMs)))
        }

        post("/home/goal") {
            val req = GSON.fromJsonObject<ReadingGoalRequest>(call.receiveText()).getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("参数错误"))
            val saved = withContext(Dispatchers.IO) { ReadingStatsService.setDailyGoalMinutes(req.minutes) }
            call.respond(ReturnData().setData(mapOf("dailyGoalMinutes" to saved)))
        }

        get("/home/prefs") {
            val prefs = withContext(Dispatchers.IO) { ReadingStatsService.getHomePrefs() }
            call.respond(ReturnData().setData(prefs))
        }

        post("/home/prefs") {
            val incoming = GSON.fromJsonObject<HomeDashboardPrefs>(call.receiveText()).getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("参数错误"))
            val saved = withContext(Dispatchers.IO) { ReadingStatsService.saveHomePrefs(incoming) }
            call.respond(ReturnData().setData(saved))
        }

        get("/bookGroups") {
            call.respond(ReturnData().setData(appDb.bookGroupDao.all))
        }

        get("/replaceRules") {
            call.respond(ReplaceRuleController.allRulesRaw)
        }

        // Discovery / Explore APIs (1:1 port of legado-with-MD3 Explore)
        get("/explore/sources") {
            val group = call.request.queryParameters["group"]
            val query = call.request.queryParameters["q"]
            val res = withContext(Dispatchers.IO) {
                ExploreService.listExploreSources(group = group, query = query)
            }
            call.respond(ReturnData().setData(res))
        }

        get("/explore/kinds") {
            val sourceUrl = call.request.queryParameters["sourceUrl"]?.trim().orEmpty()
            if (sourceUrl.isEmpty()) {
                return@get call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("缺少 sourceUrl 参数"))
            }
            val refresh = call.request.queryParameters["refresh"] == "true"
            val result = runCatching { ExploreService.getExploreKinds(sourceUrl, refresh) }
            result.fold(
                onSuccess = { call.respond(ReturnData().setData(it)) },
                onFailure = { call.respond(ReturnData().setErrorMsg(it.localizedMessage ?: "获取发现分类失败")) },
            )
        }

        post("/explore/books") {
            val req = GSON.fromJsonObject<ExploreBooksRequest>(call.receiveText()).getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("请求参数错误"))
            if (req.sourceUrl.isBlank() || req.exploreUrl.isBlank()) {
                return@post call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("缺少书源或发现地址"))
            }
            val result = runCatching { ExploreService.exploreBooks(req.sourceUrl, req.exploreUrl, req.page) }
            result.fold(
                onSuccess = { call.respond(ReturnData().setData(it)) },
                onFailure = { call.respond(ReturnData().setErrorMsg(it.localizedMessage ?: "加载发现书籍失败")) },
            )
        }

        post("/explore/bookInfo") {
            val req = GSON.fromJsonObject<ExploreBookInfoRequest>(call.receiveText()).getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("请求参数错误"))
            if (req.bookUrl.isBlank() || req.sourceUrl.isBlank()) {
                return@post call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("缺少书籍或书源地址"))
            }
            val result = runCatching { ExploreService.getBookInfo(req) }
            result.fold(
                onSuccess = { call.respond(ReturnData().setData(it)) },
                onFailure = { call.respond(ReturnData().setErrorMsg(it.localizedMessage ?: "获取书籍详情失败")) },
            )
        }

        post("/explore/searchSource") {
            val req = GSON.fromJsonObject<ExploreSearchSourceRequest>(call.receiveText()).getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("请求参数错误"))
            if (req.sourceUrl.isBlank() || req.keyword.isBlank()) {
                return@post call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("缺少书源地址或搜索关键词"))
            }
            val result = runCatching { ExploreService.searchInSource(req.sourceUrl, req.keyword, req.page) }
            result.fold(
                onSuccess = { call.respond(ReturnData().setData(it)) },
                onFailure = { call.respond(ReturnData().setErrorMsg(it.localizedMessage ?: "源内搜索失败")) },
            )
        }

        post("/explore/action") {
            val req = GSON.fromJsonObject<ExploreActionRequest>(call.receiveText()).getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("请求参数错误"))
            if (req.sourceUrl.isBlank()) {
                return@post call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("缺少 sourceUrl 参数"))
            }
            val result = runCatching {
                ExploreService.runKindAction(req.sourceUrl, req.title, req.action, req.values)
            }
            result.fold(
                onSuccess = { call.respond(ReturnData().setData(it)) },
                onFailure = { call.respond(ReturnData().setErrorMsg(it.localizedMessage ?: "执行交互脚本失败")) },
            )
        }

        post("/explore/topSource") {
            val req = GSON.fromJsonObject<ExploreSourceTargetRequest>(call.receiveText()).getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("参数错误"))
            val ok = withContext(Dispatchers.IO) { ExploreService.topSource(req.sourceUrl) }
            if (ok) call.respond(ReturnData().setData(true))
            else call.respond(ReturnData().setErrorMsg("未找到书源"))
        }

        post("/explore/disableSource") {
            val req = GSON.fromJsonObject<ExploreSourceTargetRequest>(call.receiveText()).getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("参数错误"))
            val ok = withContext(Dispatchers.IO) { ExploreService.disableExploreSource(req.sourceUrl) }
            if (ok) call.respond(ReturnData().setData(true))
            else call.respond(ReturnData().setErrorMsg("未找到书源"))
        }

        // Server-side Online Book Content Cache APIs
        get("/cache/status") {
            val status = withContext(Dispatchers.IO) { BookCacheService.getStatus() }
            call.respond(ReturnData().setData(status))
        }

        get("/cache/bundle") {
            val bookUrl = call.request.queryParameters["url"]?.trim()
            if (bookUrl.isNullOrEmpty()) {
                return@get call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("缺少 url 参数"))
            }
            val from = call.request.queryParameters["from"]?.toIntOrNull() ?: 0
            val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 60
            val bundle = withContext(Dispatchers.IO) {
                BookCacheService.exportCachedBundle(bookUrl, from, limit)
            }
            if (bundle == null) {
                call.respond(HttpStatusCode.NotFound, ReturnData().setErrorMsg("未找到对应书籍"))
            } else {
                call.respond(ReturnData().setData(bundle))
            }
        }

        post("/cache/start") {
            val req = GSON.fromJsonObject<BookCacheTargetRequest>(call.receiveText()).getOrNull()
            val url = req?.bookUrl?.trim()
            if (url.isNullOrEmpty() || url == "*") {
                val started = withContext(Dispatchers.IO) { BookCacheService.enqueueAllOnlineBooks() }
                call.respond(ReturnData().setData(mapOf("started" to started)))
            } else {
                val ok = withContext(Dispatchers.IO) { BookCacheService.enqueueBook(url) }
                if (ok) call.respond(ReturnData().setData(mapOf("started" to 1, "bookUrl" to url)))
                else call.respond(ReturnData().setErrorMsg("未找到可缓存的在线书籍"))
            }
        }

        post("/cache/cancel") {
            val req = GSON.fromJsonObject<BookCacheTargetRequest>(call.receiveText()).getOrNull()
            val url = req?.bookUrl?.trim()
            if (url.isNullOrEmpty() || url == "*") {
                val cancelled = BookCacheService.cancelAll()
                call.respond(ReturnData().setData(mapOf("cancelled" to cancelled)))
            } else {
                BookCacheService.cancelBook(url)
                call.respond(ReturnData().setData(mapOf("cancelled" to 1)))
            }
        }

        post("/cache/clear") {
            val req = GSON.fromJsonObject<BookCacheTargetRequest>(call.receiveText()).getOrNull()
            val url = req?.bookUrl?.trim()
            if (url.isNullOrEmpty()) {
                return@post call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("缺少 bookUrl 参数"))
            }
            val ok = withContext(Dispatchers.IO) { BookCacheService.clearBookCache(url) }
            if (ok) call.respond(ReturnData().setData(true))
            else call.respond(ReturnData().setErrorMsg("未找到对应书籍"))
        }

        post("/cache/config") {
            val text = call.receiveText()
            val obj = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("参数错误"))
            val autoCache = if (obj.has("autoCacheOnAdd") && !obj.get("autoCacheOnAdd").isJsonNull) {
                obj.get("autoCacheOnAdd").asBoolean
            } else null
            val conc = if (obj.has("concurrency") && !obj.get("concurrency").isJsonNull) {
                obj.get("concurrency").asInt
            } else null
            val saved = withContext(Dispatchers.IO) { BookCacheService.updateConfig(autoCache, conc) }
            call.respond(ReturnData().setData(saved))
        }

        get("/sync/status") {
            val ext = ServerRuntime.externalWebDavConfig
            val builtInDir = ServerRuntime.config.webDavDefaultDir
            val builtInBackups = ServerRuntime.paths.webDavRootDir.walkTopDown()
                .maxDepth(2)
                .filter { it.isFile && it.name.startsWith("backup") && it.name.endsWith(".zip", true) }
                .sortedByDescending { it.lastModified() }
                .map {
                    mapOf(
                        "name" to it.name,
                        "relativePath" to it.relativeTo(ServerRuntime.paths.webDavRootDir).invariantSeparatorsPath,
                        "size" to it.length(),
                        "lastModified" to it.lastModified(),
                    )
                }.toList()

            call.respond(
                ReturnData().setData(
                    mapOf(
                        "webDavServerEnabled" to ServerRuntime.config.webDavServerEnabled,
                        "webDavAutoImportBackup" to ServerRuntime.config.webDavAutoImportBackup,
                        "webDavDefaultDir" to builtInDir,
                        "webDavUsername" to authManager.activeUsername,
                        "lastSyncTime" to ProgressSyncCoordinator.lastSyncTime,
                        "lastSyncMessage" to ProgressSyncCoordinator.lastSyncMessage,
                        "builtInBackups" to builtInBackups,
                        "externalWebDav" to mapOf(
                            "configured" to ext.isConfigured,
                            "url" to ext.url,
                            "account" to ext.account,
                            "hasPassword" to ext.password.isNotEmpty(),
                            "dir" to ext.dir,
                            "syncBookProgress" to ext.syncBookProgress,
                            "syncBookProgressPlus" to ext.syncBookProgressPlus,
                            "autoSyncBackup" to ext.autoSyncBackup,
                            "autoSyncReadRecord" to ext.autoSyncReadRecord,
                            "syncIntervalSeconds" to ext.syncIntervalSeconds,
                            "lastAutoBackupName" to ProgressSyncCoordinator.lastAutoBackupName,
                            "lastAutoBackupTime" to ProgressSyncCoordinator.lastAutoBackupTime,
                        ),
                    )
                )
            )
        }

        post("/sync/config") {
            val text = call.receiveText()
            val obj = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
                ?: return@post call.respond(ReturnData().setErrorMsg("配置格式错误"))
            val prev = ServerRuntime.externalWebDavConfig
            fun str(k: String, fallback: String): String =
                if (obj.has(k) && !obj.get(k).isJsonNull) obj.get(k).asString else fallback
            fun bool(k: String, fallback: Boolean): Boolean =
                if (obj.has(k) && !obj.get(k).isJsonNull) obj.get(k).asBoolean else fallback
            fun lng(k: String, fallback: Long): Long =
                if (obj.has(k) && !obj.get(k).isJsonNull) obj.get(k).asLong else fallback

            val nextUrl = str("url", prev.url).trim()
            val nextAccount = str("account", prev.account).trim()
            val rawPwd = if (obj.has("password") && !obj.get("password").isJsonNull) obj.get("password").asString else null
            val nextPwd = when {
                rawPwd == null || rawPwd == "********" -> prev.password
                rawPwd.isEmpty() && nextAccount == prev.account && nextUrl == prev.url -> prev.password
                else -> rawPwd
            }
            val merged = ExternalWebDavConfig(
                url = nextUrl,
                account = nextAccount,
                password = nextPwd,
                dir = str("dir", prev.dir).trim().trim('/'),
                syncBookProgress = bool("syncBookProgress", prev.syncBookProgress),
                syncBookProgressPlus = bool("syncBookProgressPlus", prev.syncBookProgressPlus),
                autoSyncBackup = bool("autoSyncBackup", prev.autoSyncBackup),
                autoSyncReadRecord = bool("autoSyncReadRecord", prev.autoSyncReadRecord),
                syncIntervalSeconds = lng("syncIntervalSeconds", prev.syncIntervalSeconds).coerceAtLeast(30),
            )
            ProgressSyncCoordinator.saveExternalConfig(merged)
            call.respond(ReturnData().setData(true))
        }

        post("/sync/testExternal") {
            val text = call.receiveText()
            val incoming = GSON.fromJsonObject<ExternalWebDavConfig>(text).getOrNull()
                ?: ServerRuntime.externalWebDavConfig
            val prev = ServerRuntime.externalWebDavConfig
            val effective = incoming.copy(
                password = if (incoming.password == "********" || incoming.password.isEmpty()) prev.password else incoming.password
            )
            val (ok, msg) = withContext(Dispatchers.IO) {
                ExternalWebDavSyncService.testConnection(effective)
            }
            if (ok) call.respond(ReturnData().setData(msg))
            else call.respond(ReturnData().setErrorMsg(msg))
        }

        post("/sync/pullProgress") {
            val force = call.request.queryParameters["force"] == "true"
            val result = withContext(Dispatchers.IO) {
                ProgressSyncCoordinator.pullAllProgress(force = force)
            }
            call.respond(ReturnData().setData(result))
        }

        post("/sync/pushProgress") {
            val result = withContext(Dispatchers.IO) {
                ProgressSyncCoordinator.pushAllProgress()
            }
            call.respond(ReturnData().setData(result))
        }

        get("/sync/backups") {
            val ext = ServerRuntime.externalWebDavConfig
            if (!ext.isConfigured) {
                call.respond(ReturnData().setData(emptyList<String>()))
                return@get
            }
            val names = withContext(Dispatchers.IO) {
                runCatching { ExternalWebDavSyncService.listBackups(ext) }.getOrDefault(emptyList())
            }
            call.respond(ReturnData().setData(names))
        }

        post("/sync/importBackup") {
            val body = GSON.fromJsonObject<Map<String, String>>(call.receiveText()).getOrNull()
                ?: return@post call.respond(ReturnData().setErrorMsg("参数错误"))
            val source = body["source"] ?: "builtin"
            val name = body["name"] ?: return@post call.respond(ReturnData().setErrorMsg("缺少备份文件名"))
            val summary = withContext(Dispatchers.IO) {
                if (source == "external") {
                    ExternalWebDavSyncService.restoreBackup(ServerRuntime.externalWebDavConfig, name)
                } else {
                    val root = ServerRuntime.paths.webDavRootDir.canonicalFile
                    val f = File(root, name).canonicalFile
                    require(f.path.startsWith(root.path) && f.isFile) { "备份文件不存在" }
                    BackupImportExportService.importBackupZip(f)
                }
            }
            call.respond(ReturnData().setData(summary))
        }

        post("/sync/exportBackup") {
            val body = GSON.fromJsonObject<Map<String, String>>(call.receiveText()).getOrNull().orEmpty()
            val target = body["target"] ?: "builtin"
            val resultName = withContext(Dispatchers.IO) {
                if (target == "external" && ServerRuntime.externalWebDavConfig.isConfigured) {
                    ExternalWebDavSyncService.uploadBackup(ServerRuntime.externalWebDavConfig)
                } else {
                    val date = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
                    val fileName = "backup$date-server.zip"
                    val subDir = ServerRuntime.config.webDavDefaultDir.trim().trim('/')
                    val base = if (subDir.isNotEmpty()) File(ServerRuntime.paths.webDavRootDir, subDir) else ServerRuntime.paths.webDavRootDir
                    base.mkdirs()
                    val file = File(base, fileName)
                    file.writeBytes(BackupImportExportService.exportBackupZipBytes())
                    file.setLastModified(System.currentTimeMillis())
                    if (subDir.isNotEmpty()) "$subDir/$fileName" else fileName
                }
            }
            call.respond(ReturnData().setData(mapOf("fileName" to resultName)))
        }

        get("/exportZip") {
            val bytes = withContext(Dispatchers.IO) { BackupImportExportService.exportBackupZipBytes() }
            val date = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
            call.response.header(
                HttpHeaders.ContentDisposition,
                ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, "backup$date-server.zip").toString()
            )
            call.respondBytes(bytes, ContentType.Application.Zip)
        }

        post("/importZip") {
            val multipart = call.receiveMultipart()
            var imported = false
            var summary: Any? = null
            multipart.forEachPart { part ->
                if (part is PartData.FileItem) {
                    val tempFile = File(ServerRuntime.paths.tempDir, "backup_upload_${System.currentTimeMillis()}.zip")
                    try {
                        val channel = part.provider()
                        tempFile.outputStream().use { out ->
                            val buf = ByteArray(8192)
                            while (true) {
                                val read = channel.readAvailable(buf)
                                if (read == -1) break
                                out.write(buf, 0, read)
                            }
                        }
                        summary = withContext(Dispatchers.IO) {
                            BackupImportExportService.importBackupZip(tempFile)
                        }
                        imported = true
                    } finally {
                        tempFile.delete()
                    }
                }
                part.dispose()
            }
            if (imported && summary != null) {
                call.respond(ReturnData().setData(summary!!))
            } else {
                call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("未检测到备份 ZIP 文件"))
            }
        }
    }
}
