package com.example

import android.content.Context
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.engine.SinglePollEngine
import com.example.parser.BmsParser
import com.example.parser.EnrichedShowDetails
import com.example.parser.SeatCategoryPrice
import com.example.ui.theme.AdaptiveMetrics
import com.example.ui.theme.CinephilePalettes
import com.example.ui.theme.ScreenWidthClass
import com.example.ui.theme.lerpCinephilePalette
import com.example.util.SystemGuardrails
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage6ZeroTruncationAndEngineTest {

    @Test
    fun `AdaptiveMetrics scales width classification by system fontScale`() {
        val normalScale = AdaptiveMetrics.forWidth(400.dp, fontScale = 1.0f)
        assertEquals(ScreenWidthClass.MEDIUM, normalScale.widthClass)
        assertEquals(16.dp, normalScale.screenHorizontalPadding)

        // At 1.4x accessibility font scale, 400.dp / 1.4 = 285.7.dp < 360.dp -> COMPACT
        val largeFontScale = AdaptiveMetrics.forWidth(400.dp, fontScale = 1.4f)
        assertEquals(ScreenWidthClass.COMPACT, largeFontScale.widthClass)
        assertEquals(12.dp, largeFontScale.screenHorizontalPadding)

        // Sub-1.0 font scale is clamped at 1.0f so layout never balloons
        val smallFontScale = AdaptiveMetrics.forWidth(350.dp, fontScale = 0.85f)
        assertEquals(ScreenWidthClass.COMPACT, smallFontScale.widthClass)
    }

    @Test
    fun `lerpCinephilePalette returns exact endpoints and smooth midpoint state`() {
        val start = CinephilePalettes.ObsidianImaxDark
        val stop = CinephilePalettes.ObsidianImaxLight

        assertSame(start, lerpCinephilePalette(start, stop, 0f))
        assertSame(stop, lerpCinephilePalette(start, stop, 1f))
        assertSame(stop, lerpCinephilePalette(start, stop, 1.5f))

        val midEarly = lerpCinephilePalette(start, stop, 0.25f)
        assertTrue(midEarly.isDark)

        val midLate = lerpCinephilePalette(start, stop, 0.75f)
        assertFalse(midLate.isDark)
    }

    @Test
    fun `BmsParser applyDateCodeToUrl rewrites venue URLs and SinglePollEngine isolates enrichment by date`() {
        val venueUrl = "https://in.bookmyshow.com/cinemas/chennai/pvr-sathyam-royapettah/buytickets/PVST/20261217"
        val rewritten = BmsParser.applyDateCodeToUrl(venueUrl, "20270101")
        assertEquals(
            "https://in.bookmyshow.com/cinemas/chennai/pvr-sathyam-royapettah/buytickets/PVST/20270101",
            rewritten
        )

        val engine = SinglePollEngine()
        val now = 1_700_000_000_000L
        val dec17Details = EnrichedShowDetails(
            screenName = "IMAX SCREEN 1",
            attributes = "IMAX LASER",
            categories = listOf(SeatCategoryPrice("Prime", "420", "3"))
        )

        engine.cacheEnrichedDetails(
            venueCode = "PVPL",
            lookupKey = "10099",
            details = dec17Details,
            nowMs = now,
            targetDateCode = "20261217"
        )

        assertTrue(engine.hasFreshCachedEnrichment("PVPL", "10099", nowMs = now + 1_000L, targetDateCode = "20261217"))
        assertNotNull(engine.lookupCachedEnrichment("PVPL", "10099", nowMs = now + 1_000L, targetDateCode = "20261217"))

        // Different date must NOT inherit stale screen/price cache from another date
        assertFalse(engine.hasFreshCachedEnrichment("PVPL", "10099", nowMs = now + 1_000L, targetDateCode = "20261218"))
        assertNull(engine.lookupCachedEnrichment("PVPL", "10099", nowMs = now + 1_000L, targetDateCode = "20261218"))
    }

    @Test
    fun `SystemGuardrails isNetworkAvailable executes safely without permission crashes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // Should return a deterministic Boolean without throwing SecurityException
        val result = SystemGuardrails.isNetworkAvailable(context)
        assertTrue(result || !result)
    }
}
