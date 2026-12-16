package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Theaters
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.engine.AlertDiffEngine
import com.example.model.LivePollSnapshot
import com.example.model.MatchedShowItem
import com.example.model.MatchedVenueGroup
import com.example.network.FetchVerdict
import com.example.ui.theme.LocalRadarPalette
import com.example.ui.theme.RadarTextStyles

@Composable
fun DryRunControlCard(
    isPolling: Boolean,
    isTestAlertCountdownActive: Boolean,
    enrichFromVenuePage: Boolean,
    lastSnapshot: LivePollSnapshot?,
    onRunSinglePoll: () -> Unit,
    onTriggerTestAlert: () -> Unit,
    onToggleEnrich: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRadarPalette.current

    RadarCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            RadarSectionHeader(
                title = "POLLING & LOCK-SCREEN ALERT TESTER",
                trailingBadge = lastSnapshot?.engineLabel ?: "DRY-RUN SAFE",
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Button(
            onClick = onRunSinglePoll,
            enabled = !isPolling,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.accent,
                contentColor = palette.onAccent,
                disabledContainerColor = palette.accent.copy(alpha = 0.45f),
                disabledContentColor = palette.onAccent
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("run_single_poll_button")
        ) {
            if (isPolling) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = palette.onAccent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "POLLING LIVE SSR JSON...",
                    style = RadarTextStyles.actionButton,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.cd_run_single_poll),
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "RUN SINGLE POLL (DRY RUN)",
                    style = RadarTextStyles.actionButton,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        OutlinedButton(
            onClick = onTriggerTestAlert,
            enabled = !isTestAlertCountdownActive,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(
                1.dp,
                if (isTestAlertCountdownActive) palette.statusFillingFast else palette.accent.copy(alpha = 0.7f)
            ),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = palette.accentContainer.copy(alpha = 0.28f),
                contentColor = if (isTestAlertCountdownActive) palette.statusFillingFast else palette.accent
            ),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("radar_test_alert_button")
        ) {
            if (isTestAlertCountdownActive) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = palette.statusFillingFast,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "LOCK SCREEN \u2014 FIRING IN 5S...",
                    style = RadarTextStyles.pillBadge,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = stringResource(R.string.cd_test_lock_screen_alert),
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "TEST ALERT (5S LOCK SCREEN)",
                    style = RadarTextStyles.actionButton,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Engine Verdict Telemetry Strip
        if (lastSnapshot != null) {
            Spacer(modifier = Modifier.height(10.dp))
            val verdictColor = when (lastSnapshot.verdict) {
                FetchVerdict.Ok -> palette.statusAvailable
                is FetchVerdict.Challenge, FetchVerdict.Blocked -> palette.statusFillingFast
                else -> palette.textSecondary
            }
            val codePrefix = lastSnapshot.httpCode?.toString() ?: "ERR"
            val verdictSummary =
                "$codePrefix ${lastSnapshot.verdict.shortLabel} \u00B7 ${lastSnapshot.payloadFormatted} \u00B7 ${lastSnapshot.latencyMs} MS"

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.surfaceElevated)
                    .border(1.dp, verdictColor.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("poll_verdict_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = verdictColor,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = verdictSummary,
                        style = RadarTextStyles.monoCode,
                        color = verdictColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = lastSnapshot.polledAtLabel,
                    style = RadarTextStyles.monoCode.copy(fontSize = 10.sp),
                    color = palette.textMuted
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(thickness = 1.dp, color = palette.border)
        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { onToggleEnrich(!enrichFromVenuePage) }
                .padding(vertical = 4.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "ENRICH FROM VENUE PAGE",
                    style = RadarTextStyles.pillBadge,
                    color = palette.textPrimary
                )
                Text(
                    text = "Fetch auditorium ScreenName & \u20B9 seat-tier pricing for matched venues",
                    style = RadarTextStyles.bodySecondary.copy(fontSize = 11.sp),
                    color = palette.textMuted
                )
            }
            Switch(
                checked = enrichFromVenuePage,
                onCheckedChange = onToggleEnrich,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.onAccent,
                    checkedTrackColor = palette.accent,
                    uncheckedThumbColor = palette.textSecondary,
                    uncheckedTrackColor = palette.surfaceHighest,
                    uncheckedBorderColor = palette.borderStrong
                ),
                modifier = Modifier.testTag("enrich_venue_page_switch")
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveShowMatrixCard(
    snapshot: LivePollSnapshot?,
    dryRunSnapshotsByDate: Map<String, LivePollSnapshot> = emptyMap(),
    selectedVenueCount: Int,
    onSelectStripDateAndPoll: (String) -> Unit,
    onSelectDryRunDate: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = LocalRadarPalette.current
    val context = LocalContext.current

    RadarCard(modifier = modifier.testTag("live_show_matrix_card")) {
        RadarSectionHeader(
            title = "LIVE SHOW MATRIX",
            trailingBadge = when {
                snapshot == null -> "READY"
                snapshot.errorMessage != null -> snapshot.verdict.shortLabel
                !snapshot.bookingsOpenCitywide -> "STANDBY"
                !snapshot.dateOpen -> "DATE CLOSED"
                else -> "${snapshot.totalMatchedShows} MATCHED"
            }
        )

        Spacer(modifier = Modifier.height(10.dp))
        StatusLegendRow()

        if (dryRunSnapshotsByDate.size > 1) {
            Spacer(modifier = Modifier.height(10.dp))
            val sortedEntries = dryRunSnapshotsByDate.entries.sortedBy { it.key }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dry_run_date_tabs_row")
            ) {
                items(
                    items = sortedEntries,
                    key = { it.key }
                ) { (dateCode, dateSnap) ->
                    val isActiveTab = snapshot?.targetDateCode == dateCode
                    val shortDate = AlertDiffEngine.formatDateLabel(dateCode)
                    val tabBadge = when {
                        dateSnap.errorMessage != null -> "ERR"
                        !dateSnap.bookingsOpenCitywide -> "WAIT"
                        !dateSnap.dateOpen -> "CLOSED"
                        else -> "${dateSnap.totalMatchedShows} SHOWS"
                    }
                    Surface(
                        onClick = { onSelectDryRunDate(dateCode) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isActiveTab) palette.accentContainer else palette.surfaceElevated,
                        border = BorderStroke(
                            width = if (isActiveTab) 1.5.dp else 1.dp,
                            color = if (isActiveTab) palette.accent else palette.borderStrong
                        ),
                        modifier = Modifier.testTag("dry_run_date_tab_$dateCode")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = shortDate,
                                style = RadarTextStyles.kicker.copy(fontSize = 9.sp),
                                color = if (isActiveTab) palette.accent else palette.textPrimary,
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                text = tabBadge,
                                style = RadarTextStyles.monoCode.copy(fontSize = 9.sp),
                                color = if (dateSnap.totalMatchedShows > 0) palette.statusAvailable else palette.textMuted,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        when {
            snapshot == null -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.surfaceElevated)
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.EventAvailable,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "NO LIVE SNAPSHOT YET",
                            style = RadarTextStyles.sectionHeader.copy(fontSize = 11.sp),
                            color = palette.textPrimary
                        )
                    }
                    Text(
                        text = "Search any running or upcoming movie below (or share from the BookMyShow / District app), then tap RUN SINGLE POLL (DRY RUN) to verify showtimes or standby watch status.",
                        style = RadarTextStyles.bodySecondary,
                        color = palette.textSecondary
                    )
                }
            }

            snapshot.errorMessage != null -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.surfaceElevated)
                        .border(1.dp, palette.statusFillingFast.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = palette.statusFillingFast,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "POLL DIAGNOSTIC \u2022 ${snapshot.verdict.shortLabel}",
                            style = RadarTextStyles.sectionHeader.copy(fontSize = 11.sp),
                            color = palette.statusFillingFast
                        )
                    }
                    Text(
                        text = snapshot.errorMessage,
                        style = RadarTextStyles.bodySecondary,
                        color = palette.textPrimary
                    )
                }
            }

            !snapshot.bookingsOpenCitywide -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accentContainer.copy(alpha = if (palette.isDark) 0.42f else 0.55f))
                        .border(1.dp, palette.accent.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                        .padding(14.dp)
                        .testTag("bookings_not_open_banner"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "BOOKINGS NOT OPEN IN CHENNAI YET \u2014 READY TO WATCH",
                            style = RadarTextStyles.sectionHeader.copy(fontSize = 11.sp),
                            color = palette.accent
                        )
                    }
                    Text(
                        text = "Verified HTTP ${snapshot.httpCode ?: 200} (${snapshot.payloadFormatted}) with zero WAF blocks. BookMyShow has not opened ticket sales for this title yet; the moment tickets go live, this exact synthesized /buytickets/ URL will automatically populate Chennai showtimes.",
                        style = RadarTextStyles.bodySecondary,
                        color = palette.textPrimary
                    )
                    RadarPillBadge(
                        text = snapshot.statusNote ?: "BOOKINGS NOT OPEN YET \u2014 WATCHING",
                        highlighted = true
                    )
                }
            }

            !snapshot.dateOpen -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.surfaceElevated)
                        .border(1.dp, palette.statusFillingFast.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CalendarMonth,
                            contentDescription = null,
                            tint = palette.statusFillingFast,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "DATE NOT OPEN YET (${snapshot.targetDateCode})",
                            style = RadarTextStyles.sectionHeader.copy(fontSize = 11.sp),
                            color = palette.statusFillingFast
                        )
                    }

                    Text(
                        text = "Page returned date ${snapshot.pageDate.ifBlank { "unknown" }} with ${snapshot.totalVenuesOnPage} venues. Tap any currently open date detected in BookMyShow's strip to dry-run it immediately:",
                        style = RadarTextStyles.bodySecondary,
                        color = palette.textSecondary
                    )

                    if (snapshot.stripDates.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            snapshot.stripDates.forEach { openDate ->
                                Surface(
                                    onClick = { onSelectStripDateAndPoll(openDate) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = palette.accentContainer.copy(alpha = 0.55f),
                                    border = BorderStroke(1.dp, palette.accent),
                                    modifier = Modifier.testTag("strip_date_chip_$openDate")
                                ) {
                                    Text(
                                        text = openDate,
                                        style = RadarTextStyles.monoCode,
                                        color = palette.accent,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "No open dates detected in topStickyWidgets date strip.",
                            style = RadarTextStyles.monoCode,
                            color = palette.textMuted
                        )
                    }
                }
            }

            snapshot.matchedVenueGroups.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.surfaceElevated)
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Theaters,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "DATE OPEN \u2022 0 SELECTED VENUES LISTED YET",
                            style = RadarTextStyles.sectionHeader.copy(fontSize = 11.sp),
                            color = palette.textPrimary
                        )
                    }
                    Text(
                        text = "Detected ${snapshot.totalVenuesOnPage} Chennai cinemas and ${snapshot.totalShowsOnDate} shows on ${snapshot.targetDateCode}, but none of your $selectedVenueCount selected venue(s) appeared on this page yet.",
                        style = RadarTextStyles.bodySecondary,
                        color = palette.textSecondary
                    )
                }
            }

            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${snapshot.totalVenuesOnPage} VENUES ON PAGE \u2022 ${snapshot.totalShowsOnDate} SHOWS ON ${snapshot.targetDateCode}",
                            style = RadarTextStyles.monoCode.copy(fontSize = 10.sp),
                            color = palette.textMuted
                        )
                    }

                    snapshot.matchedVenueGroups.forEach { group ->
                        MatchedVenueMatrixSection(
                            group = group,
                            onLaunchSeatMap = { url ->
                                runCatching {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                    context.startActivity(intent)
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MatchedVenueMatrixSection(
    group: MatchedVenueGroup,
    onLaunchSeatMap: (String) -> Unit
) {
    val palette = LocalRadarPalette.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surfaceElevated)
            .border(1.dp, palette.borderStrong, RoundedCornerShape(12.dp))
            .padding(12.dp)
            .testTag("matrix_venue_${group.bmsCode}"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = group.venueName,
                    style = RadarTextStyles.cardTitle.copy(fontSize = 14.sp),
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (group.bmsCode.isNotBlank()) {
                        Text(
                            text = "BMS:${group.bmsCode}",
                            style = RadarTextStyles.monoCode.copy(fontSize = 10.sp),
                            color = palette.accent
                        )
                    }
                    if (group.enrichedFromVenuePage) {
                        RadarPillBadge(text = "VENUE ENRICHED", highlighted = true)
                    }
                }
            }

            RadarPillBadge(
                text = "${group.matchedShows.size}/${group.totalShowsAtVenue} MATCH",
                highlighted = group.matchedShows.isNotEmpty()
            )
        }

        if (group.matchedShows.isEmpty()) {
            Text(
                text = "${group.totalShowsAtVenue} show(s) found at this venue, but none matched your active format filter.",
                style = RadarTextStyles.bodySecondary,
                color = palette.textMuted
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                group.matchedShows.forEach { show ->
                    LiveShowPill(
                        show = show,
                        onClick = {
                            if (!show.isSoldOut && show.seatMapUrl.startsWith("http")) {
                                onLaunchSeatMap(show.seatMapUrl)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveShowPill(
    show: MatchedShowItem,
    onClick: () -> Unit
) {
    val palette = LocalRadarPalette.current
    val statusBorder = when {
        show.isSoldOut -> palette.border
        show.availStatus == "3" -> palette.statusAvailable.copy(alpha = 0.65f)
        else -> palette.statusFillingFast.copy(alpha = 0.65f)
    }

    Surface(
        onClick = onClick,
        enabled = !show.isSoldOut,
        shape = RoundedCornerShape(11.dp),
        color = if (show.isSoldOut) palette.surface.copy(alpha = 0.6f) else palette.surface,
        border = BorderStroke(1.dp, statusBorder),
        modifier = Modifier
            .alpha(if (show.isSoldOut) 0.55f else 1f)
            .testTag("show_pill_${show.id}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = show.statusDot,
                    fontSize = 11.sp
                )
                Text(
                    text = show.time,
                    style = RadarTextStyles.cardTitle.copy(fontSize = 14.sp),
                    color = palette.textPrimary
                )
                if (!show.isSoldOut) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = stringResource(R.string.cd_open_seat_map),
                        tint = palette.accent,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }

            Text(
                text = show.screenAndFormatLabel,
                style = RadarTextStyles.kicker.copy(fontSize = 9.sp),
                color = palette.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (show.priceRange.isNotBlank()) {
                Text(
                    text = show.priceRange,
                    style = RadarTextStyles.bodySecondary.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = palette.textSecondary
                )
            }
        }
    }
}
