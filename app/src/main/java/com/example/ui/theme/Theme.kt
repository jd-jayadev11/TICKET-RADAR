package com.example.ui.theme

import android.app.Activity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

val LocalRadarPalette = compositionLocalOf { CinephilePalettes.ObsidianImaxDark }

private val ThemeTransitionSpec = tween<Float>(
    durationMillis = 200,
    easing = FastOutSlowInEasing
)

val ShowRadarShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

fun lerpCinephilePalette(
    start: CinephilePalette,
    stop: CinephilePalette,
    fraction: Float
): CinephilePalette {
    val t = fraction.coerceIn(0f, 1f)
    if (t <= 0f) return start
    if (t >= 1f) return stop
    return CinephilePalette(
        background = lerp(start.background, stop.background, t),
        surface = lerp(start.surface, stop.surface, t),
        surfaceElevated = lerp(start.surfaceElevated, stop.surfaceElevated, t),
        surfaceHighest = lerp(start.surfaceHighest, stop.surfaceHighest, t),
        border = lerp(start.border, stop.border, t),
        borderStrong = lerp(start.borderStrong, stop.borderStrong, t),
        accent = lerp(start.accent, stop.accent, t),
        onAccent = lerp(start.onAccent, stop.onAccent, t),
        accentContainer = lerp(start.accentContainer, stop.accentContainer, t),
        onAccentContainer = lerp(start.onAccentContainer, stop.onAccentContainer, t),
        secondaryAccent = lerp(start.secondaryAccent, stop.secondaryAccent, t),
        textPrimary = lerp(start.textPrimary, stop.textPrimary, t),
        textSecondary = lerp(start.textSecondary, stop.textSecondary, t),
        textMuted = lerp(start.textMuted, stop.textMuted, t),
        statusAvailable = lerp(start.statusAvailable, stop.statusAvailable, t),
        statusFillingFast = lerp(start.statusFillingFast, stop.statusFillingFast, t),
        statusSoldOut = lerp(start.statusSoldOut, stop.statusSoldOut, t),
        statusArmedBg = lerp(start.statusArmedBg, stop.statusArmedBg, t),
        statusArmedBorder = lerp(start.statusArmedBorder, stop.statusArmedBorder, t),
        starActive = lerp(start.starActive, stop.starActive, t),
        consoleSurface = lerp(start.consoleSurface, stop.consoleSurface, t),
        consoleText = lerp(start.consoleText, stop.consoleText, t),
        isDark = if (t < 0.5f) start.isDark else stop.isDark
    )
}

@Composable
fun ShowRadarTheme(
    cinephileTheme: CinephileTheme = CinephileTheme.OBSIDIAN_IMAX,
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemDark
    }

    val target = CinephilePalettes.resolve(cinephileTheme, useDark)

    var fromPalette by remember { mutableStateOf(target) }
    var toPalette by remember { mutableStateOf(target) }
    val progress = remember { Animatable(1f) }

    val activePalette = if (progress.value >= 1f) {
        toPalette
    } else {
        lerpCinephilePalette(fromPalette, toPalette, progress.value)
    }

    LaunchedEffect(target) {
        if (target != toPalette) {
            fromPalette = activePalette
            toPalette = target
            progress.snapTo(0f)
            progress.animateTo(1f, ThemeTransitionSpec)
        }
    }

    val colorScheme: ColorScheme = remember(activePalette, useDark) {
        if (useDark) {
            darkColorScheme(
                primary = activePalette.accent,
                onPrimary = activePalette.onAccent,
                primaryContainer = activePalette.accentContainer,
                onPrimaryContainer = activePalette.onAccentContainer,
                secondary = activePalette.secondaryAccent,
                onSecondary = activePalette.onAccent,
                secondaryContainer = activePalette.surfaceElevated,
                onSecondaryContainer = activePalette.textPrimary,
                background = activePalette.background,
                onBackground = activePalette.textPrimary,
                surface = activePalette.surface,
                onSurface = activePalette.textPrimary,
                surfaceVariant = activePalette.surfaceElevated,
                onSurfaceVariant = activePalette.textSecondary,
                outline = activePalette.border,
                outlineVariant = activePalette.borderStrong,
                error = Color(0xFFEF4444),
                onError = Color.White
            )
        } else {
            lightColorScheme(
                primary = activePalette.accent,
                onPrimary = activePalette.onAccent,
                primaryContainer = activePalette.accentContainer,
                onPrimaryContainer = activePalette.onAccentContainer,
                secondary = activePalette.secondaryAccent,
                onSecondary = activePalette.onAccent,
                secondaryContainer = activePalette.surfaceElevated,
                onSecondaryContainer = activePalette.textPrimary,
                background = activePalette.background,
                onBackground = activePalette.textPrimary,
                surface = activePalette.surface,
                onSurface = activePalette.textPrimary,
                surfaceVariant = activePalette.surfaceElevated,
                onSurfaceVariant = activePalette.textSecondary,
                outline = activePalette.border,
                outlineVariant = activePalette.borderStrong,
                error = Color(0xFFDC2626),
                onError = Color.White
            )
        }
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDark
                controller.isAppearanceLightNavigationBars = !useDark
            }
        }
    }

    CompositionLocalProvider(LocalRadarPalette provides activePalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ShowRadarTypography,
            shapes = ShowRadarShapes,
            content = content
        )
    }
}
