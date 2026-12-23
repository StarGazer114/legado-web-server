package io.legado.app.model

import io.legado.app.constant.AppLog
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.RssSource
import io.legado.app.model.webBook.WebBook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

object Debug {

    enum class EventKind(val isSourcePayload: Boolean = false, val isTerminal: Boolean = false) {
        LOG,
        PAYLOAD(isSourcePayload = true),
        DONE(isTerminal = true),
        ERROR(isTerminal = true),
    }

    data class Event(val message: String, val kind: EventKind = EventKind.LOG)

    class Session(val tag: String, private val job: Job, val events: SharedFlow<Event>) {
        fun cancel() {
            job.cancel()
            activeSessions.remove(tag)
        }
    }

    private val activeSessions = ConcurrentHashMap<String, MutableSharedFlow<Event>>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())

    @Volatile
    var isDebug: Boolean = false

    fun log(
        sourceUrl: String?,
        msg: String = "",
        print: Boolean = true,
        isHtml: Boolean = false,
        showTime: Boolean = true,
        state: Int = 1,
    ) {
        if (!print || sourceUrl.isNullOrBlank()) return
        val flow = activeSessions[sourceUrl] ?: return
        val formatted = if (showTime) "[${timeFmt.format(Date())}] $msg" else msg
        val kind = when {
            state == 1000 || state == -1 -> EventKind.DONE
            isHtml -> EventKind.PAYLOAD
            else -> EventKind.LOG
        }
        flow.tryEmit(Event(formatted, kind))
    }

    fun startDebug(scope: CoroutineScope, bookSource: BookSource, key: String): Session {
        val tag = bookSource.bookSourceUrl
        val flow = MutableSharedFlow<Event>(extraBufferCapacity = 256)
        activeSessions[tag] = flow
        isDebug = true
        val job = scope.launch(Dispatchers.IO) {
            try {
                log(tag, "开始调试书源: ${bookSource.bookSourceName}, 关键词: $key")
                val books = WebBook.searchBookAwait(bookSource, key)
                log(tag, "搜索完成，共找到 ${books.size} 本书")
                val first = books.firstOrNull()
                if (first == null) {
                    flow.emit(Event("搜索结果为空，调试结束", EventKind.DONE))
                    return@launch
                }
                log(tag, "首本结果: ${first.name} - ${first.author} (${first.bookUrl})")
                val book = first.toBook()
                WebBook.getBookInfoAwait(bookSource, book)
                log(tag, "详情解析完成: tocUrl=${book.tocUrl}, cover=${book.coverUrl}")
                val chapters = WebBook.getChapterListAwait(bookSource, book).getOrThrow()
                log(tag, "目录解析完成，共 ${chapters.size} 章")
                val firstChapter = chapters.firstOrNull { !it.isVolume } ?: chapters.firstOrNull()
                if (firstChapter != null) {
                    log(tag, "获取首章正文: ${firstChapter.title} (${firstChapter.url})")
                    val content = WebBook.getContentAwait(bookSource, book, firstChapter)
                    log(tag, "正文获取成功，长度 ${content.length} 字符:\n${content.take(500)}")
                }
                flow.emit(Event("调试完成", EventKind.DONE))
            } catch (e: Exception) {
                AppLog.putDebug("BookSource debug error", e)
                flow.emit(Event("调试出错: ${e.message}", EventKind.ERROR))
            } finally {
                activeSessions.remove(tag)
                isDebug = activeSessions.isNotEmpty()
            }
        }
        return Session(tag, job, flow.asSharedFlow())
    }

    fun startDebug(scope: CoroutineScope, rssSource: RssSource): Session {
        val tag = rssSource.sourceUrl
        val flow = MutableSharedFlow<Event>(extraBufferCapacity = 128)
        activeSessions[tag] = flow
        val job = scope.launch(Dispatchers.IO) {
            try {
                log(tag, "开始调试订阅源: ${rssSource.sourceName} (${rssSource.sourceUrl})")
                val resp = io.legado.app.model.analyzeRule.AnalyzeUrl(
                    rssSource.sourceUrl,
                    source = rssSource,
                ).getStrResponseAwait()
                log(tag, "响应状态: ${resp.code()}, 长度: ${resp.body?.length ?: 0}")
                flow.emit(Event("订阅源调试完成", EventKind.DONE))
            } catch (e: Exception) {
                flow.emit(Event("订阅源调试出错: ${e.message}", EventKind.ERROR))
            } finally {
                activeSessions.remove(tag)
            }
        }
        return Session(tag, job, flow.asSharedFlow())
    }
}
