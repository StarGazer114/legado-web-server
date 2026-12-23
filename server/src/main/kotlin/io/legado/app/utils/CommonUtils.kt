package io.legado.app.utils

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

object MD5Utils {
    fun md5Encode(str: String?): String {
        if (str == null) return ""
        val digest = MessageDigest.getInstance("MD5").digest(str.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun md5Encode(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("MD5").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun md5Encode16(str: String?): String {
        val full = md5Encode(str)
        return if (full.length >= 24) full.substring(8, 24) else full
    }

    fun md5Encode16(bytes: ByteArray): String {
        val full = md5Encode(bytes)
        return if (full.length >= 24) full.substring(8, 24) else full
    }
}

object EncoderUtils {
    fun escape(src: String): String {
        val tmp = StringBuilder(src.length * 2)
        for (c in src) {
            val code = c.code
            when {
                c.isDigit() || c in 'a'..'z' || c in 'A'..'Z' -> tmp.append(c)
                code < 256 -> {
                    tmp.append('%')
                    if (code < 16) tmp.append('0')
                    tmp.append(code.toString(16))
                }
                else -> {
                    tmp.append("%u")
                    tmp.append(code.toString(16).padStart(4, '0'))
                }
            }
        }
        return tmp.toString()
    }

    fun base64Decode(str: String, flags: Int = 0): String =
        String(base64DecodeToByteArray(str, flags) ?: ByteArray(0), StandardCharsets.UTF_8)

    fun base64DecodeToByteArray(str: String?, flags: Int = 0): ByteArray? {
        if (str.isNullOrEmpty()) return null
        val cleaned = str.replace("\\s".toRegex(), "")
        return runCatching {
            if (cleaned.contains('-') || cleaned.contains('_')) {
                Base64.getUrlDecoder().decode(cleaned)
            } else {
                Base64.getMimeDecoder().decode(cleaned)
            }
        }.getOrNull()
    }

    fun base64Encode(str: String, flags: Int = 0): String =
        Base64.getEncoder().encodeToString(str.toByteArray(StandardCharsets.UTF_8))

    fun base64Encode(bytes: ByteArray, flags: Int = 0): String =
        Base64.getEncoder().encodeToString(bytes)
}

object StringUtils {
    fun wordCountFormat(wc: Int): String {
        if (wc <= 0) return ""
        return if (wc > 10000) String.format("%.1f万字", wc / 10000.0) else "${wc}字"
    }

    fun wordCountFormat(wc: String?): String {
        if (wc.isNullOrBlank()) return ""
        return wc.trim().toIntOrNull()?.let { wordCountFormat(it) } ?: wc.trim()
    }

    fun fullToHalf(input: String): String {
        val c = input.toCharArray()
        for (i in c.indices) {
            if (c[i] == '\u3000') c[i] = ' '
            else if (c[i] in '\uFF01'..'\uFF5E') c[i] = (c[i].code - 65248).toChar()
        }
        return String(c)
    }

    fun halfToFull(input: String): String {
        val c = input.toCharArray()
        for (i in c.indices) {
            if (c[i] == ' ') c[i] = '\u3000'
            else if (c[i] in '!'..'~') c[i] = (c[i].code + 65248).toChar()
        }
        return String(c)
    }
}

object ChineseUtils {
    fun s2t(content: String): String =
        runCatching { com.github.liuyueyi.quick.transfer.ChineseUtils.s2t(content) }.getOrDefault(content)

    fun t2s(content: String): String =
        runCatching { com.github.liuyueyi.quick.transfer.ChineseUtils.t2s(content) }.getOrDefault(content)
}

class JsURL(url: String, baseUrl: String? = null) {
    val searchParams: Map<String, String>?
    val host: String
    val origin: String
    val pathname: String

    init {
        val mUrl = if (!baseUrl.isNullOrEmpty()) {
            java.net.URL(java.net.URL(baseUrl), url)
        } else {
            java.net.URL(url)
        }
        host = mUrl.host
        origin = if (mUrl.port > 0) "${mUrl.protocol}://$host:${mUrl.port}" else "${mUrl.protocol}://$host"
        pathname = mUrl.path
        val query = mUrl.query
        searchParams = query?.let {
            val map = hashMapOf<String, String>()
            it.split("&").forEach { pair ->
                val x = pair.split("=", limit = 2)
                if (x.isNotEmpty()) {
                    map[x[0]] = java.net.URLDecoder.decode(x.getOrElse(1) { "" }, "UTF-8")
                }
            }
            map
        }
    }
}

object AlphanumComparator : Comparator<String> {
    private fun getChunk(s: String, slength: Int, markerStart: Int): String {
        var marker = markerStart
        val chunk = StringBuilder()
        var c = s[marker]
        chunk.append(c)
        marker++
        val isDigit = c.isDigit()
        while (marker < slength) {
            c = s[marker]
            if (c.isDigit() != isDigit) break
            chunk.append(c)
            marker++
        }
        return chunk.toString()
    }

    override fun compare(s1: String, s2: String): Int {
        var thisMarker = 0
        var thatMarker = 0
        val s1Length = s1.length
        val s2Length = s2.length
        while (thisMarker < s1Length && thatMarker < s2Length) {
            val thisChunk = getChunk(s1, s1Length, thisMarker)
            thisMarker += thisChunk.length
            val thatChunk = getChunk(s2, s2Length, thatMarker)
            thatMarker += thatChunk.length
            val result = if (thisChunk[0].isDigit() && thatChunk[0].isDigit()) {
                val lenDiff = thisChunk.length - thatChunk.length
                if (lenDiff != 0) lenDiff else thisChunk.compareTo(thatChunk)
            } else {
                thisChunk.compareTo(thatChunk)
            }
            if (result != 0) return result
        }
        return s1Length - s2Length
    }
}
