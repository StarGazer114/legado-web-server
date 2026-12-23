package io.legado.server

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.rule.ExploreRule
import io.legado.server.config.ServerConfig
import io.legado.server.config.ServerRuntime
import io.legado.server.data.AppDbHolder
import io.legado.server.data.appDb
import io.legado.server.explore.ExploreBookInfoRequest
import io.legado.server.explore.ExploreService
import io.legado.server.web.legadoServerModule
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ExploreServiceTest {

    private fun initEnv(tempDir: File): ServerConfig {
        val cfg = ServerConfig(
            dataDir = tempDir,
            authEnabled = false,
            webDavServerEnabled = false,
        )
        ServerRuntime.init(cfg)
        AppDbHolder.init(ServerRuntime.paths.dbFile)
        return cfg
    }

    @Test
    fun `parses legacy, JSON, and JS exploreUrl rules and lists groups`(@TempDir tempDir: File) = runBlocking {
        initEnv(tempDir)

        val legacySource = BookSource(
            bookSourceUrl = "https://legacy.example.com",
            bookSourceName = "经典发现源",
            bookSourceGroup = "小说源,精品",
            enabledExplore = true,
            customOrder = 10,
            exploreUrl = "男生频道::\n玄幻::/list/1_{{page}}.html&&修真::/list/2_{{page}}.html",
        )
        val jsonSource = BookSource(
            bookSourceUrl = "https://json.example.com",
            bookSourceName = "JSON发现源",
            bookSourceGroup = "小说源",
            enabledExplore = true,
            customOrder = 20,
            exploreUrl = """
                [
                  {"title":"榜单","url":"","style":{"layout_flexBasisPercent":1,"layout_flexGrow":1}},
                  {"title":"热销榜","url":"/rank/hot/{{page}}","style":{"layout_flexBasisPercent":0.45}},
                  {"title":"完结榜","url":"/rank/end/{{page}}","style":{"layout_flexBasisPercent":0.45}}
                ]
            """.trimIndent(),
        )
        val jsSource = BookSource(
            bookSourceUrl = "https://js.example.com",
            bookSourceName = "脚本发现源",
            bookSourceGroup = "漫画源",
            enabledExplore = true,
            customOrder = 30,
            exploreUrl = """
                @js:
                var list = [
                  { title: "每日更新", url: "/comic/daily/{{page}}", style: { layout_flexBasisPercent: 0.5 } },
                  { title: "人气飙升", url: "/comic/hot/{{page}}", style: { layout_flexBasisPercent: 0.5 } }
                ];
                JSON.stringify(list);
            """.trimIndent(),
        )
        val disabledSource = BookSource(
            bookSourceUrl = "https://disabled.example.com",
            bookSourceName = "禁用发现源",
            bookSourceGroup = "小说源",
            enabledExplore = false,
            exploreUrl = "分类::/x",
        )

        appDb.bookSourceDao.insert(legacySource, jsonSource, jsSource, disabledSource)

        val listing = ExploreService.listExploreSources()
        assertEquals(3, listing.total)
        assertEquals(3, listing.sources.size)
        assertTrue(listing.groups.any { it.name == "小说源" && it.count == 2 })
        assertTrue(listing.groups.any { it.name == "漫画源" && it.count == 1 })

        val filtered = ExploreService.listExploreSources(group = "漫画源")
        assertEquals(1, filtered.sources.size)
        assertEquals("脚本发现源", filtered.sources.first().bookSourceName)

        val legacyKinds = ExploreService.getExploreKinds(legacySource.bookSourceUrl, refresh = true)
        assertEquals(3, legacyKinds.size)
        assertEquals("男生频道", legacyKinds[0].title)
        assertEquals(null, legacyKinds[0].url)
        assertEquals("/list/1_{{page}}.html", legacyKinds[1].url)
        assertEquals("修真", legacyKinds[2].title)

        val jsonKinds = ExploreService.getExploreKinds(jsonSource.bookSourceUrl, refresh = true)
        assertEquals(3, jsonKinds.size)
        assertEquals(1f, jsonKinds[0].style.layout_flexBasisPercent)
        assertEquals("/rank/hot/{{page}}", jsonKinds[1].url)

        val jsKinds = ExploreService.getExploreKinds(jsSource.bookSourceUrl, refresh = true)
        assertEquals(2, jsKinds.size)
        assertEquals("每日更新", jsKinds[0].title)
        assertEquals("/comic/daily/{{page}}", jsKinds[0].url)

        // Test topSource & disableExploreSource
        assertTrue(ExploreService.topSource(jsSource.bookSourceUrl))
        val afterTop = ExploreService.listExploreSources()
        assertEquals(jsSource.bookSourceUrl, afterTop.sources.first().bookSourceUrl)

        assertTrue(ExploreService.disableExploreSource(jsSource.bookSourceUrl))
        val afterDisable = ExploreService.listExploreSources()
        assertEquals(2, afterDisable.total)
    }

    @Test
    fun `explore HTTP routes return sources, kinds, and shelf state`(@TempDir tempDir: File) = testApplication {
        val cfg = initEnv(tempDir)
        application { legadoServerModule(cfg) }

        val src = BookSource(
            bookSourceUrl = "https://info.example.com",
            bookSourceName = "详情测试源",
            bookSourceGroup = "小说源",
            enabledExplore = true,
            exploreUrl = "全部::/all/{{page}}",
            ruleExplore = ExploreRule(bookList = ".item"),
        )
        appDb.bookSourceDao.insert(src)
        appDb.bookDao.upsert(
            Book(
                bookUrl = "https://info.example.com/book/1",
                origin = src.bookSourceUrl,
                originName = src.bookSourceName,
                name = "星辰变",
                author = "我吃西红柿",
            )
        )

        val sourcesResp = client.get("/api/server/explore/sources")
        assertEquals(HttpStatusCode.OK, sourcesResp.status)
        val sourcesBody = sourcesResp.bodyAsText()
        assertTrue(sourcesBody.contains("详情测试源"))
        assertTrue(sourcesBody.contains("小说源"))

        val kindsResp = client.get("/api/server/explore/kinds?sourceUrl=https://info.example.com")
        assertEquals(HttpStatusCode.OK, kindsResp.status)
        assertTrue(kindsResp.bodyAsText().contains("/all/{{page}}"))

        val info = ExploreService.getBookInfo(
            ExploreBookInfoRequest(
                bookUrl = "https://info.example.com/book/1",
                sourceUrl = src.bookSourceUrl,
                name = "星辰变",
                author = "我吃西红柿",
                originName = src.bookSourceName,
                intro = "修真传奇",
            )
        )
        assertEquals("IN_SHELF", info.shelfState)
        assertEquals("https://info.example.com/book/1", info.shelfBookUrl)
        assertEquals("星辰变", info.book.name)
    }
}
