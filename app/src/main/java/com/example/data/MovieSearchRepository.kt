package com.example.data

import androidx.compose.runtime.Immutable
import com.example.network.FetchEngine
import com.example.network.FetchResult
import com.example.network.FetchVerdict
import com.example.network.RadarHttpClient
import com.example.network.StealthWebViewFetcher
import com.example.network.TargetSourceType
import com.example.parser.BmsParser
import com.example.parser.ScreenMatcher
import com.example.util.BmsUrlResolver
import com.example.util.MovieUrlParser
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class MovieSearchHit(
    val title: String,
    val eventCode: String,
    val movieSlug: String,
    val citySlug: String = "chennai",
    val metadata: String = "",
    val rawUrl: String = "",
    val sourceTier: String = "LIVE"
)

@Immutable
sealed interface MovieSearchOutcome {
    @Immutable
    data class Success(
        val hits: List<MovieSearchHit>,
        val latencyMs: Long,
        val tierSummary: String = "CATALOG",
        val catalogSize: Int = 0
    ) : MovieSearchOutcome

    @Immutable
    data class BlockedOrFailed(
        val verdict: FetchVerdict,
        val message: String,
        val catalogSize: Int = 0
    ) : MovieSearchOutcome
}

data class CatalogWarmupResult(
    val totalCachedMovies: Int,
    val nowShowingCount: Int,
    val upcomingCount: Int,
    val engineUsed: FetchEngine,
    val latencyMs: Long
)

/**
 * 3-Tier Live Movie Search Engine on Dispatchers.IO:
 *
 * - Tier 1: BMS Live Explore Catalog (Now Showing + Coming Soon for Chennai), fetched via
 *   OkHttp with automatic StealthWebViewFetcher fallback, parsed from window.__INITIAL_STATE__,
 *   and cached in memory for 0ms local fuzzy autocomplete.
 * - Tier 2: Direct BMS Search JSON fallback (WITHOUT HTML __INITIAL_STATE__ validation) +
 *   StealthWebViewFetcher rendered link scraping matching /movies/chennai/{slug}/(ET\d{6,10}).
 * - Tier 3: Infallible fallback via BMS App Share-Sheet (bmshw.co) or direct Movie + ET Code lock.
 */
class MovieSearchRepository(
    private val httpClient: RadarHttpClient = RadarHttpClient(),
    private val webViewFetcher: StealthWebViewFetcher? = null,
    private val cacheFile: File? = null
) {

    private val etCodeRegex = Regex("""(ET\d{6,10})""", RegexOption.IGNORE_CASE)
    private val moviePathRegex = Regex(
        """/movies/([a-z0-9-]+)/([a-z0-9-]+)/(ET\d{6,10})""",
        RegexOption.IGNORE_CASE
    )

    private val catalogMutex = Mutex()
    @Volatile
    private var cachedCatalog: List<MovieSearchHit> = emptyList()
    @Volatile
    private var lastCatalogRefreshMs: Long = 0L

    fun getCachedCatalogCount(): Int = cachedCatalog.size

    /**
     * Hydrates the Chennai Explore movie catalog from lightweight local disk cache on Dispatchers.IO
     * for instant 0ms cold-start autocomplete before any network traffic occurs.
     */
    suspend fun loadCachedCatalogFromDisk(): Int = withContext(Dispatchers.IO) {
        if (cachedCatalog.isNotEmpty()) return@withContext cachedCatalog.size
        val file = cacheFile ?: return@withContext 0
        if (!file.exists() || !file.isFile) return@withContext 0

        catalogMutex.withLock {
            if (cachedCatalog.isNotEmpty()) return@withLock cachedCatalog.size
            val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: return@withLock 0
            val (savedAtMs, hits) = deserializeCatalogSnapshot(raw)
            if (hits.isNotEmpty()) {
                cachedCatalog = hits
                val ageMs = System.currentTimeMillis() - savedAtMs
                lastCatalogRefreshMs = if (savedAtMs > 0L && ageMs in 0L until CATALOG_TTL_MS) {
                    savedAtMs
                } else {
                    0L
                }
            }
            cachedCatalog.size
        }
    }

    /**
     * 0ms synchronous fuzzy filter against the cached Tier 1 Chennai Explore catalog.
     */
    fun searchCachedCatalogInstant(query: String): List<MovieSearchHit> {
        val snapshot = cachedCatalog
        if (snapshot.isEmpty() || query.trim().length < 2) return emptyList()
        return filterHitsFuzzily(snapshot, query)
    }

    /**
     * Pre-warms or refreshes Tier 1 BMS Explore Catalog (Now Showing + Coming Soon).
     */
    suspend fun ensureExploreCatalogLoaded(forceRefresh: Boolean = false): CatalogWarmupResult =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            if (!forceRefresh && cachedCatalog.isNotEmpty() && (now - lastCatalogRefreshMs) < CATALOG_TTL_MS) {
                return@withContext CatalogWarmupResult(
                    totalCachedMovies = cachedCatalog.size,
                    nowShowingCount = cachedCatalog.count { it.metadata.contains("NOW SHOWING", ignoreCase = true) },
                    upcomingCount = cachedCatalog.count { it.metadata.contains("COMING SOON", ignoreCase = true) },
                    engineUsed = FetchEngine.OKHTTP,
                    latencyMs = 0L
                )
            }

            catalogMutex.withLock {
                val recheckNow = System.currentTimeMillis()
                if (!forceRefresh && cachedCatalog.isNotEmpty() && (recheckNow - lastCatalogRefreshMs) < CATALOG_TTL_MS) {
                    return@withLock CatalogWarmupResult(
                        totalCachedMovies = cachedCatalog.size,
                        nowShowingCount = cachedCatalog.count { it.metadata.contains("NOW SHOWING", ignoreCase = true) },
                        upcomingCount = cachedCatalog.count { it.metadata.contains("COMING SOON", ignoreCase = true) },
                        engineUsed = FetchEngine.OKHTTP,
                        latencyMs = 0L
                    )
                }

                val startNs = System.nanoTime()
                val mergedByCode = LinkedHashMap<String, MovieSearchHit>()
                var nowShowingCount = 0
                var upcomingCount = 0
                var usedWebView = false

                // 1A. Now Showing in Chennai
                val nowFetch = fetchWithStealthFallback(BMS_EXPLORE_NOW_SHOWING_URL, TargetSourceType.BMS)
                if (nowFetch.engine == FetchEngine.WEBVIEW) usedWebView = true
                if (nowFetch.verdict is FetchVerdict.Ok) {
                    val parsed = parseExploreCatalogPayload(
                        rawPayload = nowFetch.extractedJsonState ?: nowFetch.bodyText,
                        categoryBadge = "NOW SHOWING"
                    )
                    nowShowingCount = parsed.size
                    parsed.forEach { mergedByCode.putIfAbsent(it.eventCode, it) }
                }

                // 1B. Upcoming / Coming Soon in Chennai
                val upcomingFetch = fetchWithStealthFallback(BMS_EXPLORE_UPCOMING_URL, TargetSourceType.BMS)
                if (upcomingFetch.engine == FetchEngine.WEBVIEW) usedWebView = true
                if (upcomingFetch.verdict is FetchVerdict.Ok) {
                    val parsed = parseExploreCatalogPayload(
                        rawPayload = upcomingFetch.extractedJsonState ?: upcomingFetch.bodyText,
                        categoryBadge = "COMING SOON"
                    )
                    upcomingCount = parsed.size
                    parsed.forEach { mergedByCode.putIfAbsent(it.eventCode, it) }
                }

                if (mergedByCode.isNotEmpty()) {
                    val freshHits = mergedByCode.values.toList()
                    val savedAt = System.currentTimeMillis()
                    cachedCatalog = freshHits
                    lastCatalogRefreshMs = savedAt
                    persistCatalogToDisk(freshHits, savedAt)
                }

                CatalogWarmupResult(
                    totalCachedMovies = cachedCatalog.size,
                    nowShowingCount = nowShowingCount,
                    upcomingCount = upcomingCount,
                    engineUsed = if (usedWebView) FetchEngine.WEBVIEW else FetchEngine.OKHTTP,
                    latencyMs = (System.nanoTime() - startNs) / 1_000_000L
                )
            }
        }

    /**
     * Full 3-tier movie search pipeline:
     * 1) Instant fuzzy filter against cached Tier 1 Explore catalog (refreshing if empty).
     * 2) If not found in Tier 1 (e.g. newly listed/unreleased film like "EETHA"), query Tier 2
     *    direct BMS JSON search (without HTML __INITIAL_STATE__ check) + StealthWebView link scraper.
     * 3) Otherwise signal clean Tier 3 fallback (Share from BMS app or direct Movie + ET Code).
     */
    suspend fun searchMovies(query: String): MovieSearchOutcome = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.length < 2) {
            return@withContext MovieSearchOutcome.Success(
                hits = emptyList(),
                latencyMs = 0L,
                tierSummary = "IDLE",
                catalogSize = cachedCatalog.size
            )
        }

        val startNs = System.nanoTime()

        // Tier 1: Warm catalog if empty, then fuzzy-match locally
        if (cachedCatalog.isEmpty()) {
            ensureExploreCatalogLoaded(forceRefresh = false)
        }
        val tier1Hits = filterHitsFuzzily(cachedCatalog, cleanQuery)
        if (tier1Hits.isNotEmpty() && (tier1Hits.size >= 2 || cleanQuery.length < 3)) {
            return@withContext MovieSearchOutcome.Success(
                hits = tier1Hits.take(12),
                latencyMs = (System.nanoTime() - startNs) / 1_000_000L,
                tierSummary = "TIER 1 CATALOG (${cachedCatalog.size})",
                catalogSize = cachedCatalog.size
            )
        }

        // Tier 2A: Direct BMS JSON Search (never runs HTML __INITIAL_STATE__ validation)
        val merged = LinkedHashMap<String, MovieSearchHit>()
        tier1Hits.forEach { merged[it.eventCode] = it }

        val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
        val jsonEndpoints = listOf(
            "https://in.bookmyshow.com/serv/getData?cmd=QUICKSEARCH&q=$encoded",
            "https://in.bookmyshow.com/api/explore/v1/discover/search?q=$encoded&region=CHEN"
        )
        var lastErrorVerdict: FetchVerdict? = null

        for (endpoint in jsonEndpoints) {
            val res = httpClient.fetchHtml(endpoint, TargetSourceType.JSON_API)
            if (res.verdict is FetchVerdict.Ok) {
                val parsed = parseQuickSearchPayload(res.bodyText)
                parsed.forEach { hit ->
                    merged.putIfAbsent(hit.eventCode, hit.copy(sourceTier = "TIER 2 JSON"))
                }
                if (merged.size >= 4) break
            } else {
                lastErrorVerdict = res.verdict
            }
        }

        // Tier 2B: Stealth WebView search link scraping if JSON search returned nothing new
        if (merged.isEmpty() && webViewFetcher != null && cleanQuery.length >= 3) {
            val webSearchUrl = "https://in.bookmyshow.com/explore/movies-chennai?q=$encoded"
            val wvFetch = webViewFetcher.fetchRenderedHtml(webSearchUrl)
            if (wvFetch.verdict is FetchVerdict.Ok) {
                val fromState = parseExploreCatalogPayload(wvFetch.bodyText, "WEB SEARCH")
                val fromLinks = extractMovieLinksFromHtml(wvFetch.bodyText, "WEB SEARCH")
                val combined = (fromState + fromLinks).distinctBy { it.eventCode }
                val filtered = filterHitsFuzzily(combined, cleanQuery)
                filtered.forEach { merged.putIfAbsent(it.eventCode, it) }
            } else {
                lastErrorVerdict = wvFetch.verdict
            }
        }

        val latencyMs = (System.nanoTime() - startNs) / 1_000_000L
        if (merged.isNotEmpty()) {
            val ranked = filterHitsFuzzily(merged.values.toList(), cleanQuery)
                .ifEmpty { merged.values.toList() }
                .take(12)
            return@withContext MovieSearchOutcome.Success(
                hits = ranked,
                latencyMs = latencyMs,
                tierSummary = if (tier1Hits.isNotEmpty()) "TIER 1+2 LIVE" else "TIER 2 SEARCH",
                catalogSize = cachedCatalog.size
            )
        }

        if (lastErrorVerdict != null && lastErrorVerdict.isChallengeOrBlocked) {
            return@withContext MovieSearchOutcome.BlockedOrFailed(
                verdict = lastErrorVerdict,
                message = "BookMyShow search is gated (${lastErrorVerdict.shortLabel}). Share from the BMS app (bmshw.co) or tap ET CODE to lock directly.",
                catalogSize = cachedCatalog.size
            )
        }

        MovieSearchOutcome.Success(
            hits = emptyList(),
            latencyMs = latencyMs,
            tierSummary = "NO MATCH",
            catalogSize = cachedCatalog.size
        )
    }

    /**
     * Parses movies from a BMS Explore page (Now Showing / Coming Soon), supporting both:
     * 1) Full HTML containing window.__INITIAL_STATE__ = {...}
     * 2) Raw unescaped JSON state string directly from StealthWebViewFetcher
     * 3) Fallback regex scan for /movies/{city}/{slug}/(ET\d{6,10}) links
     */
    fun parseExploreCatalogPayload(
        rawPayload: String,
        categoryBadge: String = "NOW SHOWING"
    ): List<MovieSearchHit> {
        val trimmed = rawPayload.trim()
        if (trimmed.isEmpty()) return emptyList()

        val hitsByCode = LinkedHashMap<String, MovieSearchHit>()

        val stateObj: JSONObject? = when {
            trimmed.startsWith("{") -> runCatching { JSONObject(trimmed) }.getOrNull()
            trimmed.contains(RadarHttpClient.BMS_STATE_MARKER) ->
                runCatching { BmsParser.extractInitialState(trimmed) }.getOrNull()
            else -> null
        }

        if (stateObj != null) {
            for (obj in BmsParser.walkObjects(stateObj)) {
                val candidate = extractExploreMovieHit(obj, categoryBadge) ?: continue
                val existing = hitsByCode[candidate.eventCode]
                if (existing == null || (existing.metadata == categoryBadge && candidate.metadata.length > existing.metadata.length)) {
                    hitsByCode[candidate.eventCode] = candidate
                }
            }
        }

        // Regex backup over raw payload to catch any movie card paths regardless of JSON nesting
        for (hit in extractMovieLinksFromHtml(trimmed, categoryBadge)) {
            hitsByCode.putIfAbsent(hit.eventCode, hit)
        }

        return hitsByCode.values.toList()
    }

    /**
     * Extracts movies matching /movies/{city}/{slug}/(ET\d{6,10}) directly from HTML or JSON text.
     */
    fun extractMovieLinksFromHtml(
        htmlOrText: String,
        categoryBadge: String = "WEB SEARCH"
    ): List<MovieSearchHit> {
        if (htmlOrText.isBlank()) return emptyList()
        val unescaped = htmlOrText.replace("\\/", "/")
        val byCode = LinkedHashMap<String, MovieSearchHit>()

        for (match in moviePathRegex.findAll(unescaped)) {
            val city = match.groupValues[1].lowercase(Locale.US).ifBlank { "chennai" }
            val slug = BmsUrlResolver.buildSlug(match.groupValues[2])
            val code = match.groupValues[3].uppercase(Locale.US)
            if (slug.isBlank() || slug == "buytickets" || slug == "seat-layout") continue
            val title = MovieUrlParser.formatSlugToTitle(slug)
            val fullUrl = "https://in.bookmyshow.com/movies/$city/$slug/$code"
            byCode.putIfAbsent(
                code,
                MovieSearchHit(
                    title = title,
                    eventCode = code,
                    movieSlug = slug,
                    citySlug = if (city == "movies") "chennai" else city,
                    metadata = categoryBadge,
                    rawUrl = fullUrl,
                    sourceTier = categoryBadge
                )
            )
        }
        return byCode.values.toList()
    }

    /**
     * Parses BMS QUICKSEARCH / discover JSON responses (kept backward-compatible with Stage 2.5 tests).
     */
    fun parseQuickSearchPayload(jsonBody: String): List<MovieSearchHit> {
        val trimmed = jsonBody.trim()
        if (trimmed.isEmpty()) return emptyList()

        // Handle optional JSONP wrapper e.g. callback({...})
        val jsonSlice = if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            val startObj = trimmed.indexOf('{')
            val startArr = trimmed.indexOf('[')
            val start = listOf(startObj, startArr).filter { it >= 0 }.minOrNull() ?: return emptyList()
            val end = maxOf(trimmed.lastIndexOf('}'), trimmed.lastIndexOf(']'))
            if (end <= start) return emptyList()
            trimmed.substring(start, end + 1)
        } else {
            trimmed
        }

        val root: Any = runCatching {
            if (jsonSlice.startsWith("[")) JSONArray(jsonSlice) else JSONObject(jsonSlice)
        }.getOrNull() ?: return emptyList()

        val hitsByCode = LinkedHashMap<String, MovieSearchHit>()

        for (obj in BmsParser.walkObjects(root)) {
            val candidate = extractMovieHit(obj) ?: continue
            hitsByCode.putIfAbsent(candidate.eventCode.uppercase(Locale.US), candidate)
            if (hitsByCode.size >= 15) break
        }

        return hitsByCode.values.toList()
    }

    /**
     * Fuzzy local matcher supporting exact prefix, substring, token match, and subsequence matching.
     */
    fun filterHitsFuzzily(hits: List<MovieSearchHit>, rawQuery: String): List<MovieSearchHit> {
        val normQuery = ScreenMatcher.norm(rawQuery)
        if (normQuery.isBlank()) return emptyList()
        val queryTokens = normQuery.split(' ').filter { it.isNotBlank() }
        val compactQuery = normQuery.replace(" ", "")

        return hits.mapNotNull { hit ->
            val normTitle = ScreenMatcher.norm(hit.title)
            val normSlug = ScreenMatcher.norm(hit.movieSlug.replace('-', ' '))
            val normCode = hit.eventCode.lowercase(Locale.US)
            val compactTitle = normTitle.replace(" ", "")

            val score = when {
                normCode == rawQuery.trim().lowercase(Locale.US) -> 100
                normTitle == normQuery -> 98
                normTitle.startsWith(normQuery) -> 92
                normTitle.contains(normQuery) || normSlug.contains(normQuery) -> 85
                queryTokens.isNotEmpty() && queryTokens.all { tok ->
                    normTitle.contains(tok) || normSlug.contains(tok)
                } -> 78
                compactQuery.length >= 3 && isSubsequence(compactQuery, compactTitle) -> 60
                else -> 0
            }
            if (score > 0) score to hit else null
        }
            .sortedWith(compareByDescending<Pair<Int, MovieSearchHit>> { it.first }.thenBy { it.second.title.length })
            .map { it.second }
    }

    private suspend fun fetchWithStealthFallback(
        url: String,
        sourceType: TargetSourceType
    ): FetchResult {
        val primary = httpClient.fetchHtml(url, sourceType)
        if (primary.verdict is FetchVerdict.Ok) return primary
        if (webViewFetcher != null && (primary.verdict.isChallengeOrBlocked || primary.verdict is FetchVerdict.NoData)) {
            val fallback = webViewFetcher.fetchHydratedState(url, sourceType)
            if (fallback.verdict is FetchVerdict.Ok) return fallback
        }
        return primary
    }

    private fun extractExploreMovieHit(obj: JSONObject, categoryBadge: String): MovieSearchHit? {
        val rawUrl = listOf(
            obj.optString("ctaUrl"),
            obj.optString("redirectionUrl"),
            obj.optString("url"),
            obj.optString("URL"),
            obj.optJSONObject("analytics")?.optString("eventUrl").orEmpty()
        ).firstOrNull { it.isNotBlank() }?.trim().orEmpty()

        val rawCode = listOf(
            obj.optString("eventCode"),
            obj.optString("EventCode"),
            obj.optString("CODE"),
            obj.optString("code"),
            obj.optString("id"),
            obj.optString("ID"),
            obj.optJSONObject("analytics")?.optString("eventCode").orEmpty()
        ).firstOrNull { etCodeRegex.containsMatchIn(it) }?.trim().orEmpty()

        val code = etCodeRegex.find(rawCode)?.groupValues?.getOrNull(1)?.uppercase(Locale.US)
            ?: etCodeRegex.find(rawUrl)?.groupValues?.getOrNull(1)?.uppercase(Locale.US)
            ?: return null

        val pathMatch = moviePathRegex.find(rawUrl.replace("\\/", "/"))
        val resolvedUrl = if (rawUrl.isNotBlank()) BmsParser.resolveBmsUrl(rawUrl) else ""

        val titleFromFields = listOf(
            obj.optString("EventTitle"),
            obj.optString("TITLE"),
            obj.optString("STITLE"),
            obj.optString("title"),
            obj.optString("name"),
            obj.optJSONObject("analytics")?.optString("eventName").orEmpty(),
            obj.optJSONObject("analytics")?.optString("title").orEmpty(),
            extractNestedText(obj.opt("text")),
            obj.optJSONObject("image")?.optString("alt").orEmpty()
        ).firstOrNull { it.isNotBlank() && !it.startsWith("ET", ignoreCase = true) }?.trim().orEmpty()

        val slugFromPath = pathMatch?.groupValues?.getOrNull(2)
            ?.takeIf { it.isNotBlank() && it != "buytickets" }
            ?.let { BmsUrlResolver.buildSlug(it) }
            .orEmpty()

        val slugFromResolver = if (slugFromPath.isBlank() && resolvedUrl.isNotBlank()) {
            BmsUrlResolver.parseAndSynthesize(resolvedUrl, "").movieSlug
        } else {
            ""
        }

        val finalSlug = slugFromPath
            .ifBlank { slugFromResolver }
            .ifBlank { BmsUrlResolver.buildSlug(titleFromFields) }
        if (finalSlug.isBlank()) return null

        val finalTitle = titleFromFields.ifBlank { MovieUrlParser.formatSlugToTitle(finalSlug) }
        val city = pathMatch?.groupValues?.getOrNull(1)?.lowercase(Locale.US)?.ifBlank { "chennai" } ?: "chennai"

        val lang = obj.optString("language")
            .ifBlank { obj.optString("LANG") }
            .ifBlank { obj.optString("subtitle") }
            .trim()
        val release = obj.optString("releaseDate")
            .ifBlank { obj.optString("RDATE") }
            .trim()
        val meta = listOf(categoryBadge, lang, release)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" \u00B7 ")

        return MovieSearchHit(
            title = finalTitle,
            eventCode = code,
            movieSlug = finalSlug,
            citySlug = if (city == "movies") "chennai" else city,
            metadata = meta,
            rawUrl = resolvedUrl.ifBlank { "https://in.bookmyshow.com/movies/$city/$finalSlug/$code" },
            sourceTier = "TIER 1 CATALOG"
        )
    }

    private fun extractNestedText(node: Any?): String {
        return when (node) {
            is String -> node.trim()
            is JSONObject -> node.optString("text").ifBlank {
                extractNestedText(node.opt("components"))
            }.trim()
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val found = extractNestedText(node.opt(i))
                    if (found.isNotBlank()) return found
                }
                ""
            }
            else -> ""
        }
    }

    private fun extractMovieHit(obj: JSONObject): MovieSearchHit? {
        val rawTitle = obj.optString("TITLE")
            .ifBlank { obj.optString("STITLE") }
            .ifBlank { obj.optString("title") }
            .ifBlank { obj.optString("name") }
            .ifBlank { obj.optString("EventTitle") }
            .trim()
        if (rawTitle.isBlank()) return null

        val rawUrl = obj.optString("URL")
            .ifBlank { obj.optString("url") }
            .ifBlank { obj.optString("redirectionUrl") }
            .ifBlank { obj.optString("ctaUrl") }
            .trim()

        val rawCode = obj.optString("CODE")
            .ifBlank { obj.optString("ID") }
            .ifBlank { obj.optString("eventCode") }
            .ifBlank { obj.optString("EventCode") }
            .ifBlank { obj.optString("id") }
            .trim()

        val matchedEventCode = etCodeRegex.find(rawCode)?.groupValues?.getOrNull(1)?.uppercase(Locale.US)
            ?: etCodeRegex.find(rawUrl)?.groupValues?.getOrNull(1)?.uppercase(Locale.US)
            ?: return null

        val typeField = listOf(
            obj.optString("TYPE"),
            obj.optString("CAT"),
            obj.optString("GROUP"),
            obj.optString("category"),
            obj.optString("type"),
            obj.optString("EventGroup")
        ).firstOrNull { it.isNotBlank() }.orEmpty().uppercase(Locale.US)

        val isMovieItem = matchedEventCode.startsWith("ET") &&
            (typeField.isBlank() ||
                typeField == "MT" ||
                typeField.contains("MOVIE") ||
                typeField == "EVENT" ||
                typeField == "COMING_SOON")
        if (!isMovieItem) return null

        val slugFromField = obj.optString("SLUG")
            .ifBlank { obj.optString("slug") }
            .ifBlank { obj.optString("MovieSlug") }
            .trim()

        val resolvedUrl = if (rawUrl.isNotBlank()) BmsParser.resolveBmsUrl(rawUrl) else ""

        val slugFromUrl = if (resolvedUrl.isNotBlank()) {
            BmsUrlResolver.parseAndSynthesize(resolvedUrl, "").movieSlug
        } else {
            ""
        }

        val finalSlug = slugFromField
            .takeIf { it.isNotBlank() }
            ?.let { BmsUrlResolver.buildSlug(it) }
            ?: slugFromUrl.ifBlank { BmsUrlResolver.buildSlug(rawTitle) }

        val lang = obj.optString("LANG")
            .ifBlank { obj.optString("LANGUAGE") }
            .ifBlank { obj.optString("language") }
            .trim()
        val format = obj.optString("FORMAT")
            .ifBlank { obj.optString("DIMENSION") }
            .ifBlank { obj.optString("dimension") }
            .trim()
        val release = obj.optString("RDATE")
            .ifBlank { obj.optString("RELEASE_DATE") }
            .ifBlank { obj.optString("releaseDate") }
            .ifBlank { obj.optString("YEAR") }
            .ifBlank { obj.optString("SUBTITLE") }
            .trim()

        val meta = listOf(lang, format, release)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" \u00B7 ")

        return MovieSearchHit(
            title = rawTitle,
            eventCode = matchedEventCode,
            movieSlug = finalSlug,
            citySlug = "chennai",
            metadata = meta,
            rawUrl = resolvedUrl,
            sourceTier = "TIER 2 JSON"
        )
    }

    private fun isSubsequence(needle: String, haystack: String): Boolean {
        if (needle.isEmpty()) return true
        if (haystack.isEmpty() || needle.length > haystack.length) return false
        var ni = 0
        for (ch in haystack) {
            if (ch == needle[ni]) {
                ni++
                if (ni == needle.length) return true
            }
        }
        return false
    }

    private fun persistCatalogToDisk(hits: List<MovieSearchHit>, savedAtMs: Long) {
        val file = cacheFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val payload = serializeCatalogHits(hits, savedAtMs)
            val tmpFile = File(file.parentFile, "${file.name}.tmp")
            tmpFile.writeText(payload, Charsets.UTF_8)
            if (!tmpFile.renameTo(file)) {
                file.writeText(payload, Charsets.UTF_8)
                tmpFile.delete()
            }
        }
    }

    companion object {
        const val BMS_EXPLORE_NOW_SHOWING_URL = "https://in.bookmyshow.com/explore/movies-chennai"
        const val BMS_EXPLORE_UPCOMING_URL = "https://in.bookmyshow.com/explore/upcoming-movies-chennai"
        const val CATALOG_CACHE_FILENAME = "bms_explore_catalog_cache.json"
        private const val CATALOG_TTL_MS = 20L * 60L * 1000L

        fun serializeCatalogHits(
            hits: List<MovieSearchHit>,
            savedAtMs: Long = System.currentTimeMillis()
        ): String {
            val arr = JSONArray()
            for (hit in hits) {
                arr.put(
                    JSONObject().apply {
                        put("t", hit.title)
                        put("e", hit.eventCode)
                        put("s", hit.movieSlug)
                        put("c", hit.citySlug)
                        put("m", hit.metadata)
                        put("u", hit.rawUrl)
                        put("r", hit.sourceTier)
                    }
                )
            }
            return JSONObject().apply {
                put("savedAtMs", savedAtMs)
                put("hits", arr)
            }.toString()
        }

        fun deserializeCatalogHits(rawJson: String): List<MovieSearchHit> =
            deserializeCatalogSnapshot(rawJson).second

        fun deserializeCatalogSnapshot(rawJson: String): Pair<Long, List<MovieSearchHit>> {
            val trimmed = rawJson.trim()
            if (trimmed.isEmpty()) return 0L to emptyList()
            return runCatching {
                val savedAtMs: Long
                val arr: JSONArray
                if (trimmed.startsWith("[")) {
                    savedAtMs = 0L
                    arr = JSONArray(trimmed)
                } else {
                    val root = JSONObject(trimmed)
                    savedAtMs = root.optLong("savedAtMs", 0L)
                    arr = root.optJSONArray("hits") ?: JSONArray()
                }
                val parsed = ArrayList<MovieSearchHit>(arr.length())
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val title = obj.optString("t").trim()
                    val code = obj.optString("e").trim()
                    val slug = obj.optString("s").trim()
                    if (title.isBlank() || code.isBlank() || slug.isBlank()) continue
                    parsed.add(
                        MovieSearchHit(
                            title = title,
                            eventCode = code,
                            movieSlug = slug,
                            citySlug = obj.optString("c", "chennai").ifBlank { "chennai" },
                            metadata = obj.optString("m"),
                            rawUrl = obj.optString("u"),
                            sourceTier = obj.optString("r", "CACHED").ifBlank { "CACHED" }
                        )
                    )
                }
                savedAtMs to parsed
            }.getOrElse { 0L to emptyList() }
        }
    }
}
