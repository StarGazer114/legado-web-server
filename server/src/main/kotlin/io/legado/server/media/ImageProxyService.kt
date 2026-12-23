package io.legado.server.media

import com.script.buildScriptBindings
import com.script.rhino.RhinoScriptEngine
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookSource
import io.legado.app.model.analyzeRule.AnalyzeUrl
import io.legado.app.model.localBook.LocalBook
import io.legado.app.utils.MD5Utils
import io.legado.app.utils.isAbsUrl
import io.legado.app.utils.isDataUrl
import io.legado.server.config.ServerRuntime
import io.legado.server.data.appDb
import java.io.File
import java.util.Base64

data class ImagePayload(val bytes: ByteArray, val contentType: String)

object ImageProxyService {

    suspend fun getCover(path: String?, bookSource: BookSource? = null): ImagePayload? {
        if (path.isNullOrBlank()) return null
        // Local file cover (e.g. extracted EPUB cover)
        val localFile = File(path)
        if (localFile.isFile) {
            val bytes = localFile.readBytes()
            return ImagePayload(bytes, detectImageMime(bytes, path))
        }
        if (path.isDataUrl()) {
            val b64 = path.substringAfter("base64,", "")
            val bytes = runCatching { Base64.getMimeDecoder().decode(b64) }.getOrNull() ?: return null
            val mime = path.substringAfter("data:").substringBefore(";", "image/png")
            return ImagePayload(bytes, mime)
        }
        val cacheKey = if (bookSource != null) {
            MD5Utils.md5Encode("${bookSource.bookSourceUrl}|$path")
        } else {
            MD5Utils.md5Encode(path)
        }
        val cacheFile = File(ServerRuntime.paths.coverCacheDir, "$cacheKey.bin")
        if (cacheFile.isFile && cacheFile.length() > 0) {
            val bytes = cacheFile.readBytes()
            return ImagePayload(bytes, detectImageMime(bytes, path))
        }
        if (!path.isAbsUrl()) {
            // Self-heal unreachable Android local cover paths (e.g. /storage/emulated/0/.../<md5>.jpg)
            val stem = path.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
            if (stem.isNotBlank()) {
                val cachedByStem = File(ServerRuntime.paths.coverCacheDir, "$stem.img")
                if (cachedByStem.isFile && cachedByStem.length() > 0) {
                    val bytes = cachedByStem.readBytes()
                    return ImagePayload(bytes, detectImageMime(bytes, path))
                }
            }
            val matchedBook = runCatching {
                appDb.bookDao.all.firstOrNull {
                    it.coverUrl == path || it.customCoverUrl == path
                }
            }.getOrNull()
            if (matchedBook != null) {
                val resolvedPath = LocalBook.ensureLocalCover(matchedBook, autoDownload = true)
                if (resolvedPath != null) {
                    val healedFile = File(resolvedPath)
                    if (healedFile.isFile && healedFile.length() > 0) {
                        runCatching { appDb.bookDao.update(matchedBook) }
                        val bytes = healedFile.readBytes()
                        return ImagePayload(bytes, detectImageMime(bytes, resolvedPath))
                    }
                }
            }
            return null
        }
        return runCatching {
            val analyzeUrl = AnalyzeUrl(path, source = bookSource)
            var bytes = analyzeUrl.getByteArrayAwait()
            val decodeJs = bookSource?.coverDecodeJs
            if (!decodeJs.isNullOrBlank() && bytes.isNotEmpty()) {
                val bindings = buildScriptBindings { b ->
                    b["java"] = bookSource
                    b["source"] = bookSource
                    b["src"] = path
                    b["result"] = bytes
                }
                val decoded = RhinoScriptEngine.eval(decodeJs, RhinoScriptEngine.getRuntimeScope(bindings))
                if (decoded is ByteArray) bytes = decoded
            }
            if (bytes.isNotEmpty()) {
                cacheFile.writeBytes(bytes)
                ImagePayload(bytes, detectImageMime(bytes, path))
            } else null
        }.getOrNull()
    }

    suspend fun getBookImage(book: Book, src: String, bookSource: BookSource?): ImagePayload? {
        if (src.isBlank()) return null
        if (book.isLocal && !src.isAbsUrl() && !src.isDataUrl()) {
            LocalBook.getEmbeddedImage(book, src)?.let { (bytes, mime) ->
                return ImagePayload(bytes, mime)
            }
        }
        if (src.isDataUrl()) {
            val b64 = src.substringAfter("base64,", "")
            val bytes = runCatching { Base64.getMimeDecoder().decode(b64) }.getOrNull() ?: return null
            val mime = src.substringAfter("data:").substringBefore(";", "image/png")
            return ImagePayload(bytes, mime)
        }
        val cacheKey = MD5Utils.md5Encode("${book.bookUrl}|$src")
        val cacheFile = File(ServerRuntime.paths.imageCacheDir, "$cacheKey.bin")
        if (cacheFile.isFile && cacheFile.length() > 0) {
            val bytes = cacheFile.readBytes()
            return ImagePayload(bytes, detectImageMime(bytes, src))
        }
        if (!src.isAbsUrl()) return null
        return runCatching {
            val analyzeUrl = AnalyzeUrl(src, source = bookSource, ruleData = book)
            var bytes = analyzeUrl.getByteArrayAwait()
            val decodeJs = bookSource?.getContentRule()?.imageDecode
            if (!decodeJs.isNullOrBlank() && bytes.isNotEmpty()) {
                val bindings = buildScriptBindings { b ->
                    b["java"] = bookSource
                    b["source"] = bookSource
                    b["book"] = book
                    b["src"] = src
                    b["result"] = bytes
                }
                val decoded = RhinoScriptEngine.eval(decodeJs, RhinoScriptEngine.getRuntimeScope(bindings))
                if (decoded is ByteArray) bytes = decoded
            }
            if (bytes.isNotEmpty()) {
                cacheFile.writeBytes(bytes)
                ImagePayload(bytes, detectImageMime(bytes, src))
            } else null
        }.getOrNull()
    }

    private fun detectImageMime(bytes: ByteArray, hint: String): String {
        if (bytes.size >= 4) {
            if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte()) return "image/png"
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) return "image/jpeg"
            if (bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() && bytes[2] == 0x46.toByte()) return "image/gif"
            if (bytes.size >= 12 &&
                bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() &&
                bytes[8] == 0x57.toByte() && bytes[9] == 0x45.toByte()
            ) return "image/webp"
        }
        return when (hint.substringBefore('?').substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            else -> "image/jpeg"
        }
    }
}
