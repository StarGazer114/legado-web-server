package io.legado.server.config

import java.io.File
import java.security.SecureRandom
import java.util.Base64

data class ExternalWebDavConfig(
    val url: String = "",
    val account: String = "",
    val password: String = "",
    val dir: String = "legado",
    val syncBookProgress: Boolean = true,
    val syncBookProgressPlus: Boolean = true,
    val autoSyncBackup: Boolean = true,
    val autoSyncReadRecord: Boolean = true,
    val syncIntervalSeconds: Long = 300,
) {
    val isConfigured: Boolean
        get() = url.isNotBlank() && account.isNotBlank() && password.isNotBlank()
}

data class ServerConfig(
    val host: String = "0.0.0.0",
    val port: Int = 1122,
    val legacyWsPort: Int = 0, // > 0 enables secondary WS-only listener on port (e.g. 1123) for legacy clients
    val dataDir: File = File("./data"),
    val authEnabled: Boolean = true,
    val authUsername: String = "admin",
    val authPassword: String = "legado123",
    val authResetPassword: Boolean = false,
    val authSecret: String = generateOrLoadSecret(File("./data")),
    val webDavServerEnabled: Boolean = true,
    val webDavAutoImportBackup: Boolean = true,
    val webDavDefaultDir: String = "legado",
    val threadCount: Int = 16,
    val userAgent: String = DEFAULT_USER_AGENT,
    val externalWebDav: ExternalWebDavConfig = ExternalWebDavConfig(),
) {
    companion object {
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"

        fun fromEnv(env: Map<String, String> = System.getenv()): ServerConfig {
            val dataDir = File(env["DATA_DIR"]?.takeIf { it.isNotBlank() } ?: "./data").absoluteFile
            dataDir.mkdirs()
            val port = env["SERVER_PORT"]?.toIntOrNull()?.coerceIn(1, 65535) ?: 1122
            val legacyWsPort = env["LEGACY_WS_PORT"]?.toIntOrNull()?.coerceIn(0, 65535) ?: 0
            val authEnabled = env["AUTH_ENABLED"]?.lowercase()?.let { it != "false" && it != "0" } ?: true
            val authUsername = env["AUTH_USERNAME"]?.takeIf { it.isNotBlank() } ?: "admin"
            val authPassword = env["AUTH_PASSWORD"]?.takeIf { it.isNotBlank() } ?: "legado123"
            val authResetPassword = env["AUTH_RESET_PASSWORD"]?.lowercase()?.let { it == "true" || it == "1" } ?: false
            val authSecret = env["AUTH_TOKEN_SECRET"]?.takeIf { it.isNotBlank() }
                ?: generateOrLoadSecret(dataDir)
            val webDavServerEnabled = env["WEBDAV_SERVER_ENABLED"]?.lowercase()?.let { it != "false" && it != "0" } ?: true
            val webDavAutoImportBackup = env["WEBDAV_AUTO_IMPORT_BACKUP"]?.lowercase()?.let { it != "false" && it != "0" } ?: true
            val webDavDefaultDir = env["WEBDAV_DEFAULT_DIR"]?.trim()?.trim('/') ?: "legado"
            val threadCount = env["THREAD_COUNT"]?.toIntOrNull()?.coerceIn(1, 64) ?: 16
            val userAgent = env["USER_AGENT"]?.takeIf { it.isNotBlank() } ?: DEFAULT_USER_AGENT

            val extWebDav = ExternalWebDavConfig(
                url = env["EXT_WEBDAV_URL"]?.trim().orEmpty(),
                account = env["EXT_WEBDAV_ACCOUNT"]?.trim().orEmpty(),
                password = env["EXT_WEBDAV_PASSWORD"].orEmpty(),
                dir = env["EXT_WEBDAV_DIR"]?.trim()?.trim('/') ?: "legado",
                syncBookProgress = env["EXT_WEBDAV_SYNC_PROGRESS"]?.lowercase()?.let { it != "false" && it != "0" } ?: true,
                syncBookProgressPlus = env["EXT_WEBDAV_SYNC_PROGRESS_PLUS"]?.lowercase()?.let { it != "false" && it != "0" } ?: true,
                autoSyncBackup = env["EXT_WEBDAV_AUTO_SYNC_BACKUP"]?.lowercase()?.let { it != "false" && it != "0" } ?: true,
                autoSyncReadRecord = env["EXT_WEBDAV_AUTO_SYNC_READ_RECORD"]?.lowercase()?.let { it != "false" && it != "0" } ?: true,
                syncIntervalSeconds = env["EXT_WEBDAV_SYNC_INTERVAL_SEC"]?.toLongOrNull()?.coerceAtLeast(30) ?: 300,
            )

            return ServerConfig(
                host = env["SERVER_HOST"]?.takeIf { it.isNotBlank() } ?: "0.0.0.0",
                port = port,
                legacyWsPort = legacyWsPort,
                dataDir = dataDir,
                authEnabled = authEnabled,
                authUsername = authUsername,
                authPassword = authPassword,
                authResetPassword = authResetPassword,
                authSecret = authSecret,
                webDavServerEnabled = webDavServerEnabled,
                webDavAutoImportBackup = webDavAutoImportBackup,
                webDavDefaultDir = webDavDefaultDir,
                threadCount = threadCount,
                userAgent = userAgent,
                externalWebDav = extWebDav,
            )
        }

        private fun generateOrLoadSecret(dataDir: File): String {
            dataDir.mkdirs()
            val secretFile = File(dataDir, ".auth_secret")
            if (secretFile.isFile) {
                val existing = secretFile.readText().trim()
                if (existing.length >= 32) return existing
            }
            val bytes = ByteArray(32)
            SecureRandom().nextBytes(bytes)
            val generated = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
            runCatching { secretFile.writeText(generated) }
            return generated
        }
    }
}
