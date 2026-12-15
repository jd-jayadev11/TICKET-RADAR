package com.example

import com.example.network.FetchVerdict
import com.example.network.RadarHttpClient
import com.example.network.TargetSourceType
import com.example.parser.BmsParser
import com.example.parser.DistrictParser
import com.example.parser.ScreenMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage2ParserEngineTest {

    @Test
    fun `WAF classifier matches bms_watch precedence including passive challenge-platform`() {
        // Normal BMS page contains passive Cloudflare challenge-platform script AND __INITIAL_STATE__ -> OK
        val normalHtml = """
            <html><script src="/cdn-cgi/challenge-platform/h/b"></script>
            <script>window.__INITIAL_STATE__ = {"ok":true};</script></html>
        """.trimIndent()
        assertEquals(
            FetchVerdict.Ok,
            RadarHttpClient.classifyResponse(200, emptyMap(), normalHtml, TargetSourceType.BMS)
        )

        // Cloudflare challenge without __INITIAL_STATE__ -> CHALLENGE
        val cfHtml = "<html><title>Just a moment...</title><div class='cf-chl'>verify you are human</div></html>"
        assertTrue(
            RadarHttpClient.classifyResponse(403, mapOf("cf-ray" to "abc"), cfHtml, TargetSourceType.BMS) is FetchVerdict.Challenge
        )

        // cf-mitigated: challenge header -> CHALLENGE even with 200
        assertTrue(
            RadarHttpClient.classifyResponse(200, mapOf("cf-mitigated" to "challenge"), normalHtml, TargetSourceType.BMS) is FetchVerdict.Challenge
        )

        // Empty body with cf-ray -> CHALLENGE (empty)
        val emptyCf = RadarHttpClient.classifyResponse(403, mapOf("cf-ray" to "123"), "   ", TargetSourceType.BMS)
        assertEquals(FetchVerdict.Challenge(empty = true), emptyCf)

        // HTTP 429 without challenge markers -> BLOCKED
        assertEquals(
            FetchVerdict.Blocked,
            RadarHttpClient.classifyResponse(429, emptyMap(), "rate limited", TargetSourceType.BMS)
        )
    }

    @Test
    fun `digit-safe fuzzy matcher prevents 2D matching 3D and matches screen variations`() {
        assertFalse(ScreenMatcher.fuzzyContains("3D", "English LASER 4K 2D"))
        assertTrue(ScreenMatcher.fuzzyContains("3D", "English IMAX 3D"))
        assertFalse(ScreenMatcher.fuzzyContains("AUDI 3 3D", "AUDI 2 3D DOLBY 7.1"))
        assertTrue(ScreenMatcher.fuzzyContains("AUDI 3 3D", "AUDI 3 3D DOLBY 7.1"))
        assertFalse(ScreenMatcher.fuzzyContains("Dolby Cinema", "LASER 4K DOLBY ATMOS"))
        assertTrue(ScreenMatcher.fuzzyContains("Dolby Cinema", "DOLBY CINEMA 3D"))
        assertTrue(ScreenMatcher.fuzzyContains("HDR by Barco", "PCX HDR by BARCO"))
    }

    @Test
    fun `BmsParser extracts initial state, showtimes, venue enrichment, and seat-map deep link`() {
        val sampleHtml = """
            <!doctype html><html><body>
            <script>
            window.__INITIAL_STATE__ = {
              "showtimesFunctionalApi": {
                "queries": {
                  "fetchPrimaryDynamic({\"dateCode\":\"20261217\"})": {
                    "status": "fulfilled",
                    "originalArgs": { "dateCode": "20261217" },
                    "data": {
                      "data": {
                        "additionalData": { "dateCode": "20261217" },
                        "topStickyWidgets": [
                          { "id": "20261217", "cta": { "type": "dateSelector" } },
                          { "id": "20261218", "cta": { "type": "dateSelector" } }
                        ],
                        "showtimeWidgets": [
                          {
                            "type": "venue-card",
                            "additionalData": {
                              "venueCode": "PVPZ",
                              "venueName": "PVR: Palazzo, Nexus Vijaya Mall"
                            },
                            "header": {
                              "cta": {
                                "additionalData": {
                                  "redirectionUrl": "/buytickets/pvr-palazzo-chennai/cinema-chen-PVPZ-MT/20261217"
                                }
                              }
                            },
                            "showtimesSections": [
                              {
                                "text": [{ "components": [{ "text": "English" }, { "text": "IMAX 3D" }] }],
                                "additionalData": { "eventCode": "ET00526306" },
                                "showtimes": [
                                  {
                                    "title": "09:00 AM",
                                    "screenAttr": "IMAX LASER 3D",
                                    "additionalData": {
                                      "showTimeCode": "0900",
                                      "showDateCode": "20261217",
                                      "sessionId": "10455",
                                      "availStatus": "3"
                                    }
                                  },
                                  {
                                    "title": "01:15 PM",
                                    "screenAttr": "4K LASER 2D",
                                    "additionalData": {
                                      "showTimeCode": "1315",
                                      "showDateCode": "20261217",
                                      "sessionId": "10456",
                                      "availStatus": "0"
                                    }
                                  }
                                ]
                              }
                            ]
                          }
                        ]
                      }
                    }
                  }
                }
              }
            };
            window.__OTHER__ = {"note": "braces } inside string"};
            </script></body></html>
        """.trimIndent()

        val parsed = BmsParser.parseShowtimes(sampleHtml, "20261217")
        assertTrue(parsed.dateOpen)
        assertEquals("20261217", parsed.pageDate)
        assertEquals(listOf("20261217", "20261218"), parsed.stripDates)
        assertEquals(1, parsed.venues.size)

        val palazzo = parsed.venues.first()
        assertEquals("PVPZ", palazzo.venueCode)
        assertEquals(
            "https://in.bookmyshow.com/buytickets/pvr-palazzo-chennai/cinema-chen-PVPZ-MT/20261217",
            palazzo.venueUrl
        )
        assertEquals(2, palazzo.shows.size)

        val imaxShow = palazzo.shows.first()
        val seatLink = BmsParser.buildSeatMapUrl(
            citySlug = "chennai",
            eventCode = imaxShow.eventCode,
            venueCode = palazzo.venueCode,
            sessionId = imaxShow.sessionId,
            dateCode = imaxShow.dateCode,
            venueUrl = palazzo.venueUrl,
            primaryUrl = "https://in.bookmyshow.com/movies/chennai/demo/ET00526306"
        )
        assertEquals(
            "https://in.bookmyshow.com/movies/chennai/seat-layout/ET00526306/PVPZ/10455/20261217",
            seatLink
        )

        // Secondary venue page enrichment test
        val venuePageHtml = """
            <html><script>window.__INITIAL_STATE__ = {
              "events": [{
                "EventTitle": "Interstellar IMAX",
                "ChildEvents": [{
                  "ShowTimes": [{
                    "SessionId": "10455",
                    "ShowTime": "09:00 AM",
                    "ShowDateTime": "202612170900",
                    "ScreenName": "SCREEN 1",
                    "Attributes": "IMAX 3D",
                    "Categories": [
                      { "PriceDesc": "BUDGET", "CurPrice": "190.00", "AvailStatus": "3" },
                      { "PriceDesc": "RECLINER", "CurPrice": "650.00", "AvailStatus": "2" }
                    ]
                  }]
                }]
              }]
            };</script></html>
        """.trimIndent()

        val details = BmsParser.parseVenuePageDetails(venuePageHtml, "Interstellar IMAX", "20261217")
        val enriched = details["10455"]!!
        assertEquals("SCREEN 1", enriched.screenName)
        assertEquals("\u20B9190 - \u20B9650", enriched.formattedPriceRange())
    }

    @Test
    fun `DistrictParser extracts venues and showtimes from NEXT_DATA`() {
        val districtHtml = """
            <html><script id="__NEXT_DATA__" type="application/json">{
              "props": {
                "pageProps": {
                  "cinemas": [
                    {
                      "cinemaId": "CD1022244",
                      "cinemaName": "PVR Sathyam, Royapettah",
                      "bookingUrl": "/movies/sathyam-booking",
                      "shows": [
                        {
                          "showTime": "10:15 AM",
                          "screenName": "SATHYAM MAIN",
                          "format": "4K DOLBY ATMOS",
                          "status": "AVAILABLE",
                          "minPrice": 190,
                          "maxPrice": 260,
                          "bookingUrl": "https://www.district.in/movies/seat-map/123"
                        }
                      ]
                    }
                  ]
                }
              }
            }</script></html>
        """.trimIndent()

        val parsed = DistrictParser.parseShowtimes(districtHtml, "https://www.district.in/movies/demo")
        assertEquals(1, parsed.venues.size)
        assertEquals("CD1022244", parsed.venues.first().cinemaCode)
        assertEquals("10:15 AM", parsed.venues.first().shows.first().time)
        assertEquals("\u20B9190 - \u20B9260", parsed.venues.first().shows.first().priceRange)
        assertEquals("https://www.district.in/movies/seat-map/123", parsed.venues.first().shows.first().bookingUrl)
    }
}
