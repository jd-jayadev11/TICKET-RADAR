package com.example.util

import androidx.compose.runtime.Immutable
import com.example.model.SourcePlatform
import com.example.network.RadarHttpClient
import java.util.Locale

@Immutable
data class ResolvedMovieTarget(
    val sourceInput: String,
    val resolvedFinalUrl: String,
    val canonicalPollingUrl: String,
    val movieTitle: String,
    val movieSlug: String,
    val citySlug: String,
    val eventCode: String,
    val platform: SourcePlatform,
    val extractedDateCode: String? = null,
    val wasRedirectResolved: Boolean = false
)

/**
 * Resolves BookMyShow short links (bmshw.co, bms.pb, bit.ly), BMS movie info/synopsis pages
 * (including unreleased movies), BMS buytickets URLs, District links, and manual Title + ET code
 * inputs into the exact verified BookMyShow showtimes polling formula:
 *
 *   https://in.bookmyshow.com/movies/{citySlug}/{movieSlug}/buytickets/{eventCode}/{selectedDateCode}
 */
object BmsUrlResolver {

    private const val BMS_ORIGIN = "https://in.bookmyshow.com"

    private val urlExtractRegex = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val etCodeRegex = Regex("""\b(ET\d{6,10})\b""", RegexOption.IGNORE_CASE)
    private val dateCodeRegex = Regex("""/(20\d{6})(?:/|\?|$)""")

    // Canonical /movies/{city}/{slug}/buytickets/{ET}/{YYYYMMDD?}
    private val bmsCanonicalBuyTicketsRegex = Regex(
        """bookmyshow\.com/movies/([a-z0-9-]+)/([a-z0-9-]+)/buytickets/(ET\d{6,10})(?:/(\d{8}))?""",
        RegexOption.IGNORE_CASE
    )

    // Movie info / synopsis / trailer page: /movies/{city}/{slug}/{ET}(/info|/trailer|...)
    private val bmsMovieInfoWithCityRegex = Regex(
        """bookmyshow\.com/(?:[a-z]{2}/)?movies/([a-z0-9-]+)/([a-z0-9-]+)/(ET\d{6,10})(?:/[a-z0-9-]+)*""",
        RegexOption.IGNORE_CASE
    )

    // Movie info without city: /movies/{slug}/{ET}(/info|/trailer|...)
    private val bmsMovieInfoNoCityRegex = Regex(
        """bookmyshow\.com/movies/([a-z0-9-]+)/(ET\d{6,10})(?:/[a-z0-9-]+)*""",
        RegexOption.IGNORE_CASE
    )

    // Legacy buytickets: /buytickets/{slug}-{city}/movie-{region}-{ET}-MT/{YYYYMMDD?}
    private val bmsLegacyBuyTicketsRegex = Regex(
        """bookmyshow\.com/buytickets/([a-z0-9-]+)/movie-([a-z]+)-(ET\d{6,10})(?:-MT)?(?:/(\d{8}))?""",
        RegexOption.IGNORE_CASE
    )

    private val shortRedirectDomains = listOf(
        "bmshw.co",
        "bms.pb",
        "bit.ly",
        "tinyurl.com",
        "t.co",
        "goo.gl"
    )

    private val ignoredPathSegments = setOf(
        "movies", "buytickets", "info", "trailer", "trailers", "synopsis",
        "cast", "crew", "reviews", "user-reviews", "multimedia", "videos", "posters"
    )

    private val bmsRegionCodeToCity = mapOf(
        "chen" to "chennai",
        "bang" to "bengaluru",
        "hyd" to "hyderabad",
        "mumb" to "mumbai",
        "ncr" to "delhi-ncr",
        "koch" to "kochi",
        "coim" to "coimbatore"
    )

    fun isShortRedirectUrl(input: String): Boolean {
        val url = extractFirstUrl(input)?.lowercase(Locale.US) ?: return false
        return shortRedirectDomains.any { domain -> url.contains("://$domain/") || url.contains(".$domain/") }
    }

    fun looksLikeUrlOrShareSnippet(input: String): Boolean {
        val trimmed = input.trim().lowercase(Locale.US)
        return trimmed.contains("http://") ||
            trimmed.contains("https://") ||
            trimmed.contains("bookmyshow.com") ||
            trimmed.contains("bmshw.co") ||
            trimmed.contains("district.in") ||
            etCodeRegex.containsMatchIn(input)
    }

    /**
     * Exact verified BookMyShow showtimes polling URL formula:
     *   https://in.bookmyshow.com/movies/{citySlug}/{movieSlug}/buytickets/{eventCode}/{selectedDateCode}
     */
    fun synthesizeCanonicalBmsUrl(
        citySlug: String,
        movieSlug: String,
        eventCode: String,
        selectedDateCode: String
    ): String {
        val cleanCity = buildSlug(citySlug).ifBlank { "chennai" }
        val cleanEvent = eventCode.trim().uppercase(Locale.US)
        val cleanSlug = buildSlug(movieSlug).ifBlank { "movie" }
        val cleanDate = selectedDateCode.trim().takeIf { it.length == 8 }.orEmpty()

        if (cleanEvent.isBlank()) return ""
        return if (cleanDate.isNotEmpty()) {
            "$BMS_ORIGIN/movies/$cleanCity/$cleanSlug/buytickets/$cleanEvent/$cleanDate"
        } else {
            "$BMS_ORIGIN/movies/$cleanCity/$cleanSlug/buytickets/$cleanEvent"
        }
    }

    fun buildSlug(input: String): String {
        if (input.isBlank()) return ""
        return input.lowercase(Locale.US)
            .replace("&", " and ")
            .replace("'", "")
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
    }

    suspend fun resolveInput(
        rawInput: String,
        selectedDateCode: String,
        httpClient: RadarHttpClient
    ): ResolvedMovieTarget {
        val trimmed = rawInput.trim()
        val firstUrl = extractFirstUrl(trimmed)
        var effectiveInput = trimmed
        var finalUrl = firstUrl.orEmpty()
        var redirectResolved = false

        if (firstUrl != null && isShortRedirectUrl(firstUrl)) {
            val resolved = httpClient.resolveRedirectUrl(firstUrl)
            if (resolved.isNotBlank() && resolved != firstUrl) {
                finalUrl = resolved
                effectiveInput = resolved
                redirectResolved = true
            }
        }

        return parseAndSynthesize(
            rawInput = effectiveInput,
            originalInput = trimmed,
            selectedDateCode = selectedDateCode,
            resolvedFinalUrl = finalUrl,
            wasRedirectResolved = redirectResolved
        )
    }

    fun parseAndSynthesize(
        rawInput: String,
        selectedDateCode: String,
        originalInput: String = rawInput,
        resolvedFinalUrl: String = extractFirstUrl(rawInput).orEmpty(),
        wasRedirectResolved: Boolean = false
    ): ResolvedMovieTarget {
        val trimmed = rawInput.trim()
        val normalizedRelative = if (
            trimmed.startsWith("/movies/", ignoreCase = true) ||
            trimmed.startsWith("/buytickets/", ignoreCase = true)
        ) {
            "$BMS_ORIGIN$trimmed"
        } else {
            trimmed
        }
        val extractedUrl = extractFirstUrl(normalizedRelative) ?: resolvedFinalUrl.ifBlank { normalizedRelative }
        val lowerUrl = extractedUrl.lowercase(Locale.US)
        val extractedDate = dateCodeRegex.find(extractedUrl)?.groupValues?.getOrNull(1)
        val effectiveDate = selectedDateCode.takeIf { it.length == 8 } ?: extractedDate.orEmpty()

        // 1. District link
        if (lowerUrl.contains("district.in")) {
            val parsed = MovieUrlParser.parse(trimmed)
            return ResolvedMovieTarget(
                sourceInput = originalInput,
                resolvedFinalUrl = extractedUrl,
                canonicalPollingUrl = parsed.normalizedUrl,
                movieTitle = parsed.movieTitle,
                movieSlug = parsed.movieSlug,
                citySlug = parsed.citySlug.ifBlank { "chennai" },
                eventCode = parsed.eventCode,
                platform = SourcePlatform.DISTRICT,
                extractedDateCode = parsed.extractedDateCode,
                wasRedirectResolved = wasRedirectResolved
            )
        }

        // 2. BookMyShow URL or ET code
        if (lowerUrl.contains("bookmyshow.com") || etCodeRegex.containsMatchIn(trimmed)) {
            bmsCanonicalBuyTicketsRegex.find(extractedUrl)?.let { m ->
                val city = m.groupValues[1].lowercase(Locale.US).ifBlank { "chennai" }
                val slug = sanitizeMovieSlug(m.groupValues[2])
                val code = m.groupValues[3].uppercase(Locale.US)
                val dateFromUrl = m.groupValues.getOrNull(4)?.takeIf { it.length == 8 } ?: extractedDate
                val dateToUse = selectedDateCode.takeIf { it.length == 8 } ?: dateFromUrl.orEmpty()
                return ResolvedMovieTarget(
                    sourceInput = originalInput,
                    resolvedFinalUrl = extractedUrl,
                    canonicalPollingUrl = synthesizeCanonicalBmsUrl(city, slug, code, dateToUse),
                    movieTitle = MovieUrlParser.formatSlugToTitle(slug),
                    movieSlug = slug,
                    citySlug = city,
                    eventCode = code,
                    platform = SourcePlatform.BMS_PRIMARY,
                    extractedDateCode = dateFromUrl,
                    wasRedirectResolved = wasRedirectResolved
                )
            }

            bmsLegacyBuyTicketsRegex.find(extractedUrl)?.let { m ->
                val rawSlug = m.groupValues[1]
                val regionCode = m.groupValues[2].lowercase(Locale.US)
                val code = m.groupValues[3].uppercase(Locale.US)
                val dateFromUrl = m.groupValues.getOrNull(4)?.takeIf { it.length == 8 } ?: extractedDate
                val city = bmsRegionCodeToCity[regionCode] ?: "chennai"
                val slug = sanitizeMovieSlug(rawSlug.removeSuffix("-$city"))
                val dateToUse = selectedDateCode.takeIf { it.length == 8 } ?: dateFromUrl.orEmpty()
                return ResolvedMovieTarget(
                    sourceInput = originalInput,
                    resolvedFinalUrl = extractedUrl,
                    canonicalPollingUrl = synthesizeCanonicalBmsUrl(city, slug, code, dateToUse),
                    movieTitle = MovieUrlParser.formatSlugToTitle(slug),
                    movieSlug = slug,
                    citySlug = city,
                    eventCode = code,
                    platform = SourcePlatform.BMS_PRIMARY,
                    extractedDateCode = dateFromUrl,
                    wasRedirectResolved = wasRedirectResolved
                )
            }

            bmsMovieInfoWithCityRegex.find(extractedUrl)?.let { m ->
                val city = m.groupValues[1].lowercase(Locale.US).ifBlank { "chennai" }
                val slug = sanitizeMovieSlug(m.groupValues[2])
                val code = m.groupValues[3].uppercase(Locale.US)
                return ResolvedMovieTarget(
                    sourceInput = originalInput,
                    resolvedFinalUrl = extractedUrl,
                    canonicalPollingUrl = synthesizeCanonicalBmsUrl(city, slug, code, effectiveDate),
                    movieTitle = MovieUrlParser.formatSlugToTitle(slug),
                    movieSlug = slug,
                    citySlug = city,
                    eventCode = code,
                    platform = SourcePlatform.BMS_PRIMARY,
                    extractedDateCode = extractedDate,
                    wasRedirectResolved = wasRedirectResolved
                )
            }

            bmsMovieInfoNoCityRegex.find(extractedUrl)?.let { m ->
                val slug = sanitizeMovieSlug(m.groupValues[1])
                val code = m.groupValues[2].uppercase(Locale.US)
                return ResolvedMovieTarget(
                    sourceInput = originalInput,
                    resolvedFinalUrl = extractedUrl,
                    canonicalPollingUrl = synthesizeCanonicalBmsUrl("chennai", slug, code, effectiveDate),
                    movieTitle = MovieUrlParser.formatSlugToTitle(slug),
                    movieSlug = slug,
                    citySlug = "chennai",
                    eventCode = code,
                    platform = SourcePlatform.BMS_PRIMARY,
                    extractedDateCode = extractedDate,
                    wasRedirectResolved = wasRedirectResolved
                )
            }

            // Direct ET code in prose or manual "Movie Name ET00526306"
            val code = etCodeRegex.find(trimmed)?.groupValues?.getOrNull(1)?.uppercase(Locale.US).orEmpty()
            val strippedTitle = etCodeRegex.replace(urlExtractRegex.replace(trimmed, ""), "")
                .replace(Regex("(?i)check out|book tickets for|on bookmyshow|watch|now!?"), "")
                .trim(' ', '-', ':', '|', '!', '"', '\'')
            val slugFromPath = extractSlugFromBmsPath(extractedUrl, code)
            val finalSlug = sanitizeMovieSlug(slugFromPath.ifBlank { buildSlug(strippedTitle) })
            val finalTitle = strippedTitle.ifBlank { MovieUrlParser.formatSlugToTitle(finalSlug) }

            return ResolvedMovieTarget(
                sourceInput = originalInput,
                resolvedFinalUrl = extractedUrl,
                canonicalPollingUrl = if (code.isNotBlank()) {
                    synthesizeCanonicalBmsUrl("chennai", finalSlug, code, effectiveDate)
                } else {
                    extractedUrl
                },
                movieTitle = finalTitle,
                movieSlug = finalSlug,
                citySlug = "chennai",
                eventCode = code,
                platform = SourcePlatform.BMS_PRIMARY,
                extractedDateCode = extractedDate,
                wasRedirectResolved = wasRedirectResolved
            )
        }

        // 3. Fallback / plain movie query text
        val fallback = MovieUrlParser.parse(trimmed)
        return ResolvedMovieTarget(
            sourceInput = originalInput,
            resolvedFinalUrl = fallback.normalizedUrl,
            canonicalPollingUrl = fallback.normalizedUrl,
            movieTitle = fallback.movieTitle,
            movieSlug = fallback.movieSlug,
            citySlug = fallback.citySlug.ifBlank { "chennai" },
            eventCode = fallback.eventCode,
            platform = fallback.platform,
            extractedDateCode = fallback.extractedDateCode,
            wasRedirectResolved = wasRedirectResolved
        )
    }

    fun extractFirstUrl(input: String): String? =
        urlExtractRegex.find(input)?.value?.trimEnd('.', ',', '!', ')', ']')

    private fun sanitizeMovieSlug(raw: String): String {
        val cleaned = raw.trim('/')
            .split('/')
            .firstOrNull { seg ->
                seg.isNotBlank() && seg.lowercase(Locale.US) !in ignoredPathSegments
            }
            .orEmpty()
        return buildSlug(cleaned)
    }

    private fun extractSlugFromBmsPath(url: String, eventCode: String): String {
        if (!url.contains("bookmyshow.com", ignoreCase = true)) return ""
        val path = url.substringBefore('?').substringBefore('#')
            .substringAfter("://", "")
            .split('/')
            .drop(1)
        val filtered = path.filter { seg ->
            val low = seg.lowercase(Locale.US)
            low.isNotBlank() &&
                low !in ignoredPathSegments &&
                !low.equals(eventCode, ignoreCase = true) &&
                !low.matches(Regex("\\d{8}")) &&
                low != "chennai" &&
                low != "in"
        }
        return filtered.lastOrNull().orEmpty()
    }
}
