package io.legado.server

import io.legado.app.data.entities.BookSource
import io.legado.app.model.analyzeRule.AnalyzeRule
import io.legado.server.config.ServerConfig
import io.legado.server.config.ServerRuntime
import io.legado.server.data.AppDbHolder
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class RuleEngineAndSandboxTest {

    companion object {
        @JvmStatic
        @BeforeAll
        fun initEnv(@TempDir tempDir: File) {
            val cfg = ServerConfig(
                dataDir = tempDir,
                authEnabled = false,
                authSecret = "test-secret-0123456789abcdef0123456789abcdef",
            )
            ServerRuntime.init(cfg)
            AppDbHolder.init(ServerRuntime.paths.dbFile)
        }
    }

    @Test
    fun `parses CSS, XPath, JSONPath, and Regex rules accurately`() {
        val html = """
            <html><body>
              <div class="book">
                <h1 id="title">雪中悍刀行</h1>
                <span class="author">烽火戏诸侯</span>
                <ul class="chapters">
                  <li><a href="/c/1">第一章 小二上酒</a></li>
                  <li><a href="/c/2">第二章 剑九黄</a></li>
                </ul>
              </div>
            </body></html>
        """.trimIndent()

        val rule = AnalyzeRule()
        rule.setContent(html, "https://example.com/book/1")
        rule.setRedirectUrl("https://example.com/book/1")

        // CSS / Default Jsoup
        assertEquals("雪中悍刀行", rule.getString(".book #title@text"))
        assertEquals("烽火戏诸侯", rule.getString("class.author@text"))
        val links = rule.getStringList(".chapters li a@href", isUrl = true)
        assertEquals(listOf("https://example.com/c/1", "https://example.com/c/2"), links)

        // XPath
        assertEquals("雪中悍刀行", rule.getString("//h1[@id='title']/text()"))

        // Regex replacement
        assertEquals("烽火", rule.getString("class.author@text##戏诸侯"))

        // JSONPath
        val json = """{"book":{"name":"诡秘之主","chapters":[{"t":"绯红"},{"t":"情况"}]}}"""
        rule.setContent(json)
        assertEquals("诡秘之主", rule.getString("$.book.name"))
        assertEquals(listOf("绯红", "情况"), rule.getStringList("$.book.chapters[*].t"))
    }

    @Test
    fun `executes Rhino JS with java extensions and Hutool Packages`() {
        val source = BookSource(
            bookSourceUrl = "https://example.com",
            bookSourceName = "测试源",
        )
        val rule = AnalyzeRule(source = source)
        rule.setContent("""<div id="k">legado</div>""")

        // JS + built-in java.md5Encode16 & Packages.cn.hutool.crypto.digest.DigestUtil
        val result = rule.getString(
            """
            #k@text
            @js:
            var h = Packages.cn.hutool.crypto.digest.DigestUtil.md5Hex(result);
            result + ":" + h.substring(0, 8) + ":" + java.base64Encode(result);
            """.trimIndent()
        )
        assertTrue(result.startsWith("legado:"), "Unexpected JS output: $result")
        assertTrue(result.endsWith(":bGVnYWRv"), "Base64 via java.* failed: $result")
        assertEquals(3, result.split(":").size)
    }

    @Test
    fun `RhinoClassShutter blocks dangerous JVM and server classes`() {
        val rule = AnalyzeRule()
        rule.setContent("hello")

        assertThrows(Exception::class.java) {
            rule.evalJS("java.lang.Runtime.getRuntime().exec('id')")
        }
        assertThrows(Exception::class.java) {
            rule.evalJS("new java.io.File('/etc/passwd').exists()")
        }
        assertThrows(Exception::class.java) {
            rule.evalJS("Packages.java.sql.DriverManager.getDrivers()")
        }
        assertFalse(com.script.rhino.RhinoClassShutter.visibleToScripts("io.legado.server.config.ServerRuntime"))
        assertFalse(com.script.rhino.RhinoClassShutter.visibleToScripts("io.legado.server.auth.AuthManager"))
        assertThrows(Exception::class.java) {
            rule.evalJS("Packages.io.legado.server.config.ServerRuntime.INSTANCE.getConfig()")
        }
    }
}
