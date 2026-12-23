package io.legado.server

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.ReadRecord
import io.legado.app.data.entities.ReadRecordDetail
import io.legado.app.data.entities.ReadRecordSession
import io.legado.app.utils.GSON
import io.legado.server.auth.AuthManager
import io.legado.server.config.ExternalWebDavConfig
import io.legado.server.config.ServerConfig
import io.legado.server.config.ServerRuntime
import io.legado.server.data.AppDbHolder
import io.legado.server.data.appDb
import io.legado.server.sync.BackupImportExportService
import io.legado.server.sync.HomeDashboardPrefs
import io.legado.server.sync.ProgressSyncCoordinator
import io.legado.server.sync.ReadingStatsService
import io.legado.server.web.legadoServerModule
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class AuthPasswordChangeAndStatsTest {

    private fun initEnv(tempDir: File, resetPassword: Boolean = false): ServerConfig {
        val cfg = ServerConfig(
            dataDir = tempDir,
            authEnabled = true,
            authUsername = "admin",
            authPassword = "initial-password",
            authResetPassword = resetPassword,
            authSecret = "test-secret-0123456789abcdef0123456789abcdef",
            webDavServerEnabled = true,
        )
        ServerRuntime.init(cfg)
        AppDbHolder.init(ServerRuntime.paths.dbFile)
        return cfg
    }

    @Test
    fun `changing password persists across restarts, revokes old tokens, updates WebDAV Basic auth, and supports reset`(@TempDir tempDir: File) = testApplication {
        val cfg = initEnv(tempDir)
        application { legadoServerModule(cfg) }

        // 1. Login with initial password
        val loginRes = client.post("/api/server/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"username":"admin","password":"initial-password"}""")
        }
        assertEquals(HttpStatusCode.OK, loginRes.status)
        val oldToken = Regex(""""token"\s*:\s*"([^"]+)"""").find(loginRes.bodyAsText())!!.groupValues[1]

        // 2. Unauthenticated password change is rejected
        val unauthChange = client.post("/api/server/auth/changePassword") {
            contentType(ContentType.Application.Json)
            setBody("""{"currentPassword":"initial-password","newPassword":"new-strong-password"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, unauthChange.status)

        // 3. Wrong current password is rejected
        val wrongOld = client.post("/api/server/auth/changePassword") {
            header(HttpHeaders.Authorization, "Bearer $oldToken")
            contentType(ContentType.Application.Json)
            setBody("""{"currentPassword":"wrong-pass","newPassword":"new-strong-password"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, wrongOld.status)

        // 4. Valid password change succeeds and issues fresh token
        val okChange = client.post("/api/server/auth/changePassword") {
            header(HttpHeaders.Authorization, "Bearer $oldToken")
            contentType(ContentType.Application.Json)
            setBody("""{"currentPassword":"initial-password","newPassword":"new-strong-password","newUsername":"reader"}""")
        }
        assertEquals(HttpStatusCode.OK, okChange.status)
        val newToken = Regex(""""token"\s*:\s*"([^"]+)"""").find(okChange.bodyAsText())!!.groupValues[1]
        assertNotEquals(oldToken, newToken)

        // 5. Old token is immediately invalidated!
        val staleAccess = client.get("/getBookshelf") {
            header(HttpHeaders.Authorization, "Bearer $oldToken")
        }
        assertEquals(HttpStatusCode.Unauthorized, staleAccess.status)

        // 6. Fresh token accesses protected API cleanly
        val freshAccess = client.get("/getBookshelf") {
            header(HttpHeaders.Authorization, "Bearer $newToken")
        }
        assertEquals(HttpStatusCode.OK, freshAccess.status)

        // 7. Built-in WebDAV immediately rejects old credentials and accepts new credentials
        val oldBasic = "Basic " + Base64.getEncoder().encodeToString("admin:initial-password".toByteArray())
        val newBasic = "Basic " + Base64.getEncoder().encodeToString("reader:new-strong-password".toByteArray())
        val oldDav = client.request("/dav/") {
            method = HttpMethod("PROPFIND")
            header(HttpHeaders.Authorization, oldBasic)
        }
        assertEquals(HttpStatusCode.Unauthorized, oldDav.status)

        val newDav = client.request("/dav/") {
            method = HttpMethod("PROPFIND")
            header(HttpHeaders.Authorization, newBasic)
        }
        assertEquals(HttpStatusCode.MultiStatus, newDav.status)

        // 8. Simulate container restart: new AuthManager loads persisted PBKDF2 hash from SQLite
        val restartedAuth = AuthManager(cfg)
        assertEquals("reader", restartedAuth.activeUsername)
        assertTrue(restartedAuth.verifyCredentials("reader", "new-strong-password"))
        assertFalse(restartedAuth.verifyCredentials("admin", "initial-password"))

        // 9. Emergency reset via AUTH_RESET_PASSWORD=true restores env credentials
        val resetAuth = AuthManager(cfg.copy(authResetPassword = true))
        assertEquals("admin", resetAuth.activeUsername)
        assertTrue(resetAuth.verifyCredentials("admin", "initial-password"))
        assertFalse(resetAuth.verifyCredentials("reader", "new-strong-password"))
    }

    @Test
    fun `reading stats heartbeat clamps spikes, tracks daily goal, and aggregates dashboard`(@TempDir tempDir: File) = testApplication {
        val cfg = initEnv(tempDir)
        application { legadoServerModule(cfg) }

        appDb.bookDao.upsert(
            Book(
                bookUrl = "https://example.com/b1",
                origin = "https://example.com",
                originName = "测试源",
                name = "测试小说一",
                author = "作者甲",
                durChapterIndex = 9,
                durChapterPos = 200,
                durChapterTitle = "第十章",
                durChapterTime = 1_700_000_200_000L,
                totalChapterNum = 100,
            ),
            Book(
                bookUrl = "https://example.com/b2",
                origin = "loc_book",
                originName = "未读.txt",
                name = "未读书籍",
                author = "作者乙",
                durChapterIndex = 0,
                durChapterPos = 0,
                durChapterTime = 0L,
                totalChapterNum = 50,
            ),
        )

        val basic = "Basic " + Base64.getEncoder().encodeToString("admin:initial-password".toByteArray())

        // Oversized heartbeat (e.g. tab left sleeping for 1 hour) gets clamped to 120s
        val hbRes = client.post("/api/server/home/heartbeat") {
            header(HttpHeaders.Authorization, basic)
            contentType(ContentType.Application.Json)
            setBody("""{"durationMs":3600000}""")
        }
        assertEquals(HttpStatusCode.OK, hbRes.status)
        assertTrue(hbRes.bodyAsText().contains("120000"))

        // Update daily reading goal
        val goalRes = client.post("/api/server/home/goal") {
            header(HttpHeaders.Authorization, basic)
            contentType(ContentType.Application.Json)
            setBody("""{"minutes":45}""")
        }
        assertEquals(HttpStatusCode.OK, goalRes.status)
        assertEquals(45, ReadingStatsService.getDailyGoalMinutes())

        // Save dashboard preferences
        val savedPrefs = ReadingStatsService.saveHomePrefs(
            HomeDashboardPrefs(
                headerStyle = "diagonal",
                visibleSections = listOf("recentBook", "dailyGoal", "invalidSection"),
            )
        )
        assertEquals("diagonal", savedPrefs.headerStyle)
        assertEquals(listOf("recentBook", "dailyGoal"), savedPrefs.visibleSections)

        // Fetch full dashboard payload
        val dashRes = client.get("/api/server/home/dashboard") {
            header(HttpHeaders.Authorization, basic)
        }
        assertEquals(HttpStatusCode.OK, dashRes.status)
        val body = dashRes.bodyAsText()
        assertTrue(body.contains(""""totalBooks":2"""))
        assertTrue(body.contains(""""totalReadBooks":1"""))
        assertTrue(body.contains(""""dailyGoalMinutes":45"""))
        assertTrue(body.contains(""""todayReadTimeMillis":120000"""))
        assertTrue(body.contains(""""headerStyle":"diagonal""""))
    }

    @Test
    fun `readRecord backup sync is idempotent and partial sync toggles preserve credentials`(@TempDir tempDir: File) = testApplication {
        val cfg = initEnv(tempDir)
        application { legadoServerModule(cfg) }

        val basic = "Basic " + Base64.getEncoder().encodeToString("admin:initial-password".toByteArray())
        val today = LocalDate.now().toString()

        // 1. Seed external WebDAV config and verify partial toggle update preserves credentials
        ProgressSyncCoordinator.saveExternalConfig(
            ExternalWebDavConfig(
                url = "https://dav.jianguoyun.com/dav/",
                account = "user@example.com",
                password = "secret-app-password",
                dir = "legado",
                syncBookProgress = true,
                autoSyncBackup = true,
                autoSyncReadRecord = true,
            )
        )
        val toggleRes = client.post("/api/server/sync/config") {
            header(HttpHeaders.Authorization, basic)
            contentType(ContentType.Application.Json)
            setBody("""{"autoSyncBackup":false}""")
        }
        assertEquals(HttpStatusCode.OK, toggleRes.status)
        assertFalse(ServerRuntime.externalWebDavConfig.autoSyncBackup)
        assertTrue(ServerRuntime.externalWebDavConfig.autoSyncReadRecord)
        assertEquals("secret-app-password", ServerRuntime.externalWebDavConfig.password)
        assertEquals("user@example.com", ServerRuntime.externalWebDavConfig.account)

        // 2. Import backup ZIP containing Android ReadRecord + Detail + Session
        val zipBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                fun add(name: String, json: String) {
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(json.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
                add(
                    "readRecord.json",
                    GSON.toJson(
                        listOf(
                            ReadRecord(deviceId = "android-1", bookName = "诡秘之主", bookAuthor = "爱潜水的乌贼", readTime = 3_600_000L, lastRead = 1000L),
                            ReadRecord(deviceId = "android-1", bookName = "凡人修仙传", bookAuthor = "忘语", readTime = 7_200_000L, lastRead = 2000L),
                        )
                    ),
                )
                add(
                    "readRecordDetail.json",
                    GSON.toJson(
                        listOf(
                            ReadRecordDetail(deviceId = "android-1", bookName = "诡秘之主", bookAuthor = "爱潜水的乌贼", date = today, readTime = 1_800_000L, firstReadTime = 100L, lastReadTime = 200L),
                        )
                    ),
                )
                add(
                    "readRecordSession.json",
                    GSON.toJson(
                        listOf(
                            ReadRecordSession(id = 1, deviceId = "android-1", bookName = "诡秘之主", bookAuthor = "爱潜水的乌贼", startTime = 100L, endTime = 1000L, words = 5),
                        )
                    ),
                )
            }
            baos.toByteArray()
        }

        val s1 = BackupImportExportService.importBackupZip(zipBytes.inputStream(), includeReadRecord = true)
        assertEquals(2, s1.readRecordsImported)
        // Re-importing the exact same backup must be idempotent (0 new / no double-count!)
        val s2 = BackupImportExportService.importBackupZip(zipBytes.inputStream(), includeReadRecord = true)
        assertEquals(0, s2.readRecordsImported)
        assertEquals(10_800_000L, appDb.readRecordDao.getTotalReadTimeMillis())
        assertEquals(1_800_000L, appDb.readRecordDao.getReadTimeByDate(today))
        assertEquals(1, appDb.readRecordDao.allSession.size)

        // 3. Web heartbeat on a book adds to ReadRecord and exports cleanly into backup.zip
        appDb.bookDao.upsert(Book(bookUrl = "https://example.com/gm", name = "诡秘之主", author = "爱潜水的乌贼", durChapterIndex = 12))
        val (todayAfter, totalAfter) = ReadingStatsService.recordHeartbeat(30_000L, "https://example.com/gm")
        assertEquals(1_830_000L, todayAfter)
        assertEquals(10_830_000L, totalAfter)

        val exported = BackupImportExportService.exportBackupZipBytes(includeReadRecord = true)
        val entryNames = mutableSetOf<String>()
        ZipInputStream(exported.inputStream()).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                entryNames.add(e.name)
                e = zis.nextEntry
            }
        }
        assertTrue("readRecord.json" in entryNames)
        assertTrue("readRecordDetail.json" in entryNames)
        assertTrue("readRecordSession.json" in entryNames)
    }
}
