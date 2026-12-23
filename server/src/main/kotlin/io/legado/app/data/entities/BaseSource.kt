package io.legado.app.data.entities

import com.script.ScriptBindings
import com.script.buildScriptBindings
import com.script.rhino.RhinoScriptEngine
import io.legado.app.constant.AppConst
import io.legado.app.constant.AppLog
import io.legado.app.data.entities.rule.RowUi
import io.legado.app.help.CacheManager
import io.legado.app.help.JsExtensions
import io.legado.app.help.crypto.SymmetricCryptoAndroid
import io.legado.app.help.http.CookieStore
import io.legado.app.utils.GSON
import io.legado.app.utils.GSONStrict
import io.legado.app.utils.fromJsonArray
import io.legado.app.utils.fromJsonObject
import io.legado.app.utils.has
import io.legado.server.config.ServerRuntime
import java.util.concurrent.ConcurrentHashMap

@Suppress("unused")
interface BaseSource : JsExtensions {
    var concurrentRate: String?
    var loginUrl: String?
    var loginUi: String?
    var header: String?
    var enabledCookieJar: Boolean?
    var jsLib: String?

    override fun getTag(): String
    fun getKey(): String
    override fun getSource(): BaseSource? = this

    fun getLoginJs(): String? {
        val loginJs = loginUrl
        return when {
            loginJs == null -> null
            loginJs.startsWith("@js:") -> loginJs.substring(4)
            loginJs.startsWith("<js>") -> loginJs.substring(4, loginJs.lastIndexOf("<"))
            else -> loginJs
        }
    }

    fun login() {
        val loginJs = getLoginJs()
        if (!loginJs.isNullOrBlank()) {
            val js = """$loginJs
                if(typeof login=='function'){
                    login.apply(this);
                } else {
                    throw('Function login not implements!!!')
                }
            """.trimIndent()
            evalJS(js)
        }
    }

    fun getHeaderMap(
        userAgent: String = ServerRuntime.config.userAgent,
        hasLoginHeader: Boolean = false
    ) = HashMap<String, String>().apply {
        header?.let {
            try {
                val json = when {
                    it.startsWith("@js:", true) -> evalJS(it.substring(4)).toString()
                    it.startsWith("<js>", true) -> evalJS(
                        it.substring(4, it.lastIndexOf("<"))
                    ).toString()
                    else -> it
                }
                GSONStrict.fromJsonObject<Map<String, String>>(json).getOrNull()?.let { map ->
                    putAll(map)
                } ?: GSON.fromJsonObject<Map<String, String>>(json).getOrNull()?.let { map ->
                    putAll(map)
                }
            } catch (e: Exception) {
                AppLog.put("执行请求头规则出错\n$e", e)
            }
        }
        if (!has(AppConst.UA_NAME, true)) {
            put(AppConst.UA_NAME, userAgent)
        }
        if (hasLoginHeader) {
            getLoginHeaderMap()?.let { putAll(it) }
        }
    }

    fun getLoginHeader(): String? = CacheManager.get("loginHeader_${getKey()}")

    fun getLoginHeaderMap(): Map<String, String>? {
        val cache = getLoginHeader() ?: return null
        return GSON.fromJsonObject<Map<String, String>>(cache).getOrNull()
    }

    fun putLoginHeader(header: String) {
        val headerMap = GSON.fromJsonObject<Map<String, String>>(header).getOrNull()
        val cookie = headerMap?.get("Cookie") ?: headerMap?.get("cookie")
        cookie?.let { CookieStore.replaceCookie(getKey(), it) }
        CacheManager.put("loginHeader_${getKey()}", header)
    }

    fun removeLoginHeader() {
        CacheManager.delete("loginHeader_${getKey()}")
        CookieStore.removeCookie(getKey())
    }

    fun getLoginInfo(): String? {
        return try {
            val key = AppConst.androidId.encodeToByteArray(0, 16)
            val cache = CacheManager.get("userInfo_${getKey()}") ?: return null
            SymmetricCryptoAndroid("AES", key).decryptStr(cache)
        } catch (e: Exception) {
            AppLog.put("获取登录信息出错", e)
            null
        }
    }

    fun getLoginInfoMap(): MutableMap<String, String> {
        val json = getLoginInfo() ?: if (loginUi.isNullOrBlank()) {
            return mutableMapOf()
        } else {
            val loginUiJson = loginUi?.let {
                when {
                    it.startsWith("@js:") -> evalJS("${getLoginJs() ?: ""}\n${it.substring(4)}").toString()
                    it.startsWith("<js>") -> evalJS("${getLoginJs() ?: ""}\n${it.substring(4, it.lastIndexOf("<"))}").toString()
                    else -> it
                }
            }
            val loginInfo = GSON.fromJsonArray<RowUi>(loginUiJson).getOrNull()
                ?.filter { it.type != "button" }
                ?.associate { it.name to (it.default ?: "") }
                ?.takeIf { it.isNotEmpty() }?.also { putLoginInfo(GSON.toJson(it)) }
            return loginInfo?.toMutableMap() ?: mutableMapOf()
        }
        return GSON.fromJsonObject<MutableMap<String, String>>(json).getOrNull() ?: mutableMapOf()
    }

    fun putLoginInfo(info: String): Boolean {
        return try {
            val key = AppConst.androidId.encodeToByteArray(0, 16)
            val encodeStr = SymmetricCryptoAndroid("AES", key).encryptBase64(info)
            CacheManager.put("userInfo_${getKey()}", encodeStr)
            true
        } catch (e: Exception) {
            AppLog.put("保存登录信息出错", e)
            false
        }
    }

    fun removeLoginInfo() {
        CacheManager.delete("userInfo_${getKey()}")
    }

    fun setVariable(variable: String?) {
        if (variable != null) CacheManager.put("sourceVariable_${getKey()}", variable)
        else CacheManager.delete("sourceVariable_${getKey()}")
    }

    fun putVariable(variable: String?) {
        setVariable(variable)
    }

    fun getVariable(): String {
        getTemporaryVariable()?.let { return it }
        return CacheManager.get("sourceVariable_${getKey()}") ?: ""
    }

    fun setTemporaryVariable(variable: String?) {}
    fun getTemporaryVariable(): String? = null

    fun put(key: String, value: String): String {
        CacheManager.put("v_${getKey()}_$key", value)
        return value
    }

    fun get(key: String): String {
        return CacheManager.get("v_${getKey()}_$key") ?: ""
    }

    fun refreshExplore() {
        runCatching {
            io.legado.server.explore.ExploreService.clearKindsCache(getKey())
        }
    }

    fun refreshJSLib() {
        SharedJsLibCache.remove(jsLib)
    }

    fun putConcurrent(value: String) {
        concurrentRate = value
    }

    @Throws(Exception::class)
    fun evalJS(jsStr: String, bindingsConfig: ScriptBindings.() -> Unit = {}): Any? {
        val bindings = buildScriptBindings { b ->
            b["java"] = this
            b["source"] = this
            b["baseUrl"] = getKey()
            b["cookie"] = CookieStore
            b["cache"] = CacheManager
            b.apply(bindingsConfig)
        }
        val scope = RhinoScriptEngine.getRuntimeScope(bindings)
        val libCode = SharedJsLibCache.resolveJsLib(jsLib, this)
        if (!libCode.isNullOrBlank()) {
            RhinoScriptEngine.eval(libCode, scope)
        }
        return RhinoScriptEngine.eval(jsStr, scope)
    }
}

object SharedJsLibCache {
    private val cache = ConcurrentHashMap<String, String>()

    fun resolveJsLib(jsLib: String?, source: BaseSource): String? {
        if (jsLib.isNullOrBlank()) return null
        val trimmed = jsLib.trim()
        // If jsLib is a JSON object mapping name->url, load and concatenate scripts
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            return cache.computeIfAbsent(trimmed) { key ->
                val map = GSON.fromJsonObject<Map<String, String>>(key).getOrNull() ?: return@computeIfAbsent ""
                buildString {
                    map.values.forEach { url ->
                        runCatching {
                            val resp = source.ajax(url)
                            if (!resp.isNullOrBlank()) {
                                append(resp).append("\n")
                            }
                        }
                    }
                }
            }
        }
        return trimmed
    }

    fun remove(jsLib: String?) {
        if (!jsLib.isNullOrBlank()) cache.remove(jsLib.trim())
    }
}
