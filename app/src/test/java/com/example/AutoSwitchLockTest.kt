package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.db.CustomServerEntity
import com.example.data.db.SubscriptionEntity
import com.example.data.prefs.AppSettingsRepository
import com.example.data.repository.FailoverRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AutoSwitchLockTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var settingsRepo: AppSettingsRepository
    private lateinit var repo: FailoverRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsRepo = AppSettingsRepository(context)
        repo = FailoverRepository(context, db, settingsRepo)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun findWorkingReplacementForActive_returnsNullAndDoesNotBanWhenLocked() = runTest {
        val subId = db.subscriptionDao().insert(SubscriptionEntity(name = "Sub"))
        val activeId = db.customServerDao().insert(
            CustomServerEntity(
                subscriptionId = subId,
                remarks = "Torrent Node",
                countryCode = "NL",
                countryFlag = "🇳🇱",
                routeGroup = null,
                protocol = "vless",
                network = "tcp",
                networkMode = null,
                security = "reality",
                hasFragment = false,
                socksHost = "127.0.0.1",
                socksPort = 10808,
                ruDomainsCount = 0,
                emptyIpEntriesCount = 0,
                rawJson = """{"outbounds":[]}""",
                isActive = true,
                bannedUntilMs = 0L
            )
        )
        db.customServerDao().insert(
            CustomServerEntity(
                subscriptionId = subId,
                remarks = "Backup Node",
                countryCode = "NL",
                countryFlag = "🇳🇱",
                routeGroup = null,
                protocol = "vless",
                network = "tcp",
                networkMode = null,
                security = "reality",
                hasFragment = false,
                socksHost = "127.0.0.1",
                socksPort = 10808,
                ruDomainsCount = 0,
                emptyIpEntriesCount = 0,
                rawJson = """{"outbounds":[]}""",
                isActive = false,
                lastYoutubeOk = true,
                lastTelegramOk = true
            )
        )

        settingsRepo.update { it.copy(autoSwitchEnabled = false) }
        val active = db.customServerDao().getActiveOnce()!!

        val replacement = repo.findWorkingReplacementForActive(active) {}
        assertNull(replacement)

        val reloadedActive = db.customServerDao().getAllOnce().first { it.id == activeId }
        assertEquals(0L, reloadedActive.bannedUntilMs)
    }
}
