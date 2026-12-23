package io.legado.app.constant

import org.slf4j.LoggerFactory
import java.text.SimpleDateFormat
import java.util.Locale

@Suppress("RegExpRedundantEscape", "unused")
object AppPattern {
    val JS_PATTERN: Regex =
        Regex("<js>([\\w\\W]*?)</js>|@js:([\\w\\W]*)", RegexOption.IGNORE_CASE)
    val WebJS_PATTERN: Regex =
        Regex("@webjs:([\\w\\W]{5,})", RegexOption.IGNORE_CASE)
    val EXP_PATTERN: Regex = Regex("\\{\\{([\\w\\W]*?)\\}\\}")
    val imgPattern: Regex = Regex("<img[^>]*src=\"([^\"]*(?:\"[^>]+\\})?)\"[^>]*>")
    val useHtmlRegex = Regex("<usehtml>.*?</usehtml>", RegexOption.DOT_MATCHES_ALL)
    val htmlHeadRegex = Regex("<head[^>]*>", RegexOption.IGNORE_CASE)
    val dataUriRegex = Regex("^data:.*?;base64,(.*)")
    val imgRegex = Regex("(.*)((?:data|https?):[\\s\\S]+)$")
    val imgStyRegex = Regex("style[\"'\\s]*:\\s*[\"']([^\"']*)[\"']")
    val wordCountRegex = Regex("(?:^|字数[：:、]?|\\s+)([0-9万千百\\.]{1,6}字)")
    val noWordCountRegex = Regex("[\\s\\u200B-\\u200F\\uFEFF]")
    val domainRegex = Regex("^https?://([^:/]+)", RegexOption.IGNORE_CASE)
    val nameRegex = Regex("\\s+作\\s*者.*|\\s+\\S+\\s+著")
    val authorRegex = Regex("^\\s*作\\s*者[:：\\s]+|\\s+著")
    val fileNameRegex = Regex("[\\\\/:*?\"<>|.]")
    val fileNameRegex2 = Regex("[\\\\/:*?\"<>|]")
    val splitGroupRegex = Regex("[,;，；]")
    val titleNumPattern: Regex = Regex("(第)(.+?)(章)")
    val debugMessageSymbolRegex = Regex("[⇒◇┌└≡]")
    val bookFileRegex = Regex(".*\\.(txt|epub|umd|pdf|mobi|azw3|azw|md|markdown)", RegexOption.IGNORE_CASE)
    val archiveFileRegex = Regex(".*\\.(zip|cbz|rar|7z)$", RegexOption.IGNORE_CASE)
    val bdRegex = Regex("(\\p{P})+")
    val rnRegex = Regex("[\\r\\n]")
    val notReadAloudRegex = Regex("^(\\s|\\p{C}|\\p{P}|\\p{Z}|\\p{S})+$")
    val xmlContentTypeRegex = "(application|text)/\\w*\\+?xml.*".toRegex()
    val semicolonRegex = ";".toRegex()
    val equalsRegex = "=".toRegex()
    val spaceRegex = "\\s+".toRegex()
    val regexCharRegex = "[{}()\\[\\].+*?^$\\\\|]".toRegex()
    val LFRegex = "\n".toRegex()
}

@Suppress("ConstPropertyName")
object BookType {
    const val video = 0b100
    const val text = 0b1000
    const val updateError = 0b10000
    const val audio = 0b100000
    const val image = 0b1000000
    const val webFile = 0b10000000
    const val local = 0b100000000
    const val archive = 0b1000000000
    const val notShelf = 0b100_0000_0000

    const val allBookType = text or image or audio or video or webFile
    const val allBookTypeLocal = text or image or audio or video or webFile or local
    const val localTag = "loc_book"
    const val webDavTag = "webDav::"
}

@Suppress("ConstPropertyName")
object BookSourceType {
    const val default = 0
    const val audio = 1
    const val image = 2
    const val file = 3
    const val video = 4
}

@Suppress("ConstPropertyName")
object SourceType {
    const val book = 0
    const val rss = 1
}

object AppConst {
    const val UA_NAME = "User-Agent"
    const val MAX_THREAD = 16
    val dateFormat: SimpleDateFormat
        get() = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault())
    val timeFormat: SimpleDateFormat
        get() = SimpleDateFormat("HH:mm", Locale.getDefault())
    val androidId: String
        get() = io.legado.server.config.ServerRuntime.config.authSecret.take(16).padEnd(16, '0')
    val charsets = arrayOf("UTF-8", "GB2312", "GB18030", "GBK", "Unicode", "UTF-16", "UTF-16LE", "ASCII")
}

object AppLog {
    private val logger = LoggerFactory.getLogger("LegadoApp")

    fun put(message: String?, throwable: Throwable? = null, toast: Boolean = false) {
        if (throwable != null) {
            logger.warn(message ?: throwable.message, throwable)
        } else if (!message.isNullOrBlank()) {
            logger.info(message)
        }
    }

    fun putDebug(message: String?, throwable: Throwable? = null) {
        if (throwable != null) {
            logger.debug(message ?: throwable.message, throwable)
        } else if (!message.isNullOrBlank()) {
            logger.debug(message)
        }
    }
}
