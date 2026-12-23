package io.legado.server

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.testing.*
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookProgress
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.ReplaceRule
import io.legado.app.lib.webdav.Authorization
import io.legado.app.lib.webdav.WebDav
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonObject
import io.legado.server.config.ServerConfig
import io.legado.server.config.ServerRuntime
import io.legado.server.data.AppDbHolder
import io.legado.server.data.appDb
import io.legado.server.sync.ProgressFileNaming
import io.legado.server.web.legadoServerModule
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.ServerSocket
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class WebDavAndSyncIntegrationTest {

    private fun initTestRuntime(tempDir: File, port: Int = 1122): ServerConfig {
        val cfg = ServerConfig(
            host = "127.0.0.1",
            port = port,
            dataDir = tempDir,
            authEnabled = true,
            authUsername = "tester",
            authPassword = "secret-password",
            authSecret = "integration-test-secret-0123456789abcdef0123456789",
            webDavServerEnabled = true,
            webDavAutoImportBackup = true,
            webDavDefaultDir = "legado",
        )
        ServerRuntime.init(cfg)
        AppDbHolder.init(ServerRuntime.paths.dbFile)
        return cfg
    }

    @Test
    fun `auth guards REST and WebDAV endpoints, and login cookie grants access`(@TempDir tempDir: File) = testApplication {
        val cfg = initTestRuntime(tempDir)
        application { legadoServerModule(cfg) }

        // 1. Public health works without auth
        val health = client.get("/api/server/health")
        assertEquals(HttpStatusCode.OK, health.status)

        // 2. Protected REST endpoint rejects unauthenticated call
        val unauthShelf = client.get("/getBookshelf")
        assertEquals(HttpStatusCode.Unauthorized, unauthShelf.status)

        // 3. Built-in /dav/ returns 401 with WWW-Authenticate: Basic realm="LegadoWebDAV"
        val unauthDav = client.request("/dav/") { method = HttpMethod("PROPFIND") }
        assertEquals(HttpStatusCode.Unauthorized, unauthDav.status)
        val wwwAuth = unauthDav.headers[HttpHeaders.WWWAuthenticate]
        assertNotNull(wwwAuth)
        assertTrue(wwwAuth!!.startsWith("Basic"), "Expected Basic challenge, got: $wwwAuth")

        // 4. Login issues token and HttpOnly cookie
        val loginRes = client.post("/api/server/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"username":"tester","password":"secret-password"}""")
        }
        assertEquals(HttpStatusCode.OK, loginRes.status)
        val setCookie = loginRes.headers[HttpHeaders.SetCookie] ?: ""
        assertTrue(setCookie.contains("legado_session="))
        val token = Regex(""""token"\s*:\s*"([^"]+)"""").find(loginRes.bodyAsText())!!.groupValues[1]

        // 5. Bearer token accesses /getBookshelf cleanly
        val authedShelf = client.get("/getBookshelf") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.OK, authedShelf.status)
        assertTrue(authedShelf.bodyAsText().contains(""""isSuccess":true"""))
    }

    @Test
    fun `full bidirectional progress and backup sync works directly with Legado WebDav client`(@TempDir tempDir: File) {
        val freePort = ServerSocket(0).use { it.localPort }
        val cfg = initTestRuntime(tempDir, port = freePort)
        val server = embeddedServer(CIO, host = "127.0.0.1", port = freePort) {
            legadoServerModule(cfg)
        }.start(wait = false)

        try {
            runBlocking {
                val auth = Authorization("tester", "secret-password")
                val davRoot = "http://127.0.0.1:$freePort/dav/legado/"

                // 1. Legado's own WebDav client checks auth & creates dirs
                assertTrue(WebDav(davRoot, auth).check(), "Legado WebDav.check() must pass")
                WebDav("${davRoot}bookProgress/", auth).makeAsDir()

                // 2. Android App uploads backup2026-12-16.zip via WebDAV PUT -> auto-imports bookshelf + sources
                val sampleBook = Book(
                    bookUrl = "https://example.com/book/99",
                    origin = "https://example.com",
                    originName = "测试源",
                    name = "庆余年",
                    author = "猫腻",
                    durChapterIndex = 5,
                    durChapterPos = 120,
                    durChapterTitle = "第五章 澹州",
                    durChapterTime = 1_700_000_000_000L,
                    totalChapterNum = 500,
                )
                val sampleSource = BookSource(
                    bookSourceUrl = "https://example.com",
                    bookSourceName = "测试书源",
                )
                val sampleReplace = ReplaceRule(
                    id = 1001L,
                    name = "去广告",
                    pattern = "求月票",
                    replacement = "",
                )
                val zipBytes = createLegadoBackupZip(
                    books = listOf(sampleBook),
                    sources = listOf(sampleSource),
                    replaces = listOf(sampleReplace),
                )
                WebDav("${davRoot}backup2026-12-16.zip", auth).upload(zipBytes, "application/zip")

                // Verify auto-import populated SQLite immediately
                val imported = appDb.bookDao.getBook("https://example.com/book/99")
                assertNotNull(imported, "Backup ZIP should auto-import into SQLite")
                assertEquals(5, imported!!.durChapterIndex)
                assertEquals(1, appDb.bookSourceDao.all.size)
                assertEquals(1, appDb.replaceRuleDao.all.size)

                // 3. Android App uploads newer BookProgress via PUT /dav/legado/bookProgress/庆余年_猫腻.json
                val appProgress = BookProgress(
                    name = "庆余年",
                    author = "猫腻",
                    durChapterIndex = 12,
                    durChapterPos = 480,
                    durChapterTime = 1_700_000_500_000L,
                    durChapterTitle = "第十二章 京都",
                )
                val progressUrl = "${davRoot}bookProgress/${ProgressFileNaming.urlEncodedFileName("庆余年", "猫腻")}"
                WebDav(progressUrl, auth).upload(GSON.toJson(appProgress).toByteArray(Charsets.UTF_8), "application/json")

                val afterAppPut = appDb.bookDao.getBook("https://example.com/book/99")!!
                assertEquals(12, afterAppPut.durChapterIndex)
                assertEquals(480, afterAppPut.durChapterPos)
                assertEquals("第十二章 京都", afterAppPut.durChapterTitle)

                // 4. Web UI advances reading progress via POST /saveBookProgress
                val basicHeader = "Basic " + Base64.getEncoder().encodeToString("tester:secret-password".toByteArray())
                val webProgress = BookProgress(
                    name = "庆余年",
                    author = "猫腻",
                    durChapterIndex = 15,
                    durChapterPos = 720,
                    durChapterTime = 1_700_000_900_000L,
                    durChapterTitle = "第十五章 监察院",
                )
                val req = okhttp3.Request.Builder()
                    .url("http://127.0.0.1:$freePort/saveBookProgress")
                    .header("Authorization", basicHeader)
                    .post(GSON.toJson(webProgress).toRequestBody("application/json".toMediaType()))
                    .build()
                okhttp3.OkHttpClient().newCall(req).execute().use { resp ->
                    assertEquals(200, resp.code)
                }

                // 5. Android App lists /dav/legado/bookProgress/ via PROPFIND and downloads the updated JSON!
                val listed = WebDav("${davRoot}bookProgress/", auth).listFiles()
                val match = listed.find { it.displayName == ProgressFileNaming.rawFileName("庆余年", "猫腻") }
                assertNotNull(match, "Expected progress file in PROPFIND listing: ${listed.map { it.displayName }}")
                assertTrue(match!!.lastModify > 0L, "Expected valid RFC-1123 lastModify parsed by Legado WebDav")

                val downloadedJson = String(WebDav(progressUrl, auth).download(), Charsets.UTF_8)
                val downloaded = GSON.fromJsonObject<BookProgress>(downloadedJson).getOrThrow()
                assertEquals(15, downloaded.durChapterIndex)
                assertEquals(720, downloaded.durChapterPos)
                assertEquals("第十五章 监察院", downloaded.durChapterTitle)

                // 6. Uploading an OLDER backup ZIP must NOT roll back Web's newer reading progress!
                WebDav("${davRoot}backup2026-12-15.zip", auth).upload(zipBytes, "application/zip")
                val afterOldZip = appDb.bookDao.getBook("https://example.com/book/99")!!
                assertEquals(15, afterOldZip.durChapterIndex, "Older backup must not overwrite newer progress!")
                assertEquals(720, afterOldZip.durChapterPos)
            }
        } finally {
            server.stop(300, 1000)
        }
    }

    private fun createLegadoBackupZip(
        books: List<Book>,
        sources: List<BookSource>,
        replaces: List<ReplaceRule>,
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun add(name: String, obj: Any) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(GSON.toJson(obj).toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            add("bookshelf.json", books)
            add("bookSource.json", sources)
            add("replaceRule.json", replaces)
        }
        return baos.toByteArray()
    }
}
