package io.legado.app.help.book

import io.legado.app.constant.AppPattern
import io.legado.app.constant.BookSourceType
import io.legado.app.constant.BookType
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.BookSource
import io.legado.app.model.localBook.LocalBook
import io.legado.server.config.ServerRuntime
import java.io.File
import kotlin.math.abs

fun BookSource.getBookType(): Int = when (bookSourceType) {
    BookSourceType.file -> BookType.text or BookType.webFile
    BookSourceType.image -> BookType.image
    BookSourceType.audio -> BookType.audio
    BookSourceType.video -> BookType.video
    else -> BookType.text
}

val Book.isOnLineTxt: Boolean
    get() = !isLocal && (type and BookType.text) > 0

val Book.isWebFile: Boolean
    get() = (type and BookType.webFile) > 0

val Book.isVideo: Boolean
    get() = (type and BookType.video) > 0

object BookHelp {
    private val chapterNameRegex = Regex("^\\s*第?[\\d零一二三四五六七八九十百千万]+[章节回卷集部篇]")

    fun formatBookName(name: String): String {
        return name
            .replace(AppPattern.nameRegex, "")
            .trim { it <= ' ' || it == '《' || it == '》' }
    }

    fun formatBookAuthor(author: String): String {
        return author
            .replace(AppPattern.authorRegex, "")
            .trim { it <= ' ' }
    }

    fun getChapterCacheFile(book: Book, chapter: BookChapter): File {
        val bookFolder = File(ServerRuntime.paths.chapterCacheDir, book.getFolderName())
        bookFolder.mkdirs()
        return File(bookFolder, chapter.getFileName("nb"))
    }

    fun saveContent(book: Book, chapter: BookChapter, content: String) {
        if (book.isLocal) return
        val file = getChapterCacheFile(book, chapter)
        // Atomic write via temp file so concurrent browser reads never see partial content
        val tmp = File(file.parentFile, "${file.name}.tmp.${Thread.currentThread().id}")
        try {
            tmp.writeText(content, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    fun getContent(book: Book, chapter: BookChapter): String? {
        if (book.isLocal) {
            return LocalBook.getContent(book, chapter)
        }
        val file = getChapterCacheFile(book, chapter)
        return if (file.isFile && file.length() > 0) file.readText(Charsets.UTF_8) else null
    }

    fun hasContent(book: Book, chapter: BookChapter): Boolean {
        if (book.isLocal) return true
        val f = getChapterCacheFile(book, chapter)
        return f.isFile && f.length() > 0
    }

    fun countCachedChapters(book: Book): Int {
        if (book.isLocal) return book.totalChapterNum
        val dir = File(ServerRuntime.paths.chapterCacheDir, book.getFolderName())
        if (!dir.isDirectory) return 0
        return dir.listFiles { f -> f.isFile && f.name.endsWith(".nb") && f.length() > 0 }?.size ?: 0
    }

    fun getBookCacheSizeBytes(book: Book): Long {
        if (book.isLocal) return 0L
        val dir = File(ServerRuntime.paths.chapterCacheDir, book.getFolderName())
        if (!dir.isDirectory) return 0L
        return dir.listFiles { f -> f.isFile && f.name.endsWith(".nb") }?.sumOf { it.length() } ?: 0L
    }

    fun clearCache(book: Book) {
        File(ServerRuntime.paths.chapterCacheDir, book.getFolderName()).deleteRecursively()
    }

    fun getDurChapter(
        oldDurChapterIndex: Int,
        oldDurChapterName: String?,
        newChapterList: List<BookChapter>,
        oldChapterListSize: Int = 0,
    ): Int {
        if (newChapterList.isEmpty()) return 0
        val newSize = newChapterList.size
        if (oldDurChapterName.isNullOrBlank()) {
            return oldDurChapterIndex.coerceIn(0, newSize - 1)
        }
        val normalizedTarget = oldDurChapterName.trim()
        // Exact match first, preferring closest index
        val exactMatches = newChapterList.filter { it.title.trim() == normalizedTarget }
        if (exactMatches.isNotEmpty()) {
            return exactMatches.minByOrNull { abs(it.index - oldDurChapterIndex) }!!.index
        }
        // Fuzzy contains match
        val containsMatches = newChapterList.filter {
            it.title.contains(normalizedTarget, ignoreCase = true) ||
                normalizedTarget.contains(it.title.trim(), ignoreCase = true)
        }
        if (containsMatches.isNotEmpty()) {
            return containsMatches.minByOrNull { abs(it.index - oldDurChapterIndex) }!!.index
        }
        return oldDurChapterIndex.coerceIn(0, newSize - 1)
    }
}
