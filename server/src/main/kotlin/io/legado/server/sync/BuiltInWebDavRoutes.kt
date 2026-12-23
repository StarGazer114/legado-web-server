package io.legado.server.sync

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.legado.app.constant.AppLog
import io.legado.app.utils.UrlUtil
import io.legado.server.auth.AuthManager
import io.legado.server.config.ServerRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val HTTP_PROPFIND = HttpMethod("PROPFIND")
private val HTTP_MKCOL = HttpMethod("MKCOL")
private val HTTP_MOVE = HttpMethod("MOVE")
private val HTTP_COPY = HttpMethod("COPY")
private val RFC1123 = DateTimeFormatter.RFC_1123_DATE_TIME.withZone(ZoneOffset.UTC)
private val ISO8601 = DateTimeFormatter.ISO_INSTANT

fun Route.builtInWebDavRoutes(authManager: AuthManager) {
    if (!ServerRuntime.config.webDavServerEnabled) return

    // Pre-create default subdir structure so clients can inspect immediately
    val defaultSub = ServerRuntime.config.webDavDefaultDir.trim().trim('/')
    val root = ServerRuntime.paths.webDavRootDir
    root.mkdirs()
    if (defaultSub.isNotEmpty()) {
        File(root, "$defaultSub/bookProgress").mkdirs()
        File(root, "$defaultSub/books").mkdirs()
    } else {
        File(root, "bookProgress").mkdirs()
        File(root, "books").mkdirs()
    }

    route("/dav") {
        handleWebDavRequest(authManager, "")
    }
    route("/dav/{path...}") {
        handleWebDavRequest(authManager, null)
    }
}

private fun Route.handleWebDavRequest(authManager: AuthManager, fixedRelPath: String?) {
    handle {
        // Basic Auth (or session cookie) required when auth is enabled
        if (authManager.isEnabled) {
            val authHeader = call.request.header(HttpHeaders.Authorization)
            val ok = authManager.verifyBasicHeader(authHeader) || authManager.isCallAuthenticated(call)
            if (!ok) {
                call.response.header(HttpHeaders.WWWAuthenticate, "Basic realm=\"LegadoWebDAV\"")
                call.respond(HttpStatusCode.Unauthorized, "WebDAV authentication required")
                return@handle
            }
        }

        val rawReqPath = call.request.path()
        val relPath = fixedRelPath ?: rawReqPath.removePrefix("/dav").trimStart('/')
        val decodedRelPath = decodeRelativePath(relPath)
        val rootCanonical = ServerRuntime.paths.webDavRootDir.canonicalFile
        val targetFile = if (decodedRelPath.isEmpty()) {
            rootCanonical
        } else {
            File(rootCanonical, decodedRelPath).canonicalFile
        }
        if (!targetFile.path.startsWith(rootCanonical.path)) {
            call.respond(HttpStatusCode.Forbidden, "Invalid path")
            return@handle
        }

        when (call.request.httpMethod) {
            HttpMethod.Options -> {
                call.response.header("DAV", "1, 2")
                call.response.header("Allow", "OPTIONS, GET, HEAD, PUT, DELETE, PROPFIND, MKCOL, MOVE, COPY")
                call.response.header("MS-Author-Via", "DAV")
                call.respond(HttpStatusCode.OK)
            }

            HTTP_MKCOL -> {
                if (targetFile.exists()) {
                    call.respond(HttpStatusCode.MethodNotAllowed)
                } else {
                    targetFile.mkdirs()
                    call.respond(HttpStatusCode.Created)
                }
            }

            HTTP_PROPFIND -> {
                if (!targetFile.exists()) {
                    call.respond(HttpStatusCode.NotFound)
                    return@handle
                }
                val depth = call.request.header("Depth")?.trim()?.lowercase() ?: "1"
                val xml = buildMultiStatusXml(rootCanonical, targetFile, includeChildren = depth != "0")
                call.respondText(
                    text = xml,
                    contentType = ContentType.Application.Xml.withCharset(StandardCharsets.UTF_8),
                    status = HttpStatusCode.MultiStatus,
                )
            }

            HttpMethod.Head -> {
                if (!targetFile.exists()) {
                    call.respond(HttpStatusCode.NotFound)
                    return@handle
                }
                call.response.header(HttpHeaders.LastModified, RFC1123.format(Instant.ofEpochMilli(targetFile.lastModified())))
                if (targetFile.isFile) {
                    call.response.header(HttpHeaders.ContentLength, targetFile.length().toString())
                }
                call.respond(HttpStatusCode.OK)
            }

            HttpMethod.Get -> {
                if (!targetFile.exists()) {
                    call.respond(HttpStatusCode.NotFound)
                    return@handle
                }
                if (targetFile.isDirectory) {
                    val xml = buildMultiStatusXml(rootCanonical, targetFile, includeChildren = true)
                    call.respondText(xml, ContentType.Application.Xml.withCharset(StandardCharsets.UTF_8))
                    return@handle
                }
                call.response.header(HttpHeaders.LastModified, RFC1123.format(Instant.ofEpochMilli(targetFile.lastModified())))
                val mime = guessContentType(targetFile.name)
                call.respondBytes(withContext(Dispatchers.IO) { targetFile.readBytes() }, mime)
            }

            HttpMethod.Put -> {
                val existed = targetFile.exists()
                val bytes = call.receive<ByteArray>()
                withContext(Dispatchers.IO) {
                    targetFile.parentFile?.mkdirs()
                    targetFile.writeBytes(bytes)
                }
                val now = System.currentTimeMillis()
                targetFile.setLastModified(now)
                handlePutSyncHooks(rootCanonical, targetFile, bytes, now)
                call.respond(if (existed) HttpStatusCode.NoContent else HttpStatusCode.Created)
            }

            HttpMethod.Delete -> {
                if (!targetFile.exists()) {
                    call.respond(HttpStatusCode.NotFound)
                    return@handle
                }
                if (targetFile == rootCanonical) {
                    call.respond(HttpStatusCode.Forbidden)
                    return@handle
                }
                withContext(Dispatchers.IO) { targetFile.deleteRecursively() }
                call.respond(HttpStatusCode.NoContent)
            }

            HTTP_MOVE, HTTP_COPY -> {
                val destHeader = call.request.header("Destination")
                if (destHeader.isNullOrBlank() || !targetFile.exists()) {
                    call.respond(HttpStatusCode.BadRequest)
                    return@handle
                }
                val destPath = runCatching { java.net.URI(destHeader).rawPath }.getOrDefault(destHeader)
                val destRel = decodeRelativePath(destPath.removePrefix("/dav").trimStart('/'))
                val destFile = File(rootCanonical, destRel).canonicalFile
                if (!destFile.path.startsWith(rootCanonical.path)) {
                    call.respond(HttpStatusCode.Forbidden)
                    return@handle
                }
                withContext(Dispatchers.IO) {
                    destFile.parentFile?.mkdirs()
                    if (call.request.httpMethod == HTTP_MOVE) {
                        targetFile.copyRecursively(destFile, overwrite = true)
                        targetFile.deleteRecursively()
                    } else {
                        targetFile.copyRecursively(destFile, overwrite = true)
                    }
                }
                call.respond(HttpStatusCode.Created)
            }

            else -> call.respond(HttpStatusCode.MethodNotAllowed)
        }
    }
}

private suspend fun handlePutSyncHooks(
    rootCanonical: File,
    file: File,
    bytes: ByteArray,
    nowMs: Long,
) {
    val rel = file.relativeTo(rootCanonical).invariantSeparatorsPath
    val segments = rel.split('/').filter { it.isNotEmpty() }
    // Case 1: .../bookProgress/<name>_<author>.json
    if (segments.size >= 2 && segments[segments.size - 2] == "bookProgress" && file.name.endsWith(".json", ignoreCase = true)) {
        val subDir = segments.dropLast(2).joinToString("/")
        ProgressSyncCoordinator.recordBuiltInSubDir(subDir)
        val json = String(bytes, StandardCharsets.UTF_8)
        runCatching {
            ProgressSyncCoordinator.onBuiltInWebDavProgressUploaded(json, nowMs)
        }.onFailure { AppLog.put("解析 WebDAV 进度上传失败: ${it.message}", it) }
        return
    }
    // Case 2: .../backup*.zip
    if (file.name.startsWith("backup", ignoreCase = true) && file.name.endsWith(".zip", ignoreCase = true)) {
        val subDir = segments.dropLast(1).joinToString("/")
        ProgressSyncCoordinator.recordBuiltInSubDir(subDir)
        if (ServerRuntime.config.webDavAutoImportBackup) {
            withContext(Dispatchers.IO) {
                runCatching {
                    BackupImportExportService.importBackupZip(bytes.inputStream())
                }.onFailure { AppLog.put("自动导入 WebDAV 备份包失败: ${it.message}", it) }
            }
        }
    }
}

private fun buildMultiStatusXml(rootCanonical: File, target: File, includeChildren: Boolean): String {
    val sb = StringBuilder()
    sb.append("""<?xml version="1.0" encoding="utf-8"?>""")
    sb.append("""<D:multistatus xmlns:D="DAV:">""")
    appendResponseEntry(sb, rootCanonical, target)
    if (includeChildren && target.isDirectory) {
        target.listFiles()?.sortedBy { it.name }?.forEach { child ->
            appendResponseEntry(sb, rootCanonical, child)
        }
    }
    sb.append("</D:multistatus>")
    return sb.toString()
}

private fun appendResponseEntry(sb: StringBuilder, rootCanonical: File, file: File) {
    val rel = if (file == rootCanonical) "" else file.relativeTo(rootCanonical).invariantSeparatorsPath
    val encodedRel = if (rel.isEmpty()) "" else rel.split('/').joinToString("/") { UrlUtil.replaceReservedChar(it) }
    val href = buildString {
        append("/dav/")
        if (encodedRel.isNotEmpty()) {
            append(encodedRel)
            if (file.isDirectory) append("/")
        }
    }
    val displayName = if (file == rootCanonical) "dav" else file.name
    val lastMod = RFC1123.format(Instant.ofEpochMilli(file.lastModified().coerceAtLeast(1000L)))
    val created = ISO8601.format(Instant.ofEpochMilli(file.lastModified().coerceAtLeast(1000L)))

    sb.append("<D:response>")
    sb.append("<D:href>").append(xmlEscape(href)).append("</D:href>")
    sb.append("<D:propstat><D:prop>")
    sb.append("<D:displayname>").append(xmlEscape(displayName)).append("</D:displayname>")
    if (file.isDirectory) {
        sb.append("<D:resourcetype><D:collection/></D:resourcetype>")
        sb.append("<D:getcontenttype>httpd/unix-directory</D:getcontenttype>")
    } else {
        sb.append("<D:resourcetype/>")
        sb.append("<D:getcontentlength>").append(file.length()).append("</D:getcontentlength>")
        sb.append("<D:getcontenttype>").append(guessContentType(file.name)).append("</D:getcontenttype>")
    }
    sb.append("<D:creationdate>").append(created).append("</D:creationdate>")
    sb.append("<D:getlastmodified>").append(lastMod).append("</D:getlastmodified>")
    sb.append("</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat>")
    sb.append("</D:response>")
}

private fun decodeRelativePath(raw: String): String {
    if (raw.isEmpty()) return ""
    return raw.split('/').filter { it.isNotEmpty() }.joinToString("/") { seg ->
        runCatching { URLDecoder.decode(seg.replace("+", "%2B"), StandardCharsets.UTF_8) }.getOrDefault(seg)
    }
}

private fun xmlEscape(s: String): String =
    s.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

private fun guessContentType(name: String): ContentType = when (name.substringAfterLast('.', "").lowercase()) {
    "json" -> ContentType.Application.Json
    "zip" -> ContentType.Application.Zip
    "txt" -> ContentType.Text.Plain
    "xml" -> ContentType.Application.Xml
    "epub" -> ContentType("application", "epub+zip")
    "png" -> ContentType.Image.PNG
    "jpg", "jpeg" -> ContentType.Image.JPEG
    "webp" -> ContentType("image", "webp")
    else -> ContentType.Application.OctetStream
}
