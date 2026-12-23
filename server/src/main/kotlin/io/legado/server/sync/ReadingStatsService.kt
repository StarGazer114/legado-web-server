package io.legado.server.sync

import com.google.gson.reflect.TypeToken
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonObject
import io.legado.server.config.ServerRuntime
import io.legado.server.data.appDb
import java.time.LocalDate

data class HomeRecentBookDto(
    val bookUrl: String,
    val name: String,
    val author: String,
    val origin: String,
    val originName: String,
    val coverUrl: String?,
    val durChapterTitle: String?,
    val durChapterIndex: Int,
    val durChapterPos: Int,
    val totalChapterNum: Int,
    val durChapterTime: Long,
    val progress: Float,
)

data class HomeLatestBackupDto(
    val name: String,
    val source: String, // "builtin" | "external"
    val lastModify: Long,
)

data class HomeDashboardPrefs(
    val headerStyle: String = "hidden", // "hidden" | "diagonal" | "dimensional"
    val visibleSections: List<String> = DEFAULT_SECTIONS,
) {
    companion object {
        val DEFAULT_SECTIONS = listOf(
            "recentBook",
            "totalReadBooks",
            "totalReadTime",
            "recentBooks",
            "dailyGoal",
            "webDavBackup",
        )
    }
}

data class HomeDashboardDto(
    val totalBooks: Int,
    val totalReadBooks: Int,
    val totalReadTimeMillis: Long,
    val todayReadTimeMillis: Long,
    val dailyGoalMinutes: Int,
    val recentBooks: List<HomeRecentBookDto>,
    val bookSourceCount: Int,
    val rssSourceCount: Int,
    val replaceRuleCount: Int,
    val enabledReplaceRuleCount: Int,
    val latestBackup: HomeLatestBackupDto?,
    val externalWebDavConfigured: Boolean,
    val lastSyncTime: Long,
    val lastSyncMessage: String,
    val prefs: HomeDashboardPrefs,
)

object ReadingStatsService {
    private const val KEY_DAILY_STATS = "reading_stats_daily"
    private const val KEY_DAILY_GOAL = "reading_daily_goal_minutes"
    private const val KEY_HOME_PREFS = "home_dashboard_prefs"
    private const val DEFAULT_GOAL_MINUTES = 30
    private const val MAX_GOAL_MINUTES = 1440
    private const val MAX_HEARTBEAT_MS = 120_000L

    private val statsLock = Any()
    private val mapType = object : TypeToken<MutableMap<String, Long>>() {}.type

    private fun readDailyMap(): MutableMap<String, Long> {
        val raw = appDb.settingsDao.get(KEY_DAILY_STATS) ?: return linkedMapOf()
        return runCatching {
            GSON.fromJson<MutableMap<String, Long>>(raw, mapType) ?: linkedMapOf()
        }.getOrDefault(linkedMapOf())
    }

    fun recordHeartbeat(durationMs: Long, bookUrl: String? = null): Pair<Long, Long> = synchronized(statsLock) {
        val clamped = durationMs.coerceIn(0L, MAX_HEARTBEAT_MS)
        val todayKey = LocalDate.now().toString()
        if (clamped > 0L) {
            val book = bookUrl?.takeIf { it.isNotBlank() }?.let { appDb.bookDao.getBook(it) }
            if (book != null) {
                appDb.readRecordDao.addWebReadingDuration(
                    bookName = book.name,
                    bookAuthor = book.author,
                    bookUrl = book.bookUrl,
                    date = todayKey,
                    durationMs = clamped,
                    chapterIndex = book.durChapterIndex,
                )
            } else {
                val map = readDailyMap()
                map[todayKey] = (map[todayKey] ?: 0L) + clamped
                appDb.settingsDao.put(KEY_DAILY_STATS, GSON.toJson(map))
            }
        }
        val legacyMap = readDailyMap()
        val todayTotal = appDb.readRecordDao.getReadTimeByDate(todayKey) + (legacyMap[todayKey] ?: 0L)
        val overallTotal = appDb.readRecordDao.getTotalReadTimeMillis() + legacyMap.values.sum()
        todayTotal to overallTotal
    }

    fun getDailyGoalMinutes(): Int {
        return appDb.settingsDao.get(KEY_DAILY_GOAL)
            ?.toIntOrNull()
            ?.coerceIn(1, MAX_GOAL_MINUTES)
            ?: DEFAULT_GOAL_MINUTES
    }

    fun setDailyGoalMinutes(minutes: Int): Int {
        val safe = minutes.coerceIn(1, MAX_GOAL_MINUTES)
        appDb.settingsDao.put(KEY_DAILY_GOAL, safe.toString())
        return safe
    }

    fun getHomePrefs(): HomeDashboardPrefs {
        val raw = appDb.settingsDao.get(KEY_HOME_PREFS) ?: return HomeDashboardPrefs()
        val parsed = GSON.fromJsonObject<HomeDashboardPrefs>(raw).getOrNull() ?: return HomeDashboardPrefs()
        val validStyle = parsed.headerStyle.takeIf { it in setOf("hidden", "diagonal", "dimensional") } ?: "hidden"
        val validSections = parsed.visibleSections.filter { it in HomeDashboardPrefs.DEFAULT_SECTIONS }
        return HomeDashboardPrefs(headerStyle = validStyle, visibleSections = validSections)
    }

    fun saveHomePrefs(prefs: HomeDashboardPrefs): HomeDashboardPrefs {
        val validStyle = prefs.headerStyle.takeIf { it in setOf("hidden", "diagonal", "dimensional") } ?: "hidden"
        val validSections = prefs.visibleSections.filter { it in HomeDashboardPrefs.DEFAULT_SECTIONS }.distinct()
        val sanitized = HomeDashboardPrefs(headerStyle = validStyle, visibleSections = validSections)
        appDb.settingsDao.put(KEY_HOME_PREFS, GSON.toJson(sanitized))
        return sanitized
    }

    fun getHomeDashboard(): HomeDashboardDto {
        val allBooks = appDb.bookDao.all
        val sortedRecent = allBooks.sortedByDescending { it.durChapterTime }
        val shelfReadBooks = allBooks.count {
            it.durChapterIndex > 0 || it.durChapterPos > 0 || it.durChapterTime > 0L
        }
        val totalReadBooks = maxOf(appDb.readRecordDao.getTotalReadBookCount(), shelfReadBooks)
        val recentDtos = sortedRecent.take(10).map { b ->
            val total = b.totalChapterNum.coerceAtLeast(1)
            val pct = ((b.durChapterIndex + 1).toFloat() / total.toFloat()).coerceIn(0f, 1f)
            HomeRecentBookDto(
                bookUrl = b.bookUrl,
                name = b.name,
                author = b.author,
                origin = b.origin,
                originName = b.originName,
                coverUrl = b.customCoverUrl?.takeIf { it.isNotBlank() } ?: b.coverUrl,
                durChapterTitle = b.durChapterTitle,
                durChapterIndex = b.durChapterIndex,
                durChapterPos = b.durChapterPos,
                totalChapterNum = b.totalChapterNum,
                durChapterTime = b.durChapterTime,
                progress = pct,
            )
        }

        val dailyMap = synchronized(statsLock) { readDailyMap() }
        val todayKey = LocalDate.now().toString()
        val todayMs = appDb.readRecordDao.getReadTimeByDate(todayKey) + (dailyMap[todayKey] ?: 0L)
        val totalMs = appDb.readRecordDao.getTotalReadTimeMillis() + dailyMap.values.sum()

        val builtInLatest = ServerRuntime.paths.webDavRootDir.walkTopDown()
            .maxDepth(2)
            .filter { it.isFile && it.name.startsWith("backup", true) && it.name.endsWith(".zip", true) }
            .maxByOrNull { it.lastModified() }
            ?.let {
                HomeLatestBackupDto(
                    name = it.relativeTo(ServerRuntime.paths.webDavRootDir).invariantSeparatorsPath,
                    source = "builtin",
                    lastModify = it.lastModified(),
                )
            }

        val replaceRules = appDb.replaceRuleDao.all
        return HomeDashboardDto(
            totalBooks = allBooks.size,
            totalReadBooks = totalReadBooks,
            totalReadTimeMillis = totalMs,
            todayReadTimeMillis = todayMs,
            dailyGoalMinutes = getDailyGoalMinutes(),
            recentBooks = recentDtos,
            bookSourceCount = appDb.bookSourceDao.all.size,
            rssSourceCount = appDb.rssSourceDao.all.size,
            replaceRuleCount = replaceRules.size,
            enabledReplaceRuleCount = replaceRules.count { it.isEnabled },
            latestBackup = builtInLatest,
            externalWebDavConfigured = ServerRuntime.externalWebDavConfig.isConfigured,
            lastSyncTime = ProgressSyncCoordinator.lastSyncTime,
            lastSyncMessage = ProgressSyncCoordinator.lastSyncMessage,
            prefs = getHomePrefs(),
        )
    }
}
