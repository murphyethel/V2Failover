package com.example.core

import com.example.data.db.CustomServerEntity
import com.example.data.db.SubscriptionEntity
import com.example.data.prefs.AppSettings
import com.example.data.prefs.ArchiveProbeMode
import com.example.data.prefs.SplitTunnelMode
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AppBackupData(
    val schemaVersion: Int,
    val appVersionName: String?,
    val appVersionCode: Int?,
    val exportedAtMs: Long,
    val settings: AppSettings?,
    val subscriptions: List<SubscriptionEntity>,
    val servers: List<CustomServerEntity>
) {
    val archivedCount: Int get() = servers.count { it.isArchived }
    val activeSubscriptionsServersCount: Int get() = servers.count { !it.isArchived }
    val favoritesCount: Int get() = servers.count { it.isFavorite }
}

sealed interface BackupParseResult {
    data class Success(val backup: AppBackupData) : BackupParseResult
    data class Error(val message: String) : BackupParseResult
}

enum class BackupRestoreMode {
    REPLACE,
    MERGE
}

object BackupManager {
    const val FORMAT_ID = "v2failover_backup"
    const val CURRENT_SCHEMA_VERSION = 1

    fun suggestedFileName(nowMs: Long = System.currentTimeMillis()): String {
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))
        return "v2failover-backup-$dateStr.json"
    }

    fun exportToJson(
        settings: AppSettings,
        subscriptions: List<SubscriptionEntity>,
        servers: List<CustomServerEntity>,
        appVersionName: String,
        appVersionCode: Int,
        exportedAtMs: Long = System.currentTimeMillis()
    ): String {
        val root = JSONObject().apply {
            put("format", FORMAT_ID)
            put("schemaVersion", CURRENT_SCHEMA_VERSION)
            put("appVersionName", appVersionName)
            put("appVersionCode", appVersionCode)
            put("exportedAtMs", exportedAtMs)
            put("settings", encodeSettings(settings))
            put("subscriptions", JSONArray().apply {
                subscriptions.forEach { put(encodeSubscription(it)) }
            })
            put("servers", JSONArray().apply {
                servers.forEach { put(encodeServer(it)) }
            })
        }
        return root.toString(2)
    }

    fun parseFromJson(rawJson: String): BackupParseResult {
        val trimmed = rawJson.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) {
            return BackupParseResult.Error("Выбранный файл пуст")
        }
        val root = try {
            JSONObject(trimmed)
        } catch (e: Exception) {
            return BackupParseResult.Error("Файл не является корректным JSON: ${e.message ?: "ошибка разбора"}")
        }

        val format = root.optNullableString("format")
        if (format != FORMAT_ID) {
            return BackupParseResult.Error(
                "Это не файл резервной копии V2Failover (для обычных подписок используйте импорт на вкладке «Серверы»)"
            )
        }

        val schemaVersion = root.optInt("schemaVersion", 1)
        if (schemaVersion < 1) {
            return BackupParseResult.Error("Неподдерживаемая версия формата резервной копии: $schemaVersion")
        }

        val appVersionName = root.optNullableString("appVersionName")
        val appVersionCode = root.optNullableInt("appVersionCode")
        val exportedAtMs = root.optLong("exportedAtMs", System.currentTimeMillis())

        val settings = root.optJSONObject("settings")?.let { decodeSettings(it) }

        val subsArray = root.optJSONArray("subscriptions") ?: JSONArray()
        val subscriptions = buildList {
            for (i in 0 until subsArray.length()) {
                val obj = subsArray.optJSONObject(i) ?: continue
                add(decodeSubscription(obj, fallbackIndex = i + 1))
            }
        }

        val serversArray = root.optJSONArray("servers") ?: JSONArray()
        val servers = buildList {
            for (i in 0 until serversArray.length()) {
                val obj = serversArray.optJSONObject(i) ?: continue
                val raw = obj.optNullableString("rawJson")
                if (raw.isNullOrBlank()) continue
                add(decodeServer(obj, raw))
            }
        }

        if (settings == null && subscriptions.isEmpty() && servers.isEmpty()) {
            return BackupParseResult.Error("Резервная копия не содержит настроек, подписок или серверов")
        }

        return BackupParseResult.Success(
            AppBackupData(
                schemaVersion = schemaVersion,
                appVersionName = appVersionName,
                appVersionCode = appVersionCode,
                exportedAtMs = exportedAtMs,
                settings = settings,
                subscriptions = subscriptions,
                servers = servers
            )
        )
    }

    private fun encodeSettings(s: AppSettings): JSONObject = JSONObject().apply {
        put("useSocksProxy", s.useSocksProxy)
        put("socksHost", s.socksHost)
        put("socksPort", s.socksPort)
        put("autoDetectPortFromConfig", s.autoDetectPortFromConfig)
        put("ytVideoId", s.ytVideoId)
        put("ytClientName", s.ytClientName)
        put("ytClientVersion", s.ytClientVersion)
        put("ytApiKey", s.ytApiKey)
        put("ytMinBytes", s.ytMinBytes)
        put("tgDcEndpointsRaw", s.tgDcEndpointsRaw)
        put("checkIntervalSec", s.checkIntervalSec)
        put("standbyProbeEnabled", s.standbyProbeEnabled)
        put("standbyProbeIntervalSec", s.standbyProbeIntervalSec)
        put("retryDelaySec", s.retryDelaySec)
        put("failThreshold", s.failThreshold)
        put("autoSwitchEnabled", s.autoSwitchEnabled)
        put("switchCooldownSec", s.switchCooldownSec)
        put("banTtlMinutes", s.banTtlMinutes)
        put("maxParallelProbes", s.maxParallelProbes)
        put("slimRuLists", s.slimRuLists)
        put("requireGemini", s.requireGemini)
        put("archiveDeleteAfterDays", s.archiveDeleteAfterDays)
        put("archiveDeleteAfterFails", s.archiveDeleteAfterFails)
        put("archiveProbeMode", s.archiveProbeMode.name)
        put("archiveProbeIntervalHours", s.archiveProbeIntervalHours)
        put("splitTunnelMode", s.splitTunnelMode.name)
        put("splitTunnelPackages", JSONArray().apply {
            s.splitTunnelPackages.sorted().forEach { put(it) }
        })
        put("githubRepoUrl", s.githubRepoUrl)
        put("autoUpdateSubscriptionsEnabled", s.autoUpdateSubscriptionsEnabled)
        put("subscriptionUpdateIntervalHours", s.subscriptionUpdateIntervalHours)
    }

    private fun decodeSettings(o: JSONObject): AppSettings {
        val d = AppSettings()
        val pkgs = buildSet {
            val arr = o.optJSONArray("splitTunnelPackages")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val pkg = arr.optString(i).trim()
                    if (pkg.isNotEmpty()) add(pkg)
                }
            }
        }
        return AppSettings(
            useSocksProxy = o.optBoolean("useSocksProxy", d.useSocksProxy),
            socksHost = o.optString("socksHost", d.socksHost).ifBlank { d.socksHost },
            socksPort = o.optInt("socksPort", d.socksPort),
            autoDetectPortFromConfig = o.optBoolean("autoDetectPortFromConfig", d.autoDetectPortFromConfig),
            ytVideoId = o.optString("ytVideoId", d.ytVideoId).ifBlank { d.ytVideoId },
            ytClientName = o.optString("ytClientName", d.ytClientName).ifBlank { d.ytClientName },
            ytClientVersion = o.optString("ytClientVersion", d.ytClientVersion),
            ytApiKey = o.optString("ytApiKey", d.ytApiKey),
            ytMinBytes = o.optInt("ytMinBytes", d.ytMinBytes),
            tgDcEndpointsRaw = o.optString("tgDcEndpointsRaw", d.tgDcEndpointsRaw).ifBlank { d.tgDcEndpointsRaw },
            checkIntervalSec = o.optInt("checkIntervalSec", d.checkIntervalSec),
            standbyProbeEnabled = o.optBoolean("standbyProbeEnabled", d.standbyProbeEnabled),
            standbyProbeIntervalSec = o.optInt("standbyProbeIntervalSec", d.standbyProbeIntervalSec),
            retryDelaySec = o.optInt("retryDelaySec", d.retryDelaySec),
            failThreshold = o.optInt("failThreshold", d.failThreshold),
            autoSwitchEnabled = o.optBoolean("autoSwitchEnabled", d.autoSwitchEnabled),
            switchCooldownSec = o.optInt("switchCooldownSec", d.switchCooldownSec),
            banTtlMinutes = o.optInt("banTtlMinutes", d.banTtlMinutes),
            maxParallelProbes = o.optInt("maxParallelProbes", d.maxParallelProbes),
            slimRuLists = o.optBoolean("slimRuLists", d.slimRuLists),
            requireGemini = o.optBoolean("requireGemini", d.requireGemini),
            archiveDeleteAfterDays = o.optInt("archiveDeleteAfterDays", d.archiveDeleteAfterDays),
            archiveDeleteAfterFails = o.optInt("archiveDeleteAfterFails", d.archiveDeleteAfterFails),
            archiveProbeMode = o.optNullableString("archiveProbeMode")?.let { raw ->
                runCatching { ArchiveProbeMode.valueOf(raw) }.getOrNull()
            } ?: d.archiveProbeMode,
            archiveProbeIntervalHours = o.optInt("archiveProbeIntervalHours", d.archiveProbeIntervalHours),
            splitTunnelMode = o.optNullableString("splitTunnelMode")?.let { raw ->
                runCatching { SplitTunnelMode.valueOf(raw) }.getOrNull()
            } ?: d.splitTunnelMode,
            splitTunnelPackages = if (o.has("splitTunnelPackages")) pkgs else d.splitTunnelPackages,
            githubRepoUrl = o.optString("githubRepoUrl", d.githubRepoUrl),
            autoUpdateSubscriptionsEnabled = o.optBoolean("autoUpdateSubscriptionsEnabled", d.autoUpdateSubscriptionsEnabled),
            subscriptionUpdateIntervalHours = o.optInt("subscriptionUpdateIntervalHours", d.subscriptionUpdateIntervalHours).coerceIn(1, 168)
        )
    }

    private fun encodeSubscription(sub: SubscriptionEntity): JSONObject = JSONObject().apply {
        put("id", sub.id)
        put("name", sub.name)
        putNullable("url", sub.url)
        put("lastUpdatedMs", sub.lastUpdatedMs)
        putNullable("uploadBytes", sub.uploadBytes)
        putNullable("downloadBytes", sub.downloadBytes)
        putNullable("totalBytes", sub.totalBytes)
        putNullable("expireAtSec", sub.expireAtSec)
        putNullable("announce", sub.announce)
        putNullable("announceUrl", sub.announceUrl)
        putNullable("supportUrl", sub.supportUrl)
        putNullable("webPageUrl", sub.webPageUrl)
        putNullable("updateIntervalHours", sub.updateIntervalHours)
    }

    private fun decodeSubscription(o: JSONObject, fallbackIndex: Int): SubscriptionEntity {
        val name = o.optNullableString("name")?.trim().orEmpty().ifBlank { "Подписка $fallbackIndex" }
        return SubscriptionEntity(
            id = o.optLong("id", fallbackIndex.toLong()),
            name = name,
            url = o.optNullableString("url")?.trim()?.takeIf { it.isNotEmpty() },
            lastUpdatedMs = o.optLong("lastUpdatedMs", System.currentTimeMillis()),
            uploadBytes = o.optNullableLong("uploadBytes"),
            downloadBytes = o.optNullableLong("downloadBytes"),
            totalBytes = o.optNullableLong("totalBytes"),
            expireAtSec = o.optNullableLong("expireAtSec"),
            announce = o.optNullableString("announce"),
            announceUrl = o.optNullableString("announceUrl"),
            supportUrl = o.optNullableString("supportUrl"),
            webPageUrl = o.optNullableString("webPageUrl"),
            updateIntervalHours = o.optNullableInt("updateIntervalHours")
        )
    }

    private fun encodeServer(s: CustomServerEntity): JSONObject = JSONObject().apply {
        put("subscriptionId", s.subscriptionId)
        put("remarks", s.remarks)
        putNullable("countryCode", s.countryCode)
        putNullable("countryFlag", s.countryFlag)
        putNullable("routeGroup", s.routeGroup)
        put("protocol", s.protocol)
        put("network", s.network)
        putNullable("networkMode", s.networkMode)
        put("security", s.security)
        put("hasFragment", s.hasFragment)
        put("socksHost", s.socksHost)
        put("socksPort", s.socksPort)
        put("ruDomainsCount", s.ruDomainsCount)
        put("emptyIpEntriesCount", s.emptyIpEntriesCount)
        put("rawJson", s.rawJson)
        put("isActive", s.isActive)
        put("isFavorite", s.isFavorite)
        put("bannedUntilMs", s.bannedUntilMs)
        putNullable("lastYoutubeOk", s.lastYoutubeOk)
        putNullable("lastTelegramOk", s.lastTelegramOk)
        putNullable("lastGeminiOk", s.lastGeminiOk)
        putNullable("lastYoutubeDetail", s.lastYoutubeDetail)
        putNullable("lastTelegramDetail", s.lastTelegramDetail)
        putNullable("lastGeminiDetail", s.lastGeminiDetail)
        putNullable("lastYoutubeLatencyMs", s.lastYoutubeLatencyMs)
        putNullable("lastTelegramLatencyMs", s.lastTelegramLatencyMs)
        putNullable("lastGeminiLatencyMs", s.lastGeminiLatencyMs)
        putNullable("lastTotalLatencyMs", s.lastTotalLatencyMs)
        putNullable("lastCheckedMs", s.lastCheckedMs)
        put("createdAtMs", s.createdAtMs)
        put("isArchived", s.isArchived)
        putNullable("archivedAtMs", s.archivedAtMs)
        putNullable("lastOkMs", s.lastOkMs)
        put("consecutiveArchiveFails", s.consecutiveArchiveFails)
        putNullable("lastArchiveFailMs", s.lastArchiveFailMs)
        putNullable("endpointFingerprint", s.endpointFingerprint)
        putNullable("originSubscriptionName", s.originSubscriptionName)
        put("isPinnedInArchive", s.isPinnedInArchive)
        putNullable("lastAdStatus", s.lastAdStatus)
        putNullable("lastGoogleCountry", s.lastGoogleCountry)
        putNullable("lastAdDetail", s.lastAdDetail)
    }

    private fun decodeServer(o: JSONObject, rawJson: String): CustomServerEntity = CustomServerEntity(
        id = 0L,
        subscriptionId = o.optLong("subscriptionId", 0L),
        remarks = o.optNullableString("remarks")?.ifBlank { "Server" } ?: "Server",
        countryCode = o.optNullableString("countryCode"),
        countryFlag = o.optNullableString("countryFlag"),
        routeGroup = o.optNullableString("routeGroup"),
        protocol = o.optNullableString("protocol")?.ifBlank { "unknown" } ?: "unknown",
        network = o.optNullableString("network")?.ifBlank { "tcp" } ?: "tcp",
        networkMode = o.optNullableString("networkMode"),
        security = o.optNullableString("security")?.ifBlank { "none" } ?: "none",
        hasFragment = o.optBoolean("hasFragment", false),
        socksHost = o.optNullableString("socksHost")?.ifBlank { "127.0.0.1" } ?: "127.0.0.1",
        socksPort = o.optInt("socksPort", 10808).coerceIn(1, 65535),
        ruDomainsCount = o.optInt("ruDomainsCount", 0).coerceAtLeast(0),
        emptyIpEntriesCount = o.optInt("emptyIpEntriesCount", 0).coerceAtLeast(0),
        rawJson = rawJson,
        isActive = o.optBoolean("isActive", false),
        isFavorite = o.optBoolean("isFavorite", false),
        bannedUntilMs = o.optLong("bannedUntilMs", 0L),
        lastYoutubeOk = o.optNullableBoolean("lastYoutubeOk"),
        lastTelegramOk = o.optNullableBoolean("lastTelegramOk"),
        lastGeminiOk = o.optNullableBoolean("lastGeminiOk"),
        lastYoutubeDetail = o.optNullableString("lastYoutubeDetail"),
        lastTelegramDetail = o.optNullableString("lastTelegramDetail"),
        lastGeminiDetail = o.optNullableString("lastGeminiDetail"),
        lastYoutubeLatencyMs = o.optNullableLong("lastYoutubeLatencyMs"),
        lastTelegramLatencyMs = o.optNullableLong("lastTelegramLatencyMs"),
        lastGeminiLatencyMs = o.optNullableLong("lastGeminiLatencyMs"),
        lastTotalLatencyMs = o.optNullableLong("lastTotalLatencyMs"),
        lastCheckedMs = o.optNullableLong("lastCheckedMs"),
        createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
        isArchived = o.optBoolean("isArchived", false),
        archivedAtMs = o.optNullableLong("archivedAtMs"),
        lastOkMs = o.optNullableLong("lastOkMs"),
        consecutiveArchiveFails = o.optInt("consecutiveArchiveFails", 0).coerceAtLeast(0),
        lastArchiveFailMs = o.optNullableLong("lastArchiveFailMs"),
        endpointFingerprint = o.optNullableString("endpointFingerprint"),
        originSubscriptionName = o.optNullableString("originSubscriptionName"),
        isPinnedInArchive = o.optBoolean("isPinnedInArchive", false),
        lastAdStatus = o.optNullableString("lastAdStatus"),
        lastGoogleCountry = o.optNullableString("lastGoogleCountry"),
        lastAdDetail = o.optNullableString("lastAdDetail")
    )

    private fun JSONObject.putNullable(key: String, value: Any?) {
        put(key, value ?: JSONObject.NULL)
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key)
    }

    private fun JSONObject.optNullableLong(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        return optLong(key)
    }

    private fun JSONObject.optNullableInt(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        return optInt(key)
    }

    private fun JSONObject.optNullableBoolean(key: String): Boolean? {
        if (!has(key) || isNull(key)) return null
        return optBoolean(key)
    }
}
