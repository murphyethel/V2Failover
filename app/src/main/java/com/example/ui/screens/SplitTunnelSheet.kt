package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.InstalledAppItem
import com.example.core.InstalledAppsProvider
import com.example.data.prefs.SplitTunnelMode
import com.example.ui.components.StatusPill
import com.example.ui.components.StatusTone
import com.example.ui.theme.JetBrainsMonoFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SplitTunnelSheet(
    initialMode: SplitTunnelMode,
    initialPackages: Set<String>,
    onDismiss: () -> Unit,
    onSave: (SplitTunnelMode, Set<String>) -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var mode by remember { mutableStateOf(initialMode) }
    var selected by remember { mutableStateOf(initialPackages) }
    var apps by remember { mutableStateOf<List<InstalledAppItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var showSystemApps by remember { mutableStateOf(false) }
    var showSelectedOnly by remember { mutableStateOf(false) }
    var manualPkg by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        apps = InstalledAppsProvider.loadLaunchableApps(context)
        isLoading = false
    }

    // Also include manually added packages that might not have launcher icons
    val knownPackages = remember(apps) { apps.map { it.packageName }.toSet() }
    val manualItems = remember(selected, knownPackages) {
        selected.filter { it !in knownPackages }
            .sorted()
            .map { InstalledAppItem(it, it, isSystemApp = false, iconBitmap = null) }
    }

    val filteredApps = remember(apps, manualItems, query, showSystemApps, showSelectedOnly, selected) {
        val q = query.trim().lowercase()
        (manualItems + apps)
            .filter { item ->
                val isPicked = item.packageName in selected
                if (showSelectedOnly && !isPicked) return@filter false
                if (!showSystemApps && item.isSystemApp && !isPicked) return@filter false
                if (q.isNotEmpty()) {
                    item.label.lowercase().contains(q) || item.packageName.lowercase().contains(q)
                } else {
                    true
                }
            }
            .sortedWith(
                compareByDescending<InstalledAppItem> { it.packageName in selected }
                    .thenBy { it.label.lowercase() }
            )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Apps,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Приложения: VPN / напрямую",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "Закрыть")
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = when (mode) {
                    SplitTunnelMode.ALL -> "Весь трафик других приложений идёт через VPN (само V2Failover всегда напрямую)."
                    SplitTunnelMode.BYPASS_SELECTED -> "Выбранные приложения работают напрямую без VPN, остальные — через VPN."
                    SplitTunnelMode.VPN_ONLY_SELECTED -> "Через VPN работают ТОЛЬКО выбранные приложения, остальные — напрямую."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = mode == SplitTunnelMode.ALL,
                    onClick = { mode = SplitTunnelMode.ALL },
                    label = { Text("Все через VPN") },
                    modifier = Modifier.height(48.dp).testTag("split_mode_all")
                )
                FilterChip(
                    selected = mode == SplitTunnelMode.BYPASS_SELECTED,
                    onClick = { mode = SplitTunnelMode.BYPASS_SELECTED },
                    label = { Text("Напрямую выбранные") },
                    modifier = Modifier.height(48.dp).testTag("split_mode_bypass")
                )
                FilterChip(
                    selected = mode == SplitTunnelMode.VPN_ONLY_SELECTED,
                    onClick = { mode = SplitTunnelMode.VPN_ONLY_SELECTED },
                    label = { Text("Через VPN выбранные") },
                    modifier = Modifier.height(48.dp).testTag("split_mode_only")
                )
            }

            if (mode != SplitTunnelMode.ALL) {
                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Поиск по названию или пакету…") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Очистить поиск")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("split_search_input")
                )

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = showSelectedOnly,
                        onClick = { showSelectedOnly = !showSelectedOnly },
                        label = { Text("Выбранные (${selected.size})") },
                        modifier = Modifier.height(48.dp)
                    )
                    FilterChip(
                        selected = showSystemApps,
                        onClick = { showSystemApps = !showSystemApps },
                        label = { Text("Системные") },
                        modifier = Modifier.height(48.dp)
                    )
                    if (selected.isNotEmpty()) {
                        TextButton(
                            onClick = { selected = emptySet() },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Сбросить")
                        }
                    }
                }

                // Manual package name input for background apps without launcher icon
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = manualPkg,
                        onValueChange = { manualPkg = it.trim() },
                        placeholder = { Text("Пакет вручную (com.example.app)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = {
                            val clean = manualPkg.trim()
                            if (clean.contains(".") && !clean.contains(" ")) {
                                selected = selected + clean
                                manualPkg = ""
                            }
                        },
                        enabled = manualPkg.contains("."),
                        modifier = Modifier.height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (isLoading) {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(bottom = 12.dp)
                    ) {
                        items(filteredApps, key = { it.packageName }) { app ->
                            val isChecked = app.packageName in selected
                            val goesViaVpn = when (mode) {
                                SplitTunnelMode.ALL -> true
                                SplitTunnelMode.BYPASS_SELECTED -> !isChecked
                                SplitTunnelMode.VPN_ONLY_SELECTED -> isChecked
                            }
                            SplitAppRow(
                                app = app,
                                isChecked = isChecked,
                                goesViaVpn = goesViaVpn,
                                onToggle = {
                                    selected = if (isChecked) {
                                        selected - app.packageName
                                    } else {
                                        selected + app.packageName
                                    }
                                }
                            )
                        }
                        if (filteredApps.isEmpty()) {
                            item {
                                Text(
                                    text = "Приложения не найдены. Измените запрос или включите «Системные».",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 24.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(10.dp))

            Button(
                onClick = { onSave(mode, selected) },
                enabled = mode != SplitTunnelMode.VPN_ONLY_SELECTED || selected.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("split_save_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    text = when (mode) {
                        SplitTunnelMode.ALL -> "Сохранить (все через VPN)"
                        SplitTunnelMode.BYPASS_SELECTED -> "Сохранить (напрямую: ${selected.size})"
                        SplitTunnelMode.VPN_ONLY_SELECTED -> {
                            if (selected.isEmpty()) "Выберите хотя бы 1 приложение"
                            else "Сохранить (через VPN: ${selected.size})"
                        }
                    }
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SplitAppRow(
    app: InstalledAppItem,
    isChecked: Boolean,
    goesViaVpn: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onToggle),
        shape = RoundedCornerShape(14.dp),
        color = if (isChecked) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isChecked) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (app.iconBitmap != null) {
                val imgBmp = remember(app.packageName, app.iconBitmap) { app.iconBitmap.asImageBitmap() }
                Image(
                    bitmap = imgBmp,
                    contentDescription = app.label,
                    modifier = Modifier.size(36.dp).clip(RoundedCornerShape(9.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Android,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            StatusPill(
                label = if (goesViaVpn) "VPN" else "ПРЯМО",
                tone = if (goesViaVpn) StatusTone.OK else StatusTone.INFO,
                showDot = false
            )

            Checkbox(
                checked = isChecked,
                onCheckedChange = { onToggle() }
            )
        }
    }
}
