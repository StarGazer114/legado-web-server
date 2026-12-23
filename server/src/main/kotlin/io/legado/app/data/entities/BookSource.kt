package io.legado.app.data.entities

import io.legado.app.constant.AppPattern
import io.legado.app.data.entities.rule.BookInfoRule
import io.legado.app.data.entities.rule.ContentRule
import io.legado.app.data.entities.rule.ExploreRule
import io.legado.app.data.entities.rule.ReviewRule
import io.legado.app.data.entities.rule.SearchRule
import io.legado.app.data.entities.rule.TocRule
import io.legado.app.utils.splitNotBlank

@Suppress("unused")
data class BookSource(
    var bookSourceUrl: String = "",
    var bookSourceName: String = "",
    var bookSourceGroup: String? = null,
    var bookSourceType: Int = 0,
    var bookUrlPattern: String? = null,
    var customOrder: Int = 0,
    var enabled: Boolean = true,
    var enabledExplore: Boolean = true,
    override var jsLib: String? = null,
    override var enabledCookieJar: Boolean? = true,
    override var concurrentRate: String? = null,
    override var header: String? = null,
    override var loginUrl: String? = null,
    override var loginUi: String? = null,
    var loginCheckJs: String? = null,
    var coverDecodeJs: String? = null,
    var bookSourceComment: String? = null,
    var variableComment: String? = null,
    var lastUpdateTime: Long = 0,
    var respondTime: Long = 180000L,
    var weight: Int = 0,
    var exploreUrl: String? = null,
    var exploreScreen: String? = null,
    var ruleExplore: ExploreRule? = null,
    var searchUrl: String? = null,
    var ruleSearch: SearchRule? = null,
    var ruleBookInfo: BookInfoRule? = null,
    var ruleToc: TocRule? = null,
    var ruleContent: ContentRule? = null,
    var ruleReview: ReviewRule? = null,
    var eventListener: Boolean = false,
    var customButton: Boolean = false,
    var homepageModules: String? = null,
) : BaseSource {

    @Transient
    private var temporaryVariable: String? = null

    override fun getTag(): String = bookSourceName
    override fun getKey(): String = bookSourceUrl
    override fun setTemporaryVariable(variable: String?) { temporaryVariable = variable }
    override fun getTemporaryVariable(): String? = temporaryVariable

    override fun hashCode(): Int = bookSourceUrl.hashCode()
    override fun equals(other: Any?): Boolean = other is BookSource && other.bookSourceUrl == bookSourceUrl

    fun getSearchRule(): SearchRule = ruleSearch ?: SearchRule().also { ruleSearch = it }
    fun getExploreRule(): ExploreRule = ruleExplore ?: ExploreRule().also { ruleExplore = it }
    fun getBookInfoRule(): BookInfoRule = ruleBookInfo ?: BookInfoRule().also { ruleBookInfo = it }
    fun getTocRule(): TocRule = ruleToc ?: TocRule().also { ruleToc = it }
    fun getContentRule(): ContentRule = ruleContent ?: ContentRule().also { ruleContent = it }

    fun hasGroup(group: String): Boolean =
        bookSourceGroup?.splitNotBlank(AppPattern.splitGroupRegex)?.contains(group) == true
}
