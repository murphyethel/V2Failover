package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.CountryExtractor
import com.example.core.PatchReport
import com.example.core.ProbeService
import com.example.core.YouTubeAdStatus
import com.example.data.db.CustomServerEntity
import com.example.data.db.SubscriptionEntity
import com.example.ui.MainUiState
import com.example.ui.components.SubscriptionInfoCard
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.ServerTechBadgesRow
import com.example.ui.components.ServerTechGlossary
import com.example.ui.components.StatusPill
import com.example.ui.components.StatusTone
import com.example.ui.components.TechBadge
import com.example.ui.components.TechExplanation
import com.example.ui.components.TechInfoDialog
import com.example.ui.components.copyToClipboard
import com.example.ui.components.formatRemainingMinutes
import com.example.ui.components.formatTimeShort
import com.example.ui.components.sharePlainText
import com.example.ui.theme.JetBrainsMonoFamily

private enum class ServerFilter(val labelRes: Int?) {
    ALL(R.string.servers_tab_all),
    FAVORITES(null),
    GEMINI_OK(null),
    NO_ADS(null),
    SAME_COUNTRY(R.string.servers_tab_same),
    BANNED(R.string.servers_tab_banned)
}

internal fun adStatusPill(adStatus: String?, googleCountry: String?): Pair<String, StatusTone>? {
    return when (YouTubeAdStatus.fromCode(adStatus)) {
        YouTubeAdStatus.NO_ADS_BOTH -> {
            val label = if (!googleCountry.isNullOrBlank()) "Без рекл.+AdBlock ($googleCountry)" else "Без рекл.+AdBlock"
            label to StatusTone.OK
        }
        YouTubeAdStatus.NO_ADS_GEO -> {
            val label = if (!googleCountry.isNullOrBlank()) "Без рекл. ($googleCountry)" else "Без рекл."
            label to StatusTone.INFO
        }
        YouTubeAdStatus.ADBLOCK_DNS -> "AdBlock" to StatusTone.OK
        YouTubeAdStatus.ADS_LIKELY -> "С рекл." to StatusTone.NEUTRAL
        YouTubeAdStatus.UNKNOWN, null -> null
    }
}

internal fun isServerNoAds(server: CustomServerEntity): Boolean =
    YouTubeAdStatus.fromCode(server.lastAdStatus)?.isNoAdsOrBlocked == true

private enum class ScanScope {
    ALL, FILTERED, UNTESTED
}

internal enum class ServerSort(val label: String) {
    DEFAULT("Обычная"),
    YOUTUBE_PING("YT пинг"),
    TELEGRAM_PING("TG пинг"),
    GEMINI_PING("Gemini пинг")
}

internal fun sortServers(
    servers: List<CustomServerEntity>,
    sort: ServerSort,
    ascending: Boolean = true
): List<CustomServerEntity> {
    if (sort == ServerSort.DEFAULT) return servers

    val selector: (CustomServerEntity) -> Pair<Boolean?, Long?> = when (sort) {
        ServerSort.YOUTUBE_PING -> { s -> s.lastYoutubeOk to (s.lastYoutubeLatencyMs ?: if (s.lastYoutubeOk != null) s.lastTotalLatencyMs else null) }
        ServerSort.TELEGRAM_PING -> { s -> s.lastTelegramOk to (s.lastTelegramLatencyMs ?: if (s.lastTelegramOk != null) s.lastTotalLatencyMs else null) }
        ServerSort.GEMINI_PING -> { s -> s.lastGeminiOk to (s.lastGeminiLatencyMs ?: if (s.lastGeminiOk != null) s.lastTotalLatencyMs else null) }
        ServerSort.DEFAULT -> { s -> null to null }
    }

    return servers.sortedWith { a, b ->
        val (aOk, aPing) = selector(a)
        val (bOk, bPing) = selector(b)

        val aRank = when {
            aOk == true && aPing != null -> 0
            aOk == true -> 1
            aOk == false && aPing != null -> 2
            aOk == false -> 3
            else -> 4
        }
        val bRank = when {
            bOk == true && bPing != null -> 0
            bOk == true -> 1
            bOk == false && bPing != null -> 2
            bOk == false -> 3
            else -> 4
        }
        if (aRank != bRank) return@sortedWith aRank.compareTo(bRank)

        if (aPing != null && bPing != null) {
            val cmp = aPing.compareTo(bPing)
            if (cmp != 0) return@sortedWith if (ascending) cmp else -cmp
        }
        a.remarks.compareTo(b.remarks, ignoreCase = true)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServersScreen(
    state: MainUiState,
    onScanAll: (List<CustomServerEntity>?) -> Unit,
    onScanService: (ProbeService, List<CustomServerEntity>?) -> Unit,
    onProbeServer: (CustomServerEntity) -> Unit,
    onStopScan: () -> Unit,
    onSelectBestGemini: () -> Unit,
    onRefreshSubscriptions: () -> Unit,
    onRefreshSubscription: (SubscriptionEntity) -> Unit = {},
    onUpdateSubscription: (SubscriptionEntity, String, String?) -> Unit = { _, _, _ -> },
    onDeleteSubscription: (SubscriptionEntity) -> Unit = {},
    onUpdateSubscriptionAutoUpdate: (Boolean, Int) -> Unit = { _, _ -> },
    onToggleFavorite: (CustomServerEntity) -> Unit = {},
    onImportText: (String, String) -> Unit,
    onImportUrl: (String, String) -> Unit,
    onImportFile: (Uri) -> Unit,
    onLoadSample: () -> Unit,
    onSetActive: (CustomServerEntity) -> Unit,
    onInspectPatch: (CustomServerEntity) -> Unit,
    onDismissPatch: () -> Unit,
    onUnban: (CustomServerEntity) -> Unit,
    onDelete: (CustomServerEntity) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ServerFilter.ALL) }
    var selectedCountry by remember { mutableStateOf<String?>(null) }
    var sort by remember { mutableStateOf(ServerSort.DEFAULT) }
    var sortAscending by remember { mutableStateOf(true) }
    var scanScope by remember { mutableStateOf(ScanScope.ALL) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showSubManager by remember { mutableStateOf(false) }
    var inspectingSub by remember { mutableStateOf<SubscriptionEntity?>(null) }
    var inspectingServer by remember { mutableStateOf<CustomServerEntity?>(null) }
    var selectedTechInfo by remember { mutableStateOf<TechExplanation?>(null) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            onImportFile(uri)
            showImportDialog = false
        }
    }

    val subscriptionServers = remember(state.servers) { state.servers.filter { !it.isArchived } }
    val favoriteCount = remember(subscriptionServers) { subscriptionServers.count { it.isFavorite } }
    val geminiOkCount = remember(subscriptionServers) { subscriptionServers.count { it.lastGeminiOk == true } }
    val noAdsCount = remember(subscriptionServers) { subscriptionServers.count { isServerNoAds(it) } }
    val untestedServers = remember(subscriptionServers) {
        subscriptionServers.filter { it.lastYoutubeOk == null || it.lastTelegramOk == null || it.lastGeminiOk == null }
    }
    val countryOptions = remember(subscriptionServers) {
        subscriptionServers
            .mapNotNull { it.countryCode }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key to it.value }
    }
    val hasActiveFilter = searchQuery.isNotBlank() || filter != ServerFilter.ALL || selectedCountry != null
    val filteredServers = remember(subscriptionServers, state.activeServer, searchQuery, filter, selectedCountry, sort, sortAscending) {
        val currentMs = System.currentTimeMillis()
        val q = searchQuery.trim().lowercase()
        val filtered = subscriptionServers.filter { server ->
            val matchesFilter = when (filter) {
                ServerFilter.ALL -> true
                ServerFilter.FAVORITES -> server.isFavorite
                ServerFilter.GEMINI_OK -> server.lastGeminiOk == true
                ServerFilter.NO_ADS -> isServerNoAds(server)
                ServerFilter.SAME_COUNTRY -> {
                    val cc = state.activeServer?.countryCode
                    cc != null && server.countryCode == cc
                }
                ServerFilter.BANNED -> server.bannedUntilMs > currentMs
            }
            val matchesCountry = selectedCountry == null || server.countryCode == selectedCountry
            val matchesQuery = q.isEmpty() ||
                server.remarks.lowercase().contains(q) ||
                (server.countryCode?.lowercase()?.contains(q) == true) ||
                server.protocol.lowercase().contains(q) ||
                (server.routeGroup?.lowercase()?.contains(q) == true)
            matchesFilter && matchesCountry && matchesQuery
        }
        sortServers(filtered, sort, sortAscending)
    }

    val effectiveScope = when {
        scanScope == ScanScope.FILTERED && !hasActiveFilter -> ScanScope.ALL
        scanScope == ScanScope.UNTESTED && untestedServers.isEmpty() -> ScanScope.ALL
        else -> scanScope
    }
    val scanTargets: List<CustomServerEntity>? = when (effectiveScope) {
        ScanScope.ALL -> subscriptionServers.takeIf { it.isNotEmpty() }
        ScanScope.FILTERED -> filteredServers
        ScanScope.UNTESTED -> untestedServers
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 14.dp,
                bottom = 96.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = stringResource(R.string.servers_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val subtitle = when {
                            state.runtime.isBatchScanning || state.runtime.checkingServerId != null ->
                                state.runtime.statusHeadline
                            else ->
                                "Подписок: ${state.subscriptions.size} • Узлов: ${subscriptionServers.size}"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.servers.isNotEmpty()) {
                            if (state.runtime.isBatchScanning) {
                                Button(
                                    onClick = onStopScan,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("servers_stop_scan_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.errorContainer,
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Stop,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Стоп ${state.runtime.batchCheckedCount}/${state.runtime.batchTotalCount}",
                                        maxLines = 1
                                    )
                                }
                            } else {
                                Button(
                                    onClick = { onScanAll(scanTargets) },
                                    enabled = !state.runtime.isProbing &&
                                        state.runtime.checkingServerId == null &&
                                        (scanTargets == null || scanTargets.isNotEmpty()),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("servers_scan_all_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp)
                                ) {
                                    Text(
                                        text = when (effectiveScope) {
                                            ScanScope.ALL -> "Проверить все"
                                            ScanScope.FILTERED -> "Пров. (${filteredServers.size})"
                                            ScanScope.UNTESTED -> "Пров. (${untestedServers.size})"
                                        },
                                        maxLines = 1
                                    )
                                }
                            }
                        } else {
                            OutlinedButton(
                                onClick = onLoadSample,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("servers_sample_button"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp)
                            ) {
                                Text("Пример JSON", maxLines = 1)
                            }
                        }
                    }
                }
            }

            if (state.subscriptions.isNotEmpty()) {
                val urlSubs = state.subscriptions.filter { !it.url.isNullOrBlank() }
                item {
                    val featuredSub = state.activeServer?.let { act ->
                        state.subscriptions.firstOrNull { it.id == act.subscriptionId && it.hasMetadata }
                    } ?: state.subscriptions.firstOrNull { it.hasMetadata }
                        ?: state.subscriptions.first()

                    SubscriptionInfoCard(
                        subscription = featuredSub,
                        totalSubscriptionsCount = state.subscriptions.size,
                        hasUrlSubscriptions = urlSubs.isNotEmpty(),
                        isUpdating = state.runtime.isUpdatingSubscriptions,
                        refreshEnabled = !state.runtime.isBatchScanning && state.runtime.checkingServerId == null,
                        onManageClick = { showSubManager = true },
                        onRefreshClick = onRefreshSubscriptions,
                        autoUpdateEnabled = state.settings.autoUpdateSubscriptionsEnabled,
                        autoUpdateIntervalHours = state.settings.subscriptionUpdateIntervalHours,
                        onDetailsClick = { inspectingSub = featuredSub }
                    )
                }
            }

            if (state.servers.isNotEmpty()) {
                // Card 1: Display filters & sorting (does not start network probes)
                item {
                    val hasAnyFilterOrSort = hasActiveFilter || sort != ServerSort.DEFAULT
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("servers_filters_card"),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.FilterList,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Фильтры и сортировка",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    StatusPill(
                                        label = "Показано ${filteredServers.size} из ${subscriptionServers.size}",
                                        tone = if (hasActiveFilter) StatusTone.INFO else StatusTone.NEUTRAL,
                                        showDot = false
                                    )
                                    if (hasAnyFilterOrSort) {
                                        TextButton(
                                            onClick = {
                                                searchQuery = ""
                                                filter = ServerFilter.ALL
                                                selectedCountry = null
                                                sort = ServerSort.DEFAULT
                                                sortAscending = true
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp),
                                            modifier = Modifier
                                                .height(48.dp)
                                                .testTag("servers_reset_filters_button")
                                        ) {
                                            Text("Сбросить", maxLines = 1)
                                        }
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Поиск по названию, стране, протоколу…") },
                                leadingIcon = {
                                    Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                trailingIcon = if (searchQuery.isNotEmpty()) {
                                    {
                                        IconButton(
                                            onClick = { searchQuery = "" },
                                            modifier = Modifier.testTag("servers_search_clear_button")
                                        ) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Очистить поиск")
                                        }
                                    }
                                } else null,
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("servers_search_input")
                            )

                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ServerFilter.entries.forEach { entry ->
                                    val labelText = when (entry) {
                                        ServerFilter.FAVORITES -> "Избранное ($favoriteCount)"
                                        ServerFilter.GEMINI_OK -> "С Gemini ($geminiOkCount)"
                                        ServerFilter.NO_ADS -> "Без рекл. ($noAdsCount)"
                                        else -> stringResource(entry.labelRes ?: R.string.servers_tab_all)
                                    }
                                    FilterChip(
                                        selected = filter == entry,
                                        onClick = { filter = entry },
                                        leadingIcon = when (entry) {
                                            ServerFilter.FAVORITES -> {
                                                { Icon(Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                            }
                                            ServerFilter.GEMINI_OK -> {
                                                { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                            }
                                            ServerFilter.NO_ADS -> {
                                                { Icon(Icons.Outlined.Block, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                            }
                                            else -> null
                                        },
                                        label = { Text(labelText, maxLines = 1) },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("filter_chip_${entry.name.lowercase()}")
                                    )
                                }
                            }

                            if (countryOptions.size >= 2) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = selectedCountry == null,
                                        onClick = { selectedCountry = null },
                                        label = { Text("Все страны", maxLines = 1) },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("country_chip_all")
                                    )
                                    countryOptions.forEach { (cc, count) ->
                                        val flag = CountryExtractor.flagFromIso(cc)
                                        FilterChip(
                                            selected = selectedCountry == cc,
                                            onClick = { selectedCountry = if (selectedCountry == cc) null else cc },
                                            label = { Text("$flag $cc ($count)", maxLines = 1) },
                                            modifier = Modifier
                                                .height(48.dp)
                                                .testTag("country_chip_${cc.lowercase()}")
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Sort,
                                    contentDescription = "Сортировка по пингу",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Сортировка:",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                ServerSort.entries.forEach { entry ->
                                    val selected = sort == entry
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            if (entry == ServerSort.DEFAULT) {
                                                sort = ServerSort.DEFAULT
                                                sortAscending = true
                                            } else if (sort == entry) {
                                                sortAscending = !sortAscending
                                            } else {
                                                sort = entry
                                                sortAscending = true
                                            }
                                        },
                                        trailingIcon = if (selected && entry != ServerSort.DEFAULT) {
                                            {
                                                Icon(
                                                    imageVector = if (sortAscending) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                                                    contentDescription = if (sortAscending) "По возрастанию" else "По убыванию",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        } else null,
                                        label = { Text(entry.label, maxLines = 1) },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("sort_chip_${entry.name.lowercase()}")
                                    )
                                }
                            }
                        }
                    }
                }

                // Card 2: Network probe actions (visually distinct from view filters)
                item {
                    val targetLabel = when (effectiveScope) {
                        ScanScope.ALL -> "Цель: все (${subscriptionServers.size})"
                        ScanScope.FILTERED -> "Цель: фильтр (${filteredServers.size})"
                        ScanScope.UNTESTED -> "Цель: непровер. (${untestedServers.size})"
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("servers_check_card"),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (state.runtime.isBatchScanning) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Speed,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Проверка серверов",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                StatusPill(
                                    label = targetLabel,
                                    tone = if (state.runtime.isBatchScanning) StatusTone.OK else StatusTone.INFO,
                                    showDot = state.runtime.isBatchScanning
                                )
                            }

                            if (state.runtime.isBatchScanning) {
                                val total = state.runtime.batchTotalCount
                                val checked = state.runtime.batchCheckedCount
                                if (total > 0) {
                                    LinearProgressIndicator(
                                        progress = { (checked.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(50))
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(50))
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Какие проверять:",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FilterChip(
                                    selected = effectiveScope == ScanScope.ALL,
                                    onClick = { scanScope = ScanScope.ALL },
                                    label = { Text("Все (${subscriptionServers.size})", maxLines = 1) },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("scan_scope_all")
                                )
                                if (hasActiveFilter) {
                                    FilterChip(
                                        selected = effectiveScope == ScanScope.FILTERED,
                                        onClick = { scanScope = ScanScope.FILTERED },
                                        label = { Text("Фильтр (${filteredServers.size})", maxLines = 1) },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("scan_scope_filtered")
                                    )
                                }
                                if (untestedServers.isNotEmpty()) {
                                    FilterChip(
                                        selected = effectiveScope == ScanScope.UNTESTED,
                                        onClick = { scanScope = ScanScope.UNTESTED },
                                        label = { Text("Непроверенные (${untestedServers.size})", maxLines = 1) },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("scan_scope_untested")
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                listOf(
                                    Triple(ProbeService.YOUTUBE, Icons.Outlined.VideoLibrary, "servers_scan_youtube_button"),
                                    Triple(ProbeService.TELEGRAM, Icons.AutoMirrored.Outlined.Send, "servers_scan_telegram_button"),
                                    Triple(ProbeService.GEMINI, Icons.Rounded.AutoAwesome, "servers_scan_gemini_button")
                                ).forEach { (svc, icon, tag) ->
                                    val isScanningThis = state.runtime.isBatchScanning && state.runtime.activeScanService == svc
                                    val isBusyOther = state.runtime.isProbing ||
                                        state.runtime.checkingServerId != null ||
                                        (state.runtime.isBatchScanning && !isScanningThis) ||
                                        (scanTargets != null && scanTargets.isEmpty())
                                    OutlinedButton(
                                        onClick = { if (isScanningThis) onStopScan() else onScanService(svc, scanTargets) },
                                        enabled = isScanningThis || !isBusyOther,
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag(if (isScanningThis) "servers_stop_${svc.name.lowercase()}_button" else tag),
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp),
                                        colors = if (isScanningThis) {
                                            ButtonDefaults.outlinedButtonColors(
                                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                                            )
                                        } else {
                                            ButtonDefaults.outlinedButtonColors()
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (isScanningThis) Icons.Outlined.Stop else icon,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (isScanningThis) "Стоп ${svc.label}" else svc.label,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }

                            if (geminiOkCount > 0) {
                                FilledTonalButton(
                                    onClick = onSelectBestGemini,
                                    enabled = !state.runtime.isBatchScanning &&
                                        !state.runtime.isProbing &&
                                        state.runtime.checkingServerId == null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("servers_select_gemini_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Выбрать лучший с Gemini ($geminiOkCount)",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (filteredServers.isEmpty()) {
                item {
                    EmptyStatePanel(
                        icon = when (filter) {
                            ServerFilter.GEMINI_OK -> Icons.Rounded.AutoAwesome
                            ServerFilter.NO_ADS -> Icons.Outlined.Block
                            else -> Icons.Outlined.Dns
                        },
                        title = when {
                            state.servers.isEmpty() -> stringResource(R.string.servers_empty_title)
                            filter == ServerFilter.GEMINI_OK -> "Нет серверов с Gemini"
                            filter == ServerFilter.NO_ADS -> "Нет серверов без рекламы"
                            else -> "Нет подходящих серверов"
                        },
                        body = when {
                            state.servers.isEmpty() -> stringResource(R.string.servers_empty_body)
                            filter == ServerFilter.GEMINI_OK -> "Нажмите «Проверить Gemini», чтобы быстро найти серверы без региональной блокировки Gemini."
                            filter == ServerFilter.NO_ADS -> "Нажмите «Проверить все», чтобы проверить регион Google и блокировку рекламных доменов."
                            else -> "Переключите фильтр выше или импортируйте дополнительные Custom JSON серверы."
                        }
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = { showImportDialog = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("servers_empty_import_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Импортировать подписку или JSON")
                            }
                            if (state.servers.isEmpty()) {
                                OutlinedButton(
                                    onClick = onLoadSample,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text(stringResource(R.string.action_load_sample))
                                }
                            }
                        }
                    }
                }
            } else {
                items(filteredServers, key = { it.id }) { server ->
                    val isCheckingThis = state.runtime.checkingServerId == server.id
                    val isBusyElsewhere = state.runtime.isBatchScanning ||
                        state.runtime.isProbing ||
                        (state.runtime.checkingServerId != null && !isCheckingThis)
                    ServerCard(
                        server = server,
                        isCheckingThis = isCheckingThis,
                        isCheckDisabled = isBusyElsewhere,
                        onSetActive = { onSetActive(server) },
                        onProbe = { if (isCheckingThis) onStopScan() else onProbeServer(server) },
                        onToggleFavorite = { onToggleFavorite(server) },
                        onInspectDetails = { inspectingServer = server },
                        onInspectPatch = { onInspectPatch(server) },
                        onTechClick = { key ->
                            ServerTechGlossary.lookup(key)?.let { selectedTechInfo = it }
                        },
                        onUnban = { onUnban(server) },
                        onDelete = { onDelete(server) }
                    )
                }
            }
        }

        FloatingActionButton(
            onClick = { showImportDialog = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_server_fab")
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Импортировать подписку или JSON")
        }
    }

    if (showImportDialog) {
        ImportSubscriptionDialog(
            isImporting = state.isImporting,
            onDismiss = { showImportDialog = false },
            onImportUrl = { url, name ->
                onImportUrl(url, name)
                showImportDialog = false
            },
            onImportText = { text, name ->
                onImportText(text, name)
                showImportDialog = false
            },
            onPickFile = {
                filePickerLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            },
            onLoadSample = {
                onLoadSample()
                showImportDialog = false
            }
        )
    }

    if (showSubManager) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSubManager = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            SubscriptionsManagerSheet(
                subscriptions = state.subscriptions,
                servers = state.servers,
                isUpdating = state.runtime.isUpdatingSubscriptions,
                isBusyScanning = state.runtime.isBatchScanning || state.runtime.checkingServerId != null,
                autoUpdateEnabled = state.settings.autoUpdateSubscriptionsEnabled,
                autoUpdateIntervalHours = state.settings.subscriptionUpdateIntervalHours,
                onUpdateAutoUpdate = onUpdateSubscriptionAutoUpdate,
                onInspectSubscription = { inspectingSub = it },
                onRefreshOne = onRefreshSubscription,
                onUpdate = onUpdateSubscription,
                onDelete = onDeleteSubscription,
                onClose = { showSubManager = false }
            )
        }
    }

    inspectingSub?.let { sub ->
        val freshSub = state.subscriptions.firstOrNull { it.id == sub.id } ?: sub
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { inspectingSub = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            SubscriptionDetailsSheet(
                subscription = freshSub,
                allServers = state.servers,
                settings = state.settings,
                isUpdating = state.runtime.isUpdatingSubscriptions,
                isBusyScanning = state.runtime.isBatchScanning || state.runtime.checkingServerId != null,
                onRefresh = { onRefreshSubscription(freshSub) },
                onEdit = {
                    inspectingSub = null
                    showSubManager = true
                },
                onCopyMessage = onShowMessage,
                onClose = { inspectingSub = null }
            )
        }
    }

    inspectingServer?.let { srv ->
        val freshSrv = state.servers.firstOrNull { it.id == srv.id } ?: srv
        val subName = state.subscriptions.firstOrNull { it.id == freshSrv.subscriptionId }?.name
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { inspectingServer = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            ServerDetailsSheet(
                server = freshSrv,
                subscriptionName = subName,
                onInspectPatch = { onInspectPatch(freshSrv) },
                onCopyMessage = onShowMessage,
                onClose = { inspectingServer = null }
            )
        }
    }

    state.patchReport?.let { report ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissPatch,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            PatchInspectorSheet(
                remarks = state.patchTargetRemarks.orEmpty(),
                report = report,
                onCopy = {
                    copyToClipboard(context, "Patched Custom JSON", report.patchedJson)
                    onShowMessage("Патченный JSON скопирован")
                },
                onShare = {
                    sharePlainText(context, "Patched JSON (${state.patchTargetRemarks})", report.patchedJson)
                },
                onClose = onDismissPatch
            )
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
private fun ServerCard(
    server: CustomServerEntity,
    isCheckingThis: Boolean,
    isCheckDisabled: Boolean,
    onSetActive: () -> Unit,
    onProbe: () -> Unit,
    onToggleFavorite: () -> Unit,
    onInspectDetails: () -> Unit,
    onInspectPatch: () -> Unit,
    onTechClick: (String) -> Unit,
    onUnban: () -> Unit,
    onDelete: () -> Unit
) {
    val isBanned = server.bannedUntilMs > System.currentTimeMillis()
    var showMenu by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (server.isActive) 1.5.dp else 1.dp,
            color = when {
                server.isActive -> MaterialTheme.colorScheme.primary
                isBanned -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Column(modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onInspectDetails)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                        .testTag("server_header_${server.id}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = server.countryFlag ?: "🌐",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = server.remarks,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = buildString {
                            append(":")
                            append(server.socksPort)
                            server.networkMode?.takeIf { it.isNotBlank() }?.let { mode ->
                                append(" · ")
                                append(mode)
                            }
                            if (isBanned) append(" · ПАУЗА ${formatRemainingMinutes(server.bannedUntilMs)}")
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isBanned) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.testTag("favorite_server_button_${server.id}")
                ) {
                    Icon(
                        imageVector = if (server.isFavorite) Icons.Rounded.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (server.isFavorite) "Убрать из избранного" else "В избранное",
                        tint = if (server.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.testTag("server_more_button_${server.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Ещё действия",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Настройки сервера") },
                            leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onInspectDetails()
                            },
                            modifier = Modifier.testTag("menu_details_${server.id}")
                        )
                        DropdownMenuItem(
                            text = { Text("Патч JSON") },
                            leadingIcon = { Icon(Icons.Outlined.Code, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onInspectPatch()
                            },
                            modifier = Modifier.testTag("menu_patch_${server.id}")
                        )
                        if (isBanned) {
                            DropdownMenuItem(
                                text = { Text("Снять паузу") },
                                leadingIcon = { Icon(Icons.Outlined.LockOpen, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    onUnban()
                                },
                                modifier = Modifier.testTag("menu_unban_${server.id}")
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(if (server.isFavorite) "Убрать из избранного" else "В избранное") },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (server.isFavorite) Icons.Outlined.StarBorder else Icons.Rounded.Star,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                showMenu = false
                                onToggleFavorite()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Удалить", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                showMenu = false
                                onDelete()
                            },
                            modifier = Modifier.testTag("menu_delete_${server.id}")
                        )
                    }
                }
            }

            ServerTechBadgesRow(
                protocol = server.protocol,
                network = server.network,
                security = server.security,
                hasFragment = server.hasFragment,
                onTechClick = onTechClick,
                testTagPrefix = "server_tech_${server.id}",
                modifier = Modifier.padding(end = 8.dp)
            )

            if (server.lastYoutubeOk != null || server.lastTelegramOk != null || server.lastGeminiOk != null || server.lastAdStatus != null) {
                FlowRow(
                    modifier = Modifier.padding(top = 6.dp, end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    server.lastYoutubeOk?.let { ok ->
                        val label = when {
                            ok && server.lastYoutubeLatencyMs != null -> "YT ${server.lastYoutubeLatencyMs} мс"
                            ok -> "YT OK"
                            else -> "YT FAIL"
                        }
                        StatusPill(
                            label = label,
                            tone = if (ok) StatusTone.OK else StatusTone.ERROR,
                            showDot = false
                        )
                    }
                    server.lastTelegramOk?.let { ok ->
                        val label = when {
                            ok && server.lastTelegramLatencyMs != null -> "TG ${server.lastTelegramLatencyMs} мс"
                            ok -> "TG OK"
                            else -> "TG FAIL"
                        }
                        StatusPill(
                            label = label,
                            tone = if (ok) StatusTone.OK else StatusTone.ERROR,
                            showDot = false
                        )
                    }
                    server.lastGeminiOk?.let { ok ->
                        val label = when {
                            ok && server.lastGeminiLatencyMs != null -> "Gemini ${server.lastGeminiLatencyMs} мс"
                            ok -> "Gemini OK"
                            else -> "Gemini ✗"
                        }
                        StatusPill(
                            label = label,
                            tone = if (ok) StatusTone.OK else StatusTone.WARN,
                            showDot = false
                        )
                    }
                    adStatusPill(server.lastAdStatus, server.lastGoogleCountry)?.let { (label, tone) ->
                        StatusPill(
                            label = label,
                            tone = tone,
                            showDot = false
                        )
                    }
                }
                if (server.lastGeminiOk == false && !server.lastGeminiDetail.isNullOrBlank()) {
                    Text(
                        text = server.lastGeminiDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp, end = 8.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (server.isActive) {
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Активен",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1
                            )
                        }
                    }
                } else {
                    Button(
                        onClick = onSetActive,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Выбрать", maxLines = 1)
                    }
                }
                OutlinedButton(
                    onClick = onProbe,
                    enabled = !isCheckDisabled,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("probe_server_button_${server.id}"),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    colors = if (isCheckingThis) {
                        ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    } else {
                        ButtonDefaults.outlinedButtonColors()
                    }
                ) {
                    if (isCheckingThis) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isCheckingThis) "Стоп" else "Проверить", maxLines = 1)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportSubscriptionDialog(
    isImporting: Boolean,
    onDismiss: () -> Unit,
    onImportUrl: (String, String) -> Unit,
    onImportText: (String, String) -> Unit,
    onPickFile: () -> Unit,
    onLoadSample: () -> Unit
) {
    var tabIndex by remember { mutableIntStateOf(0) }
    var subName by remember { mutableStateOf("") }
    var urlInput by remember { mutableStateOf("") }
    var jsonInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = {
            Text(
                text = "Импорт подписки или сервера",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PrimaryTabRow(selectedTabIndex = tabIndex) {
                    Tab(
                        selected = tabIndex == 0,
                        onClick = { tabIndex = 0 },
                        text = { Text("Текст / JSON") }
                    )
                    Tab(
                        selected = tabIndex == 1,
                        onClick = { tabIndex = 1 },
                        text = { Text("URL") }
                    )
                }

                OutlinedTextField(
                    value = subName,
                    onValueChange = { subName = it },
                    label = { Text("Название подписки") },
                    placeholder = { Text("Моя подписка") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (tabIndex == 0) {
                    OutlinedTextField(
                        value = jsonInput,
                        onValueChange = { jsonInput = it },
                        label = { Text("JSON / YAML / Base64 / ссылки / URL") },
                        placeholder = { Text("Custom JSON, Clash YAML, ссылки vless/vmess/trojan/ss/hy2/wg/socks5…") },
                        minLines = 5,
                        maxLines = 8,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("import_json_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onPickFile,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Файл", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onLoadSample,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text("Ваш пример", maxLines = 1)
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("URL подписки") },
                        placeholder = { Text("https://example.com/sub") },
                        leadingIcon = { Icon(Icons.Outlined.Link, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("import_url_input")
                    )
                    Text(
                        text = "Поддерживаются Custom Xray JSON, массивы JSON, NDJSON, Base64, Clash YAML и ссылки vless/vmess/trojan/ss/hysteria2/hy2/wireguard/wg/socks5 (с заголовками v2rayNG/Happ).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val name = subName.ifBlank { "Custom подписка" }
                    if (tabIndex == 0) {
                        onImportText(jsonInput, name)
                    } else {
                        onImportUrl(urlInput, name)
                    }
                },
                enabled = !isImporting && (if (tabIndex == 0) jsonInput.isNotBlank() else urlInput.isNotBlank()),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("import_confirm_button")
            ) {
                if (isImporting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.action_import))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun PatchInspectorSheet(
    remarks: String,
    report: PatchReport,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Патч Custom JSON для пробы",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = remarks,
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

        // Savings summary strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatTile(
                label = "Экономия",
                value = "-${report.savedPercent}%",
                sub = "${report.originalBytes} → ${report.patchedBytes} Б",
                modifier = Modifier.weight(1f)
            )
            StatTile(
                label = "Порт теста",
                value = ":${report.probePort}",
                sub = "SOCKS5 + sniffing",
                modifier = Modifier.weight(1f)
            )
            StatTile(
                label = "Очищено",
                value = "${report.removedDnsBlocks + report.removedRoutingRules + report.cleanedEmptyIps}",
                sub = "DNS:${report.removedDnsBlocks} R:${report.removedRoutingRules} IP:${report.cleanedEmptyIps}",
                modifier = Modifier.weight(1f)
            )
        }

        Text(
            text = "Сохранены outbounds: ${report.keptOutbounds.joinToString(", ")}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
                .padding(12.dp)
        ) {
            Text(
                text = report.patchedJson,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Normal
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onCopy,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("copy_patched_json_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.action_copy))
            }
            OutlinedButton(
                onClick = onShare,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.action_share))
            }
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
