package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.ConsoleLogEntry
import com.example.model.FallbackMode
import com.example.model.LogLevel
import com.example.model.RadarUiState
import com.example.ui.components.CinephileThemeCard
import com.example.ui.components.RadarCard
import com.example.ui.components.RadarPillBadge
import com.example.ui.components.RadarSectionHeader
import com.example.ui.components.ThemeModeSegmentedBar
import com.example.ui.theme.CinephileTheme
import com.example.ui.theme.LocalAdaptiveMetrics
import com.example.ui.theme.LocalRadarPalette
import com.example.ui.theme.RadarTextStyles
import com.example.ui.theme.ThemeMode
import kotlin.math.roundToInt

@Composable
fun ConsoleScreen(
    uiState: RadarUiState,
    onSelectTheme: (CinephileTheme) -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onUpdatePollInterval: (Int) -> Unit,
    onSelectFallbackMode: (FallbackMode) -> Unit,
    onRequestUnrestrictBattery: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onTriggerTestAlert: () -> Unit,
    onResetAlertMemory: () -> Unit,
    onDumpDiagnosticSnapshot: () -> Unit,
    onGetLogsForCopy: () -> String,
    onLogsCopied: () -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRadarPalette.current
    val adaptive = LocalAdaptiveMetrics.current
    val clipboardManager = LocalClipboardManager.current
    val visibleLogs = remember(uiState.consoleLogs) {
        uiState.consoleLogs.asReversed().take(60)
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = adaptive.maxContentWidth)
                .testTag("console_screen_list"),
            contentPadding = PaddingValues(horizontal = adaptive.screenHorizontalPadding, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            // 1. Cinephile Theme Selector Grid + Light / Dark / System
            item(key = "console_theme_card", contentType = "theme_card") {
                RadarCard(modifier = Modifier.padding(bottom = adaptive.itemSpacing)) {
                    RadarSectionHeader(
                        title = "CINEPHILE THEME ENGINE",
                        trailingBadge = "${uiState.cinephileTheme.shortBadge} \u2022 ${uiState.themeMode.label}"
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    ThemeModeSegmentedBar(
                        selectedMode = uiState.themeMode,
                        onSelectMode = onSelectThemeMode
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    val themes = CinephileTheme.entries
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CinephileThemeCard(
                                theme = themes[0],
                                isSelected = uiState.cinephileTheme == themes[0],
                                isDarkPreview = palette.isDark,
                                onSelect = { onSelectTheme(themes[0]) },
                                modifier = Modifier.weight(1f)
                            )
                            CinephileThemeCard(
                                theme = themes[1],
                                isSelected = uiState.cinephileTheme == themes[1],
                                isDarkPreview = palette.isDark,
                                onSelect = { onSelectTheme(themes[1]) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CinephileThemeCard(
                                theme = themes[2],
                                isSelected = uiState.cinephileTheme == themes[2],
                                isDarkPreview = palette.isDark,
                                onSelect = { onSelectTheme(themes[2]) },
                                modifier = Modifier.weight(1f)
                            )
                            CinephileThemeCard(
                                theme = themes[3],
                                isSelected = uiState.cinephileTheme == themes[3],
                                isDarkPreview = palette.isDark,
                                onSelect = { onSelectTheme(themes[3]) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // 2. Polling & Engine Preferences
            item(key = "console_engine_card", contentType = "engine_prefs") {
                RadarCard(modifier = Modifier.padding(bottom = adaptive.itemSpacing)) {
                    RadarSectionHeader(
                        title = "POLLING & ENGINE PREFERENCES",
                        trailingBadge = "${uiState.pollIntervalSeconds}S \u00B1 5S"
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "POLL CADENCE FLOOR",
                                style = RadarTextStyles.kicker,
                                color = palette.textSecondary
                            )
                            Text(
                                text = "Anti-pattern jitter window (\u00B15s) enforced automatically",
                                style = RadarTextStyles.bodySecondary,
                                color = palette.textMuted
                            )
                        }
                        RadarPillBadge(
                            text = "${uiState.pollIntervalSeconds}S",
                            highlighted = true
                        )
                    }

                    Slider(
                        value = uiState.pollIntervalSeconds.toFloat(),
                        onValueChange = { onUpdatePollInterval(it.roundToInt()) },
                        valueRange = 30f..120f,
                        steps = 17,
                        colors = SliderDefaults.colors(
                            thumbColor = palette.accent,
                            activeTrackColor = palette.accent,
                            inactiveTrackColor = palette.surfaceHighest
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("poll_interval_slider")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("30S FLOOR", style = RadarTextStyles.monoCode, color = palette.textMuted)
                        Text("60S", style = RadarTextStyles.monoCode, color = palette.textMuted)
                        Text("90S", style = RadarTextStyles.monoCode, color = palette.textMuted)
                        Text("120S MAX", style = RadarTextStyles.monoCode, color = palette.textMuted)
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(thickness = 1.dp, color = palette.border)
                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "PRIMARY / FALLBACK ROUTING",
                        style = RadarTextStyles.sectionHeader,
                        color = palette.textSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FallbackMode.entries.forEach { mode ->
                            val selected = mode == uiState.fallbackMode
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (selected) palette.accentContainer.copy(alpha = 0.45f)
                                        else palette.surfaceElevated
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) palette.accent else palette.border,
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable { onSelectFallbackMode(mode) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag("fallback_mode_${mode.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (selected) {
                                        Icons.Rounded.RadioButtonChecked
                                    } else {
                                        Icons.Rounded.RadioButtonUnchecked
                                    },
                                    contentDescription = null,
                                    tint = if (selected) palette.accent else palette.textMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = mode.shortLabel,
                                        style = RadarTextStyles.pillBadge,
                                        color = palette.textPrimary
                                    )
                                    Text(
                                        text = mode.description,
                                        style = RadarTextStyles.bodySecondary.copy(fontSize = 11.sp),
                                        color = palette.textSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. System Diagnostics, Foreground Service & Battery Optimization Guardrails
            item(key = "battery_opt_card", contentType = "battery_card") {
                RadarCard(modifier = Modifier.padding(bottom = adaptive.itemSpacing)) {
                    val isUnrestricted = uiState.isBatteryOptimizationIgnored
                    val svc = uiState.serviceStatus

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.surfaceElevated)
                                    .border(
                                        1.dp,
                                        if (isUnrestricted) palette.statusAvailable.copy(alpha = 0.6f) else palette.statusFillingFast.copy(alpha = 0.7f),
                                        RoundedCornerShape(10.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BatteryChargingFull,
                                    contentDescription = null,
                                    tint = if (isUnrestricted) palette.statusAvailable else palette.statusFillingFast,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "SYSTEM DIAGNOSTICS & 24/7 SERVICE",
                                    style = RadarTextStyles.sectionHeader.copy(fontSize = 10.sp),
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = if (isUnrestricted) {
                                        "Battery unrestricted \u2022 Android 14/15 dataSync & Stealth WebView ready."
                                    } else {
                                        "Doze restricted \u2022 Unrestrict battery so OxygenOS/Android keeps 24/7 polling alive."
                                    },
                                    style = RadarTextStyles.bodySecondary,
                                    color = palette.textSecondary
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        RadarPillBadge(
                            text = if (isUnrestricted) "EXEMPT" else "RESTRICTED",
                            highlighted = isUnrestricted
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Telemetry grid
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.surfaceElevated)
                            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DiagnosticMetricRow(
                            label = "FOREGROUND SERVICE",
                            value = if (svc.isServiceRunning) {
                                "ACTIVE (${svc.lastEngineTag} \u2022 ${svc.totalBackgroundPolls} POLLS)"
                            } else {
                                "STANDBY (dataSync READY)"
                            },
                            valueColor = if (svc.isServiceRunning) palette.statusAvailable else palette.textSecondary
                        )
                        DiagnosticMetricRow(
                            label = "COOKIE JAR (CF_CLEARANCE)",
                            value = "${svc.syncedCookieCount} SYNCED COOKIE(S)",
                            valueColor = if (svc.syncedCookieCount > 0) palette.accent else palette.textSecondary
                        )
                        DiagnosticMetricRow(
                            label = "TRACKED WATCH STATE",
                            value = "${uiState.persistedShowCount} SHOWS \u00B7 ${uiState.mutedShowCount} MUTED",
                            valueColor = palette.textPrimary
                        )
                        DiagnosticMetricRow(
                            label = "POST_NOTIFICATIONS",
                            value = if (uiState.hasNotificationPermission) "GRANTED" else "NOT GRANTED",
                            valueColor = if (uiState.hasNotificationPermission) palette.statusAvailable else palette.statusFillingFast
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    if (!isUnrestricted) {
                        Button(
                            onClick = onRequestUnrestrictBattery,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.accent,
                                contentColor = palette.onAccent
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("console_unrestrict_battery_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BatteryChargingFull,
                                contentDescription = stringResource(R.string.cd_unrestrict_battery),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "UNRESTRICT BATTERY (OXYGENOS / ANDROID)",
                                style = RadarTextStyles.pillBadge
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = onRequestUnrestrictBattery,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, palette.borderStrong),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = palette.surfaceElevated,
                                contentColor = palette.textPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .testTag("console_unrestrict_battery_button")
                        ) {
                            Text(
                                text = "BATTERY UNRESTRICTED \u2022 MANAGE EXEMPTION",
                                style = RadarTextStyles.pillBadge
                            )
                        }
                    }

                    if (!uiState.hasNotificationPermission) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onRequestNotificationPermission,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, palette.statusFillingFast.copy(alpha = 0.7f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = palette.surfaceElevated,
                                contentColor = palette.statusFillingFast
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .testTag("console_request_notif_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "GRANT NOTIFICATION PERMISSION (ANDROID 13+)",
                                style = RadarTextStyles.pillBadge
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(thickness = 1.dp, color = palette.border)
                    Spacer(modifier = Modifier.height(10.dp))

                    // Stage 4 Alarm Alert Tester & Reset Alert Memory
                    OutlinedButton(
                        onClick = onTriggerTestAlert,
                        enabled = !uiState.isTestAlertCountdownActive,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            1.dp,
                            if (uiState.isTestAlertCountdownActive) palette.statusFillingFast else palette.accent.copy(alpha = 0.75f)
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = palette.accentContainer.copy(alpha = 0.3f),
                            contentColor = if (uiState.isTestAlertCountdownActive) palette.statusFillingFast else palette.accent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("console_test_alert_button")
                    ) {
                        if (uiState.isTestAlertCountdownActive) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = palette.statusFillingFast,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "LOCK YOUR SCREEN NOW \u2014 FIRING IN 5S...",
                                style = RadarTextStyles.pillBadge
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = stringResource(R.string.cd_test_lock_screen_alert),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "TEST ALERT (5S LOCK SCREEN)",
                                style = RadarTextStyles.pillBadge
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedButton(
                        onClick = onResetAlertMemory,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, palette.borderStrong),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = palette.surfaceElevated,
                            contentColor = palette.textPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("reset_alert_memory_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = stringResource(R.string.cd_reset_alert_memory),
                            tint = palette.statusFillingFast,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "RESET ALERT MEMORY",
                            style = RadarTextStyles.pillBadge
                        )
                    }
                }
            }

            // 4. Virtualized Monospace Live Event Log Viewer (Header + Individual Recycled Rows)
            item(key = "console_log_header", contentType = "log_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                        .background(palette.surface)
                        .border(
                            1.dp,
                            palette.border,
                            RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
                        )
                        .padding(
                            start = adaptive.cardPadding,
                            end = adaptive.cardPadding,
                            top = adaptive.cardPadding,
                            bottom = 10.dp
                        )
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Terminal,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "LIVE POLL & EVENT LOG",
                                style = RadarTextStyles.sectionHeader,
                                color = palette.textSecondary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "${uiState.consoleLogs.size} LINES",
                            style = RadarTextStyles.monoCode,
                            color = palette.textMuted,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val text = onGetLogsForCopy()
                                clipboardManager.setText(AnnotatedString(text))
                                onLogsCopied()
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.6f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = palette.accentContainer.copy(alpha = 0.35f),
                                contentColor = palette.accent
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("copy_console_logs_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = stringResource(R.string.cd_copy_logs),
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "COPY",
                                style = RadarTextStyles.pillBadge,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = onDumpDiagnosticSnapshot,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, palette.borderStrong),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = palette.surfaceElevated,
                                contentColor = palette.textPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier
                                .height(44.dp)
                                .testTag("dump_diagnostic_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Memory,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "DIAG",
                                style = RadarTextStyles.pillBadge,
                                maxLines = 1,
                                softWrap = false
                            )
                        }

                        OutlinedButton(
                            onClick = onClearLogs,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, palette.borderStrong),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = palette.surfaceElevated,
                                contentColor = palette.textSecondary
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier
                                .height(44.dp)
                                .testTag("clear_console_logs_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "CLEAR",
                                style = RadarTextStyles.pillBadge,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            itemsIndexed(
                items = visibleLogs,
                key = { _, entry -> entry.id },
                contentType = { _, _ -> "console_log_row" }
            ) { index, entry ->
                val isFirst = index == 0
                val isLast = index == visibleLogs.lastIndex
                val rowShape = when {
                    isFirst && isLast -> RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)
                    isLast -> RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)
                    else -> RoundedCornerShape(0.dp)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(rowShape)
                        .background(palette.consoleSurface)
                        .padding(
                            start = adaptive.cardPadding,
                            end = adaptive.cardPadding,
                            top = if (isFirst) 12.dp else 4.dp,
                            bottom = if (isLast) 14.dp else 4.dp
                        )
                        .let { mod -> if (isFirst) mod.testTag("console_log_box") else mod }
                ) {
                    ConsoleLogRow(entry = entry)
                }
            }

            item(key = "console_bottom_spacer", contentType = "spacer") {
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }
}

/**
 * High-contrast terminal log renderer.
 * palette.consoleSurface is intentionally dark across ALL 8 palettes (4 Cinephile themes x Light & Dark),
 * so every foreground token uses luminous WCAG-compliant terminal colors regardless of Light/Dark mode.
 */
@Composable
private fun ConsoleLogRow(entry: ConsoleLogEntry) {
    val palette = LocalRadarPalette.current

    val terminalGreen = Color(0xFF4ADE80)
    val terminalAmber = Color(0xFFFBBF24)
    val terminalCyan = Color(0xFF38BDF8)
    val terminalTimestamp = Color(0xFF94A3B8)
    val terminalPrimaryText = Color(0xFFF8FAFC)
    val terminalAccentText = palette.consoleText

    if (entry.level == LogLevel.POLL && !entry.rawPollLine.isNullOrBlank()) {
        val line = entry.rawPollLine
        val isProblem = line.contains("CHALLENGE", ignoreCase = true) ||
            line.contains("BLOCKED", ignoreCase = true) ||
            line.contains("ERROR", ignoreCase = true) ||
            line.contains("| ERR |")
        Text(
            text = line,
            style = RadarTextStyles.monoCode.copy(fontSize = 11.sp),
            color = if (isProblem) terminalAmber else terminalGreen
        )
        return
    }

    val tagColor: Color = when (entry.level) {
        LogLevel.INFO -> terminalCyan
        LogLevel.PARSE -> terminalGreen
        LogLevel.STATE -> terminalAccentText
        LogLevel.WARN -> terminalAmber
        LogLevel.POLL -> terminalGreen
    }

    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = entry.timestamp,
                style = RadarTextStyles.monoLog.copy(fontSize = 10.sp),
                color = terminalTimestamp
            )
            Text(
                text = "[${entry.tag}]",
                style = RadarTextStyles.monoCode.copy(fontSize = 10.sp),
                color = tagColor
            )
        }
        Text(
            text = entry.message,
            style = RadarTextStyles.monoLog,
            color = terminalPrimaryText
        )
    }
}

@Composable
private fun DiagnosticMetricRow(
    label: String,
    value: String,
    valueColor: Color
) {
    val palette = LocalRadarPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = RadarTextStyles.kicker.copy(fontSize = 9.sp),
            color = palette.textMuted
        )
        Text(
            text = value,
            style = RadarTextStyles.monoCode.copy(fontSize = 10.sp),
            color = valueColor
        )
    }
}
