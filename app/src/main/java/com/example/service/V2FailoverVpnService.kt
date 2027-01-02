package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.V2FailoverApp
import com.example.core.CandidateProbeSlot
import com.example.core.MultiOutboundBuilder
import com.example.core.XrayCoreEngine
import com.example.data.db.CustomServerEntity
import com.example.data.prefs.ArchiveProbeMode
import com.example.data.prefs.SplitTunnelMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Full standalone Android VpnService powered by embedded XTLS/libXray (Xray-core 26.6.27).
 * Includes real YouTube-video + Telegram health monitoring and automatic same-country-first failover.
 */
class V2FailoverVpnService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tunnelMutex = Mutex()
    private var vpnInterface: ParcelFileDescriptor? = null
    private var monitorJob: Job? = null
    private var standbyJob: Job? = null
    private var archiveJob: Job? = null
    private var subAutoUpdateJob: Job? = null

    @Volatile
    private var activeStandbySlots: List<CandidateProbeSlot> = emptyList()

    @Volatile
    private var activeArchiveSlots: List<CandidateProbeSlot> = emptyList()

    @Volatile
    private var shuttingDown = false

    @Volatile
    private var lastNotificationText: String = "Подключение к Xray-core…"

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                shuttingDown = true
                ServiceKeepAlivePrefs.setVpnDesiredRunning(this, false)
                monitorJob?.cancel()
                monitorJob = null
                standbyJob?.cancel()
                standbyJob = null
                archiveJob?.cancel()
                archiveJob = null
                subAutoUpdateJob?.cancel()
                subAutoUpdateJob = null
                activeStandbySlots = emptyList()
                activeArchiveSlots = emptyList()
                // Stop Xray FIRST, THEN close TUN fd, THEN stopSelf (prevents Go runtime abort on closed fd)
                scope.launch {
                    withContext(NonCancellable) {
                        shutdownVpnOrdered()
                    }
                    stopForegroundCompat()
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_RELOAD -> {
                shuttingDown = false
                ServiceKeepAlivePrefs.setVpnDesiredRunning(this, true)
                if (!startForegroundWithNotif("Переключение сервера…")) {
                    ServiceKeepAlivePrefs.setVpnDesiredRunning(this, false)
                    stopSelf()
                    return START_NOT_STICKY
                }
                scope.launch { connectActiveServer() }
                return START_STICKY
            }
            ACTION_START -> {
                shuttingDown = false
                ServiceKeepAlivePrefs.setVpnDesiredRunning(this, true)
                if (!startForegroundWithNotif("Подключение к Xray-core…")) {
                    ServiceKeepAlivePrefs.setVpnDesiredRunning(this, false)
                    stopSelf()
                    return START_NOT_STICKY
                }
                scope.launch { connectActiveServer() }
                return START_STICKY
            }
            else -> {
                // System restarted the START_STICKY service (intent == null) after process kill / Clear All
                if (!ServiceKeepAlivePrefs.isVpnDesiredRunning(this)) {
                    shuttingDown = true
                    stopForegroundCompat()
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (prepare(this) != null) {
                    // VPN permission was revoked while the process was stopped
                    ServiceKeepAlivePrefs.setVpnDesiredRunning(this, false)
                    shuttingDown = true
                    stopForegroundCompat()
                    stopSelf()
                    return START_NOT_STICKY
                }
                shuttingDown = false
                if (vpnInterface != null) {
                    // Tunnel is already active — keep it alive without interruption
                    startForegroundWithNotif(lastNotificationText)
                    return START_STICKY
                }
                if (!startForegroundWithNotif("Восстановление VPN…")) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                scope.launch { connectActiveServer() }
                return START_STICKY
            }
        }
    }

    private fun startForegroundWithNotif(text: String): Boolean {
        lastNotificationText = text
        val notif = buildNotification(text)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notif)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun stopForegroundCompat() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Never tear down the VPN when the user swipes the app away or taps "Clear all" in recents.
        // Re-assert the ongoing foreground notification so OEM task killers keep the tunnel alive.
        if (!shuttingDown && ServiceKeepAlivePrefs.isVpnDesiredRunning(this)) {
            startForegroundWithNotif(lastNotificationText)
        }
        super.onTaskRemoved(rootIntent)
    }

    private suspend fun connectActiveServer() {
        val repo = (application as V2FailoverApp).repository
        if (shuttingDown) return

        val active = repo.getActiveServerOnce()
        if (active == null) {
            ServiceKeepAlivePrefs.setVpnDesiredRunning(this, false)
            repo.setVpnState(running = false, statusText = "Нет активного сервера для подключения")
            shutdownVpnOrdered()
            stopForegroundCompat()
            stopSelf()
            return
        }

        // Wait cleanly if a batch scan is currently stopping Xray
        val ok = tunnelMutex.withLock {
            if (shuttingDown) return@withLock false
            startTunnelForServerLocked(active)
        }
        if (shuttingDown) {
            shutdownVpnOrdered()
            return
        }

        if (ok) {
            repo.setVpnState(running = true, statusText = "VPN подключён: ${active.remarks}")
            updateNotification("Подключено: ${active.remarks}")
            scope.launch {
                delay(700L)
                if (!shuttingDown) repo.refreshExitInfo()
            }
            startFailoverLoop()
            startStandbyLoop()
            startArchiveLoop()
            startSubscriptionAutoUpdateLoop()
        } else {
            val err = XrayCoreEngine.getLastError() ?: "Ошибка запуска Xray"
            ServiceKeepAlivePrefs.setVpnDesiredRunning(this, false)
            repo.setVpnState(running = false, statusText = "Ошибка VPN: $err")
            repo.recordSystemLog("ERROR", active.remarks, "Не удалось запустить VPN: $err")
            shutdownVpnOrdered()
            stopForegroundCompat()
            stopSelf()
        }
    }

    private suspend fun startTunnelForServerLocked(server: CustomServerEntity): Boolean {
        return try {
            // Stop Xray FIRST while old TUN fd is still valid so Go exits cleanly without aborting
            XrayCoreEngine.stop()
            closeTunInterface()

            val builder = Builder()
                .setSession("V2Failover")
                .setMtu(1500)
                .addAddress("10.0.0.2", 30)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("1.1.1.1")
                .addDnsServer("8.8.8.8")
                .setBlocking(false)

            val settings = (application as V2FailoverApp).repository.settingsRepo.getSnapshot()
            val selectedPkgs = settings.splitTunnelPackages
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != packageName }
                .toSet()

            when (settings.splitTunnelMode) {
                SplitTunnelMode.ALL -> {
                    runCatching { builder.addDisallowedApplication(packageName) }
                }
                SplitTunnelMode.BYPASS_SELECTED -> {
                    runCatching { builder.addDisallowedApplication(packageName) }
                    for (pkg in selectedPkgs) {
                        runCatching { builder.addDisallowedApplication(pkg) }
                    }
                }
                SplitTunnelMode.VPN_ONLY_SELECTED -> {
                    var added = 0
                    for (pkg in selectedPkgs) {
                        if (runCatching { builder.addAllowedApplication(pkg) }.isSuccess) {
                            added++
                        }
                    }
                    if (added == 0) {
                        val repo = (application as V2FailoverApp).repository
                        repo.setVpnState(
                            running = false,
                            statusText = "Выберите хотя бы одно приложение для режима «Через VPN»"
                        )
                        return false
                    }
                }
            }

            val pfd = builder.establish() ?: return false
            vpnInterface = pfd

            val repo = (application as V2FailoverApp).repository
            val socksPort = server.socksPort.takeIf { it in 1..65535 } ?: 10808
            val standbyCandidates = if (settings.standbyProbeEnabled) {
                repo.getTopStandbyCandidates(server, limit = 3)
            } else {
                emptyList()
            }
            val archiveCandidates = if (settings.archiveProbeMode != ArchiveProbeMode.MANUAL) {
                val excludeIds = (standbyCandidates.map { it.id } + server.id).toSet()
                repo.getMostOverdueArchivedCandidates(excludeIds = excludeIds, limit = 2)
            } else {
                emptyList()
            }

            val vpnCfg = MultiOutboundBuilder.buildVpnConfigWithStandby(
                rawJson = server.rawJson,
                socksPortOverride = socksPort,
                tunMtu = 1500,
                standbyCandidates = standbyCandidates,
                archiveCandidates = archiveCandidates
            )

            var result = XrayCoreEngine.startFromJson(
                context = this,
                configJson = vpnCfg.configJson,
                tunFd = pfd.fd,
                protectFn = { fd -> protect(fd) }
            )
            var resolvedStandbySlots = vpnCfg.standbySlots
            var resolvedArchiveSlots = vpnCfg.archiveSlots

            // Fallback 1: if an incompatible archive server breaks startup, retry with standby only
            if (result.isFailure && archiveCandidates.isNotEmpty()) {
                val standbyOnlyCfg = MultiOutboundBuilder.buildVpnConfigWithStandby(
                    rawJson = server.rawJson,
                    socksPortOverride = socksPort,
                    tunMtu = 1500,
                    standbyCandidates = standbyCandidates,
                    archiveCandidates = emptyList()
                )
                result = XrayCoreEngine.startFromJson(
                    context = this,
                    configJson = standbyOnlyCfg.configJson,
                    tunFd = pfd.fd,
                    protectFn = { fd -> protect(fd) }
                )
                resolvedStandbySlots = standbyOnlyCfg.standbySlots
                resolvedArchiveSlots = emptyList()
            }

            // Fallback 2: if an incompatible standby candidate breaks startup, connect active server alone
            if (result.isFailure && standbyCandidates.isNotEmpty()) {
                val plainCfg = MultiOutboundBuilder.buildVpnConfigWithStandby(
                    rawJson = server.rawJson,
                    socksPortOverride = socksPort,
                    tunMtu = 1500,
                    standbyCandidates = emptyList(),
                    archiveCandidates = emptyList()
                )
                result = XrayCoreEngine.startFromJson(
                    context = this,
                    configJson = plainCfg.configJson,
                    tunFd = pfd.fd,
                    protectFn = { fd -> protect(fd) }
                )
                resolvedStandbySlots = emptyList()
                resolvedArchiveSlots = emptyList()
            }

            if (result.isSuccess) {
                activeStandbySlots = resolvedStandbySlots
                activeArchiveSlots = resolvedArchiveSlots
                repo.setStandbyStatus(
                    activeCount = resolvedStandbySlots.size,
                    archiveSlotsCount = resolvedArchiveSlots.size
                )
            } else {
                activeStandbySlots = emptyList()
                activeArchiveSlots = emptyList()
                repo.setStandbyStatus(activeCount = 0, archiveSlotsCount = 0)
                closeTunInterface()
            }
            result.isSuccess
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            activeStandbySlots = emptyList()
            activeArchiveSlots = emptyList()
            closeTunInterface()
            false
        }
    }

    private fun startFailoverLoop() {
        monitorJob?.cancel()
        val repo = (application as V2FailoverApp).repository

        monitorJob = scope.launch {
            delay(6_000L)
            while (isActive && !shuttingDown) {
                try {
                    // Never compete with an active user-initiated scan or single-server probe for the singleton libXray core
                    if (repo.runtime.value.isBatchScanning || repo.runtime.value.checkingServerId != null) {
                        delay(2_000L)
                        continue
                    }

                    val settings = repo.settingsRepo.getSnapshot()
                    val result = repo.runProbeNow(triggerSource = "vpn_auto")
                    val active = repo.getActiveServerOnce()

                    if (shuttingDown || repo.runtime.value.isBatchScanning || repo.runtime.value.checkingServerId != null) {
                        delay(2_000L)
                        continue
                    }

                    if (result != null && result.allOk) {
                        val suffix = if (!settings.autoSwitchEnabled) " • зафиксирован" else ""
                        updateNotification("${active?.remarks ?: "VPN"}$suffix • YT+TG OK (${result.totalLatencyMs} мс)")
                        delay(settings.checkIntervalSec * 1000L)
                        continue
                    }

                    if (result != null && !result.allOk && active != null) {
                        val latestSettings = repo.settingsRepo.getSnapshot()
                        if (!latestSettings.autoSwitchEnabled) {
                            updateNotification("${active.remarks} • зафиксирован (автоперекл. выкл.)")
                            delay(latestSettings.checkIntervalSec * 1000L)
                            continue
                        }
                        val fails = repo.runtime.value.consecutiveFails
                        updateNotification("Сбой $fails/${latestSettings.failThreshold}: ${active.remarks}")
                        if (fails >= latestSettings.failThreshold) {
                            updateNotification("Ищу рабочий сервер (сначала та же страна)…")
                            val switchedOrRestored = tunnelMutex.withLock {
                                if (shuttingDown || repo.runtime.value.isBatchScanning || repo.runtime.value.checkingServerId != null) return@withLock true
                                if (!repo.settingsRepo.getSnapshot().autoSwitchEnabled) return@withLock true
                                standbyJob?.cancel()
                                standbyJob = null
                                archiveJob?.cancel()
                                archiveJob = null
                                activeStandbySlots = emptyList()
                                activeArchiveSlots = emptyList()
                                val replacement = repo.findWorkingReplacementForActive(
                                    active = active,
                                    protectFn = { fd -> protect(fd) }
                                ) { progress ->
                                    updateNotification(progress)
                                }
                                if (replacement != null) {
                                    val switched = startTunnelForServerLocked(replacement)
                                    if (switched) {
                                        repo.switchActiveServerForFailover(
                                            from = active,
                                            to = replacement,
                                            reason = result.summaryReason
                                        )
                                        repo.setVpnState(true, "Автопереключено: ${replacement.remarks}")
                                        updateNotification("Переключено: ${replacement.remarks}")
                                        startStandbyLoop()
                                        startArchiveLoop()
                                        scope.launch {
                                            delay(700L)
                                            if (!shuttingDown) repo.refreshExitInfo()
                                        }
                                        true
                                    } else {
                                        startTunnelForServerLocked(active)
                                    }
                                } else {
                                    val restored = startTunnelForServerLocked(active)
                                    if (restored) {
                                        updateNotification("Нет рабочих резервных серверов — повтор позже")
                                    } else {
                                        repo.setVpnState(false, "Не удалось восстановить VPN-туннель")
                                        updateNotification("Не удалось восстановить VPN-туннель")
                                    }
                                    restored
                                }
                            }
                            if (switchedOrRestored) {
                                if (activeStandbySlots.isNotEmpty() && standbyJob?.isActive != true) {
                                    startStandbyLoop()
                                }
                                delay(settings.switchCooldownSec * 1000L)
                                continue
                            }
                        }
                        delay(settings.retryDelaySec * 1000L)
                    } else {
                        delay(settings.checkIntervalSec * 1000L)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    delay(20_000L)
                }
            }
        }
    }

    private fun startStandbyLoop() {
        standbyJob?.cancel()
        val slotsAtStart = activeStandbySlots
        if (slotsAtStart.isEmpty() || shuttingDown) return
        val repo = (application as V2FailoverApp).repository

        standbyJob = scope.launch {
            // Let active VPN apps (e.g. video playback) settle before probing standby nodes
            delay(15_000L)
            while (isActive && !shuttingDown) {
                try {
                    val settings = repo.settingsRepo.getSnapshot()
                    if (!settings.standbyProbeEnabled) {
                        delay(5_000L)
                        continue
                    }
                    if (repo.runtime.value.isBatchScanning || repo.runtime.value.checkingServerId != null) {
                        delay(3_000L)
                        continue
                    }
                    val slots = activeStandbySlots
                    if (slots.isEmpty()) break

                    // Probe sequentially with a short pause to keep CPU/bandwidth load minimal
                    for (slot in slots) {
                        if (!isActive || shuttingDown) break
                        if (repo.runtime.value.isBatchScanning || repo.runtime.value.checkingServerId != null) break
                        if (!repo.settingsRepo.getSnapshot().standbyProbeEnabled) break
                        repo.probeStandbySlot(slot)
                        delay(800L)
                    }
                    delay(settings.standbyProbeIntervalSec * 1000L)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    delay(30_000L)
                }
            }
        }
    }

    private fun startArchiveLoop() {
        archiveJob?.cancel()
        val slotsAtStart = activeArchiveSlots
        if (slotsAtStart.isEmpty() || shuttingDown) return
        val repo = (application as V2FailoverApp).repository

        archiveJob = scope.launch {
            val lastProbedById = mutableMapOf<Long, Long>()
            // Wait well after tunnel startup so foreground video/traffic is never impacted
            delay(45_000L)
            while (isActive && !shuttingDown) {
                try {
                    val settings = repo.settingsRepo.getSnapshot()
                    if (settings.archiveProbeMode == ArchiveProbeMode.MANUAL) {
                        delay(60_000L)
                        continue
                    }
                    if (repo.runtime.value.isBatchScanning || repo.runtime.value.checkingServerId != null) {
                        delay(15_000L)
                        continue
                    }
                    val slots = activeArchiveSlots
                    if (slots.isEmpty()) break

                    val intervalMs = when (settings.archiveProbeMode) {
                        ArchiveProbeMode.DAILY -> 24L * 3_600_000L
                        ArchiveProbeMode.SOFT_BG -> settings.archiveProbeIntervalHours.coerceIn(1, 24) * 3_600_000L
                        ArchiveProbeMode.MANUAL -> Long.MAX_VALUE
                    }
                    val now = System.currentTimeMillis()
                    for (slot in slots) {
                        if (!isActive || shuttingDown) break
                        if (repo.runtime.value.isBatchScanning || repo.runtime.value.checkingServerId != null) break
                        val curMode = repo.settingsRepo.getSnapshot().archiveProbeMode
                        if (curMode == ArchiveProbeMode.MANUAL) break
                        val lastChecked = maxOf(
                            slot.server.lastCheckedMs ?: 0L,
                            lastProbedById[slot.server.id] ?: 0L
                        )
                        if (now - lastChecked >= intervalMs) {
                            repo.probeArchiveSlot(slot)
                            lastProbedById[slot.server.id] = System.currentTimeMillis()
                            delay(1_500L)
                        }
                    }
                    repo.pruneExpiredArchiveServers()
                    // Wake up hourly to re-evaluate mode changes or newly due slots
                    delay(minOf(intervalMs, 3_600_000L))
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    delay(60_000L)
                }
            }
        }
    }

    private fun startSubscriptionAutoUpdateLoop() {
        subAutoUpdateJob?.cancel()
        if (shuttingDown) return
        val repo = (application as V2FailoverApp).repository

        subAutoUpdateJob = scope.launch {
            // Delay first check so tunnel startup is never contended
            delay(60_000L)
            while (isActive && !shuttingDown) {
                try {
                    val prevActive = repo.getActiveServerOnce()
                    val res = repo.autoUpdateDueSubscriptionsIfNeeded()
                    if (res != null && res.updatedSubs > 0) {
                        val updatedActive = repo.getActiveServerOnce()
                        if (updatedActive != null && prevActive != null && updatedActive.rawJson != prevActive.rawJson) {
                            tunnelMutex.withLock {
                                if (!shuttingDown) {
                                    startTunnelForServerLocked(updatedActive)
                                }
                            }
                        }
                    }
                    // Wake up every 30 minutes to check whether any subscription is due
                    delay(30L * 60_000L)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    delay(10L * 60_000L)
                }
            }
        }
    }

    private suspend fun shutdownVpnOrdered() {
        tunnelMutex.withLock {
            monitorJob?.cancel()
            monitorJob = null
            standbyJob?.cancel()
            standbyJob = null
            archiveJob?.cancel()
            archiveJob = null
            subAutoUpdateJob?.cancel()
            subAutoUpdateJob = null
            activeStandbySlots = emptyList()
            activeArchiveSlots = emptyList()
            // MUST stop Xray BEFORE closing ParcelFileDescriptor so Go TUN reader never hits a closed fd
            XrayCoreEngine.stop()
            closeTunInterface()
            (application as? V2FailoverApp)?.repository?.setVpnState(false, "VPN отключён")
        }
    }

    private fun closeTunInterface() {
        val pfd = vpnInterface
        vpnInterface = null
        runCatching { pfd?.close() }
    }

    override fun onRevoke() {
        shuttingDown = true
        ServiceKeepAlivePrefs.setVpnDesiredRunning(this, false)
        monitorJob?.cancel()
        monitorJob = null
        standbyJob?.cancel()
        standbyJob = null
        archiveJob?.cancel()
        archiveJob = null
        subAutoUpdateJob?.cancel()
        subAutoUpdateJob = null
        activeStandbySlots = emptyList()
        activeArchiveSlots = emptyList()
        CoroutineScope(Dispatchers.IO).launch {
            shutdownVpnOrdered()
            stopForegroundCompat()
            stopSelf()
        }
        super.onRevoke()
    }

    override fun onDestroy() {
        shuttingDown = true
        monitorJob?.cancel()
        monitorJob = null
        standbyJob?.cancel()
        standbyJob = null
        archiveJob?.cancel()
        archiveJob = null
        subAutoUpdateJob?.cancel()
        subAutoUpdateJob = null
        activeStandbySlots = emptyList()
        activeArchiveSlots = emptyList()
        // Use independent IO scope so Xray finishes stopping cleanly before TUN fd closes
        CoroutineScope(Dispatchers.IO).launch {
            shutdownVpnOrdered()
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "VPN и автопереключение",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(text: String) {
        if (shuttingDown) return
        lastNotificationText = text
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            10,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = Intent(this, V2FailoverVpnService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            11,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("V2Failover VPN (Xray-core)")
            .setContentText(contentText)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(0, "Отключить", stopPending)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "v2failover_vpn_channel"
        const val NOTIFICATION_ID = 4202
        const val ACTION_START = "com.example.vpn.START"
        const val ACTION_STOP = "com.example.vpn.STOP"
        const val ACTION_RELOAD = "com.example.vpn.RELOAD"

        fun start(context: Context) {
            val intent = Intent(context, V2FailoverVpnService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun reload(context: Context) {
            val intent = Intent(context, V2FailoverVpnService::class.java).apply {
                action = ACTION_RELOAD
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, V2FailoverVpnService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
