package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.BackupManager
import com.example.core.BackupParseResult
import com.example.core.BackupRestoreMode
import com.example.data.db.AppDatabase
import com.example.data.db.CustomServerEntity
import com.example.data.db.SubscriptionEntity
import com.example.data.prefs.AppSettings
import com.example.data.prefs.AppSettingsRepository
import com.example.data.prefs.ArchiveProbeMode
import com.example.data.prefs.SplitTunnelMode
import com.example.data.repository.FailoverRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackupManagerTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var settingsRepo: AppSettingsRepository
    private lateinit var repository: FailoverRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsRepo = AppSettingsRepository(context)
        repository = FailoverRepository(context, db, settingsRepo)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun exportAndParse_roundTripPreservesSettingsSubscriptionsAndServers() {
        val settings = AppSettings(
            useSocksProxy = false,
            socksHost = "127.0.0.1",
            socksPort = 10999,
            autoDetectPortFromConfig = false,
            ytVideoId = "dQw4w9WgXcQ",
            ytClientName = "WEB",
            ytClientVersion = "2.20260101.00.00",
            ytApiKey = "test-key",
            ytMinBytes = 131072,
            tgDcEndpointsRaw = "149.154.167.50:443",
            checkIntervalSec = 60,
            standbyProbeEnabled = false,
            standbyProbeIntervalSec = 120,
            retryDelaySec = 15,
            failThreshold = 3,
            autoSwitchEnabled = false,
            switchCooldownSec = 90,
            banTtlMinutes = 12,
            maxParallelProbes = 3,
            slimRuLists = false,
            requireGemini = true,
            archiveDeleteAfterDays = 10,
            archiveDeleteAfterFails = 6,
            archiveProbeMode = ArchiveProbeMode.DAILY,
            archiveProbeIntervalHours = 12,
            splitTunnelMode = SplitTunnelMode.BYPASS_SELECTED,
            splitTunnelPackages = setOf("ru.sberbankmobile", "org.telegram.messenger"),
            githubRepoUrl = "https://github.com/murphyethel/V2Failover",
            autoUpdateSubscriptionsEnabled = true,
            subscriptionUpdateIntervalHours = 24
        )
        val sub = SubscriptionEntity(
            id = 42L,
            name = "Main Sub",
            url = "https://example.com/sub",
            lastUpdatedMs = 1700000000000L,
            uploadBytes = 1024L,
            downloadBytes = 2048L,
            totalBytes = 10000L,
            expireAtSec = 1800000000L,
            announce = "Hello",
            announceUrl = "https://example.com/news",
            supportUrl = "https://t.me/support",
            webPageUrl = "https://example.com",
            updateIntervalHours = 24
        )
        val activeSrv = CustomServerEntity(
            id = 100L,
            subscriptionId = 42L,
            remarks = "Germany #1",
            countryCode = "DE",
            countryFlag = "🇩🇪",
            routeGroup = "main",
            protocol = "vless",
            network = "tcp",
            networkMode = "reality",
            security = "reality",
            hasFragment = true,
            socksHost = "127.0.0.1",
            socksPort = 10808,
            ruDomainsCount = 50,
            emptyIpEntriesCount = 2,
            rawJson = """{"remarks":"Germany #1","outbounds":[]}""",
            isActive = true,
            isFavorite = true,
            lastYoutubeOk = true,
            lastTelegramOk = true,
            lastGeminiOk = true,
            lastYoutubeLatencyMs = 220L,
            lastTelegramLatencyMs = 140L,
            lastGeminiLatencyMs = 310L,
            lastTotalLatencyMs = 400L,
            lastAdStatus = "NO_ADS_GEO",
            lastGoogleCountry = "RU",
            lastAdDetail = "no ads"
        )
        val archivedSrv = activeSrv.copy(
            id = 101L,
            remarks = "Finland Archived",
            countryCode = "FI",
            countryFlag = "🇫🇮",
            rawJson = """{"remarks":"Finland Archived","outbounds":[]}""",
            isActive = false,
            isFavorite = false,
            isArchived = true,
            archivedAtMs = 1700000100000L,
            isPinnedInArchive = true,
            endpointFingerprint = "fp-fi-1",
            originSubscriptionName = "Main Sub",
            lastAdStatus = null,
            lastGoogleCountry = null
        )

        val json = BackupManager.exportToJson(
            settings = settings,
            subscriptions = listOf(sub),
            servers = listOf(activeSrv, archivedSrv),
            appVersionName = "1.3.0",
            appVersionCode = 5,
            exportedAtMs = 1700000200000L
        )

        val parsed = BackupManager.parseFromJson(json)
        assertTrue(parsed is BackupParseResult.Success)
        val backup = (parsed as BackupParseResult.Success).backup
        assertEquals("1.3.0", backup.appVersionName)
        assertEquals(5, backup.appVersionCode)
        assertEquals(settings, backup.settings)
        assertEquals(1, backup.subscriptions.size)
        assertEquals(sub.name, backup.subscriptions.first().name)
        assertEquals(sub.url, backup.subscriptions.first().url)
        assertEquals(sub.totalBytes, backup.subscriptions.first().totalBytes)
        assertEquals(2, backup.servers.size)
        assertEquals(1, backup.archivedCount)
        assertEquals(1, backup.favoritesCount)
        assertEquals("NO_ADS_GEO", backup.servers[0].lastAdStatus)
        assertEquals("RU", backup.servers[0].lastGoogleCountry)
        assertNull(backup.servers[1].lastAdStatus)
        assertTrue(backup.servers[1].isPinnedInArchive)
        assertTrue(backup.servers[1].isArchived)
    }

    @Test
    fun parseFromJson_rejectsInvalidOrForeignJson() {
        assertTrue(BackupManager.parseFromJson("") is BackupParseResult.Error)
        assertTrue(BackupManager.parseFromJson("not-json") is BackupParseResult.Error)
        assertTrue(BackupManager.parseFromJson("""{"outbounds":[]}""") is BackupParseResult.Error)
    }

    @Test
    fun restoreBackup_replaceAndMergeRemapIdsAndSkipDuplicates() = runTest {
        val oldSubId = db.subscriptionDao().insert(SubscriptionEntity(name = "Existing Sub", url = "https://existing.example/sub"))
        db.customServerDao().insert(
            CustomServerEntity(
                subscriptionId = oldSubId,
                remarks = "Existing Server",
                countryCode = "NL",
                countryFlag = "🇳🇱",
                routeGroup = null,
                protocol = "vless",
                network = "tcp",
                networkMode = null,
                security = "tls",
                hasFragment = false,
                socksHost = "127.0.0.1",
                socksPort = 10808,
                ruDomainsCount = 0,
                emptyIpEntriesCount = 0,
                rawJson = """{"id":"existing"}""",
                isActive = true,
                endpointFingerprint = "fp-existing"
            )
        )

        val backupJson = BackupManager.exportToJson(
            settings = AppSettings(requireGemini = true, checkIntervalSec = 75, splitTunnelMode = SplitTunnelMode.VPN_ONLY_SELECTED, splitTunnelPackages = setOf("com.foo.bar")),
            subscriptions = listOf(
                SubscriptionEntity(id = 77L, name = "Existing Sub", url = "https://existing.example/sub"),
                SubscriptionEntity(id = 88L, name = "New Sub", url = "https://new.example/sub")
            ),
            servers = listOf(
                CustomServerEntity(
                    id = 1L,
                    subscriptionId = 77L,
                    remarks = "Existing Server Dup",
                    countryCode = "NL",
                    countryFlag = "🇳🇱",
                    routeGroup = null,
                    protocol = "vless",
                    network = "tcp",
                    networkMode = null,
                    security = "tls",
                    hasFragment = false,
                    socksHost = "127.0.0.1",
                    socksPort = 10808,
                    ruDomainsCount = 0,
                    emptyIpEntriesCount = 0,
                    rawJson = """{"id":"existing"}""",
                    isActive = false,
                    endpointFingerprint = "fp-existing"
                ),
                CustomServerEntity(
                    id = 2L,
                    subscriptionId = 88L,
                    remarks = "New Server",
                    countryCode = "DE",
                    countryFlag = "🇩🇪",
                    routeGroup = null,
                    protocol = "trojan",
                    network = "ws",
                    networkMode = null,
                    security = "tls",
                    hasFragment = false,
                    socksHost = "127.0.0.1",
                    socksPort = 10808,
                    ruDomainsCount = 0,
                    emptyIpEntriesCount = 0,
                    rawJson = """{"id":"new"}""",
                    isActive = true,
                    isFavorite = true,
                    endpointFingerprint = "fp-new"
                )
            ),
            appVersionName = "1.3.0",
            appVersionCode = 5
        )
        val backup = (BackupManager.parseFromJson(backupJson) as BackupParseResult.Success).backup

        // MERGE without settings overwrite
        val mergeRes = repository.restoreBackup(backup, BackupRestoreMode.MERGE, applySettings = false)
        assertEquals(1, mergeRes.subscriptionsAdded)
        assertEquals(1, mergeRes.serversAdded)
        assertEquals(1, mergeRes.serversSkippedDuplicates)
        assertFalse(mergeRes.settingsApplied)
        assertEquals(2, db.subscriptionDao().getAllOnce().size)
        assertEquals(2, db.customServerDao().getAllOnce().size)
        assertEquals("Existing Server", db.customServerDao().getActiveOnce()?.remarks)

        // REPLACE with settings overwrite
        val replaceRes = repository.restoreBackup(backup, BackupRestoreMode.REPLACE, applySettings = true)
        assertEquals(2, replaceRes.subscriptionsAdded)
        assertEquals(2, replaceRes.serversAdded)
        assertTrue(replaceRes.settingsApplied)
        val restoredActive = db.customServerDao().getActiveOnce()
        assertNotNull(restoredActive)
        assertEquals("New Server", restoredActive?.remarks)
        assertTrue(restoredActive?.isFavorite == true)
        val newSub = db.subscriptionDao().findByUrl("https://new.example/sub")
        assertNotNull(newSub)
        assertEquals(newSub?.id, restoredActive?.subscriptionId)
        val restoredSettings = settingsRepo.getSnapshot()
        assertTrue(restoredSettings.requireGemini)
        assertEquals(75, restoredSettings.checkIntervalSec)
        assertEquals(SplitTunnelMode.VPN_ONLY_SELECTED, restoredSettings.splitTunnelMode)
        assertEquals(setOf("com.foo.bar"), restoredSettings.splitTunnelPackages)
    }
}
