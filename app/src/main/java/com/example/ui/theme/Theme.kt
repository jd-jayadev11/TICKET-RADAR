package com.example.ui.theme

import android.app.Activity
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

val LocalRadarPalette = compositionLocalOf { CinephilePalettes.ObsidianImaxDark }

private val ThemeColorSpec = tween<Color>(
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

    val animatedPalette = CinephilePalette(
        background = animateColorAsState(target.background, ThemeColorSpec, label = "bg").value,
        surface = animateColorAsState(target.surface, ThemeColorSpec, label = "surface").value,
        surfaceElevated = animateColorAsState(target.surfaceElevated, ThemeColorSpec, label = "surfaceElevated").value,
        surfaceHighest = animateColorAsState(target.surfaceHighest, ThemeColorSpec, label = "surfaceHighest").value,
        border = animateColorAsState(target.border, ThemeColorSpec, label = "border").value,
        borderStrong = animateColorAsState(target.borderStrong, ThemeColorSpec, label = "borderStrong").value,
        accent = animateColorAsState(target.accent, ThemeColorSpec, label = "accent").value,
        onAccent = animateColorAsState(target.onAccent, ThemeColorSpec, label = "onAccent").value,
        accentContainer = animateColorAsState(target.accentContainer, ThemeColorSpec, label = "accentContainer").value,
        onAccentContainer = animateColorAsState(target.onAccentContainer, ThemeColorSpec, label = "onAccentContainer").value,
        secondaryAccent = animateColorAsState(target.secondaryAccent, ThemeColorSpec, label = "secondaryAccent").value,
        textPrimary = animateColorAsState(target.textPrimary, ThemeColorSpec, label = "textPrimary").value,
        textSecondary = animateColorAsState(target.textSecondary, ThemeColorSpec, label = "textSecondary").value,
        textMuted = animateColorAsState(target.textMuted, ThemeColorSpec, label = "textMuted").value,
        statusAvailable = animateColorAsState(target.statusAvailable, ThemeColorSpec, label = "statusAvailable").value,
        statusFillingFast = animateColorAsState(target.statusFillingFast, ThemeColorSpec, label = "statusFillingFast").value,
        statusSoldOut = animateColorAsState(target.statusSoldOut, ThemeColorSpec, label = "statusSoldOut").value,
        statusArmedBg = animateColorAsState(target.statusArmedBg, ThemeColorSpec, label = "statusArmedBg").value,
        statusArmedBorder = animateColorAsState(target.statusArmedBorder, ThemeColorSpec, label = "statusArmedBorder").value,
        starActive = animateColorAsState(target.starActive, ThemeColorSpec, label = "starActive").value,
        consoleSurface = animateColorAsState(target.consoleSurface, ThemeColorSpec, label = "consoleSurface").value,
        consoleText = animateColorAsState(target.consoleText, ThemeColorSpec, label = "consoleText").value,
        isDark = useDark
    )

    val colorScheme: ColorScheme = if (useDark) {
        darkColorScheme(
            primary = animatedPalette.accent,
            onPrimary = animatedPalette.onAccent,
            primaryContainer = animatedPalette.accentContainer,
            onPrimaryContainer = animatedPalette.onAccentContainer,
            secondary = animatedPalette.secondaryAccent,
            onSecondary = animatedPalette.onAccent,
            secondaryContainer = animatedPalette.surfaceElevated,
            onSecondaryContainer = animatedPalette.textPrimary,
            background = animatedPalette.background,
            onBackground = animatedPalette.textPrimary,
            surface = animatedPalette.surface,
            onSurface = animatedPalette.textPrimary,
            surfaceVariant = animatedPalette.surfaceElevated,
            onSurfaceVariant = animatedPalette.textSecondary,
            outline = animatedPalette.border,
            outlineVariant = animatedPalette.borderStrong,
            error = Color(0xFFEF4444),
            onError = Color.White
        )
    } else {
        lightColorScheme(
            primary = animatedPalette.accent,
            onPrimary = animatedPalette.onAccent,
            primaryContainer = animatedPalette.accentContainer,
            onPrimaryContainer = animatedPalette.onAccentContainer,
            secondary = animatedPalette.secondaryAccent,
            onSecondary = animatedPalette.onAccent,
            secondaryContainer = animatedPalette.surfaceElevated,
            onSecondaryContainer = animatedPalette.textPrimary,
            background = animatedPalette.background,
            onBackground = animatedPalette.textPrimary,
            surface = animatedPalette.surface,
            onSurface = animatedPalette.textPrimary,
            surfaceVariant = animatedPalette.surfaceElevated,
            onSurfaceVariant = animatedPalette.textSecondary,
            outline = animatedPalette.border,
            outlineVariant = animatedPalette.borderStrong,
            error = Color(0xFFDC2626),
            onError = Color.White
        )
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

    CompositionLocalProvider(LocalRadarPalette provides animatedPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ShowRadarTypography,
            shapes = ShowRadarShapes,
            content = content
        )
    }
}
