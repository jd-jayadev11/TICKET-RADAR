package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

enum class CinephileTheme(
    val id: String,
    val displayName: String,
    val shortBadge: String,
    val tagline: String,
    val darkPreviewBg: Color,
    val darkPreviewAccent: Color,
    val lightPreviewBg: Color,
    val lightPreviewAccent: Color
) {
    OBSIDIAN_IMAX(
        id = "obsidian_imax",
        displayName = "OBSIDIAN IMAX",
        shortBadge = "IMAX",
        tagline = "Pitch OLED \u2022 Electric Cyan",
        darkPreviewBg = Color(0xFF050507),
        darkPreviewAccent = Color(0xFF00A8E8),
        lightPreviewBg = Color(0xFFF7F9FC),
        lightPreviewAccent = Color(0xFF0066CC)
    ),
    KODAK_35MM(
        id = "kodak_35mm",
        displayName = "35MM KODAK",
        shortBadge = "KODAK",
        tagline = "Carbon Umbra \u2022 Halation Amber",
        darkPreviewBg = Color(0xFF0C0A09),
        darkPreviewAccent = Color(0xFFF59E0B),
        lightPreviewBg = Color(0xFFFAF7F2),
        lightPreviewAccent = Color(0xFFB45309)
    ),
    GRAND_PALAIS(
        id = "grand_palais",
        displayName = "GRAND PALAIS",
        shortBadge = "PALAIS",
        tagline = "Velvet Premiere \u2022 Criterion Crimson",
        darkPreviewBg = Color(0xFF0B0608),
        darkPreviewAccent = Color(0xFFE11D48),
        lightPreviewBg = Color(0xFFFCF8F9),
        lightPreviewAccent = Color(0xFFBE123C)
    ),
    DOLBY_LASER(
        id = "dolby_laser",
        displayName = "DOLBY LASER",
        shortBadge = "DOLBY",
        tagline = "Slate Black \u2022 Anamorphic Emerald",
        darkPreviewBg = Color(0xFF060809),
        darkPreviewAccent = Color(0xFF10B981),
        lightPreviewBg = Color(0xFFF5FAF8),
        lightPreviewAccent = Color(0xFF047857)
    );

    companion object {
        fun fromId(id: String?): CinephileTheme =
            entries.firstOrNull { it.id == id } ?: OBSIDIAN_IMAX
    }
}

enum class ThemeMode(val id: String, val label: String) {
    DARK("dark", "DARK"),
    LIGHT("light", "LIGHT"),
    SYSTEM("system", "SYSTEM");

    companion object {
        fun fromId(id: String?): ThemeMode =
            entries.firstOrNull { it.id == id } ?: DARK
    }
}

@Immutable
data class CinephilePalette(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceHighest: Color,
    val border: Color,
    val borderStrong: Color,
    val accent: Color,
    val onAccent: Color,
    val accentContainer: Color,
    val onAccentContainer: Color,
    val secondaryAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val statusAvailable: Color,
    val statusFillingFast: Color,
    val statusSoldOut: Color,
    val statusArmedBg: Color,
    val statusArmedBorder: Color,
    val starActive: Color,
    val consoleSurface: Color,
    val consoleText: Color,
    val isDark: Boolean
)

object CinephilePalettes {

    // 1. OBSIDIAN IMAX
    val ObsidianImaxDark = CinephilePalette(
        background = Color(0xFF050507),
        surface = Color(0xFF101116),
        surfaceElevated = Color(0xFF161820),
        surfaceHighest = Color(0xFF1C1F2A),
        border = Color(0xFF1E2029),
        borderStrong = Color(0xFF2B3040),
        accent = Color(0xFF00A8E8),
        onAccent = Color(0xFF02131C),
        accentContainer = Color(0xFF082636),
        onAccentContainer = Color(0xFF8BE0FF),
        secondaryAccent = Color(0xFF38BDF8),
        textPrimary = Color(0xFFF4F7FB),
        textSecondary = Color(0xFFA0AEC0),
        textMuted = Color(0xFF6B768A),
        statusAvailable = Color(0xFF22C55E),
        statusFillingFast = Color(0xFFF59E0B),
        statusSoldOut = Color(0xFF64748B),
        statusArmedBg = Color(0xFF06212E),
        statusArmedBorder = Color(0xFF00A8E8),
        starActive = Color(0xFFFBBF24),
        consoleSurface = Color(0xFF090A0E),
        consoleText = Color(0xFF7DD3FC),
        isDark = true
    )

    val ObsidianImaxLight = CinephilePalette(
        background = Color(0xFFF7F9FC),
        surface = Color(0xFFFFFFFF),
        surfaceElevated = Color(0xFFF0F4FA),
        surfaceHighest = Color(0xFFE5ECF6),
        border = Color(0xFFE1E6EF),
        borderStrong = Color(0xFFC5D0E0),
        accent = Color(0xFF0066CC),
        onAccent = Color(0xFFFFFFFF),
        accentContainer = Color(0xFFDFEEFF),
        onAccentContainer = Color(0xFF003B7A),
        secondaryAccent = Color(0xFF0284C7),
        textPrimary = Color(0xFF0B1220),
        textSecondary = Color(0xFF475569),
        textMuted = Color(0xFF64748B),
        statusAvailable = Color(0xFF15803D),
        statusFillingFast = Color(0xFFD97706),
        statusSoldOut = Color(0xFF64748B),
        statusArmedBg = Color(0xFFE8F3FF),
        statusArmedBorder = Color(0xFF0066CC),
        starActive = Color(0xFFD97706),
        consoleSurface = Color(0xFF0E131B),
        consoleText = Color(0xFF7DD3FC),
        isDark = false
    )

    // 2. 35MM KODAK
    val Kodak35mmDark = CinephilePalette(
        background = Color(0xFF0C0A09),
        surface = Color(0xFF171412),
        surfaceElevated = Color(0xFF201B18),
        surfaceHighest = Color(0xFF2A241F),
        border = Color(0xFF2B241F),
        borderStrong = Color(0xFF3F352E),
        accent = Color(0xFFF59E0B),
        onAccent = Color(0xFF1A0F00),
        accentContainer = Color(0xFF332106),
        onAccentContainer = Color(0xFFFDE68A),
        secondaryAccent = Color(0xFFFBBF24),
        textPrimary = Color(0xFFF5EFE6),
        textSecondary = Color(0xFFB3A698),
        textMuted = Color(0xFF7D7165),
        statusAvailable = Color(0xFF22C55E),
        statusFillingFast = Color(0xFFF59E0B),
        statusSoldOut = Color(0xFF78716C),
        statusArmedBg = Color(0xFF2B1C06),
        statusArmedBorder = Color(0xFFF59E0B),
        starActive = Color(0xFFFBBF24),
        consoleSurface = Color(0xFF090706),
        consoleText = Color(0xFFFCD34D),
        isDark = true
    )

    val Kodak35mmLight = CinephilePalette(
        background = Color(0xFFFAF7F2),
        surface = Color(0xFFFFFFFF),
        surfaceElevated = Color(0xFFF4EEE4),
        surfaceHighest = Color(0xFFEBE2D3),
        border = Color(0xFFE6DDD0),
        borderStrong = Color(0xFFD1C4B0),
        accent = Color(0xFFB45309),
        onAccent = Color(0xFFFFFFFF),
        accentContainer = Color(0xFFFDE9CC),
        onAccentContainer = Color(0xFF6C2E04),
        secondaryAccent = Color(0xFFD97706),
        textPrimary = Color(0xFF1C1510),
        textSecondary = Color(0xFF5C5044),
        textMuted = Color(0xFF7D6F61),
        statusAvailable = Color(0xFF15803D),
        statusFillingFast = Color(0xFFB45309),
        statusSoldOut = Color(0xFF78716C),
        statusArmedBg = Color(0xFFFEF3E2),
        statusArmedBorder = Color(0xFFB45309),
        starActive = Color(0xFFB45309),
        consoleSurface = Color(0xFF1A1511),
        consoleText = Color(0xFFFCD34D),
        isDark = false
    )

    // 3. GRAND PALAIS (Velvet Premiere)
    val GrandPalaisDark = CinephilePalette(
        background = Color(0xFF0B0608),
        surface = Color(0xFF160D11),
        surfaceElevated = Color(0xFF201319),
        surfaceHighest = Color(0xFF2A1921),
        border = Color(0xFF2E1A22),
        borderStrong = Color(0xFF472835),
        accent = Color(0xFFE11D48),
        onAccent = Color(0xFFFFFFFF),
        accentContainer = Color(0xFF3E0A19),
        onAccentContainer = Color(0xFFFFB3C4),
        secondaryAccent = Color(0xFFFB7185),
        textPrimary = Color(0xFFFAF2F4),
        textSecondary = Color(0xFFBBA0A9),
        textMuted = Color(0xFF836872),
        statusAvailable = Color(0xFF22C55E),
        statusFillingFast = Color(0xFFF59E0B),
        statusSoldOut = Color(0xFF71717A),
        statusArmedBg = Color(0xFF330916),
        statusArmedBorder = Color(0xFFE11D48),
        starActive = Color(0xFFFBBF24),
        consoleSurface = Color(0xFF090406),
        consoleText = Color(0xFFFDA4AF),
        isDark = true
    )

    val GrandPalaisLight = CinephilePalette(
        background = Color(0xFFFCF8F9),
        surface = Color(0xFFFFFFFF),
        surfaceElevated = Color(0xFFF7ECEF),
        surfaceHighest = Color(0xFFF0DFE4),
        border = Color(0xFFEBD9DE),
        borderStrong = Color(0xFFD9BCC5),
        accent = Color(0xFFBE123C),
        onAccent = Color(0xFFFFFFFF),
        accentContainer = Color(0xFFFFE1E8),
        onAccentContainer = Color(0xFF750924),
        secondaryAccent = Color(0xFFE11D48),
        textPrimary = Color(0xFF1F0A11),
        textSecondary = Color(0xFF61454E),
        textMuted = Color(0xFF80616B),
        statusAvailable = Color(0xFF15803D),
        statusFillingFast = Color(0xFFD97706),
        statusSoldOut = Color(0xFF71717A),
        statusArmedBg = Color(0xFFFFEDF1),
        statusArmedBorder = Color(0xFFBE123C),
        starActive = Color(0xFFD97706),
        consoleSurface = Color(0xFF1B0C11),
        consoleText = Color(0xFFFDA4AF),
        isDark = false
    )

    // 4. DOLBY LASER
    val DolbyLaserDark = CinephilePalette(
        background = Color(0xFF060809),
        surface = Color(0xFF0F1417),
        surfaceElevated = Color(0xFF151D21),
        surfaceHighest = Color(0xFF1C262B),
        border = Color(0xFF1D282D),
        borderStrong = Color(0xFF2B3C44),
        accent = Color(0xFF10B981),
        onAccent = Color(0xFF021A12),
        accentContainer = Color(0xFF063224),
        onAccentContainer = Color(0xFFA7F3D0),
        secondaryAccent = Color(0xFF34D399),
        textPrimary = Color(0xFFF0F9F6),
        textSecondary = Color(0xFF96B0A8),
        textMuted = Color(0xFF647D76),
        statusAvailable = Color(0xFF10B981),
        statusFillingFast = Color(0xFFF59E0B),
        statusSoldOut = Color(0xFF64748B),
        statusArmedBg = Color(0xFF06291E),
        statusArmedBorder = Color(0xFF10B981),
        starActive = Color(0xFFFBBF24),
        consoleSurface = Color(0xFF05090A),
        consoleText = Color(0xFF6EE7B7),
        isDark = true
    )

    val DolbyLaserLight = CinephilePalette(
        background = Color(0xFFF5FAF8),
        surface = Color(0xFFFFFFFF),
        surfaceElevated = Color(0xFFEAF4F0),
        surfaceHighest = Color(0xFFDDECE6),
        border = Color(0xFFD6E6DF),
        borderStrong = Color(0xFFB8D1C7),
        accent = Color(0xFF047857),
        onAccent = Color(0xFFFFFFFF),
        accentContainer = Color(0xFFD1FAE5),
        onAccentContainer = Color(0xFF064E3B),
        secondaryAccent = Color(0xFF059669),
        textPrimary = Color(0xFF071A14),
        textSecondary = Color(0xFF426157),
        textMuted = Color(0xFF627E75),
        statusAvailable = Color(0xFF047857),
        statusFillingFast = Color(0xFFD97706),
        statusSoldOut = Color(0xFF64748B),
        statusArmedBg = Color(0xFFE6F8F0),
        statusArmedBorder = Color(0xFF047857),
        starActive = Color(0xFFD97706),
        consoleSurface = Color(0xFF0B1412),
        consoleText = Color(0xFF6EE7B7),
        isDark = false
    )

    fun resolve(theme: CinephileTheme, isDark: Boolean): CinephilePalette = when (theme) {
        CinephileTheme.OBSIDIAN_IMAX -> if (isDark) ObsidianImaxDark else ObsidianImaxLight
        CinephileTheme.KODAK_35MM -> if (isDark) Kodak35mmDark else Kodak35mmLight
        CinephileTheme.GRAND_PALAIS -> if (isDark) GrandPalaisDark else GrandPalaisLight
        CinephileTheme.DOLBY_LASER -> if (isDark) DolbyLaserDark else DolbyLaserLight
    }
}
