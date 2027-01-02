package com.example.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class SplitTunnelMode {
    ALL,
    BYPASS_SELECTED,
    VPN_ONLY_SELECTED
}

enum class ArchiveProbeMode {
    MANUAL,
    DAILY,
    SOFT_BG
}

private val Context.dataStore by preferencesDataStore(name = "v2failover_settings")

data class AppSettings(
    val useSocksProxy: Boolean = true,
    val socksHost: String = "127.0.0.1",
    val socksPort: Int = 10808,
    val autoDetectPortFromConfig: Boolean = true,
    val ytVideoId: String = "jNQXAC9IVRw",
    val ytClientName: String = "AUTO",
    val ytClientVersion: String = "",
    val ytApiKey: String = "",
    val ytMinBytes: Int = 65536,
    val tgDcEndpointsRaw: String = "149.154.167.51:443,149.154.167.91:443",
    val checkIntervalSec: Int = 45,
    val standbyProbeEnabled: Boolean = true,
    val standbyProbeIntervalSec: Int = 90,
    val retryDelaySec: Int = 10,
    val failThreshold: Int = 2,
    val autoSwitchEnabled: Boolean = true,
    val switchCooldownSec: Int = 60,
    val banTtlMinutes: Int = 8,
    val maxParallelProbes: Int = 2,
    val slimRuLists: Boolean = true,
    val requireGemini: Boolean = false,
    val archiveDeleteAfterDays: Int = 5,
    val archiveDeleteAfterFails: Int = 4,
    val archiveProbeMode: ArchiveProbeMode = ArchiveProbeMode.SOFT_BG,
    val archiveProbeIntervalHours: Int = 6,
    val splitTunnelMode: SplitTunnelMode = SplitTunnelMode.ALL,
    val splitTunnelPackages: Set<String> = emptySet(),
    val githubRepoUrl: String = "",
    val autoUpdateSubscriptionsEnabled: Boolean = false,
    val subscriptionUpdateIntervalHours: Int = 12
) {
    val tgDcList: List<Pair<String, Int>>
        get() = tgDcEndpointsRaw.split(",")
            .mapNotNull { entry ->
                val parts = entry.trim().split(":")
                if (parts.size == 2) {
                    val host = parts[0].trim()
                    val port = parts[1].trim().toIntOrNull()
                    if (host.isNotEmpty() && port != null && port in 1..65535) host to port else null
                } else null
            }
            .ifEmpty {
                listOf("149.154.167.51" to 443, "149.154.167.91" to 443)
            }
}

class AppSettingsRepository(private val context: Context) {

    private object Keys {
        val USE_SOCKS = booleanPreferencesKey("use_socks")
        val SOCKS_HOST = stringPreferencesKey("socks_host")
        val SOCKS_PORT = intPreferencesKey("socks_port")
        val AUTO_PORT = booleanPreferencesKey("auto_port")
        val YT_VIDEO_ID = stringPreferencesKey("yt_video_id")
        val YT_CLIENT = stringPreferencesKey("yt_client")
        val YT_VERSION = stringPreferencesKey("yt_version")
        val YT_API_KEY = stringPreferencesKey("yt_api_key")
        val YT_MIN_BYTES = intPreferencesKey("yt_min_bytes")
        val TG_DCS = stringPreferencesKey("tg_dcs")
        val CHECK_INTERVAL = intPreferencesKey("check_interval_sec")
        val STANDBY_PROBE_ENABLED = booleanPreferencesKey("standby_probe_enabled")
        val STANDBY_PROBE_INTERVAL = intPreferencesKey("standby_probe_interval_sec")
        val RETRY_DELAY = intPreferencesKey("retry_delay_sec")
        val FAIL_THRESHOLD = intPreferencesKey("fail_threshold")
        val AUTO_SWITCH_ENABLED = booleanPreferencesKey("auto_switch_enabled")
        val COOLDOWN = intPreferencesKey("cooldown_sec")
        val BAN_TTL = intPreferencesKey("ban_ttl_min")
        val MAX_PARALLEL = intPreferencesKey("max_parallel")
        val SLIM_RU = booleanPreferencesKey("slim_ru_lists")
        val REQUIRE_GEMINI = booleanPreferencesKey("require_gemini")
        val ARCHIVE_DELETE_DAYS = intPreferencesKey("archive_delete_days")
        val ARCHIVE_DELETE_FAILS = intPreferencesKey("archive_delete_fails")
        val ARCHIVE_PROBE_MODE = stringPreferencesKey("archive_probe_mode")
        val ARCHIVE_PROBE_INTERVAL_HOURS = intPreferencesKey("archive_probe_interval_hours")
        val SPLIT_MODE = stringPreferencesKey("split_tunnel_mode")
        val SPLIT_PACKAGES = stringSetPreferencesKey("split_tunnel_packages")
        val GITHUB_REPO_URL = stringPreferencesKey("github_repo_url")
        val AUTO_UPDATE_SUBS = booleanPreferencesKey("auto_update_subs_enabled")
        val SUB_UPDATE_INTERVAL_HOURS = intPreferencesKey("sub_update_interval_hours")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            useSocksProxy = prefs[Keys.USE_SOCKS] ?: true,
            socksHost = prefs[Keys.SOCKS_HOST] ?: "127.0.0.1",
            socksPort = prefs[Keys.SOCKS_PORT] ?: 10808,
            autoDetectPortFromConfig = prefs[Keys.AUTO_PORT] ?: true,
            ytVideoId = prefs[Keys.YT_VIDEO_ID] ?: "jNQXAC9IVRw",
            ytClientName = prefs[Keys.YT_CLIENT]?.let { saved ->
                val ver = prefs[Keys.YT_VERSION].orEmpty()
                if (saved == "IOS" && ver == "19.45.4") "AUTO" else saved
            } ?: "AUTO",
            ytClientVersion = prefs[Keys.YT_VERSION]?.let { ver ->
                if (ver == "19.45.4") "" else ver
            } ?: "",
            ytApiKey = prefs[Keys.YT_API_KEY] ?: "",
            ytMinBytes = prefs[Keys.YT_MIN_BYTES] ?: 65536,
            tgDcEndpointsRaw = prefs[Keys.TG_DCS] ?: "149.154.167.51:443,149.154.167.91:443",
            checkIntervalSec = prefs[Keys.CHECK_INTERVAL] ?: 45,
            standbyProbeEnabled = prefs[Keys.STANDBY_PROBE_ENABLED] ?: true,
            standbyProbeIntervalSec = prefs[Keys.STANDBY_PROBE_INTERVAL] ?: 90,
            retryDelaySec = prefs[Keys.RETRY_DELAY] ?: 10,
            failThreshold = prefs[Keys.FAIL_THRESHOLD] ?: 2,
            autoSwitchEnabled = prefs[Keys.AUTO_SWITCH_ENABLED] ?: true,
            switchCooldownSec = prefs[Keys.COOLDOWN] ?: 60,
            banTtlMinutes = prefs[Keys.BAN_TTL] ?: 8,
            maxParallelProbes = prefs[Keys.MAX_PARALLEL] ?: 2,
            slimRuLists = prefs[Keys.SLIM_RU] ?: true,
            requireGemini = prefs[Keys.REQUIRE_GEMINI] ?: false,
            archiveDeleteAfterDays = prefs[Keys.ARCHIVE_DELETE_DAYS] ?: 5,
            archiveDeleteAfterFails = prefs[Keys.ARCHIVE_DELETE_FAILS] ?: 4,
            archiveProbeMode = prefs[Keys.ARCHIVE_PROBE_MODE]?.let { raw ->
                runCatching { ArchiveProbeMode.valueOf(raw) }.getOrNull()
            } ?: ArchiveProbeMode.SOFT_BG,
            archiveProbeIntervalHours = prefs[Keys.ARCHIVE_PROBE_INTERVAL_HOURS] ?: 6,
            splitTunnelMode = prefs[Keys.SPLIT_MODE]?.let { raw ->
                runCatching { SplitTunnelMode.valueOf(raw) }.getOrNull()
            } ?: SplitTunnelMode.ALL,
            splitTunnelPackages = prefs[Keys.SPLIT_PACKAGES] ?: emptySet(),
            githubRepoUrl = prefs[Keys.GITHUB_REPO_URL] ?: "",
            autoUpdateSubscriptionsEnabled = prefs[Keys.AUTO_UPDATE_SUBS] ?: false,
            subscriptionUpdateIntervalHours = prefs[Keys.SUB_UPDATE_INTERVAL_HOURS] ?: 12
        )
    }

    suspend fun getSnapshot(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        val current = getSnapshot()
        val next = transform(current)
        context.dataStore.edit { prefs ->
            prefs[Keys.USE_SOCKS] = next.useSocksProxy
            prefs[Keys.SOCKS_HOST] = next.socksHost.trim().ifBlank { "127.0.0.1" }
            prefs[Keys.SOCKS_PORT] = next.socksPort.coerceIn(1, 65535)
            prefs[Keys.AUTO_PORT] = next.autoDetectPortFromConfig
            prefs[Keys.YT_VIDEO_ID] = next.ytVideoId.trim().ifBlank { "jNQXAC9IVRw" }
            prefs[Keys.YT_CLIENT] = next.ytClientName.trim().ifBlank { "AUTO" }
            prefs[Keys.YT_VERSION] = next.ytClientVersion.trim()
            prefs[Keys.YT_API_KEY] = next.ytApiKey.trim()
            prefs[Keys.YT_MIN_BYTES] = next.ytMinBytes.coerceIn(16384, 262144)
            prefs[Keys.TG_DCS] = next.tgDcEndpointsRaw.trim()
            prefs[Keys.CHECK_INTERVAL] = next.checkIntervalSec.coerceIn(15, 300)
            prefs[Keys.STANDBY_PROBE_ENABLED] = next.standbyProbeEnabled
            prefs[Keys.STANDBY_PROBE_INTERVAL] = next.standbyProbeIntervalSec.coerceIn(30, 600)
            prefs[Keys.RETRY_DELAY] = next.retryDelaySec.coerceIn(3, 60)
            prefs[Keys.FAIL_THRESHOLD] = next.failThreshold.coerceIn(1, 5)
            prefs[Keys.AUTO_SWITCH_ENABLED] = next.autoSwitchEnabled
            prefs[Keys.COOLDOWN] = next.switchCooldownSec.coerceIn(15, 300)
            prefs[Keys.BAN_TTL] = next.banTtlMinutes.coerceIn(1, 60)
            prefs[Keys.MAX_PARALLEL] = next.maxParallelProbes.coerceIn(1, 3)
            prefs[Keys.SLIM_RU] = next.slimRuLists
            prefs[Keys.REQUIRE_GEMINI] = next.requireGemini
            prefs[Keys.ARCHIVE_DELETE_DAYS] = next.archiveDeleteAfterDays.coerceIn(1, 30)
            prefs[Keys.ARCHIVE_DELETE_FAILS] = next.archiveDeleteAfterFails.coerceIn(2, 10)
            prefs[Keys.ARCHIVE_PROBE_MODE] = next.archiveProbeMode.name
            prefs[Keys.ARCHIVE_PROBE_INTERVAL_HOURS] = next.archiveProbeIntervalHours.coerceIn(1, 24)
            prefs[Keys.SPLIT_MODE] = next.splitTunnelMode.name
            prefs[Keys.SPLIT_PACKAGES] = next.splitTunnelPackages
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
            prefs[Keys.GITHUB_REPO_URL] = next.githubRepoUrl.trim()
            prefs[Keys.AUTO_UPDATE_SUBS] = next.autoUpdateSubscriptionsEnabled
            prefs[Keys.SUB_UPDATE_INTERVAL_HOURS] = next.subscriptionUpdateIntervalHours.coerceIn(1, 168)
        }
    }
}
