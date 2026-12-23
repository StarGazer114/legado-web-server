package io.legado.server.data

import org.jetbrains.exposed.sql.Table

object BooksTable : Table("books") {
    val bookUrl = text("book_url")
    val name = text("name").index()
    val author = text("author").index()
    val origin = text("origin")
    val durChapterIndex = integer("dur_chapter_index").default(0)
    val durChapterPos = integer("dur_chapter_pos").default(0)
    val durChapterTitle = text("dur_chapter_title").nullable()
    val durChapterTime = long("dur_chapter_time").default(0L).index()
    val latestChapterTime = long("latest_chapter_time").default(0L)
    val syncTime = long("sync_time").default(0L)
    val sortOrder = integer("sort_order").default(0)
    val bookGroup = long("book_group").default(0L)
    val json = text("json")

    override val primaryKey = PrimaryKey(bookUrl)
}

object ChaptersTable : Table("chapters") {
    val bookUrl = text("book_url").index()
    val url = text("url")
    val chapterIndex = integer("chapter_index")
    val title = text("title")
    val json = text("json")

    override val primaryKey = PrimaryKey(bookUrl, url)

    init {
        index(false, bookUrl, chapterIndex)
    }
}

object BookSourcesTable : Table("book_sources") {
    val bookSourceUrl = text("book_source_url")
    val bookSourceName = text("book_source_name")
    val bookSourceGroup = text("book_source_group").nullable()
    val enabled = bool("enabled").default(true)
    val customOrder = integer("custom_order").default(0)
    val weight = integer("weight").default(0)
    val lastUpdateTime = long("last_update_time").default(0L)
    val json = text("json")

    override val primaryKey = PrimaryKey(bookSourceUrl)
}

object RssSourcesTable : Table("rss_sources") {
    val sourceUrl = text("source_url")
    val sourceName = text("source_name")
    val enabled = bool("enabled").default(true)
    val customOrder = integer("custom_order").default(0)
    val json = text("json")

    override val primaryKey = PrimaryKey(sourceUrl)
}

object ReplaceRulesTable : Table("replace_rules") {
    val id = long("id")
    val name = text("name")
    val isEnabled = bool("is_enabled").default(true)
    val sortOrder = integer("sort_order").default(0)
    val json = text("json")

    override val primaryKey = PrimaryKey(id)
}

object BookGroupsTable : Table("book_groups") {
    val groupId = long("group_id")
    val groupName = text("group_name")
    val sortOrder = integer("sort_order").default(0)
    val json = text("json")

    override val primaryKey = PrimaryKey(groupId)
}

object TxtTocRulesTable : Table("txt_toc_rules") {
    val id = long("id")
    val name = text("name")
    val enable = bool("enable").default(true)
    val serialNumber = integer("serial_number").default(0)
    val json = text("json")

    override val primaryKey = PrimaryKey(id)
}

object CookiesTable : Table("cookies") {
    val url = text("url")
    val cookie = text("cookie")

    override val primaryKey = PrimaryKey(url)
}

object CachesTable : Table("caches") {
    val cacheKey = text("cache_key")
    val value = text("value").nullable()
    val deadline = long("deadline").default(0L)

    override val primaryKey = PrimaryKey(cacheKey)
}

object SettingsTable : Table("server_settings") {
    val key = text("key")
    val value = text("value")

    override val primaryKey = PrimaryKey(key)
}

object ReadRecordsTable : Table("read_record") {
    val deviceId = text("device_id").default("")
    val bookName = text("book_name")
    val bookAuthor = text("book_author").default("")
    val readTime = long("read_time").default(0L)
    val lastRead = long("last_read").default(0L)

    override val primaryKey = PrimaryKey(deviceId, bookName, bookAuthor)
}

object ReadRecordDetailsTable : Table("read_record_detail") {
    val deviceId = text("device_id").default("")
    val bookName = text("book_name")
    val bookAuthor = text("book_author").default("")
    val date = text("date").index()
    val readTime = long("read_time").default(0L)
    val readWords = long("read_words").default(0L)
    val firstReadTime = long("first_read_time").default(0L)
    val lastReadTime = long("last_read_time").default(0L)

    override val primaryKey = PrimaryKey(deviceId, bookName, bookAuthor, date)
}

object ReadRecordSessionsTable : Table("read_record_session") {
    val fingerprint = text("fingerprint")
    val deviceId = text("device_id").default("")
    val bookName = text("book_name")
    val bookAuthor = text("book_author").default("")
    val bookUrl = text("book_url").default("")
    val startTime = long("start_time").default(0L)
    val endTime = long("end_time").default(0L)
    val words = long("words").default(0L)

    override val primaryKey = PrimaryKey(fingerprint)
}
