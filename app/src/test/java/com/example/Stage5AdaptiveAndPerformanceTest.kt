package com.example

import androidx.compose.ui.unit.dp
import com.example.data.MovieSearchHit
import com.example.data.MovieSearchRepository
import com.example.engine.SinglePollEngine
import com.example.parser.EnrichedShowDetails
import com.example.parser.SeatCategoryPrice
import com.example.ui.theme.AdaptiveMetrics
import com.example.ui.theme.ScreenWidthClass
import com.example.util.DateStripGenerator
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class Stage5AdaptiveAndPerformanceTest {

    @Test
    fun `DateStripGenerator supports future calendar dates beyond 10 days with chronological merge`() {
        val futurePill = DateStripGenerator.pillForDateCode("20270101", todayCode = "20261215")
        assertNotNull(futurePill)
        assertEquals("20270101", futurePill!!.dateCode)
        assertEquals("01", futurePill.dayNumber)
        assertEquals("JAN", futurePill.monthShort)
        assertEquals("FRI", futurePill.dayOfWeek)
        assertFalse(futurePill.isToday)

        assertNull(DateStripGenerator.pillForDateCode("20270230"))
        assertNull(DateStripGenerator.pillForDateCode("invalid"))

        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(2027, Calendar.JANUARY, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        assertEquals("20270101", DateStripGenerator.formatUtcMillisToDateCode(utcCal.timeInMillis))

        assertTrue(DateStripGenerator.isTodayOrFutureDateCode("20261215", todayCode = "20261215"))
        assertTrue(DateStripGenerator.isTodayOrFutureDateCode("20270101", todayCode = "20261215"))
        assertFalse(DateStripGenerator.isTodayOrFutureDateCode("20261214", todayCode = "20261215"))

        val base = DateStripGenerator.nextTenDays()
        val merged = DateStripGenerator.mergeWithCustomDates(
            basePills = base,
            selectedCodes = setOf("20270101", "20270515", base.first().dateCode),
            todayCode = base.first().dateCode
        )
        assertEquals(base.size + 2, merged.size)
        assertEquals("20270101", merged[merged.size - 2].dateCode)
        assertEquals("20270515", merged.last().dateCode)
        assertEquals(merged.map { it.dateCode }.sorted(), merged.map { it.dateCode })
    }

    @Test
    fun `AdaptiveMetrics classifies compact medium and expanded screen widths cleanly`() {
        val compact = AdaptiveMetrics.forWidth(340.dp)
        assertEquals(ScreenWidthClass.COMPACT, compact.widthClass)
        assertEquals(12.dp, compact.screenHorizontalPadding)

        val medium = AdaptiveMetrics.forWidth(400.dp)
        assertEquals(ScreenWidthClass.MEDIUM, medium.widthClass)
        assertEquals(16.dp, medium.screenHorizontalPadding)

        val expanded = AdaptiveMetrics.forWidth(720.dp)
        assertEquals(ScreenWidthClass.EXPANDED, expanded.widthClass)
        assertEquals(24.dp, expanded.screenHorizontalPadding)
    }

    @Test
    fun `MovieSearchRepository serializes and hydrates disk catalog cache for 0ms autocomplete`() = runBlocking {
        val tempFile = File.createTempFile("showradar_catalog_test", ".json")
        try {
            val hits = listOf(
                MovieSearchHit(
                    title = "Avengers: Doomsday",
                    eventCode = "ET00526306",
                    movieSlug = "avengers-doomsday",
                    citySlug = "chennai",
                    metadata = "COMING SOON \u00B7 English",
                    rawUrl = "https://in.bookmyshow.com/movies/chennai/avengers-doomsday/ET00526306",
                    sourceTier = "TIER 1 CATALOG"
                ),
                MovieSearchHit(
                    title = "Interstellar",
                    eventCode = "ET00019066",
                    movieSlug = "interstellar",
                    citySlug = "chennai",
                    metadata = "NOW SHOWING \u00B7 IMAX",
                    rawUrl = "https://in.bookmyshow.com/movies/chennai/interstellar/ET00019066",
                    sourceTier = "TIER 1 CATALOG"
                )
            )
            val savedAt = System.currentTimeMillis()
            val serialized = MovieSearchRepository.serializeCatalogHits(hits, savedAt)
            tempFile.writeText(serialized, Charsets.UTF_8)

            val roundTrip = MovieSearchRepository.deserializeCatalogHits(serialized)
            assertEquals(2, roundTrip.size)
            assertEquals("ET00526306", roundTrip.first().eventCode)

            val repo = MovieSearchRepository(cacheFile = tempFile)
            assertEquals(0, repo.getCachedCatalogCount())
            val loaded = repo.loadCachedCatalogFromDisk()
            assertEquals(2, loaded)
            assertEquals(2, repo.getCachedCatalogCount())

            val instantMatches = repo.searchCachedCatalogInstant("doomsday")
            assertEquals(1, instantMatches.size)
            assertEquals("ET00526306", instantMatches.first().eventCode)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `SinglePollEngine keeps screenName permanently while expiring seat pricing after 5 minutes`() {
        val engine = SinglePollEngine()
        val t0 = 1_700_000_000_000L
        val details = EnrichedShowDetails(
            screenName = "SCREEN 1",
            attributes = "IMAX 3D",
            categories = listOf(
                SeatCategoryPrice(priceDesc = "Prime", curPrice = "250", availStatus = "3"),
                SeatCategoryPrice(priceDesc = "Classic", curPrice = "190", availStatus = "3")
            )
        )

        engine.cacheEnrichedDetails("PVPL", "10099", details, nowMs = t0)

        // Within 5 minutes: both screenName and pricing are fresh
        val freshTime = t0 + 60_000L
        assertTrue(engine.hasFreshCachedEnrichment("PVPL", "10099", nowMs = freshTime))
        val freshLookup = engine.lookupCachedEnrichment("PVPL", "10099", nowMs = freshTime)
        assertNotNull(freshLookup)
        assertEquals("SCREEN 1", freshLookup!!.screenName)
        assertEquals("IMAX 3D", freshLookup.attributes)
        assertEquals("\u20B9190 - \u20B9250", freshLookup.formattedPriceRange())

        // After 5 minutes: pricing expires (triggers refresh), but screenName & attributes remain cached
        val staleTime = t0 + SinglePollEngine.PRICE_CACHE_TTL_MS + 1_000L
        assertFalse(engine.hasFreshCachedEnrichment("PVPL", "10099", nowMs = staleTime))
        val staleLookup = engine.lookupCachedEnrichment("PVPL", "10099", nowMs = staleTime)
        assertNotNull(staleLookup)
        assertEquals("SCREEN 1", staleLookup!!.screenName)
        assertEquals("IMAX 3D", staleLookup.attributes)
        assertTrue(staleLookup.categories.isEmpty())
        assertEquals("", staleLookup.formattedPriceRange())
    }
}
