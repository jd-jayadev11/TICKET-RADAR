package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ChennaiVenueCatalog
import com.example.data.MovieSearchHit
import com.example.data.MovieSearchOutcome
import com.example.data.RadarRepository
import com.example.model.FallbackMode
import com.example.model.LivePollSnapshot
import com.example.model.LogLevel
import com.example.model.MovieTarget
import com.example.model.RadarUiState
import com.example.model.SourcePlatform
import com.example.model.TheatreVenue
import com.example.model.WatchRules
import com.example.notification.AlertNotifier
import com.example.service.RadarMonitorService
import com.example.ui.theme.CinephileTheme
import com.example.ui.theme.ThemeMode
import com.example.util.BmsUrlResolver
import com.example.util.DateStripGenerator
import com.example.util.SystemGuardrails
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class RadarViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = RadarRepository.getInstance(application)
    private val dataStore = repository.dataStore
    private val httpClient = repository.httpClient
    private val searchRepository = repository.searchRepository
    private val pollEngine = repository.pollEngine
    private val initialDates = DateStripGenerator.nextTenDays()

    private var searchJob: Job? = null
    private var resolveJob: Job? = null

    private val _uiState = MutableStateFlow(
        RadarUiState(
            venues = ChennaiVenueCatalog.defaultVenues(),
            calendarDates = initialDates,
            movieTarget = MovieTarget(
                selectedDateCodes = initialDates.firstOrNull()?.let { setOf(it.dateCode) } ?: emptySet()
            ),
            isBatteryOptimizationIgnored = SystemGuardrails.isBatteryOptimizationIgnored(application),
            hasNotificationPermission = SystemGuardrails.hasPostNotificationsPermission(application),
            consoleLogs = repository.consoleLogs.value
        )
    )
    val uiState: StateFlow<RadarUiState> = _uiState.asStateFlow()

    init {
        observeSharedRepository()
        hydrateFromDataStore()
        prewarmExploreCatalog()
    }

    private fun observeSharedRepository() {
        viewModelScope.launch {
            repository.consoleLogs.collect { logs ->
                _uiState.update { it.copy(consoleLogs = logs) }
            }
        }
        viewModelScope.launch {
            repository.serviceStatus.collect { status ->
                _uiState.update { it.copy(serviceStatus = status) }
            }
        }
        viewModelScope.launch {
            repository.isRadarArmed.collect { armed ->
                _uiState.update { current ->
                    if (current.isHydrated && current.isRadarArmed != armed) {
                        current.copy(isRadarArmed = armed)
                    } else {
                        current
                    }
                }
            }
        }
        viewModelScope.launch {
            repository.lastPollSnapshot.collect { snap ->
                if (snap != null) {
                    _uiState.update { it.copy(lastPollSnapshot = snap) }
                }
            }
        }
        viewModelScope.launch {
            repository.watchState.collect { ws ->
                _uiState.update {
                    it.copy(
                        persistedShowCount = ws.knownShowStatuses.size,
                        mutedShowCount = ws.mutedShowKeys.size
                    )
                }
            }
        }
        viewModelScope.launch {
            repository.recentAlerts.collect { alerts ->
                _uiState.update { it.copy(recentAlerts = alerts) }
            }
        }
        viewModelScope.launch {
            repository.unlockedDateCodes.collect { unlocked ->
                _uiState.update { it.copy(unlockedDateCodes = unlocked) }
            }
        }
    }

    private fun hydrateFromDataStore() {
        viewModelScope.launch {
            val persisted = dataStore.stateFlow.first()
            repository.hydratePersistedAlertState(persisted.watchState, persisted.recentAlerts)

            val todayCode = DateStripGenerator.todayDateCode()
            val activeDates = persisted.movieTarget.selectedDateCodes
                .filterTo(LinkedHashSet()) { DateStripGenerator.isTodayOrFutureDateCode(it, todayCode) }
                .ifEmpty {
                    initialDates.firstOrNull()?.let { linkedSetOf(it.dateCode) } ?: linkedSetOf()
                }
            val mergedCalendarDates = DateStripGenerator.mergeWithCustomDates(
                basePills = initialDates,
                selectedCodes = activeDates,
                todayCode = todayCode
            )

            val primaryDate = activeDates.sorted().firstOrNull().orEmpty()
            val syncedTarget = syncCanonicalUrlForTarget(
                persisted.movieTarget.copy(selectedDateCodes = activeDates),
                primaryDate
            )

            // Sync armed flag with actual running service state so UI never lies after reboot/process kill
            val serviceActuallyRunning = repository.serviceStatus.value.isServiceRunning
            val effectiveArmed = serviceActuallyRunning
            if (persisted.isRadarArmed && !serviceActuallyRunning) {
                dataStore.saveRadarArmed(false)
            }

            _uiState.update { current ->
                current.copy(
                    cinephileTheme = persisted.cinephileTheme,
                    themeMode = persisted.themeMode,
                    isRadarArmed = effectiveArmed,
                    calendarDates = mergedCalendarDates,
                    movieTarget = syncedTarget,
                    searchQueryInput = syncedTarget.movieName.ifBlank { syncedTarget.rawInput },
                    watchRules = persisted.watchRules,
                    venues = persisted.venues,
                    selectedFormatFilters = persisted.selectedFormatFilters,
                    pollIntervalSeconds = persisted.pollIntervalSeconds,
                    fallbackMode = persisted.fallbackMode,
                    enrichFromVenuePage = persisted.enrichFromVenuePage,
                    persistedShowCount = persisted.watchState.knownShowStatuses.size,
                    mutedShowCount = persisted.watchState.mutedShowKeys.size,
                    recentAlerts = persisted.recentAlerts,
                    unlockedDateCodes = persisted.watchState.knownOpenDates,
                    isBatteryWarningDismissed = persisted.batteryWarningDismissed,
                    isBatteryOptimizationIgnored = SystemGuardrails.isBatteryOptimizationIgnored(getApplication()),
                    hasNotificationPermission = SystemGuardrails.hasPostNotificationsPermission(getApplication()),
                    lastDirectorySyncLabel = "${persisted.venues.size} CHENNAI VENUES INDEXED \u2022 LIVE BMS DIRECTORY SYNC READY",
                    isHydrated = true
                )
            }
            repository.appendLog(
                tag = "STORE",
                message = "Hydrated DataStore \u2022 Theme=${persisted.cinephileTheme.displayName} \u2022 Venues=${persisted.venues.size} (${persisted.venues.count { it.isSelected }} armed) \u2022 Tracked shows=${persisted.watchState.knownShowStatuses.size}",
                level = LogLevel.STATE
            )
        }
    }

    private fun prewarmExploreCatalog() {
        viewModelScope.launch {
            // 1. Load disk-cached catalog immediately so cold-start autocomplete is 0ms
            val diskCount = searchRepository.loadCachedCatalogFromDisk()
            if (diskCount > 0) {
                _uiState.update { it.copy(cachedCatalogCount = diskCount) }
            }
            // 2. Defer live network refresh by 500ms so first frame renders at instant 120 FPS
            delay(500L)
            _uiState.update { it.copy(isWarmingCatalog = true) }
            val result = searchRepository.ensureExploreCatalogLoaded(forceRefresh = false)
            _uiState.update {
                it.copy(
                    isWarmingCatalog = false,
                    cachedCatalogCount = result.totalCachedMovies
                )
            }
            if (result.totalCachedMovies > 0) {
                repository.appendLog(
                    tag = "CATALOG",
                    message = "Indexed ${result.totalCachedMovies} Chennai movies (${result.nowShowingCount} now showing, ${result.upcomingCount} upcoming) via ${result.engineUsed.shortTag} in ${result.latencyMs}ms",
                    level = LogLevel.PARSE
                )
            }
        }
    }

    fun refreshSystemGuardrails() {
        val batteryIgnored = SystemGuardrails.isBatteryOptimizationIgnored(getApplication())
        val notifGranted = SystemGuardrails.hasPostNotificationsPermission(getApplication())
        _uiState.update {
            it.copy(
                isBatteryOptimizationIgnored = batteryIgnored,
                hasNotificationPermission = notifGranted
            )
        }
    }

    fun dismissBatteryWarning() {
        _uiState.update { it.copy(isBatteryWarningDismissed = true) }
        viewModelScope.launch { dataStore.saveBatteryWarningDismissed(true) }
    }

    fun onNotificationPermissionResult(
        granted: Boolean,
        armAfter: Boolean,
        triggerTestAlertAfter: Boolean = false
    ) {
        _uiState.update {
            it.copy(
                hasNotificationPermission = granted,
                transientBannerMessage = if (!granted) {
                    "NOTIFICATION PERMISSION DENIED \u2014 ALLOW NOTIFICATIONS FOR LOCK-SCREEN ALERTS"
                } else {
                    it.transientBannerMessage
                }
            )
        }
        repository.appendLog(
            tag = "PERM",
            message = "POST_NOTIFICATIONS -> ${if (granted) "GRANTED" else "DENIED"}",
            level = if (granted) LogLevel.STATE else LogLevel.WARN
        )
        if (armAfter && !_uiState.value.isRadarArmed) {
            setRadarArmed(true)
        }
        if (triggerTestAlertAfter && granted) {
            triggerLockScreenTestAlert()
        }
    }

    fun handleBootAutoResume() {
        repository.alertNotifier.dismissNotification(AlertNotifier.BOOT_PAUSED_NOTIFICATION_ID)
        viewModelScope.launch {
            _uiState.first { it.isHydrated }
            if (!_uiState.value.isRadarArmed) {
                repository.appendLog(
                    tag = "BOOT",
                    message = "Tap-to-resume received after reboot \u2014 re-arming 24/7 foreground radar",
                    level = LogLevel.STATE
                )
                setRadarArmed(true)
            }
        }
    }

    fun triggerLockScreenTestAlert() {
        if (_uiState.value.isTestAlertCountdownActive) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isTestAlertCountdownActive = true,
                    transientBannerMessage = "LOCK YOUR SCREEN NOW \u2014 FIRING IN 5S..."
                )
            }
            repository.appendLog(
                tag = "TEST-ALERT",
                message = "5-second lock-screen alarm countdown started \u2014 lock screen to test sound, vibration & actions",
                level = LogLevel.INFO
            )
            delay(5_000L)
            repository.fireLockScreenTestAlert(_uiState.value.movieTarget)
            _uiState.update {
                it.copy(
                    isTestAlertCountdownActive = false,
                    transientBannerMessage = "ALARM TEST FIRED \u2014 CHECK LOCK SCREEN / NOTIFICATION SHADE"
                )
            }
        }
    }

    fun resetAlertMemory() {
        viewModelScope.launch {
            repository.resetAlertMemory()
            _uiState.update {
                it.copy(
                    persistedShowCount = 0,
                    mutedShowCount = 0,
                    recentAlerts = emptyList(),
                    transientBannerMessage = "ALERT MEMORY RESET \u2014 WATCHING FRESH"
                )
            }
        }
    }

    fun selectCinephileTheme(theme: CinephileTheme) {
        _uiState.update { it.copy(cinephileTheme = theme) }
        repository.appendLog("THEME", "Switched palette -> ${theme.displayName}", LogLevel.STATE)
        viewModelScope.launch { dataStore.saveTheme(theme) }
    }

    fun selectThemeMode(mode: ThemeMode) {
        _uiState.update { it.copy(themeMode = mode) }
        repository.appendLog("THEME", "Mode set -> ${mode.label}", LogLevel.STATE)
        viewModelScope.launch { dataStore.saveThemeMode(mode) }
    }

    fun toggleRadarArmed() {
        val nextArmed = !_uiState.value.isRadarArmed
        setRadarArmed(nextArmed)
    }

    private fun setRadarArmed(armed: Boolean) {
        val current = _uiState.value
        val selectedCount = current.venues.count { it.isSelected }
        val dateCount = current.movieTarget.selectedDateCodes.size

        if (armed) {
            val effectiveUrl = current.movieTarget.resolvedPollingUrl.trim()
                .ifBlank { current.movieTarget.rawInput.trim() }
            val fallbackUrl = current.movieTarget.fallbackDistrictUrl.trim()
            if (!effectiveUrl.startsWith("http") && !fallbackUrl.startsWith("http")) {
                _uiState.update {
                    it.copy(transientBannerMessage = "LOCK A MOVIE TARGET BEFORE ARMING 24/7 RADAR")
                }
                repository.appendLog("RADAR", "Arm blocked: lock a movie target or URL first", LogLevel.WARN)
                return
            }
        }

        _uiState.update {
            it.copy(
                isRadarArmed = armed,
                transientBannerMessage = if (armed) {
                    "SHOWRADAR ARMED \u2022 24/7 FOREGROUND SERVICE ACTIVE"
                } else {
                    "SHOWRADAR DISARMED \u2022 BACKGROUND SERVICE STOPPED"
                }
            )
        }
        repository.setArmedState(armed)
        repository.appendLog(
            tag = "RADAR",
            message = "State -> ${if (armed) "ARMED (24/7 SERVICE)" else "STANDBY"} \u2022 $selectedCount venues \u2022 $dateCount date(s) \u2022 ${current.pollIntervalSeconds}s \u00B1 5s jitter",
            level = if (armed) LogLevel.STATE else LogLevel.INFO
        )

        viewModelScope.launch {
            dataStore.saveRadarArmed(armed)
            if (armed) {
                RadarMonitorService.start(getApplication())
            } else {
                RadarMonitorService.stop(getApplication())
            }
        }
    }

    /**
     * Unified 3-Tier handler for "SEARCH MOVIE OR PASTE / SHARE BMS LINK":
     * - URLs, bmshw.co short links, District links, or ET codes resolve immediately.
     * - Plain movie queries trigger 0ms instant Tier 1 Explore catalog autocomplete, followed
     *   by debounced Tier 2 live BMS JSON + StealthWebView link search if needed.
     */
    fun onSearchOrUrlInputChange(input: String) {
        _uiState.update {
            it.copy(
                searchQueryInput = input,
                searchFeedbackMessage = null
            )
        }

        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            searchJob?.cancel()
            _uiState.update {
                it.copy(
                    isSearchingMovies = false,
                    movieSearchHits = emptyList(),
                    searchFeedbackMessage = null
                )
            }
            return
        }

        if (BmsUrlResolver.looksLikeUrlOrShareSnippet(trimmed)) {
            searchJob?.cancel()
            _uiState.update { it.copy(isSearchingMovies = false, movieSearchHits = emptyList()) }
            resolveAndLockInput(rawInput = trimmed, fromShareSheet = false)
            return
        }

        if (trimmed.length < 2) {
            searchJob?.cancel()
            _uiState.update { it.copy(isSearchingMovies = false, movieSearchHits = emptyList()) }
            return
        }

        // Tier 1 instant 0ms local fuzzy autocomplete from cached Chennai Explore catalog
        val instantHits = searchRepository.searchCachedCatalogInstant(trimmed)
        if (instantHits.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    movieSearchHits = instantHits.take(10),
                    cachedCatalogCount = searchRepository.getCachedCatalogCount()
                )
            }
        }

        // If 2+ instant Tier 1 matches already exist, skip network hammering; otherwise run Tier 1/2 pipeline
        if (instantHits.size >= 2 || trimmed.length < 3) {
            searchJob?.cancel()
            _uiState.update { it.copy(isSearchingMovies = false) }
            return
        }

        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(320)
            _uiState.update { it.copy(isSearchingMovies = true, searchFeedbackMessage = null) }
            when (val outcome = searchRepository.searchMovies(trimmed)) {
                is MovieSearchOutcome.Success -> {
                    _uiState.update { state ->
                        state.copy(
                            isSearchingMovies = false,
                            cachedCatalogCount = outcome.catalogSize,
                            movieSearchHits = outcome.hits,
                            searchFeedbackMessage = if (outcome.hits.isEmpty()) {
                                "No Chennai catalog or live matches for \"$trimmed\". Share from BMS app (bmshw.co) or tap ET CODE."
                            } else {
                                null
                            }
                        )
                    }
                    repository.appendLog(
                        "SEARCH",
                        "${outcome.tierSummary} \"$trimmed\" -> ${outcome.hits.size} movie hit(s) (${outcome.latencyMs}ms)",
                        LogLevel.PARSE
                    )
                }
                is MovieSearchOutcome.BlockedOrFailed -> {
                    _uiState.update { state ->
                        state.copy(
                            isSearchingMovies = false,
                            cachedCatalogCount = outcome.catalogSize,
                            movieSearchHits = instantHits,
                            searchFeedbackMessage = if (instantHits.isEmpty()) outcome.message else null
                        )
                    }
                    repository.appendLog(
                        "SEARCH",
                        "Live search ${outcome.verdict.shortLabel} for \"$trimmed\" \u2014 Share/ET fallback active",
                        LogLevel.WARN
                    )
                }
            }
        }
    }

    fun selectMovieSearchHit(hit: MovieSearchHit) {
        searchJob?.cancel()
        val activeDate = activePrimaryDateCode()
        val canonicalUrl = BmsUrlResolver.synthesizeCanonicalBmsUrl(
            citySlug = hit.citySlug,
            movieSlug = hit.movieSlug,
            eventCode = hit.eventCode,
            selectedDateCode = activeDate
        )

        val lockedTarget = _uiState.value.movieTarget.copy(
            rawInput = hit.rawUrl.ifBlank { canonicalUrl },
            resolvedPollingUrl = canonicalUrl,
            movieName = hit.title,
            movieSlug = hit.movieSlug,
            citySlug = hit.citySlug.ifBlank { "chennai" },
            eventCode = hit.eventCode.uppercase(Locale.US),
            platform = SourcePlatform.BMS_PRIMARY,
            isTargetLocked = true
        )

        _uiState.update { current ->
            current.copy(
                movieTarget = lockedTarget,
                searchQueryInput = hit.title,
                isSearchingMovies = false,
                movieSearchHits = emptyList(),
                searchFeedbackMessage = null,
                transientBannerMessage = "TARGET LOCKED \u00B7 ${lockedTarget.eventCode} \u00B7 AUTO-URL READY"
            )
        }
        repository.appendLog(
            "LOCK",
            "Selected \"${hit.title}\" (${lockedTarget.eventCode}) -> $canonicalUrl",
            LogLevel.PARSE
        )
        viewModelScope.launch { dataStore.saveMovieTarget(lockedTarget) }
    }

    fun lockDirectManualTarget(movieTitle: String, rawEventCode: String) {
        val cleanTitle = movieTitle.trim()
        val cleanCode = rawEventCode.trim().uppercase(Locale.US)
        if (cleanCode.isBlank()) return

        val slug = BmsUrlResolver.buildSlug(cleanTitle.ifBlank { "movie" })
        val activeDate = activePrimaryDateCode()
        val canonicalUrl = BmsUrlResolver.synthesizeCanonicalBmsUrl(
            citySlug = _uiState.value.movieTarget.citySlug,
            movieSlug = slug,
            eventCode = cleanCode,
            selectedDateCode = activeDate
        )

        val lockedTarget = _uiState.value.movieTarget.copy(
            rawInput = canonicalUrl,
            resolvedPollingUrl = canonicalUrl,
            movieName = cleanTitle.ifBlank { cleanCode },
            movieSlug = slug,
            citySlug = _uiState.value.movieTarget.citySlug.ifBlank { "chennai" },
            eventCode = cleanCode,
            platform = SourcePlatform.BMS_PRIMARY,
            isTargetLocked = true
        )

        _uiState.update { current ->
            current.copy(
                movieTarget = lockedTarget,
                searchQueryInput = lockedTarget.movieName,
                movieSearchHits = emptyList(),
                searchFeedbackMessage = null,
                transientBannerMessage = "TARGET LOCKED \u00B7 $cleanCode \u00B7 AUTO-URL READY"
            )
        }
        repository.appendLog(
            "LOCK",
            "Manual ET lock -> ${lockedTarget.movieName} ($cleanCode) -> $canonicalUrl",
            LogLevel.PARSE
        )
        viewModelScope.launch { dataStore.saveMovieTarget(lockedTarget) }
    }

    fun handleSharedIntentText(sharedText: String) {
        if (sharedText.isBlank()) return
        searchJob?.cancel()
        _uiState.update { it.copy(searchQueryInput = sharedText.trim(), movieSearchHits = emptyList()) }
        resolveAndLockInput(rawInput = sharedText, fromShareSheet = true)
    }

    private fun resolveAndLockInput(rawInput: String, fromShareSheet: Boolean) {
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            val isShortLink = BmsUrlResolver.isShortRedirectUrl(rawInput)
            if (isShortLink) {
                _uiState.update { it.copy(isResolvingRedirect = true) }
                repository.appendLog("REDIRECT", "Resolving short BMS share link on IO...", LogLevel.INFO)
            }

            val activeDate = activePrimaryDateCode()
            val resolved = BmsUrlResolver.resolveInput(
                rawInput = rawInput,
                selectedDateCode = activeDate,
                httpClient = httpClient
            )

            val todayCode = DateStripGenerator.todayDateCode()
            val updatedDates = if (resolved.extractedDateCode != null &&
                DateStripGenerator.isTodayOrFutureDateCode(resolved.extractedDateCode, todayCode)
            ) {
                _uiState.value.movieTarget.selectedDateCodes + resolved.extractedDateCode
            } else {
                _uiState.value.movieTarget.selectedDateCodes
            }
            val mergedDates = DateStripGenerator.mergeWithCustomDates(
                basePills = initialDates,
                selectedCodes = updatedDates,
                todayCode = todayCode
            )
            val finalActiveDate = updatedDates.sorted().firstOrNull() ?: activeDate
            val finalPollingUrl = if (resolved.platform == SourcePlatform.BMS_PRIMARY && resolved.eventCode.isNotBlank()) {
                BmsUrlResolver.synthesizeCanonicalBmsUrl(
                    citySlug = resolved.citySlug,
                    movieSlug = resolved.movieSlug,
                    eventCode = resolved.eventCode,
                    selectedDateCode = finalActiveDate
                )
            } else {
                resolved.canonicalPollingUrl
            }

            val locked = resolved.eventCode.isNotBlank() || resolved.platform == SourcePlatform.DISTRICT
            val updatedTarget = _uiState.value.movieTarget.copy(
                rawInput = resolved.resolvedFinalUrl.ifBlank { rawInput.trim() },
                resolvedPollingUrl = finalPollingUrl,
                movieName = resolved.movieTitle.ifBlank { _uiState.value.movieTarget.movieName },
                movieSlug = resolved.movieSlug,
                citySlug = resolved.citySlug.ifBlank { "chennai" },
                eventCode = resolved.eventCode,
                platform = resolved.platform,
                selectedDateCodes = updatedDates,
                isTargetLocked = locked
            )

            val logTag = if (fromShareSheet) "SHARE-SHEET" else if (resolved.wasRedirectResolved) "REDIRECT" else "RESOLVER"
            val lockBanner = when {
                fromShareSheet && updatedTarget.eventCode.isNotBlank() ->
                    "TARGET LOCKED \u00B7 ${updatedTarget.eventCode} \u00B7 AUTO-URL READY"
                fromShareSheet ->
                    "IMPORTED VIA SHARE SHEET: ${updatedTarget.movieName.ifBlank { updatedTarget.platform.badgeLabel }}"
                locked && updatedTarget.eventCode.isNotBlank() ->
                    "TARGET LOCKED \u00B7 ${updatedTarget.eventCode} \u00B7 AUTO-URL READY"
                else -> null
            }

            _uiState.update { current ->
                current.copy(
                    isResolvingRedirect = false,
                    calendarDates = mergedDates,
                    movieTarget = updatedTarget,
                    searchQueryInput = updatedTarget.movieName.ifBlank { current.searchQueryInput },
                    movieSearchHits = emptyList(),
                    searchFeedbackMessage = null,
                    transientBannerMessage = lockBanner ?: current.transientBannerMessage
                )
            }
            repository.appendLog(
                tag = logTag,
                message = "Resolved ${updatedTarget.platform.badgeLabel} \u2022 \"${updatedTarget.movieName.ifBlank { "Untitled" }}\" \u2022 ${updatedTarget.eventCode.ifBlank { "NO-CODE" }} -> $finalPollingUrl",
                level = LogLevel.PARSE
            )
            dataStore.saveMovieTarget(updatedTarget)
        }
    }

    fun updateFallbackDistrictUrl(url: String) {
        val updated = _uiState.value.movieTarget.copy(fallbackDistrictUrl = url.trim())
        _uiState.update { it.copy(movieTarget = updated) }
        viewModelScope.launch { dataStore.saveMovieTarget(updated) }
    }

    fun updateMovieName(name: String) {
        val currentTarget = _uiState.value.movieTarget
        val newSlug = currentTarget.movieSlug.ifBlank { BmsUrlResolver.buildSlug(name) }
        val updated = syncCanonicalUrlForTarget(
            currentTarget.copy(movieName = name, movieSlug = newSlug),
            activePrimaryDateCode()
        )
        _uiState.update { it.copy(movieTarget = updated) }
        viewModelScope.launch { dataStore.saveMovieTarget(updated) }
    }

    fun clearMovieTarget() {
        searchJob?.cancel()
        resolveJob?.cancel()
        val currentDates = _uiState.value.movieTarget.selectedDateCodes
        val cleared = MovieTarget(
            rawInput = "",
            resolvedPollingUrl = "",
            fallbackDistrictUrl = "",
            movieName = "",
            movieSlug = "",
            citySlug = "chennai",
            eventCode = "",
            platform = SourcePlatform.BMS_PRIMARY,
            selectedDateCodes = currentDates,
            isTargetLocked = false
        )
        repository.clearLastSnapshot()
        _uiState.update { current ->
            current.copy(
                movieTarget = cleared,
                searchQueryInput = "",
                isSearchingMovies = false,
                isResolvingRedirect = false,
                movieSearchHits = emptyList(),
                searchFeedbackMessage = null,
                lastPollSnapshot = null,
                dryRunSnapshotsByDate = emptyMap()
            )
        }
        repository.appendLog("TARGET", "Cleared movie target, search query, and live snapshot", LogLevel.INFO)
        viewModelScope.launch { dataStore.saveMovieTarget(cleared) }
    }

    fun toggleDateSelection(dateCode: String) {
        val currentDates = _uiState.value.movieTarget.selectedDateCodes
        val nextDates = if (dateCode in currentDates) {
            if (currentDates.size > 1) currentDates - dateCode else currentDates
        } else {
            currentDates + dateCode
        }
        val mergedDates = DateStripGenerator.mergeWithCustomDates(
            basePills = initialDates,
            selectedCodes = nextDates
        )
        val primaryDate = nextDates.sorted().firstOrNull().orEmpty()
        val updatedTarget = syncCanonicalUrlForTarget(
            _uiState.value.movieTarget.copy(selectedDateCodes = nextDates),
            primaryDate
        )
        _uiState.update {
            it.copy(
                calendarDates = mergedDates,
                movieTarget = updatedTarget
            )
        }
        repository.appendLog(
            "DATES",
            "Active dates (${nextDates.size}): ${nextDates.sorted().joinToString(", ")}" +
                if (updatedTarget.resolvedPollingUrl.isNotBlank()) " \u2022 URL synced -> $primaryDate" else "",
            LogLevel.STATE
        )
        viewModelScope.launch { dataStore.saveMovieTarget(updatedTarget) }
    }

    fun selectSingleDateAndPoll(dateCode: String) {
        val nextDates = setOf(dateCode)
        val mergedDates = DateStripGenerator.mergeWithCustomDates(
            basePills = initialDates,
            selectedCodes = nextDates
        )
        val updatedTarget = syncCanonicalUrlForTarget(
            _uiState.value.movieTarget.copy(selectedDateCodes = nextDates),
            dateCode
        )
        _uiState.update {
            it.copy(
                calendarDates = mergedDates,
                movieTarget = updatedTarget
            )
        }
        repository.appendLog("DATES", "Switched target date to $dateCode from live BMS strip", LogLevel.STATE)
        viewModelScope.launch {
            dataStore.saveMovieTarget(updatedTarget)
            runSinglePollDryRun()
        }
    }

    fun selectDryRunSnapshotDate(dateCode: String) {
        val chosenSnapshot = _uiState.value.dryRunSnapshotsByDate[dateCode] ?: return
        _uiState.update { state ->
            state.copy(lastPollSnapshot = chosenSnapshot)
        }
    }

    fun runSinglePollDryRun() {
        val currentState = _uiState.value
        if (currentState.isPollingSingleRun) return

        val effectiveUrl = currentState.movieTarget.resolvedPollingUrl.trim()
            .ifBlank { currentState.movieTarget.rawInput.trim() }
        val fallbackUrl = currentState.movieTarget.fallbackDistrictUrl.trim()
        if (!effectiveUrl.startsWith("http") && !fallbackUrl.startsWith("http")) {
            _uiState.update {
                it.copy(transientBannerMessage = "SEARCH A MOVIE OR SHARE/PASTE A BMS LINK FIRST")
            }
            repository.appendLog("POLL", "Skipped dry-run: no locked movie target or valid URL", LogLevel.WARN)
            return
        }

        val selectedVenues = currentState.venues.filter { it.isSelected }
        val datesToPoll = currentState.movieTarget.selectedDateCodes
            .map { it.trim() }
            .filter { it.length == 8 }
            .sorted()
            .ifEmpty { listOf(activePrimaryDateCode()) }
            .take(4)

        viewModelScope.launch {
            _uiState.update { it.copy(isPollingSingleRun = true) }
            repository.appendLog(
                tag = "DRY-RUN",
                message = "Polling ${datesToPoll.size} date(s) [${datesToPoll.joinToString(",")}] \u2022 ${selectedVenues.size} selected venue(s) \u2022 enrich=${currentState.enrichFromVenuePage}",
                level = LogLevel.INFO
            )

            val snapshotsByDate = LinkedHashMap<String, LivePollSnapshot>(datesToPoll.size)
            val combinedDiscoveredUrls = LinkedHashMap<String, String>()
            var lastEngineUsed = com.example.network.FetchEngine.OKHTTP
            var lastOutcome: com.example.engine.SinglePollOutcome? = null

            for ((idx, dateCode) in datesToPoll.withIndex()) {
                val outcome = pollEngine.executeSinglePoll(
                    target = currentState.movieTarget,
                    selectedVenues = selectedVenues,
                    formatFilters = currentState.selectedFormatFilters,
                    fallbackMode = currentState.fallbackMode,
                    enrichFromVenuePage = currentState.enrichFromVenuePage,
                    targetDateCode = dateCode
                )
                lastOutcome = outcome
                lastEngineUsed = outcome.engineUsed
                snapshotsByDate[dateCode] = outcome.snapshot
                outcome.discoveredVenueUrls.forEach { (venueId, url) ->
                    combinedDiscoveredUrls.putIfAbsent(venueId, url)
                }

                // CRITICAL DRY-RUN RULE: Never touch persisted watchState / diff memory during dry runs
                repository.recordDryRunPollOutcome(outcome)

                if (idx < datesToPoll.lastIndex) {
                    delay(400L)
                }
            }

            val updatedVenues = if (combinedDiscoveredUrls.isNotEmpty()) {
                _uiState.value.venues.map { venue ->
                    val foundUrl = combinedDiscoveredUrls[venue.id]
                    if (venue.customUrl.isBlank() && !foundUrl.isNullOrBlank()) {
                        venue.copy(customUrl = foundUrl)
                    } else {
                        venue
                    }
                }
            } else {
                _uiState.value.venues
            }

            if (updatedVenues !== _uiState.value.venues) {
                dataStore.saveVenues(updatedVenues)
            }

            repository.updateServiceStatus { it.copy(lastEngineTag = lastEngineUsed.shortTag) }

            val allSnapshots = snapshotsByDate.values.toList()
            val primarySnap = allSnapshots.firstOrNull { it.totalMatchedShows > 0 }
                ?: allSnapshots.firstOrNull { it.dateOpen }
                ?: lastOutcome?.snapshot

            val totalMatchedAcrossDates = allSnapshots.sumOf { it.totalMatchedShows }
            val totalLatencyMs = allSnapshots.sumOf { it.latencyMs }
            val banner = when {
                primarySnap == null -> "DRY-RUN COMPLETE"
                allSnapshots.size == 1 -> when {
                    primarySnap.errorMessage != null ->
                        "POLL ${primarySnap.verdict.shortLabel} [${lastEngineUsed.shortTag}] (${primarySnap.latencyMs}ms)"
                    !primarySnap.bookingsOpenCitywide ->
                        "STANDBY [${lastEngineUsed.shortTag}] \u2014 BOOKINGS NOT OPEN YET (${primarySnap.latencyMs}ms)"
                    !primarySnap.dateOpen ->
                        "DATE ${primarySnap.targetDateCode} NOT OPEN YET (${primarySnap.stripDates.size} OPEN DATES FOUND)"
                    else ->
                        "POLL OK [${lastEngineUsed.shortTag}] \u2022 ${primarySnap.totalMatchedShows} MATCHED SHOWS (${primarySnap.latencyMs}ms)"
                }
                else -> when {
                    allSnapshots.all { !it.bookingsOpenCitywide && it.errorMessage == null } ->
                        "STANDBY [${lastEngineUsed.shortTag}] \u2014 ${allSnapshots.size} DATES WATCHING (${totalLatencyMs}ms)"
                    totalMatchedAcrossDates > 0 ->
                        "POLL OK [${lastEngineUsed.shortTag}] \u2022 $totalMatchedAcrossDates SHOWS ACROSS ${allSnapshots.size} DATES"
                    primarySnap.errorMessage != null ->
                        "POLL ${primarySnap.verdict.shortLabel} [${lastEngineUsed.shortTag}] (${primarySnap.latencyMs}ms)"
                    else ->
                        "POLLED ${allSnapshots.size} DATES [${lastEngineUsed.shortTag}] \u2022 ${allSnapshots.count { it.dateOpen }} OPEN"
                }
            }

            _uiState.update { state ->
                state.copy(
                    isPollingSingleRun = false,
                    venues = updatedVenues,
                    lastPollSnapshot = primarySnap,
                    dryRunSnapshotsByDate = snapshotsByDate,
                    transientBannerMessage = banner
                )
            }
        }
    }

    fun toggleRuleNewShows(enabled: Boolean) {
        updateWatchRules(_uiState.value.watchRules.copy(newShowsAdded = enabled), "NEW SHOWS ADDED", enabled)
    }

    fun toggleRuleSeatsReopen(enabled: Boolean) {
        updateWatchRules(_uiState.value.watchRules.copy(soldOutSeatsReopen = enabled), "SOLD-OUT SEATS REOPEN", enabled)
    }

    fun toggleRuleDateOpensCitywide(enabled: Boolean) {
        updateWatchRules(_uiState.value.watchRules.copy(dateOpensCitywide = enabled), "DATE OPENS CITYWIDE", enabled)
    }

    fun toggleEnrichFromVenuePage(enabled: Boolean) {
        _uiState.update { it.copy(enrichFromVenuePage = enabled) }
        repository.appendLog("ENRICH", "Secondary venue-page enrichment -> ${if (enabled) "ON" else "OFF"}", LogLevel.STATE)
        viewModelScope.launch { dataStore.saveEnrichFromVenuePage(enabled) }
    }

    private fun updateWatchRules(updated: WatchRules, ruleLabel: String, enabled: Boolean) {
        _uiState.update { it.copy(watchRules = updated) }
        repository.appendLog("RULE", "$ruleLabel -> ${if (enabled) "ON" else "OFF"}", LogLevel.STATE)
        viewModelScope.launch { dataStore.saveWatchRules(updated) }
    }

    fun toggleVenueSelection(venueId: String) {
        var toggledVenue: TheatreVenue? = null
        val updatedVenues = _uiState.value.venues.map { venue ->
            if (venue.id == venueId) {
                venue.copy(isSelected = !venue.isSelected).also { toggledVenue = it }
            } else {
                venue
            }
        }
        _uiState.update { it.copy(venues = updatedVenues) }
        toggledVenue?.let { v ->
            repository.appendLog(
                "VENUE",
                "${v.bmsCode} (${v.name}) -> ${if (v.isSelected) "ARMED" else "REMOVED"}",
                LogLevel.STATE
            )
        }
        viewModelScope.launch { dataStore.saveVenues(updatedVenues) }
    }

    fun toggleVenueFavorite(venueId: String) {
        var starredVenue: TheatreVenue? = null
        val updatedVenues = _uiState.value.venues.map { venue ->
            if (venue.id == venueId) {
                venue.copy(isFavorite = !venue.isFavorite).also { starredVenue = it }
            } else {
                venue
            }
        }
        _uiState.update { it.copy(venues = updatedVenues) }
        starredVenue?.let { v ->
            repository.appendLog(
                "PIN",
                "${v.name} -> ${if (v.isFavorite) "PROMOTED TO FAVORITES" else "MOVED TO ALL CHENNAI"}",
                LogLevel.STATE
            )
        }
        viewModelScope.launch { dataStore.saveVenues(updatedVenues) }
    }

    fun selectAllFavoriteVenues() {
        val updatedVenues = _uiState.value.venues.map { venue ->
            if (venue.isFavorite) venue.copy(isSelected = true) else venue
        }
        val favCount = updatedVenues.count { it.isFavorite }
        _uiState.update { it.copy(venues = updatedVenues) }
        repository.appendLog("VENUE", "Selected all $favCount pinned favorite venues", LogLevel.STATE)
        viewModelScope.launch { dataStore.saveVenues(updatedVenues) }
    }

    fun clearAllSelectedVenues() {
        val updatedVenues = _uiState.value.venues.map { venue ->
            if (venue.isSelected) venue.copy(isSelected = false) else venue
        }
        _uiState.update { it.copy(venues = updatedVenues) }
        repository.appendLog("VENUE", "Cleared all selected venues", LogLevel.INFO)
        viewModelScope.launch { dataStore.saveVenues(updatedVenues) }
    }

    fun toggleGlobalFormatFilter(tag: String) {
        val currentFilters = _uiState.value.selectedFormatFilters
        val nextFilters = when {
            tag == ChennaiVenueCatalog.ALL_SCREENS_FILTER -> setOf(ChennaiVenueCatalog.ALL_SCREENS_FILTER)
            tag in currentFilters -> {
                val remaining = currentFilters - tag
                if (remaining.isEmpty()) setOf(ChennaiVenueCatalog.ALL_SCREENS_FILTER) else remaining
            }
            else -> (currentFilters - ChennaiVenueCatalog.ALL_SCREENS_FILTER) + tag
        }
        _uiState.update { it.copy(selectedFormatFilters = nextFilters) }
        repository.appendLog("FILTER", "Screen filters -> ${nextFilters.joinToString(" | ")}", LogLevel.STATE)
        viewModelScope.launch { dataStore.saveFormatFilters(nextFilters) }
    }

    fun updateVenueCustomKeywords(venueId: String, keywords: String) {
        val cleanKeywords = keywords.trim()
        val updatedVenues = _uiState.value.venues.map { venue ->
            if (venue.id == venueId) venue.copy(customScreenKeywords = cleanKeywords) else venue
        }
        val targetVenue = updatedVenues.firstOrNull { it.id == venueId }
        _uiState.update { it.copy(venues = updatedVenues) }
        repository.appendLog(
            "OVERRIDE",
            "${targetVenue?.bmsCode ?: venueId} custom screen filter = \"${cleanKeywords.ifBlank { "GLOBAL DEFAULT" }}\"",
            LogLevel.STATE
        )
        viewModelScope.launch { dataStore.saveVenues(updatedVenues) }
    }

    fun addCustomVenue(
        name: String,
        area: String,
        bmsCode: String,
        venueUrl: String,
        screenKeywords: String,
        pinToFavorites: Boolean
    ) {
        val cleanName = name.trim()
        val cleanCode = bmsCode.trim().uppercase(Locale.US).take(6)
        if (cleanName.isBlank() || cleanCode.isBlank()) return

        val parsedTags = screenKeywords
            .split(',', '|')
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.isNotBlank() }
            .ifEmpty { listOf("CUSTOM") }

        val newVenue = TheatreVenue(
            id = "custom_${cleanCode.lowercase(Locale.US)}_${System.currentTimeMillis()}",
            name = cleanName,
            area = area.trim().ifBlank { "Chennai" },
            bmsCode = cleanCode,
            tags = parsedTags,
            customUrl = venueUrl.trim(),
            customScreenKeywords = screenKeywords.trim(),
            isFavorite = pinToFavorites,
            isSelected = true,
            isCustom = true
        )

        val updatedVenues = _uiState.value.venues + newVenue
        _uiState.update {
            it.copy(
                venues = updatedVenues,
                transientBannerMessage = "ADDED CUSTOM VENUE: ${newVenue.name.uppercase(Locale.US)} (${newVenue.bmsCode})"
            )
        }
        repository.appendLog("VENUE+", "Added custom venue ${newVenue.name} [BMS:${newVenue.bmsCode}]", LogLevel.STATE)
        viewModelScope.launch { dataStore.saveVenues(updatedVenues) }
    }

    fun syncLiveChennaiDirectory() {
        val current = _uiState.value
        if (current.isSyncingDirectory) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSyncingDirectory = true) }
            repository.appendLog(
                "SYNC",
                "Fetching live Chennai cinema directory (OkHttp + Stealth WebView fallback)...",
                LogLevel.INFO
            )

            val outcome = pollEngine.syncLiveChennaiDirectory(
                currentPrimaryUrl = current.movieTarget.resolvedPollingUrl.ifBlank { current.movieTarget.rawInput },
                existingVenues = current.venues
            )
            repository.appendRawPollLines(outcome.pollLogLines)

            if (outcome.totalSyncedFromNetwork > 0) {
                dataStore.saveVenues(outcome.mergedVenues)
                val totalNow = outcome.mergedVenues.size
                _uiState.update { state ->
                    state.copy(
                        isSyncingDirectory = false,
                        venues = outcome.mergedVenues,
                        lastDirectorySyncLabel = "SYNCED $totalNow CHENNAI VENUES (+${outcome.newlyAddedCount} NEW FROM BMS LIVE)",
                        transientBannerMessage = "SYNCED $totalNow CHENNAI VENUES (+${outcome.newlyAddedCount} NEW)"
                    )
                }
            } else {
                _uiState.update { state ->
                    state.copy(
                        isSyncingDirectory = false,
                        lastDirectorySyncLabel = "${state.venues.size} LOCAL VENUES \u2022 LIVE SYNC: ${outcome.errorNote ?: "UNAVAILABLE"}",
                        transientBannerMessage = "DIRECTORY SYNC: ${outcome.errorNote ?: "NO VENUES FOUND"}"
                    )
                }
            }
        }
    }

    fun updatePollIntervalSeconds(seconds: Int) {
        val clamped = ((seconds + 2) / 5 * 5).coerceIn(30, 120)
        if (clamped == _uiState.value.pollIntervalSeconds) return
        _uiState.update { it.copy(pollIntervalSeconds = clamped) }
        repository.appendLog("POLL", "Poll cadence set -> ${clamped}s \u00B1 5s jitter", LogLevel.STATE)
        viewModelScope.launch { dataStore.savePollInterval(clamped) }
    }

    fun selectFallbackMode(mode: FallbackMode) {
        _uiState.update { it.copy(fallbackMode = mode) }
        repository.appendLog("SOURCE", "Source routing -> ${mode.shortLabel}", LogLevel.STATE)
        viewModelScope.launch { dataStore.saveFallbackMode(mode) }
    }

    fun emitDiagnosticSnapshot() {
        val s = _uiState.value
        val selectedCodes = s.venues.filter { it.isSelected }.joinToString(",") { it.bmsCode }.ifBlank { "NONE" }
        val dates = s.movieTarget.selectedDateCodes.sorted().joinToString(",").ifBlank { "NONE" }
        repository.appendLog(
            tag = "DIAG",
            message = "TARGET=${s.movieTarget.eventCode.ifBlank { "UNSET" }} | SERVICE=${if (s.serviceStatus.isServiceRunning) "ACTIVE" else "IDLE"} | COOKIES=${repository.cookieJar.totalCookieCount()} | DOZE=${if (s.isBatteryOptimizationIgnored) "UNRESTRICTED" else "RESTRICTED"} | CATALOG=${s.cachedCatalogCount} | DATES=[$dates] | VENUES=[$selectedCodes]",
            level = LogLevel.PARSE
        )
    }

    fun formatAllLogsForCopy(): String = _uiState.value.consoleLogs.joinToString("\n") { entry ->
        entry.rawPollLine ?: "${entry.timestamp} [${entry.tag}] ${entry.message}"
    }

    fun notifyLogsCopied() {
        _uiState.update { it.copy(transientBannerMessage = "COPIED ${it.consoleLogs.size} CONSOLE LOG LINES") }
    }

    fun notifyResolvedUrlCopied() {
        _uiState.update { it.copy(transientBannerMessage = "COPIED SYNTHESIZED POLLING URL") }
    }

    fun clearConsoleLogs() {
        repository.clearLogs()
    }

    fun dismissBannerMessage() {
        _uiState.update { it.copy(transientBannerMessage = null) }
    }

    private fun activePrimaryDateCode(): String =
        _uiState.value.movieTarget.selectedDateCodes.sorted().firstOrNull()
            ?: _uiState.value.calendarDates.firstOrNull()?.dateCode.orEmpty()

    private fun syncCanonicalUrlForTarget(target: MovieTarget, activeDateCode: String): MovieTarget {
        if (target.platform == SourcePlatform.BMS_PRIMARY && target.eventCode.isNotBlank()) {
            val slug = target.movieSlug.ifBlank { BmsUrlResolver.buildSlug(target.movieName) }
            val canonical = BmsUrlResolver.synthesizeCanonicalBmsUrl(
                citySlug = target.citySlug,
                movieSlug = slug,
                eventCode = target.eventCode,
                selectedDateCode = activeDateCode
            )
            return target.copy(
                movieSlug = slug,
                resolvedPollingUrl = canonical,
                isTargetLocked = true
            )
        }
        return target
    }
}
