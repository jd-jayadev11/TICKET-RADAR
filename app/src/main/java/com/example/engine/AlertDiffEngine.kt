package com.example.engine

import com.example.model.AlertEventType
import com.example.model.LivePollSnapshot
import com.example.model.MatchedShowItem
import com.example.model.MatchedVenueGroup
import com.example.model.MovieTarget
import com.example.model.PersistedWatchState
import com.example.model.WatchRules
import java.text.SimpleDateFormat
import java.util.Locale

sealed interface DispatchableAlert {
    val eventType: AlertEventType
    val movieTitle: String
    val dateCode: String
    val formattedDateLabel: String
    val primaryBookUrl: String
    val districtUrl: String
    val showKey: String

    data class SingleShow(
        override val eventType: AlertEventType,
        override val movieTitle: String,
        override val dateCode: String,
        override val formattedDateLabel: String,
        val venueName: String,
        val venueArea: String,
        val venueCode: String,
        val show: MatchedShowItem,
        override val primaryBookUrl: String,
        override val districtUrl: String,
        override val showKey: String
    ) : DispatchableAlert

    data class GroupedVenueDrop(
        override val movieTitle: String,
        override val dateCode: String,
        override val formattedDateLabel: String,
        val venueName: String,
        val venueArea: String,
        val venueCode: String,
        val shows: List<MatchedShowItem>,
        override val primaryBookUrl: String,
        override val districtUrl: String,
        override val showKey: String
    ) : DispatchableAlert {
        override val eventType: AlertEventType = AlertEventType.GROUPED_DROP
    }

    data class DateOpenedCitywide(
        override val movieTitle: String,
        override val dateCode: String,
        override val formattedDateLabel: String,
        val totalVenuesOnPage: Int,
        override val primaryBookUrl: String,
        override val districtUrl: String
    ) : DispatchableAlert {
        override val eventType: AlertEventType = AlertEventType.DATE_OPENED_CITYWIDE
        override val showKey: String = "date|$dateCode"
    }
}

data class AlertDiffResult(
    val updatedState: PersistedWatchState,
    val alertsToDispatch: List<DispatchableAlert>,
    val newShowsDetected: Int,
    val reopenedShowsDetected: Int,
    val dateOpenedCitywide: Boolean
)

/**
 * Exact show state diffing and smart alert grouping engine ported from bms_watch.py.
 *
 * Key format: "${dateCode}|${venueCode}|${sessionId.ifEmpty { showTime }}" -> availStatus ("0"|"1"|"2"|"3").
 *
 * Rules:
 * 1) NEW_SHOW: key has no previous status and watchRules.newShowsAdded == true.
 * 2) SEATS_REOPENED: previous status was "0" (Sold Out) and new status is "1", "2", or "3"
 *    and watchRules.soldOutSeatsReopen == true.
 * 3) DATE_OPENED_CITYWIDE: dateOpen becomes true for a watched dateCode (watchRules.dateOpensCitywide == true)
 *    when no watched-screen show matched yet.
 * 4) Smart Grouping (MAX_SEPARATE_ALERTS = 3):
 *    - 1..3 events at a venue in one poll -> individual SingleShow alerts.
 *    - >3 events at a venue in one poll -> 1 combined GroupedVenueDrop alert.
 * 5) Muted show keys are silently skipped for notification dispatch while status tracking still updates.
 */
object AlertDiffEngine {

    const val MAX_SEPARATE_ALERTS = 3
    const val DEFAULT_DISTRICT_CHENNAI_URL = "https://www.district.in/movies/chennai-movie-tickets"

    private val OPEN_AVAIL_STATUSES = setOf("1", "2", "3")

    fun buildShowKey(dateCode: String, venueCode: String, sessionId: String, showTime: String): String {
        val cleanDate = dateCode.trim()
        val cleanVenue = venueCode.trim().uppercase(Locale.US)
        val cleanSession = sessionId.trim().ifEmpty { showTime.trim() }
        return "$cleanDate|$cleanVenue|$cleanSession"
    }

    fun formatDateLabel(dateCode: String): String {
        if (dateCode.length != 8) return dateCode
        return runCatching {
            val parser = SimpleDateFormat("yyyyMMdd", Locale.US)
            val formatter = SimpleDateFormat("EEE, dd MMM", Locale.US)
            val date = parser.parse(dateCode)
            if (date != null) formatter.format(date) else dateCode
        }.getOrDefault(dateCode)
    }

    fun evaluateAndUpdate(
        previous: PersistedWatchState,
        snapshot: LivePollSnapshot,
        target: MovieTarget,
        watchRules: WatchRules
    ): AlertDiffResult {
        val cleanEventCode = target.eventCode.trim().uppercase(Locale.US)
        val resetForNewMovie = cleanEventCode.isNotBlank() &&
            previous.eventCode.isNotBlank() &&
            previous.eventCode != cleanEventCode

        val nextStatuses = if (resetForNewMovie) {
            LinkedHashMap()
        } else {
            LinkedHashMap(previous.knownShowStatuses)
        }
        val nextOpenDates = if (resetForNewMovie) {
            LinkedHashSet()
        } else {
            LinkedHashSet(previous.knownOpenDates)
        }
        val mutedKeys = if (resetForNewMovie) {
            emptySet()
        } else {
            previous.mutedShowKeys
        }

        val movieTitle = target.movieName.ifBlank { cleanEventCode.ifBlank { "Watched Movie" } }
        val targetDate = snapshot.targetDateCode.ifBlank { snapshot.pageDate }
        val dateLabel = formatDateLabel(targetDate)
        val primaryPollingUrl = target.resolvedPollingUrl.trim()
            .ifBlank { target.rawInput.trim() }
            .ifBlank { "https://in.bookmyshow.com/explore/movies-chennai" }
        val districtUrl = target.fallbackDistrictUrl.trim()
            .takeIf { it.startsWith("http") }
            ?: DEFAULT_DISTRICT_CHENNAI_URL

        val alerts = mutableListOf<DispatchableAlert>()
        var newShowsCount = 0
        var reopenedShowsCount = 0
        var anyMatchedShowInPoll = false

        for (group: MatchedVenueGroup in snapshot.matchedVenueGroups) {
            if (group.matchedShows.isEmpty()) continue
            anyMatchedShowInPoll = true

            val venueCode = group.bmsCode.ifBlank { group.venueId }
            val venueEvents = mutableListOf<Pair<AlertEventType, Pair<String, MatchedShowItem>>>()

            for (show in group.matchedShows) {
                val showKey = buildShowKey(
                    dateCode = targetDate,
                    venueCode = venueCode,
                    sessionId = show.sessionId,
                    showTime = show.time
                )
                val prevStatus = nextStatuses[showKey]
                val currStatus = show.availStatus.trim().ifBlank { if (show.isSoldOut) "0" else "3" }

                // Always persist latest status so future polls detect 0 -> 1/2/3 transitions accurately
                nextStatuses[showKey] = currStatus

                if (showKey in mutedKeys) continue

                when {
                    prevStatus == null && watchRules.newShowsAdded -> {
                        newShowsCount++
                        venueEvents.add(AlertEventType.NEW_SHOW to (showKey to show))
                    }
                    prevStatus == "0" && currStatus in OPEN_AVAIL_STATUSES && watchRules.soldOutSeatsReopen -> {
                        reopenedShowsCount++
                        venueEvents.add(AlertEventType.SEATS_REOPENED to (showKey to show))
                    }
                }
            }

            if (venueEvents.isEmpty()) continue

            if (venueEvents.size > MAX_SEPARATE_ALERTS) {
                val allShows = venueEvents.map { it.second.second }
                val firstOpenShow = allShows.firstOrNull { !it.isSoldOut } ?: allShows.first()
                val bookUrl = firstOpenShow.seatMapUrl.takeIf { it.startsWith("http") }
                    ?: group.venueUrl?.takeIf { it.startsWith("http") }
                    ?: primaryPollingUrl
                alerts.add(
                    DispatchableAlert.GroupedVenueDrop(
                        movieTitle = movieTitle,
                        dateCode = targetDate,
                        formattedDateLabel = dateLabel,
                        venueName = group.venueName,
                        venueArea = group.venueArea,
                        venueCode = venueCode,
                        shows = allShows,
                        primaryBookUrl = bookUrl,
                        districtUrl = districtUrl,
                        showKey = "$targetDate|$venueCode|GROUPED"
                    )
                )
            } else {
                for ((eventType, keyAndShow) in venueEvents) {
                    val (showKey, show) = keyAndShow
                    val bookUrl = show.seatMapUrl.takeIf { it.startsWith("http") }
                        ?: group.venueUrl?.takeIf { it.startsWith("http") }
                        ?: primaryPollingUrl
                    alerts.add(
                        DispatchableAlert.SingleShow(
                            eventType = eventType,
                            movieTitle = movieTitle,
                            dateCode = targetDate,
                            formattedDateLabel = dateLabel,
                            venueName = group.venueName,
                            venueArea = group.venueArea,
                            venueCode = venueCode,
                            show = show,
                            primaryBookUrl = bookUrl,
                            districtUrl = districtUrl,
                            showKey = showKey
                        )
                    )
                }
            }
        }

        // Rule 3: DATE_OPENED_CITYWIDE when dateOpen becomes true and no watched-screen show matched yet
        var dateOpenedTriggered = false
        val wasDateAlreadyKnown = targetDate in nextOpenDates
        if (snapshot.dateOpen && targetDate.length == 8) {
            nextOpenDates.add(targetDate)
            if (!wasDateAlreadyKnown && !anyMatchedShowInPoll && watchRules.dateOpensCitywide) {
                dateOpenedTriggered = true
                alerts.add(
                    DispatchableAlert.DateOpenedCitywide(
                        movieTitle = movieTitle,
                        dateCode = targetDate,
                        formattedDateLabel = dateLabel,
                        totalVenuesOnPage = snapshot.totalVenuesOnPage,
                        primaryBookUrl = primaryPollingUrl,
                        districtUrl = districtUrl
                    )
                )
            }
        }

        val updatedState = PersistedWatchState(
            eventCode = cleanEventCode.ifBlank { previous.eventCode },
            knownShowStatuses = nextStatuses,
            knownOpenDates = nextOpenDates,
            mutedShowKeys = mutedKeys,
            updatedAtEpochMs = System.currentTimeMillis()
        )

        return AlertDiffResult(
            updatedState = updatedState,
            alertsToDispatch = alerts,
            newShowsDetected = newShowsCount,
            reopenedShowsDetected = reopenedShowsCount,
            dateOpenedCitywide = dateOpenedTriggered
        )
    }
}
