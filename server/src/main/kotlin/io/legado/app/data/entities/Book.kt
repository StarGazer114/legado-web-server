package io.legado.app.data.entities

import io.legado.app.constant.AppPattern
import io.legado.app.constant.BookType
import io.legado.app.utils.GSON
import io.legado.app.utils.MD5Utils
import io.legado.app.utils.fromJsonObject
import java.nio.charset.Charset
import java.time.LocalDate
import kotlin.math.max

data class Book(
    override var bookUrl: String = "",
    var tocUrl: String = "",
    var origin: String = BookType.localTag,
    var originName: String = "",
    override var name: String = "",
    override var author: String = "",
    override var kind: String? = null,
    var customTag: String? = null,
    var seriesId: String? = null,
    var seriesOrder: Int = 0,
    var coverUrl: String? = null,
    var customCoverUrl: String? = null,
    var intro: String? = null,
    var customIntro: String? = null,
    var remark: String? = null,
    var charset: String? = null,
    var type: Int = BookType.text,
    var group: Long = 0,
    var isPrivate: Boolean = false,
    var latestChapterTitle: String? = null,
    var latestChapterTime: Long = System.currentTimeMillis(),
    var lastCheckTime: Long = System.currentTimeMillis(),
    var lastCheckCount: Int = 0,
    var totalChapterNum: Int = 0,
    var durChapterTitle: String? = null,
    var durChapterIndex: Int = 0,
    var durChapterPos: Int = 0,
    var durChapterTime: Long = System.currentTimeMillis(),
    override var wordCount: String? = null,
    var canUpdate: Boolean = true,
    var disableReadRecord: Boolean = false,
    var order: Int = 0,
    var originOrder: Int = 0,
    override var variable: String? = null,
    var readConfig: ReadConfig? = null,
    var syncTime: Long = 0L,
    var listIntro: String? = null,
) : BaseBook {

    init {
        kind = kind?.take(1000)
        intro = intro?.take(5000)
        listIntro = listIntro?.take(5000)
        customTag = customTag?.take(1000)
        seriesId = seriesId?.take(200)
        customIntro = customIntro?.take(5000)
        remark = remark?.take(1000)
        latestChapterTitle = latestChapterTitle?.take(200)
        durChapterTitle = durChapterTitle?.take(200)
    }

    @delegate:Transient
    override val variableMap: HashMap<String, String> by lazy {
        GSON.fromJsonObject<HashMap<String, String>>(variable).getOrNull() ?: hashMapOf()
    }

    @Transient
    override var infoHtml: String? = null

    @Transient
    override var tocHtml: String? = null

    @Transient
    var downloadUrls: List<String>? = null

    @Transient
    private var folderName: String? = null

    val lastChapterIndex: Int get() = totalChapterNum - 1

    fun getRealAuthor() = author.replace(AppPattern.authorRegex, "")

    fun getUnreadChapterNum() = max(totalChapterNum - durChapterIndex - 1, 0)

    fun getDisplayCover() = if (customCoverUrl.isNullOrEmpty()) coverUrl else customCoverUrl

    fun getDisplayIntro() = if (customIntro.isNullOrEmpty()) intro else customIntro

    fun fileCharset(): Charset = runCatching { charset(charset ?: "UTF-8") }.getOrDefault(Charsets.UTF_8)

    val config: ReadConfig
        get() {
            if (readConfig == null) readConfig = ReadConfig()
            return readConfig!!
        }

    fun getReverseToc(): Boolean = config.reverseToc
    fun setReverseToc(reverseToc: Boolean) { config.reverseToc = reverseToc }

    fun getReSegment(): Boolean = config.reSegment
    fun setReSegment(reSegment: Boolean) { config.reSegment = reSegment }

    fun getImageStyle(): String? = config.imageStyle
    fun setImageStyle(imageStyle: String?) { config.imageStyle = imageStyle }

    fun getSplitLongChapter(): Boolean = config.splitLongChapter
    fun setSplitLongChapter(split: Boolean) { config.splitLongChapter = split }

    fun getDelTag(tag: Long): Boolean = config.delTag and tag == tag

    fun getUseReplaceRule(defaultReplaceEnabled: Boolean = true): Boolean {
        config.useReplaceRule?.let { return it }
        if (isImage || isEpub) return false
        return defaultReplaceEnabled
    }

    fun getFolderName(): String {
        folderName?.let { return it }
        val cleanName = name.replace(AppPattern.fileNameRegex, "").take(9)
        folderName = cleanName + MD5Utils.md5Encode16(bookUrl)
        return folderName!!
    }

    fun toSearchBook() = SearchBook(
        name = name,
        author = author,
        kind = kind,
        bookUrl = bookUrl,
        origin = origin,
        originName = originName,
        type = type,
        wordCount = wordCount,
        latestChapterTitle = latestChapterTitle,
        coverUrl = coverUrl,
        intro = intro,
        tocUrl = tocUrl,
        originOrder = originOrder,
        variable = variable,
    ).apply {
        infoHtml = this@Book.infoHtml
        tocHtml = this@Book.tocHtml
    }

    val isLocal: Boolean
        get() = origin == BookType.localTag || origin.startsWith(BookType.webDavTag) || (type and BookType.local) > 0

    fun getRemoteUrl(): String? {
        if (origin.startsWith(BookType.webDavTag)) {
            return origin.substring(BookType.webDavTag.length).trim().takeIf { it.isNotEmpty() }
        }
        return null
    }

    val isImage: Boolean
        get() = (type and BookType.image) > 0

    val isAudio: Boolean
        get() = (type and BookType.audio) > 0

    val isEpub: Boolean
        get() = isLocal && originName.endsWith(".epub", ignoreCase = true)

    val isUmd: Boolean
        get() = isLocal && originName.endsWith(".umd", ignoreCase = true)

    val isMobi: Boolean
        get() = isLocal && (originName.endsWith(".mobi", ignoreCase = true)
            || originName.endsWith(".azw3", ignoreCase = true)
            || originName.endsWith(".azw", ignoreCase = true))

    val isMarkdown: Boolean
        get() = isLocal && (originName.endsWith(".md", ignoreCase = true)
            || originName.endsWith(".markdown", ignoreCase = true))

    val isTxt: Boolean
        get() = isLocal && originName.endsWith(".txt", ignoreCase = true)

    val isLocalManga: Boolean
        get() = isLocal && isImage

    fun upType() {
        if (type < 8) {
            type = when (type) {
                1 -> BookType.audio
                2 -> BookType.image
                3 -> BookType.webFile
                4 -> BookType.video
                else -> BookType.text
            }
        }
        if (origin == BookType.localTag || origin.startsWith(BookType.webDavTag)) {
            type = type or BookType.local
        }
    }

    @Suppress("ConstPropertyName")
    companion object {
        const val hTag = 2L
        const val rubyTag = 4L
        const val imgStyleDefault = "DEFAULT"
        const val imgStyleFull = "FULL"
        const val imgStyleText = "TEXT"
        const val imgStyleSingle = "SINGLE"
    }

    data class ReadConfig(
        var reverseToc: Boolean = false,
        var pageAnim: Int? = null,
        var reSegment: Boolean = false,
        var imageStyle: String? = null,
        var useReplaceRule: Boolean? = null,
        var delTag: Long = 0L,
        var ttsEngine: String? = null,
        var splitLongChapter: Boolean = true,
        var readSimulating: Boolean = false,
        var startDate: String? = null,
        var startChapter: Int? = null,
        var dailyChapters: Int = 3,
        val mangaColorFilter: String? = null,
        var mangaScrollMode: Int? = null,
        var webtoonSidePaddingDp: Int? = null,
        var mangaBackground: String? = null,
        var fixedType: Boolean = false,
        var translationMode: Boolean = false,
        var openCredits: Int = 0,
        var closeCredits: Int = 0,
        var playMode: Int = 0,
        var audioGain: Int = 0,
    )
}
