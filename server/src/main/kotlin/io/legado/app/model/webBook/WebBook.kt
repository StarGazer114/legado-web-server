package io.legado.app.model.webBook

import com.script.ScriptBindings
import com.script.rhino.RhinoScriptEngine
import io.legado.app.constant.AppPattern
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.SearchBook
import io.legado.app.data.entities.rule.BookListRule
import io.legado.app.data.entities.rule.ContentRule
import io.legado.app.data.entities.rule.TocRule
import io.legado.app.exception.ContentEmptyException
import io.legado.app.exception.NoStackTraceException
import io.legado.app.exception.TocEmptyException
import io.legado.app.help.book.BookHelp
import io.legado.app.help.book.ContentProcessor
import io.legado.app.help.book.getBookType
import io.legado.app.help.book.isOnLineTxt
import io.legado.app.help.book.isVideo
import io.legado.app.help.book.isWebFile
import io.legado.app.model.Debug
import io.legado.app.model.analyzeRule.AnalyzeRule
import io.legado.app.model.analyzeRule.AnalyzeRule.Companion.setChapter
import io.legado.app.model.analyzeRule.AnalyzeRule.Companion.setCoroutineContext
import io.legado.app.model.analyzeRule.AnalyzeRule.Companion.setNextChapterUrl
import io.legado.app.model.analyzeRule.AnalyzeRule.Companion.setRuleData
import io.legado.app.model.analyzeRule.AnalyzeUrl
import io.legado.app.model.analyzeRule.RuleData
import io.legado.app.utils.HtmlFormatter
import io.legado.app.utils.NetworkUtils
import io.legado.app.utils.StringUtils.wordCountFormat
import io.legado.app.utils.isTrue
import io.legado.app.utils.mapAsync
import io.legado.server.config.ServerRuntime
import io.legado.server.data.appDb
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.flow
import org.apache.commons.text.StringEscapeUtils
import org.mozilla.javascript.Context
import kotlin.coroutines.coroutineContext

object WebBook {

    suspend fun preciseSearchAwait(
        bookSource: BookSource,
        name: String,
        author: String,
    ): Result<Book> = runCatching {
        val list = searchBookAwait(bookSource, name, page = 1)
        val matched = list.firstOrNull {
            it.name == name && (author.isBlank() || it.author == author)
        } ?: list.firstOrNull { it.name.contains(name) }
            ?: throw NoStackTraceException("未搜索到《$name》")
        matched.toBook()
    }

    suspend fun searchBookAwait(
        bookSource: BookSource,
        key: String,
        page: Int? = 1,
        filter: ((name: String, author: String, kind: String?) -> Boolean)? = null,
        shouldBreak: ((size: Int) -> Boolean)? = null,
    ): ArrayList<SearchBook> {
        val searchUrl = bookSource.searchUrl
        if (searchUrl.isNullOrBlank()) throw NoStackTraceException("搜索url不能为空")
        val ruleData = RuleData()
        val analyzeUrl = AnalyzeUrl(
            mUrl = searchUrl,
            key = key,
            page = page,
            baseUrl = bookSource.bookSourceUrl,
            source = bookSource,
            ruleData = ruleData,
            coroutineContext = coroutineContext,
        )
        val res = analyzeUrl.getStrResponseAwait()
        val isRedirect = res.raw.priorResponse?.isRedirect == true
        return BookList.analyzeBookList(
            bookSource = bookSource,
            ruleData = ruleData,
            analyzeUrl = analyzeUrl,
            baseUrl = res.url,
            body = res.body,
            isSearch = true,
            isRedirect = isRedirect,
            filter = filter,
            shouldBreak = shouldBreak,
        )
    }

    suspend fun exploreBookAwait(
        bookSource: BookSource,
        url: String,
        page: Int? = 1,
    ): ArrayList<SearchBook> {
        if (url.isBlank()) throw NoStackTraceException("发现url不能为空")
        val ruleData = RuleData()
        val analyzeUrl = AnalyzeUrl(
            mUrl = url,
            page = page,
            baseUrl = bookSource.bookSourceUrl,
            source = bookSource,
            ruleData = ruleData,
            coroutineContext = coroutineContext,
        )
        val res = analyzeUrl.getStrResponseAwait()
        val isRedirect = res.raw.priorResponse?.isRedirect == true
        return BookList.analyzeBookList(
            bookSource = bookSource,
            ruleData = ruleData,
            analyzeUrl = analyzeUrl,
            baseUrl = res.url,
            body = res.body,
            isSearch = false,
            isRedirect = isRedirect,
        )
    }

    suspend fun getBookInfoAwait(
        bookSource: BookSource,
        book: Book,
        canReName: Boolean = true,
    ): Book {
        book.type = bookSource.getBookType()
        val body = if (!book.infoHtml.isNullOrEmpty()) {
            book.infoHtml
        } else {
            val analyzeUrl = AnalyzeUrl(
                mUrl = book.bookUrl,
                baseUrl = bookSource.bookSourceUrl,
                source = bookSource,
                ruleData = book,
                coroutineContext = coroutineContext,
            )
            analyzeUrl.getStrResponseAwait().body
        }
        BookInfo.analyzeBookInfo(bookSource, book, book.bookUrl, book.bookUrl, body, canReName)
        return book
    }

    suspend fun getChapterListAwait(
        bookSource: BookSource,
        book: Book,
        runPreUpdateJs: Boolean = false,
    ): Result<List<BookChapter>> = runCatching {
        book.type = bookSource.getBookType()
        if (book.tocUrl.isBlank()) {
            getBookInfoAwait(bookSource, book, canReName = false)
        }
        val tocUrl = book.tocUrl.ifBlank { book.bookUrl }
        val (redirectUrl, body) = if (!book.tocHtml.isNullOrEmpty() && tocUrl == book.bookUrl) {
            tocUrl to book.tocHtml
        } else {
            val analyzeUrl = AnalyzeUrl(
                mUrl = tocUrl,
                baseUrl = book.bookUrl,
                source = bookSource,
                ruleData = book,
                coroutineContext = coroutineContext,
            )
            val res = analyzeUrl.getStrResponseAwait()
            res.url to res.body
        }
        BookChapterList.analyzeChapterList(bookSource, book, tocUrl, redirectUrl, body)
    }

    suspend fun getContentAwait(
        bookSource: BookSource,
        book: Book,
        bookChapter: BookChapter,
        nextChapterUrl: String? = null,
        needSave: Boolean = true,
    ): String {
        val contentRule = bookSource.getContentRule()
        if (contentRule.content.isNullOrBlank()) {
            throw NoStackTraceException("正文规则为空")
        }
        val chapterUrl = bookChapter.getAbsoluteURL()
        val analyzeUrl = AnalyzeUrl(
            mUrl = chapterUrl,
            baseUrl = book.tocUrl.ifBlank { book.bookUrl },
            source = bookSource,
            ruleData = book,
            chapter = bookChapter,
            coroutineContext = coroutineContext,
        )
        val res = analyzeUrl.getStrResponseAwait(
            jsStr = contentRule.webJs,
            sourceRegex = contentRule.sourceRegex,
        )
        return BookContent.analyzeContent(
            bookSource = bookSource,
            book = book,
            bookChapter = bookChapter,
            baseUrl = chapterUrl,
            redirectUrl = res.url,
            body = res.body,
            nextChapterUrl = nextChapterUrl,
            needSave = needSave,
        )
    }
}

object BookList {
    suspend fun analyzeBookList(
        bookSource: BookSource,
        ruleData: RuleData,
        analyzeUrl: AnalyzeUrl,
        baseUrl: String,
        body: String?,
        isSearch: Boolean = true,
        isRedirect: Boolean = false,
        filter: ((name: String, author: String, kind: String?) -> Boolean)? = null,
        shouldBreak: ((size: Int) -> Boolean)? = null,
    ): ArrayList<SearchBook> {
        body ?: throw NoStackTraceException("获取网页内容失败: ${analyzeUrl.ruleUrl}")
        val bookList = ArrayList<SearchBook>()
        Debug.log(bookSource.bookSourceUrl, "≡获取成功:${analyzeUrl.ruleUrl}")
        val analyzeRule = AnalyzeRule(ruleData, bookSource)
        analyzeRule.setContent(body).setBaseUrl(baseUrl)
        analyzeRule.setRedirectUrl(baseUrl)
        analyzeRule.setCoroutineContext(coroutineContext)

        if (isSearch && !bookSource.bookUrlPattern.isNullOrBlank()) {
            coroutineContext.ensureActive()
            if (baseUrl.matches(bookSource.bookUrlPattern!!.toRegex())) {
                Debug.log(bookSource.bookSourceUrl, "≡链接为详情页")
                getInfoItem(bookSource, analyzeRule, analyzeUrl, body, baseUrl, ruleData.getVariable(), isRedirect, filter)?.let {
                    it.infoHtml = body
                    bookList.add(it)
                }
                return bookList
            }
        }

        val bookListRule: BookListRule = when {
            isSearch -> bookSource.getSearchRule()
            bookSource.getExploreRule().bookList.isNullOrBlank() -> bookSource.getSearchRule()
            else -> bookSource.getExploreRule()
        }
        var reverse = false
        var ruleList = bookListRule.bookList ?: ""
        if (ruleList.startsWith("-")) {
            reverse = true
            ruleList = ruleList.substring(1)
        }
        if (ruleList.startsWith("+")) {
            ruleList = ruleList.substring(1)
        }
        val collections = analyzeRule.getElements(ruleList)
        coroutineContext.ensureActive()
        if (collections.isEmpty() && bookSource.bookUrlPattern.isNullOrEmpty()) {
            getInfoItem(bookSource, analyzeRule, analyzeUrl, body, baseUrl, ruleData.getVariable(), isRedirect, filter)?.let {
                it.infoHtml = body
                bookList.add(it)
            }
        } else {
            val ruleName = analyzeRule.splitSourceRule(bookListRule.name)
            val ruleBookUrl = analyzeRule.splitSourceRule(bookListRule.bookUrl)
            val ruleAuthor = analyzeRule.splitSourceRule(bookListRule.author)
            val ruleCoverUrl = analyzeRule.splitSourceRule(bookListRule.coverUrl)
            val ruleIntro = analyzeRule.splitSourceRule(bookListRule.intro)
            val ruleKind = analyzeRule.splitSourceRule(bookListRule.kind)
            val ruleLastChapter = analyzeRule.splitSourceRule(bookListRule.lastChapter)
            val ruleWordCount = analyzeRule.splitSourceRule(bookListRule.wordCount)
            Debug.log(bookSource.bookSourceUrl, "└列表大小:${collections.size}")
            for ((idx, item) in collections.withIndex()) {
                coroutineContext.ensureActive()
                val sb = SearchBook(variable = ruleData.getVariable()).apply {
                    type = bookSource.getBookType()
                    origin = bookSource.bookSourceUrl
                    originName = bookSource.bookSourceName
                    originOrder = bookSource.customOrder
                }
                analyzeRule.setRuleData(sb)
                analyzeRule.setContent(item)
                sb.name = BookHelp.formatBookName(analyzeRule.getString(ruleName))
                if (sb.name.isNotEmpty()) {
                    sb.author = BookHelp.formatBookAuthor(analyzeRule.getString(ruleAuthor))
                    sb.kind = runCatching { analyzeRule.getStringList(ruleKind)?.joinToString(",")?.take(1000) }.getOrNull()
                    if (filter?.invoke(sb.name, sb.author, sb.kind) == false) continue
                    sb.wordCount = runCatching { wordCountFormat(analyzeRule.getString(ruleWordCount)) }.getOrNull()
                    sb.latestChapterTitle = runCatching { analyzeRule.getString(ruleLastChapter) }.getOrNull()
                    sb.intro = runCatching { HtmlFormatter.format(analyzeRule.getString(ruleIntro)) }.getOrNull()
                    sb.coverUrl = runCatching {
                        analyzeRule.getString(ruleCoverUrl, isUrl = true).takeIf { it.isNotBlank() }
                    }.getOrNull()
                    val url = runCatching { analyzeRule.getString(ruleBookUrl, isUrl = true) }.getOrNull().orEmpty()
                    sb.bookUrl = url.ifBlank { baseUrl }
                    if (baseUrl == sb.bookUrl) sb.infoHtml = body
                    bookList.add(sb)
                    if (shouldBreak?.invoke(bookList.size) == true) break
                }
            }
            val unique = LinkedHashSet(bookList)
            bookList.clear()
            bookList.addAll(unique)
            if (reverse) bookList.reverse()
        }
        Debug.log(bookSource.bookSourceUrl, "◇书籍总数:${bookList.size}")
        return bookList
    }

    private suspend fun getInfoItem(
        bookSource: BookSource,
        analyzeRule: AnalyzeRule,
        analyzeUrl: AnalyzeUrl,
        body: String,
        baseUrl: String,
        variable: String?,
        isRedirect: Boolean,
        filter: ((name: String, author: String, kind: String?) -> Boolean)?,
    ): SearchBook? {
        val book = Book(variable = variable).apply {
            bookUrl = if (isRedirect) baseUrl else NetworkUtils.getAbsoluteURL(analyzeUrl.url, analyzeUrl.ruleUrl)
            origin = bookSource.bookSourceUrl
            originName = bookSource.bookSourceName
            originOrder = bookSource.customOrder
            type = bookSource.getBookType()
        }
        analyzeRule.setRuleData(book)
        BookInfo.analyzeBookInfo(book, body, analyzeRule, bookSource, baseUrl, baseUrl, false)
        if (filter?.invoke(book.name, book.author, book.kind) == false) return null
        return if (book.name.isNotBlank()) book.toSearchBook() else null
    }
}

object BookInfo {
    suspend fun analyzeBookInfo(
        bookSource: BookSource,
        book: Book,
        baseUrl: String,
        redirectUrl: String,
        body: String?,
        canReName: Boolean,
    ) {
        body ?: throw NoStackTraceException("获取详情页失败: $baseUrl")
        val analyzeRule = AnalyzeRule(book, bookSource)
        analyzeRule.setContent(body).setBaseUrl(baseUrl)
        analyzeRule.setRedirectUrl(redirectUrl)
        analyzeRule.setCoroutineContext(coroutineContext)
        analyzeBookInfo(book, body, analyzeRule, bookSource, baseUrl, redirectUrl, canReName)
    }

    suspend fun analyzeBookInfo(
        book: Book,
        body: String,
        analyzeRule: AnalyzeRule,
        bookSource: BookSource,
        baseUrl: String,
        redirectUrl: String,
        canReName: Boolean,
    ) {
        val infoRule = bookSource.getBookInfoRule()
        infoRule.init?.takeIf { it.isNotBlank() }?.let {
            coroutineContext.ensureActive()
            analyzeRule.setContent(analyzeRule.getElement(it))
        }
        val mCanReName = canReName && !infoRule.canReName.isNullOrBlank()
        BookHelp.formatBookName(analyzeRule.getString(infoRule.name)).let {
            if (it.isNotEmpty() && (mCanReName || book.name.isEmpty())) book.name = it
        }
        BookHelp.formatBookAuthor(analyzeRule.getString(infoRule.author)).let {
            if (it.isNotEmpty() && (mCanReName || book.author.isEmpty())) book.author = it
        }
        runCatching {
            analyzeRule.getStringList(infoRule.kind)?.joinToString(",")?.take(1000)
                ?.takeIf { it.isNotEmpty() }?.let { book.kind = it }
        }
        runCatching {
            wordCountFormat(analyzeRule.getString(infoRule.wordCount)).takeIf { it.isNotEmpty() }
                ?.let { book.wordCount = it }
        }
        runCatching {
            analyzeRule.getString(infoRule.lastChapter).takeIf { it.isNotEmpty() }
                ?.let { book.latestChapterTitle = it }
        }
        runCatching {
            val intro = analyzeRule.getString(infoRule.intro).trimStart()
            if (intro.startsWith("<usehtml>") || intro.startsWith("<md>") || intro.startsWith("<useweb>")) {
                book.intro = intro
            } else {
                HtmlFormatter.format(intro).take(5000).takeIf { it.isNotEmpty() }?.let { book.intro = it }
            }
        }
        runCatching {
            analyzeRule.getString(infoRule.coverUrl).takeIf { it.isNotEmpty() }?.let {
                book.coverUrl = NetworkUtils.getAbsoluteURL(redirectUrl, it)
            }
        }
        if (!book.isWebFile) {
            book.tocUrl = analyzeRule.getString(infoRule.tocUrl, isUrl = true).ifEmpty { baseUrl }
            if (book.tocUrl == baseUrl) book.tocHtml = body
        }
    }
}

object BookChapterList {
    suspend fun analyzeChapterList(
        bookSource: BookSource,
        book: Book,
        baseUrl: String,
        redirectUrl: String,
        body: String?,
    ): List<BookChapter> {
        body ?: throw NoStackTraceException("获取目录页失败: $baseUrl")
        val chapterList = ArrayList<BookChapter>()
        val tocRule = bookSource.getTocRule()
        val nextUrlList = arrayListOf(redirectUrl)
        var reverse = false
        var listRule = tocRule.chapterList ?: ""
        if (listRule.startsWith("-")) {
            reverse = true
            listRule = listRule.substring(1)
        }
        if (listRule.startsWith("+")) {
            listRule = listRule.substring(1)
        }
        var chapterData = analyzePage(book, baseUrl, redirectUrl, body, tocRule, listRule, bookSource, log = true)
        chapterList.addAll(chapterData.first)
        when (chapterData.second.size) {
            0 -> Unit
            1 -> {
                var nextUrl = chapterData.second[0]
                while (nextUrl.isNotEmpty() && !nextUrlList.contains(nextUrl)) {
                    nextUrlList.add(nextUrl)
                    val res = AnalyzeUrl(
                        mUrl = nextUrl,
                        source = bookSource,
                        ruleData = book,
                        coroutineContext = coroutineContext,
                    ).getStrResponseAwait()
                    res.body?.let { nextBody ->
                        chapterData = analyzePage(book, nextUrl, res.url, nextBody, tocRule, listRule, bookSource)
                        nextUrl = chapterData.second.firstOrNull().orEmpty()
                        chapterList.addAll(chapterData.first)
                    } ?: break
                }
            }
            else -> {
                flow {
                    for (u in chapterData.second) emit(u)
                }.mapAsync(ServerRuntime.config.threadCount) { u ->
                    val res = AnalyzeUrl(
                        mUrl = u,
                        source = bookSource,
                        ruleData = book,
                        coroutineContext = coroutineContext,
                    ).getStrResponseAwait()
                    analyzePage(book, u, res.url, res.body.orEmpty(), tocRule, listRule, bookSource, getNextUrl = false).first
                }.collect { chapterList.addAll(it) }
            }
        }
        if (chapterList.isEmpty()) throw TocEmptyException("目录为空")
        if (!reverse) chapterList.reverse()
        val list = ArrayList(LinkedHashSet(chapterList))
        if (!book.getReverseToc()) list.reverse()
        list.forEachIndexed { index, ch -> ch.index = index }

        tocRule.formatJs?.takeIf { it.isNotBlank() }?.let { formatJs ->
            val cx = Context.enter()
            try {
                val bindings = ScriptBindings()
                bindings["gInt"] = 0
                list.forEachIndexed { index, ch ->
                    bindings["index"] = index + 1
                    bindings["chapter"] = ch
                    bindings["title"] = ch.title
                    RhinoScriptEngine.runCatching {
                        eval(formatJs, bindings)?.toString()?.let { ch.title = it }
                    }
                }
            } finally {
                Context.exit()
            }
        }

        val replaceRules = ContentProcessor.get(book).getTitleReplaceRules()
        book.durChapterTitle = list.getOrElse(book.durChapterIndex) { list.last() }
            .getDisplayTitle(replaceRules, book.getUseReplaceRule(true))
        if (book.totalChapterNum < list.size) {
            book.lastCheckCount = list.size - book.totalChapterNum
            book.latestChapterTime = System.currentTimeMillis()
        }
        book.lastCheckTime = System.currentTimeMillis()
        book.totalChapterNum = list.size
        book.latestChapterTitle = list.last().getDisplayTitle(replaceRules, book.getUseReplaceRule(true))
        return list
    }

    private suspend fun analyzePage(
        book: Book,
        baseUrl: String,
        redirectUrl: String,
        body: String,
        tocRule: TocRule,
        listRule: String,
        bookSource: BookSource,
        getNextUrl: Boolean = true,
        log: Boolean = false,
    ): Pair<List<BookChapter>, List<String>> {
        val analyzeRule = AnalyzeRule(book, bookSource)
        analyzeRule.setContent(body).setBaseUrl(baseUrl)
        analyzeRule.setRedirectUrl(redirectUrl)
        analyzeRule.setCoroutineContext(coroutineContext)

        val chapterList = arrayListOf<BookChapter>()
        val elements = analyzeRule.getElements(listRule)
        Debug.log(bookSource.bookSourceUrl, "└目录页列表大小:${elements.size}", log)

        val nextUrlList = arrayListOf<String>()
        if (getNextUrl && !tocRule.nextTocUrl.isNullOrEmpty()) {
            analyzeRule.getStringList(tocRule.nextTocUrl, isUrl = true)?.forEach { item ->
                if (item != redirectUrl) nextUrlList.add(item)
            }
        }

        val nameRule = analyzeRule.splitSourceRule(tocRule.chapterName)
        val urlRule = analyzeRule.splitSourceRule(tocRule.chapterUrl)
        val isVipRule = analyzeRule.splitSourceRule(tocRule.isVip)
        val isPayRule = analyzeRule.splitSourceRule(tocRule.isPay)
        val isVolumeRule = analyzeRule.splitSourceRule(tocRule.isVolume)
        val updateTimeRule = analyzeRule.splitSourceRule(tocRule.updateTime)

        for (item in elements) {
            coroutineContext.ensureActive()
            val chapter = BookChapter(bookUrl = book.bookUrl, baseUrl = redirectUrl)
            analyzeRule.setContent(item)
            analyzeRule.setChapter(chapter)
            val title = analyzeRule.getString(nameRule)
            if (title.isNotEmpty()) {
                chapter.title = title
                val url = analyzeRule.getString(urlRule)
                chapter.isVolume = analyzeRule.getString(isVolumeRule).isTrue()
                chapter.isVip = analyzeRule.getString(isVipRule).isTrue()
                chapter.isPay = analyzeRule.getString(isPayRule).isTrue()
                chapter.tag = analyzeRule.getString(updateTimeRule).takeIf { it.isNotBlank() }
                chapter.url = if (url.isEmpty()) {
                    if (chapter.isVolume) "${title}_${chapterList.size}" else baseUrl
                } else {
                    url
                }
                chapterList.add(chapter)
            }
        }
        return chapterList to nextUrlList
    }
}

object BookContent {
    private const val maxNextPageConcurrency = 4

    suspend fun analyzeContent(
        bookSource: BookSource,
        book: Book,
        bookChapter: BookChapter,
        baseUrl: String,
        redirectUrl: String,
        body: String?,
        nextChapterUrl: String?,
        needSave: Boolean = true,
    ): String {
        body ?: throw NoStackTraceException("获取正文失败: $baseUrl")
        val mNextChapterUrl = if (nextChapterUrl.isNullOrEmpty()) {
            appDb.bookChapterDao.getChapter(book.bookUrl, bookChapter.index + 1)?.url
                ?: appDb.bookChapterDao.getChapter(book.bookUrl, 0)?.url
        } else nextChapterUrl

        var pageCount = 0
        val contentBuilder = StringBuilder()
        fun appendContent(content: String) {
            if (pageCount > 0) contentBuilder.append('\n')
            contentBuilder.append(content)
            pageCount++
        }

        val nextUrlList = arrayListOf(redirectUrl)
        val contentRule = bookSource.getContentRule()
        val analyzeRule = AnalyzeRule(book, bookSource).apply {
            setContent(body, baseUrl)
            setRedirectUrl(redirectUrl)
            setCoroutineContext(coroutineContext)
            setChapter(bookChapter)
            setNextChapterUrl(mNextChapterUrl)
        }
        var contentData = analyzePage(book, baseUrl, redirectUrl, body, contentRule, bookChapter, bookSource, mNextChapterUrl)
        appendContent(contentData.first)

        if (contentData.second.size == 1) {
            var nextUrl = contentData.second[0]
            while (nextUrl.isNotEmpty() && !nextUrlList.contains(nextUrl)) {
                if (!mNextChapterUrl.isNullOrEmpty() &&
                    NetworkUtils.getAbsoluteURL(redirectUrl, nextUrl) == NetworkUtils.getAbsoluteURL(redirectUrl, mNextChapterUrl)
                ) break
                nextUrlList.add(nextUrl)
                coroutineContext.ensureActive()
                val res = AnalyzeUrl(nextUrl, source = bookSource, ruleData = book, coroutineContext = coroutineContext)
                    .getStrResponseAwait()
                val nextBody = res.body ?: break
                contentData = analyzePage(book, nextUrl, res.url, nextBody, contentRule, bookChapter, bookSource, mNextChapterUrl)
                nextUrl = contentData.second.firstOrNull().orEmpty()
                appendContent(contentData.first)
            }
        } else if (contentData.second.size > 1) {
            flow {
                for (u in contentData.second) emit(u)
            }.mapAsync(ServerRuntime.config.threadCount.coerceIn(1, maxNextPageConcurrency)) { u ->
                val res = AnalyzeUrl(u, source = bookSource, ruleData = book, coroutineContext = coroutineContext)
                    .getStrResponseAwait()
                analyzePage(book, u, res.url, res.body.orEmpty(), contentRule, bookChapter, bookSource, mNextChapterUrl, getNextPageUrl = false).first
            }.collect { appendContent(it) }
        }

        contentRule.subContent?.takeIf { it.isNotBlank() }?.let { rule ->
            val raw = analyzeRule.getString(rule, unescape = false).trim()
            val sub = if (raw.startsWith("http", ignoreCase = true)) {
                AnalyzeUrl(raw, source = bookSource, ruleData = book, coroutineContext = coroutineContext)
                    .getStrResponseAwait().body.orEmpty()
            } else raw
            if (sub.isNotBlank() && book.isOnLineTxt) appendContent(sub)
        }

        var contentStr = contentBuilder.toString()
        contentRule.title?.takeIf { it.isNotBlank() }?.let { titleRule ->
            analyzeRule.runCatching { getString(titleRule) }.getOrNull()?.takeIf { it.isNotBlank() }?.let {
                bookChapter.title = it
            }
        }
        contentRule.replaceRegex?.takeIf { it.isNotEmpty() }?.let { rr ->
            contentStr = contentStr.split(AppPattern.LFRegex).joinToString("\n") { it.trim() }
            contentStr = analyzeRule.getString(rr, contentStr)
            contentStr = contentStr.split(AppPattern.LFRegex).joinToString("\n") { "　　$it" }
        }

        if (!bookChapter.isVolume && contentStr.isBlank()) {
            throw ContentEmptyException("内容为空")
        }
        if (needSave) {
            BookHelp.saveContent(book, bookChapter, contentStr)
        }
        return contentStr
    }

    private suspend fun analyzePage(
        book: Book,
        baseUrl: String,
        redirectUrl: String,
        body: String,
        contentRule: ContentRule,
        chapter: BookChapter,
        bookSource: BookSource,
        nextChapterUrl: String?,
        getNextPageUrl: Boolean = true,
    ): Pair<String, List<String>> {
        val analyzeRule = AnalyzeRule(book, bookSource).apply {
            setContent(body, baseUrl)
            setCoroutineContext(currentCoroutineContext())
            setNextChapterUrl(nextChapterUrl)
            setChapter(chapter)
        }
        val rUrl = analyzeRule.setRedirectUrl(redirectUrl)
        var content = analyzeRule.getString(contentRule.content, unescape = false)
        if (!book.isAudio && !book.isVideo) {
            val useHtmlMap = mutableMapOf<String, String>()
            content = AppPattern.useHtmlRegex.replace(content) {
                val placeholder = "{usehtml_${useHtmlMap.size}}"
                useHtmlMap[placeholder] = it.value
                placeholder
            }
            content = HtmlFormatter.formatKeepImg(content, rUrl)
            if (content.indexOf('&') > -1) {
                content = StringEscapeUtils.unescapeHtml4(content)
            }
            useHtmlMap.forEach { (placeholder, orig) ->
                content = content.replace(placeholder, orig)
            }
        }
        val nextUrlList = arrayListOf<String>()
        if (getNextPageUrl && !contentRule.nextContentUrl.isNullOrEmpty()) {
            analyzeRule.getStringList(contentRule.nextContentUrl, isUrl = true)?.let {
                nextUrlList.addAll(it)
            }
        }
        return content to nextUrlList
    }
}
