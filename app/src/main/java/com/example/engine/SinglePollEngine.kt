package com.example.engine

import com.example.model.FallbackMode
import com.example.model.LivePollSnapshot
import com.example.model.MatchedShowItem
import com.example.model.MatchedVenueGroup
import com.example.model.MovieTarget
import com.example.model.SourcePlatform
import com.example.model.TheatreVenue
import com.example.network.FetchEngine
import com.example.network.FetchResult
import com.example.network.FetchVerdict
import com.example.network.RadarHttpClient
import com.example.network.StealthWebViewFetcher
import com.example.network.TargetSourceType
import com.example.parser.BmsParseException
import com.example.parser.BmsParser
import com.example.parser.DiscoveredChennaiVenue
import com.example.parser.DistrictParser
import com.example.parser.EnrichedShowDetails
import com.example.parser.ScreenMatcher
import com.example.parser.SeatCategoryPrice
import com.example.util.BmsUrlResolver
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

data class SinglePollOutcome(
    val snapshot: LivePollSnapshot,
    val pollLogLines: List<String>,
    val discoveredVenueUrls: Map<String, String> = emptyMap(),
    val engineUsed: FetchEngine = FetchEngine.OKHTTP
)

data class DirectorySyncOutcome(
    val mergedVenues: List<TheatreVenue>,
    val newlyAddedCount: Int,
    val totalSyncedFromNetwork: Int,
    val pollLogLines: List<String>,
    val errorNote: String? = null
)

data class CachedShowEnrichment(
    val screenName: String,
    val attributes: String,
    val categories: List<SeatCategoryPrice>,
    val pricedAtEpochMs: Long
)

class SinglePollEngine(
    private val httpClient: RadarHttpClient = RadarHttpClient(),
    private val webViewFetcher: StealthWebViewFetcher? = null
) {

    /**
     * In-memory per-session enrichment cache:
     * - screenName & attributes are kept permanently across polls.
     * - seat categories/prices expire after PRICE_CACHE_TTL_MS (5 minutes).
     */
    private val sessionEnrichmentCache = ConcurrentHashMap<String, CachedShowEnrichment>()

    fun cacheEnrichedDetails(
        venueCode: String,
        lookupKey: String,
        details: EnrichedShowDetails,
        nowMs: Long = System.currentTimeMillis(),
        targetDateCode: String = ""
    ) {
        if (lookupKey.isBlank()) return
        val cacheKey = buildEnrichmentCacheKey(venueCode, lookupKey, targetDateCode)
        val existing = sessionEnrichmentCache[cacheKey]
        val mergedScreen = details.screenName.ifBlank { existing?.screenName.orEmpty() }
        val mergedAttrs = details.attributes.ifBlank { existing?.attributes.orEmpty() }
        val hasNewPrices = details.categories.isNotEmpty()
        val mergedCategories = if (hasNewPrices) details.categories else existing?.categories.orEmpty()
        val mergedPricedAt = if (hasNewPrices) nowMs else (existing?.pricedAtEpochMs ?: 0L)

        sessionEnrichmentCache[cacheKey] = CachedShowEnrichment(
            screenName = mergedScreen,
            attributes = mergedAttrs,
            categories = mergedCategories,
            pricedAtEpochMs = mergedPricedAt
        )
    }

    fun lookupCachedEnrichment(
        venueCode: String,
        lookupKey: String,
        nowMs: Long = System.currentTimeMillis(),
        targetDateCode: String = ""
    ): EnrichedShowDetails? {
        if (lookupKey.isBlank()) return null
        val entry = sessionEnrichmentCache[buildEnrichmentCacheKey(venueCode, lookupKey, targetDateCode)] ?: return null
        val freshPrices = if (entry.categories.isNotEmpty() && (nowMs - entry.pricedAtEpochMs) < PRICE_CACHE_TTL_MS) {
            entry.categories
        } else {
            emptyList()
        }
        return EnrichedShowDetails(
            screenName = entry.screenName,
            attributes = entry.attributes,
            categories = freshPrices
        )
    }

    fun hasFreshCachedEnrichment(
        venueCode: String,
        lookupKey: String,
        nowMs: Long = System.currentTimeMillis(),
        targetDateCode: String = ""
    ): Boolean {
        if (lookupKey.isBlank()) return false
        val entry = sessionEnrichmentCache[buildEnrichmentCacheKey(venueCode, lookupKey, targetDateCode)] ?: return false
        return entry.pricedAtEpochMs > 0L && (nowMs - entry.pricedAtEpochMs) < PRICE_CACHE_TTL_MS
    }

    fun clearEnrichmentCache() {
        sessionEnrichmentCache.clear()
    }

    private fun buildEnrichmentCacheKey(
        venueCode: String,
        lookupKey: String,
        targetDateCode: String = ""
    ): String = "${venueCode.uppercase(Locale.US)}|${lookupKey.trim()}|${targetDateCode.trim()}"

    suspend fun executeSinglePoll(
        target: MovieTarget,
        selectedVenues: List<TheatreVenue>,
        formatFilters: Set<String>,
        fallbackMode: FallbackMode,
        enrichFromVenuePage: Boolean,
        targetDateCode: String
    ): SinglePollOutcome = withContext(Dispatchers.IO) {
        val primaryUrl = target.resolvedPollingUrl.trim().ifBlank { target.rawInput.trim() }
        val fallbackDistrictUrl = target.fallbackDistrictUrl.trim()
        val useDistrictDirectly =
            target.platform == SourcePlatform.DISTRICT ||
                primaryUrl.lowercase(Locale.US).contains("district.in") ||
                (fallbackMode == FallbackMode.DISTRICT_PRIMARY && fallbackDistrictUrl.startsWith("http"))

        if (useDistrictDirectly) {
            val districtUrl = if (primaryUrl.lowercase(Locale.US).contains("district.in")) {
                primaryUrl
            } else {
                fallbackDistrictUrl
            }
            return@withContext runDistrictPoll(
                url = districtUrl,
                enginePrefix = "DISTRICT",
                selectedVenues = selectedVenues,
                formatFilters = formatFilters,
                targetDateCode = targetDateCode,
                prefixLogs = emptyList()
            )
        }

        val effectiveBmsUrl = if (target.eventCode.isNotBlank()) {
            BmsUrlResolver.synthesizeCanonicalBmsUrl(
                citySlug = target.citySlug,
                movieSlug = target.movieSlug.ifBlank { BmsUrlResolver.buildSlug(target.movieName) },
                eventCode = target.eventCode,
                selectedDateCode = targetDateCode
            )
        } else {
            BmsParser.applyDateCodeToUrl(primaryUrl, targetDateCode)
        }

        val logs = mutableListOf<String>()
        val bmsFetch = fetchWithSmartRouting(
            url = effectiveBmsUrl,
            sourceType = TargetSourceType.BMS,
            logs = logs
        )
        val pollTime = currentPollClock()
        val engineLabel = "BMS [${bmsFetch.engine.shortTag}]"

        // Automatic District failover if BOTH OkHttp and WebView still return CHALLENGE / BLOCKED
        if (bmsFetch.verdict.isChallengeOrBlocked &&
            fallbackMode != FallbackMode.BMS_ONLY &&
            fallbackDistrictUrl.startsWith("http")
        ) {
            logs.add(
                formatPollLine(
                    clock = pollTime,
                    fetch = bmsFetch,
                    note = "${bmsFetch.verdict.shortLabel} \u2014 auto-switching to District fallback"
                )
            )
            return@withContext runDistrictPoll(
                url = fallbackDistrictUrl,
                enginePrefix = "DISTRICT FALLBACK",
                selectedVenues = selectedVenues,
                formatFilters = formatFilters,
                targetDateCode = targetDateCode,
                prefixLogs = logs
            )
        }

        // Unreleased / upcoming movie guardrail (Case A):
        // Requesting /buytickets/ redirected back to the movie synopsis/info page (not a Cloudflare block)
        val requestedBuyTickets = effectiveBmsUrl.contains("/buytickets/", ignoreCase = true)
        val redirectedOffBuyTickets = requestedBuyTickets &&
            !bmsFetch.url.contains("/buytickets/", ignoreCase = true)
        if (redirectedOffBuyTickets && !bmsFetch.verdict.isChallengeOrBlocked && bmsFetch.httpCode == 200) {
            logs.add(formatPollLine(pollTime, bmsFetch, "STANDBY \u2014 Bookings not open yet"))
            return@withContext SinglePollOutcome(
                snapshot = LivePollSnapshot(
                    polledAtLabel = pollTime,
                    engineLabel = engineLabel,
                    httpCode = bmsFetch.httpCode,
                    verdict = FetchVerdict.Ok,
                    payloadFormatted = bmsFetch.formattedSizeString(),
                    payloadCompact = bmsFetch.compactSizeString(),
                    latencyMs = bmsFetch.latencyMs,
                    targetDateCode = targetDateCode,
                    pageDate = "",
                    dateOpen = false,
                    bookingsOpenCitywide = false,
                    statusNote = BmsParser.BOOKINGS_NOT_OPEN_NOTE,
                    stripDates = emptyList(),
                    totalVenuesOnPage = 0,
                    totalShowsOnDate = 0,
                    matchedVenueGroups = emptyList(),
                    totalMatchedShows = 0,
                    errorMessage = null
                ),
                pollLogLines = logs,
                engineUsed = bmsFetch.engine
            )
        }

        if (bmsFetch.verdict !is FetchVerdict.Ok) {
            val note = "${bmsFetch.verdict.shortLabel} \u2014 ${bmsFetch.latencyMs}ms"
            logs.add(formatPollLine(pollTime, bmsFetch, note))
            return@withContext SinglePollOutcome(
                snapshot = LivePollSnapshot(
                    polledAtLabel = pollTime,
                    engineLabel = engineLabel,
                    httpCode = bmsFetch.httpCode,
                    verdict = bmsFetch.verdict,
                    payloadFormatted = bmsFetch.formattedSizeString(),
                    payloadCompact = bmsFetch.compactSizeString(),
                    latencyMs = bmsFetch.latencyMs,
                    targetDateCode = targetDateCode,
                    pageDate = "",
                    dateOpen = false,
                    stripDates = emptyList(),
                    totalVenuesOnPage = 0,
                    totalShowsOnDate = 0,
                    matchedVenueGroups = emptyList(),
                    totalMatchedShows = 0,
                    errorMessage = when (bmsFetch.verdict) {
                        is FetchVerdict.Challenge ->
                            "Cloudflare/WAF challenge persisted after ${bmsFetch.engine.displayLabel} (${bmsFetch.verdict.shortLabel}). Backoff active or add a District fallback URL."
                        is FetchVerdict.Blocked ->
                            "BookMyShow returned HTTP ${bmsFetch.httpCode} (BLOCKED) after ${bmsFetch.engine.displayLabel}. Exponential backoff engaged."
                        is FetchVerdict.NoData ->
                            "Page loaded (HTTP 200) without window.__INITIAL_STATE__. Verify the movie ET code or link."
                        is FetchVerdict.HttpError ->
                            "HTTP ${bmsFetch.verdict.code} returned from BookMyShow."
                        is FetchVerdict.NetworkError ->
                            "Network error (${bmsFetch.verdict.reason}). Check connectivity and URL syntax."
                        FetchVerdict.Ok -> null
                    }
                ),
                pollLogLines = logs,
                engineUsed = bmsFetch.engine
            )
        }

        val parsedPage = try {
            val rawJson = bmsFetch.extractedJsonState
            if (!rawJson.isNullOrBlank()) {
                BmsParser.parseShowtimesFromJson(rawJson, targetDateCode)
            } else {
                BmsParser.parseShowtimes(bmsFetch.bodyText, targetDateCode)
            }
        } catch (e: BmsParseException) {
            logs.add(formatPollLine(pollTime, bmsFetch, "PARSE ERROR \u2014 ${e.message}"))
            return@withContext SinglePollOutcome(
                snapshot = LivePollSnapshot(
                    polledAtLabel = pollTime,
                    engineLabel = engineLabel,
                    httpCode = bmsFetch.httpCode,
                    verdict = FetchVerdict.NoData,
                    payloadFormatted = bmsFetch.formattedSizeString(),
                    payloadCompact = bmsFetch.compactSizeString(),
                    latencyMs = bmsFetch.latencyMs,
                    targetDateCode = targetDateCode,
                    pageDate = "",
                    dateOpen = false,
                    stripDates = emptyList(),
                    totalVenuesOnPage = 0,
                    totalShowsOnDate = 0,
                    matchedVenueGroups = emptyList(),
                    totalMatchedShows = 0,
                    errorMessage = "BMS JSON parse failed: ${e.message}"
                ),
                pollLogLines = logs,
                engineUsed = bmsFetch.engine
            )
        }

        // Unreleased / upcoming movie guardrail (Case B):
        // Valid HTTP 200 + window.__INITIAL_STATE__ where showtimesFunctionalApi.queries is absent or empty
        if (!parsedPage.bookingsOpenCitywide) {
            logs.add(formatPollLine(pollTime, bmsFetch, "STANDBY \u2014 Bookings not open yet"))
            return@withContext SinglePollOutcome(
                snapshot = LivePollSnapshot(
                    polledAtLabel = pollTime,
                    engineLabel = engineLabel,
                    httpCode = bmsFetch.httpCode,
                    verdict = FetchVerdict.Ok,
                    payloadFormatted = bmsFetch.formattedSizeString(),
                    payloadCompact = bmsFetch.compactSizeString(),
                    latencyMs = bmsFetch.latencyMs,
                    targetDateCode = targetDateCode,
                    pageDate = "",
                    dateOpen = false,
                    bookingsOpenCitywide = false,
                    statusNote = parsedPage.statusNote ?: BmsParser.BOOKINGS_NOT_OPEN_NOTE,
                    stripDates = emptyList(),
                    totalVenuesOnPage = 0,
                    totalShowsOnDate = 0,
                    matchedVenueGroups = emptyList(),
                    totalMatchedShows = 0,
                    errorMessage = null
                ),
                pollLogLines = logs,
                engineUsed = bmsFetch.engine
            )
        }

        val discoveredUrls = LinkedHashMap<String, String>()
        val matchedGroups = mutableListOf<MatchedVenueGroup>()
        val nowMs = System.currentTimeMillis()

        data class MatchedVenueCandidate(
            val targetVenue: TheatreVenue,
            val parsedVenue: com.example.parser.BmsParsedVenue,
            val effectiveVenueCode: String,
            val resolvedVenueUrl: String?,
            val showsForDate: List<com.example.parser.BmsParsedShow>
        )

        // Pass 1: Match selected venues and identify unique venue URLs needing fresh enrichment
        val matchedCandidates = mutableListOf<MatchedVenueCandidate>()
        val urlsNeedingFetch = LinkedHashSet<String>()

        for (targetVenue in selectedVenues) {
            val matchedBmsVenue = parsedPage.venues.firstOrNull { parsedVenue ->
                ScreenMatcher.venueMatches(
                    targetBmsCode = targetVenue.bmsCode,
                    targetDistrictCode = targetVenue.districtCode,
                    targetVenueNames = listOf(targetVenue.name, "${targetVenue.name} ${targetVenue.area}"),
                    parsedCode = parsedVenue.venueCode,
                    parsedName = parsedVenue.venueName
                )
            } ?: continue

            val rawVenueUrl = targetVenue.customUrl.takeIf { it.isNotBlank() }
                ?: matchedBmsVenue.venueUrl
            val datedVenueUrl = rawVenueUrl
                ?.takeIf { it.isNotBlank() }
                ?.let { BmsParser.applyDateCodeToUrl(it, targetDateCode) }
            if (!datedVenueUrl.isNullOrBlank()) {
                discoveredUrls[targetVenue.id] = datedVenueUrl
            }

            val showsForDate = matchedBmsVenue.shows.filter { show ->
                show.dateCode.isBlank() || show.dateCode == targetDateCode
            }
            val effectiveVenueCode = matchedBmsVenue.venueCode.ifBlank { targetVenue.bmsCode }

            matchedCandidates.add(
                MatchedVenueCandidate(
                    targetVenue = targetVenue,
                    parsedVenue = matchedBmsVenue,
                    effectiveVenueCode = effectiveVenueCode,
                    resolvedVenueUrl = datedVenueUrl,
                    showsForDate = showsForDate
                )
            )

            if (enrichFromVenuePage && parsedPage.dateOpen && showsForDate.isNotEmpty() && !datedVenueUrl.isNullOrBlank()) {
                val anyShowNeedsFreshDetails = showsForDate.any { show ->
                    val timeKey = "time:" + ScreenMatcher.norm(show.time)
                    val freshBySession = show.sessionId.isNotBlank() &&
                        hasFreshCachedEnrichment(effectiveVenueCode, show.sessionId, nowMs, targetDateCode)
                    val freshByTime = hasFreshCachedEnrichment(effectiveVenueCode, timeKey, nowMs, targetDateCode)
                    !freshBySession && !freshByTime
                }
                if (anyShowNeedsFreshDetails) {
                    urlsNeedingFetch.add(datedVenueUrl)
                }
            }
        }

        // Pass 2: Parallel batched secondary venue-page enrichment (batches of 4)
        val fetchedDetailsByUrl: Map<String, Map<String, EnrichedShowDetails>> =
            if (urlsNeedingFetch.isEmpty()) {
                emptyMap()
            } else {
                coroutineScope {
                    urlsNeedingFetch.toList().chunked(MAX_PARALLEL_VENUE_FETCHES).flatMap { batch ->
                        batch.map { venueUrl ->
                            async {
                                venueUrl to fetchVenuePageDetails(
                                    resolvedVenueUrl = venueUrl,
                                    movieName = target.movieName,
                                    targetDateCode = targetDateCode
                                )
                            }
                        }.awaitAll()
                    }.toMap()
                }
            }

        // Pass 3: Update permanent screenName + 5-min price cache and build matched show groups
        val postFetchNowMs = System.currentTimeMillis()
        for (candidate in matchedCandidates) {
            val targetVenue = candidate.targetVenue
            val matchedBmsVenue = candidate.parsedVenue
            val datedVenueUrl = candidate.resolvedVenueUrl
            val showsForDate = candidate.showsForDate
            val effectiveVenueCode = candidate.effectiveVenueCode

            val freshMap = datedVenueUrl?.let { fetchedDetailsByUrl[it] }.orEmpty()
            if (freshMap.isNotEmpty()) {
                for ((key, details) in freshMap) {
                    cacheEnrichedDetails(effectiveVenueCode, key, details, postFetchNowMs, targetDateCode)
                }
            }

            var anyEnrichedForVenue = freshMap.isNotEmpty()
            val matchedShowItems = mutableListOf<MatchedShowItem>()
            for (show in showsForDate) {
                val timeKey = "time:" + ScreenMatcher.norm(show.time)
                val enriched = freshMap[show.sessionId]
                    ?: freshMap[timeKey]
                    ?: lookupCachedEnrichment(effectiveVenueCode, show.sessionId, postFetchNowMs, targetDateCode)
                    ?: lookupCachedEnrichment(effectiveVenueCode, timeKey, postFetchNowMs, targetDateCode)

                if (enriched != null) {
                    anyEnrichedForVenue = true
                }

                val isMatch = ScreenMatcher.screenMatches(
                    globalFilters = formatFilters,
                    customPerVenueKeywords = targetVenue.customScreenKeywords,
                    screenAttr = enriched?.attributes?.ifBlank { show.screenAttr } ?: show.screenAttr,
                    sectionTitle = show.sectionTitle,
                    enrichedScreenName = enriched?.screenName
                )
                if (!isMatch) continue

                val attrs = enriched?.attributes?.ifBlank { show.screenAttr } ?: show.screenAttr
                val screenLabel = listOfNotNull(
                    enriched?.screenName?.takeIf { it.isNotBlank() },
                    attrs.takeIf { it.isNotBlank() }
                ).joinToString(" \u00B7 ")
                    .ifBlank { show.sectionTitle.ifBlank { "STANDARD" } }
                    .uppercase(Locale.US)

                val effectiveEventCode = show.eventCode.ifBlank { target.eventCode }
                val seatUrl = BmsParser.buildSeatMapUrl(
                    citySlug = target.citySlug,
                    eventCode = effectiveEventCode,
                    venueCode = effectiveVenueCode,
                    sessionId = show.sessionId,
                    dateCode = show.dateCode.ifBlank { targetDateCode },
                    venueUrl = datedVenueUrl,
                    primaryUrl = effectiveBmsUrl
                )

                matchedShowItems.add(
                    MatchedShowItem(
                        id = "${targetVenue.id}_${show.sessionId.ifBlank { show.timeCode.ifBlank { show.time } }}_${show.time}",
                        sessionId = show.sessionId,
                        time = show.time,
                        timeCode = show.timeCode,
                        availStatus = show.availStatus,
                        statusDot = BmsParser.availStatusDot(show.availStatus),
                        statusText = BmsParser.availStatusText(show.availStatus),
                        screenAndFormatLabel = screenLabel,
                        sectionTitle = show.sectionTitle,
                        priceRange = enriched?.formattedPriceRange().orEmpty(),
                        categoryPricingSummary = enriched?.formattedCategoryPricingSummary().orEmpty(),
                        seatMapUrl = seatUrl,
                        isSoldOut = show.availStatus == "0",
                        isEnriched = enriched != null
                    )
                )
            }

            if (matchedShowItems.isNotEmpty() || showsForDate.isNotEmpty()) {
                matchedGroups.add(
                    MatchedVenueGroup(
                        venueId = targetVenue.id,
                        venueName = targetVenue.name,
                        venueArea = targetVenue.area,
                        bmsCode = targetVenue.bmsCode.ifBlank { matchedBmsVenue.venueCode },
                        districtCode = targetVenue.districtCode,
                        venueUrl = datedVenueUrl,
                        totalShowsAtVenue = showsForDate.size,
                        matchedShows = matchedShowItems,
                        enrichedFromVenuePage = anyEnrichedForVenue
                    )
                )
            }
        }

        val totalMatched = matchedGroups.sumOf { it.matchedShows.size }
        val statusSummary = if (!parsedPage.dateOpen) {
            "OK \u2014 date $targetDateCode not open yet (${parsedPage.venues.size} venues, pageDate=${parsedPage.pageDate.ifBlank { "?" }})"
        } else {
            "OK \u2014 ${parsedPage.venues.size} venues, $totalMatched matched shows"
        }
        logs.add(formatPollLine(pollTime, bmsFetch, statusSummary))

        SinglePollOutcome(
            snapshot = LivePollSnapshot(
                polledAtLabel = pollTime,
                engineLabel = engineLabel,
                httpCode = bmsFetch.httpCode,
                verdict = bmsFetch.verdict,
                payloadFormatted = bmsFetch.formattedSizeString(),
                payloadCompact = bmsFetch.compactSizeString(),
                latencyMs = bmsFetch.latencyMs,
                targetDateCode = targetDateCode,
                pageDate = parsedPage.pageDate,
                dateOpen = parsedPage.dateOpen,
                stripDates = parsedPage.stripDates,
                totalVenuesOnPage = parsedPage.venues.size,
                totalShowsOnDate = parsedPage.showsOnDate,
                matchedVenueGroups = matchedGroups,
                totalMatchedShows = totalMatched
            ),
            pollLogLines = logs,
            discoveredVenueUrls = discoveredUrls,
            engineUsed = bmsFetch.engine
        )
    }

    /**
     * Smart Routing:
     * 1) Always attempt fast OkHttp first (reusing synced cf_clearance cookies).
     * 2) The instant OkHttp returns CHALLENGE or BLOCKED (403/429), seamlessly switch to
     *    StealthWebViewFetcher to solve Cloudflare passively and sync fresh cookies back into OkHttp.
     */
    private suspend fun fetchWithSmartRouting(
        url: String,
        sourceType: TargetSourceType,
        logs: MutableList<String>?
    ): FetchResult {
        val fastFetch = httpClient.fetchHtml(url, sourceType)
        if (!fastFetch.verdict.isChallengeOrBlocked || webViewFetcher == null) {
            return fastFetch
        }

        logs?.add(
            formatPollLine(
                clock = currentPollClock(),
                fetch = fastFetch,
                note = "${fastFetch.verdict.shortLabel} \u2014 escalating to Stealth WebView fallback"
            )
        )
        return webViewFetcher.fetchHydratedState(url, sourceType)
    }

    private suspend fun fetchVenuePageDetails(
        resolvedVenueUrl: String,
        movieName: String,
        targetDateCode: String
    ): Map<String, EnrichedShowDetails> {
        val venueFetch = fetchWithSmartRouting(
            url = resolvedVenueUrl,
            sourceType = TargetSourceType.BMS,
            logs = null
        )
        if (venueFetch.verdict !is FetchVerdict.Ok) return emptyMap()
        return runCatching {
            val rawVenueJson = venueFetch.extractedJsonState
            if (!rawVenueJson.isNullOrBlank()) {
                BmsParser.parseVenuePageDetailsFromJson(
                    rawJson = rawVenueJson,
                    movieName = movieName,
                    targetDateCode = targetDateCode
                )
            } else {
                BmsParser.parseVenuePageDetails(
                    html = venueFetch.bodyText,
                    movieName = movieName,
                    targetDateCode = targetDateCode
                )
            }
        }.getOrElse { emptyMap() }
    }

    private suspend fun runDistrictPoll(
        url: String,
        enginePrefix: String,
        selectedVenues: List<TheatreVenue>,
        formatFilters: Set<String>,
        targetDateCode: String,
        prefixLogs: List<String>
    ): SinglePollOutcome {
        val logs = prefixLogs.toMutableList()
        val fetch = fetchWithSmartRouting(url, TargetSourceType.DISTRICT, logs)
        val pollTime = currentPollClock()
        val engineLabel = "$enginePrefix [${fetch.engine.shortTag}]"

        if (fetch.verdict !is FetchVerdict.Ok) {
            logs.add(formatPollLine(pollTime, fetch, "${fetch.verdict.shortLabel} ($engineLabel)"))
            return SinglePollOutcome(
                snapshot = LivePollSnapshot(
                    polledAtLabel = pollTime,
                    engineLabel = engineLabel,
                    httpCode = fetch.httpCode,
                    verdict = fetch.verdict,
                    payloadFormatted = fetch.formattedSizeString(),
                    payloadCompact = fetch.compactSizeString(),
                    latencyMs = fetch.latencyMs,
                    targetDateCode = targetDateCode,
                    pageDate = targetDateCode,
                    dateOpen = false,
                    stripDates = emptyList(),
                    totalVenuesOnPage = 0,
                    totalShowsOnDate = 0,
                    matchedVenueGroups = emptyList(),
                    totalMatchedShows = 0,
                    errorMessage = "District fetch returned ${fetch.verdict.shortLabel} (HTTP ${fetch.httpCode ?: "-"})."
                ),
                pollLogLines = logs,
                engineUsed = fetch.engine
            )
        }

        val parsed = if (!fetch.extractedJsonState.isNullOrBlank()) {
            DistrictParser.parseShowtimesFromJson(fetch.extractedJsonState, url)
        } else {
            DistrictParser.parseShowtimes(fetch.bodyText, url)
        }
        val matchedGroups = mutableListOf<MatchedVenueGroup>()

        for (targetVenue in selectedVenues) {
            val matchedDistrictVenue = parsed.venues.firstOrNull { dv ->
                ScreenMatcher.venueMatches(
                    targetBmsCode = targetVenue.bmsCode,
                    targetDistrictCode = targetVenue.districtCode,
                    targetVenueNames = listOf(targetVenue.name, "${targetVenue.name} ${targetVenue.area}"),
                    parsedCode = dv.cinemaCode,
                    parsedName = dv.cinemaName
                )
            } ?: continue

            val matchedItems = matchedDistrictVenue.shows.mapIndexedNotNull { idx, sh ->
                val isMatch = ScreenMatcher.screenMatches(
                    globalFilters = formatFilters,
                    customPerVenueKeywords = targetVenue.customScreenKeywords,
                    screenAttr = sh.formatLabel,
                    sectionTitle = sh.formatLabel,
                    enrichedScreenName = sh.screenLabel
                )
                if (!isMatch) return@mapIndexedNotNull null

                val combinedScreen = listOf(sh.screenLabel, sh.formatLabel)
                    .filter { it.isNotBlank() }
                    .joinToString(" \u00B7 ")
                    .ifBlank { "DISTRICT" }
                    .uppercase(Locale.US)

                MatchedShowItem(
                    id = "dist_${targetVenue.id}_${idx}_${sh.time}",
                    sessionId = "dist_${idx}_${sh.time}",
                    time = sh.time,
                    timeCode = sh.time,
                    availStatus = sh.availStatus,
                    statusDot = BmsParser.availStatusDot(sh.availStatus),
                    statusText = BmsParser.availStatusText(sh.availStatus),
                    screenAndFormatLabel = combinedScreen,
                    sectionTitle = sh.formatLabel,
                    priceRange = sh.priceRange,
                    categoryPricingSummary = sh.priceRange,
                    seatMapUrl = sh.bookingUrl,
                    isSoldOut = sh.availStatus == "0",
                    isEnriched = sh.priceRange.isNotBlank() || sh.screenLabel.isNotBlank()
                )
            }

            if (matchedItems.isNotEmpty() || matchedDistrictVenue.shows.isNotEmpty()) {
                matchedGroups.add(
                    MatchedVenueGroup(
                        venueId = targetVenue.id,
                        venueName = targetVenue.name,
                        venueArea = targetVenue.area,
                        bmsCode = targetVenue.bmsCode,
                        districtCode = targetVenue.districtCode.ifBlank { matchedDistrictVenue.cinemaCode },
                        venueUrl = matchedDistrictVenue.bookingUrl,
                        totalShowsAtVenue = matchedDistrictVenue.shows.size,
                        matchedShows = matchedItems,
                        enrichedFromVenuePage = false
                    )
                )
            }
        }

        val totalMatched = matchedGroups.sumOf { it.matchedShows.size }
        logs.add(
            formatPollLine(
                pollTime,
                fetch,
                "OK ($engineLabel) \u2014 ${parsed.venues.size} venues, $totalMatched matched shows"
            )
        )

        return SinglePollOutcome(
            snapshot = LivePollSnapshot(
                polledAtLabel = pollTime,
                engineLabel = engineLabel,
                httpCode = fetch.httpCode,
                verdict = fetch.verdict,
                payloadFormatted = fetch.formattedSizeString(),
                payloadCompact = fetch.compactSizeString(),
                latencyMs = fetch.latencyMs,
                targetDateCode = targetDateCode,
                pageDate = targetDateCode,
                dateOpen = parsed.totalShows > 0,
                stripDates = listOf(targetDateCode),
                totalVenuesOnPage = parsed.venues.size,
                totalShowsOnDate = parsed.totalShows,
                matchedVenueGroups = matchedGroups,
                totalMatchedShows = totalMatched,
                errorMessage = if (parsed.totalShows == 0) {
                    "Parsed ${parsed.extractedChunks} Next.js payload(s) from District but found 0 active showtimes for this page."
                } else {
                    null
                }
            ),
            pollLogLines = logs,
            engineUsed = fetch.engine
        )
    }

    suspend fun syncLiveChennaiDirectory(
        currentPrimaryUrl: String,
        existingVenues: List<TheatreVenue>
    ): DirectorySyncOutcome = withContext(Dispatchers.IO) {
        val discoveredByCode = LinkedHashMap<String, DiscoveredChennaiVenue>()
        val logs = mutableListOf<String>()
        var lastError: String? = null

        val urlsToTry = buildList {
            if (currentPrimaryUrl.lowercase(Locale.US).contains("bookmyshow.com") &&
                currentPrimaryUrl.lowercase(Locale.US).contains("chen")
            ) {
                add(currentPrimaryUrl.trim())
            }
            add(BMS_CHENNAI_CINEMAS_URL)
        }.distinct()

        for (url in urlsToTry) {
            val fetch = fetchWithSmartRouting(url, TargetSourceType.DIRECTORY, logs)
            val clock = currentPollClock()
            if (fetch.verdict is FetchVerdict.Ok) {
                val parsed = runCatching {
                    if (!fetch.extractedJsonState.isNullOrBlank()) {
                        BmsParser.parseChennaiDirectoryFromJson(fetch.extractedJsonState)
                    } else {
                        BmsParser.parseChennaiDirectory(fetch.bodyText)
                    }
                }.getOrElse { emptyList() }
                parsed.forEach { discovered ->
                    discoveredByCode.putIfAbsent(discovered.venueCode.uppercase(Locale.US), discovered)
                }
                logs.add(
                    formatPollLine(
                        clock,
                        fetch,
                        "SYNC OK \u2014 ${parsed.size} venues parsed from ${url.substringAfter("://").substringBefore('?')}"
                    )
                )
            } else {
                lastError = "${fetch.verdict.shortLabel} (HTTP ${fetch.httpCode ?: "-"})"
                logs.add(
                    formatPollLine(
                        clock,
                        fetch,
                        "SYNC ${fetch.verdict.shortLabel} \u2014 ${url.substringAfter("://").substringBefore('?')}"
                    )
                )
            }
        }

        if (discoveredByCode.isEmpty()) {
            return@withContext DirectorySyncOutcome(
                mergedVenues = existingVenues,
                newlyAddedCount = 0,
                totalSyncedFromNetwork = 0,
                pollLogLines = logs,
                errorNote = lastError ?: "No venues found in SSR payload"
            )
        }

        // Preserve user's isFavorite, isSelected, tags, districtCode, and customScreenKeywords
        val existingByCode = existingVenues.associateBy { it.bmsCode.uppercase(Locale.US) }
        val updatedExisting = existingVenues.map { existing ->
            val discovered = discoveredByCode[existing.bmsCode.uppercase(Locale.US)]
            if (discovered != null && existing.customUrl.isBlank() && !discovered.venueUrl.isNullOrBlank()) {
                existing.copy(customUrl = discovered.venueUrl)
            } else {
                existing
            }
        }

        val addedVenues = mutableListOf<TheatreVenue>()
        for ((code, discovered) in discoveredByCode) {
            if (code in existingByCode) continue
            addedVenues.add(
                TheatreVenue(
                    id = "bms_sync_${code.lowercase(Locale.US)}",
                    name = discovered.venueName,
                    area = discovered.area.ifBlank { "Chennai" },
                    bmsCode = code,
                    districtCode = "",
                    tags = listOf("BMS LIVE"),
                    customUrl = discovered.venueUrl.orEmpty(),
                    customScreenKeywords = "",
                    isFavorite = false,
                    isSelected = false,
                    isCustom = false
                )
            )
        }

        DirectorySyncOutcome(
            mergedVenues = updatedExisting + addedVenues,
            newlyAddedCount = addedVenues.size,
            totalSyncedFromNetwork = discoveredByCode.size,
            pollLogLines = logs
        )
    }

    companion object {
        const val BMS_CHENNAI_CINEMAS_URL = "https://in.bookmyshow.com/chennai/cinemas"
        const val PRICE_CACHE_TTL_MS = 5L * 60L * 1000L
        private const val MAX_PARALLEL_VENUE_FETCHES = 4

        fun currentPollClock(): String =
            SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())

        fun formatPollLine(clock: String, fetch: FetchResult, note: String): String {
            val codeText = fetch.httpCode?.toString() ?: "ERR"
            val sizeText = if (fetch.httpCode == null) "-" else fetch.compactSizeString()
            return "$clock | $codeText [${fetch.engine.shortTag}] | $sizeText | $note"
        }
    }
}
