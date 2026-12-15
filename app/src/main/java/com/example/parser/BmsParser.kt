package com.example.parser

import androidx.compose.runtime.Immutable
import com.example.network.RadarHttpClient
import java.util.Locale
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

class BmsParseException(message: String, cause: Throwable? = null) : Exception(message, cause)

@Immutable
data class BmsParsedShow(
    val time: String,
    val timeCode: String,
    val screenAttr: String,
    val sectionTitle: String,
    val dateCode: String,
    val sessionId: String,
    val availStatus: String,
    val eventCode: String
)

@Immutable
data class BmsParsedVenue(
    val venueCode: String,
    val venueName: String,
    val venueUrl: String?,
    val shows: List<BmsParsedShow>
)

@Immutable
data class BmsParsedPage(
    val dateOpen: Boolean,
    val pageDate: String,
    val stripDates: List<String>,
    val venues: List<BmsParsedVenue>,
    val showsOnDate: Int,
    val bookingsOpenCitywide: Boolean = true,
    val statusNote: String? = null
)

@Immutable
data class SeatCategoryPrice(
    val priceDesc: String,
    val curPrice: String,
    val availStatus: String
)

@Immutable
data class EnrichedShowDetails(
    val screenName: String,
    val attributes: String,
    val categories: List<SeatCategoryPrice>
) {
    fun formattedPriceRange(): String {
        val numericPrices = categories
            .mapNotNull { it.curPrice.trim().toDoubleOrNull() }
            .filter { it > 0.0 }
            .sorted()
        if (numericPrices.isEmpty()) return ""
        val minPrice = numericPrices.first().toInt()
        val maxPrice = numericPrices.last().toInt()
        return if (minPrice == maxPrice) "\u20B9$minPrice" else "\u20B9$minPrice - \u20B9$maxPrice"
    }

    fun formattedCategoryPricingSummary(): String {
        return categories
            .mapNotNull { cat ->
                val p = cat.curPrice.trim().toDoubleOrNull()?.toInt() ?: return@mapNotNull null
                if (p <= 0) return@mapNotNull null
                val label = cat.priceDesc.trim().ifBlank { "Tier" }
                "$label \u20B9$p"
            }
            .distinct()
            .take(3)
            .joinToString(" \u00B7 ")
    }
}

@Immutable
data class DiscoveredChennaiVenue(
    val venueCode: String,
    val venueName: String,
    val area: String,
    val venueUrl: String?
)

object BmsParser {

    private const val BMS_ORIGIN = "https://in.bookmyshow.com"
    const val BOOKINGS_NOT_OPEN_NOTE = "BOOKINGS NOT OPEN YET \u2014 WATCHING"

    /**
     * Brace/string-aware balanced JSON extractor equivalent to Python's JSONDecoder().raw_decode
     * after locating window.__INITIAL_STATE__. Zero regex backtracking.
     */
    fun extractInitialState(html: String): JSONObject {
        val markerIdx = html.indexOf(RadarHttpClient.BMS_STATE_MARKER)
        if (markerIdx < 0) {
            throw BmsParseException("no window.__INITIAL_STATE__ in page")
        }
        val eqIdx = html.indexOf('=', markerIdx + RadarHttpClient.BMS_STATE_MARKER.length)
        if (eqIdx < 0) {
            throw BmsParseException("malformed __INITIAL_STATE__ assignment")
        }
        var startIdx = eqIdx + 1
        while (startIdx < html.length && html[startIdx].isWhitespace()) {
            startIdx++
        }
        if (startIdx >= html.length || html[startIdx] != '{') {
            throw BmsParseException("expected JSON object after __INITIAL_STATE__ =")
        }

        val jsonSlice = scanBalancedJsonObject(html, startIdx)
            ?: throw BmsParseException("unterminated JSON object in __INITIAL_STATE__")

        return try {
            JSONObject(jsonSlice)
        } catch (e: JSONException) {
            throw BmsParseException("could not decode page JSON: ${e.message}", e)
        }
    }

    internal fun scanBalancedJsonObject(source: String, openBraceIndex: Int): String? {
        if (openBraceIndex < 0 || openBraceIndex >= source.length || source[openBraceIndex] != '{') {
            return null
        }
        var depth = 0
        var inString = false
        var escaped = false

        for (idx in openBraceIndex until source.length) {
            val ch = source[idx]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            return source.substring(openBraceIndex, idx + 1)
                        }
                    }
                }
            }
        }
        return null
    }

    /**
     * Iterative stack walker yielding every JSONObject inside [root], matching walk(obj) in bms_watch.py.
     */
    fun walkObjects(root: Any?): Sequence<JSONObject> = sequence {
        if (root == null) return@sequence
        val stack = ArrayDeque<Any>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            when (val current = stack.removeLast()) {
                is JSONObject -> {
                    yield(current)
                    val keys = current.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val value = current.opt(key)
                        if (value is JSONObject || value is JSONArray) {
                            stack.addLast(value)
                        }
                    }
                }
                is JSONArray -> {
                    for (i in current.length() - 1 downTo 0) {
                        val value = current.opt(i)
                        if (value is JSONObject || value is JSONArray) {
                            stack.addLast(value)
                        }
                    }
                }
            }
        }
    }

    fun parseShowtimes(html: String, targetDateCode: String): BmsParsedPage {
        val state = extractInitialState(html)
        return parseShowtimesFromState(state, targetDateCode)
    }

    fun parseShowtimesFromJson(rawJson: String, targetDateCode: String): BmsParsedPage {
        val state = try {
            JSONObject(rawJson)
        } catch (e: JSONException) {
            throw BmsParseException("could not decode WebView JSON state: ${e.message}", e)
        }
        return parseShowtimesFromState(state, targetDateCode)
    }

    fun parseShowtimesFromState(state: JSONObject, targetDateCode: String): BmsParsedPage {
        val api = state.optJSONObject("showtimesFunctionalApi")
        val queries = api?.optJSONObject("queries")
        if (queries == null || queries.length() == 0) {
            return BmsParsedPage(
                dateOpen = false,
                pageDate = "",
                stripDates = emptyList(),
                venues = emptyList(),
                showsOnDate = 0,
                bookingsOpenCitywide = false,
                statusNote = BOOKINGS_NOT_OPEN_NOTE
            )
        }

        val dynamicQueries = mutableListOf<JSONObject>()
        val queryKeys = queries.keys()
        while (queryKeys.hasNext()) {
            val key = queryKeys.next()
            if (key.startsWith("fetchPrimaryDynamic")) {
                queries.optJSONObject(key)?.let { dynamicQueries.add(it) }
            }
        }
        if (dynamicQueries.isEmpty()) {
            return BmsParsedPage(
                dateOpen = false,
                pageDate = "",
                stripDates = emptyList(),
                venues = emptyList(),
                showsOnDate = 0,
                bookingsOpenCitywide = false,
                statusNote = BOOKINGS_NOT_OPEN_NOTE
            )
        }

        val matchingDateQuery = dynamicQueries.firstOrNull { query ->
            val argDate = query.optJSONObject("originalArgs")?.opt("dateCode")?.toString().orEmpty()
            argDate == targetDateCode
        }
        val query = matchingDateQuery ?: dynamicQueries.first()
        val status = query.optString("status")
        if (status != "fulfilled") {
            return BmsParsedPage(
                dateOpen = false,
                pageDate = "",
                stripDates = emptyList(),
                venues = emptyList(),
                showsOnDate = 0,
                bookingsOpenCitywide = false,
                statusNote = BOOKINGS_NOT_OPEN_NOTE
            )
        }

        val data = query.optJSONObject("data")?.optJSONObject("data")
        if (data == null) {
            return BmsParsedPage(
                dateOpen = false,
                pageDate = "",
                stripDates = emptyList(),
                venues = emptyList(),
                showsOnDate = 0,
                bookingsOpenCitywide = false,
                statusNote = BOOKINGS_NOT_OPEN_NOTE
            )
        }

        val pageDate = data.optJSONObject("additionalData")?.opt("dateCode")?.toString().orEmpty()

        val stripDateSet = LinkedHashSet<String>()
        val topStickyWidgets = data.opt("topStickyWidgets")
        for (node in walkObjects(topStickyWidgets)) {
            val cta = node.optJSONObject("cta")
            if (cta?.optString("type") == "dateSelector") {
                val id = node.opt("id")?.toString().orEmpty().trim()
                if (id.isNotEmpty()) {
                    stripDateSet.add(id)
                }
            }
        }
        val stripDates = stripDateSet.sorted()

        val venues = mutableListOf<BmsParsedVenue>()
        val showtimeWidgets = data.opt("showtimeWidgets")
        for (card in walkObjects(showtimeWidgets)) {
            if (card.optString("type") != "venue-card") continue

            val ad = card.optJSONObject("additionalData")
            val venueCode = ad?.optString("venueCode").orEmpty().trim()
            val venueName = ad?.optString("venueName").orEmpty().trim()

            var venueUrl: String? = null
            val header = card.opt("header")
            for (headerNode in walkObjects(header)) {
                val rawRedir = headerNode.optJSONObject("additionalData")
                    ?.optString("redirectionUrl")
                    .orEmpty()
                    .trim()
                if (rawRedir.isNotEmpty()) {
                    venueUrl = resolveBmsUrl(rawRedir)
                    break
                }
            }

            val shows = mutableListOf<BmsParsedShow>()
            val sections = card.optJSONArray("showtimesSections")
            if (sections != null) {
                for (sIdx in 0 until sections.length()) {
                    val section = sections.optJSONObject(sIdx) ?: continue
                    val secTitle = extractSectionTitle(section)
                    val secEventCode = section.optJSONObject("additionalData")
                        ?.opt("eventCode")
                        ?.toString()
                        .orEmpty()
                        .trim()

                    val showtimes = section.optJSONArray("showtimes") ?: continue
                    for (stIdx in 0 until showtimes.length()) {
                        val st = showtimes.optJSONObject(stIdx) ?: continue
                        val sad = st.optJSONObject("additionalData")
                        val time = st.optString("title").ifBlank { sad?.optString("showTime").orEmpty() }.trim()
                        val timeCode = sad?.opt("showTimeCode")?.toString().orEmpty().trim()
                        val screenAttr = st.optString("screenAttr")
                            .ifBlank { sad?.optString("attributes").orEmpty() }
                            .trim()
                        val showDate = sad?.opt("showDateCode")?.toString().orEmpty().trim()
                        val sessionId = sad?.opt("sessionId")?.toString().orEmpty().trim()
                        val availStatus = sad?.opt("availStatus")?.toString().orEmpty().trim()

                        shows.add(
                            BmsParsedShow(
                                time = time,
                                timeCode = timeCode,
                                screenAttr = screenAttr,
                                sectionTitle = secTitle,
                                dateCode = showDate,
                                sessionId = sessionId,
                                availStatus = availStatus,
                                eventCode = secEventCode
                            )
                        )
                    }
                }
            }

            shows.sortBy { it.timeCode.ifBlank { it.time } }
            venues.add(
                BmsParsedVenue(
                    venueCode = venueCode,
                    venueName = venueName,
                    venueUrl = venueUrl,
                    shows = shows
                )
            )
        }

        val showsOnDate = venues.sumOf { venue ->
            venue.shows.count { it.dateCode == targetDateCode }
        }
        val dateOpen = targetDateCode in stripDates &&
            pageDate == targetDateCode &&
            showsOnDate > 0

        return BmsParsedPage(
            dateOpen = dateOpen,
            pageDate = pageDate,
            stripDates = stripDates,
            venues = venues,
            showsOnDate = showsOnDate
        )
    }

    /**
     * Secondary venue-page enrichment matching venue_details() in bms_watch.py:
     * Walks EventTitle (fuzzy matched to movieName) -> ChildEvents[] -> ShowTimes[]
     * matching ShowDateTime.startsWith(targetDateCode).
     */
    fun parseVenuePageDetails(
        html: String,
        movieName: String,
        targetDateCode: String
    ): Map<String, EnrichedShowDetails> {
        val state = extractInitialState(html)
        return parseVenuePageDetailsFromState(state, movieName, targetDateCode)
    }

    fun parseVenuePageDetailsFromJson(
        rawJson: String,
        movieName: String,
        targetDateCode: String
    ): Map<String, EnrichedShowDetails> {
        val state = try {
            JSONObject(rawJson)
        } catch (e: JSONException) {
            throw BmsParseException("could not decode WebView venue JSON: ${e.message}", e)
        }
        return parseVenuePageDetailsFromState(state, movieName, targetDateCode)
    }

    private fun parseVenuePageDetailsFromState(
        state: JSONObject,
        movieName: String,
        targetDateCode: String
    ): Map<String, EnrichedShowDetails> {
        val out = LinkedHashMap<String, EnrichedShowDetails>()

        for (ev in walkObjects(state)) {
            if (!ev.has("EventTitle")) continue
            val eventTitle = ev.optString("EventTitle")
            if (movieName.isNotBlank() && !ScreenMatcher.fuzzyContains(movieName, eventTitle)) {
                continue
            }

            val childEvents = ev.optJSONArray("ChildEvents") ?: continue
            for (cIdx in 0 until childEvents.length()) {
                val child = childEvents.optJSONObject(cIdx) ?: continue
                val showTimes = child.optJSONArray("ShowTimes") ?: continue
                for (shIdx in 0 until showTimes.length()) {
                    val sh = showTimes.optJSONObject(shIdx) ?: continue
                    val showDateTime = sh.opt("ShowDateTime")?.toString().orEmpty()
                    if (!showDateTime.startsWith(targetDateCode)) continue

                    val screenName = sh.optString("ScreenName").trim()
                    val attributes = sh.optString("Attributes").trim()
                    val catsJson = sh.optJSONArray("Categories")
                    val categories = buildList {
                        if (catsJson != null) {
                            for (catIdx in 0 until catsJson.length()) {
                                val cat = catsJson.optJSONObject(catIdx) ?: continue
                                add(
                                    SeatCategoryPrice(
                                        priceDesc = cat.optString("PriceDesc", "?").trim(),
                                        curPrice = cat.opt("CurPrice")?.toString().orEmpty().trim(),
                                        availStatus = cat.opt("AvailStatus")?.toString().orEmpty().trim()
                                    )
                                )
                            }
                        }
                    }

                    val details = EnrichedShowDetails(
                        screenName = screenName,
                        attributes = attributes,
                        categories = categories
                    )

                    val sessionId = sh.opt("SessionId")?.toString().orEmpty().trim()
                    if (sessionId.isNotEmpty()) {
                        out[sessionId] = details
                    }
                    val showTime = sh.optString("ShowTime").trim()
                    if (showTime.isNotEmpty()) {
                        out.putIfAbsent("time:" + ScreenMatcher.norm(showTime), details)
                    }
                }
            }
        }
        return out
    }

    /**
     * Direct 1-tap BookMyShow seat-map deep link builder matching seat_map_url() in bms_watch.py.
     */
    fun buildSeatMapUrl(
        citySlug: String,
        eventCode: String,
        venueCode: String,
        sessionId: String,
        dateCode: String,
        venueUrl: String?,
        primaryUrl: String
    ): String {
        val cleanCity = citySlug.trim().lowercase(Locale.US).ifBlank { "chennai" }
        val cleanEvent = eventCode.trim()
        val cleanVenue = venueCode.trim()
        val cleanSession = sessionId.trim()
        val cleanDate = dateCode.trim()

        if (cleanEvent.isNotEmpty() && cleanVenue.isNotEmpty() && cleanSession.isNotEmpty() && cleanDate.isNotEmpty()) {
            return "$BMS_ORIGIN/movies/$cleanCity/seat-layout/$cleanEvent/$cleanVenue/$cleanSession/$cleanDate"
        }
        return venueUrl?.takeIf { it.isNotBlank() }?.let { resolveBmsUrl(it) } ?: primaryUrl
    }

    /**
     * Extracts Chennai venues from either a BMS showtimes page (venue-card widgets) OR
     * BMS's Chennai cinemas directory page (https://in.bookmyshow.com/chennai/cinemas).
     */
    fun parseChennaiDirectory(html: String): List<DiscoveredChennaiVenue> {
        val state = extractInitialState(html)
        return parseChennaiDirectoryFromState(state)
    }

    fun parseChennaiDirectoryFromJson(rawJson: String): List<DiscoveredChennaiVenue> {
        val state = try {
            JSONObject(rawJson)
        } catch (e: JSONException) {
            throw BmsParseException("could not decode WebView directory JSON: ${e.message}", e)
        }
        return parseChennaiDirectoryFromState(state)
    }

    private fun parseChennaiDirectoryFromState(state: JSONObject): List<DiscoveredChennaiVenue> {
        val byCode = LinkedHashMap<String, DiscoveredChennaiVenue>()

        for (obj in walkObjects(state)) {
            if (obj.optString("type") == "venue-card") {
                val ad = obj.optJSONObject("additionalData")
                val code = ad?.optString("venueCode").orEmpty().trim().uppercase(Locale.US)
                val fullName = ad?.optString("venueName").orEmpty().trim()
                if (code.length in 3..8 && fullName.isNotEmpty()) {
                    var url: String? = null
                    for (h in walkObjects(obj.opt("header"))) {
                        val redir = h.optJSONObject("additionalData")?.optString("redirectionUrl").orEmpty().trim()
                        if (redir.isNotEmpty()) {
                            url = resolveBmsUrl(redir)
                            break
                        }
                    }
                    val (cleanName, area) = splitVenueNameAndArea(fullName)
                    byCode.putIfAbsent(code, DiscoveredChennaiVenue(code, cleanName, area, url))
                }
                continue
            }

            // Generic BMS cinemas directory object shape (VenueCode / venueCode + VenueName / venueName)
            val code = obj.optString("VenueCode")
                .ifBlank { obj.optString("venueCode") }
                .trim()
                .uppercase(Locale.US)
            val rawName = obj.optString("VenueName")
                .ifBlank { obj.optString("venueName") }
                .trim()
            if (code.length in 3..8 && code.all { it.isLetterOrDigit() } && rawName.length >= 3) {
                val rawUrl = obj.optString("redirectionUrl")
                    .ifBlank { obj.optString("VenueUrl") }
                    .ifBlank { obj.optString("ctaUrl") }
                    .trim()
                val explicitArea = obj.optString("VenueSubTitle")
                    .ifBlank { obj.optString("SubRegionName") }
                    .ifBlank { obj.optString("Area") }
                    .trim()
                val (cleanName, parsedArea) = splitVenueNameAndArea(rawName)
                val finalArea = explicitArea.ifBlank { parsedArea }
                byCode.putIfAbsent(
                    code,
                    DiscoveredChennaiVenue(
                        venueCode = code,
                        venueName = cleanName,
                        area = finalArea,
                        venueUrl = rawUrl.takeIf { it.isNotEmpty() }?.let { resolveBmsUrl(it) }
                    )
                )
            }
        }
        return byCode.values.toList()
    }

    /**
     * Rewrites trailing /YYYYMMDD in a BMS buytickets URL when polling a specific selected date.
     */
    fun applyDateCodeToUrl(primaryUrl: String, dateCode: String): String {
        val trimmed = primaryUrl.trim()
        if (dateCode.length != 8) return trimmed
        val trailingDateRegex = Regex("""/(20\d{6})(/?(?:\?.*)?)$""")
        return if (trailingDateRegex.containsMatchIn(trimmed)) {
            trailingDateRegex.replace(trimmed) { match ->
                "/$dateCode${match.groupValues[2]}"
            }
        } else {
            trimmed
        }
    }

    fun availStatusDot(code: String): String = when (code) {
        "0" -> "\u26AB"
        "1", "2" -> "\uD83D\uDFE1"
        "3" -> "\uD83D\uDFE2"
        else -> "\uD83D\uDFE1"
    }

    fun availStatusText(code: String): String = when (code) {
        "0" -> "Sold Out"
        "1", "2" -> "Filling Fast"
        "3" -> "Available"
        else -> "Status $code"
    }

    private fun extractSectionTitle(section: JSONObject): String {
        val parts = mutableListOf<String>()
        val textArray = section.optJSONArray("text") ?: return ""
        for (i in 0 until textArray.length()) {
            val item = textArray.optJSONObject(i) ?: continue
            val components = item.optJSONArray("components") ?: continue
            for (j in 0 until components.length()) {
                val comp = components.optJSONObject(j) ?: continue
                val txt = comp.optString("text").trim()
                if (txt.isNotEmpty()) {
                    parts.add(txt)
                }
            }
        }
        return parts.joinToString(" ")
    }

    private fun splitVenueNameAndArea(rawName: String): Pair<String, String> {
        // Common BMS format: "PVR: Palazzo, Nexus Vijaya Mall, Vadapalani"
        val cleaned = rawName.replace(": ", " ").trim()
        val parts = cleaned.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        return if (parts.size >= 2) {
            parts.first() to parts.drop(1).joinToString(", ")
        } else {
            cleaned to "Chennai"
        }
    }

    fun resolveBmsUrl(url: String): String {
        val trimmed = url.trim()
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("/") -> "$BMS_ORIGIN$trimmed"
            else -> "$BMS_ORIGIN/$trimmed"
        }
    }
}
