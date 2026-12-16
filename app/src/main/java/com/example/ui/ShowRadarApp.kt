package com.example.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Theaters
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Theaters
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.RadarTab
import com.example.ui.components.RadarTopBar
import com.example.ui.components.ThemeSwitcherModalSheet
import com.example.ui.screens.ConsoleScreen
import com.example.ui.screens.RadarDashboardScreen
import com.example.ui.screens.VenuesPickerScreen
import com.example.ui.theme.AdaptiveMetrics
import com.example.ui.theme.LocalAdaptiveMetrics
import com.example.ui.theme.LocalRadarPalette
import com.example.ui.theme.RadarTextStyles
import com.example.ui.theme.ShowRadarTheme
import com.example.ui.theme.ThemeMode
import com.example.util.SystemGuardrails
import com.example.viewmodel.RadarViewModel

@Composable
fun ShowRadarApp(
    viewModel: RadarViewModel,
    shareIntentEventCount: Int
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var activeTab by rememberSaveable { mutableStateOf(RadarTab.RADAR) }
    var showThemeSheet by rememberSaveable { mutableStateOf(false) }
    var pendingArmAfterNotif by remember { mutableStateOf(false) }
    var pendingTestAlertAfterNotif by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val shouldArm = pendingArmAfterNotif
        val shouldTestAlert = pendingTestAlertAfterNotif
        pendingArmAfterNotif = false
        pendingTestAlertAfterNotif = false
        viewModel.onNotificationPermissionResult(
            granted = granted,
            armAfter = shouldArm,
            triggerTestAlertAfter = shouldTestAlert
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSystemGuardrails()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val handleArmRadarClick: () -> Unit = {
        val isArming = !uiState.isRadarArmed
        if (isArming &&
            SystemGuardrails.needsRuntimeNotificationPermission() &&
            !SystemGuardrails.hasPostNotificationsPermission(context)
        ) {
            pendingArmAfterNotif = true
            pendingTestAlertAfterNotif = false
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.toggleRadarArmed()
        }
    }

    val handleTriggerTestAlertClick: () -> Unit = {
        if (SystemGuardrails.needsRuntimeNotificationPermission() &&
            !SystemGuardrails.hasPostNotificationsPermission(context)
        ) {
            pendingArmAfterNotif = false
            pendingTestAlertAfterNotif = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.triggerLockScreenTestAlert()
        }
    }

    val handleRequestUnrestrictBattery: () -> Unit = {
        SystemGuardrails.launchUnrestrictBatterySettings(context)
    }

    val handleRequestNotificationPermission: () -> Unit = {
        if (SystemGuardrails.needsRuntimeNotificationPermission()) {
            pendingArmAfterNotif = false
            pendingTestAlertAfterNotif = false
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(shareIntentEventCount) {
        if (shareIntentEventCount > 0) {
            activeTab = RadarTab.RADAR
        }
    }

    LaunchedEffect(uiState.transientBannerMessage) {
        val message = uiState.transientBannerMessage
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short
            )
            viewModel.dismissBannerMessage()
        }
    }

    BackHandler(enabled = activeTab != RadarTab.RADAR) {
        activeTab = RadarTab.RADAR
    }

    ShowRadarTheme(
        cinephileTheme = uiState.cinephileTheme,
        themeMode = uiState.themeMode
    ) {
        val palette = LocalRadarPalette.current

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val fontScale = LocalDensity.current.fontScale
            val adaptive = remember(maxWidth, fontScale) {
                AdaptiveMetrics.forWidth(maxWidth, fontScale)
            }
            val useNavRail = adaptive.isExpanded

            CompositionLocalProvider(LocalAdaptiveMetrics provides adaptive) {
                Scaffold(
                    containerColor = palette.background,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    topBar = {
                        RadarTopBar(
                            isArmed = uiState.isRadarArmed,
                            activeTheme = uiState.cinephileTheme,
                            themeMode = uiState.themeMode,
                            onQuickToggleDarkLight = {
                                val nextMode = if (palette.isDark) ThemeMode.LIGHT else ThemeMode.DARK
                                viewModel.selectThemeMode(nextMode)
                            },
                            onOpenThemeSheet = { showThemeSheet = true }
                        )
                    },
                bottomBar = {
                    if (!useNavRail) {
                        ShowRadarBottomBar(
                            activeTab = activeTab,
                            onSelectTab = { activeTab = it }
                        )
                    }
                },
                snackbarHost = {
                    SnackbarHost(hostState = snackbarHostState) { data ->
                        Snackbar(
                            containerColor = palette.surfaceHighest,
                            contentColor = palette.textPrimary,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = data.visuals.message,
                                style = RadarTextStyles.pillBadge,
                                color = palette.accent
                            )
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavRail) {
                        ShowRadarNavRail(
                            activeTab = activeTab,
                            onSelectTab = { activeTab = it }
                        )
                        VerticalDivider(thickness = 1.dp, color = palette.border)
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        when (activeTab) {
                            RadarTab.RADAR -> RadarDashboardScreen(
                                uiState = uiState,
                                onToggleRadarArmed = handleArmRadarClick,
                                onRequestUnrestrictBattery = handleRequestUnrestrictBattery,
                                onDismissBatteryWarning = viewModel::dismissBatteryWarning,
                                onRunSinglePoll = viewModel::runSinglePollDryRun,
                                onTriggerTestAlert = handleTriggerTestAlertClick,
                                onToggleEnrichFromVenuePage = viewModel::toggleEnrichFromVenuePage,
                                onSelectStripDateAndPoll = viewModel::selectSingleDateAndPoll,
                                onSelectDryRunDate = viewModel::selectDryRunSnapshotDate,
                                onSearchOrUrlInputChange = viewModel::onSearchOrUrlInputChange,
                                onSelectSearchHit = viewModel::selectMovieSearchHit,
                                onLockDirectManualTarget = viewModel::lockDirectManualTarget,
                                onResolvedUrlCopied = viewModel::notifyResolvedUrlCopied,
                                onFallbackDistrictUrlChange = viewModel::updateFallbackDistrictUrl,
                                onClearTarget = viewModel::clearMovieTarget,
                                onMovieNameChange = viewModel::updateMovieName,
                                onToggleDate = viewModel::toggleDateSelection,
                                onToggleRuleNewShows = viewModel::toggleRuleNewShows,
                                onToggleRuleSeatsReopen = viewModel::toggleRuleSeatsReopen,
                                onToggleRuleDateCitywide = viewModel::toggleRuleDateOpensCitywide,
                                onNavigateToVenues = { activeTab = RadarTab.VENUES }
                            )

                            RadarTab.VENUES -> VenuesPickerScreen(
                                uiState = uiState,
                                onToggleVenueSelection = viewModel::toggleVenueSelection,
                                onToggleVenueFavorite = viewModel::toggleVenueFavorite,
                                onSelectAllFavorites = viewModel::selectAllFavoriteVenues,
                                onClearSelectedVenues = viewModel::clearAllSelectedVenues,
                                onToggleFormatFilter = viewModel::toggleGlobalFormatFilter,
                                onSaveVenueKeywords = viewModel::updateVenueCustomKeywords,
                                onAddCustomVenue = viewModel::addCustomVenue,
                                onSyncLiveDirectory = viewModel::syncLiveChennaiDirectory
                            )

                            RadarTab.CONSOLE -> ConsoleScreen(
                                uiState = uiState,
                                onSelectTheme = viewModel::selectCinephileTheme,
                                onSelectThemeMode = viewModel::selectThemeMode,
                                onUpdatePollInterval = viewModel::updatePollIntervalSeconds,
                                onSelectFallbackMode = viewModel::selectFallbackMode,
                                onRequestUnrestrictBattery = handleRequestUnrestrictBattery,
                                onRequestNotificationPermission = handleRequestNotificationPermission,
                                onTriggerTestAlert = handleTriggerTestAlertClick,
                                onResetAlertMemory = viewModel::resetAlertMemory,
                                onDumpDiagnosticSnapshot = viewModel::emitDiagnosticSnapshot,
                                onGetLogsForCopy = viewModel::formatAllLogsForCopy,
                                onLogsCopied = viewModel::notifyLogsCopied,
                                onClearLogs = viewModel::clearConsoleLogs
                            )
                        }
                    }
                }
            }

                if (showThemeSheet) {
                    ThemeSwitcherModalSheet(
                        activeTheme = uiState.cinephileTheme,
                        activeMode = uiState.themeMode,
                        onSelectTheme = viewModel::selectCinephileTheme,
                        onSelectMode = viewModel::selectThemeMode,
                        onDismiss = { showThemeSheet = false }
                    )
                }
            }
        }
    }
}

@Composable
private fun ShowRadarBottomBar(
    activeTab: RadarTab,
    onSelectTab: (RadarTab) -> Unit
) {
    val palette = LocalRadarPalette.current
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = 1.dp, color = palette.border)
        NavigationBar(
            containerColor = palette.surface,
            contentColor = palette.textPrimary,
            tonalElevation = 0.dp,
            windowInsets = NavigationBarDefaults.windowInsets
        ) {
            RadarTab.entries.forEach { tab ->
                val selected = tab == activeTab
                NavigationBarItem(
                    selected = selected,
                    onClick = { onSelectTab(tab) },
                    icon = {
                        Icon(
                            imageVector = tabIcon(tab, selected),
                            contentDescription = tab.label,
                            modifier = Modifier.size(22.dp)
                        )
                    },
                    label = {
                        Text(
                            text = tab.label,
                            style = RadarTextStyles.kicker,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = palette.accent,
                        selectedTextColor = palette.accent,
                        indicatorColor = palette.accentContainer,
                        unselectedIconColor = palette.textMuted,
                        unselectedTextColor = palette.textMuted
                    ),
                    modifier = Modifier.testTag("nav_tab_${tab.route}")
                )
            }
        }
    }
}

@Composable
private fun ShowRadarNavRail(
    activeTab: RadarTab,
    onSelectTab: (RadarTab) -> Unit
) {
    val palette = LocalRadarPalette.current
    NavigationRail(
        containerColor = palette.surface,
        contentColor = palette.textPrimary,
        modifier = Modifier
            .fillMaxHeight()
            .navigationBarsPadding()
    ) {
        RadarTab.entries.forEach { tab ->
            val selected = tab == activeTab
            NavigationRailItem(
                selected = selected,
                onClick = { onSelectTab(tab) },
                icon = {
                    Icon(
                        imageVector = tabIcon(tab, selected),
                        contentDescription = tab.label,
                        modifier = Modifier.size(22.dp)
                    )
                },
                label = {
                    Text(
                        text = tab.label,
                        style = RadarTextStyles.kicker
                    )
                },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = palette.accent,
                    selectedTextColor = palette.accent,
                    indicatorColor = palette.accentContainer,
                    unselectedIconColor = palette.textMuted,
                    unselectedTextColor = palette.textMuted
                ),
                modifier = Modifier.testTag("nav_rail_${tab.route}")
            )
        }
    }
}

private fun tabIcon(tab: RadarTab, selected: Boolean): ImageVector = when (tab) {
    RadarTab.RADAR -> if (selected) Icons.Rounded.Radar else Icons.Outlined.Radar
    RadarTab.VENUES -> if (selected) Icons.Rounded.Theaters else Icons.Outlined.Theaters
    RadarTab.CONSOLE -> if (selected) Icons.Rounded.Terminal else Icons.Outlined.Terminal
}
