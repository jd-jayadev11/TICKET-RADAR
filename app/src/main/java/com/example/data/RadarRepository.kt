package com.example.data

import android.content.Context
import com.example.engine.AlertDiffEngine
import com.example.engine.AlertDiffResult
import com.example.engine.DispatchableAlert
import com.example.engine.SinglePollEngine
import com.example.engine.SinglePollOutcome
import com.example.model.AlertEventType
import com.example.model.AlertHistoryItem
import com.example.model.BackgroundServiceStatus
import com.example.model.ConsoleLogEntry
import com.example.model.LivePollSnapshot
import com.example.model.LogLevel
import com.example.model.MatchedShowItem
import com.example.model.MovieTarget
import com.example.model.PersistedWatchState
import com.example.model.WatchRules
import com.example.network.RadarCookieJar
import com.example.network.RadarHttpClient
import com.example.network.StealthWebViewFetcher
import com.example.notification.AlertNotifier
import com.example.util.DateStripGenerator
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Shared application-scoped singleton bridging RadarMonitorService (24/7 ForegroundService),
 * BroadcastReceivers (MuteShowReceiver, BootCompletedReceiver), and RadarViewModel.
 */
class RadarRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val logIdCounter = AtomicLong(1L)

    val dataStore = RadarDataStore(appContext)
    val cookieJar = RadarCookieJar()
    val httpClient = RadarHttpClient(cookieJar)
    val webViewFetcher = StealthWebViewFetcher(appContext, cookieJar)
    val searchRepository = MovieSearchRepository(
        httpClient = httpClient,
        webViewFetcher = webViewFetcher,
        cacheFile = File(appContext.cacheDir, MovieSearchRepository.CATALOG_CACHE_FILENAME)
    )
    val pollEngine = SinglePollEngine(httpClient, webViewFetcher)
    val alertNotifier = AlertNotifier(appContext)

    private val _serviceStatus = MutableStateFlow(BackgroundServiceStatus())
    val serviceStatus: StateFlow<BackgroundServiceStatus> = _serviceStatus.asStateFlow()

    private val _isRadarArmed = MutableStateFlow(false)
    val isRadarArmed: StateFlow<Boolean> = _isRadarArmed.asStateFlow()

    private val _lastPollSnapshot = MutableStateFlow<LivePollSnapshot?>(null)
    val lastPollSnapshot: StateFlow<LivePollSnapshot?> = _lastPollSnapshot.asStateFlow()

    private val _unlockedDateCodes = MutableStateFlow<Set<String>>(emptySet())
    val unlockedDateCodes: StateFlow<Set<String>> = _unlockedDateCodes.asStateFlow()

    private val _watchState = MutableStateFlow(PersistedWatchState())
    val watchState: StateFlow<PersistedWatchState> = _watchState.asStateFlow()

    private val _recentAlerts = MutableStateFlow<List<AlertHistoryItem>>(emptyList())
    val recentAlerts: StateFlow<List<AlertHistoryItem>> = _recentAlerts.asStateFlow()

    private val _consoleLogs = MutableStateFlow(
        listOf(
            buildLog(
                tag = "BOOT",
                message = "SHOW RADAR Stage 4 Production active \u2022 Alarm Alerts, Diff Engine, Stealth WebView & Android 15 Boot Recovery ready",
                level = LogLevel.INFO
            ),
            buildLog(
                tag = "CATALOG",
                message = "Seeded 9 verified Chennai PVR favorites + 9 major Chennai venues",
                level = LogLevel.STATE
            )
        )
    )
    val consoleLogs: StateFlow<List<ConsoleLogEntry>> = _consoleLogs.asStateFlow()

    fun hydratePersistedAlertState(
        state: PersistedWatchState,
        alerts: List<AlertHistoryItem>
    ) {
        _watchState.value = state
        _recentAlerts.value = alerts
        if (state.knownOpenDates.isNotEmpty()) {
            _unlockedDateCodes.update { it + state.knownOpenDates }
        }
    }

    fun setArmedState(armed: Boolean) {
        _isRadarArmed.value = armed
        _serviceStatus.update { current ->
            current.copy(
                isServiceRunning = armed,
                lastVerdictLabel = if (armed) current.lastVerdictLabel.ifBlank { "ARMED" } else "STANDBY",
                syncedCookieCount = cookieJar.totalCookieCount()
            )
        }
    }

    fun updateServiceStatus(transform: (BackgroundServiceStatus) -> BackgroundServiceStatus) {
        _serviceStatus.update { current ->
            transform(current).copy(syncedCookieCount = cookieJar.totalCookieCount())
        }
    }

    fun clearLastSnapshot() {
        _lastPollSnapshot.value = null
        _unlockedDateCodes.value = emptySet()
    }

    fun appendLog(tag: String, message: String, level: LogLevel) {
        val entry = buildLog(tag, message, level)
        _consoleLogs.update { existing -> (existing + entry).takeLast(MAX_LOG_LINES) }
    }

    fun appendRawPollLines(lines: List<String>) {
        if (lines.isEmpty()) return
        val entries = lines.map { buildRawPollLog(it) }
        _consoleLogs.update { existing -> (existing + entries).takeLast(MAX_LOG_LINES) }
    }

    fun clearLogs() {
        _consoleLogs.value = listOf(buildLog("CONSOLE", "Event buffer cleared", LogLevel.INFO))
    }

    /**
     * CRITICAL DRY-RUN RULE (matching _DRY_RUN in bms_watch.py):
     * Single-poll dry runs NEVER write to the persisted watchState diff memory and NEVER fire
     * real ticket alerts, so testing never silences alerts when ARM RADAR is tapped later.
     */
    fun recordDryRunPollOutcome(outcome: SinglePollOutcome) {
        _lastPollSnapshot.value = outcome.snapshot
        appendRawPollLines(outcome.pollLogLines)
        if (outcome.snapshot.stripDates.isNotEmpty()) {
            _unlockedDateCodes.update { it + outcome.snapshot.stripDates }
        }
        appendLog(
            tag = "DRY-RUN",
            message = "Dry-run snapshot rendered (persisted alert memory untouched)",
            level = LogLevel.INFO
        )
    }

    /**
     * Armed 24/7 ForegroundService poll handler:
     * Updates live snapshot & unlocked dates, runs AlertDiffEngine against persisted watchState,
     * persists updated status memory to DataStore, dispatches alarm-grade lock-screen notifications,
     * and records them into the Recent Alerts feed.
     */
    suspend fun recordArmedPollOutcome(
        outcome: SinglePollOutcome,
        target: MovieTarget,
        watchRules: WatchRules
    ): AlertDiffResult {
        _lastPollSnapshot.value = outcome.snapshot
        appendRawPollLines(outcome.pollLogLines)
        if (outcome.snapshot.stripDates.isNotEmpty()) {
            _unlockedDateCodes.value = outcome.snapshot.stripDates.toSet()
        }

        val diffResult = AlertDiffEngine.evaluateAndUpdate(
            previous = _watchState.value,
            snapshot = outcome.snapshot,
            target = target,
            watchRules = watchRules
        )

        if (diffResult.updatedState != _watchState.value) {
            _watchState.value = diffResult.updatedState
            dataStore.saveWatchState(diffResult.updatedState)
        }

        if (diffResult.alertsToDispatch.isNotEmpty()) {
            val newHistory = mutableListOf<AlertHistoryItem>()
            for (alert in diffResult.alertsToDispatch) {
                val historyItem = alertNotifier.dispatchAlert(alert)
                newHistory.add(historyItem)
                appendLog(
                    tag = "ALERT",
                    message = "FIRED [${alert.eventType.badge}] ${historyItem.title}",
                    level = LogLevel.STATE
                )
            }
            val mergedAlerts = (newHistory.reversed() + _recentAlerts.value).take(MAX_RECENT_ALERTS)
            _recentAlerts.value = mergedAlerts
            dataStore.saveRecentAlerts(mergedAlerts)
        }

        return diffResult
    }

    /**
     * Fires a real high-priority alarm-grade lock-screen test notification using the first live
     * matched show (if available) or a realistic PVR Palazzo IMAX sample show.
     * Does NOT mutate persisted watchState diff memory.
     */
    suspend fun fireLockScreenTestAlert(target: MovieTarget): AlertHistoryItem {
        val snap = _lastPollSnapshot.value
        val firstLiveGroup = snap?.matchedVenueGroups?.firstOrNull { it.matchedShows.isNotEmpty() }
        val firstLiveShow = firstLiveGroup?.matchedShows?.firstOrNull { !it.isSoldOut }
            ?: firstLiveGroup?.matchedShows?.firstOrNull()

        val activeDate = snap?.targetDateCode?.takeIf { it.length == 8 }
            ?: target.selectedDateCodes.sorted().firstOrNull()
            ?: DateStripGenerator.nextTenDays().firstOrNull()?.dateCode
            ?: "20261217"

        val movieTitle = target.movieName.ifBlank { target.eventCode.ifBlank { "Avengers: Doomsday" } }
        val districtUrl = target.fallbackDistrictUrl.trim()
            .takeIf { it.startsWith("http") }
            ?: AlertDiffEngine.DEFAULT_DISTRICT_CHENNAI_URL

        val testAlert = if (firstLiveGroup != null && firstLiveShow != null) {
            DispatchableAlert.SingleShow(
                eventType = AlertEventType.TEST_ALERT,
                movieTitle = movieTitle,
                dateCode = activeDate,
                formattedDateLabel = AlertDiffEngine.formatDateLabel(activeDate),
                venueName = firstLiveGroup.venueName,
                venueArea = firstLiveGroup.venueArea,
                venueCode = firstLiveGroup.bmsCode,
                show = firstLiveShow,
                primaryBookUrl = firstLiveShow.seatMapUrl.takeIf { it.startsWith("http") }
                    ?: target.resolvedPollingUrl.ifBlank { "https://in.bookmyshow.com/explore/movies-chennai" },
                districtUrl = districtUrl,
                showKey = ""
            )
        } else {
            val sampleEventCode = target.eventCode.ifBlank { "ET00526306" }
            val sampleCity = target.citySlug.ifBlank { "chennai" }
            val sampleSeatUrl =
                "https://in.bookmyshow.com/movies/$sampleCity/seat-layout/$sampleEventCode/PVPL/10099/$activeDate"
            DispatchableAlert.SingleShow(
                eventType = AlertEventType.TEST_ALERT,
                movieTitle = movieTitle,
                dateCode = activeDate,
                formattedDateLabel = AlertDiffEngine.formatDateLabel(activeDate),
                venueName = "PVR Palazzo",
                venueArea = "Nexus Vijaya Mall, Vadapalani",
                venueCode = "PVPL",
                show = MatchedShowItem(
                    id = "sample_palazzo_imax",
                    sessionId = "10099",
                    time = "10:15 AM",
                    timeCode = "1015",
                    availStatus = "3",
                    statusDot = "\uD83D\uDFE2",
                    statusText = "Available",
                    screenAndFormatLabel = "SCREEN 1 \u00B7 IMAX 3D",
                    sectionTitle = "IMAX 3D",
                    priceRange = "\u20B9190 - \u20B9250",
                    categoryPricingSummary = "Prime \u20B9250 \u00B7 Classic \u20B9190",
                    seatMapUrl = sampleSeatUrl,
                    isSoldOut = false,
                    isEnriched = true
                ),
                primaryBookUrl = sampleSeatUrl,
                districtUrl = districtUrl,
                showKey = ""
            )
        }

        val item = alertNotifier.dispatchAlert(testAlert)
        val updatedAlerts = (listOf(item) + _recentAlerts.value).take(MAX_RECENT_ALERTS)
        _recentAlerts.value = updatedAlerts
        dataStore.saveRecentAlerts(updatedAlerts)
        appendLog(
            tag = "TEST-ALERT",
            message = "Fired 5s lock-screen alarm test -> ${item.title}",
            level = LogLevel.STATE
        )
        return item
    }

    suspend fun muteShowKey(showKey: String) {
        val current = _watchState.value
        val nextMuted = current.mutedShowKeys + showKey
        val updated = current.copy(
            mutedShowKeys = nextMuted,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        _watchState.value = updated
        dataStore.saveWatchState(updated)
        appendLog("MUTE", "Muted show alerts for key [$showKey] (${nextMuted.size} muted)", LogLevel.WARN)
    }

    suspend fun resetAlertMemory() {
        _watchState.value = PersistedWatchState()
        _recentAlerts.value = emptyList()
        dataStore.resetAlertMemory()
        appendLog(
            tag = "RESET",
            message = "Cleared bms_watch_state memory, muted shows & recent alert log \u2014 next armed poll starts fresh",
            level = LogLevel.STATE
        )
    }

    private fun buildLog(tag: String, message: String, level: LogLevel): ConsoleLogEntry =
        ConsoleLogEntry(
            id = logIdCounter.getAndIncrement(),
            timestamp = DateStripGenerator.currentLogTimestamp(),
            tag = tag,
            message = message,
            level = level
        )

    private fun buildRawPollLog(pollLine: String): ConsoleLogEntry =
        ConsoleLogEntry(
            id = logIdCounter.getAndIncrement(),
            timestamp = SinglePollEngine.currentPollClock(),
            tag = "POLL",
            message = pollLine,
            level = LogLevel.POLL,
            rawPollLine = pollLine
        )

    companion object {
        private const val MAX_LOG_LINES = 150
        private const val MAX_RECENT_ALERTS = 20

        @Volatile
        private var INSTANCE: RadarRepository? = null

        fun getInstance(context: Context): RadarRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: RadarRepository(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
