package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import android.content.Intent
import android.net.Uri
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext
import com.example.BuildConfig
import com.example.R
import com.example.core.AppBackupData
import com.example.core.AppUpdateChecker
import com.example.core.AppUpdateState
import com.example.core.BackupManager
import com.example.core.BackupRestoreMode
import com.example.data.prefs.AppSettings
import com.example.data.prefs.ArchiveProbeMode
import com.example.data.prefs.SplitTunnelMode
import com.example.ui.components.formatTimeShort
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun resolveGitHubReleasesUrl(customRepoUrl: String, buildConfigUrl: String): String? {
    val trimmedCustom = customRepoUrl.trim().trimEnd('/')
    if (trimmedCustom.isNotEmpty()) {
        if (trimmedCustom.any { it.isWhitespace() }) return null
        val explicitScheme = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):").find(trimmedCustom)?.groupValues?.getOrNull(1)?.lowercase()
        val withScheme = when {
            explicitScheme == "http" || explicitScheme == "https" -> trimmedCustom
            explicitScheme != null -> return null
            else -> "https://$trimmedCustom"
        }
        val uri = runCatching { Uri.parse(withScheme) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "https" && scheme != "http") return null
        val host = uri.host?.lowercase() ?: return null
        if (!host.contains('.')) return null
        return if (host.endsWith("github.com") && !withScheme.contains("/releases", ignoreCase = true)) {
            "$withScheme/releases"
        } else {
            withScheme
        }
    }
    val trimmedBuild = buildConfigUrl.trim()
    return trimmedBuild.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onOpenSplitTunnel: () -> Unit,
    onSave: ((AppSettings) -> AppSettings) -> Unit,
    onShowMessage: (String) -> Unit,
    standbyActiveCount: Int = 0,
    standbyLastCheckedMs: Long? = null,
    archiveActiveSlotsCount: Int = 0,
    archiveLastCheckedMs: Long? = null,
    subscriptionsCount: Int = 0,
    serversCount: Int = 0,
    archivedCount: Int = 0,
    isBackupBusy: Boolean = false,
    pendingBackup: AppBackupData? = null,
    onExportBackup: (Uri) -> Unit = {},
    onLoadBackup: (Uri) -> Unit = {},
    onConfirmRestoreBackup: (BackupRestoreMode, Boolean) -> Unit = { _, _ -> },
    onDismissPendingBackup: () -> Unit = {},
    updateState: AppUpdateState = AppUpdateState.Idle,
    onCheckForUpdate: (String?) -> Unit = {},
    onUpdateSubscriptionAutoUpdate: ((Boolean, Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var useSocks by remember(settings.useSocksProxy) { mutableStateOf(settings.useSocksProxy) }
    var autoPort by remember(settings.autoDetectPortFromConfig) { mutableStateOf(settings.autoDetectPortFromConfig) }
    var socksHost by remember(settings.socksHost) { mutableStateOf(settings.socksHost) }
    var socksPort by remember(settings.socksPort) { mutableStateOf(settings.socksPort.toString()) }

    var ytVideoId by remember(settings.ytVideoId) { mutableStateOf(settings.ytVideoId) }
    var ytClient by remember(settings.ytClientName) { mutableStateOf(settings.ytClientName) }
    var ytVersion by remember(settings.ytClientVersion) { mutableStateOf(settings.ytClientVersion) }
    var ytApiKey by remember(settings.ytApiKey) { mutableStateOf(settings.ytApiKey) }
    var ytMinKb by remember(settings.ytMinBytes) { mutableStateOf((settings.ytMinBytes / 1024).toString()) }

    var tgDcs by remember(settings.tgDcEndpointsRaw) { mutableStateOf(settings.tgDcEndpointsRaw) }

    var checkInterval by remember(settings.checkIntervalSec) { mutableStateOf(settings.checkIntervalSec.toString()) }
    var standbyEnabled by remember(settings.standbyProbeEnabled) { mutableStateOf(settings.standbyProbeEnabled) }
    var standbyInterval by remember(settings.standbyProbeIntervalSec) { mutableStateOf(settings.standbyProbeIntervalSec.toString()) }
    var retryDelay by remember(settings.retryDelaySec) { mutableStateOf(settings.retryDelaySec.toString()) }
    var failThreshold by remember(settings.failThreshold) { mutableStateOf(settings.failThreshold.toString()) }
    var autoSwitchEnabled by remember(settings.autoSwitchEnabled) { mutableStateOf(settings.autoSwitchEnabled) }
    var cooldown by remember(settings.switchCooldownSec) { mutableStateOf(settings.switchCooldownSec.toString()) }
    var banTtl by remember(settings.banTtlMinutes) { mutableStateOf(settings.banTtlMinutes.toString()) }
    var maxParallel by remember(settings.maxParallelProbes) { mutableStateOf(settings.maxParallelProbes.toString()) }
    var slimRu by remember(settings.slimRuLists) { mutableStateOf(settings.slimRuLists) }
    var requireGemini by remember(settings.requireGemini) { mutableStateOf(settings.requireGemini) }

    var archiveDeleteDays by remember(settings.archiveDeleteAfterDays) { mutableStateOf(settings.archiveDeleteAfterDays.toString()) }
    var archiveDeleteFails by remember(settings.archiveDeleteAfterFails) { mutableStateOf(settings.archiveDeleteAfterFails.toString()) }
    var archiveProbeMode by remember(settings.archiveProbeMode) { mutableStateOf(settings.archiveProbeMode) }
    var archiveIntervalHours by remember(settings.archiveProbeIntervalHours) { mutableStateOf(settings.archiveProbeIntervalHours.toString()) }
    var autoUpdateSubs by remember(settings.autoUpdateSubscriptionsEnabled) { mutableStateOf(settings.autoUpdateSubscriptionsEnabled) }
    var subUpdateIntervalHours by remember(settings.subscriptionUpdateIntervalHours) { mutableStateOf(settings.subscriptionUpdateIntervalHours) }
    var githubRepoUrl by remember(settings.githubRepoUrl) { mutableStateOf(settings.githubRepoUrl) }
    var showGithubEditor by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val releasesUrl = remember(settings.githubRepoUrl) {
        resolveGitHubReleasesUrl(settings.githubRepoUrl, BuildConfig.GITHUB_RELEASES_URL)
    }
    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) onExportBackup(uri)
    }
    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) onLoadBackup(uri)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Автономный VPN-клиент на встроенном ядре Xray-core",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Per-app split tunneling section
        item {
            val modeSummary = when (settings.splitTunnelMode) {
                SplitTunnelMode.ALL -> "Все приложения работают через VPN (кроме V2Failover)."
                SplitTunnelMode.BYPASS_SELECTED -> "Напрямую без VPN: ${settings.splitTunnelPackages.size} прилож. (остальные — через VPN)."
                SplitTunnelMode.VPN_ONLY_SELECTED -> "Через VPN только: ${settings.splitTunnelPackages.size} прилож. (остальные — напрямую)."
            }
            SettingsCard(title = "Приложения: VPN / напрямую") {
                Text(
                    text = modeSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FilledTonalButton(
                    onClick = onOpenSplitTunnel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("open_split_tunnel_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Apps,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Выбрать приложения")
                }
            }
        }

        // Active server check & non-disruptive top-3 standby check
        item {
            SettingsCard(title = "Автопроверка и резерв") {
                OutlinedTextField(
                    value = checkInterval,
                    onValueChange = { checkInterval = it.filter(Char::isDigit) },
                    label = { Text("Интервал проверки текущего сервера (сек)") },
                    supportingText = { Text("Диапазон: 15–300 сек (по умолчанию 45)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_check_interval_input")
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                SwitchRow(
                    title = "Фоновая проверка топ-3 резервных серверов",
                    subtitle = "Проверяет приоритетный резерв через изолированные порты внутри того же ядра Xray — без перезапуска и обрыва видео/трафика",
                    checked = standbyEnabled,
                    onCheckedChange = { standbyEnabled = it },
                    switchTestTag = "settings_standby_toggle"
                )

                OutlinedTextField(
                    value = standbyInterval,
                    onValueChange = { standbyInterval = it.filter(Char::isDigit) },
                    label = { Text("Интервал проверки резерва (сек)") },
                    supportingText = {
                        Text(
                            if (standbyEnabled) "Диапазон: 30–600 сек (по умолчанию 90)"
                            else "Фоновая проверка резерва отключена"
                        )
                    },
                    enabled = standbyEnabled,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_standby_interval_input")
                )

                if (standbyActiveCount > 0) {
                    val lastText = standbyLastCheckedMs?.let { " • посл. проверка: ${formatTimeShort(it)}" }.orEmpty()
                    Text(
                        text = "В активном туннеле готовы порты резерва: $standbyActiveCount$lastText",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Persistent Archive retention & background probing
        item {
            SettingsCard(title = "Архив пропавших серверов") {
                Text(
                    text = "Хорошо работающие (YT+TG) и избранные серверы после исчезновения из подписки переносятся во вкладку «Архив» без лимита по количеству и участвуют в автопереключении наравне со всеми.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = "Режим проверки архива",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = archiveProbeMode == ArchiveProbeMode.SOFT_BG,
                        onClick = { archiveProbeMode = ArchiveProbeMode.SOFT_BG },
                        label = { Text("Редкий фон") },
                        modifier = Modifier.testTag("settings_archive_mode_soft")
                    )
                    FilterChip(
                        selected = archiveProbeMode == ArchiveProbeMode.DAILY,
                        onClick = { archiveProbeMode = ArchiveProbeMode.DAILY },
                        label = { Text("Раз в сутки") },
                        modifier = Modifier.testTag("settings_archive_mode_daily")
                    )
                    FilterChip(
                        selected = archiveProbeMode == ArchiveProbeMode.MANUAL,
                        onClick = { archiveProbeMode = ArchiveProbeMode.MANUAL },
                        label = { Text("Только вручную") },
                        modifier = Modifier.testTag("settings_archive_mode_manual")
                    )
                }

                if (archiveProbeMode == ArchiveProbeMode.SOFT_BG) {
                    OutlinedTextField(
                        value = archiveIntervalHours,
                        onValueChange = { archiveIntervalHours = it.filter(Char::isDigit) },
                        label = { Text("Интервал фоновой проверки (часов)") },
                        supportingText = { Text("Диапазон: 1–24 ч (по умолчанию 6 ч, через изолированные порты без обрыва VPN)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_archive_interval_hours_input")
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = archiveDeleteDays,
                        onValueChange = { archiveDeleteDays = it.filter(Char::isDigit) },
                        label = { Text("Дней без ОК") },
                        supportingText = { Text("1–30 (умолч. 5)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_archive_days_input")
                    )
                    OutlinedTextField(
                        value = archiveDeleteFails,
                        onValueChange = { archiveDeleteFails = it.filter(Char::isDigit) },
                        label = { Text("Сбоев подряд") },
                        supportingText = { Text("2–10 (умолч. 4)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_archive_fails_input")
                    )
                }

                Text(
                    text = "Сервер удаляется из архива только при одновременном выполнении обоих условий (и никогда — если закреплён, активен или нет интернета).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (archiveActiveSlotsCount > 0 || archiveLastCheckedMs != null) {
                    val lastArch = archiveLastCheckedMs?.let { " • посл. проверка: ${formatTimeShort(it)}" }.orEmpty()
                    Text(
                        text = "Изолированных слотов архива в туннеле: $archiveActiveSlotsCount$lastArch",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Proxy section
        item {
            SettingsCard(title = stringResource(R.string.settings_section_proxy)) {
                SwitchRow(
                    title = "Проверять через локальный SOCKS5",
                    subtitle = "Выключите только для диагностики прямого соединения без VPN",
                    checked = useSocks,
                    onCheckedChange = { useSocks = it }
                )
                SwitchRow(
                    title = "Брать порт из активного Custom JSON",
                    subtitle = "Автоматически читает protocol=socks из секции inbounds",
                    checked = autoPort,
                    onCheckedChange = { autoPort = it }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = socksHost,
                        onValueChange = { socksHost = it },
                        label = { Text("Хост") },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f)
                    )
                    OutlinedTextField(
                        value = socksPort,
                        onValueChange = { socksPort = it.filter(Char::isDigit) },
                        label = { Text("Порт") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // YouTube section
        item {
            SettingsCard(title = stringResource(R.string.settings_section_youtube)) {
                OutlinedTextField(
                    value = ytVideoId,
                    onValueChange = { ytVideoId = it },
                    label = { Text("Video ID (InnerTube)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = ytClient,
                        onValueChange = { ytClient = it },
                        label = { Text("Клиент (AUTO)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = ytVersion,
                        onValueChange = { ytVersion = it },
                        label = { Text("Версия (авто)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    text = "Режим AUTO сам берёт свежую версию клиента со страницы YouTube и пробует WEB, ANDROID_VR и iOS — это устраняет ошибку HTTP 400.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = ytMinKb,
                        onValueChange = { ytMinKb = it.filter(Char::isDigit) },
                        label = { Text("Мин. поток (КБ)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = ytApiKey,
                        onValueChange = { ytApiKey = it },
                        label = { Text("API Key (опц.)") },
                        singleLine = true,
                        modifier = Modifier.weight(1.3f)
                    )
                }
            }
        }

        // Telegram section
        item {
            SettingsCard(title = stringResource(R.string.settings_section_telegram)) {
                OutlinedTextField(
                    value = tgDcs,
                    onValueChange = { tgDcs = it },
                    label = { Text("MTProto DC (host:port через запятую)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Failover & anti-flapping
        item {
            SettingsCard(title = stringResource(R.string.settings_section_failover)) {
                SwitchRow(
                    title = "Автопереключение серверов",
                    subtitle = "Выключите, чтобы зафиксировать текущий сервер (удобно для Torrent, белых списков и т. п.). Переключатель также есть на главном экране.",
                    checked = autoSwitchEnabled,
                    onCheckedChange = { autoSwitchEnabled = it },
                    switchTestTag = "settings_autoswitch_toggle"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow(
                    title = "Облегчать RU-списки в тестовом JSON",
                    subtitle = "Вырезает 77.88.8.8 и pro1-ru-direct-v1 только в копии для пробы",
                    checked = slimRu,
                    onCheckedChange = { slimRu = it }
                )
                SwitchRow(
                    title = "Требовать доступность Gemini при автопереключении",
                    subtitle = "Когда включено, автопереключение ищет серверы с YouTube, Telegram и Gemini без геоблока",
                    checked = requireGemini,
                    onCheckedChange = { requireGemini = it }
                )
                OutlinedTextField(
                    value = retryDelay,
                    onValueChange = { retryDelay = it.filter(Char::isDigit) },
                    label = { Text("Повтор при сбое (сек)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = failThreshold,
                        onValueChange = { failThreshold = it.filter(Char::isDigit) },
                        label = { Text("Порог сбоев") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cooldown,
                        onValueChange = { cooldown = it.filter(Char::isDigit) },
                        label = { Text("Cooldown (сек)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = banTtl,
                        onValueChange = { banTtl = it.filter(Char::isDigit) },
                        label = { Text("Пауза узла (мин)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxParallel,
                        onValueChange = { maxParallel = it.filter(Char::isDigit) },
                        label = { Text("Параллельн. (1-3)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item {
            Button(
                onClick = {
                    onSave { current ->
                        current.copy(
                            useSocksProxy = useSocks,
                            autoDetectPortFromConfig = autoPort,
                            socksHost = socksHost,
                            socksPort = socksPort.toIntOrNull() ?: current.socksPort,
                            ytVideoId = ytVideoId,
                            ytClientName = ytClient,
                            ytClientVersion = ytVersion,
                            ytApiKey = ytApiKey,
                            ytMinBytes = ((ytMinKb.toIntOrNull() ?: 64) * 1024),
                            tgDcEndpointsRaw = tgDcs,
                            checkIntervalSec = checkInterval.toIntOrNull() ?: current.checkIntervalSec,
                            standbyProbeEnabled = standbyEnabled,
                            standbyProbeIntervalSec = standbyInterval.toIntOrNull() ?: current.standbyProbeIntervalSec,
                            retryDelaySec = retryDelay.toIntOrNull() ?: current.retryDelaySec,
                            failThreshold = failThreshold.toIntOrNull() ?: current.failThreshold,
                            autoSwitchEnabled = autoSwitchEnabled,
                            switchCooldownSec = cooldown.toIntOrNull() ?: current.switchCooldownSec,
                            banTtlMinutes = banTtl.toIntOrNull() ?: current.banTtlMinutes,
                            maxParallelProbes = maxParallel.toIntOrNull() ?: current.maxParallelProbes,
                            slimRuLists = slimRu,
                            requireGemini = requireGemini,
                            archiveDeleteAfterDays = archiveDeleteDays.toIntOrNull() ?: current.archiveDeleteAfterDays,
                            archiveDeleteAfterFails = archiveDeleteFails.toIntOrNull() ?: current.archiveDeleteAfterFails,
                            archiveProbeMode = archiveProbeMode,
                            archiveProbeIntervalHours = archiveIntervalHours.toIntOrNull() ?: current.archiveProbeIntervalHours,
                            autoUpdateSubscriptionsEnabled = autoUpdateSubs,
                            subscriptionUpdateIntervalHours = subUpdateIntervalHours,
                            githubRepoUrl = githubRepoUrl
                        )
                    }
                    onShowMessage("Настройки сохранены")
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("save_settings_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(stringResource(R.string.action_save))
            }
        }

        // Subscription auto-update settings (placed below Save to keep top cards visible for quick access & tests)
        item {
            SettingsCard(title = "Подписки") {
                SwitchRow(
                    title = "Автообновление подписок",
                    subtitle = if (autoUpdateSubs) {
                        "Автоматически обновлять URL-подписки каждые $subUpdateIntervalHours ч при запуске и в фоне."
                    } else {
                        "URL-подписки обновляются только вручную."
                    },
                    checked = autoUpdateSubs,
                    onCheckedChange = { enabled ->
                        autoUpdateSubs = enabled
                        if (onUpdateSubscriptionAutoUpdate != null) {
                            onUpdateSubscriptionAutoUpdate(enabled, subUpdateIntervalHours)
                        } else {
                            onSave { current ->
                                current.copy(
                                    autoUpdateSubscriptionsEnabled = enabled,
                                    subscriptionUpdateIntervalHours = subUpdateIntervalHours
                                )
                            }
                        }
                    },
                    switchTestTag = "settings_sub_auto_update_toggle"
                )
                if (autoUpdateSubs) {
                    Text(
                        text = "Интервал автообновления",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(6, 12, 24, 48).forEach { hrs ->
                            FilterChip(
                                selected = subUpdateIntervalHours == hrs,
                                onClick = {
                                    subUpdateIntervalHours = hrs
                                    if (onUpdateSubscriptionAutoUpdate != null) {
                                        onUpdateSubscriptionAutoUpdate(true, hrs)
                                    } else {
                                        onSave { current ->
                                            current.copy(
                                                autoUpdateSubscriptionsEnabled = true,
                                                subscriptionUpdateIntervalHours = hrs
                                            )
                                        }
                                    }
                                },
                                label = { Text("${hrs}ч") },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("settings_sub_auto_update_${hrs}h")
                            )
                        }
                    }
                }
            }
        }

        // Full Backup Export / Import for device migration
        item {
            SettingsCard(title = "Перенос и резервная копия") {
                val archivePart = if (archivedCount > 0) " (в архиве: $archivedCount)" else ""
                Text(
                    text = "Сохраняет все настройки, подписки, серверы, избранное, архив и список приложений для Split Tunnel в один JSON-файл для переноса на другое устройство.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Сейчас в приложении: подписок $subscriptionsCount • серверов $serversCount$archivePart",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = { exportBackupLauncher.launch(BackupManager.suggestedFileName()) },
                        enabled = !isBackupBusy,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("settings_export_backup_button"),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        if (isBackupBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.FileUpload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Экспорт", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        },
                        enabled = !isBackupBusy,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("settings_import_backup_button"),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FileDownload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Импорт", maxLines = 1)
                    }
                }
            }
        }

        item {
            SettingsCard(title = "Версия и обновления") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "V2Failover ${BuildConfig.VERSION_NAME} (сборка ${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("settings_app_version")
                        )
                        Text(
                            text = releasesUrl ?: "Укажите ссылку на репозиторий GitHub, чтобы проверять новые версии.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { showGithubEditor = !showGithubEditor },
                        modifier = Modifier.testTag("settings_github_edit_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = "Изменить ссылку GitHub"
                        )
                    }
                }

                when (updateState) {
                    is AppUpdateState.UpdateAvailable -> {
                        val rel = updateState.release
                        val sizeText = AppUpdateChecker.formatBytesMb(rel.apkSizeBytes)
                        val downloadTarget = rel.apkDownloadUrl ?: rel.releaseUrl
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_update_available_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.SystemUpdate,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = buildString {
                                            append("Доступна новая версия: ${rel.tagName}")
                                            if (sizeText != null) append(" ($sizeText)")
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                if (rel.notes.isNotBlank()) {
                                    Text(
                                        text = rel.notes.take(400) + if (rel.notes.length > 400) "…" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Button(
                                    onClick = {
                                        runCatching {
                                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(downloadTarget)).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                            context.startActivity(intent)
                                        }.onFailure {
                                            onShowMessage("Не удалось открыть ссылку загрузки")
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("settings_download_update_button"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.FileDownload,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(if (rel.apkDownloadUrl != null) "Скачать APK (${rel.tagName})" else "Открыть обновление")
                                }
                            }
                        }
                    }
                    is AppUpdateState.UpToDate -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.testTag("settings_update_uptodate_row")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Установлена последняя версия (${updateState.currentVersion})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    is AppUpdateState.Error -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.testTag("settings_update_error_row")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = updateState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    else -> Unit
                }

                val isCheckingUpdate = updateState is AppUpdateState.Checking
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = { onCheckForUpdate(githubRepoUrl.trim().takeIf { it.isNotEmpty() }) },
                        enabled = !isCheckingUpdate,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("settings_check_update_button"),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        if (isCheckingUpdate) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isCheckingUpdate) "Проверка…" else "Проверить", maxLines = 1)
                    }

                    if (releasesUrl != null) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(releasesUrl)).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                }.onFailure {
                                    onShowMessage("Не удалось открыть ссылку")
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("settings_github_release_link"),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Все релизы", maxLines = 1)
                        }
                    }
                }

                if (showGithubEditor || releasesUrl == null) {
                    OutlinedTextField(
                        value = githubRepoUrl,
                        onValueChange = { githubRepoUrl = it },
                        label = { Text("URL репозитория GitHub") },
                        placeholder = { Text("https://github.com/user/repo") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_github_url_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = {
                                onSave { current -> current.copy(githubRepoUrl = githubRepoUrl.trim()) }
                                showGithubEditor = false
                                onShowMessage("Ссылка GitHub сохранена")
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("settings_github_save_button")
                        ) {
                            Text("Сохранить ссылку")
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }

    if (pendingBackup != null) {
        BackupRestoreDialog(
            backup = pendingBackup,
            onConfirm = onConfirmRestoreBackup,
            onDismiss = onDismissPendingBackup
        )
    }
}

@Composable
private fun BackupRestoreDialog(
    backup: AppBackupData,
    onConfirm: (BackupRestoreMode, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var mode by remember(backup) { mutableStateOf(BackupRestoreMode.REPLACE) }
    var applySettings by remember(backup) { mutableStateOf(backup.settings != null) }
    val dateFormatted = remember(backup.exportedAtMs) {
        SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(backup.exportedAtMs))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Восстановление резервной копии") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = buildString {
                        append("Дата: $dateFormatted")
                        if (!backup.appVersionName.isNullOrBlank()) {
                            append(" • v${backup.appVersionName}")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Подписок: ${backup.subscriptions.size}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Серверов: ${backup.activeSubscriptionsServersCount} • В архиве: ${backup.archivedCount} • Избранных: ${backup.favoritesCount}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (backup.settings != null) "Настройки приложения: включены" else "Настройки приложения: отсутствуют",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Text(
                    text = "Режим восстановления",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                BackupModeOptionRow(
                    title = "Заменить все данные",
                    subtitle = "Для полного переноса на новое устройство",
                    selected = mode == BackupRestoreMode.REPLACE,
                    onClick = { mode = BackupRestoreMode.REPLACE },
                    testTag = "backup_mode_replace"
                )
                BackupModeOptionRow(
                    title = "Объединить с текущими",
                    subtitle = "Добавит недостающие подписки и серверы без дублей",
                    selected = mode == BackupRestoreMode.MERGE,
                    onClick = { mode = BackupRestoreMode.MERGE },
                    testTag = "backup_mode_merge"
                )

                if (mode == BackupRestoreMode.MERGE && backup.settings != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Применить настройки из файла",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        Switch(
                            checked = applySettings,
                            onCheckedChange = { applySettings = it },
                            modifier = Modifier.testTag("backup_apply_settings_switch")
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val effectiveApplySettings = (mode == BackupRestoreMode.REPLACE || applySettings) && backup.settings != null
                    onConfirm(mode, effectiveApplySettings)
                },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("backup_restore_confirm_button")
            ) {
                Text("Восстановить")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("backup_restore_cancel_button")
            ) {
                Text("Отмена")
            }
        }
    )
}

@Composable
private fun BackupModeOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(testTag)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchTestTag: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier
        )
    }
}
