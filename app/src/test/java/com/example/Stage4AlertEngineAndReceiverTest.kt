package com.example

import android.os.Build
import com.example.data.RadarDataStore
import com.example.engine.AlertDiffEngine
import com.example.engine.DispatchableAlert
import com.example.model.AlertEventType
import com.example.model.AlertHistoryItem
import com.example.model.LivePollSnapshot
import com.example.model.MatchedShowItem
import com.example.model.MatchedVenueGroup
import com.example.model.MovieTarget
import com.example.model.PersistedWatchState
import com.example.model.WatchRules
import com.example.network.FetchVerdict
import com.example.notification.AlertNotifier
import com.example.receiver.BootCompletedReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class Stage4AlertEngineAndReceiverTest {

    private val defaultTarget = MovieTarget(
        movieName = "Avengers: Doomsday",
        eventCode = "ET00526306",
        resolvedPollingUrl = "https://in.bookmyshow.com/movies/chennai/avengers-doomsday/buytickets/ET00526306/20261217",
        fallbackDistrictUrl = "https://www.district.in/movies/avengers-doomsday-chennai"
    )

    private fun sampleShow(
        sessionId: String,
        time: String,
        availStatus: String = "3",
        isSoldOut: Boolean = availStatus == "0"
    ): MatchedShowItem = MatchedShowItem(
        id = "pvr_palazzo_$sessionId",
        sessionId = sessionId,
        time = time,
        timeCode = "1015",
        availStatus = availStatus,
        statusDot = when (availStatus) {
            "0" -> "\u26AB"
            "1", "2" -> "\uD83D\uDFE1"
            else -> "\uD83D\uDFE2"
        },
        statusText = when (availStatus) {
            "0" -> "Sold Out"
            "1", "2" -> "Filling Fast"
            else -> "Available"
        },
        screenAndFormatLabel = "SCREEN 1 \u00B7 IMAX 3D",
        sectionTitle = "IMAX 3D",
        priceRange = "\u20B9190 - \u20B9250",
        categoryPricingSummary = "Prime \u20B9250 \u00B7 Classic \u20B9190",
        seatMapUrl = "https://in.bookmyshow.com/movies/chennai/seat-layout/ET00526306/PVPL/$sessionId/20261217",
        isSoldOut = isSoldOut,
        isEnriched = true
    )

    private fun snapshotWithShows(
        shows: List<MatchedShowItem>,
        dateOpen: Boolean = true,
        totalVenues: Int = 6
    ): LivePollSnapshot = LivePollSnapshot(
        polledAtLabel = "09:15:00",
        engineLabel = "BMS [OKHTTP]",
        httpCode = 200,
        verdict = FetchVerdict.Ok,
        payloadFormatted = "980 KB",
        payloadCompact = "980KB",
        latencyMs = 190,
        targetDateCode = "20261217",
        pageDate = "20261217",
        dateOpen = dateOpen,
        stripDates = if (dateOpen) listOf("20261217") else emptyList(),
        totalVenuesOnPage = totalVenues,
        totalShowsOnDate = shows.size,
        matchedVenueGroups = if (shows.isEmpty()) {
            emptyList()
        } else {
            listOf(
                MatchedVenueGroup(
                    venueId = "pvr_palazzo",
                    venueName = "PVR Palazzo",
                    venueArea = "Nexus Vijaya Mall, Vadapalani",
                    bmsCode = "PVPL",
                    districtCode = "",
                    venueUrl = "https://in.bookmyshow.com/buytickets/pvr-palazzo-the-nexus-vijaya-mall-chennai/cinema-chen-PVPL-MT/20261217",
                    totalShowsAtVenue = shows.size,
                    matchedShows = shows,
                    enrichedFromVenuePage = true
                )
            )
        },
        totalMatchedShows = shows.size
    )

    @Test
    fun `AlertDiffEngine emits NEW_SHOW, skips unchanged, emits SEATS_REOPENED on 0 to 2, and respects mute`() {
        val rules = WatchRules(newShowsAdded = true, soldOutSeatsReopen = true, dateOpensCitywide = true)
        val soldOut = sampleShow("10099", "10:15 AM", availStatus = "0", isSoldOut = true)

        // Poll 1: New show appears (Sold Out initially) -> NEW_SHOW alert & state records "0"
        val res1 = AlertDiffEngine.evaluateAndUpdate(
            previous = PersistedWatchState(),
            snapshot = snapshotWithShows(listOf(soldOut)),
            target = defaultTarget,
            watchRules = rules
        )
        assertEquals(1, res1.newShowsDetected)
        assertEquals(1, res1.alertsToDispatch.size)
        val firstAlert = res1.alertsToDispatch.first() as DispatchableAlert.SingleShow
        assertEquals(AlertEventType.NEW_SHOW, firstAlert.eventType)
        assertEquals("20261217|PVPL|10099", firstAlert.showKey)
        assertEquals("0", res1.updatedState.knownShowStatuses["20261217|PVPL|10099"])

        // Poll 2: Unchanged sold-out status -> 0 alerts
        val res2 = AlertDiffEngine.evaluateAndUpdate(
            previous = res1.updatedState,
            snapshot = snapshotWithShows(listOf(soldOut)),
            target = defaultTarget,
            watchRules = rules
        )
        assertEquals(0, res2.alertsToDispatch.size)

        // Poll 3: Sold-out flips 0 -> 2 (Filling Fast) -> SEATS_REOPENED alert
        val reopened = sampleShow("10099", "10:15 AM", availStatus = "2", isSoldOut = false)
        val res3 = AlertDiffEngine.evaluateAndUpdate(
            previous = res2.updatedState,
            snapshot = snapshotWithShows(listOf(reopened)),
            target = defaultTarget,
            watchRules = rules
        )
        assertEquals(1, res3.reopenedShowsDetected)
        assertEquals(1, res3.alertsToDispatch.size)
        assertEquals(AlertEventType.SEATS_REOPENED, res3.alertsToDispatch.first().eventType)

        // Poll 4: Muted show flips back 0 -> 3 -> silently skipped
        val mutedState = res1.updatedState.copy(mutedShowKeys = setOf("20261217|PVPL|10099"))
        val available = sampleShow("10099", "10:15 AM", availStatus = "3", isSoldOut = false)
        val res4 = AlertDiffEngine.evaluateAndUpdate(
            previous = mutedState,
            snapshot = snapshotWithShows(listOf(available)),
            target = defaultTarget,
            watchRules = rules
        )
        assertEquals(0, res4.alertsToDispatch.size)
        assertEquals("3", res4.updatedState.knownShowStatuses["20261217|PVPL|10099"])
    }

    @Test
    fun `AlertDiffEngine groups full venue drop above MAX_SEPARATE_ALERTS = 3 into 1 combined alert`() {
        val rules = WatchRules(newShowsAdded = true, soldOutSeatsReopen = true, dateOpensCitywide = true)

        // Exactly 3 shows -> 3 individual SingleShow alerts
        val threeShows = listOf(
            sampleShow("101", "10:15 AM"),
            sampleShow("102", "01:45 PM"),
            sampleShow("103", "05:30 PM")
        )
        val res3 = AlertDiffEngine.evaluateAndUpdate(
            previous = PersistedWatchState(),
            snapshot = snapshotWithShows(threeShows),
            target = defaultTarget,
            watchRules = rules
        )
        assertEquals(3, res3.alertsToDispatch.size)
        assertTrue(res3.alertsToDispatch.all { it is DispatchableAlert.SingleShow })

        // 4 shows in one poll -> 1 GroupedVenueDrop alert
        val fourShows = threeShows + sampleShow("104", "09:15 PM")
        val res4 = AlertDiffEngine.evaluateAndUpdate(
            previous = PersistedWatchState(),
            snapshot = snapshotWithShows(fourShows),
            target = defaultTarget,
            watchRules = rules
        )
        assertEquals(1, res4.alertsToDispatch.size)
        val grouped = res4.alertsToDispatch.first() as DispatchableAlert.GroupedVenueDrop
        assertEquals(4, grouped.shows.size)
        assertEquals(AlertEventType.GROUPED_DROP, grouped.eventType)
    }

    @Test
    fun `AlertDiffEngine fires DATE_OPENED_CITYWIDE when date unlocks with zero watched-screen matches`() {
        val rules = WatchRules(newShowsAdded = true, soldOutSeatsReopen = true, dateOpensCitywide = true)
        val citywideOpenSnap = snapshotWithShows(shows = emptyList(), dateOpen = true, totalVenues = 14)

        val res1 = AlertDiffEngine.evaluateAndUpdate(
            previous = PersistedWatchState(),
            snapshot = citywideOpenSnap,
            target = defaultTarget,
            watchRules = rules
        )
        assertTrue(res1.dateOpenedCitywide)
        assertEquals(1, res1.alertsToDispatch.size)
        assertTrue(res1.alertsToDispatch.first() is DispatchableAlert.DateOpenedCitywide)

        // Second poll for same already-known open date does not repeat citywide alert
        val res2 = AlertDiffEngine.evaluateAndUpdate(
            previous = res1.updatedState,
            snapshot = citywideOpenSnap,
            target = defaultTarget,
            watchRules = rules
        )
        assertFalse(res2.dateOpenedCitywide)
        assertEquals(0, res2.alertsToDispatch.size)
    }

    @Test
    fun `AlertNotifier formats clean cinephile title and expanded pricing body with unique requestCodes`() {
        val singleAlert = DispatchableAlert.SingleShow(
            eventType = AlertEventType.SEATS_REOPENED,
            movieTitle = "Avengers: Doomsday",
            dateCode = "20261217",
            formattedDateLabel = "Thu, 17 Dec",
            venueName = "PVR Palazzo",
            venueArea = "Nexus Vijaya Mall, Vadapalani",
            venueCode = "PVPL",
            show = sampleShow("10099", "10:15 AM", availStatus = "3"),
            primaryBookUrl = "https://in.bookmyshow.com/movies/chennai/seat-layout/ET00526306/PVPL/10099/20261217",
            districtUrl = AlertDiffEngine.DEFAULT_DISTRICT_CHENNAI_URL,
            showKey = "20261217|PVPL|10099"
        )

        val formatted = AlertNotifier.formatAlertContent(singleAlert)
        assertEquals("10:15 AM \u00B7 SEATS OPEN \uD83D\uDFE2 \u00B7 PVR Palazzo", formatted.title)
        assertTrue(formatted.expandedBody.contains("Show: 10:15 AM \u00B7 SCREEN 1 \u00B7 IMAX 3D"))
        assertTrue(formatted.expandedBody.contains("Venue: PVR Palazzo, Nexus Vijaya Mall, Vadapalani"))
        assertTrue(formatted.expandedBody.contains("Movie: Avengers: Doomsday \u00B7 Thu, 17 Dec"))
        assertTrue(formatted.expandedBody.contains("Status: \uD83D\uDFE2 Available \u00B7 Prime \u20B9250 \u00B7 Classic \u20B9190"))

        val req1 = AlertNotifier.nextRequestCode()
        val req2 = AlertNotifier.nextRequestCode()
        assertNotEquals(req1, req2)
    }

    @Test
    fun `BootCompletedReceiver uses Android 15 safe tap-to-resume on API 35+ and persists muted keys + recent alerts`() {
        assertTrue(BootCompletedReceiver.shouldUseTapToResumeOnBoot(Build.VERSION_CODES.VANILLA_ICE_CREAM))
        assertTrue(BootCompletedReceiver.shouldUseTapToResumeOnBoot(36))
        assertFalse(BootCompletedReceiver.shouldUseTapToResumeOnBoot(Build.VERSION_CODES.UPSIDE_DOWN_CAKE))

        val state = PersistedWatchState(
            eventCode = "ET00526306",
            knownShowStatuses = mapOf("20261217|PVPL|10099" to "3"),
            knownOpenDates = setOf("20261217"),
            mutedShowKeys = setOf("20261217|PVPL|10099", "20261217|SPIP|20411"),
            updatedAtEpochMs = 1734400000000L
        )
        val roundTrippedState = RadarDataStore.deserializeWatchState(RadarDataStore.serializeWatchState(state))
        assertEquals(state.mutedShowKeys, roundTrippedState.mutedShowKeys)
        assertEquals(state.knownShowStatuses, roundTrippedState.knownShowStatuses)

        val history = listOf(
            AlertHistoryItem(
                id = "alert_1",
                timestampLabel = "10:15:02",
                eventType = AlertEventType.NEW_SHOW,
                title = "10:15 AM \u00B7 NEW SHOW \uD83D\uDFE2 \u00B7 PVR Palazzo",
                subtitle = "SCREEN 1 \u00B7 IMAX 3D \u00B7 Avengers: Doomsday",
                statusDot = "\uD83D\uDFE2",
                bookUrl = "https://in.bookmyshow.com/movies/chennai/seat-layout/ET00526306/PVPL/10099/20261217",
                showKey = "20261217|PVPL|10099"
            )
        )
        val roundTrippedHistory = RadarDataStore.deserializeRecentAlerts(RadarDataStore.serializeRecentAlerts(history))
        assertEquals(history, roundTrippedHistory)
    }
}
