package io.legado.server.data

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.legado.app.data.entities.*
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonObject
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.greater
import org.jetbrains.exposed.sql.SqlExpressionBuilder.less
import org.jetbrains.exposed.sql.transactions.TransactionManager
import org.jetbrains.exposed.sql.transactions.transaction
import org.sqlite.SQLiteConfig
import org.sqlite.SQLiteDataSource
import java.io.File
import java.sql.Connection

class ServerDb(dbFile: File) {
    private val dataSource: HikariDataSource
    val database: Database

    val bookDao = BookDao()
    val bookChapterDao = BookChapterDao()
    val bookSourceDao = BookSourceDao()
    val rssSourceDao = RssSourceDao()
    val replaceRuleDao = ReplaceRuleDao()
    val bookGroupDao = BookGroupDao()
    val txtTocRuleDao = TxtTocRuleDao()
    val cookieDao = CookieDao()
    val cacheDao = CacheDao()
    val settingsDao = SettingsDao()
    val readRecordDao = ReadRecordDao()

    init {
        dbFile.parentFile?.mkdirs()
        val sqliteConfig = SQLiteConfig().apply {
            setJournalMode(SQLiteConfig.JournalMode.WAL)
            setSynchronous(SQLiteConfig.SynchronousMode.NORMAL)
            setBusyTimeout(5000)
            enforceForeignKeys(true)
        }
        val sqliteDs = SQLiteDataSource(sqliteConfig).apply {
            url = "jdbc:sqlite:${dbFile.absolutePath}"
        }
        val hikariConfig = HikariConfig().apply {
            this.dataSource = sqliteDs
            maximumPoolSize = 1
            isAutoCommit = false
            transactionIsolation = "TRANSACTION_SERIALIZABLE"
        }
        dataSource = HikariDataSource(hikariConfig)
        database = Database.connect(dataSource)
        TransactionManager.manager.defaultIsolationLevel = Connection.TRANSACTION_SERIALIZABLE

        transaction(database) {
            SchemaUtils.create(
                BooksTable,
                ChaptersTable,
                BookSourcesTable,
                RssSourcesTable,
                ReplaceRulesTable,
                BookGroupsTable,
                TxtTocRulesTable,
                CookiesTable,
                CachesTable,
                SettingsTable,
                ReadRecordsTable,
                ReadRecordDetailsTable,
                ReadRecordSessionsTable,
            )
        }
    }

    fun close() {
        dataSource.close()
    }

    private fun <T> dbTx(block: () -> T): T = transaction(database) { block() }

    inner class BookDao {
        val all: List<Book>
            get() = dbTx {
                BooksTable.selectAll().mapNotNull { row ->
                    parseBookRow(row)
                }
            }

        fun getBook(bookUrl: String): Book? = dbTx {
            BooksTable.selectAll().where { BooksTable.bookUrl eq bookUrl }
                .firstOrNull()?.let { parseBookRow(it) }
        }

        fun getBook(name: String, author: String): Book? = dbTx {
            BooksTable.selectAll()
                .where { (BooksTable.name eq name) and (BooksTable.author eq author) }
                .firstOrNull()?.let { parseBookRow(it) }
        }

        fun getBooksByNameAndAuthor(name: String, author: String): List<Book> = dbTx {
            BooksTable.selectAll()
                .where { (BooksTable.name eq name) and (BooksTable.author eq author) }
                .mapNotNull { parseBookRow(it) }
        }

        fun has(bookUrl: String): Boolean = dbTx {
            BooksTable.selectAll().where { BooksTable.bookUrl eq bookUrl }.count() > 0
        }

        fun upsert(vararg books: Book) = dbTx {
            books.forEach { book ->
                val serialized = GSON.toJson(book)
                BooksTable.upsert(BooksTable.bookUrl) {
                    it[bookUrl] = book.bookUrl
                    it[name] = book.name
                    it[author] = book.author
                    it[origin] = book.origin
                    it[durChapterIndex] = book.durChapterIndex
                    it[durChapterPos] = book.durChapterPos
                    it[durChapterTitle] = book.durChapterTitle
                    it[durChapterTime] = book.durChapterTime
                    it[latestChapterTime] = book.latestChapterTime
                    it[syncTime] = book.syncTime
                    it[sortOrder] = book.order
                    it[bookGroup] = book.group
                    it[json] = serialized
                }
            }
        }

        fun insert(vararg books: Book) = upsert(*books)
        fun update(vararg books: Book) = upsert(*books)

        fun delete(vararg books: Book) = dbTx {
            books.forEach { book ->
                ChaptersTable.deleteWhere { ChaptersTable.bookUrl eq book.bookUrl }
                BooksTable.deleteWhere { BooksTable.bookUrl eq book.bookUrl }
            }
        }

        fun deleteByUrl(bookUrl: String) = dbTx {
            ChaptersTable.deleteWhere { ChaptersTable.bookUrl eq bookUrl }
            BooksTable.deleteWhere { BooksTable.bookUrl eq bookUrl }
        }

        private fun parseBookRow(row: ResultRow): Book? {
            return GSON.fromJsonObject<Book>(row[BooksTable.json]).getOrNull()?.apply {
                durChapterIndex = row[BooksTable.durChapterIndex]
                durChapterPos = row[BooksTable.durChapterPos]
                durChapterTitle = row[BooksTable.durChapterTitle]
                durChapterTime = row[BooksTable.durChapterTime]
                syncTime = row[BooksTable.syncTime]
            }
        }
    }

    inner class BookChapterDao {
        fun getChapterList(bookUrl: String): List<BookChapter> = dbTx {
            ChaptersTable.selectAll()
                .where { ChaptersTable.bookUrl eq bookUrl }
                .orderBy(ChaptersTable.chapterIndex to SortOrder.ASC)
                .mapNotNull { GSON.fromJsonObject<BookChapter>(it[ChaptersTable.json]).getOrNull() }
        }

        fun getChapter(bookUrl: String, index: Int): BookChapter? = dbTx {
            ChaptersTable.selectAll()
                .where { (ChaptersTable.bookUrl eq bookUrl) and (ChaptersTable.chapterIndex eq index) }
                .firstOrNull()?.let { GSON.fromJsonObject<BookChapter>(it[ChaptersTable.json]).getOrNull() }
        }

        fun getChapterCount(bookUrl: String): Int = dbTx {
            ChaptersTable.selectAll().where { ChaptersTable.bookUrl eq bookUrl }.count().toInt()
        }

        fun delByBook(bookUrl: String) = dbTx {
            ChaptersTable.deleteWhere { ChaptersTable.bookUrl eq bookUrl }
        }

        fun insert(vararg chapters: BookChapter) = dbTx {
            chapters.forEach { chapter ->
                val serialized = GSON.toJson(chapter)
                ChaptersTable.upsert(ChaptersTable.bookUrl, ChaptersTable.url) {
                    it[bookUrl] = chapter.bookUrl
                    it[url] = chapter.url
                    it[chapterIndex] = chapter.index
                    it[title] = chapter.title
                    it[json] = serialized
                }
            }
        }

        fun replaceChapters(bookUrl: String, chapters: List<BookChapter>) = dbTx {
            ChaptersTable.deleteWhere { ChaptersTable.bookUrl eq bookUrl }
            chapters.forEach { chapter ->
                val serialized = GSON.toJson(chapter)
                ChaptersTable.upsert(ChaptersTable.bookUrl, ChaptersTable.url) {
                    it[ChaptersTable.bookUrl] = chapter.bookUrl
                    it[url] = chapter.url
                    it[chapterIndex] = chapter.index
                    it[title] = chapter.title
                    it[json] = serialized
                }
            }
        }
    }

    inner class BookSourceDao {
        val all: List<BookSource>
            get() = dbTx {
                BookSourcesTable.selectAll()
                    .orderBy(BookSourcesTable.customOrder to SortOrder.ASC)
                    .mapNotNull { GSON.fromJsonObject<BookSource>(it[BookSourcesTable.json]).getOrNull() }
            }

        val allEnabled: List<BookSource>
            get() = dbTx {
                BookSourcesTable.selectAll()
                    .where { BookSourcesTable.enabled eq true }
                    .orderBy(BookSourcesTable.customOrder to SortOrder.ASC)
                    .mapNotNull { GSON.fromJsonObject<BookSource>(it[BookSourcesTable.json]).getOrNull() }
            }

        fun getBookSource(url: String): BookSource? = dbTx {
            BookSourcesTable.selectAll()
                .where { BookSourcesTable.bookSourceUrl eq url }
                .firstOrNull()?.let { GSON.fromJsonObject<BookSource>(it[BookSourcesTable.json]).getOrNull() }
        }

        fun insert(vararg sources: BookSource) = dbTx {
            sources.forEach { src ->
                val serialized = GSON.toJson(src)
                BookSourcesTable.upsert(BookSourcesTable.bookSourceUrl) {
                    it[bookSourceUrl] = src.bookSourceUrl
                    it[bookSourceName] = src.bookSourceName
                    it[bookSourceGroup] = src.bookSourceGroup
                    it[enabled] = src.enabled
                    it[customOrder] = src.customOrder
                    it[weight] = src.weight
                    it[lastUpdateTime] = src.lastUpdateTime
                    it[json] = serialized
                }
            }
        }

        fun delete(vararg sources: BookSource) = dbTx {
            sources.forEach { src ->
                BookSourcesTable.deleteWhere { BookSourcesTable.bookSourceUrl eq src.bookSourceUrl }
            }
        }
    }

    inner class RssSourceDao {
        val all: List<RssSource>
            get() = dbTx {
                RssSourcesTable.selectAll()
                    .orderBy(RssSourcesTable.customOrder to SortOrder.ASC)
                    .mapNotNull { GSON.fromJsonObject<RssSource>(it[RssSourcesTable.json]).getOrNull() }
            }

        fun getByKey(url: String): RssSource? = dbTx {
            RssSourcesTable.selectAll()
                .where { RssSourcesTable.sourceUrl eq url }
                .firstOrNull()?.let { GSON.fromJsonObject<RssSource>(it[RssSourcesTable.json]).getOrNull() }
        }

        fun insert(vararg sources: RssSource) = dbTx {
            sources.forEach { src ->
                val serialized = GSON.toJson(src)
                RssSourcesTable.upsert(RssSourcesTable.sourceUrl) {
                    it[sourceUrl] = src.sourceUrl
                    it[sourceName] = src.sourceName
                    it[enabled] = src.enabled
                    it[customOrder] = src.customOrder
                    it[json] = serialized
                }
            }
        }

        fun delete(vararg sources: RssSource) = dbTx {
            sources.forEach { src ->
                RssSourcesTable.deleteWhere { RssSourcesTable.sourceUrl eq src.sourceUrl }
            }
        }
    }

    inner class ReplaceRuleDao {
        val all: List<ReplaceRule>
            get() = dbTx {
                ReplaceRulesTable.selectAll()
                    .orderBy(ReplaceRulesTable.sortOrder to SortOrder.ASC)
                    .mapNotNull { GSON.fromJsonObject<ReplaceRule>(it[ReplaceRulesTable.json]).getOrNull() }
            }

        val allEnabled: List<ReplaceRule>
            get() = dbTx {
                ReplaceRulesTable.selectAll()
                    .where { ReplaceRulesTable.isEnabled eq true }
                    .orderBy(ReplaceRulesTable.sortOrder to SortOrder.ASC)
                    .mapNotNull { GSON.fromJsonObject<ReplaceRule>(it[ReplaceRulesTable.json]).getOrNull() }
            }

        val maxOrder: Int
            get() = dbTx {
                ReplaceRulesTable.selectAll()
                    .orderBy(ReplaceRulesTable.sortOrder to SortOrder.DESC)
                    .limit(1)
                    .firstOrNull()?.get(ReplaceRulesTable.sortOrder) ?: 0
            }

        fun insert(vararg rules: ReplaceRule) = dbTx {
            rules.forEach { rule ->
                val serialized = GSON.toJson(rule)
                ReplaceRulesTable.upsert(ReplaceRulesTable.id) {
                    it[id] = rule.id
                    it[name] = rule.name
                    it[isEnabled] = rule.isEnabled
                    it[sortOrder] = rule.order
                    it[json] = serialized
                }
            }
        }

        fun update(vararg rules: ReplaceRule) = insert(*rules)

        fun delete(vararg rules: ReplaceRule) = dbTx {
            rules.forEach { rule ->
                ReplaceRulesTable.deleteWhere { ReplaceRulesTable.id eq rule.id }
            }
        }

        fun findEnabledByScope(name: String, origin: String, isTitle: Boolean): List<ReplaceRule> {
            return allEnabled.filter { rule ->
                val targetOk = if (isTitle) rule.scopeTitle else rule.scopeContent
                if (!targetOk) return@filter false
                val scope = rule.scope?.trim().orEmpty()
                val exclude = rule.excludeScope?.trim().orEmpty()
                val included = scope.isEmpty() || scope.split(",", "，", ";", "；").any {
                    val token = it.trim()
                    token.isNotEmpty() && (name.contains(token) || origin.contains(token))
                }
                val excluded = exclude.isNotEmpty() && exclude.split(",", "，", ";", "；").any {
                    val token = it.trim()
                    token.isNotEmpty() && (name.contains(token) || origin.contains(token))
                }
                included && !excluded
            }
        }
    }

    inner class BookGroupDao {
        val all: List<BookGroup>
            get() = dbTx {
                BookGroupsTable.selectAll()
                    .orderBy(BookGroupsTable.sortOrder to SortOrder.ASC)
                    .mapNotNull { GSON.fromJsonObject<BookGroup>(it[BookGroupsTable.json]).getOrNull() }
            }

        fun insert(vararg groups: BookGroup) = dbTx {
            groups.forEach { g ->
                val serialized = GSON.toJson(g)
                BookGroupsTable.upsert(BookGroupsTable.groupId) {
                    it[groupId] = g.groupId
                    it[groupName] = g.groupName
                    it[sortOrder] = g.order
                    it[json] = serialized
                }
            }
        }
    }

    inner class TxtTocRuleDao {
        val enabled: List<TxtTocRule>
            get() = dbTx {
                TxtTocRulesTable.selectAll()
                    .where { TxtTocRulesTable.enable eq true }
                    .orderBy(TxtTocRulesTable.serialNumber to SortOrder.ASC)
                    .mapNotNull { GSON.fromJsonObject<TxtTocRule>(it[TxtTocRulesTable.json]).getOrNull() }
            }

        val all: List<TxtTocRule>
            get() = dbTx {
                TxtTocRulesTable.selectAll()
                    .orderBy(TxtTocRulesTable.serialNumber to SortOrder.ASC)
                    .mapNotNull { GSON.fromJsonObject<TxtTocRule>(it[TxtTocRulesTable.json]).getOrNull() }
            }

        fun insert(vararg rules: TxtTocRule) = dbTx {
            rules.forEach { rule ->
                val serialized = GSON.toJson(rule)
                TxtTocRulesTable.upsert(TxtTocRulesTable.id) {
                    it[id] = rule.id
                    it[name] = rule.name
                    it[enable] = rule.enable
                    it[serialNumber] = rule.serialNumber
                    it[json] = serialized
                }
            }
        }
    }

    inner class CookieDao {
        fun get(url: String): Cookie? = dbTx {
            CookiesTable.selectAll().where { CookiesTable.url eq url }.firstOrNull()?.let {
                Cookie(it[CookiesTable.url], it[CookiesTable.cookie])
            }
        }

        fun insert(cookie: Cookie) = dbTx {
            CookiesTable.upsert(CookiesTable.url) {
                it[url] = cookie.url
                it[CookiesTable.cookie] = cookie.cookie
            }
        }

        fun delete(url: String) = dbTx {
            CookiesTable.deleteWhere { CookiesTable.url eq url }
        }
    }

    inner class CacheDao {
        fun get(key: String, now: Long = System.currentTimeMillis()): String? = dbTx {
            val row = CachesTable.selectAll().where { CachesTable.cacheKey eq key }.firstOrNull()
                ?: return@dbTx null
            val deadline = row[CachesTable.deadline]
            if (deadline > 0 && deadline < now) {
                CachesTable.deleteWhere { CachesTable.cacheKey eq key }
                return@dbTx null
            }
            row[CachesTable.value]
        }

        fun insert(cache: Cache) = dbTx {
            CachesTable.upsert(CachesTable.cacheKey) {
                it[cacheKey] = cache.key
                it[value] = cache.value
                it[deadline] = cache.deadline
            }
        }

        fun delete(key: String) = dbTx {
            CachesTable.deleteWhere { CachesTable.cacheKey eq key }
        }

        fun clearDeadline(now: Long = System.currentTimeMillis()) = dbTx {
            CachesTable.deleteWhere { (CachesTable.deadline greater 0L) and (CachesTable.deadline less now) }
        }
    }

    inner class SettingsDao {
        fun get(key: String): String? = dbTx {
            SettingsTable.selectAll().where { SettingsTable.key eq key }
                .firstOrNull()?.get(SettingsTable.value)
        }

        fun put(key: String, value: String) = dbTx {
            SettingsTable.upsert(SettingsTable.key) {
                it[SettingsTable.key] = key
                it[SettingsTable.value] = value
            }
        }

        fun delete(key: String) = dbTx {
            SettingsTable.deleteWhere { SettingsTable.key eq key }
        }
    }

    inner class ReadRecordDao {
        private fun normalizeText(s: String?): String = s?.trim().orEmpty()

        private fun minPositive(a: Long, b: Long): Long = when {
            a <= 0L -> b
            b <= 0L -> a
            else -> minOf(a, b)
        }

        val all: List<ReadRecord>
            get() = dbTx {
                ReadRecordsTable.selectAll().map {
                    ReadRecord(
                        deviceId = it[ReadRecordsTable.deviceId],
                        bookName = it[ReadRecordsTable.bookName],
                        bookAuthor = it[ReadRecordsTable.bookAuthor],
                        readTime = it[ReadRecordsTable.readTime],
                        lastRead = it[ReadRecordsTable.lastRead],
                    )
                }
            }

        val allDetail: List<ReadRecordDetail>
            get() = dbTx {
                ReadRecordDetailsTable.selectAll().map {
                    ReadRecordDetail(
                        deviceId = it[ReadRecordDetailsTable.deviceId],
                        bookName = it[ReadRecordDetailsTable.bookName],
                        bookAuthor = it[ReadRecordDetailsTable.bookAuthor],
                        date = it[ReadRecordDetailsTable.date],
                        readTime = it[ReadRecordDetailsTable.readTime],
                        readWords = it[ReadRecordDetailsTable.readWords],
                        firstReadTime = it[ReadRecordDetailsTable.firstReadTime],
                        lastReadTime = it[ReadRecordDetailsTable.lastReadTime],
                    )
                }
            }

        val allSession: List<ReadRecordSession>
            get() = dbTx {
                var seq = 1L
                ReadRecordSessionsTable.selectAll()
                    .orderBy(ReadRecordSessionsTable.startTime to SortOrder.ASC)
                    .map {
                        ReadRecordSession(
                            id = seq++,
                            deviceId = it[ReadRecordSessionsTable.deviceId],
                            bookName = it[ReadRecordSessionsTable.bookName],
                            bookAuthor = it[ReadRecordSessionsTable.bookAuthor],
                            bookUrl = it[ReadRecordSessionsTable.bookUrl],
                            startTime = it[ReadRecordSessionsTable.startTime],
                            endTime = it[ReadRecordSessionsTable.endTime],
                            words = it[ReadRecordSessionsTable.words],
                        )
                    }
            }

        fun getTotalReadTimeMillis(): Long = dbTx {
            ReadRecordsTable.selectAll().sumOf { it[ReadRecordsTable.readTime] }
        }

        fun getTotalReadBookCount(): Int = dbTx {
            ReadRecordsTable.selectAll()
                .map { "${it[ReadRecordsTable.bookName]}\u0000${it[ReadRecordsTable.bookAuthor]}" }
                .distinct()
                .size
        }

        fun getReadTimeByDate(date: String): Long = dbTx {
            ReadRecordDetailsTable.selectAll()
                .where { ReadRecordDetailsTable.date eq date }
                .sumOf { it[ReadRecordDetailsTable.readTime] }
        }

        /**
         * Idempotent merge matching legado-with-MD3 Restore.kt `restoreReadRecord`.
         */
        fun mergeRecord(incoming: ReadRecord): Boolean = dbTx {
            val name = normalizeText(incoming.bookName)
            if (name.isEmpty()) return@dbTx false
            val author = normalizeText(incoming.bookAuthor)
            val existing = ReadRecordsTable.selectAll()
                .where {
                    (ReadRecordsTable.deviceId eq "") and
                        (ReadRecordsTable.bookName eq name) and
                        (ReadRecordsTable.bookAuthor eq author)
                }
                .firstOrNull()
            val mergedTime = maxOf(existing?.get(ReadRecordsTable.readTime) ?: 0L, incoming.readTime.coerceAtLeast(0L))
            val mergedLast = maxOf(existing?.get(ReadRecordsTable.lastRead) ?: 0L, incoming.lastRead.coerceAtLeast(0L))
            ReadRecordsTable.upsert(ReadRecordsTable.deviceId, ReadRecordsTable.bookName, ReadRecordsTable.bookAuthor) {
                it[deviceId] = ""
                it[bookName] = name
                it[bookAuthor] = author
                it[readTime] = mergedTime
                it[lastRead] = mergedLast
            }
            existing == null || mergedTime > existing[ReadRecordsTable.readTime]
        }

        /**
         * Idempotent merge matching legado-with-MD3 Restore.kt `restoreReadRecordDetail`.
         */
        fun mergeDetail(incoming: ReadRecordDetail): Boolean = dbTx {
            val name = normalizeText(incoming.bookName)
            val dateVal = normalizeText(incoming.date)
            if (name.isEmpty() || dateVal.isEmpty()) return@dbTx false
            val author = normalizeText(incoming.bookAuthor)
            val existing = ReadRecordDetailsTable.selectAll()
                .where {
                    (ReadRecordDetailsTable.deviceId eq "") and
                        (ReadRecordDetailsTable.bookName eq name) and
                        (ReadRecordDetailsTable.bookAuthor eq author) and
                        (ReadRecordDetailsTable.date eq dateVal)
                }
                .firstOrNull()
            val mergedTime = maxOf(existing?.get(ReadRecordDetailsTable.readTime) ?: 0L, incoming.readTime.coerceAtLeast(0L))
            val mergedWords = maxOf(existing?.get(ReadRecordDetailsTable.readWords) ?: 0L, incoming.readWords.coerceAtLeast(0L))
            val mergedFirst = minPositive(existing?.get(ReadRecordDetailsTable.firstReadTime) ?: 0L, incoming.firstReadTime)
            val mergedLast = maxOf(existing?.get(ReadRecordDetailsTable.lastReadTime) ?: 0L, incoming.lastReadTime)
            ReadRecordDetailsTable.upsert(
                ReadRecordDetailsTable.deviceId,
                ReadRecordDetailsTable.bookName,
                ReadRecordDetailsTable.bookAuthor,
                ReadRecordDetailsTable.date,
            ) {
                it[deviceId] = ""
                it[bookName] = name
                it[bookAuthor] = author
                it[date] = dateVal
                it[readTime] = mergedTime
                it[readWords] = mergedWords
                it[firstReadTime] = mergedFirst
                it[lastReadTime] = mergedLast
            }
            existing == null || mergedTime > existing[ReadRecordDetailsTable.readTime]
        }

        /**
         * Idempotent insert matching legado-with-MD3 Restore.kt `restoreReadRecordSession`.
         */
        fun mergeSession(incoming: ReadRecordSession): Boolean = dbTx {
            val name = normalizeText(incoming.bookName)
            if (name.isEmpty() || incoming.endTime <= incoming.startTime) return@dbTx false
            val normalized = incoming.copy(
                deviceId = "",
                bookName = name,
                bookAuthor = normalizeText(incoming.bookAuthor),
            )
            val fp = normalized.stableFingerprint()
            val exists = ReadRecordSessionsTable.selectAll()
                .where { ReadRecordSessionsTable.fingerprint eq fp }
                .count() > 0
            if (!exists) {
                ReadRecordSessionsTable.insert {
                    it[fingerprint] = fp
                    it[deviceId] = ""
                    it[bookName] = normalized.bookName
                    it[bookAuthor] = normalized.bookAuthor
                    it[bookUrl] = normalized.bookUrl
                    it[startTime] = normalized.startTime
                    it[endTime] = normalized.endTime
                    it[words] = normalized.words
                }
                true
            } else {
                false
            }
        }

        /**
         * Accumulates web reading heartbeat duration into ReadRecord & ReadRecordDetail
         * so web reading time seamlessly joins Android statistics and exports into backup*.zip.
         */
        fun addWebReadingDuration(
            bookName: String,
            bookAuthor: String,
            bookUrl: String,
            date: String,
            durationMs: Long,
            nowMs: Long = System.currentTimeMillis(),
            chapterIndex: Int = 0,
        ) = dbTx {
            if (durationMs <= 0L) return@dbTx
            val name = normalizeText(bookName)
            if (name.isEmpty()) return@dbTx
            val author = normalizeText(bookAuthor)

            val existingRec = ReadRecordsTable.selectAll()
                .where {
                    (ReadRecordsTable.deviceId eq "") and
                        (ReadRecordsTable.bookName eq name) and
                        (ReadRecordsTable.bookAuthor eq author)
                }
                .firstOrNull()
            val nextTotal = (existingRec?.get(ReadRecordsTable.readTime) ?: 0L) + durationMs
            val nextLast = maxOf(existingRec?.get(ReadRecordsTable.lastRead) ?: 0L, nowMs)
            ReadRecordsTable.upsert(ReadRecordsTable.deviceId, ReadRecordsTable.bookName, ReadRecordsTable.bookAuthor) {
                it[deviceId] = ""
                it[ReadRecordsTable.bookName] = name
                it[ReadRecordsTable.bookAuthor] = author
                it[readTime] = nextTotal
                it[lastRead] = nextLast
            }

            val existingDetail = ReadRecordDetailsTable.selectAll()
                .where {
                    (ReadRecordDetailsTable.deviceId eq "") and
                        (ReadRecordDetailsTable.bookName eq name) and
                        (ReadRecordDetailsTable.bookAuthor eq author) and
                        (ReadRecordDetailsTable.date eq date)
                }
                .firstOrNull()
            val nextDaily = (existingDetail?.get(ReadRecordDetailsTable.readTime) ?: 0L) + durationMs
            val nextFirst = minPositive(existingDetail?.get(ReadRecordDetailsTable.firstReadTime) ?: 0L, nowMs - durationMs)
            val nextDetailLast = maxOf(existingDetail?.get(ReadRecordDetailsTable.lastReadTime) ?: 0L, nowMs)
            ReadRecordDetailsTable.upsert(
                ReadRecordDetailsTable.deviceId,
                ReadRecordDetailsTable.bookName,
                ReadRecordDetailsTable.bookAuthor,
                ReadRecordDetailsTable.date,
            ) {
                it[deviceId] = ""
                it[ReadRecordDetailsTable.bookName] = name
                it[ReadRecordDetailsTable.bookAuthor] = author
                it[ReadRecordDetailsTable.date] = date
                it[readTime] = nextDaily
                it[readWords] = existingDetail?.get(ReadRecordDetailsTable.readWords) ?: 0L
                it[firstReadTime] = nextFirst
                it[lastReadTime] = nextDetailLast
            }

            // Record/coalesce a session (20 min gap matching upstream CONTINUOUS_READ_SESSION_GAP_MILLIS)
            val sessionStart = (nowMs - durationMs).coerceAtLeast(1L)
            val recentSession = ReadRecordSessionsTable.selectAll()
                .where {
                    (ReadRecordSessionsTable.deviceId eq "") and
                        (ReadRecordSessionsTable.bookName eq name) and
                        (ReadRecordSessionsTable.bookAuthor eq author) and
                        (ReadRecordSessionsTable.bookUrl eq bookUrl)
                }
                .orderBy(ReadRecordSessionsTable.endTime to SortOrder.DESC)
                .firstOrNull()
            if (recentSession != null && (sessionStart - recentSession[ReadRecordSessionsTable.endTime]) in -60_000L..(20 * 60 * 1000L)) {
                val oldFp = recentSession[ReadRecordSessionsTable.fingerprint]
                val keptStart = minOf(recentSession[ReadRecordSessionsTable.startTime], sessionStart)
                val newEnd = maxOf(recentSession[ReadRecordSessionsTable.endTime], nowMs)
                val newWords = chapterIndex.toLong().coerceAtLeast(recentSession[ReadRecordSessionsTable.words])
                val updated = ReadRecordSession(
                    deviceId = "",
                    bookName = name,
                    bookAuthor = author,
                    bookUrl = bookUrl,
                    startTime = keptStart,
                    endTime = newEnd,
                    words = newWords,
                )
                val newFp = updated.stableFingerprint()
                if (newFp != oldFp) {
                    ReadRecordSessionsTable.deleteWhere { ReadRecordSessionsTable.fingerprint eq oldFp }
                    ReadRecordSessionsTable.upsert(ReadRecordSessionsTable.fingerprint) {
                        it[fingerprint] = newFp
                        it[deviceId] = ""
                        it[ReadRecordSessionsTable.bookName] = name
                        it[ReadRecordSessionsTable.bookAuthor] = author
                        it[ReadRecordSessionsTable.bookUrl] = bookUrl
                        it[startTime] = keptStart
                        it[endTime] = newEnd
                        it[words] = newWords
                    }
                }
            } else {
                mergeSession(
                    ReadRecordSession(
                        deviceId = "",
                        bookName = name,
                        bookAuthor = author,
                        bookUrl = bookUrl,
                        startTime = sessionStart,
                        endTime = nowMs,
                        words = chapterIndex.toLong(),
                    )
                )
            }
        }
    }
}

object AppDbHolder {
    @Volatile
    lateinit var db: ServerDb

    val isInitialized: Boolean
        get() = ::db.isInitialized

    fun init(dbFile: File) {
        if (::db.isInitialized) {
            runCatching { db.close() }
        }
        db = ServerDb(dbFile)
    }
}

val appDb: ServerDb
    get() = AppDbHolder.db
