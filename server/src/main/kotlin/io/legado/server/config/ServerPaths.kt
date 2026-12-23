package io.legado.server.config

import java.io.File

class ServerPaths(val rootDir: File) {
    val dbDir: File = File(rootDir, "db")
    val dbFile: File = File(dbDir, "legado.db")
    val booksDir: File = File(rootDir, "books")
    val fontsDir: File = File(rootDir, "fonts")
    val cacheDir: File = File(rootDir, "cache")
    val chapterCacheDir: File = File(cacheDir, "chapters")
    val imageCacheDir: File = File(cacheDir, "images")
    val coverCacheDir: File = File(cacheDir, "covers")
    val ruleDataDir: File = File(cacheDir, "ruleData")
    val tempDir: File = File(cacheDir, "tmp")
    val webDavRootDir: File = File(rootDir, "webdav")

    fun ensureAll() {
        listOf(
            rootDir,
            dbDir,
            booksDir,
            fontsDir,
            cacheDir,
            chapterCacheDir,
            imageCacheDir,
            coverCacheDir,
            ruleDataDir,
            tempDir,
            webDavRootDir,
        ).forEach { it.mkdirs() }
    }
}

object ServerRuntime {
    @Volatile
    lateinit var config: ServerConfig

    @Volatile
    lateinit var paths: ServerPaths

    @Volatile
    var externalWebDavConfig: ExternalWebDavConfig = ExternalWebDavConfig()

    fun init(config: ServerConfig) {
        this.config = config
        this.paths = ServerPaths(config.dataDir).also { it.ensureAll() }
        this.externalWebDavConfig = config.externalWebDav
    }
}
