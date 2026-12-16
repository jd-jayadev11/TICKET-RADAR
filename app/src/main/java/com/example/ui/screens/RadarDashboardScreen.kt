package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Theaters
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.MovieSearchHit
import com.example.model.AlertHistoryItem
import com.example.model.BackgroundServiceStatus
import com.example.model.FallbackMode
import com.example.model.RadarUiState
import com.example.model.TheatreVenue
import com.example.ui.components.AutoFitSingleLineText
import com.example.ui.components.DryRunControlCard
import com.example.ui.components.LiveShowMatrixCard
import com.example.ui.components.MovieTargetConfigurationCard
import com.example.ui.components.RadarCard
import com.example.ui.components.RadarPillBadge
import com.example.ui.components.RadarSectionHeader
import com.example.ui.theme.LocalAdaptiveMetrics
import com.example.ui.theme.LocalRadarPalette
import com.example.ui.theme.RadarTextStyles

@Composable
fun RadarDashboardScreen(
    uiState: RadarUiState,
    onToggleRadarArmed: () -> Unit,
    onRequestUnrestrictBattery: () -> Unit,
    onDismissBatteryWarning: () -> Unit,
    onRunSinglePoll: () -> Unit,
    onTriggerTestAlert: () -> Unit,
    onToggleEnrichFromVenuePage: (Boolean) -> Unit,
    onSelectStripDateAndPoll: (String) -> Unit,
    onSelectDryRunDate: (String) -> Unit = {},
    onSearchOrUrlInputChange: (String) -> Unit,
    onSelectSearchHit: (MovieSearchHit) -> Unit,
    onLockDirectManualTarget: (title: String, eventCode: String) -> Unit,
    onResolvedUrlCopied: () -> Unit,
    onFallbackDistrictUrlChange: (String) -> Unit,
    onClearTarget: () -> Unit,
    onMovieNameChange: (String) -> Unit,
    onToggleDate: (String) -> Unit,
    onToggleRuleNewShows: (Boolean) -> Unit,
    onToggleRuleSeatsReopen: (Boolean) -> Unit,
    onToggleRuleDateCitywide: (Boolean) -> Unit,
    onNavigateToVenues: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboardManager = LocalClipboardManager.current
    val adaptive = LocalAdaptiveMetrics.current

    val selectedVenues by remember(uiState.venues) {
        derivedStateOf { uiState.venues.filter { it.isSelected } }
    }
    val selectedDateCount by remember(uiState.movieTarget.selectedDateCodes) {
        derivedStateOf { uiState.movieTarget.selectedDateCodes.size }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = adaptive.maxContentWidth)
        ) {
            // Sticky Armed Status Banner
            ArmedStatusBanner(
                isArmed = uiState.isRadarArmed,
                serviceStatus = uiState.serviceStatus,
                selectedVenueCount = selectedVenues.size,
                selectedDateCount = selectedDateCount,
                pollIntervalSeconds = uiState.pollIntervalSeconds,
                fallbackMode = uiState.fallbackMode,
                onToggleArmed = onToggleRadarArmed
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("radar_dashboard_list"),
                contentPadding = PaddingValues(horizontal = adaptive.screenHorizontalPadding, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(adaptive.itemSpacing)
            ) {
                // 0. Compact Dismissible OnePlus / OxygenOS Battery Guardrail Warning
                if (!uiState.isBatteryOptimizationIgnored && !uiState.isBatteryWarningDismissed) {
                    item(key = "battery_guardrail_warning", contentType = "battery_warning") {
                        CompactBatteryWarningCard(
                            onRequestUnrestrictBattery = onRequestUnrestrictBattery,
                            onDismiss = onDismissBatteryWarning
                        )
                    }
                }

                // 1. Movie Target, In-App Search & Multi-Date Configuration Card
                item(key = "movie_target_card", contentType = "target_card") {
                    MovieTargetConfigurationCard(
                        uiState = uiState,
                        onSearchOrUrlInputChange = onSearchOrUrlInputChange,
                        onSelectSearchHit = onSelectSearchHit,
                        onLockDirectManualTarget = onLockDirectManualTarget,
                        onPasteFromClipboard = {
                            val clipText = clipboardManager.getText()?.text.orEmpty()
                            if (clipText.isNotBlank()) {
                                onSearchOrUrlInputChange(clipText)
                            }
                        },
                        onClearTarget = onClearTarget,
                        onResolvedUrlCopied = onResolvedUrlCopied,
                        onFallbackDistrictUrlChange = onFallbackDistrictUrlChange,
                        onMovieNameChange = onMovieNameChange,
                        onToggleDate = onToggleDate,
                        onSwitchToOpenDate = onSelectStripDateAndPoll,
                        onToggleRuleNewShows = onToggleRuleNewShows,
                        onToggleRuleSeatsReopen = onToggleRuleSeatsReopen,
                        onToggleRuleDateCitywide = onToggleRuleDateCitywide
                    )
                }

                // 2. Dry-Run Single Poll & 5s Lock-Screen Alert Tester Card
                item(key = "dry_run_control_card", contentType = "dry_run_card") {
                    DryRunControlCard(
                        isPolling = uiState.isPollingSingleRun,
                        isTestAlertCountdownActive = uiState.isTestAlertCountdownActive,
                        enrichFromVenuePage = uiState.enrichFromVenuePage,
                        lastSnapshot = uiState.lastPollSnapshot,
                        onRunSinglePoll = onRunSinglePoll,
                        onTriggerTestAlert = onTriggerTestAlert,
                        onToggleEnrich = onToggleEnrichFromVenuePage
                    )
                }

                // 3. Compact Recent Alerts Feed with 1-Tap BOOK Checkout
                if (uiState.recentAlerts.isNotEmpty()) {
                    item(key = "recent_alerts_feed", contentType = "recent_alerts") {
                        RecentAlertsFeedCard(alerts = uiState.recentAlerts)
                    }
                }

                // 4. Live Show Matrix (Stage 2 + 2.5 Real Parsed Output & Unreleased Standby)
                item(key = "live_show_matrix", contentType = "live_matrix") {
                    LiveShowMatrixCard(
                        snapshot = uiState.lastPollSnapshot,
                        dryRunSnapshotsByDate = uiState.dryRunSnapshotsByDate,
                        selectedVenueCount = selectedVenues.size,
                        onSelectStripDateAndPoll = onSelectStripDateAndPoll,
                        onSelectDryRunDate = onSelectDryRunDate
                    )
                }

                // 5. Selected Venues & Format Filter Summary
                item(key = "active_venues_summary", contentType = "venues_summary") {
                    ActiveVenuesSummaryCard(
                        selectedVenues = selectedVenues,
                        formatFilters = uiState.selectedFormatFilters,
                        onManageVenues = onNavigateToVenues
                    )
                }

                item(key = "dashboard_bottom_spacer", contentType = "spacer") {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArmedStatusBanner(
    isArmed: Boolean,
    serviceStatus: BackgroundServiceStatus,
    selectedVenueCount: Int,
    selectedDateCount: Int,
    pollIntervalSeconds: Int,
    fallbackMode: FallbackMode,
    onToggleArmed: () -> Unit
) {
    val palette = LocalRadarPalette.current
    val adaptive = LocalAdaptiveMetrics.current
    val bannerBg by animateColorAsState(
        targetValue = if (isArmed) palette.statusArmedBg else palette.surface,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "armed_banner_bg"
    )
    val bannerBorder by animateColorAsState(
        targetValue = if (isArmed) palette.statusArmedBorder else palette.border,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "armed_banner_border"
    )

    Surface(
        color = bannerBg,
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val center = Offset(size.width * 0.88f, size.height * 0.5f)
                val ringColor = if (isArmed) {
                    palette.accent.copy(alpha = 0.14f)
                } else {
                    palette.textMuted.copy(alpha = 0.07f)
                }
                drawCircle(color = ringColor, radius = size.height * 0.42f, center = center, style = Stroke(1.2f))
                drawCircle(color = ringColor, radius = size.height * 0.72f, center = center, style = Stroke(1.2f))
                drawCircle(color = ringColor, radius = size.height * 1.05f, center = center, style = Stroke(1.2f))
            }
    ) {
        Column {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = adaptive.screenHorizontalPadding, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(if (isArmed) palette.accent else palette.textMuted)
                            )
                            AutoFitSingleLineText(
                                text = if (isArmed) "RADAR ARMED" else "STANDBY",
                                style = RadarTextStyles.appBrand.copy(fontSize = 15.sp),
                                color = if (isArmed) palette.accent else palette.textPrimary,
                                minFontSize = 12.sp,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            val badgeText = when {
                                isArmed && serviceStatus.currentBackoffSeconds > 0 ->
                                    "BACKOFF ${serviceStatus.currentBackoffSeconds}S"
                                isArmed ->
                                    "24/7 ${serviceStatus.lastEngineTag}"
                                else ->
                                    "STAGE 4"
                            }
                            RadarPillBadge(
                                text = badgeText,
                                highlighted = isArmed
                            )
                        }
                        Text(
                            text = if (isArmed && serviceStatus.totalBackgroundPolls > 0) {
                                "$selectedVenueCount VENUES \u2022 ${serviceStatus.lastVerdictLabel} \u2022 NEXT ~${serviceStatus.nextCheckSeconds}S"
                            } else {
                                "$selectedVenueCount VENUES \u2022 $selectedDateCount DATE${if (selectedDateCount == 1) "" else "S"} TARGETED"
                            },
                            style = RadarTextStyles.kicker,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Button(
                        onClick = onToggleArmed,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isArmed) palette.accent else palette.surfaceHighest,
                            contentColor = if (isArmed) palette.onAccent else palette.textPrimary
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (isArmed) palette.accent else palette.borderStrong
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("arm_radar_toggle_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Radar,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isArmed) "DISARM" else "ARM RADAR",
                            style = RadarTextStyles.actionButton,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.surfaceElevated)
                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "${pollIntervalSeconds}S \u00B1 5S",
                            style = RadarTextStyles.monoCode,
                            color = palette.textPrimary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    val primaryBadge = when (fallbackMode) {
                        FallbackMode.DISTRICT_PRIMARY -> "PRIMARY: DISTRICT"
                        else -> "PRIMARY: BMS"
                    }
                    val fallbackBadge = when (fallbackMode) {
                        FallbackMode.BMS_WITH_DISTRICT_FALLBACK -> "FALLBACK: DISTRICT"
                        FallbackMode.DISTRICT_PRIMARY -> "FALLBACK: BMS"
                        FallbackMode.BMS_ONLY -> "DIRECT ONLY"
                    }
                    RadarPillBadge(text = primaryBadge, highlighted = true)
                    RadarPillBadge(text = fallbackBadge, highlighted = false)
                }
            }
            HorizontalDivider(thickness = 1.dp, color = bannerBorder)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveVenuesSummaryCard(
    selectedVenues: List<TheatreVenue>,
    formatFilters: Set<String>,
    onManageVenues: () -> Unit
) {
    val palette = LocalRadarPalette.current
    RadarCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            RadarSectionHeader(
                title = "SELECTED CHENNAI VENUES",
                trailingBadge = "${selectedVenues.size} ARMED",
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (selectedVenues.isEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.surfaceElevated)
                    .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Theaters,
                    contentDescription = null,
                    tint = palette.textMuted,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "No venues selected yet. Pick PVR favorites or Chennai cinemas in Venues.",
                    style = RadarTextStyles.bodySecondary,
                    color = palette.textSecondary
                )
            }
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                selectedVenues.forEach { venue ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.surfaceElevated)
                            .border(1.dp, palette.borderStrong, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = venue.bmsCode,
                            style = RadarTextStyles.monoCode,
                            color = palette.accent
                        )
                        Text(
                            text = venue.name,
                            style = RadarTextStyles.bodySecondary.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = null,
                tint = palette.textMuted,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = "FORMATS:",
                style = RadarTextStyles.kicker,
                color = palette.textMuted
            )
            Text(
                text = formatFilters.joinToString(" \u2022 "),
                style = RadarTextStyles.pillBadge,
                color = palette.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedButton(
            onClick = onManageVenues,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, palette.borderStrong),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = palette.surfaceElevated,
                contentColor = palette.textPrimary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("manage_venues_jump_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Theaters,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "CONFIGURE VENUES & FILTERS",
                style = RadarTextStyles.actionButton,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun CompactBatteryWarningCard(
    onRequestUnrestrictBattery: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalRadarPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surface)
            .border(1.dp, palette.statusFillingFast.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
            .padding(12.dp)
            .testTag("radar_battery_warning_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(palette.statusFillingFast.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BatteryAlert,
                        contentDescription = null,
                        tint = palette.statusFillingFast,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "BACKGROUND BATTERY RESTRICTION DETECTED",
                        style = RadarTextStyles.kicker,
                        color = palette.statusFillingFast
                    )
                    Text(
                        text = "Exempt Show Radar from Doze so 24/7 polling survives overnight on OxygenOS / Android.",
                        style = RadarTextStyles.bodySecondary.copy(fontSize = 11.sp),
                        color = palette.textSecondary
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(36.dp)
                    .testTag("radar_dismiss_battery_warning")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_dismiss_warning),
                    tint = palette.textMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Button(
            onClick = onRequestUnrestrictBattery,
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.statusFillingFast,
                contentColor = palette.onAccent
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .testTag("radar_unrestrict_battery_button")
        ) {
            Text(
                text = "UNRESTRICT BATTERY (OXYGENOS / ANDROID)",
                style = RadarTextStyles.pillBadge,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RecentAlertsFeedCard(
    alerts: List<AlertHistoryItem>
) {
    val palette = LocalRadarPalette.current
    val context = LocalContext.current

    RadarCard(modifier = Modifier.testTag("recent_alerts_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(16.dp)
                )
                RadarSectionHeader(
                    title = "RECENT ALERTS",
                    trailingBadge = "${alerts.size} LOGGED",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            alerts.take(6).forEach { alert ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.surfaceElevated)
                        .border(1.dp, palette.borderStrong, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 9.dp)
                        .testTag("recent_alert_item_${alert.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            RadarPillBadge(
                                text = alert.eventType.badge,
                                highlighted = true
                            )
                            Text(
                                text = alert.timestampLabel,
                                style = RadarTextStyles.monoCode.copy(fontSize = 10.sp),
                                color = palette.textMuted,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        Text(
                            text = "${alert.statusDot} ${alert.title}",
                            style = RadarTextStyles.cardTitle.copy(fontSize = 13.sp),
                            color = palette.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (alert.subtitle.isNotBlank()) {
                            Text(
                                text = alert.subtitle,
                                style = RadarTextStyles.bodySecondary.copy(fontSize = 11.sp),
                                color = palette.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Button(
                        onClick = {
                            runCatching {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(alert.bookUrl))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(intent)
                            }
                        },
                        shape = RoundedCornerShape(9.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = palette.onAccent
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("recent_alert_book_${alert.id}")
                    ) {
                        Text(
                            text = "BOOK",
                            style = RadarTextStyles.pillBadge,
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = stringResource(R.string.cd_book_alert_show),
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }
    }
}
