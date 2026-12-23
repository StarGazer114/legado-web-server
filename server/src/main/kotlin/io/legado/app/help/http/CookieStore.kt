package io.legado.app.help.http

import io.legado.app.data.entities.Cookie
import io.legado.app.utils.NetworkUtils
import io.legado.server.data.appDb
import okhttp3.Response
import java.util.concurrent.ConcurrentHashMap

@Suppress("unused")
object CookieStore {
    private val memoryCookies = ConcurrentHashMap<String, String>()

    fun setCookie(url: String, cookie: String?) {
        val domain = NetworkUtils.getSubDomain(url)
        if (cookie.isNullOrBlank()) {
            removeCookie(domain)
            return
        }
        memoryCookies[domain] = cookie
        runCatching { appDb.cookieDao.insert(Cookie(domain, cookie)) }
    }

    fun replaceCookie(url: String, cookie: String) {
        if (url.isBlank() || cookie.isBlank()) return
        val old = getCookie(url)
        val merged = CookieManager.mergeCookies(old, cookie) ?: cookie
        setCookie(url, merged)
    }

    fun getCookie(url: String): String {
        val domain = NetworkUtils.getSubDomain(url)
        memoryCookies[domain]?.let { return it }
        val dbCookie = runCatching { appDb.cookieDao.get(domain)?.cookie }.getOrNull().orEmpty()
        if (dbCookie.isNotEmpty()) memoryCookies[domain] = dbCookie
        return dbCookie
    }

    fun getKey(url: String, key: String): String {
        val cookie = getCookie(url)
        return CookieManager.cookieToMap(cookie)[key] ?: ""
    }

    fun removeCookie(url: String) {
        val domain = NetworkUtils.getSubDomain(url)
        memoryCookies.remove(domain)
        runCatching { appDb.cookieDao.delete(domain) }
    }

    fun cookieToMap(cookie: String): MutableMap<String, String> = CookieManager.cookieToMap(cookie)
    fun mapToCookie(cookieMap: Map<String, String>?): String? = CookieManager.mapToCookie(cookieMap)
    fun mergeCookies(vararg cookies: String?): String? = CookieManager.mergeCookies(*cookies)
}

object CookieManager {
    const val cookieJarHeader = "Legado-CookieJar"

    fun cookieToMap(cookie: String?): MutableMap<String, String> {
        val map = LinkedHashMap<String, String>()
        if (cookie.isNullOrBlank()) return map
        cookie.split(";").forEach { item ->
            val trimmed = item.trim()
            val idx = trimmed.indexOf('=')
            if (idx > 0) {
                val k = trimmed.substring(0, idx).trim()
                val v = trimmed.substring(idx + 1).trim()
                if (k.isNotEmpty()) map[k] = v
            }
        }
        return map
    }

    fun mapToCookie(cookieMap: Map<String, String>?): String? {
        if (cookieMap.isNullOrEmpty()) return null
        return cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun mergeCookies(vararg cookies: String?): String? {
        val merged = LinkedHashMap<String, String>()
        cookies.forEach { raw ->
            if (!raw.isNullOrBlank()) {
                merged.putAll(cookieToMap(raw))
            }
        }
        return mapToCookie(merged)
    }

    fun saveResponseCookies(url: String, response: Response) {
        val setCookies = response.headers("Set-Cookie")
        if (setCookies.isEmpty()) return
        val pairs = setCookies.mapNotNull { header ->
            header.substringBefore(';').trim().takeIf { it.contains('=') }
        }
        if (pairs.isNotEmpty()) {
            CookieStore.replaceCookie(url, pairs.joinToString("; "))
        }
    }
}
