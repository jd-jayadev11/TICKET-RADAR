package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class ScreenWidthClass {
    COMPACT,
    MEDIUM,
    EXPANDED
}

@Immutable
data class AdaptiveMetrics(
    val widthClass: ScreenWidthClass,
    val screenHorizontalPadding: Dp,
    val cardPadding: Dp,
    val itemSpacing: Dp,
    val maxContentWidth: Dp
) {
    val isCompact: Boolean get() = widthClass == ScreenWidthClass.COMPACT
    val isExpanded: Boolean get() = widthClass == ScreenWidthClass.EXPANDED

    companion object {
        fun forWidth(maxWidth: Dp, fontScale: Float = 1f): AdaptiveMetrics {
            val effectiveWidth = maxWidth / fontScale.coerceAtLeast(1f)
            return when {
                effectiveWidth < 360.dp -> AdaptiveMetrics(
                    widthClass = ScreenWidthClass.COMPACT,
                    screenHorizontalPadding = 12.dp,
                    cardPadding = 12.dp,
                    itemSpacing = 10.dp,
                    maxContentWidth = 720.dp
                )
                effectiveWidth < 600.dp -> AdaptiveMetrics(
                    widthClass = ScreenWidthClass.MEDIUM,
                    screenHorizontalPadding = 16.dp,
                    cardPadding = 16.dp,
                    itemSpacing = 14.dp,
                    maxContentWidth = 720.dp
                )
                else -> AdaptiveMetrics(
                    widthClass = ScreenWidthClass.EXPANDED,
                    screenHorizontalPadding = 24.dp,
                    cardPadding = 16.dp,
                    itemSpacing = 16.dp,
                    maxContentWidth = 760.dp
                )
            }
        }
    }
}

val LocalAdaptiveMetrics = compositionLocalOf { AdaptiveMetrics.forWidth(400.dp) }
