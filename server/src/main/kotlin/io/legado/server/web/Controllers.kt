package io.legado.server.web

import com.google.gson.JsonParser
import io.legado.app.api.ReturnData
import io.legado.app.data.entities.*
import io.legado.app.help.CacheManager
import io.legado.app.help.book.BookHelp
import io.legado.app.help.book.ContentProcessor
import io.legado.app.model.localBook.LocalBook
import io.legado.app.model.webBook.WebBook
import io.legado.app.utils.GSON
import io.legado.app.utils.cnCompare
import io.legado.app.utils.fromJsonArray
import io.legado.app.utils.fromJsonObject
import io.legado.app.utils.replaceWithTimeout
import io.legado.app.utils.stackTraceStr
import io.legado.server.cache.BookCacheService
import io.legado.server.data.appDb
import io.legado.server.media.ImagePayload
import io.legado.server.media.ImageProxyService
import io.legado.server.sync.ProgressSyncCoordinator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object BookController {

    fun getBookshelf(parameters: Map<String, List<String>>): ReturnData {
        val allBooks = appDb.bookDao.all
        val books = if (parameters["source"]?.firstOrNull() == "legado-reader") {
            allBooks.sortedByDescending { it.durChapterTime }
                .distinctBy { "${it.author}#${it.name}" }
        } else {
            allBooks
        }
        val sort = parameters["sort"]?.firstOrNull()?.toIntOrNull() ?: 0
        val sorted = when (sort) {
            1 -> books.sortedByDescending { it.latestChapterTime }
            2 -> books.sortedWith { o1, o2 -> o1.name.cnCompare(o2.name) }
            3 -> books.sortedBy { it.order }
            else -> books.sortedByDescending { it.durChapterTime }
        }
        return ReturnData().setData(sorted)
    }

    suspend fun getCover(parameters: Map<String, List<String>>): ImagePayload? {
        val coverPath = parameters["path"]?.firstOrNull()
        val sourceOrigin = parameters["source"]?.firstOrNull()?.takeIf { it.isNotBlank() }
        val bookSource = sourceOrigin?.let { appDb.bookSourceDao.getBookSource(it) }
        return ImageProxyService.getCover(coverPath, bookSource)
    }

    suspend fun getImg(parameters: Map<String, List<String>>): ImagePayload? {
        val bookUrl = parameters["url"]?.firstOrNull() ?: return null
        val src = parameters["path"]?.firstOrNull() ?: return null
        val book = appDb.bookDao.getBook(bookUrl) ?: return null
        val bookSource = if (book.isLocal) null else appDb.bookSourceDao.getBookSource(book.origin)
        return ImageProxyService.getBookImage(book, src, bookSource)
    }

    suspend fun refreshToc(parameters: Map<String, List<String>>): ReturnData = withContext(Dispatchers.IO) {
        val returnData = ReturnData()
        try {
            val bookUrl = parameters["url"]?.firstOrNull()
            if (bookUrl.isNullOrEmpty()) return@withContext returnData.setErrorMsg("参数url不能为空，请指定书籍地址")
            val book = appDb.bookDao.getBook(bookUrl)
                ?: return@withContext returnData.setErrorMsg("未在数据库找到对应书籍，请先添加")
            val toc = if (book.isLocal) {
                LocalBook.getChapterList(book)
            } else {
                val bookSource = appDb.bookSourceDao.getBookSource(book.origin)
                    ?: return@withContext returnData.setErrorMsg("未找到对应书源,请换源")
                if (book.tocUrl.isBlank()) {
                    WebBook.getBookInfoAwait(bookSource, book)
                }
                WebBook.getChapterListAwait(bookSource, book).getOrThrow()
            }
            appDb.bookChapterDao.replaceChapters(book.bookUrl, toc)
            book.totalChapterNum = toc.size
            book.latestChapterTitle = toc.lastOrNull()?.title
            appDb.bookDao.update(book)
            if (BookCacheService.config.autoCacheOnAdd &&
                BookCacheService.isOnlineCacheable(book) &&
                BookHelp.countCachedChapters(book) > 0
            ) {
                BookCacheService.enqueueBook(book.bookUrl)
            }
            returnData.setData(toc)
        } catch (e: Exception) {
            returnData.setErrorMsg(e.localizedMessage ?: "refresh toc error")
        }
    }

    suspend fun getChapterList(parameters: Map<String, List<String>>): ReturnData {
        val bookUrl = parameters["url"]?.firstOrNull()
        if (bookUrl.isNullOrEmpty()) {
            return ReturnData().setErrorMsg("参数url不能为空，请指定书籍地址")
        }
        val chapterList = appDb.bookChapterDao.getChapterList(bookUrl)
        if (chapterList.isEmpty()) {
            return refreshToc(parameters)
        }
        return ReturnData().setData(chapterList)
    }

    suspend fun getBookContent(parameters: Map<String, List<String>>): ReturnData {
        return getBookContentWithCacheMeta(parameters).first
    }

    suspend fun getBookContentWithCacheMeta(
        parameters: Map<String, List<String>>,
    ): Pair<ReturnData, String> = withContext(Dispatchers.IO) {
        val bookUrl = parameters["url"]?.firstOrNull()
        val index = parameters["index"]?.firstOrNull()?.toIntOrNull()
        val returnData = ReturnData()
        if (bookUrl.isNullOrEmpty()) return@withContext returnData.setErrorMsg("参数url不能为空，请指定书籍地址") to "NONE"
        if (index == null) return@withContext returnData.setErrorMsg("参数index不能为空, 请指定目录序号") to "NONE"

        val book = appDb.bookDao.getBook(bookUrl)
            ?: return@withContext returnData.setErrorMsg("未找到书籍") to "NONE"
        var chapter = appDb.bookChapterDao.getChapter(bookUrl, index)
        if (chapter == null) {
            // Auto-load chapter list if not yet fetched
            refreshToc(mapOf("url" to listOf(bookUrl)))
            chapter = appDb.bookChapterDao.getChapter(bookUrl, index)
        }
        if (chapter == null) return@withContext returnData.setErrorMsg("未找到章节 #$index") to "NONE"

        val cached = BookHelp.getContent(book, chapter)
        val cacheStatus: String
        val rawContent: String = if (cached != null) {
            cacheStatus = if (book.isLocal) "LOCAL" else "HIT"
            cached
        } else {
            if (book.isLocal) {
                return@withContext returnData.setErrorMsg("无法读取本地书籍章节内容") to "MISS"
            }
            val bookSource = appDb.bookSourceDao.getBookSource(book.origin)
                ?: return@withContext returnData.setErrorMsg("未找到书源") to "MISS"
            cacheStatus = "MISS"
            try {
                WebBook.getContentAwait(bookSource, book, chapter)
            } catch (e: Exception) {
                return@withContext returnData.setErrorMsg(e.localizedMessage ?: e.stackTraceStr) to "MISS"
            }
        }

        val processor = ContentProcessor.get(book)
        val format = parameters["format"]?.firstOrNull()
        val result = if (format == "semantic") {
            val webChapter = processor.toSemanticWebChapter(book, chapter, rawContent)
            returnData.setData(webChapter)
        } else {
            val processed = processor.processContent(book, chapter, rawContent, includeTitle = false)
            returnData.setData(processed.toString())
        }
        result to cacheStatus
    }

    suspend fun saveBook(postData: String?): ReturnData {
        val book = GSON.fromJsonObject<Book>(postData).getOrNull()
            ?: return ReturnData().setErrorMsg("格式不对")
        book.upType()
        appDb.bookDao.upsert(book)
        BookCacheService.onBookAdded(book)
        ProgressSyncCoordinator.onWebProgressSaved(book, BookProgress(book))
        return ReturnData().setData("")
    }

    fun deleteBook(postData: String?): ReturnData {
        val book = GSON.fromJsonObject<Book>(postData).getOrNull()
            ?: return ReturnData().setErrorMsg("格式不对")
        BookCacheService.cancelBook(book.bookUrl)
        BookHelp.clearCache(book)
        appDb.bookDao.delete(book)
        return ReturnData().setData("")
    }

    suspend fun saveBookProgress(postData: String?): ReturnData {
        if (postData.isNullOrBlank()) return ReturnData().setErrorMsg("格式不对")
        val bookProgress = GSON.fromJsonObject<BookProgress>(postData).getOrNull()
            ?: return ReturnData().setErrorMsg("格式不对")
        val url = runCatching {
            JsonParser.parseString(postData).asJsonObject["url"]
                ?.takeUnless { it.isJsonNull }?.asString
        }.getOrNull()
        val targetBook = if (url.isNullOrEmpty()) {
            appDb.bookDao.getBook(bookProgress.name, bookProgress.author)
        } else {
            appDb.bookDao.getBook(url)
        }
        val book = targetBook?.takeIf {
            it.name == bookProgress.name && it.author == bookProgress.author
        } ?: return ReturnData().setErrorMsg("未找到对应书籍")

        val progressTime = if (bookProgress.durChapterTime > 0) bookProgress.durChapterTime else System.currentTimeMillis()
        val normalized = bookProgress.copy(durChapterTime = progressTime)
        book.durChapterIndex = normalized.durChapterIndex
        book.durChapterPos = normalized.durChapterPos
        book.durChapterTitle = normalized.durChapterTitle ?: book.durChapterTitle
        book.durChapterTime = normalized.durChapterTime
        book.syncTime = System.currentTimeMillis()
        appDb.bookDao.update(book)

        ProgressSyncCoordinator.onWebProgressSaved(book, normalized)
        return ReturnData().setData("")
    }

    fun saveWebReadConfig(postData: String?): ReturnData {
        if (postData != null) CacheManager.put("webReadConfig", postData)
        else CacheManager.delete("webReadConfig")
        return ReturnData().setData("")
    }

    fun getWebReadConfig(): ReturnData {
        val data = CacheManager.get("webReadConfig")
            ?: return ReturnData().setErrorMsg("没有配置")
        return ReturnData().setData(data)
    }
}

object BookSourceController {
    val sources: ReturnData
        get() = ReturnData().setData(appDb.bookSourceDao.all)

    fun saveSource(postData: String?): ReturnData {
        postData ?: return ReturnData().setErrorMsg("数据不能为空")
        val src = GSON.fromJsonObject<BookSource>(postData).getOrNull()
            ?: return ReturnData().setErrorMsg("转换源失败")
        if (src.bookSourceName.isBlank() || src.bookSourceUrl.isBlank()) {
            return ReturnData().setErrorMsg("源名称和URL不能为空")
        }
        appDb.bookSourceDao.insert(src)
        return ReturnData().setData("")
    }

    fun saveSources(postData: String?): ReturnData {
        postData ?: return ReturnData().setErrorMsg("数据为空")
        val list = GSON.fromJsonArray<BookSource>(postData).getOrNull()
        if (list.isNullOrEmpty()) return ReturnData().setErrorMsg("转换源失败")
        val valid = list.filter { it.bookSourceName.isNotBlank() && it.bookSourceUrl.isNotBlank() }
        if (valid.isNotEmpty()) appDb.bookSourceDao.insert(*valid.toTypedArray())
        return ReturnData().setData(valid)
    }

    fun getSource(parameters: Map<String, List<String>>): ReturnData {
        val url = parameters["url"]?.firstOrNull()
        if (url.isNullOrEmpty()) return ReturnData().setErrorMsg("参数url不能为空，请指定源地址")
        val src = appDb.bookSourceDao.getBookSource(url)
            ?: return ReturnData().setErrorMsg("未找到源，请检查书源地址")
        return ReturnData().setData(src)
    }

    fun deleteSources(postData: String?): ReturnData {
        return runCatching {
            val list = GSON.fromJsonArray<BookSource>(postData).getOrThrow()
            appDb.bookSourceDao.delete(*list.toTypedArray())
            ReturnData().setData("已执行")
        }.getOrElse { ReturnData().setErrorMsg(it.localizedMessage ?: "数据格式错误") }
    }
}

object RssSourceController {
    val sources: ReturnData
        get() = ReturnData().setData(appDb.rssSourceDao.all)

    fun saveSource(postData: String?): ReturnData {
        postData ?: return ReturnData().setErrorMsg("数据不能为空")
        val src = GSON.fromJsonObject<RssSource>(postData).getOrNull()
            ?: return ReturnData().setErrorMsg("转换源失败")
        if (src.sourceName.isBlank() || src.sourceUrl.isBlank()) {
            return ReturnData().setErrorMsg("源名称和URL不能为空")
        }
        appDb.rssSourceDao.insert(src)
        return ReturnData().setData("")
    }

    fun saveSources(postData: String?): ReturnData {
        postData ?: return ReturnData().setErrorMsg("数据不能为空")
        val list = GSON.fromJsonArray<RssSource>(postData).getOrNull()
        if (list.isNullOrEmpty()) return ReturnData().setErrorMsg("转换源失败")
        val valid = list.filter { it.sourceName.isNotBlank() && it.sourceUrl.isNotBlank() }
        if (valid.isNotEmpty()) appDb.rssSourceDao.insert(*valid.toTypedArray())
        return ReturnData().setData(valid)
    }

    fun getSource(parameters: Map<String, List<String>>): ReturnData {
        val url = parameters["url"]?.firstOrNull()
        if (url.isNullOrEmpty()) return ReturnData().setErrorMsg("参数url不能为空")
        val src = appDb.rssSourceDao.getByKey(url)
            ?: return ReturnData().setErrorMsg("未找到源")
        return ReturnData().setData(src)
    }

    fun deleteSources(postData: String?): ReturnData {
        return runCatching {
            val list = GSON.fromJsonArray<RssSource>(postData).getOrThrow()
            appDb.rssSourceDao.delete(*list.toTypedArray())
            ReturnData().setData("已执行")
        }.getOrElse { ReturnData().setErrorMsg("格式不对") }
    }
}

object ReplaceRuleController {
    val allRules: ReturnData
        get() = ReturnData().setData(GSON.toJson(appDb.replaceRuleDao.all))

    val allRulesRaw: ReturnData
        get() = ReturnData().setData(appDb.replaceRuleDao.all)

    fun saveRule(postData: String?): ReturnData {
        postData ?: return ReturnData().setErrorMsg("数据不能为空")
        val rule = GSON.fromJsonObject<ReplaceRule>(postData).getOrNull()
            ?: return ReturnData().setErrorMsg("格式不对")
        if (rule.order == Int.MIN_VALUE) {
            rule.order = appDb.replaceRuleDao.maxOrder + 1
        }
        if (rule.id == 0L) rule.id = System.currentTimeMillis()
        appDb.replaceRuleDao.insert(rule)
        ContentProcessor.upReplaceRules()
        return ReturnData().setData(rule)
    }

    fun delete(postData: String?): ReturnData {
        postData ?: return ReturnData().setErrorMsg("数据不能为空")
        val rule = GSON.fromJsonObject<ReplaceRule>(postData).getOrNull()
            ?: return ReturnData().setErrorMsg("格式不对")
        appDb.replaceRuleDao.delete(rule)
        ContentProcessor.upReplaceRules()
        return ReturnData().setData(rule)
    }

    fun testRule(postData: String?): ReturnData {
        postData ?: return ReturnData().setErrorMsg("数据不能为空")
        val map = GSON.fromJsonObject<Map<String, *>>(postData).getOrNull()
            ?: return ReturnData().setErrorMsg("格式不对")
        val ruleObj = map["rule"] ?: return ReturnData().setErrorMsg("格式不对")
        val rule = if (ruleObj is String) {
            GSON.fromJsonObject<ReplaceRule>(ruleObj).getOrNull()
        } else {
            GSON.fromJsonObject<ReplaceRule>(GSON.toJson(ruleObj)).getOrNull()
        } ?: return ReturnData().setErrorMsg("格式不对")
        if (rule.pattern.isEmpty()) return ReturnData().setErrorMsg("替换规则不能为空")
        val text = map["text"]?.toString().orEmpty()
        val content = try {
            if (rule.isRegex) {
                text.replaceWithTimeout(rule.pattern.toRegex(), rule.replacement, rule.getValidTimeoutMillisecond())
            } else {
                text.replace(rule.pattern, rule.replacement)
            }
        } catch (e: Exception) {
            e.stackTraceStr
        }
        return ReturnData().setData(content)
    }
}
