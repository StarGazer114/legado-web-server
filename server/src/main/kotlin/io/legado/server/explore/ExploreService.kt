package io.legado.server.explore

import io.legado.app.constant.AppLog
import io.legado.app.constant.AppPattern
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.SearchBook
import io.legado.app.data.entities.rule.ExploreKind
import io.legado.app.help.CacheManager
import io.legado.app.model.webBook.WebBook
import io.legado.app.utils.GSON
import io.legado.app.utils.InfoMap
import io.legado.app.utils.MD5Utils
import io.legado.app.utils.fromJsonArray
import io.legado.app.utils.isJsonArray
import io.legado.app.utils.splitNotBlank
import io.legado.server.data.appDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

data class ExploreSourceDto(
    val bookSourceUrl: String,
    val bookSourceName: String,
    val bookSourceGroup: String?,
    val bookSourceType: Int,
    val customOrder: Int,
    val hasLoginUrl: Boolean,
    val hasSearchUrl: Boolean,
)

data class ExploreGroupCountDto(
    val name: String,
    val count: Int,
)

data class ExploreSourcesResponseDto(
    val sources: List<ExploreSourceDto>,
    val groups: List<ExploreGroupCountDto>,
    val total: Int,
)

data class ExploreKindDto(
    val title: String,
    val displayName: String,
    val url: String?,
    val type: String,
    val action: String?,
    val chars: List<String>?,
    val default: String?,
    val value: String?,
    val style: ExploreKindStyleDto,
)

data class ExploreKindStyleDto(
    val layout_flexGrow: Float = 0f,
    val layout_flexShrink: Float = 1f,
    val layout_alignSelf: String = "auto",
    val layout_flexBasisPercent: Float = -1f,
    val layout_wrapBefore: Boolean = false,
)

data class ExploreBookDto(
    val bookUrl: String,
    val origin: String,
    val originName: String,
    val type: Int,
    val name: String,
    val author: String,
    val kind: String?,
    val coverUrl: String?,
    val intro: String?,
    val wordCount: String?,
    val latestChapterTitle: String?,
    val tocUrl: String?,
    val variable: String?,
    val shelfState: String, // "IN_SHELF" | "SAME_NAME_AUTHOR" | "NOT_IN_SHELF"
    val shelfBookUrl: String?,
)

data class ExploreBooksResponseDto(
    val books: List<ExploreBookDto>,
    val page: Int,
    val hasMore: Boolean,
)

data class ExploreBookInfoRequest(
    val bookUrl: String = "",
    val sourceUrl: String = "",
    val name: String = "",
    val author: String = "",
    val originName: String = "",
    val coverUrl: String? = null,
    val intro: String? = null,
    val kind: String? = null,
    val wordCount: String? = null,
    val latestChapterTitle: String? = null,
    val tocUrl: String? = null,
    val variable: String? = null,
    val type: Int = 0,
)

data class ExploreBookInfoResponseDto(
    val book: Book,
    val shelfState: String,
    val shelfBookUrl: String?,
    val infoError: String? = null,
)

object ExploreService {
    private val mutexMap = ConcurrentHashMap<String, Mutex>()
    private val exploreKindsCache = ConcurrentHashMap<String, List<ExploreKind>>()
    private val infoMaps = ConcurrentHashMap<String, InfoMap>()

    fun getInfoMap(sourceUrl: String): InfoMap {
        return infoMaps.computeIfAbsent(sourceUrl) { InfoMap(it) }
    }

    private fun kindsCacheKey(source: BookSource): String {
        return "exploreKinds_${MD5Utils.md5Encode(source.bookSourceUrl + (source.exploreUrl ?: ""))}"
    }

    fun clearKindsCache(sourceUrl: String) {
        val source = appDb.bookSourceDao.getBookSource(sourceUrl)
        if (source != null) {
            val key = kindsCacheKey(source)
            exploreKindsCache.remove(key)
            CacheManager.delete(key)
        } else {
            exploreKindsCache.clear()
        }
    }

    fun listExploreSources(group: String? = null, query: String? = null): ExploreSourcesResponseDto {
        val allExplore = appDb.bookSourceDao.all.filter {
            it.enabledExplore && !it.exploreUrl.isNullOrBlank()
        }

        val groupCounts = linkedMapOf<String, Int>()
        allExplore.forEach { src ->
            src.bookSourceGroup
                ?.splitNotBlank(AppPattern.splitGroupRegex)
                ?.distinct()
                ?.forEach { g ->
                    groupCounts[g] = (groupCounts[g] ?: 0) + 1
                }
        }
        val sortedGroups = groupCounts.entries
            .sortedByDescending { it.value }
            .map { ExploreGroupCountDto(it.key, it.value) }

        val trimmedGroup = group?.trim().orEmpty()
        val trimmedQuery = query?.trim().orEmpty()

        val filtered = allExplore.filter { src ->
            val groupMatch = trimmedGroup.isEmpty() || src.hasGroup(trimmedGroup)
            val queryMatch = trimmedQuery.isEmpty() ||
                src.bookSourceName.contains(trimmedQuery, ignoreCase = true) ||
                src.bookSourceUrl.contains(trimmedQuery, ignoreCase = true) ||
                (src.bookSourceGroup?.contains(trimmedQuery, ignoreCase = true) == true)
            groupMatch && queryMatch
        }.map { src ->
            ExploreSourceDto(
                bookSourceUrl = src.bookSourceUrl,
                bookSourceName = src.bookSourceName,
                bookSourceGroup = src.bookSourceGroup,
                bookSourceType = src.bookSourceType,
                customOrder = src.customOrder,
                hasLoginUrl = !src.loginUrl.isNullOrBlank(),
                hasSearchUrl = !src.searchUrl.isNullOrBlank(),
            )
        }

        return ExploreSourcesResponseDto(
            sources = filtered,
            groups = sortedGroups,
            total = allExplore.size,
        )
    }

    suspend fun getExploreKinds(sourceUrl: String, refresh: Boolean = false): List<ExploreKindDto> {
        val source = withContext(Dispatchers.IO) {
            appDb.bookSourceDao.getBookSource(sourceUrl)
        } ?: throw IllegalArgumentException("未找到书源: $sourceUrl")

        val rawKinds = resolveRawKinds(source, forceRefresh = refresh)
        val infoMap = getInfoMap(sourceUrl)

        return rawKinds.map { kind ->
            val st = kind.style()
            val displayName = resolveKindDisplayName(source, kind, infoMap)
            ExploreKindDto(
                title = kind.title,
                displayName = displayName,
                url = kind.url?.trim()?.takeIf { it.isNotEmpty() },
                type = kind.type.ifBlank { ExploreKind.Type.url },
                action = kind.action,
                chars = kind.chars?.mapNotNull { it?.takeIf { s -> s.isNotBlank() } },
                default = kind.default,
                value = infoMap[kind.title] ?: kind.default,
                style = ExploreKindStyleDto(
                    layout_flexGrow = st.layout_flexGrow,
                    layout_flexShrink = st.layout_flexShrink,
                    layout_alignSelf = st.layout_alignSelf,
                    layout_flexBasisPercent = st.layout_flexBasisPercent,
                    layout_wrapBefore = st.layout_wrapBefore,
                ),
            )
        }
    }

    private suspend fun resolveRawKinds(source: BookSource, forceRefresh: Boolean): List<ExploreKind> {
        val exploreUrl = source.exploreUrl
        if (exploreUrl.isNullOrBlank()) return emptyList()

        val cacheKey = kindsCacheKey(source)
        if (!forceRefresh) {
            exploreKindsCache[cacheKey]?.let { return it }
        } else {
            exploreKindsCache.remove(cacheKey)
            CacheManager.delete(cacheKey)
        }

        val mutex = mutexMap.computeIfAbsent(source.bookSourceUrl) { Mutex() }
        return mutex.withLock {
            if (!forceRefresh) {
                exploreKindsCache[cacheKey]?.let { return@withLock it }
            }
            val kinds = arrayListOf<ExploreKind>()
            withContext(Dispatchers.IO) {
                runCatching {
                    var ruleStr = exploreUrl.trim()
                    if (ruleStr.startsWith("<js>", true) || ruleStr.startsWith("@js:", true)) {
                        val cached = if (forceRefresh) null else CacheManager.get(cacheKey)
                        if (!cached.isNullOrBlank()) {
                            ruleStr = cached
                        } else {
                            val infoMap = getInfoMap(source.bookSourceUrl)
                            val jsStr = if (ruleStr.startsWith("@js:", true)) {
                                ruleStr.substring(4)
                            } else {
                                val endIdx = ruleStr.lastIndexOf("<")
                                if (endIdx > 4) ruleStr.substring(4, endIdx) else ruleStr.substring(4)
                            }
                            ruleStr = source.evalJS(jsStr) {
                                put("infoMap", infoMap)
                            }?.toString()?.trim().orEmpty()
                            if (infoMap.needSave) infoMap.saveNow()
                            if (ruleStr.isNotBlank()) {
                                CacheManager.put(cacheKey, ruleStr, 3600)
                            }
                        }
                    }

                    if (ruleStr.isJsonArray()) {
                        GSON.fromJsonArray<ExploreKind>(ruleStr).getOrThrow().let { parsed ->
                            kinds.addAll(parsed.filter { it.title.isNotBlank() || !it.url.isNullOrBlank() })
                        }
                    } else {
                        ruleStr.split("(&&|\r?\n)+".toRegex()).forEach { rawLine ->
                            val line = rawLine.trim()
                            if (line.isEmpty()) return@forEach
                            val idx = line.indexOf("::")
                            if (idx >= 0) {
                                val title = line.substring(0, idx).trim()
                                val url = line.substring(idx + 2).trim().takeIf { it.isNotEmpty() }
                                if (title.isNotEmpty() || url != null) {
                                    kinds.add(ExploreKind(title = title, url = url))
                                }
                            } else {
                                kinds.add(ExploreKind(title = line, url = null))
                            }
                        }
                    }
                }.onFailure { err ->
                    AppLog.put("解析发现分类失败 [${source.bookSourceName}]: ${err.message}", err)
                    kinds.add(ExploreKind(title = "分类解析失败: ${err.localizedMessage ?: err.message ?: "未知错误"}", url = null))
                }
            }
            if (kinds.none { it.title.startsWith("分类解析失败:") }) {
                exploreKindsCache[cacheKey] = kinds
            }
            kinds
        }
    }

    private suspend fun resolveKindDisplayName(
        source: BookSource,
        kind: ExploreKind,
        infoMap: InfoMap,
    ): String {
        val viewName = kind.viewName?.trim()
        if (viewName.isNullOrEmpty()) return kind.title
        if (viewName.length in 3..32 && viewName.first() == '\'' && viewName.last() == '\'') {
            return viewName.substring(1, viewName.length - 1)
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                source.evalJS(viewName) {
                    put("infoMap", infoMap)
                }?.toString()?.takeIf { it.isNotBlank() } ?: kind.title
            }.getOrDefault(kind.title)
        }
    }

    suspend fun runKindAction(
        sourceUrl: String,
        title: String,
        action: String?,
        values: Map<String, String> = emptyMap(),
    ): List<ExploreKindDto> {
        val source = withContext(Dispatchers.IO) {
            appDb.bookSourceDao.getBookSource(sourceUrl)
        } ?: throw IllegalArgumentException("未找到书源: $sourceUrl")

        val infoMap = getInfoMap(sourceUrl)
        if (values.isNotEmpty()) {
            infoMap.putAll(values)
            infoMap.saveNow()
        }
        if (!action.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                runCatching {
                    source.evalJS(action) {
                        put("infoMap", infoMap)
                    }
                    if (infoMap.needSave) infoMap.saveNow()
                }.onFailure {
                    AppLog.put("执行发现交互脚本失败 [${source.bookSourceName} / $title]: ${it.message}", it)
                }
            }
        }
        clearKindsCache(sourceUrl)
        return getExploreKinds(sourceUrl, refresh = true)
    }

    suspend fun exploreBooks(
        sourceUrl: String,
        exploreUrl: String,
        page: Int = 1,
    ): ExploreBooksResponseDto {
        val source = withContext(Dispatchers.IO) {
            appDb.bookSourceDao.getBookSource(sourceUrl)
        } ?: throw IllegalArgumentException("未找到书源: $sourceUrl")

        val safePage = page.coerceAtLeast(1)
        val rawBooks = withContext(Dispatchers.IO) {
            WebBook.exploreBookAwait(source, exploreUrl, safePage)
        }
        val mapped = attachShelfStates(rawBooks)
        // Determine if source URL appears paginated or returned items
        val hasPagePlaceholder = exploreUrl.contains("{{page}}") ||
            exploreUrl.contains("page") ||
            exploreUrl.contains("<")
        val hasMore = mapped.isNotEmpty() && (hasPagePlaceholder || safePage == 1 && mapped.size >= 5)
        return ExploreBooksResponseDto(
            books = mapped,
            page = safePage,
            hasMore = hasMore,
        )
    }

    suspend fun searchInSource(
        sourceUrl: String,
        keyword: String,
        page: Int = 1,
    ): ExploreBooksResponseDto {
        val source = withContext(Dispatchers.IO) {
            appDb.bookSourceDao.getBookSource(sourceUrl)
        } ?: throw IllegalArgumentException("未找到书源: $sourceUrl")

        val safePage = page.coerceAtLeast(1)
        val rawBooks = withContext(Dispatchers.IO) {
            WebBook.searchBookAwait(source, keyword.trim(), safePage)
        }
        val mapped = attachShelfStates(rawBooks)
        return ExploreBooksResponseDto(
            books = mapped,
            page = safePage,
            hasMore = mapped.isNotEmpty() && (source.searchUrl?.contains("page") == true),
        )
    }

    suspend fun getBookInfo(req: ExploreBookInfoRequest): ExploreBookInfoResponseDto {
        val seedBook = Book(
            bookUrl = req.bookUrl,
            tocUrl = req.tocUrl.orEmpty(),
            origin = req.sourceUrl,
            originName = req.originName,
            name = req.name,
            author = req.author,
            kind = req.kind,
            coverUrl = req.coverUrl,
            intro = req.intro,
            wordCount = req.wordCount,
            latestChapterTitle = req.latestChapterTitle,
            type = req.type,
            variable = req.variable,
        )

        val existing = withContext(Dispatchers.IO) {
            appDb.bookDao.getBook(req.bookUrl)
                ?: if (req.name.isNotBlank()) appDb.bookDao.getBook(req.name, req.author) else null
        }

        val source = withContext(Dispatchers.IO) {
            appDb.bookSourceDao.getBookSource(req.sourceUrl)
        }

        var infoError: String? = null
        if (source != null && req.bookUrl.isNotBlank()) {
            withContext(Dispatchers.IO) {
                runCatching {
                    WebBook.getBookInfoAwait(source, seedBook, canReName = false)
                }.onFailure { err ->
                    infoError = err.localizedMessage ?: err.message
                    AppLog.put("获取书籍详情失败 [${req.name}]: ${err.message}")
                }
            }
        }

        if (seedBook.originName.isBlank() && source != null) {
            seedBook.originName = source.bookSourceName
        }

        val (shelfState, shelfBookUrl) = when {
            existing != null && existing.bookUrl == req.bookUrl -> "IN_SHELF" to existing.bookUrl
            existing != null -> "SAME_NAME_AUTHOR" to existing.bookUrl
            else -> "NOT_IN_SHELF" to null
        }

        return ExploreBookInfoResponseDto(
            book = seedBook,
            shelfState = shelfState,
            shelfBookUrl = shelfBookUrl,
            infoError = infoError,
        )
    }

    fun topSource(sourceUrl: String): Boolean {
        val source = appDb.bookSourceDao.getBookSource(sourceUrl) ?: return false
        val minOrder = appDb.bookSourceDao.all.minOfOrNull { it.customOrder } ?: 0
        source.customOrder = minOrder - 1
        appDb.bookSourceDao.insert(source)
        return true
    }

    fun disableExploreSource(sourceUrl: String): Boolean {
        val source = appDb.bookSourceDao.getBookSource(sourceUrl) ?: return false
        source.enabledExplore = false
        appDb.bookSourceDao.insert(source)
        return true
    }

    private fun attachShelfStates(rawBooks: List<SearchBook>): List<ExploreBookDto> {
        val shelf = appDb.bookDao.all
        val byUrl = shelf.associateBy { it.bookUrl }
        val byNameAuthor = shelf.associateBy { "${it.name.trim()}|${it.author.trim()}" }

        return rawBooks.map { sb ->
            val exact = byUrl[sb.bookUrl]
            val same = if (exact == null) byNameAuthor["${sb.name.trim()}|${sb.author.trim()}"] else null
            val (state, shelfUrl) = when {
                exact != null -> "IN_SHELF" to exact.bookUrl
                same != null -> "SAME_NAME_AUTHOR" to same.bookUrl
                else -> "NOT_IN_SHELF" to null
            }
            ExploreBookDto(
                bookUrl = sb.bookUrl,
                origin = sb.origin,
                originName = sb.originName,
                type = sb.type,
                name = sb.name,
                author = sb.author,
                kind = sb.kind,
                coverUrl = sb.coverUrl,
                intro = sb.intro,
                wordCount = sb.wordCount,
                latestChapterTitle = sb.latestChapterTitle,
                tocUrl = sb.tocUrl,
                variable = sb.variable,
                shelfState = state,
                shelfBookUrl = shelfUrl,
            )
        }
    }
}
