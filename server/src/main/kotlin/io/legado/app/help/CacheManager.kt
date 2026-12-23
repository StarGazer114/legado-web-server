package io.legado.app.help

import io.legado.app.data.entities.Cache
import io.legado.app.utils.GSON
import io.legado.server.data.appDb
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

@Suppress("unused")
object CacheManager {
    private val memoryCache = ConcurrentHashMap<String, Any>()

    fun put(key: String, value: Any, saveTime: Int = 0) {
        val deadline = if (saveTime == 0) 0L else System.currentTimeMillis() + saveTime * 1000L
        val str = when (value) {
            is String -> value
            is ByteArray -> String(value, Charsets.UTF_8)
            else -> GSON.toJson(value)
        }
        val cache = Cache(key, str, deadline)
        putMemory(key, str)
        appDb.cacheDao.insert(cache)
    }

    fun putMemory(key: String, value: Any) {
        memoryCache[key] = value
    }

    fun getFromMemory(key: String): Any? = memoryCache[key]

    fun deleteMemory(key: String) {
        memoryCache.remove(key)
    }

    fun get(key: String): String? {
        return appDb.cacheDao.get(key)
    }

    fun getInt(key: String): Int? = get(key)?.toIntOrNull()
    fun getLong(key: String): Long? = get(key)?.toLongOrNull()
    fun getDouble(key: String): Double? = get(key)?.toDoubleOrNull()
    fun getFloat(key: String): Float? = get(key)?.toFloatOrNull()
    fun getByteArray(key: String): ByteArray? = get(key)?.toByteArray(Charsets.UTF_8)

    fun putFile(key: String, value: String, saveTime: Int = 0) {
        put(key, value, saveTime)
    }

    fun getFile(key: String): String? = get(key)

    fun delete(key: String) {
        memoryCache.remove(key)
        appDb.cacheDao.delete(key)
    }

    fun clearMemory() {
        memoryCache.clear()
    }
}
