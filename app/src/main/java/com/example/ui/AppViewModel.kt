package com.example.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.V2FailoverApp
import com.example.core.AppBackupData
import com.example.core.AppUpdateChecker
import com.example.core.AppUpdateState
import com.example.core.BackupManager
import com.example.core.BackupParseResult
import com.example.core.BackupRestoreMode
import com.example.core.CandidateQueue
import com.example.core.FailoverEngine
import com.example.core.PatchReport
import com.example.core.ProbeService
import com.example.data.db.CustomServerEntity
import com.example.data.db.ProbeLogEntity
import com.example.data.db.SubscriptionEntity
import com.example.data.prefs.AppSettings
import com.example.data.repository.ImportResult
import com.example.data.repository.MonitorRuntimeState
import com.example.core.XrayCoreEngine
import com.example.service.FailoverMonitorService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MainUiState(
    val settings: AppSettings = AppSettings(),
    val runtime: MonitorRuntimeState = MonitorRuntimeState(),
    val subscriptions: List<SubscriptionEntity> = emptyList(),
    val servers: List<CustomServerEntity> = emptyList(),
    val logs: List<ProbeLogEntity> = emptyList(),
    val activeServer: CustomServerEntity? = null,
    val candidateQueue: CandidateQueue = CandidateQueue(null, "Не выбрана", emptyList(), emptyList(), emptyList()),
    val patchReport: PatchReport? = null,
    val patchTargetRemarks: String? = null,
    val pendingBackup: AppBackupData? = null,
    val isBackupBusy: Boolean = false,
    val updateState: AppUpdateState = AppUpdateState.Idle,
    val snackbarMessage: String? = null,
    val isImporting: Boolean = false
)

private data class BaseStreams(
    val settings: AppSettings,
    val runtime: MonitorRuntimeState,
    val subscriptions: List<SubscriptionEntity>,
    val servers: List<CustomServerEntity>,
    val logs: List<ProbeLogEntity>
)

private data class OverlayState(
    val patchReport: PatchReport? = null,
    val patchTargetRemarks: String? = null,
    val pendingBackup: AppBackupData? = null,
    val isBackupBusy: Boolean = false,
    val updateState: AppUpdateState = AppUpdateState.Idle,
    val snackbarMessage: String? = null,
    val isImporting: Boolean = false
)

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = (application as V2FailoverApp).repository
    private val overlay = MutableStateFlow(OverlayState())
    private var batchScanJob: Job? = null
    private var singleProbeJob: Job? = null
    private var singleServerJob: Job? = null

    private val baseFlow = combine(
        repo.settingsRepo.settings,
        repo.runtime,
        repo.subscriptions,
        repo.servers,
        repo.logs
    ) { settings, runtime, subs, servers, logs ->
        BaseStreams(settings, runtime, subs, servers, logs)
    }

    val uiState: StateFlow<MainUiState> = combine(baseFlow, overlay) { base, ov ->
        val active = base.servers.firstOrNull { it.isActive } ?: base.servers.firstOrNull()
        val queue = FailoverEngine.buildQueue(active, base.servers, requireGemini = base.settings.requireGemini)
        MainUiState(
            settings = base.settings,
            runtime = base.runtime,
            subscriptions = base.subscriptions,
            servers = base.servers,
            logs = base.logs,
            activeServer = active,
            candidateQueue = queue,
            patchReport = ov.patchReport,
            patchTargetRemarks = ov.patchTargetRemarks,
            pendingBackup = ov.pendingBackup,
            isBackupBusy = ov.isBackupBusy,
            updateState = ov.updateState,
            snackbarMessage = ov.snackbarMessage,
            isImporting = ov.isImporting
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MainUiState()
    )

    init {
        viewModelScope.launch {
            repo.refreshNetworkHealth()
            val prevRaw = repo.getActiveServerOnce()?.rawJson
            val res = repo.autoUpdateDueSubscriptionsIfNeeded()
            if (res != null && res.updatedSubs > 0) {
                val updatedRaw = repo.getActiveServerOnce()?.rawJson
                if (uiState.value.runtime.isVpnRunning && updatedRaw != null && updatedRaw != prevRaw) {
                    com.example.service.V2FailoverVpnService.reload(getApplication())
                }
            }
        }
    }

    fun refreshNetworkHealth() {
        viewModelScope.launch {
            repo.refreshNetworkHealth()
        }
    }

    fun runProbeNow() {
        if (singleProbeJob?.isActive == true) return
        singleProbeJob = viewModelScope.launch {
            try {
                repo.runProbeNow(triggerSource = "manual")
            } catch (_: CancellationException) {
                overlay.value = overlay.value.copy(snackbarMessage = "Проверка остановлена")
            }
        }
    }

    fun scanAllServers(context: Context, targetServers: List<CustomServerEntity>? = null) =
        scanAllByService(context, ProbeService.ALL, targetServers)

    fun scanGeminiAllServers(context: Context) = scanAllByService(context, ProbeService.GEMINI)

    fun scanAllByService(
        context: Context,
        service: ProbeService,
        targetServers: List<CustomServerEntity>? = null
    ) {
        if (batchScanJob?.isActive == true || singleServerJob?.isActive == true) return
        batchScanJob = viewModelScope.launch {
            val wasVpn = uiState.value.runtime.isVpnRunning
            try {
                val (ok, total) = repo.batchProbeAllServers(targetServers = targetServers, service = service)
                if (total > 0) {
                    val msg = if (service == ProbeService.ALL) {
                        "Проверка завершена: рабочих $ok из $total"
                    } else {
                        "Проверка ${service.label} завершена: доступен на $ok из $total"
                    }
                    overlay.value = overlay.value.copy(snackbarMessage = msg)
                }
            } catch (_: CancellationException) {
                overlay.value = overlay.value.copy(
                    snackbarMessage = "Проверка ${service.label} остановлена"
                )
            } finally {
                withContext(NonCancellable) {
                    if (wasVpn) {
                        com.example.service.V2FailoverVpnService.reload(context)
                    }
                }
            }
        }
    }

    fun probeServer(
        context: Context,
        server: CustomServerEntity,
        service: ProbeService = ProbeService.ALL
    ) {
        if (batchScanJob?.isActive == true || singleServerJob?.isActive == true) return
        singleServerJob = viewModelScope.launch {
            val wasVpn = uiState.value.runtime.isVpnRunning
            try {
                val outcome = repo.probeSingleServer(server = server, service = service)
                overlay.value = overlay.value.copy(
                    snackbarMessage = "${server.remarks}: ${outcome.detail}"
                )
            } catch (_: CancellationException) {
                overlay.value = overlay.value.copy(
                    snackbarMessage = "Проверка ${server.remarks} остановлена"
                )
            } finally {
                withContext(NonCancellable) {
                    if (wasVpn) {
                        com.example.service.V2FailoverVpnService.reload(context)
                    }
                }
            }
        }
    }

    fun stopScan() {
        val wasVpn = uiState.value.runtime.isVpnRunning
        val hadJob = batchScanJob?.isActive == true || singleProbeJob?.isActive == true || singleServerJob?.isActive == true
        batchScanJob?.cancel()
        singleProbeJob?.cancel()
        singleServerJob?.cancel()
        batchScanJob = null
        singleProbeJob = null
        singleServerJob = null
        if (hadJob && !wasVpn) {
            // Closing local probe SOCKS ports immediately unblocks in-flight OkHttp checks
            viewModelScope.launch(Dispatchers.IO) {
                XrayCoreEngine.stop()
            }
        }
    }

    fun selectBestGeminiServer(context: Context) {
        val current = uiState.value
        val active = current.activeServer
        val now = System.currentTimeMillis()
        val geminiOk = current.servers
            .filter { it.lastGeminiOk == true && it.bannedUntilMs <= now }
            .sortedWith(
                compareByDescending<CustomServerEntity> {
                    active != null && it.countryCode != null && it.countryCode == active.countryCode
                }.thenByDescending {
                    it.lastYoutubeOk == true && it.lastTelegramOk == true
                }.thenBy {
                    it.lastTotalLatencyMs ?: Long.MAX_VALUE
                }
            )
        val target = geminiOk.firstOrNull()
        if (target == null) {
            overlay.value = overlay.value.copy(
                snackbarMessage = "Пока нет проверенных серверов с Gemini — нажмите «Проверить Gemini»"
            )
            return
        }
        viewModelScope.launch {
            val wasVpn = uiState.value.runtime.isVpnRunning
            repo.setActiveServer(target)
            overlay.value = overlay.value.copy(
                snackbarMessage = "Выбран сервер с Gemini: ${target.remarks}"
            )
            if (wasVpn) {
                com.example.service.V2FailoverVpnService.reload(context)
            }
        }
    }

    fun toggleRequireGemini(enabled: Boolean) {
        viewModelScope.launch {
            repo.settingsRepo.update { it.copy(requireGemini = enabled) }
            overlay.value = overlay.value.copy(
                snackbarMessage = if (enabled) {
                    "Режим Gemini включён: автопереключение требует доступность Gemini"
                } else {
                    "Режим Gemini выключен: автопереключение по YouTube + Telegram"
                }
            )
        }
    }

    fun toggleAutoSwitch(enabled: Boolean) {
        viewModelScope.launch {
            repo.settingsRepo.update { it.copy(autoSwitchEnabled = enabled) }
            repo.resetConsecutiveFails()
            val activeName = uiState.value.activeServer?.remarks
            overlay.value = overlay.value.copy(
                snackbarMessage = if (enabled) {
                    "Автопереключение включено"
                } else if (!activeName.isNullOrBlank()) {
                    "Сервер зафиксирован: $activeName (автопереключение выключено)"
                } else {
                    "Автопереключение выключено"
                }
            )
        }
    }

    fun saveSplitTunnel(
        mode: com.example.data.prefs.SplitTunnelMode,
        packages: Set<String>,
        context: Context
    ) {
        viewModelScope.launch {
            val wasVpn = uiState.value.runtime.isVpnRunning
            repo.settingsRepo.update {
                it.copy(splitTunnelMode = mode, splitTunnelPackages = packages)
            }
            val msg = when (mode) {
                com.example.data.prefs.SplitTunnelMode.ALL ->
                    "Маршрутизация: все приложения через VPN"
                com.example.data.prefs.SplitTunnelMode.BYPASS_SELECTED ->
                    "Напрямую без VPN: ${packages.size} прилож."
                com.example.data.prefs.SplitTunnelMode.VPN_ONLY_SELECTED ->
                    "Через VPN только: ${packages.size} прилож."
            }
            overlay.value = overlay.value.copy(snackbarMessage = msg)
            if (wasVpn) {
                com.example.service.V2FailoverVpnService.reload(context)
            }
        }
    }

    fun startVpn(context: Context) {
        com.example.service.V2FailoverVpnService.start(context)
    }

    fun stopVpn(context: Context) {
        com.example.service.V2FailoverVpnService.stop(context)
    }

    fun toggleMonitorService(context: Context) {
        if (uiState.value.runtime.isServiceRunning) {
            FailoverMonitorService.stop(context)
        } else {
            FailoverMonitorService.start(context)
        }
    }

    fun importFromText(rawJson: String, subName: String) {
        viewModelScope.launch {
            overlay.value = overlay.value.copy(isImporting = true)
            val result = repo.importFromRawText(rawJson, subName)
            handleImportResult(result)
        }
    }

    fun importFromUrl(url: String, subName: String) {
        viewModelScope.launch {
            overlay.value = overlay.value.copy(isImporting = true)
            val result = repo.importFromUrl(url, subName)
            handleImportResult(result)
        }
    }

    fun refreshAllSubscriptions(context: Context) {
        if (uiState.value.runtime.isUpdatingSubscriptions) return
        viewModelScope.launch {
            val wasVpn = uiState.value.runtime.isVpnRunning
            val prevRaw = uiState.value.activeServer?.rawJson
            val res = repo.refreshAllSubscriptions()
            val archiveNote = buildString {
                if (res.archivedCount > 0) append(", в архив: ${res.archivedCount}")
                if (res.restoredFromArchiveCount > 0) append(", возвращено: ${res.restoredFromArchiveCount}")
            }
            val msg = when {
                res.updatedSubs > 0 && res.errors.isEmpty() ->
                    "Подписки обновлены: ${res.totalServers} серверов (+${res.addedCount}, −${res.removedCount}$archiveNote)"
                res.updatedSubs > 0 ->
                    "Обновлено ${res.updatedSubs} подписок (${res.totalServers} серв.). Ошибка: ${res.errors.first()}"
                else ->
                    res.errors.firstOrNull() ?: "Не удалось обновить подписки"
            }
            overlay.value = overlay.value.copy(snackbarMessage = msg)
            if (wasVpn && res.updatedSubs > 0) {
                val updatedActive = repo.getActiveServerOnce()
                if (updatedActive != null && updatedActive.rawJson != prevRaw) {
                    com.example.service.V2FailoverVpnService.reload(context)
                }
            }
        }
    }

    fun refreshSingleSubscription(context: Context, sub: SubscriptionEntity) {
        if (uiState.value.runtime.isUpdatingSubscriptions) return
        viewModelScope.launch {
            val wasVpn = uiState.value.runtime.isVpnRunning
            val prevRaw = uiState.value.activeServer?.rawJson
            val res = repo.refreshSingleSubscription(sub)
            handleImportResult(res)
            if (wasVpn && res is ImportResult.Success) {
                val updatedActive = repo.getActiveServerOnce()
                if (updatedActive != null && updatedActive.rawJson != prevRaw) {
                    com.example.service.V2FailoverVpnService.reload(context)
                }
            }
        }
    }

    fun updateSubscriptionAutoUpdate(enabled: Boolean, intervalHours: Int) {
        val safeHours = intervalHours.coerceIn(1, 168)
        viewModelScope.launch {
            repo.settingsRepo.update {
                it.copy(
                    autoUpdateSubscriptionsEnabled = enabled,
                    subscriptionUpdateIntervalHours = safeHours
                )
            }
            overlay.value = overlay.value.copy(
                snackbarMessage = if (enabled) {
                    "Автообновление подписок включено (каждые $safeHours ч)"
                } else {
                    "Автообновление подписок выключено"
                }
            )
            if (enabled) {
                val prevRaw = repo.getActiveServerOnce()?.rawJson
                val res = repo.autoUpdateDueSubscriptionsIfNeeded()
                if (res != null && res.updatedSubs > 0) {
                    val updatedRaw = repo.getActiveServerOnce()?.rawJson
                    if (uiState.value.runtime.isVpnRunning && updatedRaw != null && updatedRaw != prevRaw) {
                        com.example.service.V2FailoverVpnService.reload(getApplication())
                    }
                    overlay.value = overlay.value.copy(
                        snackbarMessage = "Подписки автообновлены: ${res.totalServers} серв. (+${res.addedCount}, −${res.removedCount})"
                    )
                }
            }
        }
    }

    fun updateSubscription(sub: SubscriptionEntity, name: String, url: String?) {
        viewModelScope.launch {
            val ok = repo.updateSubscription(sub.id, name, url)
            overlay.value = overlay.value.copy(
                snackbarMessage = if (ok) {
                    "Подписка обновлена: ${name.trim()}"
                } else {
                    "Проверьте название и URL (http:// или https://)"
                }
            )
        }
    }

    fun deleteSubscription(context: Context, sub: SubscriptionEntity) {
        viewModelScope.launch {
            val wasVpn = uiState.value.runtime.isVpnRunning
            val prevActiveId = uiState.value.activeServer?.id
            repo.deleteSubscription(sub.id)
            overlay.value = overlay.value.copy(snackbarMessage = "Подписка удалена: ${sub.name}")
            if (wasVpn) {
                val nextActive = repo.getActiveServerOnce()
                if (nextActive == null) {
                    com.example.service.V2FailoverVpnService.stop(context)
                } else if (nextActive.id != prevActiveId) {
                    com.example.service.V2FailoverVpnService.reload(context)
                }
            }
        }
    }

    fun refreshExitInfo() {
        viewModelScope.launch {
            repo.refreshExitInfo()
        }
    }

    fun toggleFavorite(server: CustomServerEntity) {
        viewModelScope.launch {
            repo.toggleFavorite(server.id, !server.isFavorite)
        }
    }

    fun toggleArchivePinned(server: CustomServerEntity) {
        viewModelScope.launch {
            repo.toggleArchivePinned(server.id, !server.isPinnedInArchive)
        }
    }

    fun clearUnpinnedArchive() {
        viewModelScope.launch {
            repo.clearUnpinnedArchive()
            overlay.value = overlay.value.copy(snackbarMessage = "Незакреплённые серверы удалены из архива")
        }
    }

    fun importFromUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            overlay.value = overlay.value.copy(isImporting = true)
            val content = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                } catch (_: Exception) {
                    null
                }
            }
            if (content.isNullOrBlank()) {
                overlay.value = overlay.value.copy(
                    isImporting = false,
                    snackbarMessage = "Не удалось прочитать выбранный файл"
                )
                return@launch
            }
            val result = repo.importFromRawText(content, "Импорт из файла")
            handleImportResult(result)
        }
    }

    fun loadUserSample() {
        viewModelScope.launch {
            overlay.value = overlay.value.copy(isImporting = true)
            val result = repo.loadUserSampleConfig()
            handleImportResult(result)
        }
    }

    private fun handleImportResult(result: ImportResult) {
        val msg = when (result) {
            is ImportResult.Success -> if (result.updatedExisting) {
                val archiveNote = buildString {
                    if (result.archivedCount > 0) append(", в архив: ${result.archivedCount}")
                    if (result.restoredFromArchiveCount > 0) append(", возвращено: ${result.restoredFromArchiveCount}")
                }
                "Подписка обновлена: ${result.totalInSubscription} серверов (+${result.addedCount}, −${result.removedCount}$archiveNote) (${result.subscriptionName})"
            } else {
                "Добавлено серверов: ${result.addedCount} (${result.subscriptionName})"
            }
            is ImportResult.Error -> result.message
        }
        overlay.value = overlay.value.copy(isImporting = false, snackbarMessage = msg)
    }

    fun setActiveServer(server: CustomServerEntity, context: Context? = null) {
        viewModelScope.launch {
            val wasVpn = uiState.value.runtime.isVpnRunning
            repo.setActiveServer(server)
            overlay.value = overlay.value.copy(snackbarMessage = "Активный сервер: ${server.remarks}")
            if (wasVpn && context != null) {
                com.example.service.V2FailoverVpnService.reload(context)
            }
        }
    }

    fun unbanServer(server: CustomServerEntity) {
        viewModelScope.launch {
            repo.unbanServer(server.id)
            overlay.value = overlay.value.copy(snackbarMessage = "Пауза снята: ${server.remarks}")
        }
    }

    fun deleteServer(server: CustomServerEntity) {
        viewModelScope.launch {
            repo.deleteServer(server)
            overlay.value = overlay.value.copy(snackbarMessage = "Удалён: ${server.remarks}")
        }
    }

    fun openPatchInspector(server: CustomServerEntity) {
        viewModelScope.launch {
            try {
                val report = repo.inspectPatch(server)
                overlay.value = overlay.value.copy(
                    patchReport = report,
                    patchTargetRemarks = server.remarks
                )
            } catch (e: Exception) {
                overlay.value = overlay.value.copy(
                    snackbarMessage = "Ошибка патча JSON: ${e.message ?: e.javaClass.simpleName}"
                )
            }
        }
    }

    fun dismissPatchInspector() {
        overlay.value = overlay.value.copy(patchReport = null, patchTargetRemarks = null)
    }

    fun clearLogs() {
        viewModelScope.launch {
            repo.clearLogs()
            overlay.value = overlay.value.copy(snackbarMessage = "Журнал очищен")
        }
    }

    fun exportBackupToUri(context: Context, uri: Uri) {
        if (overlay.value.isBackupBusy) return
        viewModelScope.launch {
            overlay.value = overlay.value.copy(isBackupBusy = true)
            val result = runCatching {
                val json = repo.exportBackupJson(
                    appVersionName = BuildConfig.VERSION_NAME,
                    appVersionCode = BuildConfig.VERSION_CODE
                )
                withContext(Dispatchers.IO) {
                    val out = context.contentResolver.openOutputStream(uri, "wt")
                        ?: error("Не удалось открыть файл для записи")
                    out.bufferedWriter(Charsets.UTF_8).use { writer ->
                        writer.write(json)
                    }
                }
            }
            val msg = if (result.isSuccess) {
                val subsCount = uiState.value.subscriptions.size
                val serversCount = uiState.value.servers.size
                "Резервная копия сохранена (подписок: $subsCount, серверов: $serversCount)"
            } else {
                "Ошибка экспорта: ${result.exceptionOrNull()?.message ?: "не удалось записать файл"}"
            }
            overlay.value = overlay.value.copy(isBackupBusy = false, snackbarMessage = msg)
        }
    }

    fun loadBackupFromUri(context: Context, uri: Uri) {
        if (overlay.value.isBackupBusy) return
        viewModelScope.launch {
            overlay.value = overlay.value.copy(isBackupBusy = true)
            val raw = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }.getOrNull()
            }
            if (raw.isNullOrBlank()) {
                overlay.value = overlay.value.copy(
                    isBackupBusy = false,
                    snackbarMessage = "Не удалось прочитать файл резервной копии"
                )
                return@launch
            }
            when (val parsed = BackupManager.parseFromJson(raw)) {
                is BackupParseResult.Success -> {
                    overlay.value = overlay.value.copy(
                        isBackupBusy = false,
                        pendingBackup = parsed.backup
                    )
                }
                is BackupParseResult.Error -> {
                    overlay.value = overlay.value.copy(
                        isBackupBusy = false,
                        snackbarMessage = parsed.message
                    )
                }
            }
        }
    }

    fun dismissPendingBackup() {
        overlay.value = overlay.value.copy(pendingBackup = null)
    }

    fun confirmRestoreBackup(
        context: Context,
        mode: BackupRestoreMode,
        applySettings: Boolean
    ) {
        val backup = overlay.value.pendingBackup ?: return
        if (overlay.value.isBackupBusy) return
        viewModelScope.launch {
            val wasVpn = uiState.value.runtime.isVpnRunning
            val prevActiveRaw = uiState.value.activeServer?.rawJson
            overlay.value = overlay.value.copy(isBackupBusy = true, pendingBackup = null)
            val res = runCatching {
                repo.restoreBackup(backup = backup, mode = mode, applySettings = applySettings)
            }
            if (res.isSuccess) {
                val r = res.getOrThrow()
                val msg = buildString {
                    append(if (r.mode == BackupRestoreMode.REPLACE) "Восстановлено" else "Объединено")
                    append(": подписок ${r.subscriptionsAdded}, серверов ${r.serversAdded}")
                    if (r.serversSkippedDuplicates > 0) append(" (дублей: ${r.serversSkippedDuplicates})")
                    if (r.settingsApplied) append(", настройки применены")
                }
                overlay.value = overlay.value.copy(isBackupBusy = false, snackbarMessage = msg)
                if (wasVpn) {
                    val nextActive = repo.getActiveServerOnce()
                    if (nextActive == null) {
                        com.example.service.V2FailoverVpnService.stop(context)
                    } else if (nextActive.rawJson != prevActiveRaw || r.settingsApplied) {
                        com.example.service.V2FailoverVpnService.reload(context)
                    }
                }
            } else {
                overlay.value = overlay.value.copy(
                    isBackupBusy = false,
                    snackbarMessage = "Ошибка восстановления: ${res.exceptionOrNull()?.message ?: "сбой записи"}"
                )
            }
        }
    }

    fun checkForAppUpdate(customRepoUrlOverride: String? = null) {
        if (overlay.value.updateState is AppUpdateState.Checking) return
        val repoUrl = customRepoUrlOverride ?: uiState.value.settings.githubRepoUrl
        val repoRef = AppUpdateChecker.parseGitHubRepo(repoUrl, BuildConfig.GITHUB_RELEASES_URL)
        if (repoRef == null) {
            overlay.value = overlay.value.copy(
                updateState = AppUpdateState.Error(
                    "Укажите корректную ссылку на репозиторий GitHub (например, https://github.com/user/repo)"
                )
            )
            return
        }
        viewModelScope.launch {
            overlay.value = overlay.value.copy(updateState = AppUpdateState.Checking)
            val result = AppUpdateChecker.checkLatestRelease(
                repoRef = repoRef,
                currentVersion = BuildConfig.VERSION_NAME
            )
            val msg = when (result) {
                is AppUpdateState.UpdateAvailable -> "Доступна новая версия: ${result.release.tagName}"
                is AppUpdateState.UpToDate -> "Установлена последняя версия (${result.currentVersion})"
                is AppUpdateState.Error -> result.message
                else -> null
            }
            overlay.value = overlay.value.copy(
                updateState = result,
                snackbarMessage = msg
            )
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            repo.settingsRepo.update(transform)
            repo.refreshNetworkHealth()
        }
    }

    fun showMessage(message: String) {
        overlay.value = overlay.value.copy(snackbarMessage = message)
    }

    fun consumeSnackbar() {
        overlay.value = overlay.value.copy(snackbarMessage = null)
    }
}
