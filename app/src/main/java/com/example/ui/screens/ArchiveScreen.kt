package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.db.CustomServerEntity
import com.example.data.prefs.ArchiveProbeMode
import com.example.ui.MainUiState
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.ServerTechBadgesRow
import com.example.ui.components.ServerTechGlossary
import com.example.ui.components.StatusPill
import com.example.ui.components.StatusTone
import com.example.ui.components.TechBadge
import com.example.ui.components.TechExplanation
import com.example.ui.components.TechInfoDialog
import com.example.ui.components.formatTimeShort
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArchiveScreen(
    state: MainUiState,
    onScanArchive: (List<CustomServerEntity>) -> Unit,
    onStopScan: () -> Unit,
    onProbeServer: (CustomServerEntity) -> Unit,
    onSetActive: (CustomServerEntity) -> Unit,
    onToggleFavorite: (CustomServerEntity) -> Unit,
    onTogglePinned: (CustomServerEntity) -> Unit,
    onDeleteServer: (CustomServerEntity) -> Unit,
    onClearUnpinned: () -> Unit,
    modifier: Modifier = Modifier
) {
    val archivedServers = remember(state.servers) {
        state.servers
            .filter { it.isArchived }
            .sortedWith(
                compareByDescending<CustomServerEntity> { it.isActive }
                    .thenByDescending { it.isPinnedInArchive }
                    .thenByDescending { it.isFavorite }
                    .thenByDescending { it.lastOkMs ?: 0L }
                    .thenByDescending { it.archivedAtMs ?: 0L }
            )
    }
    var showClearConfirm by remember { mutableStateOf(false) }
    var selectedTechInfo by remember { mutableStateOf<TechExplanation?>(null) }

    val settings = state.settings
    val modeLabel = when (settings.archiveProbeMode) {
        ArchiveProbeMode.MANUAL -> "Проверка: вручную"
        ArchiveProbeMode.DAILY -> "Фон: раз в сутки"
        ArchiveProbeMode.SOFT_BG -> "Фон: раз в ${settings.archiveProbeIntervalHours} ч"
    }
    val hasClearable = archivedServers.any { !it.isActive && !it.isPinnedInArchive }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Архив серверов",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    StatusPill(
                        label = "Сохранено: ${archivedServers.size}",
                        tone = if (archivedServers.isNotEmpty()) StatusTone.INFO else StatusTone.NEUTRAL,
                        showDot = false
                    )
                }
                Text(
                    text = "Пропали из подписки, но ещё работают. Участвуют в автопереключении наравне с остальными.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusPill(
                            label = "Удаление: ${settings.archiveDeleteAfterDays} дн. + ${settings.archiveDeleteAfterFails} сбоев",
                            tone = StatusTone.NEUTRAL,
                            showDot = false
                        )
                        StatusPill(
                            label = modeLabel,
                            tone = if (settings.archiveProbeMode == ArchiveProbeMode.MANUAL) StatusTone.NEUTRAL else StatusTone.OK,
                            showDot = settings.archiveProbeMode != ArchiveProbeMode.MANUAL
                        )
                        state.runtime.archiveLastCheckedMs?.let { ts ->
                            TechBadge(
                                text = "Посл. фон: ${formatTimeShort(ts)}",
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    if (state.runtime.isBatchScanning) {
                        val total = state.runtime.batchTotalCount.coerceAtLeast(1)
                        val done = state.runtime.batchCheckedCount.coerceIn(0, total)
                        LinearProgressIndicator(
                            progress = { done.toFloat() / total.toFloat() },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = state.runtime.statusHeadline,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (state.runtime.isBatchScanning) {
                            OutlinedButton(
                                onClick = onStopScan,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("archive_stop_scan_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Остановить")
                            }
                        } else {
                            Button(
                                onClick = { onScanArchive(archivedServers) },
                                enabled = archivedServers.isNotEmpty() && state.runtime.checkingServerId == null,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("archive_scan_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Проверить архив", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        FilledTonalButton(
                            onClick = { showClearConfirm = true },
                            enabled = hasClearable && !state.runtime.isBatchScanning,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("archive_clear_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = "Очистить архив", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Очистить")
                        }
                    }
                }
            }
        }

        if (archivedServers.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.Outlined.Inventory2,
                    title = "Архив пока пуст",
                    body = "После обновления подписки сюда автоматически перенесутся пропавшие серверы, которые успешно проходили YouTube + Telegram или были в избранном."
                )
            }
        } else {
            items(archivedServers, key = { it.id }) { server ->
                ArchivedServerCard(
                    server = server,
                    deleteAfterFails = settings.archiveDeleteAfterFails,
                    isCheckingThis = state.runtime.checkingServerId == server.id,
                    scanBusy = state.runtime.isBatchScanning || state.runtime.checkingServerId != null,
                    onProbe = { onProbeServer(server) },
                    onSetActive = { onSetActive(server) },
                    onToggleFavorite = { onToggleFavorite(server) },
                    onTogglePinned = { onTogglePinned(server) },
                    onTechClick = { key -> ServerTechGlossary.lookup(key)?.let { selectedTechInfo = it } },
                    onDelete = { onDeleteServer(server) }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Очистить архив?") },
            text = { Text("Будут удалены все незакреплённые неактивные серверы из архива. Активный и закреплённые серверы останутся.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearUnpinned()
                    }
                ) {
                    Text("Очистить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Отмена")
                }
            }
        )
    }

    selectedTechInfo?.let { info ->
        TechInfoDialog(
            explanation = info,
            onDismiss = { selectedTechInfo = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArchivedServerCard(
    server: CustomServerEntity,
    deleteAfterFails: Int,
    isCheckingThis: Boolean,
    scanBusy: Boolean,
    onProbe: () -> Unit,
    onSetActive: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePinned: () -> Unit,
    onTechClick: (String) -> Unit,
    onDelete: () -> Unit
) {
    val dateFmt = remember { SimpleDateFormat("dd.MM", Locale.getDefault()) }
    val dateTimeFmt = remember { SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("archive_server_card_${server.id}"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (server.isActive) 1.5.dp else 1.dp,
            color = if (server.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = server.countryFlag ?: "🌐",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = server.remarks,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val metaParts = buildList {
                            server.originSubscriptionName?.takeIf { it.isNotBlank() }?.let { add("Из: $it") }
                            server.archivedAtMs?.let { add("Нет в подписке с ${dateFmt.format(Date(it))}") }
                        }
                        if (metaParts.isNotEmpty()) {
                            Text(
                                text = metaParts.joinToString(" • "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (server.isPinnedInArchive) {
                    TechBadge(text = "ЗАКРЕПЛЁН", color = MaterialTheme.colorScheme.tertiary)
                }
            }

            ServerTechBadgesRow(
                protocol = server.protocol,
                network = server.network,
                security = server.security,
                hasFragment = server.hasFragment,
                onTechClick = onTechClick,
                testTagPrefix = "archive_tech_${server.id}"
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(
                    label = when (server.lastYoutubeOk) {
                        true -> server.lastYoutubeLatencyMs?.let { "YT ${it} мс" } ?: "YT OK"
                        false -> "YT ✗"
                        null -> "YT ?"
                    },
                    tone = when (server.lastYoutubeOk) {
                        true -> StatusTone.OK
                        false -> StatusTone.ERROR
                        null -> StatusTone.NEUTRAL
                    },
                    showDot = false
                )
                StatusPill(
                    label = when (server.lastTelegramOk) {
                        true -> server.lastTelegramLatencyMs?.let { "TG ${it} мс" } ?: "TG OK"
                        false -> "TG ✗"
                        null -> "TG ?"
                    },
                    tone = when (server.lastTelegramOk) {
                        true -> StatusTone.OK
                        false -> StatusTone.ERROR
                        null -> StatusTone.NEUTRAL
                    },
                    showDot = false
                )
                StatusPill(
                    label = when (server.lastGeminiOk) {
                        true -> server.lastGeminiLatencyMs?.let { "GM ${it} мс" } ?: "GM OK"
                        false -> "GM ✗"
                        null -> "GM ?"
                    },
                    tone = when (server.lastGeminiOk) {
                        true -> StatusTone.OK
                        false -> StatusTone.WARN
                        null -> StatusTone.NEUTRAL
                    },
                    showDot = false
                )
                adStatusPill(server.lastAdStatus, server.lastGoogleCountry)?.let { (label, tone) ->
                    StatusPill(
                        label = label,
                        tone = tone,
                        showDot = false
                    )
                }
                if (server.consecutiveArchiveFails > 0) {
                    StatusPill(
                        label = "Сбои: ${server.consecutiveArchiveFails}/$deleteAfterFails",
                        tone = if (server.consecutiveArchiveFails >= deleteAfterFails - 1) StatusTone.ERROR else StatusTone.WARN,
                        showDot = false
                    )
                }
            }

            server.lastOkMs?.let { okTs ->
                Text(
                    text = "Последний успешный ответ: ${dateTimeFmt.format(Date(okTs))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (server.isActive) {
                    FilledTonalButton(
                        onClick = {},
                        enabled = false,
                        modifier = Modifier.height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            disabledContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            disabledContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Активен")
                    }
                } else {
                    Button(
                        onClick = onSetActive,
                        modifier = Modifier.height(48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Выбрать")
                    }
                }

                OutlinedButton(
                    onClick = onProbe,
                    enabled = !scanBusy,
                    modifier = Modifier.height(48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(if (isCheckingThis) "Проверка…" else "Тест")
                }

                Spacer(Modifier.weight(1f))

                IconButton(
                    onClick = onTogglePinned,
                    modifier = Modifier.testTag("archive_pin_${server.id}")
                ) {
                    Icon(
                        imageVector = if (server.isPinnedInArchive) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                        contentDescription = if (server.isPinnedInArchive) "Открепить" else "Закрепить навсегда",
                        tint = if (server.isPinnedInArchive) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (server.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        contentDescription = if (server.isFavorite) "Убрать из избранного" else "В избранное",
                        tint = if (server.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("archive_delete_${server.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Удалить из архива",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}
