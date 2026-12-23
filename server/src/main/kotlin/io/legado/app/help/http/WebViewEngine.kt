package io.legado.app.help.http

import io.legado.app.constant.AppLog
import io.legado.server.config.ServerRuntime

/**
 * Pluggable interface for book sources requiring webView: true or java.webView(...).
 * Default lightweight server uses [HttpFallbackWebViewEngine]; can be swapped for a CDP/Playwright
 * engine without changing AnalyzeUrl or JsExtensions.
 */
interface WebViewEngine {
    suspend fun fetch(
        url: String?,
        html: String?,
        javaScript: String?,
        headerMap: Map<String, String>?,
        sourceRegex: String? = null,
        overrideUrlRegex: String? = null,
        encode: String? = null,
    ): StrResponse
}

class HttpFallbackWebViewEngine : WebViewEngine {
    override suspend fun fetch(
        url: String?,
        html: String?,
        javaScript: String?,
        headerMap: Map<String, String>?,
        sourceRegex: String?,
        overrideUrlRegex: String?,
        encode: String?,
    ): StrResponse {
        if (!html.isNullOrEmpty()) {
            return StrResponse(url ?: "http://localhost/", html)
        }
        val targetUrl = url?.takeIf { it.isNotBlank() }
            ?: return StrResponse("http://localhost/", "")
        AppLog.putDebug("WebView fallback HTTP fetch (headless Chromium not enabled): $targetUrl")
        return okHttpClient.newCallStrResponse(encode = encode) {
            url(targetUrl)
            header("User-Agent", ServerRuntime.config.userAgent)
            headerMap?.let { addHeaders(it) }
        }
    }
}

object WebViewEngineRegistry {
    @Volatile
    var engine: WebViewEngine = HttpFallbackWebViewEngine()
}
