package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.CinephileTheme
import com.example.ui.theme.LocalAdaptiveMetrics
import com.example.ui.theme.LocalRadarPalette
import com.example.ui.theme.RadarTextStyles
import com.example.ui.theme.ThemeMode

@Composable
fun RadarTopBar(
    isArmed: Boolean,
    activeTheme: CinephileTheme,
    themeMode: ThemeMode,
    onQuickToggleDarkLight: () -> Unit,
    onOpenThemeSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRadarPalette.current
    val adaptive = LocalAdaptiveMetrics.current

    Surface(
        color = palette.background,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = adaptive.screenHorizontalPadding, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Constrained left brand row so right-side pills NEVER clip off-screen on narrow phones
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(palette.accentContainer)
                            .border(1.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(9.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Radar,
                            contentDescription = stringResource(R.string.cd_radar_status_icon),
                            tint = palette.accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.brand_header),
                                style = RadarTextStyles.appBrand,
                                color = palette.textPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (isArmed) {
                                ArmedPulseDot(color = palette.accent)
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(palette.textMuted.copy(alpha = 0.5f))
                                )
                            }
                        }
                        Text(
                            text = "CHENNAI RADAR",
                            style = RadarTextStyles.kicker.copy(fontSize = 9.sp),
                            color = palette.textMuted,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Always-visible tactile Light/Dark & Theme Picker pills
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val modeLabel = if (palette.isDark) "DARK" else "LIGHT"
                    val modeIcon = when {
                        themeMode == ThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto
                        palette.isDark -> Icons.Rounded.DarkMode
                        else -> Icons.Rounded.LightMode
                    }

                    Surface(
                        onClick = onQuickToggleDarkLight,
                        shape = RoundedCornerShape(10.dp),
                        color = palette.surface,
                        border = BorderStroke(1.dp, palette.borderStrong),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("quick_mode_toggle_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = modeIcon,
                                contentDescription = "Toggle Light or Dark mode",
                                tint = palette.accent,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = modeLabel,
                                style = RadarTextStyles.pillBadge.copy(fontSize = 9.sp),
                                color = palette.textPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        onClick = onOpenThemeSheet,
                        shape = RoundedCornerShape(10.dp),
                        color = palette.accentContainer.copy(alpha = if (palette.isDark) 0.5f else 0.7f),
                        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("open_theme_switcher_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(palette.accent)
                            )
                            Text(
                                text = activeTheme.shortBadge,
                                style = RadarTextStyles.pillBadge.copy(fontSize = 9.sp),
                                color = palette.textPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = stringResource(R.string.cd_theme_switcher),
                                tint = palette.accent,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = palette.border)
        }
    }
}

/**
 * Draw-phase-only pulsing indicator (zero composition invalidations; only instantiated when armed).
 */
@Composable
private fun ArmedPulseDot(color: Color) {
    val pulseTransition = rememberInfiniteTransition(label = "armed_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )
    Box(
        modifier = Modifier
            .size(7.dp)
            .graphicsLayer { alpha = pulseAlpha }
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
fun RadarCard(
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    containerColor: Color? = null,
    contentPadding: PaddingValues? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalRadarPalette.current
    val adaptive = LocalAdaptiveMetrics.current
    val resolvedPadding = contentPadding ?: PaddingValues(adaptive.cardPadding)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor ?: palette.surface,
        border = BorderStroke(1.dp, borderColor ?: palette.border),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(resolvedPadding),
            content = content
        )
    }
}

@Composable
fun RadarSectionHeader(
    title: String,
    trailingBadge: String? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalRadarPalette.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(13.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(palette.accent)
            )
            Text(
                text = title,
                style = RadarTextStyles.sectionHeader,
                color = palette.textSecondary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!trailingBadge.isNullOrBlank()) {
            Text(
                text = trailingBadge,
                style = RadarTextStyles.monoCode,
                color = palette.textMuted,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun RadarPillBadge(
    text: String,
    highlighted: Boolean = false,
    accentOverride: Color? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalRadarPalette.current
    val accent = accentOverride ?: palette.accent
    val bgColor = if (highlighted) accent.copy(alpha = 0.16f) else palette.surfaceElevated
    val fgColor = if (highlighted) accent else palette.textSecondary
    val strokeColor = if (highlighted) accent.copy(alpha = 0.5f) else palette.border

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .border(1.dp, strokeColor, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = RadarTextStyles.pillBadge,
            color = fgColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ThemeModeSegmentedBar(
    selectedMode: ThemeMode,
    onSelectMode: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRadarPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surfaceElevated)
            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        ThemeMode.entries.forEach { mode ->
            val selected = mode == selectedMode
            val bg by animateColorAsState(
                targetValue = if (selected) palette.accent else Color.Transparent,
                animationSpec = tween(180, easing = FastOutSlowInEasing),
                label = "mode_seg_bg"
            )
            val fg by animateColorAsState(
                targetValue = if (selected) palette.onAccent else palette.textSecondary,
                animationSpec = tween(180, easing = FastOutSlowInEasing),
                label = "mode_seg_fg"
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(bg)
                    .clickable { onSelectMode(mode) }
                    .testTag("theme_mode_${mode.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = when (mode) {
                        ThemeMode.DARK -> Icons.Rounded.DarkMode
                        ThemeMode.LIGHT -> Icons.Rounded.LightMode
                        ThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto
                    },
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = mode.label,
                    style = RadarTextStyles.pillBadge,
                    color = fg,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun CinephileThemeCard(
    theme: CinephileTheme,
    isSelected: Boolean,
    isDarkPreview: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRadarPalette.current
    val previewBg = if (isDarkPreview) theme.darkPreviewBg else theme.lightPreviewBg
    val previewAccent = if (isDarkPreview) theme.darkPreviewAccent else theme.lightPreviewAccent

    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) palette.accentContainer.copy(alpha = 0.55f) else palette.surfaceElevated,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) palette.accent else palette.border
        ),
        modifier = modifier.testTag("theme_card_${theme.id}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.dp, palette.borderStrong, RoundedCornerShape(8.dp))
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 24.dp, height = 22.dp)
                            .background(previewBg)
                    )
                    Box(
                        modifier = Modifier
                            .size(width = 24.dp, height = 22.dp)
                            .background(previewAccent)
                    )
                }

                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Selected theme",
                        tint = palette.accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = theme.displayName,
                    style = RadarTextStyles.sectionHeader.copy(fontSize = 11.sp),
                    color = palette.textPrimary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = theme.tagline,
                    style = RadarTextStyles.bodySecondary.copy(fontSize = 11.sp),
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeSwitcherModalSheet(
    activeTheme: CinephileTheme,
    activeMode: ThemeMode,
    onSelectTheme: (CinephileTheme) -> Unit,
    onSelectMode: (ThemeMode) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalRadarPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "CINEPHILE THEME ENGINE",
                        style = RadarTextStyles.sectionHeader,
                        color = palette.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "4 Palettes \u00D7 Light / Dark \u2022 Instant 200ms Morph",
                        style = RadarTextStyles.bodySecondary,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_theme_sheet_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close_sheet),
                        tint = palette.textSecondary
                    )
                }
            }

            ThemeModeSegmentedBar(
                selectedMode = activeMode,
                onSelectMode = onSelectMode
            )

            val themes = CinephileTheme.entries
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CinephileThemeCard(
                        theme = themes[0],
                        isSelected = activeTheme == themes[0],
                        isDarkPreview = palette.isDark,
                        onSelect = { onSelectTheme(themes[0]) },
                        modifier = Modifier.weight(1f)
                    )
                    CinephileThemeCard(
                        theme = themes[1],
                        isSelected = activeTheme == themes[1],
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
                        isSelected = activeTheme == themes[2],
                        isDarkPreview = palette.isDark,
                        onSelect = { onSelectTheme(themes[2]) },
                        modifier = Modifier.weight(1f)
                    )
                    CinephileThemeCard(
                        theme = themes[3],
                        isSelected = activeTheme == themes[3],
                        isDarkPreview = palette.isDark,
                        onSelect = { onSelectTheme(themes[3]) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatusLegendRow(modifier: Modifier = Modifier) {
    val palette = LocalRadarPalette.current
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.surfaceElevated)
            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "\uD83D\uDFE2 AVAILABLE",
            style = RadarTextStyles.pillBadge,
            color = palette.textPrimary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "\uD83D\uDFE1 FILLING FAST",
            style = RadarTextStyles.pillBadge,
            color = palette.textPrimary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "\u26AB SOLD OUT",
            style = RadarTextStyles.pillBadge,
            color = palette.textSecondary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
