package io.legado.server.cache

import com.google.gson.JsonParser
import io.legado.app.api.ReaderWebChapter
import io.legado.app.constant.AppLog
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.help.book.BookHelp
import io.legado.app.help.book.ContentProcessor
import io.legado.app.model.localBook.LocalBook
import io.legado.app.model.webBook.WebBook
import io.legado.app.utils.GSON
import io.legado.server.data.appDb
import io.legado.server.media.ImageProxyService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class BookCacheConfig(
    val autoCacheOnAdd: Boolean = true,
    val concurrency: Int = 4,
)

data class BookCacheTaskDto(
    val bookUrl: String,
    val bookName: String,
    val status: String, // "idle" | "queued" | "running" | "completed" | "failed" | "cancelled"
    val cachedCount: Int,
    val totalCount: Int,
    val failedCount: Int,
    val cacheBytes: Long,
    val lastError: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
)

data class BookCacheSummaryDto(
    val totalBooks: Int,
    val activeCount: Int,
    val totalCachedChapters: Int,
    val totalChapters: Int,
    val totalCacheBytes: Long,
)

data class BookCacheStatusResponseDto(
    val autoCacheOnAdd: Boolean,
    val concurrency: Int,
    val tasks: List<BookCacheTaskDto>,
    val summary: BookCacheSummaryDto,
)

data class BookCacheBundleChapterDto(
    val index: Int,
    val data: ReaderWebChapter,
)

data class BookCacheBundleDto(
    val bookUrl: String,
    val bookName: String,
    val totalChapters: Int,
    val serverCachedCount: Int,
    val from: Int,
    val nextFrom: Int,
    val hasMore: Boolean,
    val chapters: List<BookCacheBundleChapterDto>,
)

object BookCacheService {
    private const val SETTINGS_KEY_CACHE_CFG = "book_cache_config"

    @Volatile
    private var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    var config: BookCacheConfig = BookCacheConfig()
        private set

    private data class ActiveTask(
        val bookUrl: String,
        val bookName: String,
        val job: Job,
        @Volatile var status: String = "queued",
        val cachedCount: AtomicInteger = AtomicInteger(0),
        @Volatile var totalCount: Int = 0,
        val failedCount: AtomicInteger = AtomicInteger(0),
        @Volatile var lastError: String? = null,
        @Volatile var updatedAt: Long = System.currentTimeMillis(),
    )

    private val tasks = ConcurrentHashMap<String, ActiveTask>()
    // Prevents starting 10 books simultaneously and flooding upstream hosts
    private val bookQueueSemaphore = Semaphore(2)

    fun init(bgScope: CoroutineScope) {
        scope = bgScope
        tasks.clear()
        loadPersistedConfig()
    }

    fun loadPersistedConfig() {
        runCatching {
            val raw = appDb.settingsDao.get(SETTINGS_KEY_CACHE_CFG) ?: return
            val obj = JsonParser.parseString(raw).asJsonObject
            config = BookCacheConfig(
                autoCacheOnAdd = if (obj.has("autoCacheOnAdd")) obj.get("autoCacheOnAdd").asBoolean else true,
                concurrency = if (obj.has("concurrency")) obj.get("concurrency").asInt.coerceIn(1, 10) else 4,
            )
        }
    }

    fun updateConfig(autoCacheOnAdd: Boolean? = null, concurrency: Int? = null): BookCacheConfig {
        val next = BookCacheConfig(
            autoCacheOnAdd = autoCacheOnAdd ?: config.autoCacheOnAdd,
            concurrency = (concurrency ?: config.concurrency).coerceIn(1, 10),
        )
        config = next
        appDb.settingsDao.put(SETTINGS_KEY_CACHE_CFG, GSON.toJson(next))
        return next
    }

    fun isOnlineCacheable(book: Book): Boolean {
        return !book.isLocal && !book.origin.startsWith("webDav::", ignoreCase = true)
    }

    /**
     * Triggered automatically when an online book is added to bookshelf (if autoCacheOnAdd = true).
     */
    fun onBookAdded(book: Book) {
        if (!config.autoCacheOnAdd) return
        if (!isOnlineCacheable(book)) return
        enqueueBook(book.bookUrl)
    }

    /**
     * Starts or resumes full-book background caching for a given online book.
     */
    fun enqueueBook(bookUrl: String): Boolean {
        val book = appDb.bookDao.getBook(bookUrl) ?: return false
        if (!isOnlineCacheable(book)) return false

        val existing = tasks[bookUrl]
        if (existing != null && existing.job.isActive) {
            return true
        }

        val initialCached = BookHelp.countCachedChapters(book)
        val initialTotal = maxOf(book.totalChapterNum, appDb.bookChapterDao.getChapterCount(bookUrl))

        var holder: ActiveTask? = null
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                bookQueueSemaphore.withPermit {
                    val t = holder ?: return@withPermit
                    runCacheBook(bookUrl, t)
                }
            } catch (_: CancellationException) {
                holder?.let {
                    it.status = "cancelled"
                    it.updatedAt = System.currentTimeMillis()
                }
            } catch (e: Exception) {
                AppLog.put("后台缓存书籍异常 [${book.name}]: ${e.message}", e)
                holder?.let {
                    it.status = "failed"
                    it.lastError = e.localizedMessage ?: e.message
                    it.updatedAt = System.currentTimeMillis()
                }
            }
        }

        val task = ActiveTask(
            bookUrl = bookUrl,
            bookName = book.name,
            job = job,
            status = "queued",
            cachedCount = AtomicInteger(initialCached),
            totalCount = initialTotal,
        )
        holder = task
        tasks[bookUrl] = task
        job.start()
        return true
    }

    fun findOnlineBook(nameOrUrl: String): Book? {
        val q = nameOrUrl.trim()
        if (q.isEmpty()) return null
        appDb.bookDao.getBook(q)?.takeIf { isOnlineCacheable(it) }?.let { return it }
        val online = appDb.bookDao.all.filter { isOnlineCacheable(it) }
        return online.firstOrNull { it.name == q }
            ?: online.firstOrNull { it.name.contains(q, ignoreCase = true) }
    }

    /**
     * Synchronously caches all chapters of an online book (used by admin CLI --cache-book).
     */
    suspend fun cacheBookBlocking(bookUrl: String): BookCacheTaskDto? {
        val book = appDb.bookDao.getBook(bookUrl) ?: return null
        if (!isOnlineCacheable(book)) return null
        val initialCached = BookHelp.countCachedChapters(book)
        val initialTotal = maxOf(book.totalChapterNum, appDb.bookChapterDao.getChapterCount(bookUrl))
        val task = ActiveTask(
            bookUrl = bookUrl,
            bookName = book.name,
            job = SupervisorJob(),
            status = "running",
            cachedCount = AtomicInteger(initialCached),
            totalCount = initialTotal,
        )
        runCacheBook(bookUrl, task)
        val finalCached = BookHelp.countCachedChapters(book)
        val finalBytes = BookHelp.getBookCacheSizeBytes(book)
        return BookCacheTaskDto(
            bookUrl = book.bookUrl,
            bookName = book.name,
            status = task.status,
            cachedCount = finalCached,
            totalCount = task.totalCount,
            failedCount = task.failedCount.get(),
            cacheBytes = finalBytes,
            lastError = task.lastError,
            updatedAt = task.updatedAt,
        )
    }

    fun enqueueAllOnlineBooks(): Int {
        var count = 0
        appDb.bookDao.all.filter { isOnlineCacheable(it) }.forEach { b ->
            if (enqueueBook(b.bookUrl)) count++
        }
        return count
    }

    fun cancelBook(bookUrl: String): Boolean {
        val t = tasks[bookUrl] ?: return false
        t.job.cancel()
        t.status = "cancelled"
        t.updatedAt = System.currentTimeMillis()
        return true
    }

    fun cancelAll(): Int {
        var count = 0
        tasks.values.forEach { t ->
            if (t.job.isActive) {
                t.job.cancel()
                t.status = "cancelled"
                t.updatedAt = System.currentTimeMillis()
                count++
            }
        }
        return count
    }

    fun clearBookCache(bookUrl: String): Boolean {
        cancelBook(bookUrl)
        val book = appDb.bookDao.getBook(bookUrl) ?: return false
        BookHelp.clearCache(book)
        tasks.remove(bookUrl)
        return true
    }

    fun getStatus(): BookCacheStatusResponseDto {
        val onlineBooks = appDb.bookDao.all.filter { isOnlineCacheable(it) }
        var totalCachedChapters = 0
        var totalChapters = 0
        var totalCacheBytes = 0L
        var activeCount = 0

        val taskDtos = onlineBooks.map { book ->
            val diskCached = BookHelp.countCachedChapters(book)
            val diskBytes = BookHelp.getBookCacheSizeBytes(book)
            val total = maxOf(book.totalChapterNum, appDb.bookChapterDao.getChapterCount(book.bookUrl))
            val active = tasks[book.bookUrl]
            val status = when {
                active != null && active.job.isActive -> {
                    activeCount++
                    active.status
                }
                active != null && active.status in setOf("failed", "cancelled") -> active.status
                total > 0 && diskCached >= total -> "completed"
                active != null && active.status == "completed" -> "completed"
                else -> "idle"
            }
            val effectiveCached = if (active != null && active.job.isActive) {
                maxOf(diskCached, active.cachedCount.get())
            } else {
                diskCached
            }
            totalCachedChapters += effectiveCached
            totalChapters += total
            totalCacheBytes += diskBytes

            BookCacheTaskDto(
                bookUrl = book.bookUrl,
                bookName = book.name,
                status = status,
                cachedCount = effectiveCached,
                totalCount = total,
                failedCount = active?.failedCount?.get() ?: 0,
                cacheBytes = diskBytes,
                lastError = active?.lastError,
                updatedAt = active?.updatedAt ?: book.lastCheckTime,
            )
        }

        return BookCacheStatusResponseDto(
            autoCacheOnAdd = config.autoCacheOnAdd,
            concurrency = config.concurrency,
            tasks = taskDtos,
            summary = BookCacheSummaryDto(
                totalBooks = onlineBooks.size,
                activeCount = activeCount,
                totalCachedChapters = totalCachedChapters,
                totalChapters = totalChapters,
                totalCacheBytes = totalCacheBytes,
            ),
        )
    }

    /**
     * Exports a chunk of server-cached (or local book) chapters in semantic web format
     * so browsers can batch-sync an entire book into local IndexedDB in just a few requests.
     * Never hits remote book-source hosts.
     */
    fun exportCachedBundle(bookUrl: String, from: Int = 0, limit: Int = 60): BookCacheBundleDto? {
        val book = appDb.bookDao.getBook(bookUrl) ?: return null
        var chapters = appDb.bookChapterDao.getChapterList(bookUrl)
        if (chapters.isEmpty() && book.isLocal) {
            runCatching {
                val toc = LocalBook.getChapterList(book)
                if (toc.isNotEmpty()) {
                    appDb.bookChapterDao.replaceChapters(book.bookUrl, toc)
                    book.totalChapterNum = toc.size
                    book.latestChapterTitle = toc.lastOrNull()?.title
                    appDb.bookDao.update(book)
                    chapters = toc
                }
            }
        }
        val total = chapters.size
        val safeFrom = from.coerceIn(0, total)
        val safeLimit = limit.coerceIn(1, 150)
        val endExclusive = minOf(total, safeFrom + safeLimit)

        val processor = ContentProcessor.get(book)
        val exported = ArrayList<BookCacheBundleChapterDto>(endExclusive - safeFrom)
        for (i in safeFrom until endExclusive) {
            val ch = chapters[i]
            if (ch.isVolume) continue
            val raw = runCatching { BookHelp.getContent(book, ch) }.getOrNull() ?: continue
            val webChapter = processor.toSemanticWebChapter(book, ch, raw)
            exported.add(BookCacheBundleChapterDto(index = ch.index, data = webChapter))
        }

        val serverCachedCount = if (book.isLocal) {
            chapters.count { !it.isVolume }
        } else {
            BookHelp.countCachedChapters(book)
        }

        return BookCacheBundleDto(
            bookUrl = book.bookUrl,
            bookName = book.name,
            totalChapters = total,
            serverCachedCount = serverCachedCount,
            from = safeFrom,
            nextFrom = endExclusive,
            hasMore = endExclusive < total,
            chapters = exported,
        )
    }

    private suspend fun runCacheBook(bookUrl: String, task: ActiveTask) {
        val book = appDb.bookDao.getBook(bookUrl) ?: return
        val bookSource = appDb.bookSourceDao.getBookSource(book.origin)
        if (bookSource == null) {
            task.status = "failed"
            task.lastError = "未找到对应书源 (${book.origin})"
            task.updatedAt = System.currentTimeMillis()
            return
        }

        task.status = "running"
        task.updatedAt = System.currentTimeMillis()
        AppLog.put("开始后台缓存《${book.name}》(${bookSource.bookSourceName})")

        // 1. Warm cover cache on disk as well
        val coverPath = book.customCoverUrl?.takeIf { it.isNotBlank() } ?: book.coverUrl
        if (!coverPath.isNullOrBlank()) {
            runCatching { ImageProxyService.getCover(coverPath, bookSource) }
        }

        // 2. Ensure chapter list is fetched and persisted
        var chapters = appDb.bookChapterDao.getChapterList(bookUrl)
        if (chapters.isEmpty()) {
            if (book.tocUrl.isBlank()) {
                runCatching { WebBook.getBookInfoAwait(bookSource, book, canReName = false) }
            }
            chapters = WebBook.getChapterListAwait(bookSource, book).getOrThrow()
            appDb.bookChapterDao.replaceChapters(book.bookUrl, chapters)
            book.totalChapterNum = chapters.size
            book.latestChapterTitle = chapters.lastOrNull()?.title
            appDb.bookDao.update(book)
        }

        val downloadable = chapters.filter { !it.isVolume }
        task.totalCount = downloadable.size

        // 3. Order chapters starting from current reading position forward, then backfill earlier chapters
        val startIndex = book.durChapterIndex.coerceIn(0, (downloadable.size - 1).coerceAtLeast(0))
        val ordered = ArrayList<BookChapter>(downloadable.size).apply {
            downloadable.filter { it.index >= startIndex }.forEach { add(it) }
            downloadable.filter { it.index < startIndex }.forEach { add(it) }
        }

        val alreadyCached = downloadable.count { BookHelp.hasContent(book, it) }
        task.cachedCount.set(alreadyCached)
        task.failedCount.set(0)
        task.lastError = null
        task.updatedAt = System.currentTimeMillis()

        val pending = ordered.filter { !BookHelp.hasContent(book, it) }
        if (pending.isEmpty()) {
            task.status = "completed"
            task.updatedAt = System.currentTimeMillis()
            AppLog.put("《${book.name}》全部 ${downloadable.size} 章已在服务端缓存完成")
            return
        }

        // Respect source concurrentRate if configured, otherwise use configured concurrency (capped at 4 if rate-limited)
        val effectiveConcurrency = if (!bookSource.concurrentRate.isNullOrBlank()) {
            1
        } else {
            config.concurrency.coerceIn(1, 10)
        }
        val chSemaphore = Semaphore(effectiveConcurrency)
        val nextUrlByIndex = chapters.associateBy({ it.index }, { it.url })

        coroutineScope {
            val jobs = pending.map { chapter ->
                async(Dispatchers.IO) {
                    chSemaphore.withPermit {
                        ensureActive()
                        // Verify book wasn't removed mid-download
                        if (!appDb.bookDao.has(bookUrl)) {
                            throw CancellationException("Book removed from bookshelf")
                        }
                        if (BookHelp.hasContent(book, chapter)) {
                            task.cachedCount.incrementAndGet()
                            return@withPermit
                        }
                        val nextUrl = nextUrlByIndex[chapter.index + 1]
                        var lastErr: Throwable? = null
                        var succeeded = false
                        for (attempt in 0..1) {
                            ensureActive()
                            try {
                                WebBook.getContentAwait(
                                    bookSource = bookSource,
                                    book = book,
                                    bookChapter = chapter,
                                    nextChapterUrl = nextUrl,
                                    needSave = true,
                                )
                                succeeded = true
                                break
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                lastErr = e
                                if (attempt == 0) delay(450)
                            }
                        }
                        if (succeeded) {
                            task.cachedCount.incrementAndGet()
                        } else {
                            task.failedCount.incrementAndGet()
                            task.lastError = "第 ${chapter.index + 1} 章失败: ${lastErr?.localizedMessage ?: lastErr?.message}"
                        }
                        task.updatedAt = System.currentTimeMillis()
                    }
                }
            }
            jobs.awaitAll()
        }

        val finalCached = BookHelp.countCachedChapters(book)
        task.cachedCount.set(finalCached)
        task.status = if (task.failedCount.get() > 0 && finalCached < downloadable.size) {
            if (finalCached > 0) "completed" else "failed"
        } else {
            "completed"
        }
        task.updatedAt = System.currentTimeMillis()
        AppLog.put(
            "后台缓存结束《${book.name}》: 成功 $finalCached/${downloadable.size} 章，失败 ${task.failedCount.get()} 章"
        )
    }
}
