package com.example.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.example.core.AppBackupData
import com.example.core.BackupManager
import com.example.core.BackupRestoreMode
import com.example.core.CandidateProbeSlot
import com.example.core.CustomConfigPatcher
import com.example.core.FailoverEngine
import com.example.core.MultiOutboundBuilder
import com.example.core.ParsedServer
import com.example.core.PatchReport
import com.example.core.ProbeConfig
import com.example.core.ProbeResult
import com.example.core.ProbeService
import com.example.core.SampleConfigProvider
import com.example.core.ServerArchiveManager
import com.example.core.ServiceProbe
import com.example.core.SubscriptionMetadata
import com.example.core.SubscriptionMetadataParser
import com.example.core.SubscriptionParser
import com.example.core.XrayCoreEngine
import com.example.core.YouTubeAdStatus
import com.example.data.db.AppDatabase
import com.example.data.db.CustomServerEntity
import com.example.data.db.ProbeLogEntity
import com.example.data.db.SubscriptionEntity
import com.example.data.prefs.AppSettings
import com.example.data.prefs.AppSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class MonitorRuntimeState(
    val isServiceRunning: Boolean = false,
    val isVpnRunning: Boolean = false,
    val vpnConnectedAtMs: Long? = null,
    val exitIp: String? = null,
    val exitCountryCode: String? = null,
    val isFetchingExitIp: Boolean = false,
    val isProbing: Boolean = false,
    val isBatchScanning: Boolean = false,
    val activeScanService: ProbeService? = null,
    val checkingServerId: Long? = null,
    val isUpdatingSubscriptions: Boolean = false,
    val batchCheckedCount: Int = 0,
    val batchTotalCount: Int = 0,
    val xrayVersion: String = "26.6.27",
    val hasDeviceInternet: Boolean = true,
    val proxyPortReachable: Boolean? = null,
    val effectiveProxyTarget: String = "127.0.0.1:10808",
    val consecutiveFails: Int = 0,
    val lastSwitchAtMs: Long = 0L,
    val lastProbeResult: ProbeResult? = null,
    val standbyActiveCount: Int = 0,
    val standbyLastCheckedMs: Long? = null,
    val archiveActiveSlotsCount: Int = 0,
    val archiveLastCheckedMs: Long? = null,
    val statusHeadline: String = "Готов к проверке и подключению VPN"
)

data class SingleServerProbeSummary(
    val ok: Boolean,
    val detail: String
)

sealed interface ImportResult {
    data class Success(
        val addedCount: Int,
        val subscriptionName: String,
        val updatedExisting: Boolean = false,
        val totalInSubscription: Int = addedCount,
        val removedCount: Int = 0,
        val archivedCount: Int = 0,
        val restoredFromArchiveCount: Int = 0
    ) : ImportResult
    data class Error(val message: String) : ImportResult
}

data class RefreshSubscriptionsResult(
    val updatedSubs: Int,
    val totalServers: Int,
    val addedCount: Int,
    val removedCount: Int,
    val errors: List<String>,
    val archivedCount: Int = 0,
    val restoredFromArchiveCount: Int = 0
)

data class BackupRestoreResult(
    val subscriptionsAdded: Int,
    val serversAdded: Int,
    val serversSkippedDuplicates: Int,
    val settingsApplied: Boolean,
    val mode: BackupRestoreMode
)

class FailoverRepository(
    private val context: Context,
    private val database: AppDatabase,
    val settingsRepo: AppSettingsRepository,
    val probe: ServiceProbe = ServiceProbe(),
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    private val subDao = database.subscriptionDao()
    private val serverDao = database.customServerDao()
    private val logDao = database.probeLogDao()

    val subscriptions: Flow<List<SubscriptionEntity>> = subDao.observeAll()
    val servers: Flow<List<CustomServerEntity>> = serverDao.observeAll()
    val logs: Flow<List<ProbeLogEntity>> = logDao.observeRecent()

    private val _runtime = MutableStateFlow(MonitorRuntimeState())
    val runtime: StateFlow<MonitorRuntimeState> = _runtime.asStateFlow()

    fun setServiceRunning(running: Boolean) {
        _runtime.update {
            it.copy(
                isServiceRunning = running,
                statusHeadline = if (running) "Фоновый мониторинг запущен" else "Фоновый мониторинг остановлен"
            )
        }
    }

    fun setVpnState(running: Boolean, statusText: String) {
        _runtime.update {
            it.copy(
                isVpnRunning = running,
                vpnConnectedAtMs = if (running) (it.vpnConnectedAtMs ?: System.currentTimeMillis()) else null,
                exitIp = if (running) it.exitIp else null,
                exitCountryCode = if (running) it.exitCountryCode else null,
                isFetchingExitIp = if (running) it.isFetchingExitIp else false,
                standbyActiveCount = if (running) it.standbyActiveCount else 0,
                standbyLastCheckedMs = if (running) it.standbyLastCheckedMs else null,
                archiveActiveSlotsCount = if (running) it.archiveActiveSlotsCount else 0,
                xrayVersion = if (running) XrayCoreEngine.version() else it.xrayVersion,
                proxyPortReachable = if (running) true else it.proxyPortReachable,
                statusHeadline = statusText
            )
        }
    }

    fun setStandbyStatus(
        activeCount: Int,
        lastCheckedMs: Long? = _runtime.value.standbyLastCheckedMs,
        archiveSlotsCount: Int = _runtime.value.archiveActiveSlotsCount
    ) {
        _runtime.update {
            it.copy(
                standbyActiveCount = activeCount,
                standbyLastCheckedMs = lastCheckedMs,
                archiveActiveSlotsCount = archiveSlotsCount
            )
        }
    }

    suspend fun refreshExitInfo() {
        if (_runtime.value.isFetchingExitIp) return
        _runtime.update { it.copy(isFetchingExitIp = true) }
        try {
            val settings = settingsRepo.getSnapshot()
            val active = serverDao.getActiveOnce()
            val (host, port) = resolveEffectiveProxy(active, settings)
            val cfg = ProbeConfig(
                useSocksProxy = settings.useSocksProxy,
                socksHost = host,
                socksPort = port,
                connectTimeoutSec = 4,
                readTimeoutSec = 5
            )
            val (cc, ip) = probe.fetchExitInfo(cfg)
            _runtime.update {
                it.copy(
                    exitCountryCode = cc,
                    exitIp = ip,
                    isFetchingExitIp = false
                )
            }
        } catch (_: Exception) {
            _runtime.update { it.copy(isFetchingExitIp = false) }
        }
    }

    suspend fun getActiveServerOnce(): CustomServerEntity? = serverDao.getActiveOnce()

    suspend fun recordSystemLog(eventType: String, serverRemarks: String, details: String) {
        logDao.insert(
            ProbeLogEntity(
                eventType = eventType,
                serverRemarks = serverRemarks,
                youtubeOk = null,
                telegramOk = null,
                totalLatencyMs = null,
                details = details
            )
        )
    }

    suspend fun refreshNetworkHealth() {
        val settings = settingsRepo.getSnapshot()
        val active = serverDao.getActiveOnce()
        val (host, port) = resolveEffectiveProxy(active, settings)
        val hasNet = probe.hasDeviceInternet(context)
        val portOk = if (settings.useSocksProxy) {
            probe.checkProxyPortReachable(host, port)
        } else {
            null
        }
        _runtime.update {
            it.copy(
                hasDeviceInternet = hasNet,
                proxyPortReachable = portOk,
                effectiveProxyTarget = if (settings.useSocksProxy) "$host:$port" else "Прямое соединение"
            )
        }
    }

    fun resolveEffectiveProxy(active: CustomServerEntity?, settings: AppSettings): Pair<String, Int> {
        return if (settings.autoDetectPortFromConfig && active != null && active.socksPort in 1..65535) {
            active.socksHost to active.socksPort
        } else {
            settings.socksHost to settings.socksPort
        }
    }

    suspend fun runProbeNow(triggerSource: String = "manual"): ProbeResult? {
        if (_runtime.value.isProbing) return null
        _runtime.update { it.copy(isProbing = true, statusHeadline = "Проверяю YouTube-видео и Telegram…") }

        return try {
            val settings = settingsRepo.getSnapshot()
            val active = serverDao.getActiveOnce()
            val (host, port) = resolveEffectiveProxy(active, settings)
            val hasNet = probe.hasDeviceInternet(context)

            if (!hasNet) {
                logDao.insert(
                    ProbeLogEntity(
                        eventType = "INFO",
                        serverRemarks = active?.remarks ?: "Нет активного сервера",
                        youtubeOk = null,
                        telegramOk = null,
                        totalLatencyMs = null,
                        details = "Нет интернета на устройстве — переключение пропущено"
                    )
                )
                _runtime.update {
                    it.copy(
                        isProbing = false,
                        hasDeviceInternet = false,
                        consecutiveFails = 0,
                        statusHeadline = "Ожидание сети на устройстве"
                    )
                }
                return null
            }

            val portOk = if (settings.useSocksProxy) {
                probe.checkProxyPortReachable(host, port)
            } else {
                null
            }

            val cfg = ProbeConfig(
                useSocksProxy = settings.useSocksProxy,
                socksHost = host,
                socksPort = port,
                testVideoId = settings.ytVideoId,
                ytClientName = settings.ytClientName,
                ytClientVersion = settings.ytClientVersion,
                ytApiKey = settings.ytApiKey,
                minStreamBytes = settings.ytMinBytes,
                tgDcEndpoints = settings.tgDcList,
                checkGemini = true,
                requireGemini = settings.requireGemini
            )

            val result = probe.runProbe(cfg)
            val now = System.currentTimeMillis()
            val serverLabel = active?.remarks ?: if (settings.useSocksProxy) "SOCKS5 $host:$port" else "Прямой канал"

            if (active != null) {
                serverDao.updateProbeStatus(
                    id = active.id,
                    ytOk = result.youtube.ok,
                    tgOk = result.telegram.ok,
                    geminiOk = result.gemini?.ok,
                    ytDetail = result.youtube.detail,
                    tgDetail = result.telegram.detail,
                    geminiDetail = result.gemini?.detail,
                    ytLatencyMs = result.youtube.latencyMs.coerceAtLeast(1L),
                    tgLatencyMs = result.telegram.apiLatencyMs.coerceAtLeast(1L),
                    geminiLatencyMs = result.gemini?.latencyMs?.coerceAtLeast(1L),
                    latencyMs = result.totalLatencyMs,
                    checkedMs = now
                )
                result.adCheck?.let { ad ->
                    serverDao.updateAdStatus(
                        id = active.id,
                        adStatus = ad.status.code,
                        googleCountry = ad.googleCountryCode ?: active.lastGoogleCountry,
                        adDetail = ad.detail
                    )
                }
                handleArchiveProbeOutcome(
                    server = active,
                    ytAndTgOk = result.youtube.ok && result.telegram.ok,
                    now = now,
                    settings = settings
                )
            }

            val fails = if (result.allOk) 0 else _runtime.value.consecutiveFails + 1
            val logDetails = buildString {
                append("[$triggerSource] YT: ${stripYtPrefix(result.youtube.detail)} | TG: ${result.telegram.detail}")
                result.gemini?.let { append(" | Gemini: ${stripGeminiPrefix(it.detail)}") }
                result.adCheck?.takeIf { it.status != YouTubeAdStatus.UNKNOWN }?.let {
                    append(" | Рекл.: ${it.detail}")
                }
                if (settings.useSocksProxy && portOk == false) {
                    append(" • Порт $host:$port закрыт")
                }
            }

            logDao.insert(
                ProbeLogEntity(
                    eventType = if (result.allOk) "PROBE_OK" else "PROBE_FAIL",
                    serverRemarks = serverLabel,
                    youtubeOk = result.youtube.ok,
                    telegramOk = result.telegram.ok,
                    geminiOk = result.gemini?.ok,
                    totalLatencyMs = result.totalLatencyMs,
                    details = logDetails
                )
            )

            var headline = if (result.allOk) {
                if (settings.requireGemini) {
                    "YT, TG и Gemini работают (${result.totalLatencyMs} мс)"
                } else {
                    val gmNote = when (result.gemini?.ok) {
                        true -> " • Gemini OK"
                        false -> " • Gemini нет"
                        null -> ""
                    }
                    "YT и TG работают (${result.totalLatencyMs} мс)$gmNote"
                }
            } else {
                "Сбой ($fails/${settings.failThreshold}): ${result.summaryReason.ifBlank { "нет ответа" }}"
            }

            // If threshold reached in automated monitoring mode, apply ban & recommend/advance next candidate (unless locked)
            if (!result.allOk && active != null && fails >= settings.failThreshold) {
                if (!settings.autoSwitchEnabled) {
                    headline = "Сервер зафиксирован (автоперекл. выкл.): ${result.summaryReason.ifBlank { "нет ответа" }}"
                } else {
                    val cooldownMs = settings.switchCooldownSec * 1000L
                    val canSwitch = now - _runtime.value.lastSwitchAtMs >= cooldownMs
                    if (canSwitch && triggerSource == "auto") {
                        val banUntil = now + settings.banTtlMinutes * 60_000L
                        serverDao.updateBanUntil(active.id, banUntil)
                        val allServers = serverDao.getAllOnce()
                        val queue = FailoverEngine.buildQueue(active, allServers, now, settings.requireGemini)
                        val candidate = queue.nextRecommended
                        if (candidate != null) {
                            val scopeNote = if (candidate.countryCode != null && candidate.countryCode == active.countryCode) {
                                "та же страна ${candidate.countryCode}"
                            } else {
                                "резерв ${candidate.countryCode ?: "другая страна"}"
                            }
                            headline = "Рекомендован переход: ${candidate.remarks} ($scopeNote)"
                            _runtime.update { it.copy(lastSwitchAtMs = now, consecutiveFails = 0) }
                            logDao.insert(
                                ProbeLogEntity(
                                    eventType = "SWITCH",
                                    serverRemarks = "${active.remarks} → ${candidate.remarks}",
                                    youtubeOk = null,
                                    telegramOk = null,
                                    geminiOk = candidate.lastGeminiOk,
                                    totalLatencyMs = null,
                                    details = "Причина: ${result.summaryReason}. Приоритет: $scopeNote. Для автоматического перезапуска туннеля используйте встроенный VPN (Xray-core)."
                                )
                            )
                        } else {
                            headline = "Нет резервных серверов вне паузы"
                        }
                    }
                }
            }

            _runtime.update {
                it.copy(
                    isProbing = false,
                    hasDeviceInternet = true,
                    proxyPortReachable = portOk,
                    effectiveProxyTarget = if (settings.useSocksProxy) "$host:$port" else "Прямое соединение",
                    consecutiveFails = if (!result.allOk && settings.autoSwitchEnabled && triggerSource == "auto" && fails >= settings.failThreshold) 0 else fails,
                    lastProbeResult = result,
                    statusHeadline = headline
                )
            }
            result
        } catch (ce: CancellationException) {
            _runtime.update {
                it.copy(isProbing = false, statusHeadline = "Проверка остановлена")
            }
            throw ce
        } catch (e: Exception) {
            logDao.insert(
                ProbeLogEntity(
                    eventType = "ERROR",
                    serverRemarks = "Система",
                    youtubeOk = null,
                    telegramOk = null,
                    totalLatencyMs = null,
                    details = "Ошибка проверки: ${e.message ?: e.javaClass.simpleName}"
                )
            )
            _runtime.update {
                it.copy(isProbing = false, statusHeadline = "Ошибка проверки: ${e.javaClass.simpleName}")
            }
            null
        }
    }

    private suspend fun probeServerOnPort(
        server: CustomServerEntity,
        socksPort: Int,
        service: ProbeService,
        settings: AppSettings,
        logTag: String
    ): SingleServerProbeSummary {
        val cfg = ProbeConfig(
            useSocksProxy = true,
            socksHost = "127.0.0.1",
            socksPort = socksPort,
            testVideoId = settings.ytVideoId,
            ytClientName = settings.ytClientName,
            ytClientVersion = settings.ytClientVersion,
            ytApiKey = settings.ytApiKey,
            minStreamBytes = settings.ytMinBytes,
            tgDcEndpoints = settings.tgDcList,
            checkGemini = service == ProbeService.ALL || service == ProbeService.GEMINI,
            requireGemini = settings.requireGemini
        )
        val now = System.currentTimeMillis()
        return when (service) {
            ProbeService.YOUTUBE -> {
                val yt = probe.runYouTubeProbe(cfg)
                serverDao.updateYouTubeStatus(
                    id = server.id,
                    ytOk = yt.ok,
                    ytDetail = yt.detail,
                    ytLatencyMs = yt.latencyMs.coerceAtLeast(1L),
                    checkedMs = now
                )
                logDao.insert(
                    ProbeLogEntity(
                        eventType = if (yt.ok) "PROBE_OK" else "PROBE_FAIL",
                        serverRemarks = server.remarks,
                        youtubeOk = yt.ok,
                        telegramOk = null,
                        geminiOk = null,
                        totalLatencyMs = yt.latencyMs,
                        details = "[$logTag] YT: ${stripYtPrefix(yt.detail)}"
                    )
                )
                val summary = if (yt.ok) "YT OK (${yt.latencyMs} мс)" else "YT FAIL: ${stripYtPrefix(yt.detail)}"
                SingleServerProbeSummary(yt.ok, summary)
            }

            ProbeService.TELEGRAM -> {
                val tg = probe.runTelegramProbe(cfg)
                serverDao.updateTelegramStatus(
                    id = server.id,
                    tgOk = tg.ok,
                    tgDetail = tg.detail,
                    tgLatencyMs = tg.apiLatencyMs.coerceAtLeast(1L),
                    checkedMs = now
                )
                logDao.insert(
                    ProbeLogEntity(
                        eventType = if (tg.ok) "PROBE_OK" else "PROBE_FAIL",
                        serverRemarks = server.remarks,
                        youtubeOk = null,
                        telegramOk = tg.ok,
                        geminiOk = null,
                        totalLatencyMs = tg.apiLatencyMs,
                        details = "[$logTag] TG: ${tg.detail}"
                    )
                )
                val summary = if (tg.ok) "TG OK (${tg.apiLatencyMs} мс)" else "TG FAIL: ${tg.detail}"
                SingleServerProbeSummary(tg.ok, summary)
            }

            ProbeService.GEMINI -> {
                val gm = probe.runGeminiProbe(cfg)
                serverDao.updateGeminiStatus(
                    id = server.id,
                    geminiOk = gm.ok,
                    geminiDetail = gm.detail,
                    geminiLatencyMs = gm.latencyMs.coerceAtLeast(1L),
                    checkedMs = now
                )
                if (gm.googleCountryCode != null) {
                    serverDao.updateGoogleCountry(server.id, gm.googleCountryCode)
                }
                logDao.insert(
                    ProbeLogEntity(
                        eventType = if (gm.ok) "PROBE_OK" else "PROBE_FAIL",
                        serverRemarks = server.remarks,
                        youtubeOk = null,
                        telegramOk = null,
                        geminiOk = gm.ok,
                        totalLatencyMs = gm.latencyMs,
                        details = "[$logTag] Gemini: ${stripGeminiPrefix(gm.detail)}"
                    )
                )
                val summary = if (gm.ok) "Gemini OK (${gm.latencyMs} мс)" else "Gemini FAIL: ${stripGeminiPrefix(gm.detail)}"
                SingleServerProbeSummary(gm.ok, summary)
            }

            ProbeService.ALL -> {
                val res = probe.runProbe(cfg)
                serverDao.updateProbeStatus(
                    id = server.id,
                    ytOk = res.youtube.ok,
                    tgOk = res.telegram.ok,
                    geminiOk = res.gemini?.ok,
                    ytDetail = res.youtube.detail,
                    tgDetail = res.telegram.detail,
                    geminiDetail = res.gemini?.detail,
                    ytLatencyMs = res.youtube.latencyMs.coerceAtLeast(1L),
                    tgLatencyMs = res.telegram.apiLatencyMs.coerceAtLeast(1L),
                    geminiLatencyMs = res.gemini?.latencyMs?.coerceAtLeast(1L),
                    latencyMs = res.totalLatencyMs,
                    checkedMs = now
                )
                res.adCheck?.let { ad ->
                    serverDao.updateAdStatus(
                        id = server.id,
                        adStatus = ad.status.code,
                        googleCountry = ad.googleCountryCode ?: server.lastGoogleCountry,
                        adDetail = ad.detail
                    )
                }
                if (res.allOk) {
                    serverDao.updateBanUntil(server.id, 0L)
                } else {
                    serverDao.updateBanUntil(server.id, now + settings.banTtlMinutes * 60_000L)
                }
                handleArchiveProbeOutcome(
                    server = server,
                    ytAndTgOk = res.youtube.ok && res.telegram.ok,
                    now = now,
                    settings = settings
                )
                logDao.insert(
                    ProbeLogEntity(
                        eventType = if (res.allOk) "PROBE_OK" else "PROBE_FAIL",
                        serverRemarks = server.remarks,
                        youtubeOk = res.youtube.ok,
                        telegramOk = res.telegram.ok,
                        geminiOk = res.gemini?.ok,
                        totalLatencyMs = res.totalLatencyMs,
                        details = "[$logTag] YT: ${stripYtPrefix(res.youtube.detail)} | TG: ${res.telegram.detail}" +
                            (res.gemini?.let { " | Gemini: ${stripGeminiPrefix(it.detail)}" } ?: "") +
                            (res.adCheck?.takeIf { it.status != YouTubeAdStatus.UNKNOWN }?.let { " | Рекл.: ${it.detail}" } ?: "")
                    )
                )
                val gmNote = when (res.gemini?.ok) {
                    true -> ", GM OK (${res.gemini.latencyMs} мс)"
                    false -> ", GM ✗"
                    null -> ""
                }
                val adNote = when (res.adCheck?.status) {
                    YouTubeAdStatus.NO_ADS_BOTH -> ", Без рекл.+AdBlock"
                    YouTubeAdStatus.NO_ADS_GEO -> ", Без рекл."
                    YouTubeAdStatus.ADBLOCK_DNS -> ", AdBlock"
                    else -> ""
                }
                val summary = "YT ${if (res.youtube.ok) "OK (${res.youtube.latencyMs} мс)" else "✗"}, " +
                    "TG ${if (res.telegram.ok) "OK (${res.telegram.apiLatencyMs} мс)" else "✗"}$gmNote$adNote"
                SingleServerProbeSummary(res.allOk, summary)
            }
        }
    }

    /**
     * Returns up to [limit] highest-priority failover candidates for background standby checks.
     */
    suspend fun getTopStandbyCandidates(
        active: CustomServerEntity,
        limit: Int = 3
    ): List<CustomServerEntity> {
        val now = System.currentTimeMillis()
        val settings = settingsRepo.getSnapshot()
        val all = serverDao.getAllOnce()
        val queue = FailoverEngine.buildQueue(active, all, now, settings.requireGemini)
        return (queue.sameCountry + queue.otherCountries)
            .distinctBy { it.id }
            .take(limit.coerceIn(1, 3))
    }

    /**
     * Probes one standby server through its isolated loopback SOCKS5 port already running
     * inside the active Xray-core VPN process (zero restarts, zero TUN interruption).
     */
    suspend fun probeStandbySlot(slot: CandidateProbeSlot): SingleServerProbeSummary? {
        if (_runtime.value.isBatchScanning || _runtime.value.checkingServerId != null) return null
        return try {
            val settings = settingsRepo.getSnapshot()
            val summary = probeServerOnPort(
                server = slot.server,
                socksPort = slot.socksPort,
                service = ProbeService.ALL,
                settings = settings,
                logTag = "standby"
            )
            _runtime.update { it.copy(standbyLastCheckedMs = System.currentTimeMillis()) }
            summary
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Returns up to [limit] most-overdue archived servers for gentle non-disruptive background checks.
     */
    suspend fun getMostOverdueArchivedCandidates(
        excludeIds: Set<Long>,
        limit: Int = 2
    ): List<CustomServerEntity> {
        return serverDao.getArchivedOnce()
            .filter { it.id !in excludeIds }
            .sortedBy { it.lastCheckedMs ?: 0L }
            .take(limit.coerceIn(1, 2))
    }

    /**
     * Probes one archived server through its isolated loopback SOCKS5 port inside the active
     * Xray-core VPN process without disrupting active traffic.
     */
    suspend fun probeArchiveSlot(slot: CandidateProbeSlot): SingleServerProbeSummary? {
        if (_runtime.value.isBatchScanning || _runtime.value.checkingServerId != null) return null
        if (!_runtime.value.hasDeviceInternet) return null
        return try {
            val settings = settingsRepo.getSnapshot()
            val fresh = serverDao.getArchivedOnce().firstOrNull { it.id == slot.server.id } ?: return null
            val summary = probeServerOnPort(
                server = fresh,
                socksPort = slot.socksPort,
                service = ProbeService.ALL,
                settings = settings,
                logTag = "archive_bg"
            )
            _runtime.update { it.copy(archiveLastCheckedMs = System.currentTimeMillis()) }
            summary
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    suspend fun handleArchiveProbeOutcome(
        server: CustomServerEntity,
        ytAndTgOk: Boolean,
        now: Long,
        settings: AppSettings
    ) {
        if (ytAndTgOk) {
            serverDao.markServerOk(server.id, now)
            return
        }
        if (!server.isArchived) return
        // Never count failures when the phone itself appears offline
        if (!_runtime.value.hasDeviceInternet) return

        val nextFails = server.consecutiveArchiveFails + 1
        val updated = server.copy(
            consecutiveArchiveFails = nextFails,
            lastArchiveFailMs = now
        )
        if (ServerArchiveManager.shouldDeleteFromArchive(
                server = updated,
                nowMs = now,
                deleteAfterDays = settings.archiveDeleteAfterDays,
                deleteAfterFails = settings.archiveDeleteAfterFails
            )
        ) {
            serverDao.deleteById(server.id)
            logDao.insert(
                ProbeLogEntity(
                    eventType = "INFO",
                    serverRemarks = server.remarks,
                    youtubeOk = false,
                    telegramOk = false,
                    totalLatencyMs = null,
                    details = "Удалён из архива: недоступен ${settings.archiveDeleteAfterDays}+ дн. и $nextFails сбоев подряд"
                )
            )
        } else {
            serverDao.updateArchiveFails(server.id, nextFails, now)
        }
    }

    suspend fun pruneExpiredArchiveServers(): Int {
        val settings = settingsRepo.getSnapshot()
        val now = System.currentTimeMillis()
        val archived = serverDao.getArchivedOnce()
        val expired = archived.filter {
            ServerArchiveManager.shouldDeleteFromArchive(
                server = it,
                nowMs = now,
                deleteAfterDays = settings.archiveDeleteAfterDays,
                deleteAfterFails = settings.archiveDeleteAfterFails
            )
        }
        if (expired.isNotEmpty()) {
            serverDao.deleteByIds(expired.map { it.id })
            logDao.insert(
                ProbeLogEntity(
                    eventType = "INFO",
                    serverRemarks = "Архив",
                    youtubeOk = null,
                    telegramOk = null,
                    totalLatencyMs = null,
                    details = "Автоочистка архива: удалено недоступных серверов — ${expired.size}"
                )
            )
        }
        return expired.size
    }

    /**
     * Tests a single [server] through a temporary embedded libXray instance WITHOUT activating it.
     */
    suspend fun probeSingleServer(
        server: CustomServerEntity,
        service: ProbeService = ProbeService.ALL
    ): SingleServerProbeSummary {
        if (_runtime.value.isBatchScanning || _runtime.value.checkingServerId != null) {
            return SingleServerProbeSummary(false, "Уже выполняется другая проверка")
        }
        val settings = settingsRepo.getSnapshot()
        _runtime.update {
            it.copy(
                checkingServerId = server.id,
                statusHeadline = "Проверяю ${server.remarks} (${service.label})…"
            )
        }
        return try {
            val multiCfg = MultiOutboundBuilder.buildBatchProbeConfig(
                candidates = listOf(server),
                slimRuLists = settings.slimRuLists
            )
            val slot = multiCfg.slots.firstOrNull()
                ?: return SingleServerProbeSummary(false, "Не удалось подготовить конфиг сервера").also { res ->
                    _runtime.update { it.copy(checkingServerId = null, statusHeadline = res.detail) }
                }

            val startRes = XrayCoreEngine.startFromJson(
                context = context,
                configJson = multiCfg.configJson,
                tunFd = null,
                protectFn = null
            )
            if (startRes.isFailure) {
                val errMsg = startRes.exceptionOrNull()?.message ?: "libXray start error"
                recordSystemLog("ERROR", server.remarks, "Ошибка запуска Xray: $errMsg")
                return SingleServerProbeSummary(false, "Ошибка Xray: $errMsg").also { res ->
                    _runtime.update { it.copy(checkingServerId = null, statusHeadline = res.detail) }
                }
            }

            _runtime.update { it.copy(xrayVersion = XrayCoreEngine.version()) }
            delay(500L)

            val outcome = probeServerOnPort(
                server = slot.server,
                socksPort = slot.socksPort,
                service = service,
                settings = settings,
                logTag = "single_check"
            )
            XrayCoreEngine.stop()
            _runtime.update {
                it.copy(
                    checkingServerId = null,
                    statusHeadline = "${server.remarks}: ${outcome.detail}"
                )
            }
            outcome
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                XrayCoreEngine.stop()
                _runtime.update {
                    it.copy(
                        checkingServerId = null,
                        statusHeadline = "Проверка ${server.remarks} остановлена"
                    )
                }
            }
            throw ce
        } catch (e: Exception) {
            XrayCoreEngine.stop()
            val msg = "Ошибка проверки: ${e.message ?: e.javaClass.simpleName}"
            _runtime.update { it.copy(checkingServerId = null, statusHeadline = msg) }
            SingleServerProbeSummary(false, msg)
        }
    }

    /**
     * Tests EVERY Custom server in the local database using ONE embedded libXray multi-outbound
     * core instance in batches of 3. When [service] is YOUTUBE, TELEGRAM, or GEMINI, runs a fast
     * single-service check without overwriting the other two services' saved statuses and pings.
     */
    suspend fun batchProbeAllServers(
        targetServers: List<CustomServerEntity>? = null,
        service: ProbeService = ProbeService.ALL
    ): Pair<Int, Int> {
        if (_runtime.value.isBatchScanning || _runtime.value.checkingServerId != null) return 0 to 0
        val all = targetServers ?: serverDao.getAllOnce()
        if (all.isEmpty()) {
            _runtime.update { it.copy(statusHeadline = "Нет серверов для проверки — импортируйте подписку") }
            return 0 to 0
        }

        val settings = settingsRepo.getSnapshot()
        val total = all.size
        val checked = AtomicInteger(0)
        val okCount = AtomicInteger(0)
        val scanLabel = service.label

        _runtime.update {
            it.copy(
                isBatchScanning = true,
                activeScanService = service,
                batchCheckedCount = 0,
                batchTotalCount = total,
                statusHeadline = "Проверка ($scanLabel): 0/$total…"
            )
        }

        return try {
            // Keep batches compact (3) to avoid Go runtime OOM spikes on HyperOS / Xiaomi devices
            val batches = all.chunked(3)
            for (batch in batches) {
                val multiCfg = MultiOutboundBuilder.buildBatchProbeConfig(
                    candidates = batch,
                    slimRuLists = settings.slimRuLists
                )
                if (multiCfg.slots.isEmpty()) {
                    val done = checked.addAndGet(batch.size)
                    _runtime.update { it.copy(batchCheckedCount = done) }
                    continue
                }

                val startRes = XrayCoreEngine.startFromJson(
                    context = context,
                    configJson = multiCfg.configJson,
                    tunFd = null,
                    protectFn = null
                )
                if (startRes.isFailure) {
                    val errMsg = startRes.exceptionOrNull()?.message ?: "libXray start error"
                    recordSystemLog("ERROR", "Пакетная проверка", "Ошибка запуска Xray для пакета: $errMsg")
                    val done = checked.addAndGet(batch.size)
                    _runtime.update {
                        it.copy(batchCheckedCount = done)
                    }
                    continue
                }

                _runtime.update { it.copy(xrayVersion = XrayCoreEngine.version()) }
                delay(550L)

                coroutineScope {
                    multiCfg.slots.map { slot ->
                        async(Dispatchers.IO) {
                            val outcome = probeServerOnPort(
                                server = slot.server,
                                socksPort = slot.socksPort,
                                service = service,
                                settings = settings,
                                logTag = service.logTag
                            )
                            if (outcome.ok) okCount.incrementAndGet()
                            val done = checked.incrementAndGet()
                            _runtime.update {
                                it.copy(
                                    batchCheckedCount = done,
                                    statusHeadline = "Проверено $done/$total ($scanLabel OK: ${okCount.get()})"
                                )
                            }
                        }
                    }.awaitAll()
                }
            }

            // Always stop batch Xray before finishing (caller reloads VPN if it was running)
            XrayCoreEngine.stop()

            val finalOk = okCount.get()
            _runtime.update {
                it.copy(
                    isBatchScanning = false,
                    activeScanService = null,
                    batchCheckedCount = total,
                    batchTotalCount = total,
                    statusHeadline = if (service != ProbeService.ALL) {
                        "$scanLabel доступен: $finalOk из $total"
                    } else {
                        "Готово: рабочих $finalOk из $total ($scanLabel)"
                    }
                )
            }
            finalOk to total
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                XrayCoreEngine.stop()
                val done = checked.get()
                val found = okCount.get()
                recordSystemLog(
                    "INFO",
                    "Пакетная проверка",
                    "Проверка ($scanLabel) остановлена пользователем ($done/$total, OK: $found)"
                )
                _runtime.update {
                    it.copy(
                        isBatchScanning = false,
                        activeScanService = null,
                        batchCheckedCount = done,
                        statusHeadline = "Остановлено: проверено $done/$total (OK: $found)"
                    )
                }
            }
            throw ce
        } catch (e: Exception) {
            XrayCoreEngine.stop()
            _runtime.update {
                it.copy(
                    isBatchScanning = false,
                    activeScanService = null,
                    statusHeadline = "Ошибка проверки: ${e.message ?: e.javaClass.simpleName}"
                )
            }
            okCount.get() to total
        }
    }

    /**
     * Used by V2FailoverVpnService when the active server fails:
     * Probes same-country candidates FIRST, then other countries, using embedded libXray,
     * and returns the first server passing BOTH YouTube video + Telegram checks.
     */
    suspend fun findWorkingReplacementForActive(
        active: CustomServerEntity,
        protectFn: ((Int) -> Boolean)? = null,
        onProgress: (String) -> Unit
    ): CustomServerEntity? {
        val now = System.currentTimeMillis()
        val settings = settingsRepo.getSnapshot()
        if (!settings.autoSwitchEnabled) return null
        serverDao.updateBanUntil(active.id, now + settings.banTtlMinutes * 60_000L)

        val all = serverDao.getAllOnce()
        val queue = FailoverEngine.buildQueue(active, all, now, settings.requireGemini)
        val ordered = queue.sameCountry + queue.otherCountries
        if (ordered.isEmpty()) return null

        val batchSize = settings.maxParallelProbes.coerceIn(1, 3)
        for (batch in ordered.chunked(batchSize)) {
            val isSame = batch.any { it.countryCode != null && it.countryCode == active.countryCode }
            onProgress(
                if (isSame) "Проверяю резерв (${active.countryCode})…"
                else "Проверяю серверы других стран…"
            )

            val multiCfg = MultiOutboundBuilder.buildBatchProbeConfig(batch, slimRuLists = settings.slimRuLists)
            if (multiCfg.slots.isEmpty()) continue

            val startRes = XrayCoreEngine.startFromJson(context, multiCfg.configJson, null, protectFn)
            if (startRes.isFailure) continue
            delay(500L)

            val winner = coroutineScope {
                multiCfg.slots.map { slot ->
                    async(Dispatchers.IO) {
                        val cfg = ProbeConfig(
                            useSocksProxy = true,
                            socksHost = "127.0.0.1",
                            socksPort = slot.socksPort,
                            testVideoId = settings.ytVideoId,
                            ytClientName = settings.ytClientName,
                            ytClientVersion = settings.ytClientVersion,
                            ytApiKey = settings.ytApiKey,
                            minStreamBytes = settings.ytMinBytes,
                            tgDcEndpoints = settings.tgDcList,
                            checkGemini = true,
                            requireGemini = settings.requireGemini
                        )
                        val res = probe.runProbe(cfg)
                        val ts = System.currentTimeMillis()
                        serverDao.updateProbeStatus(
                            id = slot.server.id,
                            ytOk = res.youtube.ok,
                            tgOk = res.telegram.ok,
                            geminiOk = res.gemini?.ok,
                            ytDetail = res.youtube.detail,
                            tgDetail = res.telegram.detail,
                            geminiDetail = res.gemini?.detail,
                            ytLatencyMs = res.youtube.latencyMs.coerceAtLeast(1L),
                            tgLatencyMs = res.telegram.apiLatencyMs.coerceAtLeast(1L),
                            geminiLatencyMs = res.gemini?.latencyMs?.coerceAtLeast(1L),
                            latencyMs = res.totalLatencyMs,
                            checkedMs = ts
                        )
                        res.adCheck?.let { ad ->
                            serverDao.updateAdStatus(
                                id = slot.server.id,
                                adStatus = ad.status.code,
                                googleCountry = ad.googleCountryCode ?: slot.server.lastGoogleCountry,
                                adDetail = ad.detail
                            )
                        }
                        if (res.allOk) {
                            slot.server
                        } else {
                            serverDao.updateBanUntil(slot.server.id, ts + settings.banTtlMinutes * 60_000L)
                            null
                        }
                    }
                }.awaitAll().filterNotNull().firstOrNull()
            }

            if (winner != null) return winner
        }
        return null
    }

    suspend fun switchActiveServerForFailover(
        from: CustomServerEntity,
        to: CustomServerEntity,
        reason: String
    ) {
        val now = System.currentTimeMillis()
        serverDao.setActiveServer(to.id)
        serverDao.updateBanUntil(to.id, 0L)
        _runtime.update { it.copy(lastSwitchAtMs = now, consecutiveFails = 0) }
        val scopeNote = if (to.countryCode != null && to.countryCode == from.countryCode) {
            "та же страна ${to.countryCode}"
        } else {
            "другая страна ${to.countryCode ?: "??"}"
        }
        logDao.insert(
            ProbeLogEntity(
                eventType = "SWITCH",
                serverRemarks = "${from.remarks} → ${to.remarks}",
                youtubeOk = true,
                telegramOk = true,
                geminiOk = to.lastGeminiOk,
                totalLatencyMs = to.lastTotalLatencyMs,
                details = "Автопереключение ($scopeNote). Причина: $reason"
            )
        )
    }

    suspend fun importFromRawText(rawText: String, subscriptionName: String, sourceUrl: String? = null): ImportResult {
        val trimmed = rawText.trim()
        if (sourceUrl == null &&
            !trimmed.contains('\n') &&
            (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true))
        ) {
            return importFromUrl(trimmed, subscriptionName)
        }
        return withContext(Dispatchers.IO) {
            val settings = settingsRepo.getSnapshot()
            val parsed = SubscriptionParser.parse(trimmed, settings.socksPort)
            if (parsed.isEmpty()) {
                return@withContext ImportResult.Error(SubscriptionParser.describeUnrecognized(trimmed))
            }
            val meta = SubscriptionMetadataParser.parse(emptyMap(), trimmed)
            val effectiveName = subscriptionName.trim()
                .takeIf { it.isNotBlank() && it != "Custom подписка" }
                ?: meta.profileTitle
                ?: "Custom подписка"
            saveParsedServers(parsed, effectiveName, sourceUrl, metadata = meta)
        }
    }

    suspend fun importFromUrl(
        url: String,
        subscriptionName: String,
        targetSubId: Long? = null
    ): ImportResult {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://", ignoreCase = true) && !cleanUrl.startsWith("https://", ignoreCase = true)) {
            return ImportResult.Error("Введите корректный URL (http:// или https://)")
        }
        return withContext(Dispatchers.IO) {
            val userAgents = listOf("v2rayNG/1.10.2", "Happ/2.0.0")
            val settings = settingsRepo.getSnapshot()
            var lastBody = ""
            var lastHttpError: String? = null

            for (ua in userAgents) {
                try {
                    val req = Request.Builder()
                        .url(cleanUrl)
                        .header("User-Agent", ua)
                        .header("Accept", "application/json, text/plain, */*")
                        .header("Cache-Control", "no-cache")
                        .get()
                        .build()

                    val responseData = httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            lastHttpError = "Сервер подписки вернул HTTP ${resp.code}"
                            return@use null
                        }
                        val headerMap = resp.headers.names().associateWith { resp.header(it) }
                        val body = resp.body?.string().orEmpty()
                        headerMap to body
                    } ?: continue

                    val (headerMap, body) = responseData
                    lastBody = body
                    val parsed = SubscriptionParser.parse(body, settings.socksPort)
                    if (parsed.isNotEmpty()) {
                        val meta = SubscriptionMetadataParser.parse(headerMap, body)
                        val effectiveName = subscriptionName.trim()
                            .takeIf { it.isNotBlank() && it != "Custom подписка" }
                            ?: meta.profileTitle
                            ?: cleanUrl.substringAfter("://").substringBefore("/")
                        return@withContext saveParsedServers(
                            parsed = parsed,
                            subName = effectiveName,
                            sourceUrl = cleanUrl,
                            targetSubId = targetSubId,
                            metadata = meta
                        )
                    }
                } catch (e: Exception) {
                    lastHttpError = "Ошибка загрузки: ${e.message ?: e.javaClass.simpleName}"
                }
            }

            if (lastBody.isNotBlank()) {
                ImportResult.Error(SubscriptionParser.describeUnrecognized(lastBody))
            } else {
                ImportResult.Error(lastHttpError ?: "Сервер подписки вернул пустой ответ.")
            }
        }
    }

    suspend fun refreshSingleSubscription(sub: SubscriptionEntity): ImportResult {
        val url = sub.url?.trim().orEmpty()
        if (url.isBlank()) {
            return ImportResult.Error("У подписки «${sub.name}» нет URL для обновления")
        }
        if (_runtime.value.isUpdatingSubscriptions) {
            return ImportResult.Error("Уже выполняется обновление подписок")
        }
        _runtime.update {
            it.copy(isUpdatingSubscriptions = true, statusHeadline = "Обновление «${sub.name}»…")
        }
        return try {
            val res = importFromUrl(url, sub.name, targetSubId = sub.id)
            val headline = when (res) {
                is ImportResult.Success ->
                    "«${res.subscriptionName}»: ${res.totalInSubscription} серв. (+${res.addedCount}, −${res.removedCount})"
                is ImportResult.Error ->
                    "Ошибка обновления: ${res.message}"
            }
            _runtime.update { it.copy(isUpdatingSubscriptions = false, statusHeadline = headline) }
            res
        } catch (ce: CancellationException) {
            _runtime.update { it.copy(isUpdatingSubscriptions = false, statusHeadline = "Обновление отменено") }
            throw ce
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            _runtime.update { it.copy(isUpdatingSubscriptions = false, statusHeadline = "Ошибка обновления: $msg") }
            ImportResult.Error(msg)
        }
    }

    suspend fun refreshAllSubscriptions(): RefreshSubscriptionsResult {
        if (_runtime.value.isUpdatingSubscriptions) {
            return RefreshSubscriptionsResult(0, 0, 0, 0, emptyList())
        }
        val urlSubs = subDao.getAllOnce().filter { !it.url.isNullOrBlank() }
        if (urlSubs.isEmpty()) {
            return RefreshSubscriptionsResult(0, 0, 0, 0, listOf("Нет подписок с сохранённым URL"))
        }

        _runtime.update {
            it.copy(isUpdatingSubscriptions = true, statusHeadline = "Обновление подписок (0/${urlSubs.size})…")
        }

        var updatedSubs = 0
        var totalServers = 0
        var addedCount = 0
        var removedCount = 0
        var archivedCount = 0
        var restoredCount = 0
        val errors = mutableListOf<String>()

        return try {
            urlSubs.forEachIndexed { idx, sub ->
                _runtime.update {
                    it.copy(statusHeadline = "Обновление ${sub.name} (${idx + 1}/${urlSubs.size})…")
                }
                val res = importFromUrl(sub.url.orEmpty(), sub.name, targetSubId = sub.id)
                when (res) {
                    is ImportResult.Success -> {
                        updatedSubs++
                        totalServers += res.totalInSubscription
                        addedCount += res.addedCount
                        removedCount += res.removedCount
                        archivedCount += res.archivedCount
                        restoredCount += res.restoredFromArchiveCount
                    }
                    is ImportResult.Error -> {
                        errors.add("${sub.name}: ${res.message}")
                    }
                }
            }

            val archiveSuffix = buildString {
                if (archivedCount > 0) append(", в архив: $archivedCount")
                if (restoredCount > 0) append(", возвращено: $restoredCount")
            }
            val summary = when {
                updatedSubs > 0 && errors.isEmpty() ->
                    "Подписки обновлены: $totalServers серверов (+$addedCount, −$removedCount$archiveSuffix)"
                updatedSubs > 0 ->
                    "Обновлено $updatedSubs/${urlSubs.size} подписок ($totalServers серверов)"
                else ->
                    "Не удалось обновить подписки: ${errors.firstOrNull().orEmpty()}"
            }
            _runtime.update { it.copy(isUpdatingSubscriptions = false, statusHeadline = summary) }
            RefreshSubscriptionsResult(updatedSubs, totalServers, addedCount, removedCount, errors, archivedCount, restoredCount)
        } catch (ce: CancellationException) {
            _runtime.update { it.copy(isUpdatingSubscriptions = false, statusHeadline = "Обновление отменено") }
            throw ce
        } catch (e: Exception) {
            val err = e.message ?: e.javaClass.simpleName
            _runtime.update { it.copy(isUpdatingSubscriptions = false, statusHeadline = "Ошибка обновления: $err") }
            RefreshSubscriptionsResult(updatedSubs, totalServers, addedCount, removedCount, errors + err, archivedCount, restoredCount)
        }
    }

    /**
     * Automatically refreshes URL subscriptions whose age exceeds [AppSettings.subscriptionUpdateIntervalHours]
     * when [AppSettings.autoUpdateSubscriptionsEnabled] is enabled. Returns null if disabled or skipped.
     */
    suspend fun autoUpdateDueSubscriptionsIfNeeded(nowMs: Long = System.currentTimeMillis()): RefreshSubscriptionsResult? {
        val settings = settingsRepo.getSnapshot()
        if (!settings.autoUpdateSubscriptionsEnabled) return null
        if (_runtime.value.isUpdatingSubscriptions ||
            _runtime.value.isBatchScanning ||
            _runtime.value.checkingServerId != null
        ) {
            return null
        }
        if (!probe.hasDeviceInternet(context)) return null

        val intervalMs = settings.subscriptionUpdateIntervalHours.coerceIn(1, 168) * 3_600_000L
        val dueSubs = subDao.getAllOnce().filter { sub ->
            !sub.url.isNullOrBlank() && (nowMs - sub.lastUpdatedMs >= intervalMs)
        }
        if (dueSubs.isEmpty()) return null

        _runtime.update {
            it.copy(
                isUpdatingSubscriptions = true,
                statusHeadline = "Автообновление подписок (0/${dueSubs.size})…"
            )
        }

        var updatedSubs = 0
        var totalServers = 0
        var addedCount = 0
        var removedCount = 0
        var archivedCount = 0
        var restoredCount = 0
        val errors = mutableListOf<String>()

        return try {
            dueSubs.forEachIndexed { idx, sub ->
                _runtime.update {
                    it.copy(statusHeadline = "Автообновление ${sub.name} (${idx + 1}/${dueSubs.size})…")
                }
                when (val res = importFromUrl(sub.url.orEmpty(), sub.name, targetSubId = sub.id)) {
                    is ImportResult.Success -> {
                        updatedSubs++
                        totalServers += res.totalInSubscription
                        addedCount += res.addedCount
                        removedCount += res.removedCount
                        archivedCount += res.archivedCount
                        restoredCount += res.restoredFromArchiveCount
                    }
                    is ImportResult.Error -> {
                        errors.add("${sub.name}: ${res.message}")
                    }
                }
            }
            val summary = when {
                updatedSubs > 0 && errors.isEmpty() ->
                    "Автообновление подписок: $totalServers серв. (+$addedCount, −$removedCount)"
                updatedSubs > 0 ->
                    "Автообновление: $updatedSubs/${dueSubs.size} подписок ($totalServers серв.)"
                else ->
                    "Автообновление не удалось: ${errors.firstOrNull().orEmpty()}"
            }
            _runtime.update { it.copy(isUpdatingSubscriptions = false, statusHeadline = summary) }
            RefreshSubscriptionsResult(updatedSubs, totalServers, addedCount, removedCount, errors, archivedCount, restoredCount)
        } catch (ce: CancellationException) {
            _runtime.update { it.copy(isUpdatingSubscriptions = false) }
            throw ce
        } catch (e: Exception) {
            val err = e.message ?: e.javaClass.simpleName
            _runtime.update { it.copy(isUpdatingSubscriptions = false, statusHeadline = "Ошибка автообновления: $err") }
            RefreshSubscriptionsResult(updatedSubs, totalServers, addedCount, removedCount, errors + err, archivedCount, restoredCount)
        }
    }

    suspend fun updateSubscription(id: Long, name: String, url: String?): Boolean {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return false
        val cleanUrl = url?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanUrl != null &&
            !cleanUrl.startsWith("http://", ignoreCase = true) &&
            !cleanUrl.startsWith("https://", ignoreCase = true)
        ) {
            return false
        }
        subDao.updateDetails(id, cleanName, cleanUrl)
        return true
    }

    suspend fun deleteSubscription(id: Long) {
        val existing = subDao.findById(id) ?: return
        val wasActiveInside = serverDao.getBySubscriptionOnce(id).any { it.isActive }
        serverDao.deleteBySubscription(id)
        subDao.deleteById(id)
        if (wasActiveInside) {
            serverDao.getAllOnce().firstOrNull()?.let { next ->
                serverDao.setActiveServer(next.id)
            }
        }
        logDao.insert(
            ProbeLogEntity(
                eventType = "INFO",
                serverRemarks = existing.name,
                youtubeOk = null,
                telegramOk = null,
                totalLatencyMs = null,
                details = "Подписка удалена вместе с её серверами"
            )
        )
        refreshNetworkHealth()
    }

    suspend fun loadUserSampleConfig(): ImportResult {
        return importFromRawText(
            rawText = SampleConfigProvider.userExampleJson,
            subscriptionName = "Пример Custom JSON"
        )
    }

    private suspend fun saveParsedServers(
        parsed: List<ParsedServer>,
        subName: String,
        sourceUrl: String?,
        targetSubId: Long? = null,
        metadata: SubscriptionMetadata = SubscriptionMetadata()
    ): ImportResult {
        val now = System.currentTimeMillis()
        val cleanUrl = sourceUrl?.trim()?.takeIf { it.isNotEmpty() }
        val existingSub = (targetSubId?.let { subDao.findById(it) })
            ?: (cleanUrl?.let { subDao.findByUrl(it) })
            ?: subDao.findByName(subName)
        val isRefresh = existingSub != null && cleanUrl != null

        val subId = if (existingSub != null) {
            val resolvedName = subName.ifBlank { existingSub.name }
            if (metadata.hasAnyInfo || metadata.updateIntervalHours != null) {
                subDao.updateMetadata(
                    id = existingSub.id,
                    name = resolvedName,
                    ts = now,
                    uploadBytes = metadata.uploadBytes,
                    downloadBytes = metadata.downloadBytes,
                    totalBytes = metadata.totalBytes,
                    expireAtSec = metadata.expireAtSec,
                    announce = metadata.announce,
                    announceUrl = metadata.announceUrl,
                    supportUrl = metadata.supportUrl,
                    webPageUrl = metadata.webPageUrl,
                    updateIntervalHours = metadata.updateIntervalHours
                )
            } else {
                subDao.updateNameAndTimestamp(existingSub.id, resolvedName, now)
            }
            existingSub.id
        } else {
            subDao.insert(
                SubscriptionEntity(
                    name = subName,
                    url = cleanUrl,
                    lastUpdatedMs = now,
                    uploadBytes = metadata.uploadBytes,
                    downloadBytes = metadata.downloadBytes,
                    totalBytes = metadata.totalBytes,
                    expireAtSec = metadata.expireAtSec,
                    announce = metadata.announce,
                    announceUrl = metadata.announceUrl,
                    supportUrl = metadata.supportUrl,
                    webPageUrl = metadata.webPageUrl,
                    updateIntervalHours = metadata.updateIntervalHours
                )
            )
        }

        if (isRefresh) {
            val oldNonArchived = serverDao.getBySubscriptionOnce(subId).filter { !it.isArchived }
            val allArchived = serverDao.getArchivedOnce()
            val otherActiveExists = serverDao.getAllOnce().any { it.subscriptionId != subId && it.isActive }

            val oldWithFp = oldNonArchived.map {
                it to (it.endpointFingerprint?.ifBlank { null } ?: ServerArchiveManager.computeEndpointFingerprint(it.rawJson, it.remarks))
            }
            val archivedWithFp = allArchived.map {
                it to (it.endpointFingerprint?.ifBlank { null } ?: ServerArchiveManager.computeEndpointFingerprint(it.rawJson, it.remarks))
            }

            val oldByFp = oldWithFp.groupBy { it.second }.mapValues { ArrayDeque(it.value.map { p -> p.first }) }
            val oldFpCounts = oldWithFp.groupingBy { it.second }.eachCount()
            val oldByRemarks = oldNonArchived.groupBy { it.remarks }.mapValues { ArrayDeque(it.value) }
            val archivedByFp = archivedWithFp.groupBy { it.second }.mapValues { ArrayDeque(it.value.map { p -> p.first }) }
            val archivedSameSubByRemarks = allArchived
                .filter { it.subscriptionId == subId }
                .groupBy { it.remarks }
                .mapValues { ArrayDeque(it.value) }
            val parsedWithFp = parsed.map { it to ServerArchiveManager.computeEndpointFingerprint(it.rawJson, it.remarks) }
            val newFpCounts = parsedWithFp.groupingBy { it.second }.eachCount()

            val matchedOldIds = HashSet<Long>()
            val restoredArchivedIds = HashSet<Long>()
            var matchedActive = false
            var matchedCount = 0

            val merged = parsedWithFp.mapIndexed { idx, (p, fp) ->
                var fromArchive = false
                val uniqueNewFp = (newFpCounts[fp] ?: 0) == 1

                var prev = oldByRemarks[p.remarks]?.firstOrNull { it.id !in matchedOldIds }
                    ?.also { oldByRemarks[p.remarks]?.remove(it) }
                if (prev == null) {
                    prev = archivedSameSubByRemarks[p.remarks]?.firstOrNull { it.id !in restoredArchivedIds }
                        ?.also {
                            archivedSameSubByRemarks[p.remarks]?.remove(it)
                            fromArchive = true
                        }
                }
                if (prev == null && uniqueNewFp && (oldFpCounts[fp] ?: 0) == 1) {
                    prev = oldByFp[fp]?.firstOrNull { it.id !in matchedOldIds }
                        ?.also { oldByFp[fp]?.remove(it) }
                }
                if (prev == null && uniqueNewFp) {
                    prev = archivedByFp[fp]?.firstOrNull { it.id !in restoredArchivedIds }
                        ?.also {
                            archivedByFp[fp]?.remove(it)
                            fromArchive = true
                        }
                }

                if (prev != null) {
                    matchedCount++
                    if (fromArchive) {
                        restoredArchivedIds.add(prev.id)
                    } else {
                        matchedOldIds.add(prev.id)
                    }
                    if (prev.isActive) matchedActive = true
                }

                CustomServerEntity(
                    subscriptionId = subId,
                    remarks = p.remarks,
                    countryCode = p.meta.countryCode,
                    countryFlag = p.meta.countryFlag,
                    routeGroup = p.meta.routeGroup,
                    protocol = p.inspection.protocol,
                    network = p.inspection.network,
                    networkMode = p.inspection.networkMode,
                    security = p.inspection.security,
                    hasFragment = p.inspection.hasFragment,
                    socksHost = p.inspection.socksEndpoint.host,
                    socksPort = p.inspection.socksEndpoint.port,
                    ruDomainsCount = p.inspection.ruDomainsCount,
                    emptyIpEntriesCount = p.inspection.emptyIpEntriesCount,
                    rawJson = p.rawJson,
                    isActive = prev?.isActive ?: false,
                    isFavorite = prev?.isFavorite ?: false,
                    bannedUntilMs = prev?.bannedUntilMs ?: 0L,
                    lastYoutubeOk = prev?.lastYoutubeOk,
                    lastTelegramOk = prev?.lastTelegramOk,
                    lastGeminiOk = prev?.lastGeminiOk,
                    lastYoutubeDetail = prev?.lastYoutubeDetail,
                    lastTelegramDetail = prev?.lastTelegramDetail,
                    lastGeminiDetail = prev?.lastGeminiDetail,
                    lastYoutubeLatencyMs = prev?.lastYoutubeLatencyMs,
                    lastTelegramLatencyMs = prev?.lastTelegramLatencyMs,
                    lastGeminiLatencyMs = prev?.lastGeminiLatencyMs,
                    lastTotalLatencyMs = prev?.lastTotalLatencyMs,
                    lastCheckedMs = prev?.lastCheckedMs,
                    createdAtMs = prev?.createdAtMs ?: (now + idx),
                    isArchived = false,
                    archivedAtMs = null,
                    lastOkMs = prev?.lastOkMs ?: if (prev != null && prev.lastYoutubeOk == true && prev.lastTelegramOk == true) prev.lastCheckedMs else null,
                    consecutiveArchiveFails = 0,
                    lastArchiveFailMs = null,
                    endpointFingerprint = fp,
                    originSubscriptionName = null,
                    isPinnedInArchive = false,
                    lastAdStatus = prev?.lastAdStatus,
                    lastGoogleCountry = prev?.lastGoogleCountry,
                    lastAdDetail = prev?.lastAdDetail
                )
            }

            // Preserve eligible removed servers in Archive (NO count limit!)
            val newlyArchived = mutableListOf<CustomServerEntity>()
            for ((old, fp) in oldWithFp) {
                if (old.id in matchedOldIds) continue
                if (ServerArchiveManager.shouldArchiveOnRemoval(old)) {
                    if (old.isActive) matchedActive = true
                    val inferredOkMs = old.lastOkMs
                        ?: if (old.lastYoutubeOk == true && old.lastTelegramOk == true) (old.lastCheckedMs ?: now) else null
                    newlyArchived.add(
                        old.copy(
                            id = 0,
                            isArchived = true,
                            archivedAtMs = now,
                            lastOkMs = inferredOkMs,
                            consecutiveArchiveFails = 0,
                            lastArchiveFailMs = null,
                            endpointFingerprint = fp,
                            originSubscriptionName = existingSub.name
                        )
                    )
                }
            }

            val finalEntities = if (!otherActiveExists && !matchedActive && merged.isNotEmpty()) {
                merged.mapIndexed { idx, e -> if (idx == 0) e.copy(isActive = true) else e }
            } else {
                merged
            }

            serverDao.applySubscriptionRefreshWithArchive(
                subId = subId,
                serversToInsert = finalEntities + newlyArchived,
                archivedIdsToRemove = restoredArchivedIds.toList()
            )
            val added = (parsed.size - matchedCount).coerceAtLeast(0)
            val removed = (oldNonArchived.size - matchedOldIds.size - newlyArchived.size).coerceAtLeast(0)
            val archivedCount = newlyArchived.size
            val restoredCount = restoredArchivedIds.size
            val archiveNote = buildString {
                if (archivedCount > 0) append(", в архив: $archivedCount")
                if (restoredCount > 0) append(", возвращено из архива: $restoredCount")
            }
            logDao.insert(
                ProbeLogEntity(
                    eventType = "INFO",
                    serverRemarks = subName,
                    youtubeOk = null,
                    telegramOk = null,
                    totalLatencyMs = null,
                    details = "Подписка обновлена: всего ${finalEntities.size} (+$added, −$removed, сохранено проверок: $matchedCount$archiveNote)"
                )
            )
            refreshNetworkHealth()
            return ImportResult.Success(
                addedCount = added,
                subscriptionName = subName,
                updatedExisting = true,
                totalInSubscription = finalEntities.size,
                removedCount = removed,
                archivedCount = archivedCount,
                restoredFromArchiveCount = restoredCount
            )
        }

        val hasActiveAlready = serverDao.getActiveOnce() != null
        val entities = parsed.mapIndexed { idx, p ->
            CustomServerEntity(
                subscriptionId = subId,
                remarks = p.remarks,
                countryCode = p.meta.countryCode,
                countryFlag = p.meta.countryFlag,
                routeGroup = p.meta.routeGroup,
                protocol = p.inspection.protocol,
                network = p.inspection.network,
                networkMode = p.inspection.networkMode,
                security = p.inspection.security,
                hasFragment = p.inspection.hasFragment,
                socksHost = p.inspection.socksEndpoint.host,
                socksPort = p.inspection.socksEndpoint.port,
                ruDomainsCount = p.inspection.ruDomainsCount,
                emptyIpEntriesCount = p.inspection.emptyIpEntriesCount,
                rawJson = p.rawJson,
                isActive = !hasActiveAlready && idx == 0,
                createdAtMs = now + idx,
                endpointFingerprint = ServerArchiveManager.computeEndpointFingerprint(p.rawJson, p.remarks)
            )
        }
        serverDao.insertAll(entities)
        logDao.insert(
            ProbeLogEntity(
                eventType = "INFO",
                serverRemarks = subName,
                youtubeOk = null,
                telegramOk = null,
                totalLatencyMs = null,
                details = "Импортировано Custom серверов: ${entities.size}"
            )
        )
        refreshNetworkHealth()
        return ImportResult.Success(entities.size, subName)
    }

    suspend fun setActiveServer(server: CustomServerEntity) {
        serverDao.setActiveServer(server.id)
        _runtime.update { it.copy(consecutiveFails = 0) }
        logDao.insert(
            ProbeLogEntity(
                eventType = "SWITCH",
                serverRemarks = server.remarks,
                youtubeOk = server.lastYoutubeOk,
                telegramOk = server.lastTelegramOk,
                totalLatencyMs = server.lastTotalLatencyMs,
                details = "Активный сервер изменён вручную (SOCKS ${server.socksHost}:${server.socksPort})"
            )
        )
        refreshNetworkHealth()
    }

    fun resetConsecutiveFails() {
        _runtime.update { it.copy(consecutiveFails = 0) }
    }

    suspend fun toggleFavorite(serverId: Long, isFavorite: Boolean) {
        serverDao.updateFavorite(serverId, isFavorite)
    }

    suspend fun toggleArchivePinned(serverId: Long, pinned: Boolean) {
        serverDao.updateArchivePinned(serverId, pinned)
    }

    suspend fun clearUnpinnedArchive() {
        serverDao.deleteAllUnpinnedArchived()
        logDao.insert(
            ProbeLogEntity(
                eventType = "INFO",
                serverRemarks = "Архив",
                youtubeOk = null,
                telegramOk = null,
                totalLatencyMs = null,
                details = "Очищены незакреплённые неактивные серверы в архиве"
            )
        )
    }

    suspend fun unbanServer(id: Long) {
        serverDao.updateBanUntil(id, 0L)
    }

    suspend fun deleteServer(server: CustomServerEntity) {
        serverDao.deleteById(server.id)
        if (server.isActive) {
            serverDao.getAllOnce().firstOrNull()?.let { next ->
                serverDao.setActiveServer(next.id)
            }
        }
    }

    suspend fun clearLogs() {
        logDao.clearAll()
    }

    suspend fun inspectPatch(server: CustomServerEntity): PatchReport {
        val settings = settingsRepo.getSnapshot()
        val samplePort = 18080 + ((server.id % 1000).toInt())
        return CustomConfigPatcher.patchForProbeWithReport(
            rawJson = server.rawJson,
            localSocksPort = samplePort,
            slimRuLists = settings.slimRuLists
        )
    }

    suspend fun exportBackupJson(
        appVersionName: String,
        appVersionCode: Int
    ): String = withContext(Dispatchers.IO) {
        val settings = settingsRepo.getSnapshot()
        val subs = subDao.getAllOnce()
        val servers = serverDao.getAllOnce()
        BackupManager.exportToJson(
            settings = settings,
            subscriptions = subs,
            servers = servers,
            appVersionName = appVersionName,
            appVersionCode = appVersionCode
        )
    }

    suspend fun restoreBackup(
        backup: AppBackupData,
        mode: BackupRestoreMode,
        applySettings: Boolean
    ): BackupRestoreResult = withContext(Dispatchers.IO) {
        var subsAdded = 0
        var serversAdded = 0
        var skippedDuplicates = 0

        database.withTransaction {
            val subIdMap = mutableMapOf<Long, Long>()
            var fallbackSubId: Long? = null

            if (mode == BackupRestoreMode.REPLACE) {
                serverDao.deleteAll()
                subDao.deleteAll()

                backup.subscriptions.forEach { sub ->
                    val newId = subDao.insert(sub.copy(id = 0L))
                    subIdMap[sub.id] = newId
                    if (fallbackSubId == null) fallbackSubId = newId
                    subsAdded++
                }

                val serversToInsert = if (backup.servers.isNotEmpty()) {
                    var activeAssigned = false
                    backup.servers.map { srv ->
                        val mappedSubId = subIdMap[srv.subscriptionId] ?: fallbackSubId ?: run {
                            val newId = subDao.insert(
                                SubscriptionEntity(
                                    name = srv.originSubscriptionName?.ifBlank { null } ?: "Восстановленная подписка",
                                    lastUpdatedMs = System.currentTimeMillis()
                                )
                            )
                            fallbackSubId = newId
                            subsAdded++
                            newId
                        }
                        val keepActive = srv.isActive && !activeAssigned
                        if (keepActive) activeAssigned = true
                        srv.copy(id = 0L, subscriptionId = mappedSubId, isActive = keepActive)
                    }
                } else {
                    emptyList()
                }

                if (serversToInsert.isNotEmpty()) {
                    val insertedIds = serverDao.insertAll(serversToInsert)
                    serversAdded = insertedIds.size
                    if (serversToInsert.none { it.isActive } && insertedIds.isNotEmpty()) {
                        serverDao.setActiveServer(insertedIds.first())
                    }
                }
            } else {
                val existingSubs = subDao.getAllOnce().toMutableList()
                val existingServers = serverDao.getAllOnce()
                val hasActiveAlready = existingServers.any { it.isActive }
                val existingKeys = existingServers.mapTo(mutableSetOf()) { srv ->
                    serverDedupKey(srv)
                }

                backup.subscriptions.forEach { sub ->
                    val match = existingSubs.firstOrNull {
                        !sub.url.isNullOrBlank() && it.url == sub.url
                    } ?: existingSubs.firstOrNull {
                        sub.url.isNullOrBlank() && it.url.isNullOrBlank() && it.name.equals(sub.name, ignoreCase = true)
                    }
                    if (match != null) {
                        subIdMap[sub.id] = match.id
                        if (fallbackSubId == null) fallbackSubId = match.id
                    } else {
                        val inserted = sub.copy(id = 0L)
                        val newId = subDao.insert(inserted)
                        existingSubs.add(inserted.copy(id = newId))
                        subIdMap[sub.id] = newId
                        if (fallbackSubId == null) fallbackSubId = newId
                        subsAdded++
                    }
                }
                if (fallbackSubId == null) {
                    fallbackSubId = existingSubs.firstOrNull()?.id
                }

                var activeAssigned = hasActiveAlready
                val serversToInsert = mutableListOf<CustomServerEntity>()
                backup.servers.forEach { srv ->
                    val mappedSubId = subIdMap[srv.subscriptionId] ?: fallbackSubId ?: run {
                        val newId = subDao.insert(
                            SubscriptionEntity(
                                name = srv.originSubscriptionName?.ifBlank { null } ?: "Восстановленная подписка",
                                lastUpdatedMs = System.currentTimeMillis()
                            )
                        )
                        fallbackSubId = newId
                        subsAdded++
                        newId
                    }
                    val mapped = srv.copy(id = 0L, subscriptionId = mappedSubId)
                    val key = serverDedupKey(mapped)
                    if (!existingKeys.add(key)) {
                        skippedDuplicates++
                        return@forEach
                    }
                    val keepActive = mapped.isActive && !activeAssigned
                    if (keepActive) activeAssigned = true
                    serversToInsert.add(mapped.copy(isActive = keepActive))
                }

                if (serversToInsert.isNotEmpty()) {
                    val insertedIds = serverDao.insertAll(serversToInsert)
                    serversAdded = insertedIds.size
                    if (!activeAssigned && insertedIds.isNotEmpty()) {
                        serverDao.setActiveServer(insertedIds.first())
                    }
                }
            }
        }

        val willApplySettings = (mode == BackupRestoreMode.REPLACE || applySettings) && backup.settings != null
        if (willApplySettings && backup.settings != null) {
            settingsRepo.update { backup.settings }
        }

        _runtime.update { it.copy(consecutiveFails = 0) }
        logDao.insert(
            ProbeLogEntity(
                eventType = "INFO",
                serverRemarks = "Резервная копия",
                youtubeOk = null,
                telegramOk = null,
                totalLatencyMs = null,
                details = buildString {
                    append(if (mode == BackupRestoreMode.REPLACE) "Полное восстановление" else "Объединение копии")
                    append(": +$subsAdded подп., +$serversAdded серв.")
                    if (skippedDuplicates > 0) append(", пропущено дублей: $skippedDuplicates")
                    if (willApplySettings) append(", настройки применены")
                }
            )
        )
        refreshNetworkHealth()

        BackupRestoreResult(
            subscriptionsAdded = subsAdded,
            serversAdded = serversAdded,
            serversSkippedDuplicates = skippedDuplicates,
            settingsApplied = willApplySettings,
            mode = mode
        )
    }

    private fun serverDedupKey(srv: CustomServerEntity): String {
        val coreKey = srv.endpointFingerprint?.takeIf { it.isNotBlank() } ?: srv.rawJson.trim()
        return "${srv.subscriptionId}|${srv.isArchived}|$coreKey"
    }

    private fun stripYtPrefix(detail: String): String =
        detail.removePrefix("YT: ").removePrefix("YT ")

    private fun stripGeminiPrefix(detail: String): String =
        detail.removePrefix("Gemini: ")
}
