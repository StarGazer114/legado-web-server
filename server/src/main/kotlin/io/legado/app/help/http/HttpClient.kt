package io.legado.app.help.http

import io.legado.app.utils.EncodingDetect
import io.legado.app.utils.NetworkUtils
import io.legado.app.utils.get
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.nio.charset.Charset
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class RequestMethod { GET, POST, HEAD }

data class StrResponse(
    val raw: Response,
    val body: String?,
) {
    var callTime: Int = 0
        private set

    fun putCallTime(time: Int) {
        callTime = time
    }

    constructor(reqUrl: String, body: String?) : this(
        buildSyntheticResponse(reqUrl, body),
        body,
    )

    val url: String get() = raw.request.url.toString()
    fun code(): Int = raw.code
    fun headers(): Headers = raw.headers
    fun isSuccessful(): Boolean = raw.isSuccessful
    fun raw(): Response = raw
}

private fun buildSyntheticResponse(reqUrl: String, body: String?): Response {
    val request = try {
        Request.Builder().url(reqUrl.ifBlank { "http://localhost/" }).build()
    } catch (_: Exception) {
        Request.Builder().url("http://localhost/").build()
    }
    return Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body((body ?: "").toResponseBody("text/plain".toMediaType()))
        .build()
}

object SSLHelper {
    val unsafeTrustManager: X509TrustManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    val unsafeSSLSocketFactory = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf<TrustManager>(unsafeTrustManager), SecureRandom())
    }.socketFactory
}

val okHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .sslSocketFactory(SSLHelper.unsafeSSLSocketFactory, SSLHelper.unsafeTrustManager)
        .hostnameVerifier { _, _ -> true }
        .connectionPool(ConnectionPool(32, 5, TimeUnit.MINUTES))
        .build()
}

private val proxyClients = ConcurrentHashMap<String, OkHttpClient>()

fun getProxyClient(proxy: String? = null): OkHttpClient {
    if (proxy.isNullOrBlank()) return okHttpClient
    return proxyClients.computeIfAbsent(proxy.trim()) { p ->
        val builder = okHttpClient.newBuilder()
        runCatching {
            val clean = p.trim()
            val (type, rest) = when {
                clean.startsWith("socks5://", true) || clean.startsWith("socks4://", true) ->
                    Proxy.Type.SOCKS to clean.substringAfter("://")
                clean.startsWith("http://", true) || clean.startsWith("https://", true) ->
                    Proxy.Type.HTTP to clean.substringAfter("://")
                else -> Proxy.Type.HTTP to clean
            }
            val hostPort = rest.substringAfter("@").substringBefore("/")
            val host = hostPort.substringBefore(":")
            val port = hostPort.substringAfter(":", "8080").toIntOrNull() ?: 8080
            builder.proxy(Proxy(type, InetSocketAddress(host, port)))
        }
        builder.build()
    }
}

suspend fun OkHttpClient.newCallResponse(
    retry: Int = 0,
    onCall: (Call) -> Unit = {},
    builder: Request.Builder.() -> Unit,
): Response {
    val req = Request.Builder().apply(builder).build()
    var lastError: Throwable? = null
    for (attempt in 0..retry.coerceAtLeast(0)) {
        try {
            return suspendCancellableCoroutine { cont ->
                val call = newCall(req)
                onCall(call)
                cont.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (!cont.isCancelled) cont.resumeWithException(e)
                    }
                    override fun onResponse(call: Call, response: Response) {
                        if (req.header(CookieManager.cookieJarHeader) != null) {
                            CookieManager.saveResponseCookies(req.url.toString(), response)
                        }
                        cont.resume(response)
                    }
                })
            }
        } catch (e: IOException) {
            lastError = e
        }
    }
    throw lastError ?: IOException("Request failed")
}

suspend fun OkHttpClient.newCallStrResponse(
    retry: Int = 0,
    encode: String? = null,
    builder: Request.Builder.() -> Unit,
): StrResponse {
    val resp = newCallResponse(retry, builder = builder)
    val text = resp.body?.text(encode)
    return StrResponse(resp, text)
}

fun ResponseBody.text(encode: String? = null): String {
    val bytes = bytes()
    if (bytes.isEmpty()) return ""
    val csName = encode?.takeIf { it.isNotBlank() }
        ?: contentType()?.charset()?.name()
        ?: EncodingDetect.getHtmlEncode(bytes)
    val cs = runCatching { Charset.forName(csName) }.getOrDefault(Charsets.UTF_8)
    return String(bytes, cs)
}

fun Request.Builder.addHeaders(headers: Map<String, String>) {
    headers.forEach { (k, v) ->
        if (k.isNotBlank()) header(k, v)
    }
}

fun Request.Builder.get(url: String, encodedQuery: String?) {
    if (encodedQuery.isNullOrEmpty()) {
        url(url)
    } else {
        url("$url?$encodedQuery")
    }
}

fun Request.Builder.get(url: String, queryMap: Map<String, String>, encoded: Boolean = false) {
    if (queryMap.isEmpty()) {
        url(url)
        return
    }
    val sb = StringBuilder(url)
    sb.append(if (url.contains("?")) "&" else "?")
    queryMap.entries.forEachIndexed { idx, (k, v) ->
        if (idx > 0) sb.append("&")
        if (encoded) sb.append("$k=$v")
        else sb.append("${java.net.URLEncoder.encode(k, "UTF-8")}=${java.net.URLEncoder.encode(v, "UTF-8")}")
    }
    url(sb.toString())
}

fun Request.Builder.postForm(encodedForm: String) {
    post(encodedForm.toRequestBody("application/x-www-form-urlencoded; charset=UTF-8".toMediaType()))
}

fun Request.Builder.postForm(formMap: Map<String, String>, encoded: Boolean = false) {
    val form = FormBody.Builder()
    formMap.forEach { (k, v) ->
        if (encoded) form.addEncoded(k, v) else form.add(k, v)
    }
    post(form.build())
}

fun Request.Builder.postJson(json: String?) {
    val body = (json ?: "").toRequestBody("application/json; charset=UTF-8".toMediaType())
    post(body)
}

fun Request.Builder.postMultipart(type: String?, formMap: Map<String, Any>) {
    val mp = MultipartBody.Builder().setType(MultipartBody.FORM)
    formMap.forEach { (k, v) ->
        mp.addFormDataPart(k, v.toString())
    }
    post(mp.build())
}
