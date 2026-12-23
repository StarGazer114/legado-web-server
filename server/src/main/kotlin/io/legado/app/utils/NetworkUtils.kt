package io.legado.app.utils

import io.legado.app.constant.AppLog
import okhttp3.internal.publicsuffix.PublicSuffixDatabase
import java.net.URL
import java.util.BitSet

@Suppress("unused")
object NetworkUtils {

    private val ipv4Pattern =
        Regex("^(25[0-5]|2[0-4]\\d|[0-1]?\\d?\\d)\\.(25[0-5]|2[0-4]\\d|[0-1]?\\d?\\d)\\.(25[0-5]|2[0-4]\\d|[0-1]?\\d?\\d)\\.(25[0-5]|2[0-4]\\d|[0-1]?\\d?\\d)$")

    fun isAvailable(): Boolean = true

    private val notNeedEncodingQuery: BitSet by lazy {
        BitSet(256).apply {
            for (i in 'a'.code..'z'.code) set(i)
            for (i in 'A'.code..'Z'.code) set(i)
            for (i in '0'.code..'9'.code) set(i)
            for (c in "!$&()*+,-./:;=?@[\\]^_`{|}~") set(c.code)
        }
    }

    private val notNeedEncodingForm: BitSet by lazy {
        BitSet(256).apply {
            for (i in 'a'.code..'z'.code) set(i)
            for (i in 'A'.code..'Z'.code) set(i)
            for (i in '0'.code..'9'.code) set(i)
            for (c in "*-._") set(c.code)
        }
    }

    private fun isHexDigit(c: Char) = c in '0'..'9' || c in 'A'..'F' || c in 'a'..'f'

    fun encodedQuery(str: String): Boolean {
        var i = 0
        while (i < str.length) {
            val c = str[i]
            if (c.code < 256 && notNeedEncodingQuery.get(c.code)) {
                i++; continue
            }
            if (c == '%' && i + 2 < str.length && isHexDigit(str[i + 1]) && isHexDigit(str[i + 2])) {
                i += 3; continue
            }
            return false
        }
        return true
    }

    fun encodedForm(str: String): Boolean {
        var i = 0
        while (i < str.length) {
            val c = str[i]
            if (c.code < 256 && notNeedEncodingForm.get(c.code)) {
                i++; continue
            }
            if (c == '%' && i + 2 < str.length && isHexDigit(str[i + 1]) && isHexDigit(str[i + 2])) {
                i += 3; continue
            }
            return false
        }
        return true
    }

    fun getAbsoluteURL(baseURL: String?, relativePath: String): String {
        if (baseURL.isNullOrEmpty()) return relativePath.trim()
        val absoluteUrl = runCatching { URL(baseURL.substringBefore(",")) }.getOrNull()
        return getAbsoluteURL(absoluteUrl, relativePath)
    }

    fun getAbsoluteURL(baseURL: URL?, relativePath: String): String {
        val trimmed = relativePath.trim()
        if (baseURL == null) return trimmed
        if (trimmed.isAbsUrl() || trimmed.isDataUrl()) return trimmed
        if (trimmed.startsWith("javascript", ignoreCase = true)) return ""
        return runCatching { URL(baseURL, trimmed).toString() }.getOrElse {
            AppLog.putDebug("URL resolve failed: $baseURL + $trimmed", it)
            trimmed
        }
    }

    fun getBaseUrl(url: String?): String? {
        url ?: return null
        if (url.startsWith("http://", true) || url.startsWith("https://", true)) {
            val idx = url.indexOf("/", 9)
            return if (idx == -1) url else url.substring(0, idx)
        }
        return null
    }

    fun getSubDomain(url: String): String {
        val baseUrl = getBaseUrl(url) ?: return url
        return runCatching {
            val host = URL(baseUrl).host
            if (ipv4Pattern.matches(host) || host.contains(":")) host
            else PublicSuffixDatabase.get().getEffectiveTldPlusOne(host) ?: host
        }.getOrDefault(baseUrl)
    }

    fun getDomain(url: String): String = getSubDomain(url)
}

object UrlUtil {
    fun replaceReservedChar(text: String): String {
        return text.replace("%", "%25")
            .replace(" ", "%20")
            .replace("\"", "%22")
            .replace("#", "%23")
            .replace("&", "%26")
            .replace("(", "%28")
            .replace(")", "%29")
            .replace("+", "%2B")
            .replace(",", "%2C")
            .replace("/", "%2F")
            .replace(":", "%3A")
            .replace(";", "%3B")
            .replace("<", "%3C")
            .replace("=", "%3D")
            .replace(">", "%3E")
            .replace("?", "%3F")
            .replace("@", "%40")
            .replace("\\", "%5C")
            .replace("|", "%7C")
    }
}

object EncodingDetect {
    fun getHtmlEncode(bytes: ByteArray): String {
        val head = String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1)
        val metaRegex = Regex("""charset\s*=\s*['"]?([a-zA-Z0-9_-]+)""", RegexOption.IGNORE_CASE)
        metaRegex.find(head)?.groupValues?.getOrNull(1)?.let { cs ->
            if (runCatching { java.nio.charset.Charset.isSupported(cs) }.getOrDefault(false)) {
                return cs
            }
        }
        return getEncode(bytes)
    }

    fun getEncode(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return "UTF-8"
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return "UTF-16LE"
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) return "UTF-16BE"
        if (isValidUtf8(bytes, minOf(bytes.size, 65536))) return "UTF-8"
        return "GB18030"
    }

    fun getEncode(file: java.io.File): String {
        val buf = ByteArray(minOf(file.length(), 65536L).toInt())
        file.inputStream().use { it.read(buf) }
        return getEncode(buf)
    }

    private fun isValidUtf8(bytes: ByteArray, len: Int): Boolean {
        var i = 0
        var multiByteCount = 0
        while (i < len) {
            val b = bytes[i].toInt() and 0xFF
            when {
                b <= 0x7F -> i++
                b in 0xC2..0xDF -> {
                    if (i + 1 >= len) break
                    if ((bytes[i + 1].toInt() and 0xC0) != 0x80) return false
                    multiByteCount++; i += 2
                }
                b in 0xE0..0xEF -> {
                    if (i + 2 >= len) break
                    val b1 = bytes[i + 1].toInt() and 0xFF
                    val b2 = bytes[i + 2].toInt() and 0xFF
                    if ((b1 and 0xC0) != 0x80 || (b2 and 0xC0) != 0x80) return false
                    multiByteCount++; i += 3
                }
                b in 0xF0..0xF4 -> {
                    if (i + 3 >= len) break
                    if ((bytes[i + 1].toInt() and 0xC0) != 0x80 ||
                        (bytes[i + 2].toInt() and 0xC0) != 0x80 ||
                        (bytes[i + 3].toInt() and 0xC0) != 0x80
                    ) return false
                    multiByteCount++; i += 4
                }
                else -> return false
            }
        }
        return true
    }
}
