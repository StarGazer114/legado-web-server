package io.legado.app.help

import io.legado.app.utils.MD5Utils
import io.legado.server.config.ServerRuntime
import java.io.File

object RuleBigDataHelp {
    private val bookDataDir: File get() = File(ServerRuntime.paths.ruleDataDir, "book").apply { mkdirs() }
    private val chapterDataDir: File get() = File(ServerRuntime.paths.ruleDataDir, "chapter").apply { mkdirs() }
    private val rssDataDir: File get() = File(ServerRuntime.paths.ruleDataDir, "rss").apply { mkdirs() }

    fun putBookVariable(bookUrl: String, key: String, value: String?) {
        val f = File(bookDataDir, "${MD5Utils.md5Encode16(bookUrl)}_${MD5Utils.md5Encode16(key)}.txt")
        if (value == null) f.delete() else f.writeText(value)
    }

    fun getBookVariable(bookUrl: String, key: String): String? {
        val f = File(bookDataDir, "${MD5Utils.md5Encode16(bookUrl)}_${MD5Utils.md5Encode16(key)}.txt")
        return if (f.isFile) f.readText() else null
    }

    fun putChapterVariable(bookUrl: String, chapterUrl: String, key: String, value: String?) {
        val f = File(chapterDataDir, "${MD5Utils.md5Encode16(bookUrl + chapterUrl)}_${MD5Utils.md5Encode16(key)}.txt")
        if (value == null) f.delete() else f.writeText(value)
    }

    fun getChapterVariable(bookUrl: String, chapterUrl: String, key: String): String? {
        val f = File(chapterDataDir, "${MD5Utils.md5Encode16(bookUrl + chapterUrl)}_${MD5Utils.md5Encode16(key)}.txt")
        return if (f.isFile) f.readText() else null
    }

    fun putRssVariable(origin: String, link: String, key: String, value: String?) {
        val f = File(rssDataDir, "${MD5Utils.md5Encode16(origin + link)}_${MD5Utils.md5Encode16(key)}.txt")
        if (value == null) f.delete() else f.writeText(value)
    }

    fun getRssVariable(origin: String, link: String, key: String): String? {
        val f = File(rssDataDir, "${MD5Utils.md5Encode16(origin + link)}_${MD5Utils.md5Encode16(key)}.txt")
        return if (f.isFile) f.readText() else null
    }
}
