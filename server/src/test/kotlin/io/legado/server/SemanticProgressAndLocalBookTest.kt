package io.legado.server

import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.help.book.ContentProcessor
import io.legado.app.model.localBook.LocalBook
import io.legado.app.utils.GSON
import io.legado.server.config.ServerConfig
import io.legado.server.config.ServerRuntime
import io.legado.server.data.AppDbHolder
import io.legado.server.data.appDb
import io.legado.server.media.ImageProxyService
import io.legado.server.sync.BackupImportExportService
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SemanticProgressAndLocalBookTest {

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
    fun `ReaderChapterSourceParser produces strictly increasing UTF-16 durChapterPos offsets`() {
        val body = """
            第一段文字，清风拂山岗。
            第二段文字，明月照大江。
            第三段包含配图 <img src="https://img.example.com/a.jpg"> 与说明。
        """.trimIndent()

        val book = Book(bookUrl = "test://book", name = "测试书", author = "作者")
        val chapter = BookChapter(url = "test://ch1", title = "第一章 初遇", bookUrl = book.bookUrl, index = 0)
        val webChapter = ContentProcessor.get(book).toSemanticWebChapter(book, chapter, body)

        assertEquals("第一章 初遇", webChapter.title)
        assertEquals(3, webChapter.paragraphs.size)
        assertTrue(webChapter.characterCount > 0)

        var prevEnd = 0
        for (p in webChapter.paragraphs) {
            assertTrue(p.start >= prevEnd, "Paragraph offsets must not overlap: ${p.start} < $prevEnd")
            assertTrue(p.endExclusive > p.start, "Paragraph must have positive UTF-16 length")
            prevEnd = p.endExclusive
        }
        assertTrue(webChapter.paragraphs[2].html.contains("<img"), "Expected img tag preserved")
    }

    @Test
    fun `imports local TXT novel and splits TOC and content accurately`(@TempDir dir: File) {
        val txt = File(dir, "雪山飞狐.txt")
        txt.writeText(
            """
            序章 冰原风雪
            北风卷地白草折，胡天八月即飞雪。

            第一章 商家堡
            商老太冷冷看着门外大雪，手中茶盏未曾晃动半分。
            厅堂之中寂静无声。

            第二章 宝树和尚
            宝树合十微笑，缓缓道出当年旧事。
            """.trimIndent(),
            Charsets.UTF_8,
        )

        val saved = LocalBook.saveBookFile(txt.inputStream(), txt.name)
        val book = LocalBook.importFile(saved)

        assertEquals("雪山飞狐", book.name)
        assertTrue(book.isLocal)
        assertTrue(book.totalChapterNum >= 3, "Expected >=3 chapters, got ${book.totalChapterNum}")

        val chapters = LocalBook.getChapterList(book)
        assertTrue(chapters.any { it.title.contains("第一章") })
        val ch1 = chapters.first { it.title.contains("第一章") }
        val content = LocalBook.getContent(book, ch1)
        assertNotNull(content)
        assertTrue(content!!.contains("商老太"))
    }

    @Test
    fun `imports local Markdown book and renders chapters`(@TempDir dir: File) {
        val md = File(dir, "架构笔记.md")
        md.writeText(
            """
            # 第一章 引言
            这是一段 **Markdown** 正文。

            # 第二章 实现细节
            这里记录了核心同步协议。
            """.trimIndent(),
            Charsets.UTF_8,
        )
        val saved = LocalBook.saveBookFile(md.inputStream(), md.name)
        val book = LocalBook.importFile(saved)
        val chapters = LocalBook.getChapterList(book)
        assertEquals(2, chapters.size)
        val content = LocalBook.getContent(book, chapters[1])
        assertNotNull(content)
        assertTrue(content!!.contains("核心同步协议"))
    }

    @Test
    fun `imports minimal valid EPUB archive via pure-JVM core-book`(@TempDir dir: File) {
        val epub = File(dir, "最小测试书.epub")
        createMinimalEpub(epub)
        val saved = LocalBook.saveBookFile(epub.inputStream(), epub.name)
        val book = LocalBook.importFile(saved)

        assertEquals("最小测试EPUB", book.name)
        assertEquals("测试作者", book.author)
        val chapters = LocalBook.getChapterList(book)
        assertEquals(1, chapters.size)
        val content = LocalBook.getContent(book, chapters[0])
        assertNotNull(content)
        assertTrue(content!!.contains("这是纯 JVM 解析出来的 EPUB 正文内容"))
    }

    @Test
    fun `backup restore preserves and heals server cover when Android path is imported`(@TempDir dir: File) = runBlocking {
        val bookUrl = "content://com.android.externalstorage.documents/tree/primary/document/test_cover.epub"
        val coverFile = LocalBook.cachedLocalCoverFile(bookUrl)
        coverFile.parentFile?.mkdirs()
        // Minimal valid JPEG magic header bytes
        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10)
        coverFile.writeBytes(fakeJpeg)

        val existing = Book(
            bookUrl = bookUrl,
            origin = "webDav::https://dav.example.com/books/test_cover.epub",
            originName = "test_cover.epub",
            name = "封面防丢测试",
            author = "作者",
            coverUrl = coverFile.absolutePath,
        ).also { it.upType() }
        appDb.bookDao.upsert(existing)

        // Build a backup.zip whose bookshelf.json overwrites coverUrl with an unreachable Android path
        val androidPath = "/storage/emulated/0/Android/data/io.legato.kazusa/files/covers/${coverFile.nameWithoutExtension}.jpg"
        val incomingFromAndroid = existing.copy(coverUrl = androidPath)
        val backupZip = File(dir, "backup-test.zip")
        ZipOutputStream(backupZip.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("bookshelf.json"))
            zos.write(GSON.toJson(listOf(incomingFromAndroid)).toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        BackupImportExportService.importBackupZip(backupZip)
        val afterRestore = appDb.bookDao.getBook(bookUrl)
        assertNotNull(afterRestore)
        assertEquals(coverFile.absolutePath, afterRestore!!.coverUrl)

        // Even a stale request for the Android cover path self-heals and returns the cached cover bytes
        val payload = ImageProxyService.getCover(androidPath)
        assertNotNull(payload)
        assertEquals("image/jpeg", payload!!.contentType)
        assertArrayEquals(fakeJpeg, payload.bytes)
    }

    private fun createMinimalEpub(dest: File) {
        ZipOutputStream(dest.outputStream()).use { zos ->
            fun add(name: String, text: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(text.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            add("mimetype", "application/epub+zip")
            add(
                "META-INF/container.xml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles>
                    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                  </rootfiles>
                </container>
                """.trimIndent(),
            )
            add(
                "OEBPS/content.opf",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="2.0" unique-identifier="BookId">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:title>最小测试EPUB</dc:title>
                    <dc:creator>测试作者</dc:creator>
                    <dc:language>zh</dc:language>
                    <dc:identifier id="BookId">urn:uuid:12345</dc:identifier>
                  </metadata>
                  <manifest>
                    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                    <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
                  </manifest>
                  <spine toc="ncx">
                    <itemref idref="ch1"/>
                  </spine>
                </package>
                """.trimIndent(),
            )
            add(
                "OEBPS/toc.ncx",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
                  <head><meta name="dtb:uid" content="urn:uuid:12345"/></head>
                  <docTitle><text>最小测试EPUB</text></docTitle>
                  <navMap>
                    <navPoint id="np1" playOrder="1">
                      <navLabel><text>第一章 启程</text></navLabel>
                      <content src="ch1.xhtml"/>
                    </navPoint>
                  </navMap>
                </ncx>
                """.trimIndent(),
            )
            add(
                "OEBPS/ch1.xhtml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <html xmlns="http://www.w3.org/1999/xhtml">
                  <head><title>第一章 启程</title></head>
                  <body>
                    <h1>第一章 启程</h1>
                    <p>这是纯 JVM 解析出来的 EPUB 正文内容。</p>
                  </body>
                </html>
                """.trimIndent(),
            )
        }
    }
}
