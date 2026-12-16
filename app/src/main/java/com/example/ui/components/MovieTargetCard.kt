package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocalMovies
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.MovieSearchHit
import com.example.engine.AlertDiffEngine
import com.example.model.CalendarDatePill
import com.example.model.RadarUiState
import com.example.model.SourcePlatform
import com.example.ui.theme.LocalRadarPalette
import com.example.ui.theme.RadarTextStyles
import com.example.util.DateStripGenerator
import java.util.Locale

@Composable
fun MovieTargetConfigurationCard(
    uiState: RadarUiState,
    onSearchOrUrlInputChange: (String) -> Unit,
    onSelectSearchHit: (MovieSearchHit) -> Unit,
    onLockDirectManualTarget: (title: String, eventCode: String) -> Unit,
    onPasteFromClipboard: () -> Unit,
    onClearTarget: () -> Unit,
    onResolvedUrlCopied: () -> Unit,
    onFallbackDistrictUrlChange: (String) -> Unit,
    onMovieNameChange: (String) -> Unit,
    onToggleDate: (String) -> Unit,
    onSwitchToOpenDate: (String) -> Unit,
    onToggleRuleNewShows: (Boolean) -> Unit,
    onToggleRuleSeatsReopen: (Boolean) -> Unit,
    onToggleRuleDateCitywide: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRadarPalette.current
    val clipboardManager = LocalClipboardManager.current
    val target = uiState.movieTarget
    val isLockedTarget = target.isTargetLocked || target.resolvedPollingUrl.isNotBlank()

    var showResolvedUrl by rememberSaveable { mutableStateOf(false) }
    var showDirectEtEntry by rememberSaveable { mutableStateOf(false) }
    var showFutureDatePicker by rememberSaveable { mutableStateOf(false) }
    var showTitleAndDistrictEditor by rememberSaveable {
        mutableStateOf(!isLockedTarget || target.fallbackDistrictUrl.isNotBlank())
    }
    LaunchedEffect(isLockedTarget) {
        showTitleAndDistrictEditor = !isLockedTarget || target.fallbackDistrictUrl.isNotBlank()
    }
    var directTitle by rememberSaveable { mutableStateOf("") }
    var directEtCode by rememberSaveable { mutableStateOf("") }

    RadarCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            RadarSectionHeader(
                title = "ACTIVE TARGET",
                modifier = Modifier.weight(1f)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RadarPillBadge(
                    text = target.citySlug.uppercase(Locale.US),
                    highlighted = false
                )
                RadarPillBadge(
                    text = target.platform.badgeLabel,
                    highlighted = target.isTargetLocked || target.resolvedPollingUrl.isNotBlank()
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Unified In-App Search + Share/Paste Link Input
        OutlinedTextField(
            value = uiState.searchQueryInput,
            onValueChange = onSearchOrUrlInputChange,
            singleLine = true,
            label = {
                Text(
                    text = "MOVIE OR BMS LINK",
                    style = RadarTextStyles.kicker,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            placeholder = {
                Text(
                    text = "Type movie name (3+ chars), bmshw.co, BMS, or District URL",
                    style = RadarTextStyles.bodySecondary,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(19.dp)
                )
            },
            trailingIcon = {
                when {
                    uiState.isSearchingMovies || uiState.isResolvingRedirect -> {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = palette.accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    uiState.searchQueryInput.isNotEmpty() -> {
                        IconButton(onClick = onClearTarget) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cd_clear_url),
                                tint = palette.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            },
            textStyle = RadarTextStyles.bodyPrimary.copy(color = palette.textPrimary),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = palette.accent,
                unfocusedBorderColor = palette.borderStrong,
                focusedContainerColor = palette.surfaceElevated,
                unfocusedContainerColor = palette.surfaceElevated,
                focusedLabelColor = palette.accent,
                unfocusedLabelColor = palette.textMuted,
                cursorColor = palette.accent
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("movie_search_or_url_input")
        )

        if (uiState.cachedCatalogCount > 0 || uiState.isWarmingCatalog) {
            Spacer(modifier = Modifier.height(6.dp))
            AutoFitSingleLineText(
                text = if (uiState.isWarmingCatalog && uiState.cachedCatalogCount == 0) {
                    "SYNCING CHENNAI LIVE CATALOG..."
                } else {
                    "LIVE CATALOG: ${uiState.cachedCatalogCount} CHENNAI MOVIES \u2022 0MS READY"
                },
                style = RadarTextStyles.monoCode.copy(fontSize = 10.sp),
                color = palette.textMuted,
                minFontSize = 8.5.sp,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Debounced Live Movie Search Dropdown
        AnimatedVisibility(visible = uiState.movieSearchHits.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.surfaceElevated)
                    .border(1.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .testTag("movie_search_dropdown")
            ) {
                uiState.movieSearchHits.forEachIndexed { idx, hit ->
                    if (idx > 0) {
                        HorizontalDivider(thickness = 1.dp, color = palette.border)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectSearchHit(hit) }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("search_hit_${hit.eventCode}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = hit.title,
                                style = RadarTextStyles.cardTitle.copy(fontSize = 14.sp),
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (hit.metadata.isNotBlank()) {
                                Text(
                                    text = hit.metadata,
                                    style = RadarTextStyles.bodySecondary.copy(fontSize = 11.sp),
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        RadarPillBadge(
                            text = hit.eventCode,
                            highlighted = true
                        )
                    }
                }
            }
        }

        // Fallback Banner if QuickSearch is blocked / empty
        AnimatedVisibility(visible = !uiState.searchFeedbackMessage.isNullOrBlank()) {
            Column(
                modifier = Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.surfaceElevated)
                    .border(1.dp, palette.statusFillingFast.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = uiState.searchFeedbackMessage.orEmpty(),
                    style = RadarTextStyles.bodySecondary.copy(fontSize = 11.sp),
                    color = palette.textSecondary
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Quick Actions Row: PASTE / ET CODE / CLEAR (equal single-line pills, city moved to header)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onPasteFromClipboard,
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
                    .testTag("paste_url_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentPaste,
                    contentDescription = stringResource(R.string.cd_paste_url),
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "PASTE",
                    style = RadarTextStyles.pillBadge,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            OutlinedButton(
                onClick = { showDirectEtEntry = !showDirectEtEntry },
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(
                    1.dp,
                    if (showDirectEtEntry) palette.accent else palette.borderStrong
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (showDirectEtEntry) {
                        palette.accentContainer.copy(alpha = 0.35f)
                    } else {
                        palette.surfaceElevated
                    },
                    contentColor = if (showDirectEtEntry) palette.accent else palette.textPrimary
                ),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .testTag("toggle_direct_et_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "ET CODE",
                    style = RadarTextStyles.pillBadge,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            OutlinedButton(
                onClick = onClearTarget,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, palette.borderStrong),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = palette.surfaceElevated,
                    contentColor = palette.textSecondary
                ),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(0.85f)
                    .height(44.dp)
                    .testTag("clear_url_button")
            ) {
                Text(
                    text = "CLEAR",
                    style = RadarTextStyles.pillBadge,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Direct Movie Name + ET Code Manual Lock Fallback
        AnimatedVisibility(visible = showDirectEtEntry) {
            Column(
                modifier = Modifier
                    .padding(top = 10.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.surfaceElevated)
                    .border(1.dp, palette.borderStrong, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "DIRECT MOVIE + ET CODE LOCK (ZERO-CHROME FALLBACK)",
                    style = RadarTextStyles.kicker,
                    color = palette.accent
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = directTitle,
                        onValueChange = { directTitle = it },
                        singleLine = true,
                        label = { Text("MOVIE NAME", style = RadarTextStyles.kicker) },
                        placeholder = { Text("Avengers Doomsday", style = RadarTextStyles.bodySecondary) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1.2f)
                            .testTag("direct_movie_title_input")
                    )
                    OutlinedTextField(
                        value = directEtCode,
                        onValueChange = { directEtCode = it.uppercase(Locale.US).take(12) },
                        singleLine = true,
                        label = { Text("ET CODE", style = RadarTextStyles.kicker) },
                        placeholder = { Text("ET00526306", style = RadarTextStyles.monoCode) },
                        textStyle = RadarTextStyles.monoCode.copy(color = palette.textPrimary),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(0.95f)
                            .testTag("direct_et_code_input")
                    )
                }
                Button(
                    onClick = {
                        onLockDirectManualTarget(directTitle, directEtCode)
                        showDirectEtEntry = false
                    },
                    enabled = directEtCode.trim().startsWith("ET", ignoreCase = true) && directEtCode.trim().length >= 6,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.onAccent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .testTag("lock_direct_et_button")
                ) {
                    Text(
                        text = "LOCK TARGET & SYNTHESIZE URL",
                        style = RadarTextStyles.pillBadge,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // TARGET LOCKED Status Chip + Expandable "VIEW RESOLVED URL" Drawer
        if (target.isTargetLocked || target.resolvedPollingUrl.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))

            val lockLabel = if (target.eventCode.isNotBlank()) {
                "TARGET LOCKED \u00B7 ${target.eventCode} \u00B7 AUTO-URL READY"
            } else {
                "TARGET LOCKED \u00B7 ${target.platform.badgeLabel} \u00B7 AUTO-URL READY"
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.accentContainer.copy(alpha = if (palette.isDark) 0.42f else 0.55f))
                    .border(1.dp, palette.accent.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("target_locked_status_chip"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(16.dp)
                    )
                    AutoFitSingleLineText(
                        text = lockLabel,
                        style = RadarTextStyles.pillBadge,
                        color = palette.accent,
                        minFontSize = 8.5.sp,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Compact Expandable "VIEW RESOLVED URL" Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.surface.copy(alpha = 0.85f))
                        .border(1.dp, palette.borderStrong, RoundedCornerShape(8.dp))
                        .clickable { showResolvedUrl = !showResolvedUrl }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .testTag("view_resolved_url_toggle"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            tint = palette.textSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "VIEW RESOLVED URL",
                            style = RadarTextStyles.kicker,
                            color = palette.textPrimary
                        )
                    }
                    Icon(
                        imageVector = if (showResolvedUrl) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                AnimatedVisibility(visible = showResolvedUrl) {
                    val effectiveUrl = target.resolvedPollingUrl.ifBlank { target.rawInput }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.consoleSurface)
                            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = effectiveUrl,
                            style = RadarTextStyles.monoLog,
                            color = palette.consoleText,
                            modifier = Modifier.testTag("resolved_polling_url_text")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            OutlinedButton(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(effectiveUrl))
                                    onResolvedUrlCopied()
                                },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.6f)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .height(34.dp)
                                    .testTag("copy_resolved_url_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "COPY URL",
                                    style = RadarTextStyles.kicker,
                                    color = palette.accent
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Collapsible Title & District Fallback Drawer (collapsed by default once locked to keep Date Strip + Dry-Run above the fold)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(palette.surfaceElevated)
                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                .clickable { showTitleAndDistrictEditor = !showTitleAndDistrictEditor }
                .padding(horizontal = 12.dp, vertical = 9.dp)
                .testTag("edit_title_district_toggle"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.LocalMovies,
                    contentDescription = null,
                    tint = palette.textSecondary,
                    modifier = Modifier.size(15.dp)
                )
                AutoFitSingleLineText(
                    text = "EDIT TITLE & DISTRICT FALLBACK",
                    style = RadarTextStyles.kicker,
                    color = palette.textPrimary,
                    minFontSize = 8.5.sp,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            Icon(
                imageVector = if (showTitleAndDistrictEditor) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = palette.textSecondary,
                modifier = Modifier.size(18.dp)
            )
        }

        AnimatedVisibility(visible = showTitleAndDistrictEditor) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Editable Movie Name Display
                OutlinedTextField(
                    value = target.movieName,
                    onValueChange = onMovieNameChange,
                    singleLine = true,
                    label = {
                        Text(
                            text = "MOVIE TITLE",
                            style = RadarTextStyles.kicker,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    placeholder = {
                        Text(
                            text = "e.g. Avengers: Doomsday",
                            style = RadarTextStyles.bodySecondary,
                            color = palette.textMuted
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.LocalMovies,
                            contentDescription = null,
                            tint = palette.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    textStyle = RadarTextStyles.cardTitle.copy(color = palette.textPrimary),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.border,
                        focusedContainerColor = palette.surfaceElevated,
                        unfocusedContainerColor = palette.surfaceElevated,
                        focusedLabelColor = palette.accent,
                        unfocusedLabelColor = palette.textMuted,
                        cursorColor = palette.accent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("movie_name_input")
                )

                // Optional District Fallback URL when using BMS Primary
                if (target.platform != SourcePlatform.DISTRICT) {
                    OutlinedTextField(
                        value = target.fallbackDistrictUrl,
                        onValueChange = onFallbackDistrictUrlChange,
                        singleLine = true,
                        label = {
                            Text(
                                text = "DISTRICT FALLBACK URL",
                                style = RadarTextStyles.kicker,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        placeholder = {
                            Text(
                                text = "https://www.district.in/movies/...",
                                style = RadarTextStyles.bodySecondary,
                                color = palette.textMuted
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.AlternateEmail,
                                contentDescription = null,
                                tint = palette.textMuted,
                                modifier = Modifier.size(17.dp)
                            )
                        },
                        textStyle = RadarTextStyles.monoCode.copy(color = palette.textPrimary),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.border,
                            focusedContainerColor = palette.surfaceElevated,
                            unfocusedContainerColor = palette.surfaceElevated,
                            focusedLabelColor = palette.accent,
                            unfocusedLabelColor = palette.textMuted,
                            cursorColor = palette.accent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("fallback_district_url_input")
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Dynamic 10-Day Multi-Select Date Strip (auto-syncs resolved /buytickets/ date code)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "TARGET DATES (AUTO-SYNCS URL)",
                style = RadarTextStyles.sectionHeader,
                color = palette.textSecondary
            )
            Text(
                text = "${target.selectedDateCodes.size} SELECTED",
                style = RadarTextStyles.monoCode,
                color = palette.accent
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("date_strip_row")
        ) {
            items(
                items = uiState.calendarDates,
                key = { it.dateCode },
                contentType = { "calendar_date_pill" }
            ) { datePill ->
                val isSelected = datePill.dateCode in target.selectedDateCodes
                val isUnlocked = datePill.dateCode in uiState.unlockedDateCodes
                DatePillItem(
                    pill = datePill,
                    isSelected = isSelected,
                    isUnlocked = isUnlocked,
                    onClick = { onToggleDate(datePill.dateCode) }
                )
            }

            // Future Release Calendar Pill (+ PICK DATE) beyond the default 10-day window
            item(key = "pick_future_date_pill", contentType = "pick_date_pill") {
                PickFutureDatePill(onClick = { showFutureDatePicker = true })
            }
        }

        // 1-Tap "SWITCH TO OPEN DATE" banner chip when BMS reports unlocked dates but selected date is not open yet
        val sortedUnlocked = uiState.unlockedDateCodes.sorted()
        val hasSelectedOpenDate = target.selectedDateCodes.any { it in uiState.unlockedDateCodes }
        val firstOpenDateCode = sortedUnlocked.firstOrNull()
        if (firstOpenDateCode != null && !hasSelectedOpenDate) {
            val openDateLabel = AlertDiffEngine.formatDateLabel(firstOpenDateCode).uppercase(Locale.US)
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.statusAvailable.copy(alpha = 0.14f))
                    .border(1.dp, palette.statusAvailable.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                    .clickable { onSwitchToOpenDate(firstOpenDateCode) }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("switch_to_open_date_chip"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(palette.statusAvailable)
                    )
                    Text(
                        text = "SWITCH TO OPEN DATE ($openDateLabel)",
                        style = RadarTextStyles.pillBadge,
                        color = palette.statusAvailable,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = palette.statusAvailable,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        HorizontalDivider(thickness = 1.dp, color = palette.border)
        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "WATCH RULES",
            style = RadarTextStyles.sectionHeader,
            color = palette.textSecondary
        )
        Spacer(modifier = Modifier.height(8.dp))

        WatchRuleToggleRow(
            title = "NEW SHOWS ADDED",
            subtitle = "Alert immediately when a new showtime appears at selected venues",
            checked = uiState.watchRules.newShowsAdded,
            onCheckedChange = onToggleRuleNewShows,
            testTag = "rule_new_shows_switch"
        )
        WatchRuleToggleRow(
            title = "SOLD-OUT SEATS REOPEN",
            subtitle = "Trigger when a sold-out screening flips back to filling or available",
            checked = uiState.watchRules.soldOutSeatsReopen,
            onCheckedChange = onToggleRuleSeatsReopen,
            testTag = "rule_seats_reopen_switch"
        )
        WatchRuleToggleRow(
            title = "DATE OPENS CITYWIDE",
            subtitle = "Detect the moment target YYYYMMDD unlocks across Chennai",
            checked = uiState.watchRules.dateOpensCitywide,
            onCheckedChange = onToggleRuleDateCitywide,
            testTag = "rule_date_citywide_switch"
        )
    }

    if (showFutureDatePicker) {
        FutureReleaseDatePickerDialog(
            onDismiss = { showFutureDatePicker = false },
            onDatePicked = { dateCode ->
                showFutureDatePicker = false
                onToggleDate(dateCode)
            }
        )
    }
}

@Composable
private fun PickFutureDatePill(
    onClick: () -> Unit
) {
    val palette = LocalRadarPalette.current
    Column(
        modifier = Modifier
            .width(86.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(palette.accentContainer.copy(alpha = if (palette.isDark) 0.4f else 0.6f))
            .border(1.dp, palette.accent.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .testTag("pick_future_date_button"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.CalendarMonth,
            contentDescription = stringResource(R.string.cd_pick_future_date),
            tint = palette.accent,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = "+ PICK",
            style = RadarTextStyles.pillBadge.copy(fontSize = 11.sp),
            color = palette.accent,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = "DATE",
            style = RadarTextStyles.monoCode.copy(fontSize = 10.sp),
            color = palette.onAccentContainer,
            maxLines = 1,
            softWrap = false
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FutureReleaseDatePickerDialog(
    onDismiss: () -> Unit,
    onDatePicked: (String) -> Unit
) {
    val palette = LocalRadarPalette.current
    val todayUtcMillis = remember { DateStripGenerator.todayUtcMidnightMillis() }
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = todayUtcMillis,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                utcTimeMillis >= todayUtcMillis
        }
    )

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = datePickerState.selectedDateMillis
                    if (millis != null) {
                        onDatePicked(DateStripGenerator.formatUtcMillisToDateCode(millis))
                    } else {
                        onDismiss()
                    }
                },
                modifier = Modifier.testTag("confirm_future_date_button")
            ) {
                Text(
                    text = "ADD DATE",
                    style = RadarTextStyles.actionButton,
                    color = palette.accent,
                    maxLines = 1,
                    softWrap = false
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "CANCEL",
                    style = RadarTextStyles.actionButton,
                    color = palette.textSecondary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        },
        colors = DatePickerDefaults.colors(
            containerColor = palette.surface
        )
    ) {
        DatePicker(
            state = datePickerState,
            colors = DatePickerDefaults.colors(
                containerColor = palette.surface,
                titleContentColor = palette.accent,
                headlineContentColor = palette.textPrimary,
                weekdayContentColor = palette.textMuted,
                subheadContentColor = palette.textSecondary,
                selectedDayContainerColor = palette.accent,
                selectedDayContentColor = palette.onAccent,
                todayDateBorderColor = palette.accent,
                todayContentColor = palette.accent
            )
        )
    }
}

@Composable
private fun DatePillItem(
    pill: CalendarDatePill,
    isSelected: Boolean,
    isUnlocked: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalRadarPalette.current
    val bgColor by animateColorAsState(
        targetValue = if (isSelected) palette.accentContainer else palette.surfaceElevated,
        animationSpec = tween(160, easing = FastOutSlowInEasing),
        label = "date_pill_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            isSelected -> palette.accent
            isUnlocked -> palette.statusAvailable.copy(alpha = 0.65f)
            else -> palette.border
        },
        animationSpec = tween(160, easing = FastOutSlowInEasing),
        label = "date_pill_border"
    )

    Column(
        modifier = Modifier
            .width(86.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(if (isSelected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .testTag("date_pill_${pill.dateCode}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (isUnlocked) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(palette.statusAvailable)
                        .testTag("date_pill_unlocked_dot_${pill.dateCode}")
                )
            }
            Text(
                text = if (pill.isToday) "TODAY" else pill.dayOfWeek,
                style = RadarTextStyles.kicker,
                color = if (isSelected) palette.accent else if (isUnlocked) palette.statusAvailable else palette.textMuted
            )
        }
        Text(
            text = "${pill.dayNumber} ${pill.monthShort}",
            style = RadarTextStyles.cardTitle.copy(fontSize = 14.sp),
            color = if (isSelected) palette.textPrimary else palette.textSecondary
        )
        Text(
            text = pill.dateCode,
            style = RadarTextStyles.monoCode.copy(fontSize = 10.sp),
            color = if (isSelected) palette.onAccentContainer else palette.textMuted
        )
    }
}

@Composable
private fun WatchRuleToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    val palette = LocalRadarPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 7.dp, horizontal = 4.dp),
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
                text = title,
                style = RadarTextStyles.sectionHeader.copy(fontSize = 11.sp),
                color = if (checked) palette.textPrimary else palette.textSecondary
            )
            Text(
                text = subtitle,
                style = RadarTextStyles.bodySecondary.copy(fontSize = 11.sp),
                color = palette.textMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.onAccent,
                checkedTrackColor = palette.accent,
                uncheckedThumbColor = palette.textSecondary,
                uncheckedTrackColor = palette.surfaceHighest,
                uncheckedBorderColor = palette.borderStrong
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}
