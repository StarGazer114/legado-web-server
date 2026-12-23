package io.legado.app.data.entities

import io.legado.app.constant.AppLog
import io.legado.app.exception.NoStackTraceException
import java.util.regex.PatternSyntaxException

data class ReplaceRule(
    var id: Long = System.currentTimeMillis(),
    var name: String = "",
    var group: String? = null,
    var pattern: String = "",
    var replacement: String = "",
    var scope: String? = null,
    var scopeTitle: Boolean = false,
    var scopeContent: Boolean = true,
    var excludeScope: String? = null,
    var isEnabled: Boolean = true,
    var isRegex: Boolean = true,
    var timeoutMillisecond: Long = 3000L,
    var order: Int = Int.MIN_VALUE,
) {
    @delegate:Transient
    val regex: Regex by lazy { pattern.toRegex() }

    override fun equals(other: Any?): Boolean = other is ReplaceRule && other.id == id
    override fun hashCode(): Int = id.hashCode()

    fun isValid(): Boolean {
        if (pattern.isEmpty()) return false
        if (isRegex) {
            try {
                Regex(pattern)
            } catch (ex: PatternSyntaxException) {
                AppLog.put("正则语法错误：${ex.localizedMessage}", ex)
                return false
            }
            if (pattern.endsWith('|') && !pattern.endsWith("\\|")) return false
        }
        return true
    }

    @Throws(NoStackTraceException::class)
    fun checkValid() {
        if (!isValid()) throw NoStackTraceException("替换规则无效")
    }

    fun getValidTimeoutMillisecond(): Long = if (timeoutMillisecond <= 0) 3000L else timeoutMillisecond
}
