package io.legado.server

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.rule.BookInfoRule
import io.legado.app.data.entities.rule.ContentRule
import io.legado.app.data.entities.rule.TocRule
import io.legado.app.help.book.BookHelp
import io.legado.app.utils.GSON
import io.legado.server.cache.BookCacheService
import io.legado.server.config.ServerConfig
import io.legado.server.config.ServerRuntime
import io.legado.server.data.AppDbHolder
import io.legado.server.data.appDb
import io.legado.server.web.legadoServerModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

class BookCacheServiceTest {

    @Test
    fun `adding online book auto-caches all chapters and serves HIT even after upstream stops`(@TempDir tempDir: File) = testApplication {
        val cfg = ServerConfig(
            dataDir = tempDir,
            authEnabled = false,
            webDavServerEnabled = false,
        )
        ServerRuntime.init(cfg)
        AppDbHolder.init(ServerRuntime.paths.dbFile)
        BookCacheService.init(CoroutineScope(SupervisorJob() + Dispatchers.IO))
        BookCacheService.updateConfig(autoCacheOnAdd = true, concurrency = 2)

        // Spin up a tiny local mock book-source HTTP server
        val port = ServerSocket(0).use { it.localPort }
        val contentHits = AtomicInteger(0)
        val mockUpstream = embeddedServer(CIO, port = port, host = "127.0.0.1") {
            routing {
                get("/book/1") {
                    call.respondText(
                        """
                        <html><body>
                          <h1 class="title">测试小说</h1>
                          <div class="toc">
                            <a href="/ch/1">第一章 晨光初现</a>
                            <a href="/ch/2">第二章 暗潮涌动</a>
                            <a href="/ch/3">第三章 决战黎明</a>
                          </div>
                        </body></html>
                        """.trimIndent(),
                        ContentType.Text.Html,
                    )
                }
                get("/ch/{id}") {
                    contentHits.incrementAndGet()
                    val id = call.parameters["id"]
                    call.respondText(
                        """<html><body><div class="content"><p>这是第 $id 章的缓存验证正文内容。</p></div></body></html>""",
                        ContentType.Text.Html,
                    )
                }
            }
        }.start(wait = false)

        try {
            application { legadoServerModule(cfg) }

            val base = "http://127.0.0.1:$port"
            val source = BookSource(
                bookSourceUrl = base,
                bookSourceName = "本地测试书源",
                ruleBookInfo = BookInfoRule(name = ".title@text", tocUrl = ""),
                ruleToc = TocRule(chapterList = ".toc a", chapterName = "text", chapterUrl = "href"),
                ruleContent = ContentRule(content = ".content@html"),
            )
            appDb.bookSourceDao.insert(source)

            val newBook = Book(
                bookUrl = "$base/book/1",
                origin = base,
                originName = source.bookSourceName,
                name = "测试小说",
                author = "测试作者",
            )

            // 1. Add online book via /saveBook -> must trigger automatic background caching!
            val saveResp = client.post("/saveBook") {
                contentType(ContentType.Application.Json)
                setBody(GSON.toJson(newBook))
            }
            assertEquals(HttpStatusCode.OK, saveResp.status)

            // Wait up to 8s for background caching to complete all 3 chapters
            var done = false
            for (i in 0 until 80) {
                val st = BookCacheService.getStatus()
                val task = st.tasks.firstOrNull { it.bookUrl == newBook.bookUrl }
                if (task != null && task.status == "completed" && task.cachedCount == 3) {
                    done = true
                    break
                }
                delay(100)
            }
            assertTrue(done, "Expected auto-cache to complete 3 chapters: ${BookCacheService.getStatus()}")
            assertEquals(3, BookHelp.countCachedChapters(newBook))
            val upstreamCallsBeforeShutdown = contentHits.get()
            assertEquals(3, upstreamCallsBeforeShutdown)

            // 2. Shut down the upstream mock server completely!
            mockUpstream.stop(100, 500)

            // 3. Browser requests chapters -> server MUST serve directly from disk cache with X-Legado-Cache: HIT!
            for (idx in 0..2) {
                val res = client.get("/getBookContent") {
                    parameter("format", "semantic")
                    parameter("url", newBook.bookUrl)
                    parameter("index", idx)
                }
                assertEquals(HttpStatusCode.OK, res.status)
                assertEquals("HIT", res.headers["X-Legado-Cache"])
                assertTrue(res.bodyAsText().contains("这是第 ${idx + 1} 章的缓存验证正文内容"))
            }
            // Upstream received ZERO additional requests
            assertEquals(upstreamCallsBeforeShutdown, contentHits.get())

            // 3b. Verify chunked batch export (/api/server/cache/bundle) for browser IndexedDB offline sync
            val bundle1 = client.get("/api/server/cache/bundle") {
                parameter("url", newBook.bookUrl)
                parameter("from", 0)
                parameter("limit", 2)
            }
            assertEquals(HttpStatusCode.OK, bundle1.status)
            val b1Text = bundle1.bodyAsText()
            assertTrue(b1Text.contains(""""hasMore":true"""))
            assertTrue(b1Text.contains(""""nextFrom":2"""))
            assertTrue(b1Text.contains("这是第 1 章的缓存验证正文内容"))
            assertTrue(b1Text.contains("这是第 2 章的缓存验证正文内容"))

            val bundle2 = client.get("/api/server/cache/bundle") {
                parameter("url", newBook.bookUrl)
                parameter("from", 2)
                parameter("limit", 2)
            }
            assertEquals(HttpStatusCode.OK, bundle2.status)
            val b2Text = bundle2.bodyAsText()
            assertTrue(b2Text.contains(""""hasMore":false"""))
            assertTrue(b2Text.contains("这是第 3 章的缓存验证正文内容"))
            // Batch bundle also hit ZERO upstream requests
            assertEquals(upstreamCallsBeforeShutdown, contentHits.get())

            // 4. Verify cache status & config endpoints
            val cfgResp = client.post("/api/server/cache/config") {
                contentType(ContentType.Application.Json)
                setBody("""{"autoCacheOnAdd":false,"concurrency":3}""")
            }
            assertEquals(HttpStatusCode.OK, cfgResp.status)
            assertFalse(BookCacheService.config.autoCacheOnAdd)
            assertEquals(3, BookCacheService.config.concurrency)

            // 5. Delete book -> cache files are cleared cleanly
            val delResp = client.post("/deleteBook") {
                contentType(ContentType.Application.Json)
                setBody(GSON.toJson(newBook))
            }
            assertEquals(HttpStatusCode.OK, delResp.status)
            assertEquals(0, BookHelp.countCachedChapters(newBook))
        } finally {
            runCatching { mockUpstream.stop(50, 200) }
        }
    }
}
