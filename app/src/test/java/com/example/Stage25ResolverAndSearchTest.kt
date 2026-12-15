package com.example

import com.example.data.MovieSearchRepository
import com.example.model.SourcePlatform
import com.example.parser.BmsParser
import com.example.util.BmsUrlResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage25ResolverAndSearchTest {

    @Test
    fun `synthesizes exact canonical buytickets URL with movieSlug BEFORE buytickets`() {
        val url = BmsUrlResolver.synthesizeCanonicalBmsUrl(
            citySlug = "chennai",
            movieSlug = "avengers-doomsday",
            eventCode = "ET00526306",
            selectedDateCode = "20261217"
        )
        assertEquals(
            "https://in.bookmyshow.com/movies/chennai/avengers-doomsday/buytickets/ET00526306/20261217",
            url
        )
    }

    @Test
    fun `converts unreleased BMS movie info or trailer share link into canonical buytickets URL`() {
        val shared = "Check out Avengers: Doomsday on BookMyShow! https://in.bookmyshow.com/movies/chennai/avengers-doomsday/ET00526306/trailer"
        val resolved = BmsUrlResolver.parseAndSynthesize(shared, selectedDateCode = "20261217")

        assertEquals(SourcePlatform.BMS_PRIMARY, resolved.platform)
        assertEquals("ET00526306", resolved.eventCode)
        assertEquals("avengers-doomsday", resolved.movieSlug)
        assertEquals("chennai", resolved.citySlug)
        assertEquals(
            "https://in.bookmyshow.com/movies/chennai/avengers-doomsday/buytickets/ET00526306/20261217",
            resolved.canonicalPollingUrl
        )
    }

    @Test
    fun `detects bmshw short links for HTTP redirect resolution`() {
        assertTrue(BmsUrlResolver.isShortRedirectUrl("Check this out https://bmshw.co/abc123"))
        assertTrue(BmsUrlResolver.isShortRedirectUrl("https://bit.ly/bms-movie"))
        assertFalse(BmsUrlResolver.isShortRedirectUrl("https://in.bookmyshow.com/movies/chennai/coolie/ET00395817"))
    }

    @Test
    fun `MovieSearchRepository filters QUICKSEARCH strictly for movies with ET codes`() {
        val repo = MovieSearchRepository()
        val payload = """
            {
              "hits": [
                {
                  "TITLE": "Avengers: Doomsday",
                  "CODE": "ET00526306",
                  "TYPE": "MT",
                  "LANG": "English",
                  "FORMAT": "IMAX 3D",
                  "RDATE": "2026",
                  "URL": "/movies/chennai/avengers-doomsday/ET00526306"
                },
                {
                  "TITLE": "PVR Palazzo Chennai",
                  "CODE": "PVPZ",
                  "TYPE": "VN",
                  "URL": "/cinemas/chennai/pvr-palazzo/PVPZ"
                },
                {
                  "TITLE": "Standup Comedy Live",
                  "CODE": "CT00012345",
                  "TYPE": "CT"
                }
              ]
            }
        """.trimIndent()

        val hits = repo.parseQuickSearchPayload(payload)
        assertEquals(1, hits.size)
        assertEquals("Avengers: Doomsday", hits.first().title)
        assertEquals("ET00526306", hits.first().eventCode)
        assertEquals("avengers-doomsday", hits.first().movieSlug)
        assertTrue(hits.first().metadata.contains("IMAX 3D"))
    }

    @Test
    fun `unreleased movie synopsis HTML returns standby result instead of PageError`() {
        val unreleasedSynopsisHtml = """
            <!doctype html><html><body><script>
            window.__INITIAL_STATE__ = {
              "synopsisApi": { "movie": "Avengers: Doomsday" },
              "showtimesFunctionalApi": { "queries": {} }
            };
            </script></body></html>
        """.trimIndent()

        val parsed = BmsParser.parseShowtimes(unreleasedSynopsisHtml, "20261217")
        assertFalse(parsed.dateOpen)
        assertFalse(parsed.bookingsOpenCitywide)
        assertTrue(parsed.venues.isEmpty())
        assertEquals("BOOKINGS NOT OPEN YET \u2014 WATCHING", parsed.statusNote)
    }
}
