package io.legado.app.model.localBook

import io.legado.app.constant.AppLog
import io.legado.app.constant.BookType
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.lib.webdav.Authorization
import io.legado.app.lib.webdav.WebDav
import io.legado.app.model.analyzeRule.CustomUrl
import io.legado.app.utils.EncodingDetect
import io.legado.app.utils.HtmlFormatter
import io.legado.app.utils.MD5Utils
import io.legado.app.utils.UrlUtil
import io.legado.app.utils.normalizeFileName
import io.legado.server.config.ServerRuntime
import io.legado.server.data.appDb
import io.legado.server.sync.ExternalWebDavSyncService
import kotlinx.coroutines.runBlocking
import me.ag2s.epublib.domain.EpubBook
import me.ag2s.epublib.domain.Resource
import me.ag2s.epublib.domain.TOCReference
import me.ag2s.epublib.epub.EpubReader
import me.ag2s.umdlib.umd.UmdReader
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.html.HtmlGenerator
import org.intellij.markdown.parser.MarkdownParser
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

object LocalBook {

    private val defaultTxtTocPatterns = listOf(
        Regex("""^[\s　]*(第[零一二三四五六七八九十百千万〇两\d]+[章节回卷集部篇][^\r\n]{0,40})$"""),
        Regex("""^[\s　]*([卷集部篇][零一二三四五六七八九十百千万\d]+[^\r\n]{0,30})$"""),
        Regex("""^[\s　]*(Chapter\s+\d+[^\r\n]{0,50})$""", RegexOption.IGNORE_CASE),
        Regex("""^[\s　]*(\d{1,5}[、.．\s]+[^\r\n]{1,35})$"""),
        Regex("""^[\s　]*(楔子|序章|序言|前言|引言|尾声|后记|番外[^\r\n]{0,30})$"""),
    )

    fun saveBookFile(inputStream: InputStream, fileName: String): File {
        val safeName = fileName.substringAfterLast('/').substringAfterLast('\\').normalizeFileName()
        val dest = File(ServerRuntime.paths.booksDir, safeName)
        dest.parentFile?.mkdirs()
        dest.outputStream().use { out -> inputStream.copyTo(out) }
        return dest
    }

    fun importFile(file: File): Book {
        require(file.isFile) { "本地书籍文件不存在: ${file.absolutePath}" }
        val fileName = file.name
        val baseName = fileName.substringBeforeLast('.')
        val existing = appDb.bookDao.getBook(file.absolutePath)
        val book = existing ?: Book(
            bookUrl = file.absolutePath,
            origin = BookType.localTag,
            originName = fileName,
            name = baseName,
            author = "本地书籍",
            type = BookType.text or BookType.local,
            canUpdate = false,
            latestChapterTime = file.lastModified(),
        )
        book.originName = fileName
        book.type = book.type or BookType.local or BookType.text

        when {
            book.isEpub -> enrichEpubMetadata(file, book)
            book.isUmd -> enrichUmdMetadata(file, book)
            book.isTxt -> book.charset = EncodingDetect.getEncode(file)
            book.isMarkdown -> book.charset = EncodingDetect.getEncode(file)
            book.isMobi -> enrichMobiMetadata(file, book)
        }

        val chapters = getChapterList(book)
        book.totalChapterNum = chapters.size
        book.latestChapterTitle = chapters.lastOrNull()?.title
        if (book.durChapterTitle.isNullOrBlank()) {
            book.durChapterTitle = chapters.firstOrNull()?.title
        }
        appDb.bookDao.upsert(book)
        appDb.bookChapterDao.replaceChapters(book.bookUrl, chapters)
        return book
    }

    private val downloadLocks = ConcurrentHashMap<String, Any>()

    private fun safeBookFileName(rawName: String): String {
        return rawName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace("..", "_")
            .trim()
            .ifBlank { "book.epub" }
    }

    private fun encodeRemoteWebDavUrl(rawUrl: String): String {
        val clean = CustomUrl(rawUrl).getUrl()
            .replace("davs://", "https://")
            .replace("dav://", "http://")
        val schemeEnd = clean.indexOf("://")
        val pathStart = clean.indexOf('/', if (schemeEnd >= 0) schemeEnd + 3 else 0)
        if (pathStart < 0) return clean
        val authority = clean.substring(0, pathStart)
        val pathPart = clean.substring(pathStart)
        val encodedPath = pathPart.split('/').joinToString("/") { seg ->
            if (seg.isEmpty()) "" else {
                val decoded = runCatching {
                    URLDecoder.decode(seg.replace("+", "%2B"), StandardCharsets.UTF_8)
                }.getOrDefault(seg)
                UrlUtil.replaceReservedChar(decoded)
            }
        }
        return authority + encodedPath
    }

    private fun findLocalBookOnDisk(book: Book): File? {
        if (!book.bookUrl.startsWith("content://", ignoreCase = true) &&
            !book.bookUrl.startsWith("http://", ignoreCase = true) &&
            !book.bookUrl.startsWith("https://", ignoreCase = true)
        ) {
            val direct = File(book.bookUrl)
            if (direct.isFile) return direct
        }
        if (book.originName.isNotBlank()) {
            val rawSafe = safeBookFileName(book.originName)
            val normSafe = book.originName.substringAfterLast('/').substringAfterLast('\\').normalizeFileName()
            val candidates = linkedSetOf(rawSafe, normSafe)
            for (name in candidates) {
                val inBooks = File(ServerRuntime.paths.booksDir, name)
                if (inBooks.isFile) return inBooks
                val inWebDavBooks = File(ServerRuntime.paths.webDavRootDir, "${ServerRuntime.config.webDavDefaultDir}/books/$name")
                if (inWebDavBooks.isFile) return inWebDavBooks
                val inWebDavRootBooks = File(ServerRuntime.paths.webDavRootDir, "books/$name")
                if (inWebDavRootBooks.isFile) return inWebDavRootBooks
            }
        }
        return null
    }

    fun resolveBookFile(book: Book, autoDownload: Boolean = true): File? {
        findLocalBookOnDisk(book)?.let { return it }
        if (!autoDownload) return null
        return downloadRemoteBookIfAvailable(book)
    }

    private fun downloadRemoteBookIfAvailable(book: Book): File? {
        val lockKey = book.originName.ifBlank { book.bookUrl }
        val lock = downloadLocks.computeIfAbsent(lockKey) { Any() }
        synchronized(lock) {
            findLocalBookOnDisk(book)?.let { return it }

            val remoteUrls = ArrayList<String>()
            book.getRemoteUrl()?.let { remoteUrls.add(it) }
            val ext = ServerRuntime.externalWebDavConfig
            if (ext.isConfigured && book.originName.isNotBlank()) {
                val fallback = "${ExternalWebDavSyncService.buildRootUrl(ext)}books/${book.originName}"
                if (fallback !in remoteUrls) remoteUrls.add(fallback)
            }
            if (remoteUrls.isEmpty()) return null

            val auth = when {
                ext.isConfigured -> Authorization(ext.account.trim(), ext.password)
                ServerRuntime.config.authEnabled -> Authorization(
                    ServerRuntime.config.authUsername,
                    ServerRuntime.config.authPassword,
                )
                else -> Authorization("", "")
            }

            val fileName = safeBookFileName(book.originName.ifBlank { "${book.name}.epub" })
            val dest = File(ServerRuntime.paths.booksDir, fileName)
            val tmp = File(ServerRuntime.paths.booksDir, "$fileName.downloading")
            dest.parentFile?.mkdirs()

            for (rawRemote in remoteUrls) {
                val encodedUrl = encodeRemoteWebDavUrl(rawRemote)
                val ok = runCatching {
                    AppLog.put("正在从 WebDAV 自动拉取书籍文件: $fileName ($rawRemote)")
                    runBlocking {
                        WebDav(encodedUrl, auth).downloadTo(tmp.absolutePath, replaceExisting = true)
                    }
                    if (tmp.isFile && tmp.length() > 0) {
                        if (dest.exists()) dest.delete()
                        if (!tmp.renameTo(dest)) {
                            tmp.copyTo(dest, overwrite = true)
                            tmp.delete()
                        }
                        AppLog.put("WebDAV 书籍拉取完成: $fileName (${dest.length()} bytes)")
                        true
                    } else {
                        tmp.delete()
                        false
                    }
                }.onFailure {
                    tmp.delete()
                    AppLog.put("从 WebDAV 下载书籍失败 ($rawRemote): ${it.message}", it)
                }.getOrDefault(false)

                if (ok && dest.isFile) {
                    if (ensureLocalCover(book, autoDownload = false, preResolvedFile = dest) != null) {
                        appDb.bookDao.update(book)
                    }
                    return dest
                }
            }
            return null
        }
    }

    fun isReachableCoverPath(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val trimmed = path.trim()
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("data:", ignoreCase = true)
        ) {
            return true
        }
        return File(trimmed).isFile
    }

    fun cachedLocalCoverFile(bookUrl: String): File {
        return File(ServerRuntime.paths.coverCacheDir, "${MD5Utils.md5Encode16(bookUrl)}.img")
    }

    /**
     * Ensures a local / WebDAV book has a reachable server-side cover path instead of an
     * unreachable Android path like `/storage/emulated/0/Android/data/...`.
     */
    fun ensureLocalCover(
        book: Book,
        autoDownload: Boolean = false,
        preResolvedFile: File? = null,
    ): String? {
        if (!book.isLocal && !book.origin.startsWith("webDav::", ignoreCase = true)) {
            return book.coverUrl?.takeIf { isReachableCoverPath(it) }
        }
        // Drop unreachable Android customCoverUrl so valid coverUrl is not shadowed
        if (!book.customCoverUrl.isNullOrBlank() && !isReachableCoverPath(book.customCoverUrl)) {
            book.customCoverUrl = null
        }
        if (isReachableCoverPath(book.coverUrl)) {
            return book.coverUrl
        }

        // 1. Check already-extracted deterministic cover cache by bookUrl MD5-16
        val deterministic = cachedLocalCoverFile(book.bookUrl)
        if (deterministic.isFile && deterministic.length() > 0) {
            book.coverUrl = deterministic.absolutePath
            return book.coverUrl
        }

        // 2. Also check if Android cover filename stem matches an existing `.img` in coverCacheDir
        val androidStem = book.coverUrl
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.substringBeforeLast('.')
            ?.takeIf { it.isNotBlank() }
        if (androidStem != null) {
            val byStem = File(ServerRuntime.paths.coverCacheDir, "$androidStem.img")
            if (byStem.isFile && byStem.length() > 0) {
                book.coverUrl = byStem.absolutePath
                return book.coverUrl
            }
        }

        // 3. Extract cover from local/cached EPUB file (or download if autoDownload = true)
        val file = preResolvedFile ?: resolveBookFile(book, autoDownload = autoDownload) ?: return null
        if (book.isEpub && file.isFile) {
            extractEpubCoverOnly(file, book)
            if (isReachableCoverPath(book.coverUrl)) {
                return book.coverUrl
            }
        }
        return null
    }

    fun healAllLocalCovers() {
        runCatching {
            appDb.bookDao.all.forEach { book ->
                val prevCover = book.coverUrl
                val prevCustom = book.customCoverUrl
                val resolved = ensureLocalCover(book, autoDownload = false)
                if (resolved != null && (book.coverUrl != prevCover || book.customCoverUrl != prevCustom)) {
                    appDb.bookDao.update(book)
                }
            }
        }.onFailure {
            AppLog.putDebug("修复本地书籍封面时出错: ${it.message}", it)
        }
    }

    private fun extractEpubCoverOnly(file: File, book: Book) {
        runCatching {
            ZipFile(file).use { zf ->
                val epub = EpubReader().readEpubLazy(zf, "UTF-8")
                epub.coverImage?.let { cover ->
                    val coverFile = cachedLocalCoverFile(book.bookUrl)
                    coverFile.parentFile?.mkdirs()
                    coverFile.writeBytes(cover.data)
                    book.coverUrl = coverFile.absolutePath
                }
            }
        }
    }

    fun getChapterList(book: Book): List<BookChapter> {
        val file = resolveBookFile(book) ?: throw IllegalStateException(
            if (book.getRemoteUrl() != null && !ServerRuntime.externalWebDavConfig.isConfigured) {
                "该书为 WebDAV 云端书籍（${book.originName}），请先在「同步传书」配置外部 WebDAV 或上传该电子书文件"
            } else {
                "找不到本地/云端书籍文件: ${book.originName}"
            }
        )
        if (!isReachableCoverPath(book.coverUrl)) {
            if (ensureLocalCover(book, autoDownload = false, preResolvedFile = file) != null) {
                runCatching { appDb.bookDao.update(book) }
            }
        }
        val chapters = when {
            book.isEpub -> parseEpubChapters(file, book)
            book.isUmd -> parseUmdChapters(file, book)
            book.isMarkdown -> parseMarkdownChapters(file, book)
            book.isMobi -> parseMobiChapters(file, book)
            else -> parseTxtChapters(file, book)
        }
        book.totalChapterNum = chapters.size
        book.latestChapterTitle = chapters.lastOrNull()?.title
        return chapters
    }

    fun getContent(book: Book, chapter: BookChapter): String? {
        val file = resolveBookFile(book) ?: return null
        return when {
            book.isEpub -> getEpubContent(file, book, chapter)
            book.isUmd -> getUmdContent(file, chapter)
            book.isMarkdown -> getMarkdownContent(file, book, chapter)
            book.isMobi -> getMobiContent(file, chapter)
            else -> getTxtContent(file, book, chapter)
        }
    }

    fun getEmbeddedImage(book: Book, src: String): Pair<ByteArray, String>? {
        val file = resolveBookFile(book) ?: return null
        if (!book.isEpub) return null
        val cleanHref = src.removePrefix("/").substringBefore("?").substringBefore("#")
        return runCatching {
            ZipFile(file).use { zf ->
                val epub = EpubReader().readEpubLazy(zf, "UTF-8")
                if (cleanHref.equals("cover.jpeg", ignoreCase = true) && epub.coverImage != null) {
                    val c = epub.coverImage!!
                    return@use c.data to (c.mediaType?.name ?: "image/jpeg")
                }
                val res = epub.resources.getByHref(cleanHref)
                    ?: epub.resources.all.firstOrNull { it.href.endsWith(cleanHref, ignoreCase = true) }
                    ?: return@use null
                val mime = res.mediaType?.name ?: guessMimeType(cleanHref)
                res.data to mime
            }
        }.getOrNull()
    }

    // ---- TXT ----
    private fun parseTxtChapters(file: File, book: Book): List<BookChapter> {
        val csName = book.charset?.takeIf { it.isNotBlank() } ?: EncodingDetect.getEncode(file).also { book.charset = it }
        val cs = runCatching { Charset.forName(csName) }.getOrDefault(Charsets.UTF_8)
        val rawBytes = file.readBytes()
        val text = String(rawBytes, cs)

        // Pick best matching rule from DB or built-in defaults
        val customPatterns = runCatching {
            appDb.txtTocRuleDao.enabled.mapNotNull { rule ->
                runCatching { Regex(rule.chapterRule, RegexOption.MULTILINE) }.getOrNull()
            }
        }.getOrDefault(emptyList())

        val candidatePatterns = customPatterns + defaultTxtTocPatterns.map {
            Regex(it.pattern, setOf(RegexOption.MULTILINE) + it.options)
        }

        var bestMatches: List<MatchResult> = emptyList()
        for (pattern in candidatePatterns) {
            val matches = pattern.findAll(text).toList()
            if (matches.size > bestMatches.size) {
                bestMatches = matches
                if (matches.size >= 5) break
            }
        }

        val chapters = ArrayList<BookChapter>()
        if (bestMatches.isEmpty()) {
            // Split into fixed ~15,000 char chunks if no chapter headings detected
            val chunkSize = 15000
            var start = 0
            var idx = 0
            while (start < text.length) {
                var end = minOf(start + chunkSize, text.length)
                if (end < text.length) {
                    val nl = text.indexOf('\n', end)
                    if (nl in end..(end + 1000)) end = nl + 1
                }
                chapters.add(
                    BookChapter(
                        bookUrl = book.bookUrl,
                        url = "txt://$idx",
                        title = if (idx == 0 && end >= text.length) book.name else "第 ${idx + 1} 节",
                        index = idx,
                        start = start.toLong(),
                        end = end.toLong(),
                    )
                )
                start = end
                idx++
            }
            return chapters
        }

        // Optional preface before first chapter match
        val firstStart = bestMatches.first().range.first
        if (firstStart > 20) {
            chapters.add(
                BookChapter(
                    bookUrl = book.bookUrl,
                    url = "txt://preface",
                    title = "前言",
                    index = 0,
                    start = 0L,
                    end = firstStart.toLong(),
                )
            )
        }
        for (i in bestMatches.indices) {
            val m = bestMatches[i]
            val start = m.range.first
            val end = if (i + 1 < bestMatches.size) bestMatches[i + 1].range.first else text.length
            val title = m.value.trim().take(120)
            val idx = chapters.size
            chapters.add(
                BookChapter(
                    bookUrl = book.bookUrl,
                    url = "txt://$idx",
                    title = title,
                    index = idx,
                    start = start.toLong(),
                    end = end.toLong(),
                )
            )
        }
        return chapters
    }

    private fun getTxtContent(file: File, book: Book, chapter: BookChapter): String {
        val csName = book.charset?.takeIf { it.isNotBlank() } ?: EncodingDetect.getEncode(file)
        val cs = runCatching { Charset.forName(csName) }.getOrDefault(Charsets.UTF_8)
        val text = String(file.readBytes(), cs)
        val start = (chapter.start ?: 0L).toInt().coerceIn(0, text.length)
        val end = (chapter.end ?: text.length.toLong()).toInt().coerceIn(start, text.length)
        return text.substring(start, end)
    }

    // ---- EPUB ----
    private fun enrichEpubMetadata(file: File, book: Book) {
        runCatching {
            ZipFile(file).use { zf ->
                val epub = EpubReader().readEpubLazy(zf, "UTF-8")
                epub.title?.takeIf { it.isNotBlank() }?.let { book.name = it }
                epub.metadata.authors?.firstOrNull()?.let { a ->
                    val authorName = listOfNotNull(a.firstname, a.lastname)
                        .filter { it.isNotBlank() }.joinToString(" ").trim()
                    if (authorName.isNotBlank()) book.author = authorName
                }
                epub.metadata.descriptions?.firstOrNull()?.takeIf { it.isNotBlank() }?.let {
                    book.intro = HtmlFormatter.formatDisplayText(it)
                }
                epub.coverImage?.let { cover ->
                    val coverFile = File(ServerRuntime.paths.coverCacheDir, "${MD5Utils.md5Encode16(book.bookUrl)}.img")
                    coverFile.writeBytes(cover.data)
                    book.coverUrl = coverFile.absolutePath
                }
            }
        }.onFailure { AppLog.putDebug("EPUB metadata error: ${it.message}", it) }
    }

    private fun parseEpubChapters(file: File, book: Book): List<BookChapter> {
        val chapters = ArrayList<BookChapter>()
        ZipFile(file).use { zf ->
            val epub: EpubBook = EpubReader().readEpubLazy(zf, "UTF-8")
            val tocRefs = epub.tableOfContents?.tocReferences.orEmpty()
            if (tocRefs.isNotEmpty()) {
                // Match upstream EpubFile.parseFirstPage so chapter indices align 1:1 with Android Legado
                val contents = epub.contents.orEmpty()
                val firstRef = tocRefs.firstOrNull { it.resource != null }
                if (firstRef != null) {
                    val firstHref = firstRef.completeHref.substringBeforeLast('#')
                    for (content in contents) {
                        if (!content.mediaType.toString().contains("htm", ignoreCase = true)) continue
                        if (firstHref == content.href) break
                        var title = content.title.orEmpty()
                        if (title.isBlank()) {
                            val t = runCatching {
                                Jsoup.parse(String(content.data, Charsets.UTF_8))
                                    .getElementsByTag("title").firstOrNull()?.text().orEmpty()
                            }.getOrDefault("")
                            title = t.ifBlank { "--卷首--" }
                        }
                        val frag = content.href.substringAfter('#', "").takeIf { it.isNotEmpty() }
                        val ch = BookChapter(
                            bookUrl = book.bookUrl,
                            url = content.href,
                            baseUrl = content.href.substringBefore('#'),
                            title = title,
                            startFragmentId = frag,
                        )
                        chapters.lastOrNull()?.apply {
                            endFragmentId = ch.startFragmentId
                            putVariable("nextUrl", ch.url)
                        }
                        chapters.add(ch)
                    }
                }

                // Match upstream EpubFile.parseMenu
                fun flatten(refs: List<TOCReference>, level: Int, parentPath: List<Int>) {
                    refs.forEachIndexed { refIndex, ref ->
                        val children = ref.children.orEmpty()
                        val path = parentPath + refIndex
                        val href = ref.resource?.let { ref.completeHref }
                        val ch = BookChapter(
                            bookUrl = book.bookUrl,
                            url = href ?: "epub-toc://${path.joinToString("/")}",
                            baseUrl = href?.substringBefore('#') ?: "",
                            title = ref.title?.trim()?.ifBlank { "第 ${chapters.size + 1} 章" } ?: "第 ${chapters.size + 1} 章",
                            isVolume = children.isNotEmpty() || ref.resource == null,
                            tocLevel = level,
                            startFragmentId = ref.fragmentId?.takeIf { it.isNotBlank() },
                        )
                        if (ref.resource == null) {
                            ch.putVariable("epubTocContainer", "true")
                        } else {
                            chapters.lastOrNull { !it.url.startsWith("epub-toc://") }?.apply {
                                endFragmentId = ch.startFragmentId
                                putVariable("nextUrl", ch.url)
                            }
                        }
                        chapters.add(ch)
                        if (children.isNotEmpty()) flatten(children, level + 1, path)
                    }
                }
                flatten(tocRefs, 0, emptyList())
                chapters.forEachIndexed { idx, ch -> ch.index = idx }
            } else {
                epub.spine.spineReferences.forEachIndexed { idx, ref ->
                    val res = ref.resource ?: return@forEachIndexed
                    var title = res.title.orEmpty()
                    if (title.isBlank()) {
                        title = runCatching {
                            Jsoup.parse(String(res.data, Charsets.UTF_8))
                                .getElementsByTag("title").firstOrNull()?.text().orEmpty()
                        }.getOrDefault("")
                    }
                    val ch = BookChapter(
                        bookUrl = book.bookUrl,
                        url = res.href,
                        baseUrl = res.href,
                        title = title.ifBlank { if (idx == 0) "封面" else "第 ${idx + 1} 章" },
                        index = idx,
                    )
                    chapters.lastOrNull()?.putVariable("nextUrl", ch.url)
                    chapters.add(ch)
                }
            }
        }
        return chapters
    }

    private fun getEpubContent(file: File, book: Book, chapter: BookChapter): String? {
        if (chapter.url.startsWith("epub-toc://")) return chapter.title
        return ZipFile(file).use { zf ->
            val epub = EpubReader().readEpubLazy(zf, "UTF-8")
            val curHref = chapter.url.substringBefore('#').ifBlank { chapter.baseUrl }
            val nextUrl = chapter.getVariable("nextUrl")
            val nextHref = nextUrl.substringBefore('#').ifBlank { null }
            val startFrag = chapter.startFragmentId?.takeIf { it.isNotBlank() }
            val endFrag = chapter.endFragmentId?.takeIf { it.isNotBlank() }

            val contents = epub.contents.orEmpty()
            val bodies = ArrayList<String>()
            var started = false

            fun extractBody(res: Resource, sFrag: String?, eFrag: String?): String {
                if (res.href.contains("titlepage.xhtml", ignoreCase = true) ||
                    res.href.contains("cover", ignoreCase = true)
                ) {
                    if (epub.coverImage != null) {
                        return "<img src=\"cover.jpeg\" />"
                    }
                }
                val doc = Jsoup.parse(String(res.data, Charsets.UTF_8))
                val body = doc.body()
                body.select("script, style, title").remove()
                cutBodyByFragments(body, sFrag, eFrag)
                val baseDir = res.href.substringBeforeLast('/', "")
                body.select("image").forEach { img ->
                    val xlink = img.attr("xlink:href").ifBlank { img.attr("href") }
                    img.tagName("img", Parser.NamespaceHtml)
                    if (xlink.isNotBlank()) img.attr("src", xlink)
                }
                body.select("img[src]").forEach { img ->
                    val rawSrc = img.attr("src").trim()
                    if (!rawSrc.startsWith("http", ignoreCase = true) && !rawSrc.startsWith("data:")) {
                        img.attr("src", resolveRelativePath(baseDir, rawSrc))
                    }
                }
                return HtmlFormatter.formatKeepImg(body.html())
            }

            for (res in contents) {
                if (!started) {
                    if (!res.href.equals(curHref, ignoreCase = true)) continue
                    started = true
                    bodies.add(extractBody(res, startFrag, endFrag))
                    if (nextHref != null && res.href.equals(nextHref, ignoreCase = true)) break
                    if (nextHref == null) break
                    continue
                }
                if (nextHref != null && res.href.equals(nextHref, ignoreCase = true)) {
                    if (endFrag != null) {
                        bodies.add(extractBody(res, null, endFrag))
                    }
                    break
                }
                bodies.add(extractBody(res, null, null))
            }

            if (bodies.isEmpty()) {
                val res = epub.resources.getByHref(curHref)
                    ?: epub.resources.all.firstOrNull { it.href.equals(curHref, ignoreCase = true) }
                    ?: return@use null
                bodies.add(extractBody(res, startFrag, endFrag))
            }
            bodies.filter { it.isNotBlank() }.joinToString("\n")
        }
    }

    private fun cutBodyByFragments(body: Element, startId: String?, endId: String?) {
        if (startId != null) {
            val startEl = body.getElementById(startId)
            if (startEl != null) {
                var cur: Element? = startEl
                while (cur != null && cur != body) {
                    var prev = cur.previousSibling()
                    while (prev != null) {
                        val toRemove = prev
                        prev = prev.previousSibling()
                        toRemove.remove()
                    }
                    cur = cur.parent()
                }
            }
        }
        if (endId != null) {
            val endEl = body.getElementById(endId)
            if (endEl != null) {
                var cur: Element? = endEl
                while (cur != null && cur != body) {
                    var next = cur.nextSibling()
                    while (next != null) {
                        val toRemove = next
                        next = next.nextSibling()
                        toRemove.remove()
                    }
                    cur = cur.parent()
                }
                endEl.remove()
            }
        }
    }

    private fun resolveRelativePath(baseDir: String, relative: String): String {
        val combined = if (baseDir.isEmpty() || relative.startsWith("/")) {
            relative.trimStart('/')
        } else {
            "$baseDir/$relative"
        }
        val parts = ArrayDeque<String>()
        combined.split('/').forEach { seg ->
            when (seg) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(seg)
            }
        }
        return parts.joinToString("/")
    }

    // ---- UMD ----
    private fun enrichUmdMetadata(file: File, book: Book) {
        runCatching {
            file.inputStream().use { ins ->
                val umd = UmdReader().read(ins)
                umd.header?.title?.takeIf { it.isNotBlank() }?.let { book.name = it }
                umd.header?.author?.takeIf { it.isNotBlank() }?.let { book.author = it }
            }
        }
    }

    private fun parseUmdChapters(file: File, book: Book): List<BookChapter> {
        return file.inputStream().use { ins ->
            val umd = UmdReader().read(ins)
            val count = umd.chapters?.titles?.size ?: 0
            (0 until count).map { idx ->
                val title = runCatching { umd.chapters.getTitle(idx) }.getOrNull().orEmpty()
                BookChapter(
                    bookUrl = book.bookUrl,
                    url = "umd://$idx",
                    title = title.ifBlank { "第 ${idx + 1} 章" },
                    index = idx,
                )
            }
        }
    }

    private fun getUmdContent(file: File, chapter: BookChapter): String? {
        return file.inputStream().use { ins ->
            val umd = UmdReader().read(ins)
            umd.chapters?.getContentString(chapter.index)
        }
    }

    // ---- Markdown ----
    private fun parseMarkdownChapters(file: File, book: Book): List<BookChapter> {
        val cs = runCatching { Charset.forName(book.charset ?: EncodingDetect.getEncode(file)) }
            .getOrDefault(Charsets.UTF_8)
        val text = String(file.readBytes(), cs)
        val headingRegex = Regex("""^(#{1,3})\s+(.+)$""", RegexOption.MULTILINE)
        val matches = headingRegex.findAll(text).toList()
        if (matches.isEmpty()) {
            return listOf(
                BookChapter(
                    bookUrl = book.bookUrl,
                    url = "md://0",
                    title = book.name,
                    index = 0,
                    start = 0L,
                    end = text.length.toLong(),
                )
            )
        }
        val list = ArrayList<BookChapter>()
        matches.forEachIndexed { idx, m ->
            val start = m.range.first
            val end = if (idx + 1 < matches.size) matches[idx + 1].range.first else text.length
            list.add(
                BookChapter(
                    bookUrl = book.bookUrl,
                    url = "md://$idx",
                    title = m.groupValues[2].trim(),
                    index = idx,
                    tocLevel = (m.groupValues[1].length - 1).coerceAtLeast(0),
                    start = start.toLong(),
                    end = end.toLong(),
                )
            )
        }
        return list
    }

    private fun getMarkdownContent(file: File, book: Book, chapter: BookChapter): String {
        val cs = runCatching { Charset.forName(book.charset ?: EncodingDetect.getEncode(file)) }
            .getOrDefault(Charsets.UTF_8)
        val text = String(file.readBytes(), cs)
        val start = (chapter.start ?: 0L).toInt().coerceIn(0, text.length)
        val end = (chapter.end ?: text.length.toLong()).toInt().coerceIn(start, text.length)
        val mdSlice = text.substring(start, end)
        val flavour = GFMFlavourDescriptor()
        val tree = MarkdownParser(flavour).buildMarkdownTreeFromString(mdSlice)
        val html = HtmlGenerator(mdSlice, tree, flavour).generateHtml()
        return HtmlFormatter.formatKeepImg(html)
    }

    // ---- MOBI / AZW3 (PalmDOC pure JVM reader) ----
    private fun enrichMobiMetadata(file: File, book: Book) {
        runCatching {
            val mobiText = extractMobiPlainText(file)
            if (mobiText.isNotEmpty() && book.name.isBlank()) {
                book.name = file.nameWithoutExtension
            }
        }
    }

    private fun parseMobiChapters(file: File, book: Book): List<BookChapter> {
        val text = extractMobiPlainText(file)
        if (text.isBlank()) {
            return listOf(BookChapter(bookUrl = book.bookUrl, url = "mobi://0", title = book.name, index = 0))
        }
        val chunkSize = 12000
        val chapters = ArrayList<BookChapter>()
        var start = 0
        var idx = 0
        while (start < text.length) {
            var end = minOf(start + chunkSize, text.length)
            if (end < text.length) {
                val nl = text.indexOf('\n', end)
                if (nl in end..(end + 800)) end = nl + 1
            }
            chapters.add(
                BookChapter(
                    bookUrl = book.bookUrl,
                    url = "mobi://$idx",
                    title = "第 ${idx + 1} 节",
                    index = idx,
                    start = start.toLong(),
                    end = end.toLong(),
                )
            )
            start = end
            idx++
        }
        return chapters
    }

    private fun getMobiContent(file: File, chapter: BookChapter): String {
        val text = extractMobiPlainText(file)
        val start = (chapter.start ?: 0L).toInt().coerceIn(0, text.length)
        val end = (chapter.end ?: text.length.toLong()).toInt().coerceIn(start, text.length)
        return text.substring(start, end)
    }

    private fun extractMobiPlainText(file: File): String {
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(78)
                raf.readFully(header)
                val buf = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
                val numRecords = buf.getShort(76).toInt() and 0xFFFF
                if (numRecords <= 1) return@use ""
                val offsets = IntArray(numRecords)
                for (i in 0 until numRecords) {
                    offsets[i] = raf.readInt()
                    raf.skipBytes(4)
                }
                raf.seek(offsets[0].toLong())
                val rec0Len = offsets[1] - offsets[0]
                val rec0 = ByteArray(rec0Len)
                raf.readFully(rec0)
                val rec0Buf = ByteBuffer.wrap(rec0).order(ByteOrder.BIG_ENDIAN)
                val compression = rec0Buf.getShort(0).toInt() and 0xFFFF
                val textRecordCount = rec0Buf.getShort(8).toInt() and 0xFFFF
                val out = java.io.ByteArrayOutputStream()
                val limit = minOf(textRecordCount, numRecords - 1)
                for (i in 1..limit) {
                    val recStart = offsets[i]
                    val recEnd = if (i + 1 < numRecords) offsets[i + 1] else file.length().toInt()
                    if (recEnd <= recStart) continue
                    val data = ByteArray(recEnd - recStart)
                    raf.seek(recStart.toLong())
                    raf.readFully(data)
                    when (compression) {
                        1 -> out.write(data)
                        2 -> out.write(decompressPalmDoc(data))
                        else -> out.write(data)
                    }
                }
                val html = String(out.toByteArray(), Charsets.UTF_8)
                HtmlFormatter.formatDisplayText(html)
            }
        }.getOrDefault("")
    }

    private fun decompressPalmDoc(input: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(input.size * 2)
        var i = 0
        while (i < input.size) {
            val c = input[i++].toInt() and 0xFF
            when {
                c == 0 || c in 9..0x7F -> out.write(c)
                c in 1..8 -> {
                    var count = c
                    while (count-- > 0 && i < input.size) out.write(input[i++].toInt() and 0xFF)
                }
                c in 0x80..0xBF -> {
                    if (i >= input.size) break
                    val next = input[i++].toInt() and 0xFF
                    val pair = ((c shl 8) or next) and 0x3FFF
                    val dist = pair ushr 3
                    val len = (pair and 7) + 3
                    val current = out.toByteArray()
                    val pos = current.size - dist
                    if (pos >= 0) {
                        for (k in 0 until len) {
                            val idx = pos + k
                            if (idx < current.size) out.write(current[idx].toInt())
                            else out.write(out.toByteArray()[out.size() - dist].toInt())
                        }
                    }
                }
                else -> {
                    out.write(' '.code)
                    out.write(c xor 0x80)
                }
            }
        }
        return out.toByteArray()
    }

    private fun guessMimeType(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "svg" -> "image/svg+xml"
        else -> "application/octet-stream"
    }
}
