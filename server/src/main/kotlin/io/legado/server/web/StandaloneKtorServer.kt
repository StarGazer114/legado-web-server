package io.legado.server.web

import io.ktor.http.*
import io.ktor.http.content.*
import io.ktor.serialization.gson.*
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.plugins.compression.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.utils.io.readAvailable
import io.legado.app.api.ReturnData
import io.legado.app.constant.AppLog
import io.legado.app.model.localBook.LocalBook
import io.legado.app.utils.MD5Utils
import io.legado.app.utils.stackTraceStr
import io.legado.server.auth.AuthManager
import io.legado.server.config.ServerConfig
import io.legado.server.config.ServerRuntime
import io.legado.server.sync.builtInWebDavRoutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.time.Duration.Companion.seconds

fun Application.legadoServerModule(
    config: ServerConfig = ServerRuntime.config,
    staticWebDir: File? = null,
) {
    val authManager = AuthManager(config)
    LocalBook.healAllLocalCovers()

    install(IgnoreTrailingSlash)
    install(ContentNegotiation) {
        gson {
            setLenient()
            disableHtmlEscaping()
        }
    }
    install(CORS) {
        anyHost()
        allowCredentials = true
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Authorization)
        allowMethod(HttpMethod.Options)
        allowMethod(HttpMethod.Get)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Delete)
        allowMethod(HttpMethod.Head)
    }
    install(Compression) {
        gzip { priority = 1.0 }
        deflate { priority = 0.5 }
    }
    install(WebSockets) {
        pingPeriod = 30.seconds
        timeout = 60.seconds
    }
    install(StatusPages) {
        exception<Throwable> { call, cause ->
            AppLog.put("Unhandled server error on ${call.request.path()}: ${cause.message}", cause)
            call.respond(
                HttpStatusCode.InternalServerError,
                ReturnData().setErrorMsg(cause.localizedMessage ?: cause.message ?: "Internal server error"),
            )
        }
    }

    routing {
        // 1. Built-in RFC 4918 WebDAV Server at /dav/
        builtInWebDavRoutes(authManager)

        // 2. Server Management, Auth, Sync, Font APIs
        serverApiRoutes(authManager)

        // 3. Original Legado REST & Same-Port WebSocket APIs (protected when authEnabled)
        val protectedApiPaths = setOf(
            "/saveBookSource", "/saveBookSources", "/deleteBookSources",
            "/saveBook", "/deleteBook", "/saveBookProgress", "/addLocalBook",
            "/saveReadConfig", "/saveRssSource", "/saveRssSources", "/deleteRssSources",
            "/saveReplaceRule", "/deleteReplaceRule", "/testReplaceRule",
            "/getBookSource", "/getBookSources", "/getBookshelf", "/getChapterList",
            "/refreshToc", "/getBookContent", "/cover", "/image", "/getReadConfig",
            "/getRssSource", "/getRssSources", "/getReplaceRules",
            "/searchBook", "/bookSourceDebug", "/rssSourceDebug",
        )

        intercept(ApplicationCallPipeline.Plugins) {
            val path = call.request.path().trimEnd('/').ifEmpty { "/" }
            if (path in protectedApiPaths && !authManager.isCallAuthenticated(call)) {
                call.respond(HttpStatusCode.Unauthorized, ReturnData().setErrorMsg("请先登录"))
                finish()
            }
        }

        // POST routes
        post("/saveBookSource") { handlePost { BookSourceController.saveSource(it) } }
        post("/saveBookSources") { handlePost { BookSourceController.saveSources(it) } }
        post("/deleteBookSources") { handlePost { BookSourceController.deleteSources(it) } }
        post("/saveBook") { handlePost { BookController.saveBook(it) } }
        post("/deleteBook") { handlePost { BookController.deleteBook(it) } }
        post("/saveBookProgress") { handlePost { BookController.saveBookProgress(it) } }
        post("/saveReadConfig") { handlePost { BookController.saveWebReadConfig(it) } }
        post("/saveRssSource") { handlePost { RssSourceController.saveSource(it) } }
        post("/saveRssSources") { handlePost { RssSourceController.saveSources(it) } }
        post("/deleteRssSources") { handlePost { RssSourceController.deleteSources(it) } }
        post("/saveReplaceRule") { handlePost { ReplaceRuleController.saveRule(it) } }
        post("/deleteReplaceRule") { handlePost { ReplaceRuleController.delete(it) } }
        post("/testReplaceRule") { handlePost { ReplaceRuleController.testRule(it) } }

        post("/addLocalBook") {
            val multipart = call.receiveMultipart()
            var fileName: String? = null
            val tempFile = File(ServerRuntime.paths.tempDir, "upload_${System.currentTimeMillis()}")
            try {
                multipart.forEachPart { part ->
                    when (part) {
                        is PartData.FormItem -> {
                            if (part.name == "fileName") fileName = part.value
                        }
                        is PartData.FileItem -> {
                            val channel = part.provider()
                            tempFile.outputStream().use { out ->
                                val buf = ByteArray(8192)
                                while (true) {
                                    val n = channel.readAvailable(buf)
                                    if (n == -1) break
                                    out.write(buf, 0, n)
                                }
                            }
                            if (fileName.isNullOrBlank()) fileName = part.originalFileName
                        }
                        else -> Unit
                    }
                    part.dispose()
                }
                if (!fileName.isNullOrBlank() && tempFile.isFile) {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            tempFile.inputStream().use { ins ->
                                val saved = LocalBook.saveBookFile(ins, fileName!!)
                                val book = LocalBook.importFile(saved)
                                ReturnData().setData(book)
                            }
                        }.getOrElse {
                            AppLog.put("上传本地书失败: ${it.message}", it)
                            ReturnData().setErrorMsg(it.localizedMessage ?: "保存书籍失败")
                        }
                    }
                    call.respond(result)
                } else {
                    call.respond(HttpStatusCode.BadRequest, ReturnData().setErrorMsg("缺少文件名或文件内容"))
                }
            } finally {
                if (tempFile.exists()) tempFile.delete()
            }
        }

        // GET routes
        get("/getBookSource") { handleGet { BookSourceController.getSource(it) } }
        get("/getBookSources") { handleGet { BookSourceController.sources } }
        get("/getBookshelf") { handleGet { BookController.getBookshelf(it) } }
        get("/getChapterList") { handleGet { BookController.getChapterList(it) } }
        get("/refreshToc") { handleGet { BookController.refreshToc(it) } }
        get("/getBookContent") {
            val params = call.queryParameters.entries().associate { it.key to it.value }
            val (data, cacheStatus) = try {
                BookController.getBookContentWithCacheMeta(params)
            } catch (e: Exception) {
                ReturnData().setErrorMsg(e.localizedMessage ?: e.stackTraceStr) to "ERROR"
            }
            call.response.header("X-Legado-Cache", cacheStatus)
            call.respond(data)
        }
        get("/getReadConfig") { handleGet { BookController.getWebReadConfig() } }
        get("/getRssSource") { handleGet { RssSourceController.getSource(it) } }
        get("/getRssSources") { handleGet { RssSourceController.sources } }
        get("/getReplaceRules") { handleGet { ReplaceRuleController.allRules } }

        get("/cover") {
            val params = call.queryParameters.entries().associate { it.key to it.value }
            val img = BookController.getCover(params)
            if (img != null) {
                val etag = "\"${MD5Utils.md5Encode16(img.bytes)}\""
                call.response.header(HttpHeaders.ETag, etag)
                call.response.header(
                    HttpHeaders.CacheControl,
                    "private, max-age=2592000, stale-while-revalidate=31536000",
                )
                if (call.request.header(HttpHeaders.IfNoneMatch) == etag) {
                    call.respond(HttpStatusCode.NotModified)
                } else {
                    call.respondBytes(img.bytes, ContentType.parse(img.contentType))
                }
            } else {
                call.respond(HttpStatusCode.NotFound)
            }
        }

        get("/image") {
            val params = call.queryParameters.entries().associate { it.key to it.value }
            val img = BookController.getImg(params)
            if (img != null) {
                val etag = "\"${MD5Utils.md5Encode16(img.bytes)}\""
                call.response.header(HttpHeaders.ETag, etag)
                call.response.header(
                    HttpHeaders.CacheControl,
                    "private, max-age=2592000, stale-while-revalidate=31536000",
                )
                if (call.request.header(HttpHeaders.IfNoneMatch) == etag) {
                    call.respond(HttpStatusCode.NotModified)
                } else {
                    call.respondBytes(img.bytes, ContentType.parse(img.contentType))
                }
            } else {
                call.respond(HttpStatusCode.NotFound)
            }
        }

        // Same-port WebSocket routes (reverse-proxy & HTTPS friendly!)
        webSocket("/bookSourceDebug") { BookSourceDebugWebSocket(this).handle() }
        webSocket("/rssSourceDebug") { RssSourceDebugWebSocket(this).handle() }
        webSocket("/searchBook") { BookSearchWebSocket(this).handle() }

        // Legacy compatibility redirect for old /vue/ bookmarks
        get("/vue") { call.respondRedirect("/") }
        get("/vue/index.html") { call.respondRedirect("/") }

        // Static frontend SPA assets (from disk directory if given, else classpath `/web/`)
        head("{...}") {
            val rawPath = call.request.path().trimStart('/')
            val requested = if (rawPath.isEmpty()) "index.html" else rawPath
            if (serveStaticAsset(call, staticWebDir, requested, headOnly = true)) return@head
            call.respond(HttpStatusCode.NotFound)
        }
        get("{...}") {
            val rawPath = call.request.path().trimStart('/')
            val requested = if (rawPath.isEmpty()) "index.html" else rawPath
            if (serveStaticAsset(call, staticWebDir, requested, headOnly = false)) return@get
            // SPA fallback for hashless routes
            if (!requested.contains('.') && serveStaticAsset(call, staticWebDir, "index.html", headOnly = false)) return@get
            call.respond(HttpStatusCode.NotFound)
        }
    }
}

private suspend fun serveStaticAsset(
    call: ApplicationCall,
    externalDir: File?,
    path: String,
    headOnly: Boolean = false,
): Boolean {
    val safePath = path.replace('\\', '/').trimStart('/')
    if (safePath.contains("..")) return false

    val isImmutable = safePath.startsWith("assets/") ||
        safePath.endsWith(".woff2", true) ||
        safePath.endsWith(".woff", true) ||
        safePath.endsWith(".ttf", true)

    fun setCache() {
        if (isImmutable) {
            call.response.header(HttpHeaders.CacheControl, "public, max-age=31536000, immutable")
        } else if (safePath.endsWith(".html", true) || safePath == "sw.js") {
            call.response.header(HttpHeaders.CacheControl, "no-cache")
        }
    }

    if (externalDir != null && externalDir.isDirectory) {
        val canonicalRoot = externalDir.canonicalFile
        val f = File(canonicalRoot, safePath).canonicalFile
        if (f.path.startsWith(canonicalRoot.path) && f.isFile) {
            setCache()
            val mime = mimeForPath(safePath)
            if (headOnly) {
                call.respond(
                    object : OutgoingContent.NoContent() {
                        override val status: HttpStatusCode = HttpStatusCode.OK
                        override val contentType: ContentType = mime
                        override val contentLength: Long = f.length()
                    }
                )
            } else {
                call.respondBytes(withContext(Dispatchers.IO) { f.readBytes() }, mime)
            }
            return true
        }
    }

    val resourceStream = Thread.currentThread().contextClassLoader.getResourceAsStream("web/$safePath")
    if (resourceStream != null) {
        val bytes = resourceStream.use { it.readBytes() }
        setCache()
        val mime = mimeForPath(safePath)
        if (headOnly) {
            call.respond(
                object : OutgoingContent.NoContent() {
                    override val status: HttpStatusCode = HttpStatusCode.OK
                    override val contentType: ContentType = mime
                    override val contentLength: Long = bytes.size.toLong()
                }
            )
        } else {
            call.respondBytes(bytes, mime)
        }
        return true
    }
    return false
}

private fun mimeForPath(path: String): ContentType = when (path.substringAfterLast('.', "").lowercase()) {
    "html", "htm" -> ContentType.Text.Html.withCharset(Charsets.UTF_8)
    "js", "mjs" -> ContentType.Application.JavaScript.withCharset(Charsets.UTF_8)
    "css" -> ContentType.Text.CSS.withCharset(Charsets.UTF_8)
    "json" -> ContentType.Application.Json.withCharset(Charsets.UTF_8)
    "svg" -> ContentType.Image.SVG
    "png" -> ContentType.Image.PNG
    "jpg", "jpeg" -> ContentType.Image.JPEG
    "webp" -> ContentType("image", "webp")
    "ico" -> ContentType("image", "x-icon")
    "woff2" -> ContentType("font", "woff2")
    "woff" -> ContentType("font", "woff")
    "ttf" -> ContentType("font", "ttf")
    "otf" -> ContentType("font", "otf")
    else -> ContentType.Application.OctetStream
}

private suspend fun RoutingContext.handlePost(block: suspend (String?) -> ReturnData) {
    try {
        val body = call.receiveText()
        call.respond(block(body))
    } catch (e: Exception) {
        AppLog.put("POST ${call.request.path()} error: ${e.message}", e)
        call.respond(ReturnData().setErrorMsg(e.localizedMessage ?: e.message ?: "Unknown error"))
    }
}

private suspend fun RoutingContext.handleGet(block: suspend (Map<String, List<String>>) -> ReturnData) {
    try {
        val params = call.queryParameters.entries().associate { it.key to it.value }
        call.respond(block(params))
    } catch (e: Exception) {
        AppLog.put("GET ${call.request.path()} error: ${e.message}", e)
        call.respond(ReturnData().setErrorMsg(e.localizedMessage ?: e.message ?: "Unknown error"))
    }
}

class StandaloneKtorServer(
    private val config: ServerConfig,
    private val staticWebDir: File? = null,
) {
    private var mainServer: EmbeddedServer<*, *>? = null
    private var legacyWsServer: EmbeddedServer<*, *>? = null

    fun start(wait: Boolean = true) {
        if (config.legacyWsPort > 0 && config.legacyWsPort != config.port) {
            val authManager = AuthManager(config)
            legacyWsServer = embeddedServer(CIO, host = config.host, port = config.legacyWsPort) {
                install(WebSockets)
                routing {
                    intercept(ApplicationCallPipeline.Plugins) {
                        if (!authManager.isCallAuthenticated(call)) {
                            call.respond(HttpStatusCode.Unauthorized)
                            finish()
                        }
                    }
                    webSocket("/bookSourceDebug") { BookSourceDebugWebSocket(this).handle() }
                    webSocket("/rssSourceDebug") { RssSourceDebugWebSocket(this).handle() }
                    webSocket("/searchBook") { BookSearchWebSocket(this).handle() }
                }
            }.start(wait = false)
            AppLog.put("Legacy WebSocket compat server listening on ws://${config.host}:${config.legacyWsPort}")
        }

        mainServer = embeddedServer(CIO, host = config.host, port = config.port) {
            legadoServerModule(config, staticWebDir)
        }
        AppLog.put("Legado Standalone Web Server starting on http://${config.host}:${config.port} (WebDAV: /dav/)")
        mainServer?.start(wait = wait)
    }

    fun stop() {
        mainServer?.stop(1000, 3000)
        legacyWsServer?.stop(500, 1000)
    }
}
