package io.legado.app.help.book

import io.legado.app.api.ReaderWebChapter
import io.legado.app.constant.AppLog
import io.legado.app.constant.AppPattern
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.ReplaceRule
import io.legado.app.exception.RegexTimeoutException
import io.legado.app.feature.reader.core.source.JvmReaderHtmlSemanticTextResolver
import io.legado.app.feature.reader.core.source.ReaderChapterSourceParser
import io.legado.app.utils.ChineseUtils
import io.legado.app.utils.escapeRegex
import io.legado.app.utils.replaceWithTimeout
import io.legado.server.data.appDb
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class ProcessedContent(
    val sameTitleRemoved: Boolean,
    val textList: List<String>,
) {
    override fun toString(): String = textList.joinToString("\n")
}

class ContentProcessor private constructor(
    private val bookName: String,
    private val bookOrigin: String,
) {
    @Volatile
    private var localRevision: Long = -1L

    @Volatile
    private var titleReplaceRules: List<ReplaceRule> = emptyList()

    @Volatile
    private var contentReplaceRules: List<ReplaceRule> = emptyList()

    companion object {
        private val processors = ConcurrentHashMap<String, ContentProcessor>()
        private val revision = AtomicLong(1L)

        fun get(book: Book): ContentProcessor = get(book.name, book.origin)

        fun get(bookName: String, bookOrigin: String): ContentProcessor {
            val key = "$bookName|$bookOrigin"
            return processors.computeIfAbsent(key) { ContentProcessor(bookName, bookOrigin) }
        }

        fun upReplaceRules() {
            revision.incrementAndGet()
        }
    }

    private fun ensureRulesFresh() {
        val currentRev = revision.get()
        if (localRevision == currentRev) return
        synchronized(this) {
            if (localRevision == currentRev) return
            titleReplaceRules = runCatching {
                appDb.replaceRuleDao.findEnabledByScope(bookName, bookOrigin, isTitle = true)
            }.getOrDefault(emptyList())
            contentReplaceRules = runCatching {
                appDb.replaceRuleDao.findEnabledByScope(bookName, bookOrigin, isTitle = false)
            }.getOrDefault(emptyList())
            localRevision = currentRev
        }
    }

    fun getTitleReplaceRules(): List<ReplaceRule> {
        ensureRulesFresh()
        return titleReplaceRules
    }

    fun getContentReplaceRules(): List<ReplaceRule> {
        ensureRulesFresh()
        return contentReplaceRules
    }

    fun processContent(
        book: Book,
        chapter: BookChapter,
        rawContent: String,
        includeTitle: Boolean = false,
        useReplaceDefault: Boolean = true,
        chineseConverterType: Int = 0,
    ): ProcessedContent {
        var content = rawContent
        val useReplace = book.getUseReplaceRule(useReplaceDefault)
        var title = chapter.getDisplayTitle(
            getTitleReplaceRules(),
            useReplace = useReplace,
            chineseConverterType = chineseConverterType,
        )

        // Remove duplicated chapter title at the very start of body
        var sameTitleRemoved = false
        val titlePattern = runCatching {
            val escaped = chapter.title.trim().escapeRegex().replace(AppPattern.spaceRegex, "\\\\s*")
            Regex("^(\\s|\\p{P})*$escaped(\\s)*")
        }.getOrNull()
        if (titlePattern != null) {
            val match = titlePattern.find(content)
            if (match != null) {
                content = content.substring(match.range.last + 1)
                sameTitleRemoved = true
            }
        }

        // Apply enabled replace rules
        if (useReplace) {
            for (rule in getContentReplaceRules()) {
                if (rule.pattern.isEmpty()) continue
                try {
                    content = if (rule.isRegex) {
                        content.replaceWithTimeout(rule.regex, rule.replacement, rule.getValidTimeoutMillisecond())
                    } else {
                        content.replace(rule.pattern, rule.replacement)
                    }
                } catch (e: RegexTimeoutException) {
                    AppLog.put("替换规则超时自动禁用: ${rule.name}")
                    rule.isEnabled = false
                    runCatching { appDb.replaceRuleDao.update(rule) }
                    upReplaceRules()
                } catch (e: Exception) {
                    AppLog.putDebug("替换规则执行异常: ${rule.name}", e)
                }
            }
        }

        // Optional Chinese simplified/traditional conversion
        when (chineseConverterType) {
            1 -> {
                content = ChineseUtils.t2s(content)
                title = ChineseUtils.t2s(title)
            }
            2 -> {
                content = ChineseUtils.s2t(content)
                title = ChineseUtils.s2t(title)
            }
        }

        // Split into clean paragraphs matching Legado's ContentProcessor
        val paragraphs = arrayListOf<String>()
        if (includeTitle) {
            paragraphs.add(title)
        }
        content.split('\n').forEach { line ->
            val trimmed = line.trim(' ', '\t', '\r', '\u3000', '\u00A0')
            if (trimmed.isNotEmpty()) {
                paragraphs.add(trimmed)
            }
        }
        return ProcessedContent(sameTitleRemoved, paragraphs)
    }

    fun toSemanticWebChapter(
        book: Book,
        chapter: BookChapter,
        rawContent: String,
        useReplaceDefault: Boolean = true,
        chineseConverterType: Int = 0,
        adaptSpecialStyle: Boolean = true,
    ): ReaderWebChapter {
        val processed = processContent(
            book = book,
            chapter = chapter,
            rawContent = rawContent,
            includeTitle = false,
            useReplaceDefault = useReplaceDefault,
            chineseConverterType = chineseConverterType,
        )
        val title = chapter.getDisplayTitle(
            getTitleReplaceRules(),
            useReplace = book.getUseReplaceRule(useReplaceDefault),
            chineseConverterType = chineseConverterType,
        )
        val source = ReaderChapterSourceParser.parse(
            chapterIndex = chapter.index,
            title = title,
            paragraphs = processed.textList,
            includeTitle = false,
            adaptSpecialStyle = adaptSpecialStyle,
            htmlSemanticTextResolver = JvmReaderHtmlSemanticTextResolver,
            castLabels = emptyMap(),
        )
        return ReaderWebChapter.fromSource(source)
    }
}
