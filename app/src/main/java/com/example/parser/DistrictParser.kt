package com.example.parser

import androidx.compose.runtime.Immutable
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class DistrictParsedShow(
    val time: String,
    val screenLabel: String,
    val formatLabel: String,
    val availStatus: String,
    val priceRange: String,
    val bookingUrl: String
)

@Immutable
data class DistrictParsedVenue(
    val cinemaCode: String,
    val cinemaName: String,
    val bookingUrl: String,
    val shows: List<DistrictParsedShow>
)

@Immutable
data class DistrictParsedPage(
    val venues: List<DistrictParsedVenue>,
    val totalShows: Int,
    val extractedChunks: Int
)

/**
 * Secondary / Fallback parser for District (district.in/movies/...).
 * Extracts <script id="__NEXT_DATA__"> and self.__next_f.push(...) JSON payloads
 * and walks cinema/showtime nodes deterministically.
 */
object DistrictParser {

    private const val DISTRICT_ORIGIN = "https://www.district.in"

    private val nextDataRegex = Regex(
        """<script[^>]*id=["']__NEXT_DATA__["'][^>]*>(.*?)</script>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val nextFlightRegex = Regex(
        """self\.__next_f\.push\(\s*\[\s*\d+\s*,\s*"((?:\\.|[^"\\])*)"\s*\]\s*\)""",
        setOf(RegexOption.DOT_MATCHES_ALL)
    )
    private val cdCodeRegex = Regex("""\b(CD\d{5,10})\b""", RegexOption.IGNORE_CASE)

    fun parseShowtimes(html: String, primaryUrl: String): DistrictParsedPage {
        val roots = mutableListOf<Any>()

        // 1. Extract <script id="__NEXT_DATA__">
        nextDataRegex.find(html)?.groupValues?.getOrNull(1)?.trim()?.let { rawJson ->
            runCatching { JSONObject(rawJson) }.getOrNull()?.let { roots.add(it) }
        }

        // 2. Extract self.__next_f.push([..., "..."]) flight payloads
        for (match in nextFlightRegex.findAll(html)) {
            val escapedPayload = match.groupValues[1]
            val unescaped = unescapeJsString(escapedPayload)
            extractEmbeddedJsonRoots(unescaped, roots)
        }

        return parseRoots(roots, primaryUrl)
    }

    fun parseShowtimesFromJson(rawJson: String, primaryUrl: String): DistrictParsedPage {
        val roots = mutableListOf<Any>()
        runCatching { JSONObject(rawJson.trim()) }.getOrNull()?.let { roots.add(it) }
        return parseRoots(roots, primaryUrl)
    }

    private fun parseRoots(roots: List<Any>, primaryUrl: String): DistrictParsedPage {
        val venuesByKey = LinkedHashMap<String, MutableDistrictVenue>()

        for (root in roots) {
            for (obj in BmsParser.walkObjects(root)) {
                val showArray = findShowArray(obj) ?: continue
                val cinemaName = obj.optString("cinemaName")
                    .ifBlank { obj.optString("theatreName") }
                    .ifBlank { obj.optString("venueName") }
                    .ifBlank { obj.optString("name") }
                    .trim()
                val rawCode = obj.optString("cinemaCode")
                    .ifBlank { obj.optString("cinemaId") }
                    .ifBlank { obj.optString("venueCode") }
                    .ifBlank { obj.optString("id") }
                    .trim()
                val cinemaCode = cdCodeRegex.find(rawCode)?.groupValues?.getOrNull(1)?.uppercase(Locale.US)
                    ?: rawCode.uppercase(Locale.US)

                if (cinemaName.isBlank() && cinemaCode.isBlank()) continue

                val venueUrl = resolveDistrictUrl(
                    obj.optString("bookingUrl")
                        .ifBlank { obj.optString("url") }
                        .ifBlank { obj.optString("deepLink") }
                        .ifBlank { primaryUrl }
                )

                val key = cinemaCode.ifBlank { ScreenMatcher.norm(cinemaName) }
                val bucket = venuesByKey.getOrPut(key) {
                    MutableDistrictVenue(
                        cinemaCode = cinemaCode,
                        cinemaName = cinemaName.ifBlank { cinemaCode },
                        bookingUrl = venueUrl
                    )
                }

                for (i in 0 until showArray.length()) {
                    val sh = showArray.optJSONObject(i) ?: continue
                    val time = sh.optString("showTime")
                        .ifBlank { sh.optString("time") }
                        .ifBlank { sh.optString("displayTime") }
                        .ifBlank { sh.optString("label") }
                        .trim()
                    if (time.isBlank()) continue

                    val screenLabel = sh.optString("audi")
                        .ifBlank { sh.optString("screenName") }
                        .ifBlank { sh.optString("auditorium") }
                        .ifBlank { sh.optString("screen") }
                        .trim()
                    val formatLabel = sh.optString("format")
                        .ifBlank { sh.optString("dimension") }
                        .ifBlank { sh.optString("attributes") }
                        .ifBlank { sh.optString("experience") }
                        .trim()

                    val availStatus = normalizeDistrictAvailability(sh)
                    val priceRange = extractPriceRange(sh)
                    val showLink = resolveDistrictUrl(
                        sh.optString("bookingUrl")
                            .ifBlank { sh.optString("seatLayoutUrl") }
                            .ifBlank { sh.optString("url") }
                            .ifBlank { venueUrl }
                    )

                    bucket.shows.add(
                        DistrictParsedShow(
                            time = time,
                            screenLabel = screenLabel,
                            formatLabel = formatLabel,
                            availStatus = availStatus,
                            priceRange = priceRange,
                            bookingUrl = showLink
                        )
                    )
                }
            }
        }

        val finalVenues = venuesByKey.values
            .filter { it.shows.isNotEmpty() }
            .map { bucket ->
                DistrictParsedVenue(
                    cinemaCode = bucket.cinemaCode,
                    cinemaName = bucket.cinemaName,
                    bookingUrl = bucket.bookingUrl,
                    shows = bucket.shows.distinctBy { "${it.time}|${it.screenLabel}|${it.formatLabel}" }
                )
            }

        return DistrictParsedPage(
            venues = finalVenues,
            totalShows = finalVenues.sumOf { it.shows.size },
            extractedChunks = roots.size
        )
    }

    private fun findShowArray(obj: JSONObject): JSONArray? {
        val candidateKeys = listOf("shows", "showtimes", "sessions", "timings", "showTimes")
        for (key in candidateKeys) {
            val arr = obj.optJSONArray(key)
            if (arr != null && arr.length() > 0 && arr.optJSONObject(0) != null) {
                return arr
            }
        }
        return null
    }

    private fun normalizeDistrictAvailability(sh: JSONObject): String {
        if (sh.optBoolean("isSoldOut", false) || sh.optBoolean("soldOut", false)) {
            return "0"
        }
        val raw = sh.opt("availStatus")?.toString()
            ?.ifBlank { sh.optString("status") }
            ?.ifBlank { sh.optString("availability") }
            ?.ifBlank { sh.optString("seatStatus") }
            .orEmpty()
            .trim()
            .lowercase(Locale.US)

        return when {
            raw == "0" || raw.contains("sold") || raw.contains("full") -> "0"
            raw == "1" || raw == "2" || raw.contains("fast") || raw.contains("filling") || raw.contains("few") -> "2"
            raw == "3" || raw.contains("avail") || raw.contains("open") -> "3"
            else -> "3"
        }
    }

    private fun extractPriceRange(sh: JSONObject): String {
        val minVal = sh.optDouble("minPrice", -1.0)
        val maxVal = sh.optDouble("maxPrice", -1.0)
        if (minVal > 0 && maxVal > 0) {
            return if (minVal.toInt() == maxVal.toInt()) {
                "\u20B9${minVal.toInt()}"
            } else {
                "\u20B9${minVal.toInt()} - \u20B9${maxVal.toInt()}"
            }
        }
        val price = sh.optDouble("price", -1.0)
        if (price > 0) return "\u20B9${price.toInt()}"

        val areas = sh.optJSONArray("areas") ?: sh.optJSONArray("categories") ?: return ""
        val prices = mutableListOf<Int>()
        for (i in 0 until areas.length()) {
            val item = areas.optJSONObject(i) ?: continue
            val p = item.optDouble("price", item.optDouble("curPrice", -1.0))
            if (p > 0) prices.add(p.toInt())
        }
        if (prices.isEmpty()) return ""
        val lo = prices.min()
        val hi = prices.max()
        return if (lo == hi) "\u20B9$lo" else "\u20B9$lo - \u20B9$hi"
    }

    private fun extractEmbeddedJsonRoots(payload: String, out: MutableList<Any>) {
        var idx = 0
        while (idx < payload.length) {
            val openIdx = payload.indexOf('{', idx)
            if (openIdx < 0) break
            val slice = BmsParser.scanBalancedJsonObject(payload, openIdx)
            if (slice != null) {
                if (slice.length > 20) {
                    runCatching { JSONObject(slice) }.getOrNull()?.let { out.add(it) }
                }
                idx = openIdx + slice.length
            } else {
                idx = openIdx + 1
            }
        }
    }

    private fun unescapeJsString(input: String): String {
        return runCatching {
            JSONArray("[\"$input\"]").getString(0)
        }.getOrElse {
            input
                .replace("\\\"", "\"")
                .replace("\\n", "\n")
                .replace("\\\\", "\\")
        }
    }

    private fun resolveDistrictUrl(url: String): String {
        val trimmed = url.trim()
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("/") -> "$DISTRICT_ORIGIN$trimmed"
            else -> trimmed
        }
    }

    private class MutableDistrictVenue(
        val cinemaCode: String,
        val cinemaName: String,
        val bookingUrl: String,
        val shows: MutableList<DistrictParsedShow> = mutableListOf()
    )
}
