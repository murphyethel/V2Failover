package com.example

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.CountryExtractor
import com.example.core.FailoverEngine
import com.example.core.GeminiProbeResult
import com.example.core.InstalledAppsProvider
import com.example.core.MultiOutboundBuilder
import com.example.core.ProbeResult
import com.example.core.ProbeService
import com.example.core.SampleConfigProvider
import com.example.core.ServerArchiveManager
import com.example.core.SubscriptionMetadataParser
import com.example.core.TelegramProbeResult
import com.example.core.YouTubeProbeResult
import com.example.ui.components.SubscriptionInfoCard
import android.util.Base64
import java.util.TimeZone
import com.example.data.db.AppDatabase
import com.example.data.db.CustomServerEntity
import com.example.data.db.ProbeLogEntity
import com.example.data.db.SubscriptionEntity
import com.example.data.prefs.AppSettings
import com.example.data.prefs.AppSettingsRepository
import com.example.data.prefs.ArchiveProbeMode
import com.example.data.prefs.SplitTunnelMode
import com.example.data.repository.FailoverRepository
import com.example.data.repository.ImportResult
import com.example.data.repository.MonitorRuntimeState
import com.example.ui.MainUiState
import com.example.ui.screens.ArchiveScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.screens.MonitorScreen
import com.example.ui.screens.ServerSort
import com.example.ui.screens.ServersScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplitTunnelSheet
import com.example.ui.screens.SubscriptionsManagerSheet
import com.example.ui.screens.resolveGitHubReleasesUrl
import com.example.ui.screens.sortServers
import com.example.ui.theme.V2FailoverTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class V2FailoverDataAndUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    // --- 1. Room DB Migration 1 -> 2 ---

    @Test
    fun `database MIGRATION_1_2 preserves existing rows and adds Gemini columns`() {
        val dbName = "migration_test_${System.nanoTime()}.db"
        val factory = FrameworkSQLiteOpenHelperFactory()
        val helper = factory.create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(sqLiteDb: SupportSQLiteDatabase) {
                        sqLiteDb.execSQL("CREATE TABLE IF NOT EXISTS `subscriptions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `url` TEXT, `lastUpdatedMs` INTEGER NOT NULL)")
                        sqLiteDb.execSQL("CREATE TABLE IF NOT EXISTS `custom_servers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `subscriptionId` INTEGER NOT NULL, `remarks` TEXT NOT NULL, `countryCode` TEXT, `countryFlag` TEXT, `routeGroup` TEXT, `protocol` TEXT NOT NULL, `network` TEXT NOT NULL, `networkMode` TEXT, `security` TEXT NOT NULL, `hasFragment` INTEGER NOT NULL, `socksHost` TEXT NOT NULL, `socksPort` INTEGER NOT NULL, `ruDomainsCount` INTEGER NOT NULL, `emptyIpEntriesCount` INTEGER NOT NULL, `rawJson` TEXT NOT NULL, `isActive` INTEGER NOT NULL, `lastYoutubeOk` INTEGER, `lastTelegramOk` INTEGER, `lastYoutubeDetail` TEXT, `lastTelegramDetail` TEXT, `lastTotalLatencyMs` INTEGER, `lastCheckedMs` INTEGER, `bannedUntilMs` INTEGER NOT NULL, `createdAtMs` INTEGER NOT NULL)")
                        sqLiteDb.execSQL("CREATE TABLE IF NOT EXISTS `probe_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestampMs` INTEGER NOT NULL, `eventType` TEXT NOT NULL, `serverRemarks` TEXT NOT NULL, `youtubeOk` INTEGER, `telegramOk` INTEGER, `totalLatencyMs` INTEGER, `details` TEXT NOT NULL)")
                        sqLiteDb.execSQL("INSERT INTO custom_servers (subscriptionId, remarks, protocol, network, security, hasFragment, socksHost, socksPort, ruDomainsCount, emptyIpEntriesCount, rawJson, isActive, bannedUntilMs, createdAtMs) VALUES (1, 'Legacy NL', 'vless', 'xhttp', 'tls', 1, '127.0.0.1', 10808, 0, 0, '{}', 1, 0, 1)")
                        sqLiteDb.execSQL("INSERT INTO probe_logs (timestampMs, eventType, serverRemarks, details) VALUES (1, 'INFO', 'Legacy', 'Migrated OK')")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build()
        )
        val rawDb = helper.writableDatabase
        AppDatabase.MIGRATION_1_2.migrate(rawDb)
        AppDatabase.MIGRATION_2_3.migrate(rawDb)
        AppDatabase.MIGRATION_3_4.migrate(rawDb)
        AppDatabase.MIGRATION_4_5.migrate(rawDb)
        rawDb.execSQL("INSERT INTO subscriptions (name, url, lastUpdatedMs, uploadBytes, downloadBytes, totalBytes, expireAtSec, announce, announceUrl, supportUrl, webPageUrl, updateIntervalHours) VALUES ('PRO1', 'https://example.com', 1, 100, 200, 0, 1803052140, 'Hello', 'https://example.com/renew', 'https://t.me/help', 'https://example.com/web', 12)")
        rawDb.query("SELECT name, uploadBytes, downloadBytes, totalBytes, expireAtSec, announce, updateIntervalHours FROM subscriptions").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("PRO1", c.getString(0))
            assertEquals(100L, c.getLong(1))
            assertEquals(200L, c.getLong(2))
            assertEquals(0L, c.getLong(3))
            assertEquals(1803052140L, c.getLong(4))
            assertEquals("Hello", c.getString(5))
            assertEquals(12, c.getInt(6))
        }
        rawDb.query("SELECT isFavorite FROM custom_servers WHERE remarks = 'Legacy NL'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(0, c.getInt(0))
        }
        rawDb.execSQL("UPDATE custom_servers SET lastGeminiOk = 1, lastGeminiDetail = 'OK [NL]', lastYoutubeLatencyMs = 310, lastTelegramLatencyMs = 140, lastGeminiLatencyMs = 520, isFavorite = 1 WHERE remarks = 'Legacy NL'")
        rawDb.query("SELECT remarks, lastGeminiOk, lastGeminiDetail, lastYoutubeLatencyMs, lastTelegramLatencyMs, lastGeminiLatencyMs, isFavorite FROM custom_servers").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Legacy NL", c.getString(0))
            assertEquals(1, c.getInt(1))
            assertEquals("OK [NL]", c.getString(2))
            assertEquals(310L, c.getLong(3))
            assertEquals(140L, c.getLong(4))
            assertEquals(520L, c.getLong(5))
            assertEquals(1, c.getInt(6))
        }
        rawDb.query("SELECT details, geminiOk FROM probe_logs").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Migrated OK", c.getString(0))
            assertTrue(c.isNull(1))
        }
        helper.close()
        context.deleteDatabase(dbName)
    }

    // --- 2. Room DAOs & FailoverRepository ---

    @Test
    fun `updateGeminiStatus preserves YouTube and Telegram results and latencies`() = runTest {
        val subId = db.subscriptionDao().insert(SubscriptionEntity(name = "Test", url = null, lastUpdatedMs = 1))
        val id = db.customServerDao().insert(sampleServerEntity(subId, "NL #1", "NL", active = true))
        db.customServerDao().updateProbeStatus(
            id = id,
            ytOk = true,
            tgOk = true,
            geminiOk = null,
            ytDetail = "YT OK",
            tgDetail = "TG OK",
            geminiDetail = null,
            ytLatencyMs = 320,
            tgLatencyMs = 110,
            geminiLatencyMs = null,
            latencyMs = 350,
            checkedMs = 10
        )
        db.customServerDao().updateGeminiStatus(
            id = id,
            geminiOk = false,
            geminiDetail = "Геоблок AI [NL]",
            geminiLatencyMs = 480,
            checkedMs = 20
        )

        val updated = db.customServerDao().getAllOnce().first()
        assertEquals(true, updated.lastYoutubeOk)
        assertEquals(true, updated.lastTelegramOk)
        assertEquals(320L, updated.lastYoutubeLatencyMs)
        assertEquals(110L, updated.lastTelegramLatencyMs)
        assertEquals(false, updated.lastGeminiOk)
        assertEquals(480L, updated.lastGeminiLatencyMs)
        assertEquals("Геоблок AI [NL]", updated.lastGeminiDetail)
    }

    @Test
    fun `updateYouTubeStatus and updateTelegramStatus preserve other services results and pings`() = runTest {
        val subId = db.subscriptionDao().insert(SubscriptionEntity(name = "Test", url = null, lastUpdatedMs = 1))
        val id = db.customServerDao().insert(sampleServerEntity(subId, "FI #1", "FI", active = false))
        db.customServerDao().updateProbeStatus(
            id = id,
            ytOk = true,
            tgOk = true,
            geminiOk = true,
            ytDetail = "YT old",
            tgDetail = "TG old",
            geminiDetail = "GM old",
            ytLatencyMs = 300,
            tgLatencyMs = 150,
            geminiLatencyMs = 450,
            latencyMs = 450,
            checkedMs = 10
        )
        db.customServerDao().updateYouTubeStatus(
            id = id,
            ytOk = false,
            ytDetail = "YT timeout",
            ytLatencyMs = 2100,
            checkedMs = 20
        )
        db.customServerDao().updateTelegramStatus(
            id = id,
            tgOk = true,
            tgDetail = "TG fast",
            tgLatencyMs = 80,
            checkedMs = 30
        )

        val updated = db.customServerDao().getAllOnce().first()
        assertEquals(false, updated.lastYoutubeOk)
        assertEquals("YT timeout", updated.lastYoutubeDetail)
        assertEquals(2100L, updated.lastYoutubeLatencyMs)
        assertEquals(true, updated.lastTelegramOk)
        assertEquals("TG fast", updated.lastTelegramDetail)
        assertEquals(80L, updated.lastTelegramLatencyMs)
        assertEquals(true, updated.lastGeminiOk)
        assertEquals("GM old", updated.lastGeminiDetail)
        assertEquals(450L, updated.lastGeminiLatencyMs)
    }

    @Test
    fun `sortServers sorts accurately by YouTube Telegram and Gemini ping`() {
        val fastYt = sampleServerEntity(1, "A", "NL", false).copy(id = 1, lastYoutubeOk = true, lastYoutubeLatencyMs = 120, lastTelegramOk = true, lastTelegramLatencyMs = 400, lastGeminiOk = true, lastGeminiLatencyMs = 900)
        val fastTg = sampleServerEntity(1, "B", "DE", false).copy(id = 2, lastYoutubeOk = true, lastYoutubeLatencyMs = 500, lastTelegramOk = true, lastTelegramLatencyMs = 80, lastGeminiOk = true, lastGeminiLatencyMs = 600)
        val fastGm = sampleServerEntity(1, "C", "FI", false).copy(id = 3, lastYoutubeOk = true, lastYoutubeLatencyMs = 300, lastTelegramOk = true, lastTelegramLatencyMs = 250, lastGeminiOk = true, lastGeminiLatencyMs = 200)
        val failedFast = sampleServerEntity(1, "D", "RU", false).copy(id = 4, lastYoutubeOk = false, lastYoutubeLatencyMs = 50, lastTelegramOk = false, lastTelegramLatencyMs = 40, lastGeminiOk = false, lastGeminiLatencyMs = 60)
        val untested = sampleServerEntity(1, "E", "US", false).copy(id = 5)
        val list = listOf(untested, failedFast, fastTg, fastGm, fastYt)

        assertEquals(listOf("A", "C", "B", "D", "E"), sortServers(list, ServerSort.YOUTUBE_PING, ascending = true).map { it.remarks })
        assertEquals(listOf("B", "C", "A", "D", "E"), sortServers(list, ServerSort.YOUTUBE_PING, ascending = false).map { it.remarks })
        assertEquals(listOf("B", "C", "A", "D", "E"), sortServers(list, ServerSort.TELEGRAM_PING, ascending = true).map { it.remarks })
        assertEquals(listOf("C", "B", "A", "D", "E"), sortServers(list, ServerSort.GEMINI_PING, ascending = true).map { it.remarks })
        assertEquals(listOf("A", "B", "C", "D", "E"), sortServers(list, ServerSort.GEMINI_PING, ascending = false).map { it.remarks })
    }

    @Test
    fun `repository imports sample config switches active and promotes next on delete`() = runTest {
        val settingsRepo = AppSettingsRepository(context)
        val repo = FailoverRepository(context, db, settingsRepo)

        val res = repo.loadUserSampleConfig()
        assertTrue(res is ImportResult.Success)
        assertEquals(1, (res as ImportResult.Success).addedCount)

        val subId = db.subscriptionDao().observeAll().first().first().id
        val secondId = db.customServerDao().insert(sampleServerEntity(subId, "🇩🇪 DE #2", "DE", active = false))
        val all = db.customServerDao().getAllOnce()
        val first = all.first { it.isActive }
        val second = all.first { it.id == secondId }

        repo.deleteServer(first)
        assertEquals(second.id, repo.getActiveServerOnce()?.id)

        val bad = repo.importFromUrl("ftp://invalid", "bad")
        assertTrue(bad is ImportResult.Error)
    }

    @Test
    fun `refreshAllSubscriptions updates in place without duplicates and preserves checks and active server`() = runTest {
        val base1 = JSONObject(SampleConfigProvider.userExampleJson).apply { put("remarks", "🇩🇪 DE #1") }
        val base2 = JSONObject(SampleConfigProvider.userExampleJson).apply { put("remarks", "🇳🇱 NL #2") }
        val base3 = JSONObject(SampleConfigProvider.userExampleJson).apply { put("remarks", "🇫🇮 FI #3") }
        val updated1 = JSONObject(base1.toString()).apply { put("log", JSONObject().put("loglevel", "warning")) }

        var payload = JSONArray().put(base1).put(base2).toString()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Profile-Title", "Test URL Sub")
                    .body(payload.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val settingsRepo = AppSettingsRepository(context)
        val repo = FailoverRepository(context, db, settingsRepo, httpClient = mockClient)

        val firstImport = repo.importFromUrl("https://example.com/sub", "Test URL Sub")
        assertTrue(firstImport is ImportResult.Success)
        val firstOk = firstImport as ImportResult.Success
        assertFalse(firstOk.updatedExisting)
        assertEquals(2, firstOk.addedCount)

        val initialServers = db.customServerDao().getAllOnce()
        val s1 = initialServers.first { it.remarks == "🇩🇪 DE #1" }
        db.customServerDao().setActiveServer(s1.id)
        db.customServerDao().updateProbeStatus(
            id = s1.id,
            ytOk = true,
            tgOk = true,
            geminiOk = true,
            ytDetail = "YT OK",
            tgDetail = "TG OK",
            geminiDetail = "GM OK",
            ytLatencyMs = 210L,
            tgLatencyMs = 95L,
            geminiLatencyMs = 380L,
            latencyMs = 380L,
            checkedMs = 123456L
        )

        // Subscription now keeps DE #1 (with updated rawJson), drops NL #2, adds FI #3
        payload = JSONArray().put(updated1).put(base3).toString()
        val refreshRes = repo.refreshAllSubscriptions()
        assertEquals(1, refreshRes.updatedSubs)
        assertEquals(2, refreshRes.totalServers)
        assertEquals(1, refreshRes.addedCount)
        assertEquals(1, refreshRes.removedCount)
        assertTrue(refreshRes.errors.isEmpty())

        val afterServers = db.customServerDao().getAllOnce()
        assertEquals(2, afterServers.size)
        assertEquals(setOf("🇩🇪 DE #1", "🇫🇮 FI #3"), afterServers.map { it.remarks }.toSet())
        assertEquals(1, db.subscriptionDao().getAllOnce().size)

        val kept = afterServers.first { it.remarks == "🇩🇪 DE #1" }
        assertTrue(kept.isActive)
        assertEquals(true, kept.lastYoutubeOk)
        assertEquals(true, kept.lastTelegramOk)
        assertEquals(true, kept.lastGeminiOk)
        assertEquals(210L, kept.lastYoutubeLatencyMs)
        assertEquals(95L, kept.lastTelegramLatencyMs)
        assertEquals(380L, kept.lastGeminiLatencyMs)
        assertTrue(kept.rawJson.contains("warning"))

        val added = afterServers.first { it.remarks == "🇫🇮 FI #3" }
        assertFalse(added.isActive)
        assertNull(added.lastYoutubeOk)
    }

    @Test
    fun `favorites persist across subscription refresh and subscription edit and delete work`() = runTest {
        val base1 = JSONObject(SampleConfigProvider.userExampleJson).apply { put("remarks", "🇩🇪 DE #1") }
        val base2 = JSONObject(SampleConfigProvider.userExampleJson).apply { put("remarks", "🇫🇮 FI #2") }
        val payload = JSONArray().put(base1).put(base2).toString()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(payload.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val repo = FailoverRepository(context, db, AppSettingsRepository(context), httpClient = mockClient)
        assertTrue(repo.importFromUrl("https://example.com/sub1", "Sub One") is ImportResult.Success)
        val sub1 = db.subscriptionDao().getAllOnce().first()
        val de1 = db.customServerDao().getAllOnce().first { it.remarks == "🇩🇪 DE #1" }
        repo.toggleFavorite(de1.id, true)
        assertTrue(db.customServerDao().getAllOnce().first { it.id == de1.id }.isFavorite)

        // Refresh keeps favorite flag
        repo.refreshAllSubscriptions()
        assertTrue(db.customServerDao().getAllOnce().first { it.remarks == "🇩🇪 DE #1" }.isFavorite)

        // Edit subscription name and URL
        val editedOk = repo.updateSubscription(sub1.id, "Renamed Sub", "https://example.com/sub1-new")
        assertTrue(editedOk)
        val updatedSub = db.subscriptionDao().findById(sub1.id)!!
        assertEquals("Renamed Sub", updatedSub.name)
        assertEquals("https://example.com/sub1-new", updatedSub.url)

        // Add second subscription, activate refreshed server in first, delete first -> promotes server in second
        val sub2Id = db.subscriptionDao().insert(SubscriptionEntity(name = "Sub Two", url = null, lastUpdatedMs = 2))
        val sub2ServerId = db.customServerDao().insert(sampleServerEntity(sub2Id, "🇳🇱 NL #3", "NL", active = false))
        val de1Refreshed = db.customServerDao().getAllOnce().first { it.remarks == "🇩🇪 DE #1" }
        db.customServerDao().setActiveServer(de1Refreshed.id)

        repo.deleteSubscription(sub1.id)
        assertNull(db.subscriptionDao().findById(sub1.id))
        assertEquals(listOf(sub2ServerId), db.customServerDao().getAllOnce().map { it.id })
        assertEquals(sub2ServerId, repo.getActiveServerOnce()?.id)
    }

    // --- 3. DataStore settings ---

    @Test
    fun `AppSettingsRepository persists requireGemini and split tunnel settings`() = runTest {
        val settingsRepo = AppSettingsRepository(context)
        settingsRepo.update {
            it.copy(
                requireGemini = true,
                splitTunnelMode = SplitTunnelMode.BYPASS_SELECTED,
                splitTunnelPackages = setOf("com.android.chrome", "org.telegram.messenger")
            )
        }
        val snap = settingsRepo.getSnapshot()
        assertTrue(snap.requireGemini)
        assertEquals(SplitTunnelMode.BYPASS_SELECTED, snap.splitTunnelMode)
        assertEquals(setOf("com.android.chrome", "org.telegram.messenger"), snap.splitTunnelPackages)
    }

    // --- 4. InstalledAppsProvider ---

    @Test
    fun `InstalledAppsProvider loads launchable apps and excludes self`() = runTest {
        val pm = shadowOf(context.packageManager)
        val userPkg = "com.example.userbrowser"
        val userInfo = ApplicationInfo().apply {
            packageName = userPkg
            flags = 0
        }
        pm.installPackage(PackageInfo().apply {
            packageName = userPkg
            applicationInfo = userInfo
        })
        pm.addResolveInfoForIntent(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            ResolveInfo().apply {
                activityInfo = ActivityInfo().apply {
                    packageName = userPkg
                    name = "Main"
                    applicationInfo = userInfo
                }
                nonLocalizedLabel = "BrowserApp"
            }
        )
        // Add self — must be filtered out
        val selfInfo = ApplicationInfo().apply { packageName = context.packageName }
        pm.addResolveInfoForIntent(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            ResolveInfo().apply {
                activityInfo = ActivityInfo().apply {
                    packageName = context.packageName
                    name = "SelfMain"
                    applicationInfo = selfInfo
                }
                nonLocalizedLabel = "V2Failover"
            }
        )

        val apps = InstalledAppsProvider.loadLaunchableApps(context)
        assertTrue(apps.any { it.packageName == userPkg })
        assertFalse(apps.any { it.packageName == context.packageName })
    }

    // --- 5. Compose UI Feature Verification ---

    @Test
    fun `MonitorScreen displays non-truncated VPN button and Stop button during batch scan`() {
        val server = sampleServerEntity(1, "🇳🇱 Нидерланды #1", "NL", active = true, gmOk = false)
        var stopped = false
        val state = MainUiState(
            servers = listOf(server),
            activeServer = server,
            runtime = MonitorRuntimeState(
                isVpnRunning = true,
                isBatchScanning = true,
                batchCheckedCount = 12,
                batchTotalCount = 172,
                lastProbeResult = ProbeResult(
                    youtube = YouTubeProbeResult(true, "OK", 65536, 420, "OK (WEB: 64 КБ)"),
                    telegram = TelegramProbeResult(true, 200, 180, emptyList(), "API 200, DC 2/2 OK"),
                    gemini = GeminiProbeResult(false, 200, true, 510, "Gemini: недоступно в регионе сервера [NL]"),
                    usedSocks = true,
                    proxyTarget = "127.0.0.1:10808",
                    totalLatencyMs = 510
                )
            )
        )

        composeRule.setContent {
            V2FailoverTheme(darkTheme = true) {
                MonitorScreen(
                    state = state,
                    onCheckNow = {},
                    onScanAll = {},
                    onScanGeminiAll = {},
                    onStopScan = { stopped = true },
                    onSelectBestGemini = {},
                    onToggleRequireGemini = {},
                    onToggleVpn = {},
                    onToggleService = {},
                    onLoadSample = {},
                    onOpenServers = {},
                    onOpenSplitTunnel = {},
                    onSelectServer = {},
                    onInspectPatch = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Отключить").assertExists()
        composeRule.onNodeWithTag("stop_scan_button").assertExists().assertIsEnabled().performClick()
        assertTrue(stopped)
    }

    @Test
    fun `ServersScreen shows Gemini filter count per-service ping pills sort chips and stops active scan`() {
        val s1 = sampleServerEntity(1, "🇩🇪 DE #1", "DE", active = true, gmOk = true).copy(
            id = 1,
            lastYoutubeOk = true,
            lastYoutubeLatencyMs = 220,
            lastTelegramOk = true,
            lastTelegramLatencyMs = 95,
            lastGeminiLatencyMs = 410
        )
        val s2 = sampleServerEntity(2, "🇷🇺 RU #2", "RU", active = false, gmOk = false).copy(id = 2)
        var stopClicked = false
        val sub = SubscriptionEntity(id = 1, name = "My Sub", url = "https://example.com/sub", lastUpdatedMs = System.currentTimeMillis())
        val state = MainUiState(
            subscriptions = listOf(sub),
            servers = listOf(s1, s2),
            activeServer = s1,
            candidateQueue = FailoverEngine.buildQueue(s1, listOf(s1, s2)),
            runtime = MonitorRuntimeState(isBatchScanning = true, batchCheckedCount = 1, batchTotalCount = 2)
        )

        composeRule.setContent {
            V2FailoverTheme(darkTheme = true) {
                ServersScreen(
                    state = state,
                    onScanAll = {},
                    onScanService = { _, _ -> },
                    onProbeServer = {},
                    onStopScan = { stopClicked = true },
                    onSelectBestGemini = {},
                    onRefreshSubscriptions = {},
                    onImportText = { _, _ -> },
                    onImportUrl = { _, _ -> },
                    onImportFile = {},
                    onLoadSample = {},
                    onSetActive = {},
                    onInspectPatch = {},
                    onDismissPatch = {},
                    onUnban = {},
                    onDelete = {},
                    onShowMessage = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("refresh_subscriptions_button").assertExists().assertIsNotEnabled()
        composeRule.onNodeWithText("С Gemini (1)").assertExists()
        composeRule.onNodeWithTag("sort_chip_youtube_ping").assertExists().performClick()
        composeRule.onNodeWithTag("sort_chip_telegram_ping").assertExists().performClick()
        composeRule.onNodeWithTag("sort_chip_gemini_ping").assertExists().performClick()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("probe_server_button_1"))
        composeRule.onNodeWithText("YT 220 мс").assertExists()
        composeRule.onNodeWithText("TG 95 мс").assertExists()
        composeRule.onNodeWithText("Gemini 410 мс").assertExists()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("servers_stop_scan_button"))
        composeRule.onNodeWithTag("servers_stop_scan_button").assertExists().performClick()
        assertTrue(stopClicked)
    }

    @Test
    fun `ServersScreen refresh button is enabled when idle and triggers subscription refresh`() {
        val s1 = sampleServerEntity(1, "🇩🇪 DE #1", "DE", active = true, gmOk = true).copy(id = 1)
        val sub = SubscriptionEntity(id = 1, name = "My URL Sub", url = "https://example.com/sub", lastUpdatedMs = System.currentTimeMillis())
        var refreshClicked = false
        val state = MainUiState(
            subscriptions = listOf(sub),
            servers = listOf(s1),
            activeServer = s1,
            runtime = MonitorRuntimeState(isBatchScanning = false, isUpdatingSubscriptions = false)
        )

        composeRule.setContent {
            V2FailoverTheme(darkTheme = true) {
                ServersScreen(
                    state = state,
                    onScanAll = {},
                    onScanService = { _, _ -> },
                    onProbeServer = {},
                    onStopScan = {},
                    onSelectBestGemini = {},
                    onRefreshSubscriptions = { refreshClicked = true },
                    onImportText = { _, _ -> },
                    onImportUrl = { _, _ -> },
                    onImportFile = {},
                    onLoadSample = {},
                    onSetActive = {},
                    onInspectPatch = {},
                    onDismissPatch = {},
                    onUnban = {},
                    onDelete = {},
                    onShowMessage = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("My URL Sub").assertExists()
        composeRule.onNodeWithTag("refresh_subscriptions_button").assertExists().assertIsEnabled().performClick()
        assertTrue(refreshClicked)
    }

    @Test
    fun `ServersScreen triggers individual service batch scans and single-server check`() {
        val s1 = sampleServerEntity(1, "🇩🇪 DE #1", "DE", active = true, gmOk = true).copy(id = 10)
        val s2 = sampleServerEntity(1, "🇫🇮 FI #2", "FI", active = false, gmOk = null).copy(id = 20)
        val clickedServices = mutableListOf<ProbeService>()
        var probedServer: CustomServerEntity? = null
        val state = MainUiState(
            servers = listOf(s1, s2),
            activeServer = s1,
            runtime = MonitorRuntimeState(isBatchScanning = false, checkingServerId = null)
        )

        composeRule.setContent {
            V2FailoverTheme(darkTheme = true) {
                ServersScreen(
                    state = state,
                    onScanAll = {},
                    onScanService = { service, _ -> clickedServices.add(service) },
                    onProbeServer = { probedServer = it },
                    onStopScan = {},
                    onSelectBestGemini = {},
                    onRefreshSubscriptions = {},
                    onImportText = { _, _ -> },
                    onImportUrl = { _, _ -> },
                    onImportFile = {},
                    onLoadSample = {},
                    onSetActive = {},
                    onInspectPatch = {},
                    onDismissPatch = {},
                    onUnban = {},
                    onDelete = {},
                    onShowMessage = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("servers_check_card"))
        composeRule.onNodeWithTag("servers_scan_youtube_button").assertExists().performClick()
        composeRule.onNodeWithTag("servers_scan_telegram_button").assertExists().performClick()
        composeRule.onNodeWithTag("servers_scan_gemini_button").assertExists().performClick()
        assertEquals(listOf(ProbeService.YOUTUBE, ProbeService.TELEGRAM, ProbeService.GEMINI), clickedServices)

        // Probe the INACTIVE server directly from the list
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("probe_server_button_20"))
        composeRule.onNodeWithTag("probe_server_button_20").assertExists().assertIsEnabled().performClick()
        assertEquals(20L, probedServer?.id)
    }

    @Test
    fun `ServersScreen shows Stop on active service scan button and disables other service scans`() {
        val s1 = sampleServerEntity(1, "🇩🇪 DE #1", "DE", active = true, gmOk = true).copy(id = 10)
        var stopped = false
        val state = MainUiState(
            servers = listOf(s1),
            activeServer = s1,
            runtime = MonitorRuntimeState(
                isBatchScanning = true,
                activeScanService = ProbeService.YOUTUBE,
                batchCheckedCount = 1,
                batchTotalCount = 3
            )
        )

        composeRule.setContent {
            V2FailoverTheme(darkTheme = true) {
                ServersScreen(
                    state = state,
                    onScanAll = {},
                    onScanService = { _, _ -> },
                    onProbeServer = {},
                    onStopScan = { stopped = true },
                    onSelectBestGemini = {},
                    onRefreshSubscriptions = {},
                    onImportText = { _, _ -> },
                    onImportUrl = { _, _ -> },
                    onImportFile = {},
                    onLoadSample = {},
                    onSetActive = {},
                    onInspectPatch = {},
                    onDismissPatch = {},
                    onUnban = {},
                    onDelete = {},
                    onShowMessage = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("servers_scan_telegram_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("servers_scan_gemini_button").assertIsNotEnabled()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("probe_server_button_10"))
        composeRule.onNodeWithTag("probe_server_button_10").assertIsNotEnabled()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("servers_stop_youtube_button"))
        composeRule.onNodeWithTag("servers_stop_youtube_button").assertExists().assertIsEnabled().performClick()
        assertTrue(stopped)
    }

    @Test
    fun `ServersScreen search country favorites scan scope and overflow menu work together`() {
        val s1 = sampleServerEntity(1, "🇩🇪 Berlin Fast", "DE", active = true, gmOk = true).copy(id = 10, isFavorite = true)
        val s2 = sampleServerEntity(1, "🇫🇮 Helsinki", "FI", active = false, gmOk = null).copy(id = 20, isFavorite = false)
        var favToggled: CustomServerEntity? = null
        var inspectedPatch: CustomServerEntity? = null
        var scannedService: ProbeService? = null
        var scannedTargets: List<CustomServerEntity>? = null
        val state = MainUiState(
            servers = listOf(s1, s2),
            activeServer = s1,
            runtime = MonitorRuntimeState(isBatchScanning = false)
        )

        composeRule.setContent {
            V2FailoverTheme(darkTheme = true) {
                ServersScreen(
                    state = state,
                    onScanAll = {},
                    onScanService = { svc, targets ->
                        scannedService = svc
                        scannedTargets = targets
                    },
                    onProbeServer = {},
                    onStopScan = {},
                    onSelectBestGemini = {},
                    onRefreshSubscriptions = {},
                    onToggleFavorite = { favToggled = it },
                    onImportText = { _, _ -> },
                    onImportUrl = { _, _ -> },
                    onImportFile = {},
                    onLoadSample = {},
                    onSetActive = {},
                    onInspectPatch = { inspectedPatch = it },
                    onDismissPatch = {},
                    onUnban = {},
                    onDelete = {},
                    onShowMessage = {}
                )
            }
        }
        composeRule.waitForIdle()
        // Filter by Favorites -> only s1 matches
        composeRule.onNodeWithTag("filter_chip_favorites").assertExists().performClick()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("servers_check_card"))
        composeRule.onNodeWithTag("scan_scope_filtered").assertExists().performClick()
        composeRule.onNodeWithTag("servers_scan_gemini_button").performClick()
        assertEquals(ProbeService.GEMINI, scannedService)
        assertEquals(listOf(10L), scannedTargets?.map { it.id })

        // Toggle favorite star and open More menu -> Patch JSON
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("favorite_server_button_10"))
        composeRule.onNodeWithTag("favorite_server_button_10").performClick()
        assertEquals(10L, favToggled?.id)
        composeRule.onNodeWithTag("server_more_button_10").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("menu_patch_10").assertExists().performClick()
        assertEquals(10L, inspectedPatch?.id)

        // Reset filter to All, switch country chip to FI, search clears cleanly
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("filter_chip_all"))
        composeRule.onNodeWithTag("filter_chip_all").performClick()
        composeRule.onNodeWithTag("country_chip_fi").assertExists().performClick()
        composeRule.onNodeWithTag("servers_search_input").performTextInput("Helsinki")
        composeRule.onNodeWithTag("servers_search_clear_button").assertExists().performClick()
    }

    @Test
    fun `MonitorScreen live VPN strip shows session timer exit IP and Switch action`() {
        val server = sampleServerEntity(1, "🇳🇱 NL #1", "NL", active = true, gmOk = true)
        var refreshIpClicked = false
        var switchClicked = false
        val state = MainUiState(
            servers = listOf(server),
            activeServer = server,
            runtime = MonitorRuntimeState(
                isVpnRunning = true,
                vpnConnectedAtMs = System.currentTimeMillis() - 65_000L,
                exitIp = "203.0.113.42",
                exitCountryCode = "NL",
                isFetchingExitIp = false
            )
        )

        composeRule.setContent {
            V2FailoverTheme(darkTheme = true) {
                MonitorScreen(
                    state = state,
                    onCheckNow = {},
                    onScanAll = {},
                    onScanGeminiAll = {},
                    onStopScan = {},
                    onSelectBestGemini = {},
                    onToggleRequireGemini = {},
                    onToggleVpn = {},
                    onToggleService = {},
                    onLoadSample = {},
                    onOpenServers = { switchClicked = true },
                    onOpenSplitTunnel = {},
                    onSelectServer = {},
                    onInspectPatch = {},
                    onRefreshExitInfo = { refreshIpClicked = true }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("monitor_live_vpn_strip").assertExists()
        composeRule.onNodeWithTag("monitor_session_timer").assertExists()
        composeRule.onNodeWithText("🇳🇱 203.0.113.42 [NL]").assertExists()
        composeRule.onNodeWithTag("refresh_exit_ip_button").performClick()
        composeRule.onNodeWithTag("monitor_switch_server_button").performClick()
        assertTrue(refreshIpClicked)
        assertTrue(switchClicked)
    }

    @Test
    fun `SubscriptionsManagerSheet supports editing and delete confirmation`() {
        val sub = SubscriptionEntity(id = 7, name = "Alpha", url = "https://example.com/a", lastUpdatedMs = System.currentTimeMillis())
        val server = sampleServerEntity(7, "🇩🇪 DE #1", "DE", active = true).copy(id = 1)
        var editedName: String? = null
        var editedUrl: String? = null
        var deletedSub: SubscriptionEntity? = null

        composeRule.setContent {
            V2FailoverTheme(darkTheme = true) {
                SubscriptionsManagerSheet(
                    subscriptions = listOf(sub),
                    servers = listOf(server),
                    isUpdating = false,
                    isBusyScanning = false,
                    onRefreshOne = {},
                    onUpdate = { _, name, url ->
                        editedName = name
                        editedUrl = url
                    },
                    onDelete = { deletedSub = it },
                    onClose = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("edit_sub_button_7").performClick()
        composeRule.onNodeWithTag("edit_sub_name_input").performTextClearance()
        composeRule.onNodeWithTag("edit_sub_name_input").performTextInput("Beta")
        composeRule.onNodeWithTag("edit_sub_url_input").performTextClearance()
        composeRule.onNodeWithTag("edit_sub_url_input").performTextInput("https://example.com/b")
        composeRule.onNodeWithTag("save_sub_edit_button").performClick()
        assertEquals("Beta", editedName)
        assertEquals("https://example.com/b", editedUrl)

        composeRule.onNodeWithTag("delete_sub_button_7").performClick()
        composeRule.onNodeWithTag("confirm_delete_sub_button").assertExists().performClick()
        assertEquals(7L, deletedSub?.id)
    }

    @Test
    fun `SplitTunnelSheet enforces selection in VPN_ONLY mode and saves selected packages`() {
        var savedMode: SplitTunnelMode? = null
        var savedPkgs: Set<String>? = null

        composeRule.setContent {
            V2FailoverTheme(darkTheme = true) {
                SplitTunnelSheet(
                    initialMode = SplitTunnelMode.VPN_ONLY_SELECTED,
                    initialPackages = emptySet(),
                    onDismiss = {},
                    onSave = { mode, pkgs ->
                        savedMode = mode
                        savedPkgs = pkgs
                    }
                )
            }
        }
        composeRule.waitForIdle()
        // Save must be disabled when VPN_ONLY_SELECTED has 0 packages
        composeRule.onNodeWithTag("split_save_button").assertIsNotEnabled()
        // Switching to BYPASS_SELECTED enables Save
        composeRule.onNodeWithTag("split_mode_bypass").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("split_save_button").assertIsEnabled().performClick()
        assertEquals(SplitTunnelMode.BYPASS_SELECTED, savedMode)
        assertEquals(emptySet<String>(), savedPkgs)
    }

    @Test
    fun `LogsScreen displays Gemini status pills and clears logs`() {
        var cleared = false
        val logs = listOf(
            ProbeLogEntity(id = 1, eventType = "PROBE_OK", serverRemarks = "DE #1", youtubeOk = true, telegramOk = true, geminiOk = true, totalLatencyMs = 310, details = "All OK"),
            ProbeLogEntity(id = 2, eventType = "PROBE_FAIL", serverRemarks = "NL #1", youtubeOk = true, telegramOk = true, geminiOk = false, totalLatencyMs = 450, details = "Gemini blocked")
        )
        composeRule.setContent {
            V2FailoverTheme(darkTheme = true) {
                LogsScreen(logs = logs, onClearLogs = { cleared = true })
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("GM OK").assertExists()
        composeRule.onNodeWithText("GM ✗").assertExists()
        composeRule.onNodeWithTag("clear_logs_button").performClick()
        assertTrue(cleared)
    }

    @Test
    fun `SettingsScreen renders split tunnel action button`() {
        var opened = false
        composeRule.setContent {
            V2FailoverTheme(darkTheme = true) {
                SettingsScreen(
                    settings = AppSettings(splitTunnelMode = SplitTunnelMode.BYPASS_SELECTED, splitTunnelPackages = setOf("com.android.chrome")),
                    onOpenSplitTunnel = { opened = true },
                    onSave = {},
                    onShowMessage = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("open_split_tunnel_button").performClick()
        assertTrue(opened)
    }

    @Test
    fun `AppSettingsRepository persists and clamps check interval and standby probe settings`() = runTest {
        val settingsRepo = AppSettingsRepository(context)
        settingsRepo.update {
            it.copy(
                checkIntervalSec = 25,
                standbyProbeEnabled = false,
                standbyProbeIntervalSec = 180
            )
        }
        var snap = settingsRepo.getSnapshot()
        assertEquals(25, snap.checkIntervalSec)
        assertFalse(snap.standbyProbeEnabled)
        assertEquals(180, snap.standbyProbeIntervalSec)

        // Verify bounds clamping
        settingsRepo.update {
            it.copy(
                checkIntervalSec = 3,
                standbyProbeEnabled = true,
                standbyProbeIntervalSec = 9999
            )
        }
        snap = settingsRepo.getSnapshot()
        assertEquals(15, snap.checkIntervalSec)
        assertTrue(snap.standbyProbeEnabled)
        assertEquals(600, snap.standbyProbeIntervalSec)
    }

    @Test
    fun `MultiOutboundBuilder buildVpnConfigWithStandby isolates up to 3 standby slots ahead of active rules`() {
        val candidates = (1..4).map { idx ->
            sampleServerEntity(1, "Standby #$idx", "DE", active = false).copy(id = idx.toLong())
        }
        val built = MultiOutboundBuilder.buildVpnConfigWithStandby(
            rawJson = SampleConfigProvider.userExampleJson,
            socksPortOverride = 10808,
            tunMtu = 1500,
            standbyCandidates = candidates
        )
        // Capped at 3 standby servers
        assertEquals(3, built.standbySlots.size)
        val standbyPorts = built.standbySlots.map { it.socksPort }.toSet()
        assertEquals(3, standbyPorts.size)
        assertFalse(10808 in standbyPorts)

        val root = JSONObject(built.configJson)
        val inbounds = root.getJSONArray("inbounds")
        var hasTun = false
        for (i in 0 until inbounds.length()) {
            if (inbounds.getJSONObject(i).optString("tag") == "tun-in") hasTun = true
        }
        assertTrue(hasTun)

        // First 3 routing rules must strictly map standby inboundTag -> standby outboundTag
        val rules = root.getJSONObject("routing").getJSONArray("rules")
        built.standbySlots.forEachIndexed { idx, slot ->
            val rule = rules.getJSONObject(idx)
            assertEquals(slot.outboundTag, rule.getString("outboundTag"))
            assertEquals(slot.inboundTag, rule.getJSONArray("inboundTag").getString(0))
        }
    }

    @Test
    fun `FailoverRepository getTopStandbyCandidates returns top 3 same-country-first excluding active`() = runTest {
        val subId = db.subscriptionDao().insert(SubscriptionEntity(name = "Main", url = null, lastUpdatedMs = 1))
        val activeId = db.customServerDao().insert(sampleServerEntity(subId, "DE Active", "DE", active = true))
        val deFastId = db.customServerDao().insert(
            sampleServerEntity(subId, "DE Fast", "DE", active = false).copy(
                lastYoutubeOk = true, lastTelegramOk = true, lastTotalLatencyMs = 120
            )
        )
        val deSlowId = db.customServerDao().insert(
            sampleServerEntity(subId, "DE Slow", "DE", active = false).copy(
                lastYoutubeOk = true, lastTelegramOk = true, lastTotalLatencyMs = 420
            )
        )
        val nlFastId = db.customServerDao().insert(
            sampleServerEntity(subId, "NL Fast", "NL", active = false).copy(
                lastYoutubeOk = true, lastTelegramOk = true, lastTotalLatencyMs = 90
            )
        )
        db.customServerDao().insert(
            sampleServerEntity(subId, "US Slow", "US", active = false).copy(
                lastYoutubeOk = true, lastTelegramOk = true, lastTotalLatencyMs = 600
            )
        )

        val repo = FailoverRepository(context, db, AppSettingsRepository(context))
        val active = db.customServerDao().getAllOnce().first { it.id == activeId }
        val top3 = repo.getTopStandbyCandidates(active, limit = 3)
        assertEquals(listOf(deFastId, deSlowId, nlFastId), top3.map { it.id })
    }

    @Test
    fun `SettingsScreen edits check interval toggles standby probing and saves values`() {
        var saved: AppSettings? = null
        val initial = AppSettings(checkIntervalSec = 45, standbyProbeEnabled = true, standbyProbeIntervalSec = 90)
        composeRule.setContent {
            V2FailoverTheme(darkTheme = true) {
                SettingsScreen(
                    settings = initial,
                    onOpenSplitTunnel = {},
                    onSave = { transform -> saved = transform(initial) },
                    onShowMessage = {},
                    standbyActiveCount = 3,
                    standbyLastCheckedMs = System.currentTimeMillis()
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("В активном туннеле готовы порты резерва: 3", substring = true).assertExists()

        composeRule.onNodeWithTag("settings_check_interval_input").performTextClearance()
        composeRule.onNodeWithTag("settings_check_interval_input").performTextInput("30")
        composeRule.onNodeWithTag("settings_standby_interval_input").assertIsEnabled().performTextClearance()
        composeRule.onNodeWithTag("settings_standby_interval_input").performTextInput("120")

        composeRule.onNodeWithTag("settings_standby_toggle").performClick()
        composeRule.onNodeWithTag("settings_standby_interval_input").assertIsNotEnabled()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("save_settings_button"))
        composeRule.onNodeWithTag("save_settings_button").performClick()
        assertEquals(30, saved?.checkIntervalSec)
        assertEquals(false, saved?.standbyProbeEnabled)
        assertEquals(120, saved?.standbyProbeIntervalSec)
    }

    @Test
    fun `SubscriptionMetadataParser parses base64 headers unlimited traffic expiry and rejects unsafe URLs`() {
        val rawTitle = "🚀 PRO1CONNECT 🚀"
        val rawAnnounce = "⭐ — работает Gemini\n⚡ — YouTube без рекламы"
        val b64Title = "base64:" + Base64.encodeToString(rawTitle.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val b64Announce = "base64:" + Base64.encodeToString(rawAnnounce.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val fourPointSixGb = (4.6 * 1024 * 1024 * 1024).toLong()

        val meta = SubscriptionMetadataParser.parse(
            headers = mapOf(
                "Profile-Title" to b64Title,
                "Subscription-Userinfo" to "upload=0; download=$fourPointSixGb; total=0; expire=1803052140",
                "Announce" to b64Announce,
                "Announce-Url" to "https://example.com/renew",
                "Support-Url" to "tg://resolve?domain=support",
                "Profile-Web-Page-Url" to "javascript:alert(1)",
                "Profile-Update-Interval" to "6"
            )
        )
        assertEquals(rawTitle, meta.profileTitle)
        assertEquals(0L, meta.uploadBytes)
        assertEquals(fourPointSixGb, meta.downloadBytes)
        assertEquals(0L, meta.totalBytes)
        assertEquals(1803052140L, meta.expireAtSec)
        assertEquals(rawAnnounce, meta.announce)
        assertEquals("https://example.com/renew", meta.announceUrl)
        assertEquals("tg://resolve?domain=support", meta.supportUrl)
        assertNull(meta.webPageUrl)
        assertEquals(6, meta.updateIntervalHours)
        assertEquals("4,6 GB/∞", SubscriptionMetadataParser.formatTrafficLabel(meta.uploadBytes, meta.downloadBytes, meta.totalBytes))
        assertEquals("19 февраля 2027 15:49", SubscriptionMetadataParser.formatExpiryDateRu(1803052140L, TimeZone.getTimeZone("UTC")))

        // Fallback to #key: value body comments when HTTP headers are absent
        val fromComments = SubscriptionMetadataParser.parse(
            headers = emptyMap(),
            rawBody = "#profile-title: My Panel\n#subscription-userinfo: upload=1024; download=1024; total=4096\n#announce: Test notice\nvless://abc"
        )
        assertEquals("My Panel", fromComments.profileTitle)
        assertEquals(4096L, fromComments.totalBytes)
        assertEquals("Test notice", fromComments.announce)
    }

    @Test
    fun `importFromUrl persists subscription metadata from HTTP headers`() = runTest {
        val body = JSONArray().put(JSONObject(SampleConfigProvider.userExampleJson).put("remarks", "🇩🇪 DE #1")).toString()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Profile-Title", "PRO1CONNECT")
                    .header("Subscription-Userinfo", "upload=100; download=5000000000; total=0; expire=1803052140")
                    .header("Announce", "Support ready")
                    .header("Announce-Url", "https://example.com/pro1")
                    .header("Support-Url", "https://t.me/pro1help")
                    .header("Profile-Update-Interval", "12")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val repo = FailoverRepository(context, db, AppSettingsRepository(context), httpClient = mockClient)
        val res = repo.importFromUrl("https://example.com/sub-meta", "")
        assertTrue(res is ImportResult.Success)
        val savedSub = db.subscriptionDao().getAllOnce().first()
        assertEquals("PRO1CONNECT", savedSub.name)
        assertEquals(100L, savedSub.uploadBytes)
        assertEquals(5000000000L, savedSub.downloadBytes)
        assertEquals(0L, savedSub.totalBytes)
        assertEquals(1803052140L, savedSub.expireAtSec)
        assertEquals("Support ready", savedSub.announce)
        assertEquals("https://example.com/pro1", savedSub.announceUrl)
        assertEquals("https://t.me/pro1help", savedSub.supportUrl)
        assertEquals(12, savedSub.updateIntervalHours)
    }

    @Test
    fun `SubscriptionInfoCard renders traffic expiry announce toggles collapse and opens action link`() {
        var openedUrl: String? = null
        var refreshed = false
        val futureExpire = (System.currentTimeMillis() / 1000L) + 49L * 86_400L
        val sub = SubscriptionEntity(
            id = 1,
            name = "🚀 PRO1CONNECT 🚀",
            url = "https://example.com/sub",
            lastUpdatedMs = System.currentTimeMillis(),
            uploadBytes = 0L,
            downloadBytes = (4.6 * 1024 * 1024 * 1024).toLong(),
            totalBytes = 0L,
            expireAtSec = futureExpire,
            announce = "⭐ — работает Gemini\n⚡ — YouTube без рекламы",
            announceUrl = "https://example.com/renew",
            supportUrl = "https://t.me/help"
        )

        composeRule.setContent {
            V2FailoverTheme(darkTheme = true) {
                SubscriptionInfoCard(
                    subscription = sub,
                    totalSubscriptionsCount = 1,
                    hasUrlSubscriptions = true,
                    isUpdating = false,
                    refreshEnabled = true,
                    onManageClick = {},
                    onRefreshClick = { refreshed = true },
                    onOpenUrl = { openedUrl = it }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("🚀 PRO1CONNECT 🚀").assertExists()
        composeRule.onNodeWithTag("subscription_traffic_label").assertExists()
        composeRule.onNodeWithText("4,6 GB/∞").assertExists()
        composeRule.onNodeWithTag("subscription_expiry_label").assertExists()
        composeRule.onNodeWithText("⭐ — работает Gemini", substring = true).assertExists()

        composeRule.onNodeWithTag("open_sub_announce_url_button").performClick()
        assertEquals("https://example.com/renew", openedUrl)
        composeRule.onNodeWithTag("open_sub_support_url_button").performClick()
        assertEquals("https://t.me/help", openedUrl)
        composeRule.onNodeWithTag("refresh_subscriptions_button").performClick()
        assertTrue(refreshed)

        // Collapse hides announce body
        composeRule.onNodeWithTag("toggle_sub_info_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("subscription_announce_text").assertDoesNotExist()
    }

    @Test
    fun `Subscription refresh archives working and favorite servers and auto-unarchives on rename`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val settingsRepo = AppSettingsRepository(context)
        val linkStay = "vless://55555555-5555-5555-5555-555555555555@at-stay.example.com:443?type=ws&security=tls&sni=at-stay.example.com#AT-Stay"
        val linkOld = "vless://11111111-1111-1111-1111-111111111111@nl-old.example.com:443?type=ws&security=tls&sni=nl-old.example.com#NL-Old"
        val linkFav = "vless://22222222-2222-2222-2222-222222222222@de-fav.example.com:443?type=ws&security=tls&sni=de-fav.example.com#DE-Fav"
        val linkUntested = "vless://33333333-3333-3333-3333-333333333333@fi-drop.example.com:443?type=ws&security=tls&sni=fi-drop.example.com#FI-Drop"
        val linkNew = "vless://44444444-4444-4444-4444-444444444444@se-new.example.com:443?type=ws&security=tls&sni=se-new.example.com#SE-New"
        val linkOldRenamed = "vless://11111111-1111-1111-1111-111111111111@nl-old.example.com:443?type=ws&security=tls&sni=nl-old.example.com#NL-Renamed"

        var body = "$linkStay\n$linkOld\n$linkFav\n$linkUntested"
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()

        val repo = FailoverRepository(context, db, settingsRepo, httpClient = client)
        val first = repo.importFromUrl("https://sub.example.com/list", "TestSub") as ImportResult.Success
        assertEquals(4, first.addedCount)

        val initial = db.customServerDao().getAllOnce()
        val oldSrv = initial.first { it.remarks == "NL-Old" }
        val favSrv = initial.first { it.remarks == "DE-Fav" }
        // Make NL-Old pass YT+TG and DE-Fav be favorite (FI-Drop stays untested, non-favorite, non-active)
        db.customServerDao().updateProbeStatus(
            id = oldSrv.id, ytOk = true, tgOk = true, geminiOk = true,
            ytDetail = "OK", tgDetail = "OK", geminiDetail = "OK",
            ytLatencyMs = 100, tgLatencyMs = 80, geminiLatencyMs = 200,
            latencyMs = 200, checkedMs = System.currentTimeMillis()
        )
        db.customServerDao().updateFavorite(favSrv.id, true)

        // Refresh keeps AT-Stay (active), removes NL-Old, DE-Fav, FI-Drop, and adds SE-New
        body = "$linkStay\n$linkNew"
        val sub = db.subscriptionDao().getAllOnce().first()
        val second = repo.refreshSingleSubscription(sub) as ImportResult.Success
        assertEquals(2, second.archivedCount)
        assertEquals(1, second.removedCount)
        val afterRefresh = db.customServerDao().getAllOnce()
        val archivedRemarks = afterRefresh.filter { it.isArchived }.map { it.remarks }.toSet()
        assertEquals(setOf("NL-Old", "DE-Fav"), archivedRemarks)
        assertTrue(afterRefresh.none { it.remarks == "FI-Drop" })

        // Now NL-Old reappears renamed with exact same endpoint -> auto-unarchives without duplicate!
        body = "$linkStay\n$linkNew\n$linkOldRenamed"
        val third = repo.refreshSingleSubscription(sub) as ImportResult.Success
        assertEquals(1, third.restoredFromArchiveCount)
        val afterRestore = db.customServerDao().getAllOnce()
        assertTrue(afterRestore.none { it.isArchived && it.remarks == "NL-Old" })
        val restored = afterRestore.first { !it.isArchived && it.remarks == "NL-Renamed" }
        assertEquals(true, restored.lastYoutubeOk)
        assertEquals(true, restored.lastTelegramOk)

        // Verify FailoverEngine includes archived servers equally
        val active = afterRestore.first { it.isActive }
        val queue = FailoverEngine.buildQueue(active, afterRestore)
        assertTrue((queue.sameCountry + queue.otherCountries).any { it.isArchived && it.remarks == "DE-Fav" })

        db.close()
    }

    @Test
    fun `ArchiveScreen displays archived servers with origin info, fail counter, pin, and scan actions`() {
        val now = System.currentTimeMillis()
        val archived = sampleServerEntity(subId = 1, remarks = "NL-Old-Live", cc = "NL", active = false, gmOk = true).copy(
            id = 77L,
            isArchived = true,
            archivedAtMs = now - 2 * ServerArchiveManager.DAY_MS,
            lastOkMs = now - 2 * ServerArchiveManager.DAY_MS,
            lastYoutubeOk = true,
            lastTelegramOk = true,
            lastYoutubeLatencyMs = 180,
            lastTelegramLatencyMs = 95,
            consecutiveArchiveFails = 2,
            originSubscriptionName = "PRO1CONNECT"
        )
        var scannedCount = 0
        var pinnedClicked = false
        composeRule.setContent {
            V2FailoverTheme(darkTheme = true) {
                ArchiveScreen(
                    state = MainUiState(
                        settings = AppSettings(
                            archiveDeleteAfterDays = 5,
                            archiveDeleteAfterFails = 4,
                            archiveProbeMode = ArchiveProbeMode.SOFT_BG,
                            archiveProbeIntervalHours = 6
                        ),
                        runtime = MonitorRuntimeState(),
                        servers = listOf(archived)
                    ),
                    onScanArchive = { scannedCount = it.size },
                    onStopScan = {},
                    onProbeServer = {},
                    onSetActive = {},
                    onToggleFavorite = {},
                    onTogglePinned = { pinnedClicked = true },
                    onDeleteServer = {},
                    onClearUnpinned = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Архив серверов").assertExists()
        composeRule.onNodeWithText("NL-Old-Live").assertExists()
        composeRule.onNodeWithText("Из: PRO1CONNECT", substring = true).assertExists()
        composeRule.onNodeWithText("Сбои: 2/4").assertExists()
        composeRule.onNodeWithTag("archive_scan_button").performClick()
        assertEquals(1, scannedCount)
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("archive_pin_77"))
        composeRule.onNodeWithTag("archive_pin_77").performClick()
        assertTrue(pinnedClicked)
    }

    @Test
    fun `database MIGRATION_6_7 adds ad status columns and updateAdStatus persists values`() = runBlocking {
        val dbName = "migration_6_7_${System.nanoTime()}.db"
        val factory = FrameworkSQLiteOpenHelperFactory()
        val helper = factory.create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                    override fun onCreate(sqLiteDb: SupportSQLiteDatabase) {
                        sqLiteDb.execSQL("CREATE TABLE IF NOT EXISTS `custom_servers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `subscriptionId` INTEGER NOT NULL, `remarks` TEXT NOT NULL, `countryCode` TEXT, `countryFlag` TEXT, `routeGroup` TEXT, `protocol` TEXT NOT NULL, `network` TEXT NOT NULL, `networkMode` TEXT, `security` TEXT NOT NULL, `hasFragment` INTEGER NOT NULL, `socksHost` TEXT NOT NULL, `socksPort` INTEGER NOT NULL, `ruDomainsCount` INTEGER NOT NULL, `emptyIpEntriesCount` INTEGER NOT NULL, `rawJson` TEXT NOT NULL, `isActive` INTEGER NOT NULL, `isFavorite` INTEGER NOT NULL DEFAULT 0, `bannedUntilMs` INTEGER NOT NULL, `lastYoutubeOk` INTEGER, `lastTelegramOk` INTEGER, `lastGeminiOk` INTEGER, `lastYoutubeDetail` TEXT, `lastTelegramDetail` TEXT, `lastGeminiDetail` TEXT, `lastYoutubeLatencyMs` INTEGER, `lastTelegramLatencyMs` INTEGER, `lastGeminiLatencyMs` INTEGER, `lastTotalLatencyMs` INTEGER, `lastCheckedMs` INTEGER, `createdAtMs` INTEGER NOT NULL, `isArchived` INTEGER NOT NULL DEFAULT 0, `archivedAtMs` INTEGER, `lastOkMs` INTEGER, `consecutiveArchiveFails` INTEGER NOT NULL DEFAULT 0, `lastArchiveFailMs` INTEGER, `endpointFingerprint` TEXT, `originSubscriptionName` TEXT, `isPinnedInArchive` INTEGER NOT NULL DEFAULT 0)")
                        sqLiteDb.execSQL("INSERT INTO custom_servers (subscriptionId, remarks, protocol, network, security, hasFragment, socksHost, socksPort, ruDomainsCount, emptyIpEntriesCount, rawJson, isActive, bannedUntilMs, createdAtMs) VALUES (1, 'NL-Migrated', 'vless', 'xhttp', 'tls', 1, '127.0.0.1', 10808, 0, 0, '{}', 1, 0, 1)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build()
        )
        val rawDb = helper.writableDatabase
        AppDatabase.MIGRATION_6_7.migrate(rawDb)
        rawDb.execSQL("UPDATE custom_servers SET lastAdStatus = 'ADBLOCK_DNS', lastGoogleCountry = 'NL', lastAdDetail = 'AdBlock: 3/3' WHERE remarks = 'NL-Migrated'")
        rawDb.query("SELECT lastAdStatus, lastGoogleCountry, lastAdDetail FROM custom_servers").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("ADBLOCK_DNS", c.getString(0))
            assertEquals("NL", c.getString(1))
            assertEquals("AdBlock: 3/3", c.getString(2))
        }
        helper.close()

        val id = db.customServerDao().insert(sampleServerEntity(1L, "DE-AdCheck", "DE", active = true))
        db.customServerDao().updateAdStatus(id, "NO_ADS_GEO", "RU", "Без рекл.: Google видит RU (CF: DE)")
        val saved = db.customServerDao().getAllOnce().first { it.id == id }
        assertEquals("NO_ADS_GEO", saved.lastAdStatus)
        assertEquals("RU", saved.lastGoogleCountry)
    }

    @Test
    fun `ServersScreen shows ad-block pills and filters by NO_ADS chip`() {
        val noAdsGeo = sampleServerEntity(1L, "NL-NoAds-RU", "NL", active = true, gmOk = false).copy(
            id = 11L,
            lastYoutubeOk = true,
            lastTelegramOk = true,
            lastAdStatus = "NO_ADS_GEO",
            lastGoogleCountry = "RU"
        )
        val adBlockServer = sampleServerEntity(1L, "DE-AdBlock", "DE", active = false, gmOk = true).copy(
            id = 12L,
            lastYoutubeOk = true,
            lastTelegramOk = true,
            lastAdStatus = "ADBLOCK_DNS",
            lastGoogleCountry = "DE"
        )
        val adsServer = sampleServerEntity(1L, "US-WithAds", "US", active = false, gmOk = true).copy(
            id = 13L,
            lastYoutubeOk = true,
            lastTelegramOk = true,
            lastAdStatus = "ADS_LIKELY",
            lastGoogleCountry = "US"
        )

        composeRule.setContent {
            V2FailoverTheme {
                ServersScreen(
                    state = MainUiState(servers = listOf(noAdsGeo, adBlockServer, adsServer)),
                    onScanAll = {},
                    onScanService = { _, _ -> },
                    onProbeServer = {},
                    onStopScan = {},
                    onSelectBestGemini = {},
                    onRefreshSubscriptions = {},
                    onImportText = { _, _ -> },
                    onImportUrl = { _, _ -> },
                    onImportFile = {},
                    onLoadSample = {},
                    onSetActive = {},
                    onInspectPatch = {},
                    onDismissPatch = {},
                    onUnban = {},
                    onDelete = {},
                    onShowMessage = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("probe_server_button_11"))
        composeRule.onNodeWithText("Без рекл. (RU)").assertExists()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("probe_server_button_12"))
        composeRule.onNodeWithText("AdBlock").assertExists()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("probe_server_button_13"))
        composeRule.onNodeWithText("С рекл.").assertExists()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("filter_chip_no_ads"))
        composeRule.onNodeWithTag("filter_chip_no_ads").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("probe_server_button_11"))
        composeRule.onNodeWithText("NL-NoAds-RU").assertExists()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("probe_server_button_12"))
        composeRule.onNodeWithText("DE-AdBlock").assertExists()
        composeRule.onNodeWithText("US-WithAds").assertDoesNotExist()
    }

    @Test
    fun `resolveGitHubReleasesUrl normalizes repo URL and falls back to BuildConfig`() {
        assertEquals(
            "https://github.com/alice/v2failover/releases",
            resolveGitHubReleasesUrl("https://github.com/alice/v2failover", "")
        )
        assertEquals(
            "https://github.com/alice/v2failover/releases/tag/v1.2.0",
            resolveGitHubReleasesUrl("https://github.com/alice/v2failover/releases/tag/v1.2.0", "")
        )
        assertEquals(
            "https://github.com/alice/v2failover/releases/tag/v1.2.0",
            resolveGitHubReleasesUrl("", "https://github.com/alice/v2failover/releases/tag/v1.2.0")
        )
        assertNull(resolveGitHubReleasesUrl("javascript:alert(1)", ""))
        assertNull(resolveGitHubReleasesUrl("", ""))
    }

    @Test
    fun `SettingsScreen shows app version and GitHub Releases link at bottom`() {
        composeRule.setContent {
            V2FailoverTheme {
                SettingsScreen(
                    settings = AppSettings(githubRepoUrl = "https://github.com/alice/v2failover"),
                    onOpenSplitTunnel = {},
                    onSave = {},
                    onShowMessage = {}
                )
            }
        }
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("settings_github_release_link"))
        composeRule.onNodeWithTag("settings_app_version").assertExists()
        composeRule.onNodeWithTag("settings_github_release_link").assertExists()
    }

    private fun sampleServerEntity(
        subId: Long,
        remarks: String,
        cc: String,
        active: Boolean,
        gmOk: Boolean? = null
    ) = CustomServerEntity(
        subscriptionId = subId,
        remarks = remarks,
        countryCode = cc,
        countryFlag = CountryExtractor.flagFromIso(cc),
        routeGroup = null,
        protocol = "vless",
        network = "xhttp",
        networkMode = "packet-up",
        security = "tls",
        hasFragment = true,
        socksHost = "127.0.0.1",
        socksPort = 10808,
        ruDomainsCount = 0,
        emptyIpEntriesCount = 0,
        rawJson = SampleConfigProvider.userExampleJson,
        isActive = active,
        lastGeminiOk = gmOk
    )
}
