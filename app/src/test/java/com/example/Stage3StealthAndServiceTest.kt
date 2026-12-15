package com.example

import com.example.data.MovieSearchRepository
import com.example.data.RadarDataStore
import com.example.engine.AlertDiffEngine
import com.example.model.LivePollSnapshot
import com.example.model.MatchedShowItem
import com.example.model.MatchedVenueGroup
import com.example.model.MovieTarget
import com.example.model.PersistedWatchState
import com.example.model.WatchRules
import com.example.network.FetchVerdict
import com.example.network.RadarCookieJar
import com.example.network.RadarHttpClient
import com.example.network.StealthWebViewFetcher
import com.example.network.TargetSourceType
import com.example.parser.BmsParser
import com.example.service.RadarMonitorService
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class Stage3StealthAndServiceTest {

    @Test
    fun `StealthWebViewFetcher unescapes quoted JSON string literals cleanly for BmsParser`() {
        val jsLiteral = "\"{\\\"showtimesFunctionalApi\\\":{\\\"queries\\\":{}}}\""
        val unescaped = StealthWebViewFetcher.unescapeJsEvalResult(jsLiteral)
        assertNotNull(unescaped)
        assertTrue(unescaped!!.startsWith("{"))

        val parsed = BmsParser.parseShowtimesFromJson(unescaped, "20261217")
        assertFalse(parsed.bookingsOpenCitywide)
        assertEquals(BmsParser.BOOKINGS_NOT_OPEN_NOTE, parsed.statusNote)

        assertNull(StealthWebViewFetcher.unescapeJsEvalResult("null"))
        assertNull(StealthWebViewFetcher.unescapeJsEvalResult("undefined"))
        assertNull(StealthWebViewFetcher.unescapeJsEvalResult("\"\""))
    }

    @Test
    fun `RadarCookieJar imports cf_clearance from WebView CookieManager and serves to OkHttp`() {
        val jar = RadarCookieJar()
        val imported = jar.importBrowserCookieHeader(
            originUrl = "https://in.bookmyshow.com",
            rawCookieHeader = "cf_clearance=tok_cf_999; bms_sid=abc_123; region=CHEN"
        )
        assertEquals(3, imported)
        assertTrue(jar.hasCookie("in.bookmyshow.com", "cf_clearance"))

        val loaded = jar.loadForRequest(
            "https://in.bookmyshow.com/movies/chennai/avengers-doomsday/buytickets/ET00526306/20261217".toHttpUrl()
        )
        val byName = loaded.associateBy { it.name }
        assertEquals("tok_cf_999", byName["cf_clearance"]?.value)
        assertEquals("abc_123", byName["bms_sid"]?.value)
    }

    @Test
    fun `MovieSearchRepository parses Tier 1 Explore catalog and supports 0ms fuzzy filtering`() {
        val repo = MovieSearchRepository()
        val exploreHtml = """
            <html><script>window.__INITIAL_STATE__ = {
              "explore": {
                "cards": [
                  {
                    "title": "Coolie",
                    "eventCode": "ET00395817",
                    "ctaUrl": "/movies/chennai/coolie/ET00395817",
                    "language": "Tamil"
                  },
                  {
                    "title": "Avengers: Doomsday",
                    "eventCode": "ET00526306",
                    "ctaUrl": "/movies/chennai/avengers-doomsday/ET00526306",
                    "language": "English"
                  }
                ]
              }
            };</script></html>
        """.trimIndent()

        val hits = repo.parseExploreCatalogPayload(exploreHtml, "NOW SHOWING")
        assertEquals(2, hits.size)
        assertEquals("coolie", hits.first { it.eventCode == "ET00395817" }.movieSlug)

        val fuzzyMatches = repo.filterHitsFuzzily(hits, "avngrs")
        assertEquals(1, fuzzyMatches.size)
        assertEquals("ET00526306", fuzzyMatches.first().eventCode)
    }

    @Test
    fun `MovieSearchRepository Tier 2 scrapes movie links and JSON_API skips HTML state validation`() {
        val repo = MovieSearchRepository()
        val renderedHtml = """
            <div class="search-results">
              <a href="/movies/chennai/eetha/ET00599123">Eetha</a>
            </div>
        """.trimIndent()
        val scraped = repo.extractMovieLinksFromHtml(renderedHtml, "WEB SEARCH")
        assertEquals(1, scraped.size)
        assertEquals("ET00599123", scraped.first().eventCode)
        assertEquals("eetha", scraped.first().movieSlug)

        val jsonVerdict = RadarHttpClient.classifyResponse(
            statusCode = 200,
            headers = mapOf("content-type" to "application/json"),
            bodyText = """{"hits":[{"TITLE":"Eetha","CODE":"ET00599123","TYPE":"MT"}]}""",
            sourceType = TargetSourceType.JSON_API
        )
        assertEquals(FetchVerdict.Ok, jsonVerdict)
    }

    @Test
    fun `RadarMonitorService exponential backoff and poll cadence match bms_watch rules`() {
        assertEquals(120, RadarMonitorService.computeNextBackoffSeconds(0))
        assertEquals(240, RadarMonitorService.computeNextBackoffSeconds(120))
        assertEquals(480, RadarMonitorService.computeNextBackoffSeconds(240))
        assertEquals(960, RadarMonitorService.computeNextBackoffSeconds(480))
        assertEquals(1800, RadarMonitorService.computeNextBackoffSeconds(960))
        assertEquals(1800, RadarMonitorService.computeNextBackoffSeconds(1800))

        // Floor of 30s with +/- 5s jitter
        assertEquals(30, RadarMonitorService.computeNextPollDelaySeconds(10, 0, 0))
        assertEquals(35, RadarMonitorService.computeNextPollDelaySeconds(30, 0, 5))
        assertEquals(25, RadarMonitorService.computeNextPollDelaySeconds(30, 0, -5))
        assertEquals(120, RadarMonitorService.computeNextPollDelaySeconds(30, 120, 0))
    }

    @Test
    fun `Persisted watch state diffs new shows, reopened sold-out seats, and serializes losslessly`() {
        val soldOutShow = MatchedShowItem(
            id = "pvr_palazzo_101_0700PM",
            time = "07:00 PM",
            timeCode = "1900",
            availStatus = "0",
            statusDot = "\u26AB",
            statusText = "Sold Out",
            screenAndFormatLabel = "IMAX 2D",
            sectionTitle = "IMAX",
            priceRange = "\u20B9450",
            seatMapUrl = "https://in.bookmyshow.com/movies/chennai/seat-layout/ET00526306/PVPL/101/20261217",
            isSoldOut = true,
            isEnriched = true
        )
        val snap1 = LivePollSnapshot(
            polledAtLabel = "12:00:00",
            engineLabel = "BMS [OKHTTP]",
            httpCode = 200,
            verdict = FetchVerdict.Ok,
            payloadFormatted = "1,200 KB",
            payloadCompact = "1200KB",
            latencyMs = 240,
            targetDateCode = "20261217",
            pageDate = "20261217",
            dateOpen = true,
            stripDates = listOf("20261217"),
            totalVenuesOnPage = 1,
            totalShowsOnDate = 1,
            matchedVenueGroups = listOf(
                MatchedVenueGroup(
                    venueId = "pvr_palazzo",
                    venueName = "PVR Palazzo",
                    bmsCode = "PVPL",
                    districtCode = "",
                    venueUrl = null,
                    totalShowsAtVenue = 1,
                    matchedShows = listOf(soldOutShow),
                    enrichedFromVenuePage = true
                )
            ),
            totalMatchedShows = 1
        )

        val target = MovieTarget(
            movieName = "Avengers: Doomsday",
            eventCode = "ET00526306",
            resolvedPollingUrl = "https://in.bookmyshow.com/movies/chennai/avengers-doomsday/buytickets/ET00526306/20261217"
        )
        val rules = WatchRules(newShowsAdded = true, soldOutSeatsReopen = true, dateOpensCitywide = true)

        val diff1 = AlertDiffEngine.evaluateAndUpdate(PersistedWatchState(), snap1, target, rules)
        assertEquals(1, diff1.newShowsDetected)
        assertEquals(0, diff1.reopenedShowsDetected)
        assertEquals(setOf("20261217"), diff1.updatedState.knownOpenDates)

        val reopenedShow = soldOutShow.copy(availStatus = "2", isSoldOut = false)
        val snap2 = snap1.copy(
            matchedVenueGroups = listOf(
                snap1.matchedVenueGroups.first().copy(matchedShows = listOf(reopenedShow))
            )
        )
        val diff2 = AlertDiffEngine.evaluateAndUpdate(diff1.updatedState, snap2, target, rules)
        assertEquals(0, diff2.newShowsDetected)
        assertEquals(1, diff2.reopenedShowsDetected)

        val serialized = RadarDataStore.serializeWatchState(diff2.updatedState)
        val roundTripped = RadarDataStore.deserializeWatchState(serialized)
        assertEquals("ET00526306", roundTripped.eventCode)
        assertEquals(diff2.updatedState.knownShowStatuses, roundTripped.knownShowStatuses)
        assertEquals(setOf("20261217"), roundTripped.knownOpenDates)
    }
}
