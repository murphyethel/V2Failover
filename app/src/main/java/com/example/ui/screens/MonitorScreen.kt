package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.CountryExtractor
import com.example.core.GeminiProbeResult
import com.example.core.TelegramProbeResult
import com.example.core.YouTubeProbeResult
import com.example.data.db.CustomServerEntity
import com.example.ui.MainUiState
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.HeroMeshCard
import com.example.ui.components.ServerTechBadgesRow
import com.example.ui.components.ServerTechGlossary
import com.example.ui.components.StatusPill
import com.example.ui.components.StatusTone
import com.example.ui.components.TechBadge
import com.example.ui.components.TechExplanation
import com.example.ui.components.TechInfoDialog
import com.example.ui.components.formatRemainingMinutes
import com.example.ui.components.formatTimeShort
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MonitorScreen(
    state: MainUiState,
    onCheckNow: () -> Unit,
    onScanAll: () -> Unit,
    onScanGeminiAll: () -> Unit,
    onStopScan: () -> Unit,
    onSelectBestGemini: () -> Unit,
    onToggleRequireGemini: (Boolean) -> Unit,
    onToggleAutoSwitch: (Boolean) -> Unit = {},
    onToggleVpn: () -> Unit,
    onToggleService: () -> Unit,
    onLoadSample: () -> Unit,
    onOpenServers: () -> Unit,
    onOpenSplitTunnel: () -> Unit,
    onSelectServer: (CustomServerEntity) -> Unit,
    onInspectPatch: (CustomServerEntity) -> Unit,
    onToggleFavorite: (CustomServerEntity) -> Unit = {},
    onRefreshExitInfo: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val runtime = state.runtime
    val active = state.activeServer
    val probeResult = runtime.lastProbeResult
    var selectedTechInfo by remember { mutableStateOf<TechExplanation?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero Monitor Banner
        item {
            HeroMeshCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        label = when {
                            runtime.isVpnRunning -> "VPN ПОДКЛЮЧЁН"
                            runtime.isBatchScanning -> "СКАН ${runtime.batchCheckedCount}/${runtime.batchTotalCount}"
                            runtime.isServiceRunning -> "МОНИТОР АКТИВЕН"
                            else -> "XRAY ${runtime.xrayVersion.take(8)}"
                        },
                        tone = when {
                            runtime.isVpnRunning -> StatusTone.OK
                            runtime.isBatchScanning -> StatusTone.INFO
                            runtime.isServiceRunning -> StatusTone.OK
                            else -> StatusTone.NEUTRAL
                        }
                    )
                    val proxyTone = when {
                        !state.settings.useSocksProxy -> StatusTone.INFO
                        runtime.proxyPortReachable == true -> StatusTone.OK
                        runtime.proxyPortReachable == false -> StatusTone.WARN
                        else -> StatusTone.NEUTRAL
                    }
                    val proxyLabel = when {
                        !state.settings.useSocksProxy -> stringResource(R.string.monitor_probe_mode_direct)
                        runtime.proxyPortReachable == true -> "SOCKS5 OK"
                        runtime.proxyPortReachable == false -> "Порт закрыт"
                        else -> "SOCKS5"
                    }
                    StatusPill(label = proxyLabel, tone = proxyTone)
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (active != null) {
                            active.remarks
                        } else {
                            stringResource(R.string.monitor_title)
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (active != null) {
                        IconButton(
                            onClick = { onToggleFavorite(active) },
                            modifier = Modifier.testTag("monitor_hero_favorite_button")
                        ) {
                            Icon(
                                imageVector = if (active.isFavorite) Icons.Rounded.Star else Icons.Outlined.StarBorder,
                                contentDescription = if (active.isFavorite) "Убрать из избранного" else "В избранное",
                                tint = if (active.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = runtime.statusHeadline,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(10.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    itemVerticalAlignment = Alignment.CenterVertically
                ) {
                    TechBadge(
                        text = runtime.effectiveProxyTarget,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    if (active != null) {
                        ServerTechBadgesRow(
                            protocol = active.protocol,
                            network = active.network,
                            security = active.security,
                            hasFragment = active.hasFragment,
                            onTechClick = { key ->
                                ServerTechGlossary.lookup(key)?.let { selectedTechInfo = it }
                            },
                            testTagPrefix = "monitor_tech"
                        )
                        if (!state.settings.autoSwitchEnabled) {
                            StatusPill(
                                label = "ЗАФИКСИРОВАН",
                                tone = StatusTone.WARN,
                                showDot = false,
                                modifier = Modifier.testTag("monitor_locked_badge")
                            )
                        }
                        adStatusPill(active.lastAdStatus, active.lastGoogleCountry)?.let { (label, tone) ->
                            StatusPill(
                                label = label,
                                tone = tone,
                                showDot = false
                            )
                        }
                    }
                }

                if (runtime.isVpnRunning) {
                    Spacer(modifier = Modifier.height(12.dp))
                    LiveVpnInfoStrip(
                        connectedAtMs = runtime.vpnConnectedAtMs,
                        exitIp = runtime.exitIp,
                        exitCountryCode = runtime.exitCountryCode,
                        isFetchingExitIp = runtime.isFetchingExitIp,
                        onRefreshExitInfo = onRefreshExitInfo,
                        onSwitchServer = onOpenServers
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Primary VPN + Scan All buttons powered by embedded libXray
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onToggleVpn,
                        enabled = !runtime.isBatchScanning && active != null,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("toggle_vpn_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (runtime.isVpnRunning) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            contentColor = if (runtime.isVpnRunning) {
                                MaterialTheme.colorScheme.onError
                            } else {
                                MaterialTheme.colorScheme.onPrimary
                            }
                        )
                    ) {
                        Icon(
                            imageVector = if (runtime.isVpnRunning) Icons.Outlined.Stop else Icons.Outlined.Shield,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (runtime.isVpnRunning) "Отключить" else "Подключить",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (runtime.isBatchScanning) {
                        Button(
                            onClick = onStopScan,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("stop_scan_button"),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Stop,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Стоп ${runtime.batchCheckedCount}/${runtime.batchTotalCount}",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1
                            )
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onScanAll,
                            enabled = !runtime.isProbing && state.servers.isNotEmpty(),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("scan_all_servers_button"),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Dns,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Проверить все",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = if (runtime.isProbing) onStopScan else onCheckNow,
                        enabled = !runtime.isBatchScanning,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag(if (runtime.isProbing) "stop_active_probe_button" else "check_now_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = if (runtime.isProbing) Icons.Outlined.Stop else Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (runtime.isProbing) "Стоп" else "Активный",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }

                    OutlinedButton(
                        onClick = onToggleService,
                        enabled = !runtime.isVpnRunning,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("toggle_monitor_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = if (runtime.isServiceRunning) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (runtime.isServiceRunning) "Стоп фон" else "Фон. контроль",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (runtime.isBatchScanning && runtime.batchTotalCount > 0) {
                    Spacer(modifier = Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = { runtime.batchCheckedCount.toFloat() / runtime.batchTotalCount.toFloat() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                AutoSwitchLockBar(
                    autoSwitchEnabled = state.settings.autoSwitchEnabled,
                    onToggle = onToggleAutoSwitch
                )

                Spacer(modifier = Modifier.height(6.dp))
                val splitLabel = when (state.settings.splitTunnelMode) {
                    com.example.data.prefs.SplitTunnelMode.ALL -> "Приложения: все через VPN"
                    com.example.data.prefs.SplitTunnelMode.BYPASS_SELECTED ->
                        "Напрямую без VPN: ${state.settings.splitTunnelPackages.size} прилож."
                    com.example.data.prefs.SplitTunnelMode.VPN_ONLY_SELECTED ->
                        "Через VPN только: ${state.settings.splitTunnelPackages.size} прилож."
                }
                TextButton(
                    onClick = onOpenSplitTunnel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("monitor_split_tunnel_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(splitLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // Dual real probe tiles: YouTube Video + Telegram API/DC
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                YouTubeProbeTile(
                    result = probeResult?.youtube,
                    isProbing = runtime.isProbing,
                    modifier = Modifier.weight(1f)
                )
                TelegramProbeTile(
                    result = probeResult?.telegram,
                    isProbing = runtime.isProbing,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Dedicated Gemini geo-availability card + optional mode toggle
        item {
            val geminiReadyCount = state.servers.count { it.lastGeminiOk == true }
            GeminiProbeCard(
                result = probeResult?.gemini,
                activeGeminiOk = active?.lastGeminiOk,
                activeGeminiDetail = active?.lastGeminiDetail,
                geminiReadyCount = geminiReadyCount,
                totalServers = state.servers.size,
                requireGemini = state.settings.requireGemini,
                isProbing = runtime.isProbing,
                isBatchScanning = runtime.isBatchScanning,
                hasServers = state.servers.isNotEmpty(),
                onToggleRequire = onToggleRequireGemini,
                onScanGemini = onScanGeminiAll,
                onStopScan = onStopScan,
                onSelectBestGemini = onSelectBestGemini
            )
        }

        // Telegram DC details strip if available
        if (probeResult != null) {
            item {
                AnimatedVisibility(visible = true, enter = fadeIn(), exit = fadeOut()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Телеметрия последней проверки",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${formatTimeShort(probeResult.timestampMs)} • ${probeResult.totalLatencyMs} мс",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                probeResult.telegram.dcResults.forEach { dc ->
                                    val dcColor = if (dc.reachable) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(dcColor.copy(alpha = 0.09f))
                                            .padding(10.dp)
                                    ) {
                                        Text(
                                            text = dc.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = dcColor
                                        )
                                        Text(
                                            text = if (dc.reachable) "${dc.latencyMs} мс" else (dc.error ?: "Fail"),
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Built-in Xray-core notice
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f))
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.monitor_core_notice_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.monitor_core_notice_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Empty state or active server inspection + failover queue
        if (active == null) {
            item {
                EmptyStatePanel(
                    icon = Icons.Outlined.Dns,
                    title = stringResource(R.string.monitor_no_active_server),
                    body = stringResource(R.string.monitor_no_active_hint)
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = onOpenServers,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("monitor_import_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Импортировать подписку / JSON")
                        }
                        OutlinedButton(
                            onClick = onLoadSample,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("monitor_load_sample_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(stringResource(R.string.action_load_sample))
                        }
                    }
                }
            }
        } else {
            // Active server quick patch card
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Активный узел",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                active.countryCode?.let { cc ->
                                    TechBadge(
                                        text = "${active.countryFlag.orEmpty()} $cc".trim(),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(
                                    onClick = { onToggleFavorite(active) },
                                    modifier = Modifier.testTag("monitor_active_favorite_button")
                                ) {
                                    Icon(
                                        imageVector = if (active.isFavorite) Icons.Rounded.Star else Icons.Outlined.StarBorder,
                                        contentDescription = if (active.isFavorite) "Убрать из избранного" else "В избранное",
                                        tint = if (active.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = active.remarks,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = buildString {
                                append("SOCKS ${active.socksHost}:${active.socksPort}")
                                active.routeGroup?.let { append(" • Вход: $it") }
                                if (active.ruDomainsCount > 0) append(" • RU-список: ${active.ruDomainsCount}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val activeAdPill = adStatusPill(active.lastAdStatus, active.lastGoogleCountry)
                        if (activeAdPill != null || active.isFavorite) {
                            FlowRow(
                                modifier = Modifier.padding(top = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (active.isFavorite) {
                                    StatusPill(
                                        label = "Избранное",
                                        tone = StatusTone.WARN,
                                        showDot = false
                                    )
                                }
                                activeAdPill?.let { (label, tone) ->
                                    StatusPill(
                                        label = label,
                                        tone = tone,
                                        showDot = false
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { onInspectPatch(active) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("active_inspect_patch_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Патч тестового JSON")
                            }
                            FilledTonalButton(
                                onClick = onOpenServers,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("active_manage_servers_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Все серверы (${state.servers.size})")
                            }
                        }
                    }
                }
            }

            // Failover Queue Section
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SwapHoriz,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.monitor_queue_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    TechBadge(
                        text = "${state.candidateQueue.totalEligible} в резерве",
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            val queue = state.candidateQueue
            if (queue.sameCountry.isEmpty() && queue.otherCountries.isEmpty() && queue.banned.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = stringResource(R.string.monitor_queue_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                if (queue.sameCountry.isNotEmpty()) {
                    item {
                        Text(
                            text = "1. ${stringResource(R.string.monitor_queue_same_country)} (${queue.activeCountryName})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                    items(queue.sameCountry, key = { "same_${it.id}" }) { candidate ->
                        CandidateQueueRow(
                            server = candidate,
                            tierLabel = "ПРИОРИТЕТ 1",
                            tierTone = StatusTone.OK,
                            onSelect = { onSelectServer(candidate) },
                            onToggleFavorite = { onToggleFavorite(candidate) },
                            onTechClick = { key -> ServerTechGlossary.lookup(key)?.let { selectedTechInfo = it } }
                        )
                    }
                }

                if (queue.otherCountries.isNotEmpty()) {
                    item {
                        Text(
                            text = "2. ${stringResource(R.string.monitor_queue_other_countries)}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                        )
                    }
                    items(queue.otherCountries, key = { "other_${it.id}" }) { candidate ->
                        CandidateQueueRow(
                            server = candidate,
                            tierLabel = "РЕЗЕРВ 2",
                            tierTone = StatusTone.INFO,
                            onSelect = { onSelectServer(candidate) },
                            onToggleFavorite = { onToggleFavorite(candidate) },
                            onTechClick = { key -> ServerTechGlossary.lookup(key)?.let { selectedTechInfo = it } }
                        )
                    }
                }

                if (queue.banned.isNotEmpty()) {
                    item {
                        Text(
                            text = "В паузе (временный бан после сбоя)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                        )
                    }
                    items(queue.banned, key = { "ban_${it.id}" }) { candidate ->
                        CandidateQueueRow(
                            server = candidate,
                            tierLabel = formatRemainingMinutes(candidate.bannedUntilMs),
                            tierTone = StatusTone.WARN,
                            onSelect = { onSelectServer(candidate) },
                            onToggleFavorite = { onToggleFavorite(candidate) },
                            onTechClick = { key -> ServerTechGlossary.lookup(key)?.let { selectedTechInfo = it } }
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }

    selectedTechInfo?.let { info ->
        TechInfoDialog(
            explanation = info,
            onDismiss = { selectedTechInfo = null }
        )
    }
}

@Composable
private fun YouTubeProbeTile(
    result: YouTubeProbeResult?,
    isProbing: Boolean,
    modifier: Modifier = Modifier
) {
    val tone = when {
        isProbing -> StatusTone.INFO
        result == null -> StatusTone.NEUTRAL
        result.ok -> StatusTone.OK
        else -> StatusTone.ERROR
    }
    ProbeTileCard(
        icon = Icons.Outlined.VideoLibrary,
        title = "YouTube видео",
        statusText = when {
            isProbing -> "Загрузка…"
            result == null -> "Не проверено"
            result.ok -> "Поток OK"
            else -> "Сбой"
        },
        metricText = when {
            result == null -> "InnerTube + 128 КБ"
            result.ok && result.downloadedBytes > 0 -> "${result.downloadedBytes / 1024} КБ • ${result.latencyMs} мс"
            result.ok -> result.detail
            else -> result.detail
        },
        tone = tone,
        modifier = modifier
    )
}

@Composable
private fun TelegramProbeTile(
    result: TelegramProbeResult?,
    isProbing: Boolean,
    modifier: Modifier = Modifier
) {
    val tone = when {
        isProbing -> StatusTone.INFO
        result == null -> StatusTone.NEUTRAL
        result.ok -> StatusTone.OK
        else -> StatusTone.ERROR
    }
    val okDcs = result?.dcResults?.count { it.reachable } ?: 0
    val totalDcs = result?.dcResults?.size ?: 0
    ProbeTileCard(
        icon = Icons.Outlined.Send,
        title = "Telegram",
        statusText = when {
            isProbing -> "Проверка…"
            result == null -> "Не проверено"
            result.ok -> "API + DC OK"
            else -> "Сбой"
        },
        metricText = when {
            result == null -> "api + DC2 / DC4"
            result.ok -> "DC $okDcs/$totalDcs • ${result.apiLatencyMs} мс"
            else -> result.detail
        },
        tone = tone,
        modifier = modifier
    )
}

@Composable
private fun GeminiProbeCard(
    result: GeminiProbeResult?,
    activeGeminiOk: Boolean?,
    activeGeminiDetail: String?,
    geminiReadyCount: Int,
    totalServers: Int,
    requireGemini: Boolean,
    isProbing: Boolean,
    isBatchScanning: Boolean,
    hasServers: Boolean,
    onToggleRequire: (Boolean) -> Unit,
    onScanGemini: () -> Unit,
    onStopScan: () -> Unit,
    onSelectBestGemini: () -> Unit
) {
    val isBusy = isBatchScanning || isProbing
    val effectiveOk = result?.ok ?: activeGeminiOk
    val effectiveDetail = result?.detail ?: activeGeminiDetail
    val tone = when {
        isProbing -> StatusTone.INFO
        effectiveOk == true -> StatusTone.OK
        result?.regionBlocked == true || effectiveOk == false -> StatusTone.WARN
        else -> StatusTone.NEUTRAL
    }
    val accent = when (tone) {
        StatusTone.OK -> MaterialTheme.colorScheme.primary
        StatusTone.ERROR -> MaterialTheme.colorScheme.error
        StatusTone.WARN -> MaterialTheme.colorScheme.tertiary
        StatusTone.INFO -> MaterialTheme.colorScheme.secondary
        StatusTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (requireGemini) 1.5.dp else 1.dp,
            color = when {
                requireGemini -> MaterialTheme.colorScheme.secondary
                tone == StatusTone.NEUTRAL -> MaterialTheme.colorScheme.outlineVariant
                else -> accent.copy(alpha = 0.35f)
            }
        )
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Gemini / Google AI Studio",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = when {
                                isProbing -> "Проверка региона Gemini и AI Studio…"
                                !effectiveDetail.isNullOrBlank() -> effectiveDetail
                                else -> "Не проверено • Gemini + AI Studio + API"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = accent,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                StatusPill(
                    label = when {
                        isProbing -> "ПРОВЕРКА"
                        effectiveOk == true -> "OK"
                        result?.regionBlocked == true -> "ГЕОБЛОК"
                        effectiveOk == false -> "НЕТ"
                        else -> "N/A"
                    },
                    tone = tone,
                    showDot = false
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "Требовать Gemini при автопереключении",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (totalServers > 0) {
                            "Серверов с Gemini: $geminiReadyCount из $totalServers"
                        } else {
                            "Включайте, когда нужен доступ к Gemini"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = requireGemini,
                    onCheckedChange = onToggleRequire,
                    modifier = Modifier.testTag("monitor_require_gemini_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = if (isBatchScanning) onStopScan else onScanGemini,
                    enabled = isBatchScanning || (hasServers && !isBusy),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag(if (isBatchScanning) "monitor_stop_gemini_button" else "monitor_scan_gemini_button"),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    if (isBatchScanning) {
                        Icon(
                            imageVector = Icons.Outlined.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Остановить", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else {
                        Text("Проверить Gemini", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                FilledTonalButton(
                    onClick = onSelectBestGemini,
                    enabled = hasServers && !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("monitor_select_gemini_button"),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Text(
                        text = if (geminiReadyCount > 0) "Выбрать Gemini ($geminiReadyCount)" else "Выбрать Gemini",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ProbeTileCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    statusText: String,
    metricText: String,
    tone: StatusTone,
    modifier: Modifier = Modifier
) {
    val accent = when (tone) {
        StatusTone.OK -> MaterialTheme.colorScheme.primary
        StatusTone.ERROR -> MaterialTheme.colorScheme.error
        StatusTone.WARN -> MaterialTheme.colorScheme.tertiary
        StatusTone.INFO -> MaterialTheme.colorScheme.secondary
        StatusTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (tone == StatusTone.NEUTRAL) {
                MaterialTheme.colorScheme.outlineVariant
            } else {
                accent.copy(alpha = 0.35f)
            }
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Icon(
                    imageVector = when (tone) {
                        StatusTone.OK -> Icons.Rounded.CheckCircle
                        StatusTone.ERROR -> Icons.Rounded.ErrorOutline
                        else -> Icons.Rounded.Schedule
                    },
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = statusText,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = metricText,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                color = accent,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CandidateQueueRow(
    server: CustomServerEntity,
    tierLabel: String,
    tierTone: StatusTone,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTechClick: (String) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onSelect),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!server.countryFlag.isNullOrBlank()) {
                            Text(text = server.countryFlag, style = MaterialTheme.typography.titleMedium)
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Public,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = server.remarks,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                when (server.lastGeminiOk) {
                                    true -> append("Gemini OK")
                                    false -> append("Gemini ✗")
                                    null -> append("Ожидает проверки")
                                }
                                server.lastTotalLatencyMs?.let { append(" • ${it} мс") }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.testTag("monitor_queue_favorite_${server.id}")
                ) {
                    Icon(
                        imageVector = if (server.isFavorite) Icons.Rounded.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (server.isFavorite) "Убрать из избранного" else "В избранное",
                        tint = if (server.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            ServerTechBadgesRow(
                protocol = server.protocol,
                network = server.network,
                security = server.security,
                hasFragment = server.hasFragment,
                onTechClick = onTechClick,
                testTagPrefix = "queue_tech_${server.id}",
                modifier = Modifier.padding(start = 46.dp, end = 10.dp)
            )
            FlowRow(
                modifier = Modifier.padding(start = 46.dp, end = 10.dp, top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(label = tierLabel, tone = tierTone, showDot = false)
                adStatusPill(server.lastAdStatus, server.lastGoogleCountry)?.let { (label, tone) ->
                    StatusPill(label = label, tone = tone, showDot = false)
                }
            }
        }
    }
}

@Composable
private fun LiveVpnInfoStrip(
    connectedAtMs: Long?,
    exitIp: String?,
    exitCountryCode: String?,
    isFetchingExitIp: Boolean,
    onRefreshExitInfo: () -> Unit,
    onSwitchServer: () -> Unit
) {
    var nowMs by remember(connectedAtMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(connectedAtMs) {
        if (connectedAtMs != null) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }
    val elapsedMs = if (connectedAtMs != null) (nowMs - connectedAtMs).coerceAtLeast(0L) else 0L
    val flag = exitCountryCode?.let { CountryExtractor.flagFromIso(it) }.orEmpty()

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("monitor_live_vpn_strip"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = formatSessionDuration(elapsedMs),
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("monitor_session_timer")
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (isFetchingExitIp) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.5.dp,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            text = "Определение IP...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        val ipText = buildString {
                            if (flag.isNotBlank()) append("$flag ")
                            append(exitIp ?: "IP не определён")
                            if (!exitCountryCode.isNullOrBlank()) append(" [$exitCountryCode]")
                        }
                        Text(
                            text = ipText,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = if (exitIp != null) JetBrainsMonoFamily else null
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("monitor_exit_ip_text")
                        )
                    }
                }
            }
            IconButton(
                onClick = onRefreshExitInfo,
                enabled = !isFetchingExitIp,
                modifier = Modifier.testTag("refresh_exit_ip_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "Обновить внешний IP",
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp)
                )
            }
            TextButton(
                onClick = onSwitchServer,
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("monitor_switch_server_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.SwapHoriz,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Сменить",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1
                )
            }
        }
    }
}

private fun formatSessionDuration(elapsedMs: Long): String {
    val totalSec = (elapsedMs / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        "%d:%02d:%02d".format(h, m, s)
    } else {
        "%02d:%02d".format(m, s)
    }
}

@Composable
private fun AutoSwitchLockBar(
    autoSwitchEnabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    val isLocked = !autoSwitchEnabled
    val containerColor = if (isLocked) {
        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
    }
    val borderColor = if (isLocked) {
        MaterialTheme.colorScheme.tertiary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val accent = if (isLocked) {
        MaterialTheme.colorScheme.tertiary
    } else {
        MaterialTheme.colorScheme.primary
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .toggleable(
                value = autoSwitchEnabled,
                role = Role.Switch,
                onValueChange = onToggle
            )
            .testTag("monitor_autoswitch_toggle"),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(width = if (isLocked) 1.5.dp else 1.dp, color = borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isLocked) Icons.Rounded.Lock else Icons.Outlined.LockOpen,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isLocked) "Сервер зафиксирован" else "Автопереключение включено",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isLocked) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isLocked) {
                        "Автопереключение выкл. (Torrent, белые списки)"
                    } else {
                        "Нажмите, чтобы закрепить этот сервер"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isLocked) {
                        MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(
                checked = autoSwitchEnabled,
                onCheckedChange = null
            )
        }
    }
}

