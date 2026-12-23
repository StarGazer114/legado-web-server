package io.legado.app.help

import com.script.rhino.rhinoContextOrNull
import io.legado.app.constant.AppLog
import io.legado.app.data.entities.BaseSource
import io.legado.app.help.crypto.AsymmetricCrypto
import io.legado.app.help.crypto.Sign
import io.legado.app.help.crypto.SymmetricCryptoAndroid
import io.legado.app.help.crypto.digest
import io.legado.app.help.crypto.hexToByteArray
import io.legado.app.help.crypto.hmac
import io.legado.app.help.crypto.toHexString
import io.legado.app.help.http.CookieStore
import io.legado.app.help.http.StrResponse
import io.legado.app.help.http.WebViewEngineRegistry
import io.legado.app.model.Debug
import io.legado.app.model.analyzeRule.AnalyzeUrl
import io.legado.app.utils.*
import io.legado.server.config.ServerRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.jsoup.Connection
import org.jsoup.Jsoup
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLEncoder
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.ZipInputStream
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

@Suppress("unused")
interface JsEncodeUtils {
    fun md5Encode(str: String): String = MD5Utils.md5Encode(str)
    fun md5Encode16(str: String): String = MD5Utils.md5Encode16(str)

    fun digestHex(data: String, algorithm: String): String =
        digest(algorithm, data.toByteArray(StandardCharsets.UTF_8)).toHexString()

    fun digestBase64Str(data: String, algorithm: String): String =
        EncoderUtils.base64Encode(digest(algorithm, data.toByteArray(StandardCharsets.UTF_8)))

    fun HMacHex(data: String, algorithm: String, key: String): String =
        hmac(algorithm, key.toByteArray(), data.toByteArray()).toHexString()

    fun HMacBase64(data: String, algorithm: String, key: String): String =
        EncoderUtils.base64Encode(hmac(algorithm, key.toByteArray(), data.toByteArray()))

    fun base64Decode(str: String): String = EncoderUtils.base64Decode(str)
    fun base64Decode(str: String, flags: Int): String = EncoderUtils.base64Decode(str, flags)
    fun base64Decode(str: String, charset: String): String {
        val bytes = EncoderUtils.base64DecodeToByteArray(str) ?: return ""
        return String(bytes, Charset.forName(charset))
    }

    fun base64DecodeToByteArray(str: String?): ByteArray? = EncoderUtils.base64DecodeToByteArray(str)
    fun base64DecodeToByteArray(str: String?, flags: Int): ByteArray? = EncoderUtils.base64DecodeToByteArray(str, flags)

    fun base64Encode(str: String): String = EncoderUtils.base64Encode(str)
    fun base64Encode(str: String, flags: Int): String = EncoderUtils.base64Encode(str, flags)
    fun base64Encode(bytes: ByteArray): String = EncoderUtils.base64Encode(bytes)

    fun hexDecodeToByteArray(hex: String): ByteArray = hex.hexToByteArray()
    fun hexDecodeToString(hex: String): String = String(hex.hexToByteArray(), StandardCharsets.UTF_8)
    fun hexEncodeToString(utf8: String): String = utf8.toByteArray(StandardCharsets.UTF_8).toHexString()
    fun hexEncodeToString(bytes: ByteArray): String = bytes.toHexString()

    fun createSymmetricCrypto(transformation: String, key: ByteArray, iv: ByteArray?): SymmetricCryptoAndroid =
        SymmetricCryptoAndroid(transformation, key).apply { if (iv != null) setIv(iv) }

    fun createSymmetricCrypto(transformation: String, key: String, iv: String?): SymmetricCryptoAndroid =
        SymmetricCryptoAndroid(transformation, key.toByteArray()).apply { if (iv != null) setIv(iv.toByteArray()) }

    fun createSymmetricCrypto(transformation: String, key: String): SymmetricCryptoAndroid =
        SymmetricCryptoAndroid(transformation, key.toByteArray())

    fun createAsymmetricCrypto(algorithm: String): AsymmetricCrypto = AsymmetricCrypto(algorithm)
    fun createSign(algorithm: String): Sign = Sign(algorithm)

    fun aesBase64DecodeToString(str: String, key: String, transformation: String, iv: String): String? =
        runCatching {
            createSymmetricCrypto(transformation, key, iv).decryptStr(str)
        }.getOrNull()

    fun aesDecodeToString(data: String, key: String, transformation: String, iv: String): String? =
        aesBase64DecodeToString(data, key, transformation, iv)

    fun aesEncodeToBase64String(data: String, key: String, transformation: String, iv: String): String? =
        runCatching {
            createSymmetricCrypto(transformation, key, iv).encryptBase64(data)
        }.getOrNull()

    fun strToBytes(str: String): ByteArray = str.toByteArray(StandardCharsets.UTF_8)
    fun strToBytes(str: String, charset: String): ByteArray = str.toByteArray(Charset.forName(charset))
    fun bytesToStr(bytes: ByteArray): String = String(bytes, StandardCharsets.UTF_8)
    fun bytesToStr(bytes: ByteArray, charset: String): String = String(bytes, Charset.forName(charset))
}

@Suppress("unused")
interface JsExtensions : JsEncodeUtils {
    fun getSource(): BaseSource?
    fun getTag(): String?

    private val context: CoroutineContext
        get() = rhinoContextOrNull?.coroutineContext ?: EmptyCoroutineContext

    fun ajax(url: Any): String? = ajax(url, null)

    fun ajax(url: Any, callTimeout: Long?): String? {
        val urlStr = if (url is List<*>) url.firstOrNull().toString() else url.toString()
        val analyzeUrl = AnalyzeUrl(
            urlStr,
            source = getSource(),
            callTimeout = callTimeout,
            coroutineContext = context,
        )
        return runCatching { analyzeUrl.getStrResponse().body }
            .onFailure { AppLog.putDebug("ajax($urlStr) error: ${it.message}", it) }
            .getOrElse { it.stackTraceStr }
    }

    fun ajaxAll(urlList: Array<String>): Array<StrResponse> = ajaxAll(urlList, false)

    fun ajaxAll(urlList: Array<String>, skipRateLimit: Boolean): Array<StrResponse> {
        return runBlocking(context) {
            urlList.asFlow().mapAsync(ServerRuntime.config.threadCount) { u ->
                AnalyzeUrl(u, source = getSource(), coroutineContext = coroutineContext)
                    .getStrResponseAwait()
            }.flowOn(Dispatchers.IO).toList().toTypedArray()
        }
    }

    fun connect(urlStr: String): StrResponse = connect(urlStr, null, null)
    fun connect(urlStr: String, header: String?): StrResponse = connect(urlStr, header, null)

    fun connect(urlStr: String, header: String?, callTimeout: Long?): StrResponse {
        val headerMap = GSON.fromJsonObject<Map<String, String>>(header).getOrNull()
        val analyzeUrl = AnalyzeUrl(
            urlStr,
            headerMapF = headerMap,
            source = getSource(),
            callTimeout = callTimeout,
            coroutineContext = context,
        )
        return runCatching { analyzeUrl.getStrResponse() }
            .getOrElse { StrResponse(analyzeUrl.url, it.stackTraceStr) }
    }

    fun get(urlStr: String, headers: Map<String, String>): Connection.Response {
        return Jsoup.connect(urlStr)
            .sslSocketFactory(io.legado.app.help.http.SSLHelper.unsafeSSLSocketFactory)
            .ignoreContentType(true)
            .followRedirects(false)
            .headers(headers)
            .method(Connection.Method.GET)
            .execute()
    }

    fun head(urlStr: String, headers: Map<String, String>): Connection.Response {
        return Jsoup.connect(urlStr)
            .sslSocketFactory(io.legado.app.help.http.SSLHelper.unsafeSSLSocketFactory)
            .ignoreContentType(true)
            .followRedirects(false)
            .headers(headers)
            .method(Connection.Method.HEAD)
            .execute()
    }

    fun post(urlStr: String, body: String, headers: Map<String, String>): Connection.Response {
        return Jsoup.connect(urlStr)
            .sslSocketFactory(io.legado.app.help.http.SSLHelper.unsafeSSLSocketFactory)
            .ignoreContentType(true)
            .followRedirects(false)
            .requestBody(body)
            .headers(headers)
            .method(Connection.Method.POST)
            .execute()
    }

    fun webView(html: String?, url: String?, js: String?): String? = webView(html, url, js, false)

    fun webView(html: String?, url: String?, js: String?, cacheFirst: Boolean): String? {
        return runBlocking(context) {
            WebViewEngineRegistry.engine.fetch(
                url = url,
                html = html,
                javaScript = js,
                headerMap = getSource()?.getHeaderMap(ServerRuntime.config.userAgent, true),
            ).body
        }
    }

    fun getCookie(tag: String, key: String? = null): String {
        return if (key != null) CookieStore.getKey(tag, key) else CookieStore.getCookie(tag)
    }

    fun encodeURI(str: String): String = runCatching { URLEncoder.encode(str, "UTF-8") }.getOrDefault(str)
    fun encodeURI(str: String, enc: String): String = runCatching { URLEncoder.encode(str, enc) }.getOrDefault(str)

    fun htmlFormat(str: String): String = HtmlFormatter.formatKeepImg(str)

    fun t2s(text: String): String = ChineseUtils.t2s(text)
    fun s2t(text: String): String = ChineseUtils.s2t(text)

    fun timeFormat(time: Long): String = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(time))
    fun timeFormatUTC(time: Long, format: String, sh: Int): String {
        val utc = SimpleTimeZone(sh * 3600000, "UTC")
        return SimpleDateFormat(format, Locale.getDefault()).apply { timeZone = utc }.format(Date(time))
    }

    fun utf8ToGbk(str: String): String {
        val utf8 = String(str.toByteArray(StandardCharsets.UTF_8))
        val unicode = String(utf8.toByteArray(), StandardCharsets.UTF_8)
        return String(unicode.toByteArray(Charset.forName("GBK")))
    }

    fun toURL(urlStr: String): JsURL = JsURL(urlStr)
    fun toURL(url: String, baseUrl: String? = null): JsURL = JsURL(url, baseUrl)

    fun randomUUID(): String = UUID.randomUUID().toString()
    fun androidId(): String = io.legado.app.constant.AppConst.androidId
    fun getWebViewUA(): String = ServerRuntime.config.userAgent

    fun log(msg: Any?): Any? {
        val tag = getTag()
        if (tag != null) Debug.log(tag, "$msg")
        AppLog.putDebug("JS[$tag]: $msg")
        return msg
    }

    fun logType(any: Any?) {
        log(any?.javaClass?.name ?: "null")
    }

    fun toast(msg: Any?) { log("toast: $msg") }
    fun longToast(msg: Any?) { log("longToast: $msg") }

    fun getZipStringContent(url: String, path: String, charsetName: String = "UTF-8"): String {
        val bytes = AnalyzeUrl(url, source = getSource(), coroutineContext = context).getByteArray()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == path) {
                    return String(zis.readBytes(), Charset.forName(charsetName))
                }
                entry = zis.nextEntry
            }
        }
        return ""
    }

    fun cacheFile(urlStr: String, saveTime: Int = 0): String {
        val key = md5Encode16(urlStr)
        CacheManager.get(key)?.let { return it }
        val value = ajax(urlStr) ?: ""
        CacheManager.put(key, value, saveTime)
        return value
    }

    fun getFile(path: String): File {
        val root = ServerRuntime.paths.cacheDir.canonicalFile
        val target = File(root, path).canonicalFile
        require(target.path.startsWith(root.path)) { "Access outside cache directory denied" }
        return target
    }
}
