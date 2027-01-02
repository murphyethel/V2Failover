package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.ui.screens.ArchiveScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.screens.MonitorScreen
import com.example.ui.screens.ServersScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplitTunnelSheet

enum class AppDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    MONITOR("monitor", R.string.nav_monitor, Icons.Filled.Radar, Icons.Outlined.Radar, "nav_monitor"),
    SERVERS("servers", R.string.nav_servers, Icons.Filled.Dns, Icons.Outlined.Dns, "nav_servers"),
    ARCHIVE("archive", R.string.nav_archive, Icons.Filled.Inventory2, Icons.Outlined.Inventory2, "nav_archive"),
    LOGS("logs", R.string.nav_logs, Icons.Filled.History, Icons.Outlined.History, "nav_logs"),
    SETTINGS("settings", R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings, "nav_settings")
}

@Composable
fun MainScreen(viewModel: AppViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: AppDestination.MONITOR.route
    val snackbarHostState = remember { SnackbarHostState() }
    var showSplitTunnel by remember { mutableStateOf(false) }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Service works even if user declines notification prompt on Android 13+; start gracefully
        viewModel.toggleMonitorService(context)
    }

    val vpnPrepareLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.startVpn(context)
        } else {
            viewModel.showMessage("Доступ к VPN отклонён")
        }
    }

    val handleToggleVpn = {
        if (state.runtime.isVpnRunning) {
            viewModel.stopVpn(context)
        } else if (state.activeServer == null) {
            viewModel.showMessage("Сначала добавьте хотя бы один Custom сервер")
        } else {
            val prepIntent = VpnService.prepare(context)
            if (prepIntent != null) {
                vpnPrepareLauncher.launch(prepIntent)
            } else {
                viewModel.startVpn(context)
            }
        }
    }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeSnackbar()
    }

    val navigateTo: (AppDestination) -> Unit = { dest ->
        navController.navigate(dest.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    val handleToggleService = {
        if (!state.runtime.isServiceRunning && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                viewModel.toggleMonitorService(context)
            } else {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            viewModel.toggleMonitorService(context)
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        AppDestination.entries.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(dest) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(dest.labelRes),
                                        maxLines = 1
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        AppDestination.entries.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes), maxLines = 1) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = AppDestination.MONITOR.route,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 760.dp)
                    ) {
                        composable(AppDestination.MONITOR.route) {
                            MonitorScreen(
                                state = state,
                                onCheckNow = viewModel::runProbeNow,
                                onScanAll = { viewModel.scanAllServers(context) },
                                onScanGeminiAll = { viewModel.scanGeminiAllServers(context) },
                                onStopScan = viewModel::stopScan,
                                onSelectBestGemini = { viewModel.selectBestGeminiServer(context) },
                                onToggleRequireGemini = viewModel::toggleRequireGemini,
                                onToggleAutoSwitch = viewModel::toggleAutoSwitch,
                                onToggleVpn = handleToggleVpn,
                                onToggleService = handleToggleService,
                                onLoadSample = viewModel::loadUserSample,
                                onOpenServers = { navigateTo(AppDestination.SERVERS) },
                                onOpenSplitTunnel = { showSplitTunnel = true },
                                onSelectServer = { server -> viewModel.setActiveServer(server, context) },
                                onInspectPatch = { server ->
                                    viewModel.openPatchInspector(server)
                                    navigateTo(AppDestination.SERVERS)
                                },
                                onToggleFavorite = viewModel::toggleFavorite,
                                onRefreshExitInfo = viewModel::refreshExitInfo
                            )
                        }
                        composable(AppDestination.SERVERS.route) {
                            ServersScreen(
                                state = state,
                                onScanAll = { targets -> viewModel.scanAllServers(context, targets) },
                                onScanService = { service, targets -> viewModel.scanAllByService(context, service, targets) },
                                onProbeServer = { server -> viewModel.probeServer(context, server) },
                                onStopScan = viewModel::stopScan,
                                onSelectBestGemini = { viewModel.selectBestGeminiServer(context) },
                                onRefreshSubscriptions = { viewModel.refreshAllSubscriptions(context) },
                                onRefreshSubscription = { sub -> viewModel.refreshSingleSubscription(context, sub) },
                                onUpdateSubscription = viewModel::updateSubscription,
                                onDeleteSubscription = { sub -> viewModel.deleteSubscription(context, sub) },
                                onUpdateSubscriptionAutoUpdate = viewModel::updateSubscriptionAutoUpdate,
                                onToggleFavorite = viewModel::toggleFavorite,
                                onImportText = viewModel::importFromText,
                                onImportUrl = viewModel::importFromUrl,
                                onImportFile = { uri -> viewModel.importFromUri(context, uri) },
                                onLoadSample = viewModel::loadUserSample,
                                onSetActive = { server -> viewModel.setActiveServer(server, context) },
                                onInspectPatch = viewModel::openPatchInspector,
                                onDismissPatch = viewModel::dismissPatchInspector,
                                onUnban = viewModel::unbanServer,
                                onDelete = viewModel::deleteServer,
                                onShowMessage = viewModel::showMessage
                            )
                        }
                        composable(AppDestination.ARCHIVE.route) {
                            ArchiveScreen(
                                state = state,
                                onScanArchive = { targets -> viewModel.scanAllServers(context, targets) },
                                onStopScan = viewModel::stopScan,
                                onProbeServer = { server -> viewModel.probeServer(context, server) },
                                onSetActive = { server -> viewModel.setActiveServer(server, context) },
                                onToggleFavorite = viewModel::toggleFavorite,
                                onTogglePinned = viewModel::toggleArchivePinned,
                                onDeleteServer = viewModel::deleteServer,
                                onClearUnpinned = viewModel::clearUnpinnedArchive
                            )
                        }
                        composable(AppDestination.LOGS.route) {
                            LogsScreen(
                                logs = state.logs,
                                onClearLogs = viewModel::clearLogs
                            )
                        }
                        composable(AppDestination.SETTINGS.route) {
                            SettingsScreen(
                                settings = state.settings,
                                onOpenSplitTunnel = { showSplitTunnel = true },
                                onSave = viewModel::updateSettings,
                                onShowMessage = viewModel::showMessage,
                                standbyActiveCount = state.runtime.standbyActiveCount,
                                standbyLastCheckedMs = state.runtime.standbyLastCheckedMs,
                                archiveActiveSlotsCount = state.runtime.archiveActiveSlotsCount,
                                archiveLastCheckedMs = state.runtime.archiveLastCheckedMs,
                                subscriptionsCount = state.subscriptions.size,
                                serversCount = state.servers.count { !it.isArchived },
                                archivedCount = state.servers.count { it.isArchived },
                                isBackupBusy = state.isBackupBusy,
                                pendingBackup = state.pendingBackup,
                                onExportBackup = { uri -> viewModel.exportBackupToUri(context, uri) },
                                onLoadBackup = { uri -> viewModel.loadBackupFromUri(context, uri) },
                                onConfirmRestoreBackup = { mode, applySettings ->
                                    viewModel.confirmRestoreBackup(context, mode, applySettings)
                                },
                                onDismissPendingBackup = viewModel::dismissPendingBackup,
                                updateState = state.updateState,
                                onCheckForUpdate = { repoUrl -> viewModel.checkForAppUpdate(repoUrl) },
                                onUpdateSubscriptionAutoUpdate = viewModel::updateSubscriptionAutoUpdate
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSplitTunnel) {
        SplitTunnelSheet(
            initialMode = state.settings.splitTunnelMode,
            initialPackages = state.settings.splitTunnelPackages,
            onDismiss = { showSplitTunnel = false },
            onSave = { mode, pkgs ->
                viewModel.saveSplitTunnel(mode, pkgs, context)
                showSplitTunnel = false
            }
        )
    }
}
