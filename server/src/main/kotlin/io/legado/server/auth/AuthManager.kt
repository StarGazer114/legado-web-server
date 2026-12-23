package io.legado.server.auth

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.legado.app.constant.AppLog
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonObject
import io.legado.server.config.ServerConfig
import io.legado.server.data.AppDbHolder
import io.legado.server.data.appDb
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class AuthOverrideRecord(
    val username: String,
    val salt: String,
    val hash: String,
    val tokenGeneration: Long = 1L,
    val updatedAt: Long = System.currentTimeMillis(),
)

class AuthManager(private val config: ServerConfig) {

    companion object {
        const val SESSION_COOKIE_NAME = "legado_session"
        private const val SETTINGS_KEY_AUTH_OVERRIDE = "auth_override"
        private const val TOKEN_TTL_MS = 30L * 24 * 60 * 60 * 1000 // 30 days
        private const val PBKDF2_ITERATIONS = 100_000
        private const val PBKDF2_KEY_BITS = 256
    }

    private val lock = Any()

    @Volatile
    private var cachedOverride: AuthOverrideRecord? = null

    init {
        if (AppDbHolder.isInitialized) {
            if (config.authResetPassword) {
                runCatching { appDb.settingsDao.delete(SETTINGS_KEY_AUTH_OVERRIDE) }
                AppLog.put("AUTH_RESET_PASSWORD=true: 已清除自定义密码，恢复使用环境变量 AUTH_PASSWORD")
            } else {
                loadOverrideFromDb()
            }
        }
    }

    private fun loadOverrideFromDb(): AuthOverrideRecord? {
        if (!AppDbHolder.isInitialized) return null
        val raw = runCatching { appDb.settingsDao.get(SETTINGS_KEY_AUTH_OVERRIDE) }.getOrNull()
        val parsed = raw?.let { GSON.fromJsonObject<AuthOverrideRecord>(it).getOrNull() }
        cachedOverride = parsed
        return parsed
    }

    private fun activeOverride(): AuthOverrideRecord? {
        return cachedOverride ?: synchronized(lock) {
            cachedOverride ?: loadOverrideFromDb()
        }
    }

    val isEnabled: Boolean get() = config.authEnabled

    val activeUsername: String
        get() = activeOverride()?.username?.takeIf { it.isNotBlank() } ?: config.authUsername

    val hasCustomPassword: Boolean
        get() = activeOverride() != null

    private fun currentGeneration(): Long = activeOverride()?.tokenGeneration ?: 0L

    fun verifyCredentials(username: String, password: String): Boolean {
        if (!config.authEnabled) return true
        val override = activeOverride()
        return if (override != null) {
            constantTimeEquals(username, override.username) &&
                verifyPbkdf2(password, override.salt, override.hash)
        } else {
            constantTimeEquals(username, config.authUsername) &&
                constantTimeEquals(password, config.authPassword)
        }
    }

    /**
     * Changes the admin password (and optionally username), persisting a salted PBKDF2-HMAC-SHA256
     * hash in SQLite and bumping tokenGeneration so all previously issued sessions are revoked.
     */
    fun changePassword(
        currentPassword: String,
        newPassword: String,
        newUsername: String? = null,
    ): Result<Pair<String, String>> = synchronized(lock) {
        if (!config.authEnabled) {
            return Result.failure(IllegalStateException("当前服务端未开启鉴权（AUTH_ENABLED=false）"))
        }
        val currentUser = activeUsername
        if (!verifyCredentials(currentUser, currentPassword)) {
            return Result.failure(IllegalArgumentException("当前密码不正确"))
        }
        if (newPassword.length < 6) {
            return Result.failure(IllegalArgumentException("新密码长度至少为 6 位"))
        }
        if (newPassword.length > 128) {
            return Result.failure(IllegalArgumentException("新密码长度不能超过 128 位"))
        }
        val targetUser = newUsername?.trim()?.takeIf { it.isNotEmpty() } ?: currentUser
        if (targetUser.contains(':') || targetUser.length > 64) {
            return Result.failure(IllegalArgumentException("用户名不能包含冒号且长度不超过 64 字符"))
        }

        val saltBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val saltB64 = Base64.getEncoder().encodeToString(saltBytes)
        val hashB64 = computePbkdf2(newPassword, saltBytes)
        val nextGen = currentGeneration() + 1L
        val record = AuthOverrideRecord(
            username = targetUser,
            salt = saltB64,
            hash = hashB64,
            tokenGeneration = nextGen,
            updatedAt = System.currentTimeMillis(),
        )
        if (AppDbHolder.isInitialized) {
            appDb.settingsDao.put(SETTINGS_KEY_AUTH_OVERRIDE, GSON.toJson(record))
        }
        cachedOverride = record
        AppLog.put("管理密码已更新（账号: $targetUser，令牌代际: $nextGen）")
        val freshToken = issueToken(targetUser)
        Result.success(targetUser to freshToken)
    }

    fun issueToken(username: String = activeUsername): String {
        val exp = System.currentTimeMillis() + TOKEN_TTL_MS
        val gen = currentGeneration()
        val payload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("$username:$gen:$exp".toByteArray(StandardCharsets.UTF_8))
        val sig = sign(payload)
        return "$payload.$sig"
    }

    fun verifyToken(token: String?): Boolean {
        if (!config.authEnabled) return true
        if (token.isNullOrBlank()) return false
        val parts = token.split('.')
        if (parts.size != 2) return false
        val payload = parts[0]
        val providedSig = parts[1]
        val expectedSig = sign(payload)
        if (!constantTimeEquals(providedSig, expectedSig)) return false
        return runCatching {
            val decoded = String(Base64.getUrlDecoder().decode(payload), StandardCharsets.UTF_8)
            val segments = decoded.split(':')
            val now = System.currentTimeMillis()
            val expectedUser = activeUsername
            val expectedGen = currentGeneration()
            when (segments.size) {
                3 -> {
                    val user = segments[0]
                    val gen = segments[1].toLong()
                    val exp = segments[2].toLong()
                    constantTimeEquals(user, expectedUser) && gen == expectedGen && exp > now
                }
                2 -> {
                    // Legacy tokens only stay valid if password has never been rotated (generation == 0)
                    val user = segments[0]
                    val exp = segments[1].toLong()
                    expectedGen == 0L && constantTimeEquals(user, expectedUser) && exp > now
                }
                else -> false
            }
        }.getOrDefault(false)
    }

    fun verifyBasicHeader(authHeader: String?): Boolean {
        if (!config.authEnabled) return true
        if (authHeader.isNullOrBlank() || !authHeader.startsWith("Basic ", ignoreCase = true)) {
            return false
        }
        return runCatching {
            val encoded = authHeader.substring(6).trim()
            val decoded = String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8)
            val idx = decoded.indexOf(':')
            if (idx < 0) return false
            val user = decoded.substring(0, idx)
            val pass = decoded.substring(idx + 1)
            verifyCredentials(user, pass)
        }.getOrDefault(false)
    }

    fun isCallAuthenticated(call: ApplicationCall): Boolean {
        if (!config.authEnabled) return true
        // 1. Cookie (browser, <img>, WebSocket, navigator.sendBeacon)
        val cookieToken = call.request.cookies[SESSION_COOKIE_NAME]
        if (verifyToken(cookieToken)) return true
        // 2. Authorization header (Bearer token or Basic Auth)
        val authHeader = call.request.header(HttpHeaders.Authorization)
        if (!authHeader.isNullOrBlank()) {
            if (authHeader.startsWith("Bearer ", ignoreCase = true)) {
                if (verifyToken(authHeader.substring(7).trim())) return true
            }
            if (authHeader.startsWith("Basic ", ignoreCase = true)) {
                if (verifyBasicHeader(authHeader)) return true
            }
        }
        // 3. Query token fallback for WebSocket clients unable to set headers/cookies
        val queryToken = call.request.queryParameters["token"]
        if (verifyToken(queryToken)) return true
        return false
    }

    private fun computePbkdf2(password: String, salt: ByteArray): String {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS)
        val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val derived = skf.generateSecret(spec).encoded
        spec.clearPassword()
        return Base64.getEncoder().encodeToString(derived)
    }

    private fun verifyPbkdf2(password: String, saltB64: String, expectedHashB64: String): Boolean {
        return runCatching {
            val salt = Base64.getDecoder().decode(saltB64)
            val computed = computePbkdf2(password, salt)
            constantTimeEquals(computed, expectedHashB64)
        }.getOrDefault(false)
    }

    private fun sign(payload: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(config.authSecret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(mac.doFinal(payload.toByteArray(StandardCharsets.UTF_8)))
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(
            a.toByteArray(StandardCharsets.UTF_8),
            b.toByteArray(StandardCharsets.UTF_8),
        )
    }
}
