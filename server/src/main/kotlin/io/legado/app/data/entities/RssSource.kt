package io.legado.app.data.entities

@Suppress("unused")
data class RssSource(
    var sourceUrl: String = "",
    var sourceName: String = "",
    var sourceIcon: String = "",
    var sourceGroup: String? = null,
    var sourceComment: String? = null,
    var enabled: Boolean = true,
    var variableComment: String? = null,
    override var jsLib: String? = null,
    override var enabledCookieJar: Boolean? = true,
    override var concurrentRate: String? = null,
    override var header: String? = null,
    override var loginUrl: String? = null,
    override var loginUi: String? = null,
    var loginCheckJs: String? = null,
    var coverDecodeJs: String? = null,
    var sortUrl: String? = null,
    var singleUrl: Boolean = false,
    var articleStyle: Int = 0,
    var ruleArticles: String? = null,
    var ruleNextPage: String? = null,
    var ruleTitle: String? = null,
    var rulePubDate: String? = null,
    var ruleDescription: String? = null,
    var ruleImage: String? = null,
    var ruleLink: String? = null,
    var ruleContent: String? = null,
    var contentWhitelist: String? = null,
    var contentBlacklist: String? = null,
    var shouldOverrideUrlLoading: String? = null,
    var style: String? = null,
    var enableJs: Boolean = true,
    var loadWithBaseUrl: Boolean = true,
    var injectJs: String? = null,
    var preloadJs: String? = null,
    var startHtml: String? = null,
    var startStyle: String? = null,
    var startJs: String? = null,
    var showWebLog: Boolean = false,
    var lastUpdateTime: Long = 0,
    var customOrder: Int = 0,
    var type: Int = 0,
    var preload: Boolean = false,
    var cacheFirst: Boolean = false,
    var searchUrl: String? = null,
    var redirectPolicy: String = "ASK_CROSS_ORIGIN",
) : BaseSource {

    override fun getTag(): String = sourceName
    override fun getKey(): String = sourceUrl
    override fun equals(other: Any?): Boolean = other is RssSource && other.sourceUrl == sourceUrl
    override fun hashCode(): Int = sourceUrl.hashCode()
}
