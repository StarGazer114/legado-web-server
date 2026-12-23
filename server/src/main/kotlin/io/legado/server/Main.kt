package io.legado.server

import io.legado.app.constant.AppLog
import io.legado.server.cache.BookCacheService
import io.legado.server.config.ServerConfig
import io.legado.server.config.ServerRuntime
import io.legado.server.data.AppDbHolder
import io.legado.server.sync.ProgressSyncCoordinator
import io.legado.server.web.StandaloneKtorServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    val config = ServerConfig.fromEnv()
    ServerRuntime.init(config)
    AppDbHolder.init(ServerRuntime.paths.dbFile)
    ProgressSyncCoordinator.loadPersistedConfig()

    val cacheFlagIdx = args.indexOf("--cache-book")
    if (cacheFlagIdx >= 0) {
        val targetQuery = args.getOrNull(cacheFlagIdx + 1)?.trim().orEmpty()
        BookCacheService.loadPersistedConfig()
        val exitCode = runBlocking {
            val book = BookCacheService.findOnlineBook(targetQuery)
            if (book == null) {
                System.err.println("Book not found or not an online book: $targetQuery")
                return@runBlocking 1
            }
            val t0 = System.currentTimeMillis()
            val result = BookCacheService.cacheBookBlocking(book.bookUrl)
            val elapsedMs = System.currentTimeMillis() - t0
            if (result == null) {
                System.err.println("Failed to cache book: ${book.name}")
                return@runBlocking 1
            }
            println(
                "CACHE_RESULT name=${result.bookName} status=${result.status} " +
                    "cached=${result.cachedCount}/${result.totalCount} failed=${result.failedCount} " +
                    "bytes=${result.cacheBytes} elapsedMs=$elapsedMs error=${result.lastError ?: ""}"
            )
            if (result.status == "completed" && result.cachedCount > 0) 0 else 1
        }
        AppDbHolder.db.close()
        exitProcess(exitCode)
    }

    val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    BookCacheService.init(bgScope)
    ProgressSyncCoordinator.startPeriodicExternalSync(bgScope)

    val externalWebDir = System.getenv("WEB_DIST_DIR")?.takeIf { it.isNotBlank() }?.let { File(it) }
    val server = StandaloneKtorServer(config, externalWebDir)

    Runtime.getRuntime().addShutdownHook(Thread {
        AppLog.put("Shutting down Legado Web Server...")
        server.stop()
        AppDbHolder.db.close()
    })

    server.start(wait = true)
}
