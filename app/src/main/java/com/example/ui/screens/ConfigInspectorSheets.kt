package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.ServerConfigSummaryExtractor
import com.example.core.SubscriptionMetadataParser
import com.example.data.db.CustomServerEntity
import com.example.data.db.SubscriptionEntity
import com.example.data.prefs.AppSettings
import com.example.ui.components.ServerTechGlossary
import com.example.ui.components.StatusPill
import com.example.ui.components.StatusTone
import com.example.ui.components.TechBadge
import com.example.ui.components.TechBadgeTone
import com.example.ui.components.TechExplanation
import com.example.ui.components.TechInfoDialog
import com.example.ui.components.copyToClipboard
import com.example.ui.components.formatRemainingMinutes
import com.example.ui.components.formatTimeShort
import com.example.ui.components.sharePlainText
import com.example.ui.components.techBadgeColor
import com.example.ui.theme.JetBrainsMonoFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubscriptionDetailsSheet(
    subscription: SubscriptionEntity,
    allServers: List<CustomServerEntity>,
    settings: AppSettings,
    isUpdating: Boolean,
    isBusyScanning: Boolean,
    onRefresh: () -> Unit,
    onEdit: () -> Unit,
    onCopyMessage: (String) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var selectedTechInfo by remember { mutableStateOf<TechExplanation?>(null) }
    val subServers = remember(allServers, subscription.id) {
        allServers.filter { it.subscriptionId == subscription.id && !it.isArchived }
    }
    val archivedCount = remember(allServers, subscription.id) {
        allServers.count { it.subscriptionId == subscription.id && it.isArchived }
    }
    val workingCount = remember(subServers) {
        subServers.count { it.lastYoutubeOk == true && it.lastTelegramOk == true }
    }
    val favCount = remember(subServers) { subServers.count { it.isFavorite } }
    val protocolCounts = remember(subServers) {
        subServers
            .groupingBy { it.protocol.uppercase(Locale.US) }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
    }
    val hasUrl = !subscription.url.isNullOrBlank()
    val trafficLabel = SubscriptionMetadataParser.formatTrafficLabel(
        subscription.uploadBytes,
        subscription.downloadBytes,
        subscription.totalBytes
    )
    val updatedFormatted = remember(subscription.lastUpdatedMs) {
        if (subscription.lastUpdatedMs > 0L) {
            SimpleDateFormat("d MMM yyyy, HH:mm", Locale("ru")).format(Date(subscription.lastUpdatedMs))
        } else {
            "—"
        }
    }
    val openExternal: (String) -> Unit = { url ->
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
            .testTag("subscription_details_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Настройки подписки",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subscription.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
            }
        }

        // Quick counters
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusPill(label = "Серверов: ${subServers.size}", tone = StatusTone.INFO, showDot = false)
            StatusPill(label = "YT+TG OK: $workingCount", tone = if (workingCount > 0) StatusTone.OK else StatusTone.NEUTRAL, showDot = false)
            if (favCount > 0) {
                StatusPill(label = "Избранных: $favCount", tone = StatusTone.WARN, showDot = false)
            }
            if (archivedCount > 0) {
                StatusPill(label = "В архиве: $archivedCount", tone = StatusTone.NEUTRAL, showDot = false)
            }
        }

        InspectorSectionCard(title = "Основное") {
            InspectorRow(label = "Название", value = subscription.name)
            InspectorRow(
                label = "Тип источника",
                value = if (hasUrl) "URL-подписка" else "Локальный импорт"
            )
            if (hasUrl) {
                InspectorRow(
                    label = "URL",
                    value = subscription.url.orEmpty(),
                    mono = true,
                    onCopy = {
                        copyToClipboard(context, "URL подписки", subscription.url.orEmpty())
                        onCopyMessage("URL подписки скопирован")
                    }
                )
            }
            InspectorRow(label = "Обновлено", value = updatedFormatted)
            InspectorRow(
                label = "Автообновление",
                value = if (settings.autoUpdateSubscriptionsEnabled) {
                    "Вкл. (каждые ${settings.subscriptionUpdateIntervalHours} ч)"
                } else {
                    "Выкл."
                }
            )
            subscription.updateIntervalHours?.let { hrs ->
                InspectorRow(
                    label = "Интервал от провайдера",
                    value = "profile-update-interval: $hrs ч"
                )
            }
        }

        if (subscription.hasMetadata) {
            InspectorSectionCard(title = "Информация от провайдера") {
                trafficLabel?.let { InspectorRow(label = "Трафик", value = it) }
                if (subscription.uploadBytes != null || subscription.downloadBytes != null) {
                    val up = SubscriptionMetadataParser.formatBytesCompact(subscription.uploadBytes ?: 0L)
                    val down = SubscriptionMetadataParser.formatBytesCompact(subscription.downloadBytes ?: 0L)
                    InspectorRow(label = "Отправлено / Получено", value = "↑ $up • ↓ $down")
                }
                subscription.expireAtSec?.takeIf { it > 0L }?.let { exp ->
                    val expired = exp <= System.currentTimeMillis() / 1000L
                    val dateText = SubscriptionMetadataParser.formatExpiryDateRu(exp)
                    val rem = SubscriptionMetadataParser.formatRemainingShort(exp)
                    InspectorRow(
                        label = "Срок действия",
                        value = when {
                            expired -> "Истекла ($dateText)"
                            rem != null -> "до $dateText ($rem)"
                            else -> "до $dateText"
                        }
                    )
                }
                subscription.announce?.takeIf { it.isNotBlank() }?.let { ann ->
                    InspectorRow(label = "Объявление", value = ann)
                }
                listOfNotNull(
                    subscription.webPageUrl?.takeIf { it.isNotBlank() }?.let { "Сайт / кабинет" to it },
                    subscription.supportUrl?.takeIf { it.isNotBlank() }?.let { "Поддержка" to it },
                    subscription.announceUrl?.takeIf { it.isNotBlank() }?.let { "Ссылка объявления" to it }
                ).forEach { (lbl, link) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(lbl, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = link,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { openExternal(link) }) {
                            Icon(
                                Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = "Открыть $lbl",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        if (protocolCounts.isNotEmpty()) {
            InspectorSectionCard(title = "Протоколы в подписке") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    protocolCounts.forEach { (proto, cnt) ->
                        val info = ServerTechGlossary.lookup(proto)
                        if (info != null) {
                            TechBadge(
                                text = "$proto: $cnt",
                                color = techBadgeColor(TechBadgeTone.PROTOCOL),
                                onClick = { selectedTechInfo = info },
                                modifier = Modifier.testTag("sub_proto_badge_${info.key}")
                            )
                        } else {
                            StatusPill(label = "$proto: $cnt", tone = StatusTone.NEUTRAL, showDot = false)
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (hasUrl) {
                Button(
                    onClick = onRefresh,
                    enabled = !isUpdating && !isBusyScanning,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("sub_details_refresh_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Обновить", maxLines = 1)
                }
            }
            OutlinedButton(
                onClick = onEdit,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("sub_details_edit_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Изменить", maxLines = 1)
            }
        }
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
fun ServerDetailsSheet(
    server: CustomServerEntity,
    subscriptionName: String?,
    onInspectPatch: () -> Unit,
    onCopyMessage: (String) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val summary = remember(server.rawJson, server.socksPort) {
        runCatching { ServerConfigSummaryExtractor.extract(server.rawJson, server.socksPort) }.getOrNull()
    }
    var revealSecret by remember { mutableStateOf(false) }
    var showRawJson by remember { mutableStateOf(false) }
    var selectedTechInfo by remember { mutableStateOf<TechExplanation?>(null) }
    val isBanned = server.bannedUntilMs > System.currentTimeMillis()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
            .testTag("server_details_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Настройки сервера",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${server.countryFlag ?: "🌐"} ${server.remarks}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
            }
        }

        // Status chips
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (server.isActive) StatusPill(label = "АКТИВЕН", tone = StatusTone.OK, showDot = true)
            if (server.isFavorite) StatusPill(label = "ИЗБРАННОЕ", tone = StatusTone.WARN, showDot = false)
            if (server.isArchived) StatusPill(label = "АРХИВ", tone = StatusTone.NEUTRAL, showDot = false)
            if (isBanned) StatusPill(label = "ПАУЗА ${formatRemainingMinutes(server.bannedUntilMs)}", tone = StatusTone.WARN, showDot = false)
            adStatusPill(server.lastAdStatus, server.lastGoogleCountry)?.let { (lbl, tone) ->
                StatusPill(label = lbl, tone = tone, showDot = false)
            }
        }

        InspectorSectionCard(title = "Общее") {
            InspectorRow(label = "Название", value = server.remarks)
            subscriptionName?.let { InspectorRow(label = "Подписка", value = it) }
            server.countryCode?.let { InspectorRow(label = "Страна", value = "${server.countryFlag.orEmpty()} $it".trim()) }
            server.routeGroup?.let { InspectorRow(label = "Группа маршрута", value = it) }
            server.lastCheckedMs?.let { InspectorRow(label = "Последняя проверка", value = formatTimeShort(it)) }
        }

        if (summary != null) {
            InspectorSectionCard(title = "Подключение") {
                val protoInfo = ServerTechGlossary.lookup(summary.protocol)
                InspectorRow(
                    label = "Протокол",
                    value = summary.protocol.uppercase(Locale.US),
                    onInfo = protoInfo?.let { info -> { selectedTechInfo = info } }
                )
                val endpoint = listOfNotNull(summary.address, summary.port?.toString()).joinToString(":")
                if (endpoint.isNotBlank()) {
                    InspectorRow(
                        label = "Адрес сервера",
                        value = endpoint,
                        mono = true,
                        onCopy = {
                            copyToClipboard(context, "Адрес сервера", endpoint)
                            onCopyMessage("Адрес скопирован")
                        }
                    )
                }
                summary.credentialValue?.let { secret ->
                    val display = if (revealSecret || secret.length <= 8) {
                        secret
                    } else {
                        "${secret.take(4)}••••••••${secret.takeLast(4)}"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = summary.credentialLabel ?: "Ключ / пароль",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = display,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Row {
                            IconButton(
                                onClick = { revealSecret = !revealSecret },
                                modifier = Modifier.testTag("server_details_toggle_secret")
                            ) {
                                Icon(
                                    imageVector = if (revealSecret) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = if (revealSecret) "Скрыть" else "Показать",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    copyToClipboard(context, summary.credentialLabel ?: "Credential", secret)
                                    onCopyMessage("Скопировано")
                                }
                            ) {
                                Icon(
                                    Icons.Outlined.ContentCopy,
                                    contentDescription = "Копировать",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                summary.encryptionOrMethod?.let { InspectorRow(label = "Шифрование / метод", value = it, mono = true) }
                summary.alterId?.let { InspectorRow(label = "AlterID", value = it.toString(), mono = true) }
                summary.flow?.let { InspectorRow(label = "Flow", value = it, mono = true) }
                summary.wgLocalAddresses?.let { InspectorRow(label = "Локальный IP (WG)", value = it, mono = true) }
                summary.wgReserved?.let { InspectorRow(label = "Reserved (WG)", value = it, mono = true) }
                summary.wgMtu?.let { InspectorRow(label = "MTU", value = it.toString(), mono = true) }
            }

            InspectorSectionCard(title = "Транспорт и безопасность") {
                val netInfo = ServerTechGlossary.lookup(summary.network)
                InspectorRow(
                    label = "Транспорт (network)",
                    value = summary.network.uppercase(Locale.US),
                    mono = true,
                    onInfo = netInfo?.let { info -> { selectedTechInfo = info } }
                )
                summary.networkMode?.let { mode ->
                    val modeInfo = ServerTechGlossary.lookup(mode)
                    InspectorRow(
                        label = "Режим / путь",
                        value = mode,
                        mono = true,
                        onInfo = modeInfo?.let { info -> { selectedTechInfo = info } }
                    )
                }
                summary.headerType?.let { InspectorRow(label = "Заголовок (headerType)", value = it, mono = true) }
                summary.path?.let { InspectorRow(label = "Path", value = it, mono = true) }
                summary.hostHeader?.let { InspectorRow(label = "Host", value = it, mono = true) }
                summary.serviceName?.let { InspectorRow(label = "gRPC ServiceName", value = it, mono = true) }
                summary.authority?.let { InspectorRow(label = "gRPC Authority", value = it, mono = true) }
                val secInfo = ServerTechGlossary.lookup(summary.security)
                InspectorRow(
                    label = "Безопасность (security)",
                    value = summary.security.uppercase(Locale.US),
                    mono = true,
                    onInfo = secInfo?.let { info -> { selectedTechInfo = info } }
                )
                summary.sni?.let { InspectorRow(label = "SNI", value = it, mono = true) }
                summary.fingerprint?.let { InspectorRow(label = "Fingerprint (uTLS)", value = it, mono = true) }
                summary.alpn?.let { InspectorRow(label = "ALPN", value = it, mono = true) }
                summary.allowInsecure?.let {
                    InspectorRow(label = "allowInsecure", value = if (it) "Да (проверка сертификата выкл.)" else "Нет")
                }
                summary.realityPublicKey?.let {
                    InspectorRow(label = "Reality PublicKey", value = it, mono = true)
                }
                summary.realityShortId?.let { InspectorRow(label = "Reality ShortId", value = it, mono = true) }
                summary.realitySpiderX?.let { InspectorRow(label = "Reality SpiderX", value = it, mono = true) }
                summary.realityMldsa65Verify?.let {
                    InspectorRow(label = "Reality ML-DSA-65", value = it, mono = true)
                }
                summary.obfsType?.let { type ->
                    val obfsText = if (!summary.obfsPassword.isNullOrBlank()) "$type (${summary.obfsPassword})" else type
                    val obfsInfo = ServerTechGlossary.lookup(type)
                    InspectorRow(
                        label = "Обфускация",
                        value = obfsText,
                        mono = true,
                        onInfo = obfsInfo?.let { info -> { selectedTechInfo = info } }
                    )
                }
            }

            InspectorSectionCard(title = "Xray-конфиг и маршрутизация") {
                InspectorRow(label = "Локальный SOCKS5", value = "${summary.socksEndpoint.host}:${summary.socksEndpoint.port}", mono = true)
                val antiDpiInfo = if (!summary.hasFragment && summary.hasNoises) {
                    ServerTechGlossary.lookup("noises")
                } else {
                    ServerTechGlossary.lookup("fragment")
                }
                InspectorRow(
                    label = "Fragment / Noises",
                    value = "Fragment: ${if (summary.hasFragment) "да" else "нет"} • Noises: ${if (summary.hasNoises) "да" else "нет"}",
                    onInfo = antiDpiInfo?.let { info -> { selectedTechInfo = info } }
                )
                if (summary.outboundsTags.isNotEmpty()) {
                    InspectorRow(label = "Outbounds", value = summary.outboundsTags.joinToString(", "), mono = true)
                }
                InspectorRow(
                    label = "DNS / Правила / RU-домены",
                    value = "DNS: ${summary.dnsServersCount} • Правил: ${summary.routingRulesCount} • RU: ${summary.ruDomainsCount}"
                )
                InspectorRow(label = "Размер JSON", value = "${summary.rawSizeBytes} Б", mono = true)
            }
        }

        if (server.lastYoutubeOk != null || server.lastTelegramOk != null || server.lastGeminiOk != null || server.lastAdDetail != null) {
            InspectorSectionCard(title = "Последняя проверка") {
                server.lastYoutubeDetail?.takeIf { it.isNotBlank() }?.let {
                    InspectorRow(label = "YouTube", value = it)
                }
                server.lastTelegramDetail?.takeIf { it.isNotBlank() }?.let {
                    InspectorRow(label = "Telegram", value = it)
                }
                server.lastGeminiDetail?.takeIf { it.isNotBlank() }?.let {
                    InspectorRow(label = "Gemini", value = it)
                }
                server.lastAdDetail?.takeIf { it.isNotBlank() }?.let {
                    InspectorRow(label = "Реклама YouTube", value = it)
                }
            }
        }

        // Expandable Raw JSON viewer
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = { showRawJson = !showRawJson },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("server_details_toggle_json")
                ) {
                    Icon(Icons.Outlined.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (showRawJson) "Скрыть исходный Xray JSON" else "Показать исходный Xray JSON")
                    Spacer(modifier = Modifier.weight(1f))
                    Icon(
                        imageVector = if (showRawJson) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null
                    )
                }
                AnimatedVisibility(visible = showRawJson) {
                    val text = summary?.rawJsonFormatted ?: server.rawJson
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        Text(
                            text = text,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Normal
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        val fullJson = summary?.rawJsonFormatted ?: server.rawJson
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    copyToClipboard(context, "Xray JSON (${server.remarks})", fullJson)
                    onCopyMessage("Конфиг JSON скопирован")
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("server_details_copy_json_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Копия JSON", maxLines = 1)
            }
            OutlinedButton(
                onClick = { sharePlainText(context, server.remarks, fullJson) },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Поделиться", maxLines = 1)
            }
        }

        FilledTonalButton(
            onClick = {
                onClose()
                onInspectPatch()
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("server_details_open_patch_button"),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Outlined.Code, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Открыть патч JSON для пробы", maxLines = 1)
        }
    }

    selectedTechInfo?.let { info ->
        TechInfoDialog(
            explanation = info,
            onDismiss = { selectedTechInfo = null }
        )
    }
}

@Composable
private fun InspectorSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            content()
        }
    }
}

@Composable
private fun InspectorRow(
    label: String,
    value: String,
    mono: Boolean = false,
    onCopy: (() -> Unit)? = null,
    onInfo: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = if (mono) {
                    MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily)
                } else {
                    MaterialTheme.typography.bodySmall
                },
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        if (onInfo != null) {
            IconButton(onClick = onInfo) {
                Icon(
                    imageVector = Icons.Outlined.HelpOutline,
                    contentDescription = "Пояснение для $label",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        if (onCopy != null) {
            IconButton(onClick = onCopy) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = "Копировать $label",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
