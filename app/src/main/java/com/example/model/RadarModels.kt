package com.example.model

import androidx.compose.runtime.Immutable
import com.example.data.MovieSearchHit
import com.example.network.FetchVerdict
import com.example.ui.theme.CinephileTheme
import com.example.ui.theme.ThemeMode

@Immutable
enum class RadarTab(val route: String, val label: String) {
    RADAR("radar", "RADAR"),
    VENUES("venues", "VENUES"),
    CONSOLE("console", "CONSOLE")
}

@Immutable
enum class SourcePlatform(val id: String, val badgeLabel: String, val displayName: String) {
    BMS_PRIMARY("bms", "BMS PRIMARY", "BookMyShow"),
    DISTRICT("district", "DISTRICT", "District"),
    MANUAL("manual", "MANUAL TARGET", "Manual");

    companion object {
        fun fromId(id: String?): SourcePlatform =
            entries.firstOrNull { it.id == id } ?: BMS_PRIMARY
    }
}

@Immutable
enum class FallbackMode(val id: String, val shortLabel: String, val description: String) {
    BMS_WITH_DISTRICT_FALLBACK(
        id = "bms_district_fallback",
        shortLabel = "BMS + DISTRICT FALLBACK",
        description = "Primary BookMyShow feed with automatic District failover."
    ),
    BMS_ONLY(
        id = "bms_only",
        shortLabel = "BMS PRIMARY ONLY",
        description = "Direct BookMyShow venue & event matrix only."
    ),
    DISTRICT_PRIMARY(
        id = "district_primary",
        shortLabel = "DISTRICT PRIMARY",
        description = "Prioritize District movie listing with BMS cross-check."
    );

    companion object {
        fun fromId(id: String?): FallbackMode =
            entries.firstOrNull { it.id == id } ?: BMS_WITH_DISTRICT_FALLBACK
    }
}

@Immutable
data class WatchRules(
    val newShowsAdded: Boolean = true,
    val soldOutSeatsReopen: Boolean = true,
    val dateOpensCitywide: Boolean = true
)

@Immutable
data class MovieTarget(
    val rawInput: String = "",
    val resolvedPollingUrl: String = "",
    val fallbackDistrictUrl: String = "",
    val movieName: String = "",
    val movieSlug: String = "",
    val citySlug: String = "chennai",
    val eventCode: String = "",
    val platform: SourcePlatform = SourcePlatform.BMS_PRIMARY,
    val selectedDateCodes: Set<String> = emptySet(),
    val isTargetLocked: Boolean = false
)

@Immutable
data class CalendarDatePill(
    val dateCode: String,
    val dayOfWeek: String,
    val dayNumber: String,
    val monthShort: String,
    val isToday: Boolean
)

@Immutable
data class TheatreVenue(
    val id: String,
    val name: String,
    val area: String,
    val bmsCode: String,
    val districtCode: String = "",
    val tags: List<String> = emptyList(),
    val customUrl: String = "",
    val customScreenKeywords: String = "",
    val isFavorite: Boolean = false,
    val isSelected: Boolean = false,
    val isCustom: Boolean = false
)

@Immutable
data class MatchedShowItem(
    val id: String,
    val sessionId: String = "",
    val time: String,
    val timeCode: String,
    val availStatus: String,
    val statusDot: String,
    val statusText: String,
    val screenAndFormatLabel: String,
    val sectionTitle: String,
    val priceRange: String,
    val categoryPricingSummary: String = "",
    val seatMapUrl: String,
    val isSoldOut: Boolean,
    val isEnriched: Boolean
)

@Immutable
data class MatchedVenueGroup(
    val venueId: String,
    val venueName: String,
    val venueArea: String = "Chennai",
    val bmsCode: String,
    val districtCode: String,
    val venueUrl: String?,
    val totalShowsAtVenue: Int,
    val matchedShows: List<MatchedShowItem>,
    val enrichedFromVenuePage: Boolean
)

@Immutable
data class LivePollSnapshot(
    val polledAtLabel: String,
    val engineLabel: String,
    val httpCode: Int?,
    val verdict: FetchVerdict,
    val payloadFormatted: String,
    val payloadCompact: String,
    val latencyMs: Long,
    val targetDateCode: String,
    val pageDate: String,
    val dateOpen: Boolean,
    val bookingsOpenCitywide: Boolean = true,
    val statusNote: String? = null,
    val stripDates: List<String>,
    val totalVenuesOnPage: Int,
    val totalShowsOnDate: Int,
    val matchedVenueGroups: List<MatchedVenueGroup>,
    val totalMatchedShows: Int,
    val errorMessage: String? = null
)

@Immutable
enum class LogLevel {
    INFO,
    PARSE,
    STATE,
    WARN,
    POLL
}

@Immutable
data class ConsoleLogEntry(
    val id: Long,
    val timestamp: String,
    val tag: String,
    val message: String,
    val level: LogLevel = LogLevel.INFO,
    val rawPollLine: String? = null
)

@Immutable
data class BackgroundServiceStatus(
    val isServiceRunning: Boolean = false,
    val lastEngineTag: String = "OKHTTP",
    val lastHttpCode: Int? = null,
    val lastVerdictLabel: String = "STANDBY",
    val nextCheckSeconds: Int = 30,
    val currentBackoffSeconds: Int = 0,
    val consecutiveBlockCount: Int = 0,
    val totalBackgroundPolls: Int = 0,
    val lastPollClock: String = "",
    val syncedCookieCount: Int = 0
)

@Immutable
enum class AlertEventType(val badge: String) {
    NEW_SHOW("NEW SHOW"),
    SEATS_REOPENED("SEATS REOPENED"),
    DATE_OPENED_CITYWIDE("DATE OPEN"),
    GROUPED_DROP("CHART DROP"),
    TEST_ALERT("TEST ALERT")
}

@Immutable
data class AlertHistoryItem(
    val id: String,
    val timestampLabel: String,
    val eventType: AlertEventType,
    val title: String,
    val subtitle: String,
    val statusDot: String,
    val bookUrl: String,
    val showKey: String = ""
)

@Immutable
data class PersistedWatchState(
    val eventCode: String = "",
    val knownShowStatuses: Map<String, String> = emptyMap(),
    val knownOpenDates: Set<String> = emptySet(),
    val mutedShowKeys: Set<String> = emptySet(),
    val updatedAtEpochMs: Long = 0L
)

@Immutable
data class RadarUiState(
    val cinephileTheme: CinephileTheme = CinephileTheme.OBSIDIAN_IMAX,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val isRadarArmed: Boolean = false,
    val movieTarget: MovieTarget = MovieTarget(),
    val searchQueryInput: String = "",
    val isSearchingMovies: Boolean = false,
    val isResolvingRedirect: Boolean = false,
    val isWarmingCatalog: Boolean = false,
    val cachedCatalogCount: Int = 0,
    val movieSearchHits: List<MovieSearchHit> = emptyList(),
    val searchFeedbackMessage: String? = null,
    val watchRules: WatchRules = WatchRules(),
    val venues: List<TheatreVenue> = emptyList(),
    val selectedFormatFilters: Set<String> = setOf("ALL SCREENS"),
    val pollIntervalSeconds: Int = 30,
    val fallbackMode: FallbackMode = FallbackMode.BMS_WITH_DISTRICT_FALLBACK,
    val enrichFromVenuePage: Boolean = true,
    val isSyncingDirectory: Boolean = false,
    val lastDirectorySyncLabel: String = "18 VERIFIED CHENNAI VENUES \u2022 LIVE BMS DIRECTORY SYNC READY",
    val isPollingSingleRun: Boolean = false,
    val isTestAlertCountdownActive: Boolean = false,
    val lastPollSnapshot: LivePollSnapshot? = null,
    val dryRunSnapshotsByDate: Map<String, LivePollSnapshot> = emptyMap(),
    val unlockedDateCodes: Set<String> = emptySet(),
    val recentAlerts: List<AlertHistoryItem> = emptyList(),
    val serviceStatus: BackgroundServiceStatus = BackgroundServiceStatus(),
    val persistedShowCount: Int = 0,
    val mutedShowCount: Int = 0,
    val isBatteryOptimizationIgnored: Boolean = false,
    val isBatteryWarningDismissed: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val calendarDates: List<CalendarDatePill> = emptyList(),
    val consoleLogs: List<ConsoleLogEntry> = emptyList(),
    val transientBannerMessage: String? = null,
    val isHydrated: Boolean = false
)
