package io.legado.app.data.entities

import com.google.gson.annotations.SerializedName
import io.legado.app.constant.BookType
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonObject

data class SearchBook(
    override var bookUrl: String = "",
    var origin: String = "",
    var originName: String = "",
    var type: Int = BookType.text,
    override var name: String = "",
    override var author: String = "",
    override var kind: String? = null,
    var coverUrl: String? = null,
    var intro: String? = null,
    override var wordCount: String? = null,
    var latestChapterTitle: String? = null,
    var tocUrl: String = "",
    var time: Long = System.currentTimeMillis(),
    override var variable: String? = null,
    var originOrder: Int = 0,
    var chapterWordCountText: String? = null,
    var chapterWordCount: Int = -1,
    var respondTime: Int = -1,
) : BaseBook, Comparable<SearchBook> {

    @Transient
    override var infoHtml: String? = null

    @Transient
    override var tocHtml: String? = null

    @delegate:Transient
    override val variableMap: HashMap<String, String> by lazy {
        GSON.fromJsonObject<HashMap<String, String>>(variable).getOrNull() ?: HashMap()
    }

    @delegate:Transient
    val origins: LinkedHashSet<String> by lazy { linkedSetOf(origin) }

    fun addOrigin(origin: String) { origins.add(origin) }

    override fun equals(other: Any?) = other is SearchBook && other.bookUrl == bookUrl
    override fun hashCode() = bookUrl.hashCode()
    override fun compareTo(other: SearchBook): Int = other.originOrder - this.originOrder

    fun toBook() = Book(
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
        listIntro = intro,
        tocUrl = tocUrl,
        originOrder = originOrder,
        variable = variable,
    ).apply {
        infoHtml = this@SearchBook.infoHtml
        tocHtml = this@SearchBook.tocHtml
    }
}

data class BookGroup(
    val groupId: Long = 1L,
    var groupName: String = "",
    var cover: String? = null,
    var order: Int = 0,
    var enableRefresh: Boolean = true,
    var show: Boolean = true,
    var bookSort: Int = -1,
    var isPrivate: Boolean = false,
) {
    companion object {
        const val IdAll = -1L
        const val IdLocal = -2L
        const val IdAudio = -3L
        const val IdNetNone = -4L
        const val IdLocalNone = -5L
    }
}

data class TxtTocRule(
    var id: Long = System.currentTimeMillis(),
    var name: String = "",
    @SerializedName(value = "chapterRule", alternate = ["rule"])
    var chapterRule: String = "",
    var volumeRule: String = "",
    var example: String? = null,
    var serialNumber: Int = -1,
    var enable: Boolean = true,
)

data class Cookie(
    var url: String = "",
    var cookie: String = "",
)

data class Cache(
    var key: String = "",
    var value: String? = null,
    var deadline: Long = 0L,
)
