package io.legado.server.sync

import io.legado.app.utils.UrlUtil
import io.legado.app.utils.normalizeFileName

/**
 * Exact naming contract matching AppWebDav.kt in gedoor/legado and HapeLee/legado-with-MD3.
 */
object ProgressFileNaming {
    fun rawFileName(name: String, author: String): String {
        return "${name}_${author}".normalizeFileName() + ".json"
    }

    fun urlEncodedFileName(name: String, author: String): String {
        return UrlUtil.replaceReservedChar("${name}_${author}".normalizeFileName()) + ".json"
    }
}
