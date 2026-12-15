package com.example.ui.screens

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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Theaters
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ChennaiVenueCatalog
import com.example.model.RadarUiState
import com.example.model.TheatreVenue
import com.example.ui.components.RadarPillBadge
import com.example.ui.components.RadarSectionHeader
import com.example.ui.theme.LocalAdaptiveMetrics
import com.example.ui.theme.LocalRadarPalette
import com.example.ui.theme.RadarTextStyles
import java.util.Locale

@Composable
fun VenuesPickerScreen(
    uiState: RadarUiState,
    onToggleVenueSelection: (String) -> Unit,
    onToggleVenueFavorite: (String) -> Unit,
    onSelectAllFavorites: () -> Unit,
    onClearSelectedVenues: () -> Unit,
    onToggleFormatFilter: (String) -> Unit,
    onSaveVenueKeywords: (String, String) -> Unit,
    onAddCustomVenue: (name: String, area: String, bmsCode: String, url: String, keywords: String, pinFav: Boolean) -> Unit,
    onSyncLiveDirectory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRadarPalette.current
    val adaptive = LocalAdaptiveMetrics.current
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showAddVenueSheet by rememberSaveable { mutableStateOf(false) }
    var editingKeywordsVenueId by rememberSaveable { mutableStateOf<String?>(null) }

    val selectedCount by remember(uiState.venues) {
        derivedStateOf { uiState.venues.count { it.isSelected } }
    }

    val filteredFavorites by remember(uiState.venues, searchQuery) {
        derivedStateOf {
            val q = searchQuery.trim().lowercase(Locale.US)
            uiState.venues.filter { venue ->
                venue.isFavorite && matchesVenueQuery(venue, q)
            }
        }
    }

    val filteredOthers by remember(uiState.venues, searchQuery) {
        derivedStateOf {
            val q = searchQuery.trim().lowercase(Locale.US)
            uiState.venues.filter { venue ->
                !venue.isFavorite && matchesVenueQuery(venue, q)
            }
        }
    }

    val editingVenue = remember(uiState.venues, editingKeywordsVenueId) {
        uiState.venues.firstOrNull { it.id == editingKeywordsVenueId }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = adaptive.maxContentWidth)
                .testTag("venues_picker_list"),
            contentPadding = PaddingValues(horizontal = adaptive.screenHorizontalPadding, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Search Bar
            item(key = "venue_search_bar", contentType = "search_bar") {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "Search theatre, area, BMS code (PVPZ), or tag (IMAX)...",
                            style = RadarTextStyles.bodySecondary,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.cd_search_venues),
                            tint = palette.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.testTag("clear_venue_search_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_clear_search),
                                    tint = palette.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    textStyle = RadarTextStyles.bodyPrimary.copy(color = palette.textPrimary),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.borderStrong,
                        focusedContainerColor = palette.surface,
                        unfocusedContainerColor = palette.surface,
                        cursorColor = palette.accent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("venue_search_input")
                )
            }

            // Quick Selection Actions Row (Select All Favs / Clear + Selected Count)
            item(key = "venue_quick_actions", contentType = "quick_actions") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onSelectAllFavorites,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = palette.accentContainer.copy(alpha = 0.35f),
                            contentColor = palette.accent
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .height(44.dp)
                            .testTag("select_all_favs_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DoneAll,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "ALL FAVS",
                            style = RadarTextStyles.pillBadge,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = onClearSelectedVenues,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, palette.borderStrong),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = palette.surface,
                            contentColor = palette.textSecondary
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .height(44.dp)
                            .testTag("clear_selected_venues_button")
                    ) {
                        Text(
                            text = "CLEAR",
                            style = RadarTextStyles.pillBadge,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    RadarPillBadge(
                        text = "$selectedCount ARMED",
                        highlighted = selectedCount > 0
                    )
                }
            }

            // Global Format Filter Chips Rail
            item(key = "format_filters_header", contentType = "section_header") {
                RadarSectionHeader(
                    title = "FORMAT FILTERS",
                    trailingBadge = "${uiState.selectedFormatFilters.size} ACTIVE"
                )
            }

            item(key = "format_filters_rail", contentType = "format_filter_rail") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("format_filter_rail")
                ) {
                    items(
                        items = ChennaiVenueCatalog.globalFormatFilters,
                        key = { it },
                        contentType = { "format_chip" }
                    ) { filterTag ->
                        val isActive = filterTag in uiState.selectedFormatFilters
                        FormatFilterChip(
                            label = filterTag,
                            selected = isActive,
                            onClick = { onToggleFormatFilter(filterTag) }
                        )
                    }
                }
            }

            // Directory Sync & Add Custom Venue Action Row
            item(key = "directory_actions_row", contentType = "directory_actions") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onSyncLiveDirectory,
                            enabled = !uiState.isSyncingDirectory,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, palette.borderStrong),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = palette.surface,
                                contentColor = palette.textPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("sync_live_directory_button")
                        ) {
                            if (uiState.isSyncingDirectory) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = palette.accent,
                                    modifier = Modifier.size(15.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Sync,
                                    contentDescription = stringResource(R.string.cd_sync_directory),
                                    tint = palette.accent,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "SYNC LIVE",
                                style = RadarTextStyles.pillBadge,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Button(
                            onClick = { showAddVenueSheet = true },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.accent,
                                contentColor = palette.onAccent
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("add_custom_venue_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = stringResource(R.string.cd_add_custom_venue),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "+ CUSTOM",
                                style = RadarTextStyles.pillBadge,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Text(
                        text = uiState.lastDirectorySyncLabel,
                        style = RadarTextStyles.monoCode.copy(fontSize = 10.sp),
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Section 1: PINNED FAVORITES
            item(key = "pinned_favorites_header", contentType = "section_header") {
                Spacer(modifier = Modifier.height(4.dp))
                RadarSectionHeader(
                    title = "PINNED FAVORITES",
                    trailingBadge = "${filteredFavorites.size} VENUES"
                )
            }

            if (filteredFavorites.isEmpty()) {
                item(key = "pinned_empty", contentType = "empty_state") {
                    EmptyVenueSectionBanner(
                        message = if (searchQuery.isBlank()) {
                            "No pinned favorites yet. Tap the star on any Chennai venue below to pin it here."
                        } else {
                            "No pinned favorites match \"$searchQuery\"."
                        }
                    )
                }
            } else {
                items(
                    items = filteredFavorites,
                    key = { it.id },
                    contentType = { "venue_card" }
                ) { venue ->
                    TheatreVenueCard(
                        venue = venue,
                        activeFormatFilters = uiState.selectedFormatFilters,
                        onToggleSelect = { onToggleVenueSelection(venue.id) },
                        onToggleFavorite = { onToggleVenueFavorite(venue.id) },
                        onEditKeywords = { editingKeywordsVenueId = venue.id }
                    )
                }
            }

            // Section 2: ALL CHENNAI VENUES
            item(key = "all_chennai_header", contentType = "section_header") {
                Spacer(modifier = Modifier.height(6.dp))
                RadarSectionHeader(
                    title = "ALL CHENNAI VENUES",
                    trailingBadge = "${filteredOthers.size} VENUES"
                )
            }

            if (filteredOthers.isEmpty()) {
                item(key = "others_empty", contentType = "empty_state") {
                    EmptyVenueSectionBanner(
                        message = if (searchQuery.isBlank()) {
                            "All Chennai venues are currently pinned in Favorites."
                        } else {
                            "No additional Chennai venues match \"$searchQuery\"."
                        }
                    )
                }
            } else {
                items(
                    items = filteredOthers,
                    key = { it.id },
                    contentType = { "venue_card" }
                ) { venue ->
                    TheatreVenueCard(
                        venue = venue,
                        activeFormatFilters = uiState.selectedFormatFilters,
                        onToggleSelect = { onToggleVenueSelection(venue.id) },
                        onToggleFavorite = { onToggleVenueFavorite(venue.id) },
                        onEditKeywords = { editingKeywordsVenueId = venue.id }
                    )
                }
            }

            item(key = "venues_bottom_spacer", contentType = "spacer") {
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }

    if (showAddVenueSheet) {
        AddCustomVenueBottomSheet(
            onDismiss = { showAddVenueSheet = false },
            onSave = { name, area, code, url, keywords, pinFav ->
                onAddCustomVenue(name, area, code, url, keywords, pinFav)
                showAddVenueSheet = false
            }
        )
    }

    if (editingVenue != null) {
        VenueKeywordOverrideSheet(
            venue = editingVenue,
            onDismiss = { editingKeywordsVenueId = null },
            onSave = { newKeywords ->
                onSaveVenueKeywords(editingVenue.id, newKeywords)
                editingKeywordsVenueId = null
            }
        )
    }
}

private fun matchesVenueQuery(venue: TheatreVenue, lowerQuery: String): Boolean {
    if (lowerQuery.isEmpty()) return true
    return venue.name.lowercase(Locale.US).contains(lowerQuery) ||
        venue.area.lowercase(Locale.US).contains(lowerQuery) ||
        venue.bmsCode.lowercase(Locale.US).contains(lowerQuery) ||
        venue.districtCode.lowercase(Locale.US).contains(lowerQuery) ||
        venue.tags.any { it.lowercase(Locale.US).contains(lowerQuery) } ||
        venue.customScreenKeywords.lowercase(Locale.US).contains(lowerQuery)
}

@Composable
private fun FormatFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalRadarPalette.current
    val bg by animateColorAsState(
        targetValue = if (selected) palette.accent else palette.surface,
        animationSpec = tween(160, easing = FastOutSlowInEasing),
        label = "filter_chip_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) palette.onAccent else palette.textSecondary,
        animationSpec = tween(160, easing = FastOutSlowInEasing),
        label = "filter_chip_fg"
    )
    val border by animateColorAsState(
        targetValue = if (selected) palette.accent else palette.borderStrong,
        animationSpec = tween(160, easing = FastOutSlowInEasing),
        label = "filter_chip_border"
    )

    Box(
        modifier = Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp)
            .testTag("format_filter_$label"),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = RadarTextStyles.pillBadge,
            color = fg,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TheatreVenueCard(
    venue: TheatreVenue,
    activeFormatFilters: Set<String>,
    onToggleSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
    onEditKeywords: () -> Unit
) {
    val palette = LocalRadarPalette.current
    val cardBorder by animateColorAsState(
        targetValue = if (venue.isSelected) palette.accent else palette.border,
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "venue_card_border"
    )
    val cardBg by animateColorAsState(
        targetValue = if (venue.isSelected) {
            palette.accentContainer.copy(alpha = if (palette.isDark) 0.42f else 0.55f)
        } else {
            palette.surface
        },
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "venue_card_bg"
    )

    Surface(
        onClick = onToggleSelect,
        shape = RoundedCornerShape(14.dp),
        color = cardBg,
        border = BorderStroke(if (venue.isSelected) 1.5.dp else 1.dp, cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("venue_card_${venue.bmsCode}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (venue.isSelected) {
                            Icons.Rounded.CheckBox
                        } else {
                            Icons.Rounded.CheckBoxOutlineBlank
                        },
                        contentDescription = stringResource(R.string.cd_venue_selected),
                        tint = if (venue.isSelected) palette.accent else palette.textMuted,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(22.dp)
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = venue.name,
                            style = RadarTextStyles.cardTitle,
                            color = palette.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocationOn,
                                contentDescription = null,
                                tint = palette.textMuted,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = venue.area,
                                style = RadarTextStyles.bodySecondary,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Keyword Override & Star Pin Actions
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onEditKeywords,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("venue_keywords_${venue.bmsCode}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = stringResource(R.string.cd_venue_keywords),
                            tint = if (venue.customScreenKeywords.isNotBlank()) {
                                palette.accent
                            } else {
                                palette.textMuted
                            },
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("venue_star_${venue.bmsCode}")
                    ) {
                        Icon(
                            imageVector = if (venue.isFavorite) {
                                Icons.Rounded.Star
                            } else {
                                Icons.Rounded.StarOutline
                            },
                            contentDescription = stringResource(R.string.cd_toggle_favorite),
                            tint = if (venue.isFavorite) palette.starActive else palette.textMuted,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            // Code Strip + Format Tags
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.surfaceElevated)
                        .border(1.dp, palette.borderStrong, RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "BMS:${venue.bmsCode}",
                        style = RadarTextStyles.monoCode.copy(fontSize = 10.sp),
                        color = palette.accent
                    )
                }

                if (venue.districtCode.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.surfaceElevated)
                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "DIST:${venue.districtCode}",
                            style = RadarTextStyles.monoCode.copy(fontSize = 10.sp),
                            color = palette.textSecondary
                        )
                    }
                }

                venue.tags.forEach { tag ->
                    val filterMatched = ChennaiVenueCatalog.ALL_SCREENS_FILTER !in activeFormatFilters &&
                        activeFormatFilters.any { filter ->
                            tag.contains(filter, ignoreCase = true) || filter.contains(tag, ignoreCase = true)
                        }
                    RadarPillBadge(
                        text = tag,
                        highlighted = filterMatched
                    )
                }
            }

            if (venue.customScreenKeywords.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.surfaceElevated)
                        .border(1.dp, palette.accent.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "OVERRIDE:",
                        style = RadarTextStyles.kicker,
                        color = palette.accent
                    )
                    Text(
                        text = venue.customScreenKeywords,
                        style = RadarTextStyles.monoCode.copy(fontSize = 10.sp),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyVenueSectionBanner(message: String) {
    val palette = LocalRadarPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surface)
            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
            .padding(14.dp),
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
            text = message,
            style = RadarTextStyles.bodySecondary,
            color = palette.textSecondary
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddCustomVenueBottomSheet(
    onDismiss: () -> Unit,
    onSave: (name: String, area: String, bmsCode: String, url: String, keywords: String, pinFav: Boolean) -> Unit
) {
    val palette = LocalRadarPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var venueName by rememberSaveable { mutableStateOf("") }
    var venueArea by rememberSaveable { mutableStateOf("") }
    var bmsCode by rememberSaveable { mutableStateOf("") }
    var venueUrl by rememberSaveable { mutableStateOf("") }
    var screenKeywords by rememberSaveable { mutableStateOf("") }
    var pinFavorite by rememberSaveable { mutableStateOf(true) }

    val canSave = venueName.trim().isNotEmpty() && bmsCode.trim().length >= 3

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surface,
        contentColor = palette.textPrimary,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "+ ADD CUSTOM VENUE",
                        style = RadarTextStyles.sectionHeader,
                        color = palette.accent
                    )
                    Text(
                        text = "Register any Chennai single-screen or multiplex",
                        style = RadarTextStyles.bodySecondary,
                        color = palette.textSecondary
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close_sheet),
                        tint = palette.textSecondary
                    )
                }
            }

            OutlinedTextField(
                value = venueName,
                onValueChange = { venueName = it },
                singleLine = true,
                label = { Text("THEATRE NAME *", style = RadarTextStyles.kicker) },
                placeholder = { Text("e.g. GK Cinemas 4K RGB Laser", style = RadarTextStyles.bodySecondary) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("custom_venue_name_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = bmsCode,
                    onValueChange = { bmsCode = it.uppercase(Locale.US).take(6) },
                    singleLine = true,
                    label = { Text("4-LETTER BMS CODE *", style = RadarTextStyles.kicker) },
                    placeholder = { Text("GKCP", style = RadarTextStyles.monoCode) },
                    textStyle = RadarTextStyles.monoCode.copy(color = palette.textPrimary),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("custom_venue_code_input")
                )
                OutlinedTextField(
                    value = venueArea,
                    onValueChange = { venueArea = it },
                    singleLine = true,
                    label = { Text("AREA", style = RadarTextStyles.kicker) },
                    placeholder = { Text("Porur", style = RadarTextStyles.bodySecondary) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("custom_venue_area_input")
                )
            }

            OutlinedTextField(
                value = venueUrl,
                onValueChange = { venueUrl = it },
                singleLine = true,
                label = { Text("VENUE URL (OPTIONAL)", style = RadarTextStyles.kicker) },
                placeholder = { Text("https://in.bookmyshow.com/cinemas/...", style = RadarTextStyles.bodySecondary) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("custom_venue_url_input")
            )

            OutlinedTextField(
                value = screenKeywords,
                onValueChange = { screenKeywords = it },
                singleLine = true,
                label = { Text("SCREEN KEYWORDS (COMMA-SEPARATED)", style = RadarTextStyles.kicker) },
                placeholder = { Text("4K LASER, DOLBY ATMOS, SCREEN 1", style = RadarTextStyles.bodySecondary) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("custom_venue_keywords_input")
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.surfaceElevated)
                    .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                    .clickable { pinFavorite = !pinFavorite }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "PIN TO FAVORITES IMMEDIATELY",
                    style = RadarTextStyles.pillBadge,
                    color = palette.textPrimary
                )
                Switch(
                    checked = pinFavorite,
                    onCheckedChange = { pinFavorite = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = palette.onAccent,
                        checkedTrackColor = palette.accent
                    )
                )
            }

            Button(
                onClick = { onSave(venueName, venueArea, bmsCode, venueUrl, screenKeywords, pinFavorite) },
                enabled = canSave,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = palette.onAccent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("save_custom_venue_button")
            ) {
                Text(
                    text = "ADD & ARM CUSTOM VENUE",
                    style = RadarTextStyles.actionButton
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VenueKeywordOverrideSheet(
    venue: TheatreVenue,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val palette = LocalRadarPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var keywords by rememberSaveable(venue.id) { mutableStateOf(venue.customScreenKeywords) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surface,
        contentColor = palette.textPrimary,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "PER-VENUE SCREEN OVERRIDE",
                        style = RadarTextStyles.sectionHeader,
                        color = palette.accent
                    )
                    Text(
                        text = "${venue.name} (${venue.bmsCode})",
                        style = RadarTextStyles.bodySecondary,
                        color = palette.textSecondary
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close_sheet),
                        tint = palette.textSecondary
                    )
                }
            }

            OutlinedTextField(
                value = keywords,
                onValueChange = { keywords = it },
                singleLine = true,
                label = { Text("CUSTOM SCREEN KEYWORDS", style = RadarTextStyles.kicker) },
                placeholder = { Text("Leave blank to inherit Global Format Filters", style = RadarTextStyles.bodySecondary) },
                textStyle = RadarTextStyles.monoCode.copy(color = palette.textPrimary),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("override_keywords_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onSave("") },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, palette.borderStrong),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Text("RESET DEFAULT", style = RadarTextStyles.actionButton)
                }
                Button(
                    onClick = { onSave(keywords) },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.onAccent
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("save_override_keywords_button")
                ) {
                    Text("SAVE OVERRIDE", style = RadarTextStyles.actionButton)
                }
            }
        }
    }
}
