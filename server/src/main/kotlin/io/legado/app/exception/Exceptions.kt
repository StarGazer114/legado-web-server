package io.legado.app.exception

open class NoStackTraceException(msg: String) : Exception(msg) {
    override fun fillInStackTrace(): Throwable = this
}

class RegexTimeoutException(msg: String) : NoStackTraceException(msg)

class ContentEmptyException(msg: String) : NoStackTraceException(msg)

class TocEmptyException(msg: String) : NoStackTraceException(msg)

class ConcurrentException(msg: String, val waitTime: Long) : NoStackTraceException(msg)
