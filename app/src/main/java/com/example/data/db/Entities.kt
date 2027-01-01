package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "subscriptions")
data class SubscriptionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val url: String? = null,
    val lastUpdatedMs: Long = System.currentTimeMillis(),
    val uploadBytes: Long? = null,
    val downloadBytes: Long? = null,
    val totalBytes: Long? = null,
    val expireAtSec: Long? = null,
    val announce: String? = null,
    val announceUrl: String? = null,
    val supportUrl: String? = null,
    val webPageUrl: String? = null,
    val updateIntervalHours: Int? = null
) {
    val hasMetadata: Boolean
        get() = uploadBytes != null ||
            downloadBytes != null ||
            totalBytes != null ||
            expireAtSec != null ||
            !announce.isNullOrBlank() ||
            !announceUrl.isNullOrBlank() ||
            !supportUrl.isNullOrBlank() ||
            !webPageUrl.isNullOrBlank()
}

@Entity(tableName = "custom_servers")
data class CustomServerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val subscriptionId: Long,
    val remarks: String,
    val countryCode: String?,
    val countryFlag: String?,
    val routeGroup: String?,
    val protocol: String,
    val network: String,
    val networkMode: String?,
    val security: String,
    val hasFragment: Boolean,
    val socksHost: String,
    val socksPort: Int,
    val ruDomainsCount: Int,
    val emptyIpEntriesCount: Int,
    val rawJson: String,
    val isActive: Boolean = false,
    val isFavorite: Boolean = false,
    val bannedUntilMs: Long = 0L,
    val lastYoutubeOk: Boolean? = null,
    val lastTelegramOk: Boolean? = null,
    val lastGeminiOk: Boolean? = null,
    val lastYoutubeDetail: String? = null,
    val lastTelegramDetail: String? = null,
    val lastGeminiDetail: String? = null,
    val lastYoutubeLatencyMs: Long? = null,
    val lastTelegramLatencyMs: Long? = null,
    val lastGeminiLatencyMs: Long? = null,
    val lastTotalLatencyMs: Long? = null,
    val lastCheckedMs: Long? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val isArchived: Boolean = false,
    val archivedAtMs: Long? = null,
    val lastOkMs: Long? = null,
    val consecutiveArchiveFails: Int = 0,
    val lastArchiveFailMs: Long? = null,
    val endpointFingerprint: String? = null,
    val originSubscriptionName: String? = null,
    val isPinnedInArchive: Boolean = false,
    val lastAdStatus: String? = null,
    val lastGoogleCountry: String? = null,
    val lastAdDetail: String? = null
)

@Entity(tableName = "probe_logs")
data class ProbeLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long = System.currentTimeMillis(),
    val eventType: String, // PROBE_OK, PROBE_FAIL, SWITCH, INFO, ERROR
    val serverRemarks: String,
    val youtubeOk: Boolean?,
    val telegramOk: Boolean?,
    val geminiOk: Boolean? = null,
    val totalLatencyMs: Long?,
    val details: String
)
