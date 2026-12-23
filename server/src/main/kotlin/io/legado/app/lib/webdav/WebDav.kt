package io.legado.app.lib.webdav

import io.legado.app.constant.AppLog
import io.legado.app.exception.NoStackTraceException
import io.legado.app.help.http.newCallResponse
import io.legado.app.help.http.okHttpClient
import io.legado.app.help.http.text
import io.legado.app.model.analyzeRule.CustomUrl
import io.legado.app.utils.NetworkUtils
import io.legado.app.utils.findNS
import io.legado.app.utils.findNSPrefix
import io.legado.app.utils.printOnDebug
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.MalformedURLException
import java.net.URL
import java.nio.charset.StandardCharsets
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

open class WebDavException(msg: String) : Exception(msg)
class ObjectNotFoundException(msg: String) : WebDavException(msg)

data class Authorization(val username: String, val password: String) {
    val name: String = "Authorization"
    val data: String = Credentials.basic(username, password, StandardCharsets.UTF_8)
}

class WebDavFile(
    path: String,
    authorization: Authorization,
    val displayName: String,
    val urlName: String,
    val size: Long,
    val contentType: String,
    val resourceType: String,
    val lastModify: Long,
) : WebDav(path, authorization) {
    val isDir: Boolean get() = isDir(contentType, resourceType)

    companion object {
        fun isDir(contentType: String, resourceType: String): Boolean {
            return contentType == "httpd/unix-directory" ||
                resourceType.contains("collection", ignoreCase = true)
        }
    }
}

@Suppress("unused", "MemberVisibilityCanBePrivate")
open class WebDav(
    val path: String,
    val authorization: Authorization,
) {
    companion object {
        private val dateTimeFormatter = DateTimeFormatter.RFC_1123_DATE_TIME
        private const val DIR =
            """<?xml version="1.0"?>
            <a:propfind xmlns:a="DAV:">
                <a:prop>
                    <a:displayname/>
                    <a:resourcetype/>
                    <a:getcontentlength/>
                    <a:creationdate/>
                    <a:getlastmodified/>
                </a:prop>
            </a:propfind>"""

        private const val EXISTS =
            """<?xml version="1.0"?>
            <propfind xmlns="DAV:">
               <prop>
                  <resourcetype />
               </prop>
            </propfind>"""

        private const val DEFAULT_CONTENT_TYPE = "application/octet-stream"
    }

    private val url: URL = URL(CustomUrl(path).getUrl())
    private val httpUrl: String? by lazy {
        val raw = url.toString()
            .replace("davs://", "https://")
            .replace("dav://", "http://")
        runCatching { raw.toHttpUrl().toString() }.getOrNull()
    }
    private val host: String?
        get() = url.host?.let {
            if (it.startsWith("[")) it.substring(1, it.lastIndex) else it
        }

    private val webDavClient by lazy {
        val authInterceptor = Interceptor { chain ->
            var request = chain.request()
            if (request.url.host.equals(host, true)) {
                request = request.newBuilder()
                    .header(authorization.name, authorization.data)
                    .build()
            }
            chain.proceed(request)
        }
        okHttpClient.newBuilder().run {
            callTimeout(0, TimeUnit.SECONDS)
            readTimeout(120, TimeUnit.SECONDS)
            interceptors().add(0, authInterceptor)
            addNetworkInterceptor(authInterceptor)
            build()
        }
    }

    private fun decodeForPath(str: String): String {
        if (str.isEmpty()) return ""
        val result = StringBuilder(str.length)
        var begin = 0
        var i = 0
        while (i < str.length) {
            val c = str[i]
            if (c == '%' || c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F') {
                i++
                continue
            }
            if (i > begin) result.append(decodeSub(str, begin, i))
            result.append(c)
            begin = i + 1
            i++
        }
        if (begin < str.length) result.append(decodeSub(str, begin, str.length))
        return result.toString()
    }

    private fun decodeSub(str: String, begin: Int, end: Int): String =
        String(decodePercent(str.substring(begin, end).toByteArray(Charsets.ISO_8859_1)), Charsets.UTF_8)

    private fun decodePercent(bytes: ByteArray): ByteArray {
        val buffer = ByteArrayOutputStream(bytes.size)
        var i = 0
        while (i < bytes.size) {
            val b = bytes[i].toInt() and 0xFF
            if (b == '%'.code && i + 2 < bytes.size) {
                val u = Character.digit((bytes[i + 1].toInt() and 0xFF).toChar(), 16)
                val l = Character.digit((bytes[i + 2].toInt() and 0xFF).toChar(), 16)
                if (u >= 0 && l >= 0) {
                    buffer.write((u shl 4) + l)
                    i += 3
                    continue
                }
            }
            buffer.write(b)
            i++
        }
        return buffer.toByteArray()
    }

    @Throws(WebDavException::class)
    suspend fun listFiles(): List<WebDavFile> {
        propFindResponse()?.let { body ->
            val normalizedSelf = path.trimEnd('/')
            return parseBody(body).filter {
                it.path.trimEnd('/') != normalizedSelf
            }
        }
        return emptyList()
    }

    @Throws(WebDavException::class)
    private suspend fun propFindResponse(depth: Int = 1): String? {
        val u = httpUrl ?: return null
        return webDavClient.newCallResponse {
            url(u)
            addHeader("Depth", depth.toString())
            method("PROPFIND", DIR.toRequestBody("text/plain".toMediaType()))
        }.use { resp ->
            checkResult(resp)
            resp.body?.text()
        }
    }

    private fun parseBody(s: String): List<WebDavFile> {
        val list = ArrayList<WebDavFile>()
        val document = runCatching { Jsoup.parse(s, Parser.xmlParser()) }.getOrElse { Jsoup.parse(s) }
        val ns = document.findNSPrefix("DAV:")
        val elements = document.findNS("response", ns)
        val urlStr = httpUrl ?: return list
        val baseUrl = NetworkUtils.getBaseUrl(urlStr)
        for (element in elements) {
            val hrefEl = element.findNS("href", ns).firstOrNull() ?: continue
            val href = hrefEl.text()
            val hrefDecode = decodeForPath(href)
            val fileName = hrefDecode.removeSuffix("/").substringAfterLast("/")
            try {
                val urlName = hrefDecode.ifEmpty { url.file.replace("/", "") }
                val displayName = element.findNS("displayname", ns).firstOrNull()?.text()
                    ?.takeIf { it.isNotEmpty() }?.let { decodeForPath(it) } ?: fileName
                val contentType = element.findNS("getcontenttype", ns).firstOrNull()?.text().orEmpty()
                val resourceType = element.findNS("resourcetype", ns).firstOrNull()?.html()?.trim().orEmpty()
                val size = runCatching {
                    element.findNS("getcontentlength", ns).firstOrNull()?.text()?.toLong() ?: 0L
                }.getOrDefault(0L)
                val lastModify = runCatching {
                    element.findNS("getlastmodified", ns).firstOrNull()?.text()?.let {
                        ZonedDateTime.parse(it, dateTimeFormatter).toInstant().toEpochMilli()
                    }
                }.getOrNull() ?: 0L
                var fullURL = NetworkUtils.getAbsoluteURL(baseUrl, hrefDecode)
                if (WebDavFile.isDir(contentType, resourceType) && !fullURL.endsWith("/")) {
                    fullURL += "/"
                }
                list.add(
                    WebDavFile(
                        fullURL, authorization, displayName, urlName, size, contentType, resourceType, lastModify
                    )
                )
            } catch (e: MalformedURLException) {
                e.printOnDebug()
            }
        }
        return list
    }

    suspend fun exists(): Boolean {
        val u = httpUrl ?: return false
        return runCatching {
            webDavClient.newCallResponse {
                url(u)
                addHeader("Depth", "0")
                method("PROPFIND", EXISTS.toRequestBody("application/xml".toMediaType()))
            }.use { it.isSuccessful }
        }.onFailure { currentCoroutineContext().ensureActive() }.getOrDefault(false)
    }

    suspend fun check(): Boolean {
        return runCatching {
            webDavClient.newCallResponse {
                url(url)
                addHeader("Depth", "0")
                method("PROPFIND", EXISTS.toRequestBody("application/xml".toMediaType()))
            }.use { it.code != 401 && it.code != 403 }
        }.onFailure { currentCoroutineContext().ensureActive() }.getOrDefault(false)
    }

    suspend fun makeAsDir(): Boolean {
        val u = httpUrl ?: return false
        return runCatching {
            if (!exists()) {
                webDavClient.newCallResponse {
                    url(u)
                    method("MKCOL", null)
                }.use { checkResult(it) }
            }
        }.onFailure {
            currentCoroutineContext().ensureActive()
            AppLog.putDebug("WebDav MKCOL failed: ${it.message}", it)
        }.isSuccess
    }

    @Throws(WebDavException::class)
    suspend fun downloadTo(savedPath: String, replaceExisting: Boolean) {
        val file = File(savedPath)
        if (file.exists() && !replaceExisting) return
        file.parentFile?.mkdirs()
        downloadInputStream().use { input ->
            FileOutputStream(file).use { input.copyTo(it) }
        }
    }

    @Throws(WebDavException::class)
    suspend fun download(): ByteArray = downloadInputStream().use { it.readBytes() }

    @Throws(WebDavException::class)
    suspend fun downloadInputStream(): InputStream {
        val u = httpUrl ?: throw WebDavException("WebDav url 为空")
        val resp = webDavClient.newCallResponse { url(u) }
        checkResult(resp)
        return resp.body?.byteStream() ?: throw WebDavException("WebDav 响应体为空")
    }

    @Throws(WebDavException::class)
    suspend fun upload(file: File, contentType: String = DEFAULT_CONTENT_TYPE) {
        runCatching {
            withContext(Dispatchers.IO) {
                if (!file.exists()) throw WebDavException("文件不存在")
                val u = httpUrl ?: throw WebDavException("url不能为空")
                webDavClient.newCallResponse {
                    url(u)
                    put(file.asRequestBody(contentType.toMediaType()))
                }.use { checkResult(it) }
            }
        }.onFailure {
            currentCoroutineContext().ensureActive()
            throw WebDavException("WebDav上传失败: ${it.message}")
        }
    }

    @Throws(WebDavException::class)
    suspend fun upload(byteArray: ByteArray, contentType: String = DEFAULT_CONTENT_TYPE) {
        runCatching {
            withContext(Dispatchers.IO) {
                val u = httpUrl ?: throw NoStackTraceException("url不能为空")
                webDavClient.newCallResponse {
                    url(u)
                    put(byteArray.toRequestBody(contentType.toMediaType()))
                }.use { checkResult(it) }
            }
        }.onFailure {
            currentCoroutineContext().ensureActive()
            throw WebDavException("WebDav上传失败: ${it.message}")
        }
    }

    suspend fun delete(): Boolean {
        val u = httpUrl ?: return false
        return runCatching {
            webDavClient.newCallResponse {
                url(u)
                method("DELETE", null)
            }.use { checkResult(it) }
        }.onFailure { currentCoroutineContext().ensureActive() }.isSuccess
    }

    private fun checkResult(response: Response) {
        if (!response.isSuccessful) {
            val body = response.body?.string().orEmpty()
            if (response.code == 404) {
                throw ObjectNotFoundException("$path doesn't exist. code: 404")
            }
            if (response.message.isNotBlank() || body.isBlank()) {
                throw WebDavException("$url\n${response.code}:${response.message}")
            }
            val document = Jsoup.parse(body)
            val exception = document.getElementsByTag("s:exception").firstOrNull()?.text()
            val message = document.getElementsByTag("s:message").firstOrNull()?.text()
            if (exception == "ObjectNotFound") {
                throw ObjectNotFoundException(message ?: "$path doesn't exist. code:${response.code}")
            }
            throw WebDavException(message ?: "WebDAV error code:${response.code}")
        }
    }
}
