package io.legado.app.utils

import io.legado.app.constant.AppPattern
import io.legado.app.constant.AppPattern.dataUriRegex
import io.legado.app.domain.model.TextProjection
import io.legado.app.exception.RegexTimeoutException
import java.io.PrintWriter
import java.io.StringWriter
import java.net.InetAddress
import java.text.Collator
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

fun String?.safeTrim() = if (this.isNullOrBlank()) null else this.trim()

fun String?.isAbsUrl(): Boolean =
    this?.let { it.startsWith("http://", true) || it.startsWith("https://", true) } ?: false

fun String?.isDataUrl(): Boolean =
    this?.let { dataUriRegex.matches(it) } ?: false

fun String?.isJson(): Boolean = this?.run {
    val str = trim()
    (str.startsWith("{") && str.endsWith("}")) || (str.startsWith("[") && str.endsWith("]"))
} ?: false

fun String?.isJsonObject(): Boolean = this?.run {
    val str = trim()
    str.startsWith("{") && str.endsWith("}")
} ?: false

fun String?.isJsonArray(): Boolean = this?.run {
    val str = trim()
    str.startsWith("[") && str.endsWith("]")
} ?: false

fun String?.isXml(): Boolean = this?.run {
    val str = trim()
    str.startsWith("<") && str.endsWith(">")
} ?: false

fun String?.isTrue(nullIsTrue: Boolean = false): Boolean {
    if (this.isNullOrBlank() || this == "null") return nullIsTrue
    return !trim().matches("(?i)^(?:false|no|not|0|0.0)$".toRegex())
}

fun String.isHex(): Boolean = all { c -> c in '0'..'9' || c in 'A'..'F' || c in 'a'..'f' }

fun String.splitNotBlank(vararg delimiter: String, limit: Int = 0): Array<String> =
    split(*delimiter, limit = limit).map { it.trim() }.filterNot { it.isBlank() }.toTypedArray()

fun String.splitNotBlank(regex: Regex, limit: Int = 0): Array<String> =
    split(regex, limit).map { it.trim() }.filterNot { it.isBlank() }.toTypedArray()

fun String.cnCompare(other: String): Int =
    Collator.getInstance(Locale.CHINA).compare(this, other)

fun String.normalizeFileName(): String = replace(AppPattern.fileNameRegex2, "_")

fun String.escapeRegex(): String = replace(AppPattern.regexCharRegex, "\\\\$0")

fun String.quoteReplacementJs(): String {
    if (!contains('\\')) return this
    return replace("\\", "\\\\")
}

fun String.encodeURI(): String {
    val builder = StringBuilder(length)
    for (c in this) {
        if (c.code < 128 && encodeQuerySafeChars[c.code]) {
            builder.append(c)
        } else {
            val bytes = c.toString().toByteArray(Charsets.UTF_8)
            for (b in bytes) {
                val v = b.toInt() and 0xFF
                builder.append('%')
                builder.append(ENCODE_HEX_UPPER[v ushr 4])
                builder.append(ENCODE_HEX_UPPER[v and 0x0F])
            }
        }
    }
    return builder.toString()
}

private const val ENCODE_HEX_UPPER = "0123456789ABCDEF"
private val encodeQuerySafeChars: BooleanArray = BooleanArray(128).apply {
    for (c in "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_.-~!$&'()*+,;=:@/?") {
        this[c.code] = true
    }
}

fun String.parseIpsFromString(): List<InetAddress>? =
    split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
        .takeIf { it.isNotEmpty() }

fun CharSequence.toStringArray(): Array<String> {
    var codePointIndex = 0
    return try {
        Array(Character.codePointCount(this, 0, length)) {
            val start = codePointIndex
            codePointIndex = Character.offsetByCodePoints(this, start, 1)
            substring(start, codePointIndex)
        }
    } catch (e: Exception) {
        split("").toTypedArray()
    }
}

fun CharSequence.replaceWithTimeout(regex: Regex, replacement: String, timeoutMs: Long): String {
    val deadline = System.currentTimeMillis() + timeoutMs.coerceAtLeast(100L)
    val interruptible = object : CharSequence {
        override val length: Int get() = this@replaceWithTimeout.length
        override fun get(index: Int): Char {
            if ((index and 0xFF) == 0 && System.currentTimeMillis() > deadline) {
                throw RegexTimeoutException("正则替换超时 (${timeoutMs}ms)")
            }
            return this@replaceWithTimeout[index]
        }
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
            this@replaceWithTimeout.subSequence(startIndex, endIndex)
        override fun toString(): String = this@replaceWithTimeout.toString()
    }
    return regex.replace(interruptible, replacement)
}

internal fun String.replaceMapped(regex: Regex, replacement: String, projection: TextProjection?): String {
    if (projection == null) return regex.replace(this, replacement)
    val edits = mutableListOf<TextProjection.Edit>()
    val result = regex.replace(this) { m ->
        val replaced = regex.replace(m.value, replacement)
        edits += TextProjection.Edit(m.range.first, m.range.last + 1, replaced.length)
        replaced
    }
    if (edits.isNotEmpty()) projection.replace(edits)
    return result
}

fun Map<String, *>.has(key: String, ignoreCase: Boolean = false): Boolean {
    if (!ignoreCase) return containsKey(key)
    return keys.any { it.equals(key, ignoreCase = true) }
}

operator fun <V> Map<String, V>.get(key: String, ignoreCase: Boolean): V? {
    if (!ignoreCase) return this[key]
    return entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value
}

inline fun <K, V> MutableMap<K, V>.getOrPutLimit(key: K, limit: Int, defaultValue: () -> V): V {
    val existing = this[key]
    if (existing != null) return existing
    if (size >= limit) clear()
    val answer = defaultValue()
    put(key, answer)
    return answer
}

val Throwable.stackTraceStr: String
    get() {
        val sw = StringWriter()
        printStackTrace(PrintWriter(sw))
        return sw.toString()
    }

fun Throwable.printOnDebug() {
    io.legado.app.constant.AppLog.putDebug(message, this)
}

val isMainThread: Boolean get() = false

fun <T, R> Flow<T>.mapAsync(concurrency: Int, transform: suspend (T) -> R): Flow<R> = channelFlow {
    val sem = Semaphore(concurrency.coerceAtLeast(1))
    collect { item ->
        sem.acquire()
        launch {
            try {
                send(transform(item))
            } finally {
                sem.release()
            }
        }
    }
}

fun org.jsoup.nodes.Document.findNSPrefix(namespaceUri: String): String {
    val root = children().firstOrNull() ?: return ""
    for (attr in root.attributes()) {
        if (attr.value.equals(namespaceUri, ignoreCase = true)) {
            val k = attr.key
            if (k == "xmlns") return ""
            if (k.startsWith("xmlns:")) return k.substringAfter("xmlns:")
        }
    }
    return ""
}

fun org.jsoup.nodes.Element.findNS(localName: String, nsPrefix: String): org.jsoup.select.Elements {
    if (nsPrefix.isNotEmpty()) {
        val tagged = getElementsByTag("$nsPrefix:$localName")
        if (tagged.isNotEmpty()) return tagged
    }
    val plain = getElementsByTag(localName)
    if (plain.isNotEmpty()) return plain
    val result = org.jsoup.select.Elements()
    for (el in allElements) {
        val tag = el.tagName()
        if (tag.equals(localName, ignoreCase = true) ||
            tag.substringAfter(':', "").equals(localName, ignoreCase = true)
        ) {
            result.add(el)
        }
    }
    return result
}
