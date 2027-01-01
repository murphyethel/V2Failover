package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface SubscriptionDao {
    @Query("SELECT * FROM subscriptions ORDER BY lastUpdatedMs DESC")
    fun observeAll(): Flow<List<SubscriptionEntity>>

    @Query("SELECT * FROM subscriptions ORDER BY lastUpdatedMs DESC")
    suspend fun getAllOnce(): List<SubscriptionEntity>

    @Query("SELECT * FROM subscriptions WHERE name = :name LIMIT 1")
    suspend fun findByName(name: String): SubscriptionEntity?

    @Query("SELECT * FROM subscriptions WHERE url = :url LIMIT 1")
    suspend fun findByUrl(url: String): SubscriptionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: SubscriptionEntity): Long

    @Query("UPDATE subscriptions SET lastUpdatedMs = :ts WHERE id = :id")
    suspend fun updateTimestamp(id: Long, ts: Long)

    @Query("SELECT * FROM subscriptions WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): SubscriptionEntity?

    @Query("UPDATE subscriptions SET name = :name, lastUpdatedMs = :ts WHERE id = :id")
    suspend fun updateNameAndTimestamp(id: Long, name: String, ts: Long)

    @Query(
        """
        UPDATE subscriptions
        SET name = :name,
            lastUpdatedMs = :ts,
            uploadBytes = :uploadBytes,
            downloadBytes = :downloadBytes,
            totalBytes = :totalBytes,
            expireAtSec = :expireAtSec,
            announce = :announce,
            announceUrl = :announceUrl,
            supportUrl = :supportUrl,
            webPageUrl = :webPageUrl,
            updateIntervalHours = :updateIntervalHours
        WHERE id = :id
        """
    )
    suspend fun updateMetadata(
        id: Long,
        name: String,
        ts: Long,
        uploadBytes: Long?,
        downloadBytes: Long?,
        totalBytes: Long?,
        expireAtSec: Long?,
        announce: String?,
        announceUrl: String?,
        supportUrl: String?,
        webPageUrl: String?,
        updateIntervalHours: Int?
    )

    @Query("UPDATE subscriptions SET name = :name, url = :url WHERE id = :id")
    suspend fun updateDetails(id: Long, name: String, url: String?)

    @Query("DELETE FROM subscriptions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM subscriptions")
    suspend fun deleteAll()
}

@Dao
interface CustomServerDao {
    @Query("SELECT * FROM custom_servers ORDER BY isActive DESC, countryCode ASC, remarks ASC")
    fun observeAll(): Flow<List<CustomServerEntity>>

    @Query("SELECT * FROM custom_servers ORDER BY isActive DESC, countryCode ASC, remarks ASC")
    suspend fun getAllOnce(): List<CustomServerEntity>

    @Query("SELECT * FROM custom_servers WHERE isActive = 1 LIMIT 1")
    suspend fun getActiveOnce(): CustomServerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(servers: List<CustomServerEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(server: CustomServerEntity): Long

    @Query("UPDATE custom_servers SET isActive = 0")
    suspend fun clearAllActive()

    @Query("UPDATE custom_servers SET isActive = 1 WHERE id = :id")
    suspend fun markActive(id: Long)

    @Transaction
    suspend fun setActiveServer(id: Long) {
        clearAllActive()
        markActive(id)
    }

    @Query(
        """
        UPDATE custom_servers
        SET lastYoutubeOk = :ytOk,
            lastTelegramOk = :tgOk,
            lastGeminiOk = :geminiOk,
            lastYoutubeDetail = :ytDetail,
            lastTelegramDetail = :tgDetail,
            lastGeminiDetail = :geminiDetail,
            lastYoutubeLatencyMs = :ytLatencyMs,
            lastTelegramLatencyMs = :tgLatencyMs,
            lastGeminiLatencyMs = :geminiLatencyMs,
            lastTotalLatencyMs = :latencyMs,
            lastCheckedMs = :checkedMs
        WHERE id = :id
        """
    )
    suspend fun updateProbeStatus(
        id: Long,
        ytOk: Boolean,
        tgOk: Boolean,
        geminiOk: Boolean?,
        ytDetail: String,
        tgDetail: String,
        geminiDetail: String?,
        ytLatencyMs: Long?,
        tgLatencyMs: Long?,
        geminiLatencyMs: Long?,
        latencyMs: Long,
        checkedMs: Long
    )

    @Query(
        """
        UPDATE custom_servers
        SET lastYoutubeOk = :ytOk,
            lastYoutubeDetail = :ytDetail,
            lastYoutubeLatencyMs = :ytLatencyMs,
            lastCheckedMs = :checkedMs
        WHERE id = :id
        """
    )
    suspend fun updateYouTubeStatus(
        id: Long,
        ytOk: Boolean,
        ytDetail: String,
        ytLatencyMs: Long?,
        checkedMs: Long
    )

    @Query(
        """
        UPDATE custom_servers
        SET lastTelegramOk = :tgOk,
            lastTelegramDetail = :tgDetail,
            lastTelegramLatencyMs = :tgLatencyMs,
            lastCheckedMs = :checkedMs
        WHERE id = :id
        """
    )
    suspend fun updateTelegramStatus(
        id: Long,
        tgOk: Boolean,
        tgDetail: String,
        tgLatencyMs: Long?,
        checkedMs: Long
    )

    @Query(
        """
        UPDATE custom_servers
        SET lastGeminiOk = :geminiOk,
            lastGeminiDetail = :geminiDetail,
            lastGeminiLatencyMs = :geminiLatencyMs,
            lastCheckedMs = :checkedMs
        WHERE id = :id
        """
    )
    suspend fun updateGeminiStatus(
        id: Long,
        geminiOk: Boolean,
        geminiDetail: String,
        geminiLatencyMs: Long?,
        checkedMs: Long
    )

    @Query(
        """
        UPDATE custom_servers
        SET lastAdStatus = :adStatus,
            lastGoogleCountry = :googleCountry,
            lastAdDetail = :adDetail
        WHERE id = :id
        """
    )
    suspend fun updateAdStatus(
        id: Long,
        adStatus: String?,
        googleCountry: String?,
        adDetail: String?
    )

    @Query("UPDATE custom_servers SET lastGoogleCountry = :googleCountry WHERE id = :id")
    suspend fun updateGoogleCountry(
        id: Long,
        googleCountry: String?
    )

    @Query("UPDATE custom_servers SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun updateFavorite(id: Long, isFavorite: Boolean)

    @Query("UPDATE custom_servers SET bannedUntilMs = :untilMs WHERE id = :id")
    suspend fun updateBanUntil(id: Long, untilMs: Long)

    @Query("DELETE FROM custom_servers WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM custom_servers WHERE subscriptionId = :subId")
    suspend fun getBySubscriptionOnce(subId: Long): List<CustomServerEntity>

    @Query("DELETE FROM custom_servers WHERE subscriptionId = :subId")
    suspend fun deleteBySubscription(subId: Long)

    @Query("DELETE FROM custom_servers WHERE subscriptionId = :subId AND isArchived = 0")
    suspend fun deleteNonArchivedBySubscription(subId: Long)

    @Query("SELECT * FROM custom_servers WHERE isArchived = 1 ORDER BY isActive DESC, isPinnedInArchive DESC, lastOkMs DESC, archivedAtMs DESC")
    suspend fun getArchivedOnce(): List<CustomServerEntity>

    @Query("UPDATE custom_servers SET lastOkMs = :lastOkMs, consecutiveArchiveFails = 0, lastArchiveFailMs = NULL WHERE id = :id")
    suspend fun markServerOk(id: Long, lastOkMs: Long)

    @Query("UPDATE custom_servers SET consecutiveArchiveFails = :fails, lastArchiveFailMs = :failMs WHERE id = :id")
    suspend fun updateArchiveFails(id: Long, fails: Int, failMs: Long)

    @Query("UPDATE custom_servers SET isPinnedInArchive = :pinned WHERE id = :id")
    suspend fun updateArchivePinned(id: Long, pinned: Boolean)

    @Query("DELETE FROM custom_servers WHERE isArchived = 1 AND isActive = 0 AND isPinnedInArchive = 0")
    suspend fun deleteAllUnpinnedArchived()

    @Query("DELETE FROM custom_servers WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM custom_servers")
    suspend fun deleteAll()

    @Transaction
    suspend fun replaceSubscriptionServers(subId: Long, servers: List<CustomServerEntity>): List<Long> {
        deleteBySubscription(subId)
        return insertAll(servers)
    }

    @Transaction
    suspend fun applySubscriptionRefreshWithArchive(
        subId: Long,
        serversToInsert: List<CustomServerEntity>,
        archivedIdsToRemove: List<Long>
    ): List<Long> {
        deleteNonArchivedBySubscription(subId)
        if (archivedIdsToRemove.isNotEmpty()) {
            deleteByIds(archivedIdsToRemove)
        }
        return insertAll(serversToInsert)
    }
}

@Dao
interface ProbeLogDao {
    @Query("SELECT * FROM probe_logs ORDER BY timestampMs DESC LIMIT 200")
    fun observeRecent(): Flow<List<ProbeLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: ProbeLogEntity)

    @Query("DELETE FROM probe_logs")
    suspend fun clearAll()
}
