package io.legado.server.web

import io.ktor.server.websocket.*
import io.ktor.websocket.*
import io.legado.app.constant.AppLog
import io.legado.app.model.Debug
import io.legado.app.model.webBook.WebBook
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonObject
import io.legado.app.utils.isJson
import io.legado.server.config.ServerRuntime
import io.legado.server.data.appDb
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Collections

class BookSearchWebSocket(private val session: DefaultWebSocketServerSession) : CoroutineScope by session {
    private var searchJob: Job? = null

    suspend fun handle() {
        try {
            for (frame in session.incoming) {
                if (frame is Frame.Text) {
                    val text = frame.readText()
                    if (!text.isJson()) {
                        session.send("数据必须为Json格式")
                        session.close(CloseReason(CloseReason.Codes.NORMAL, "Search finish"))
                        break
                    }
                    val map = GSON.fromJsonObject<Map<String, String>>(text).getOrNull()
                    val key = map?.get("key")?.trim()
                    if (key.isNullOrBlank()) {
                        session.send("搜索关键词不能为空")
                        session.close(CloseReason(CloseReason.Codes.NORMAL, "Search finish"))
                        break
                    }
                    startSearch(key)
                }
            }
        } catch (e: Exception) {
            AppLog.putDebug("BookSearchWebSocket closed: ${e.message}")
        } finally {
            searchJob?.cancel()
        }
    }

    private fun startSearch(key: String) {
        searchJob?.cancel()
        searchJob = launch(Dispatchers.IO) {
            val sources = appDb.bookSourceDao.allEnabled.filter { !it.searchUrl.isNullOrBlank() }
            if (sources.isEmpty()) {
                session.close(CloseReason(CloseReason.Codes.NORMAL, "Search finish"))
                return@launch
            }
            val sem = Semaphore(ServerRuntime.config.threadCount.coerceIn(1, 32))
            val sentUrls = Collections.synchronizedSet(LinkedHashSet<String>())
            try {
                coroutineScope {
                    sources.map { source ->
                        launch {
                            sem.withPermit {
                                val results = runCatching {
                                    withTimeout(15_000) {
                                        WebBook.searchBookAwait(source, key, page = 1)
                                    }
                                }.getOrNull().orEmpty()
                                val fresh = results.filter { sentUrls.add(it.bookUrl) }
                                if (fresh.isNotEmpty()) {
                                    session.send(GSON.toJson(fresh))
                                }
                            }
                        }
                    }.joinAll()
                }
                session.close(CloseReason(CloseReason.Codes.NORMAL, "Search finish"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                session.close(CloseReason(CloseReason.Codes.INTERNAL_ERROR, e.message ?: "Search error"))
            }
        }
    }
}

class BookSourceDebugWebSocket(private val session: DefaultWebSocketServerSession) : CoroutineScope by session {
    private var debugSession: Debug.Session? = null

    suspend fun handle() {
        try {
            for (frame in session.incoming) {
                if (frame is Frame.Text) {
                    val text = frame.readText()
                    if (!text.isJson()) {
                        session.send("数据必须为Json格式")
                        session.close(CloseReason(CloseReason.Codes.NORMAL, "调试结束"))
                        break
                    }
                    val bean = GSON.fromJsonObject<Map<String, String>>(text).getOrNull()
                    val tag = bean?.get("tag")
                    val key = bean?.get("key")
                    if (tag.isNullOrBlank() || key.isNullOrBlank()) {
                        session.send("源地址和搜索关键词不能为空")
                        session.close(CloseReason(CloseReason.Codes.NORMAL, "调试结束"))
                        break
                    }
                    val source = appDb.bookSourceDao.getBookSource(tag)
                    if (source == null) {
                        session.send("未找到对应书源: $tag")
                        session.close(CloseReason(CloseReason.Codes.NORMAL, "调试结束"))
                        break
                    }
                    val current = Debug.startDebug(this, source, key)
                    debugSession = current
                    current.events.collect { event ->
                        if (!event.kind.isSourcePayload) session.send(event.message)
                        if (event.kind.isTerminal) {
                            session.close(CloseReason(CloseReason.Codes.NORMAL, "调试结束"))
                        }
                    }
                }
            }
        } catch (e: Exception) {
            AppLog.putDebug("BookSourceDebugWebSocket closed: ${e.message}")
        } finally {
            debugSession?.cancel()
            debugSession = null
        }
    }
}

class RssSourceDebugWebSocket(private val session: DefaultWebSocketServerSession) : CoroutineScope by session {
    private var debugSession: Debug.Session? = null

    suspend fun handle() {
        try {
            for (frame in session.incoming) {
                if (frame is Frame.Text) {
                    val text = frame.readText()
                    if (!text.isJson()) {
                        session.send("数据必须为Json格式")
                        session.close(CloseReason(CloseReason.Codes.NORMAL, "调试结束"))
                        break
                    }
                    val bean = GSON.fromJsonObject<Map<String, String>>(text).getOrNull()
                    val tag = bean?.get("tag")
                    if (tag.isNullOrBlank()) {
                        session.send("源地址不能为空")
                        session.close(CloseReason(CloseReason.Codes.NORMAL, "调试结束"))
                        break
                    }
                    val source = appDb.rssSourceDao.getByKey(tag)
                    if (source == null) {
                        session.send("未找到对应订阅源: $tag")
                        session.close(CloseReason(CloseReason.Codes.NORMAL, "调试结束"))
                        break
                    }
                    val current = Debug.startDebug(this, source)
                    debugSession = current
                    current.events.collect { event ->
                        if (!event.kind.isSourcePayload) session.send(event.message)
                        if (event.kind.isTerminal) {
                            session.close(CloseReason(CloseReason.Codes.NORMAL, "调试结束"))
                        }
                    }
                }
            }
        } catch (e: Exception) {
            AppLog.putDebug("RssSourceDebugWebSocket closed: ${e.message}")
        } finally {
            debugSession?.cancel()
            debugSession = null
        }
    }
}
