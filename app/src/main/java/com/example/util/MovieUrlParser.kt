package com.example.util

import androidx.compose.runtime.Immutable
import com.example.model.SourcePlatform
import java.util.Locale

@Immutable
data class ParsedMovieUrl(
    val normalizedUrl: String,
    val movieTitle: String,
    val movieSlug: String,
    val citySlug: String,
    val eventCode: String,
    val platform: SourcePlatform,
    val extractedDateCode: String? = null
)

object MovieUrlParser {

    private val urlExtractRegex = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val bmsEventCodeRegex = Regex("""\b(ET\d{6,10})\b""", RegexOption.IGNORE_CASE)
    private val bmsMoviesPathRegex = Regex(
        """bookmyshow\.com/(?:[a-z]{2}/)?movies/([a-z0-9-]+)/([a-z0-9-]+)/(ET\d{6,10})""",
        RegexOption.IGNORE_CASE
    )
    private val bmsShortMoviesRegex = Regex(
        """bookmyshow\.com/movies/([a-z0-9-]+)/(ET\d{6,10})""",
        RegexOption.IGNORE_CASE
    )
    private val bmsBuyTicketsRegex = Regex(
        """bookmyshow\.com/buytickets/([a-z0-9-]+)/movie-([a-z]+)-(ET\d{6,10})(?:-MT)?(?:/(\d{8}))?""",
        RegexOption.IGNORE_CASE
    )
    private val districtMoviesRegex = Regex(
        """district\.in/movies/([a-z0-9-]+)""",
        RegexOption.IGNORE_CASE
    )
    private val districtIdRegex = Regex("""-(MV\d{4,12})$""", RegexOption.IGNORE_CASE)
    private val districtCityRegex = Regex("""-movie-tickets-in-([a-z0-9-]+)""", RegexOption.IGNORE_CASE)
    private val dateCodeRegex = Regex("""/(20\d{6})(?:/|\?|$)""")

    private val bmsRegionCodeToCity = mapOf(
        "chen" to "chennai",
        "bang" to "bengaluru",
        "hyd" to "hyderabad",
        "mumb" to "mumbai",
        "ncr" to "delhi-ncr",
        "koch" to "kochi",
        "coim" to "coimbatore"
    )

    private val uppercaseAcronyms = setOf(
        "IMAX", "3D", "2D", "4DX", "4K", "ATMOS", "DTS", "PXL", "VIP", "II", "III", "IV", "V"
    )

    fun parse(rawInput: String): ParsedMovieUrl {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return ParsedMovieUrl(
                normalizedUrl = "",
                movieTitle = "",
                movieSlug = "",
                citySlug = "chennai",
                eventCode = "",
                platform = SourcePlatform.BMS_PRIMARY
            )
        }

        val extractedUrl = urlExtractRegex.find(trimmed)?.value?.trimEnd('.', ',', '!', ')', ']') ?: trimmed
        val lowerUrl = extractedUrl.lowercase(Locale.US)
        val extractedDate = dateCodeRegex.find(extractedUrl)?.groupValues?.getOrNull(1)

        // 1. BookMyShow URL patterns
        if (lowerUrl.contains("bookmyshow.com") || bmsEventCodeRegex.containsMatchIn(trimmed)) {
            bmsBuyTicketsRegex.find(extractedUrl)?.let { match ->
                val rawSlug = match.groupValues[1]
                val regionCode = match.groupValues[2].lowercase(Locale.US)
                val eventCode = match.groupValues[3].uppercase(Locale.US)
                val dateFromUrl = match.groupValues.getOrNull(4)?.takeIf { it.length == 8 } ?: extractedDate
                val citySlug = bmsRegionCodeToCity[regionCode] ?: "chennai"
                val cleanSlug = rawSlug.removeSuffix("-$citySlug")
                return ParsedMovieUrl(
                    normalizedUrl = extractedUrl,
                    movieTitle = formatSlugToTitle(cleanSlug),
                    movieSlug = cleanSlug,
                    citySlug = citySlug,
                    eventCode = eventCode,
                    platform = SourcePlatform.BMS_PRIMARY,
                    extractedDateCode = dateFromUrl
                )
            }

            bmsMoviesPathRegex.find(extractedUrl)?.let { match ->
                val citySlug = match.groupValues[1].lowercase(Locale.US).ifBlank { "chennai" }
                val movieSlug = match.groupValues[2].lowercase(Locale.US)
                val eventCode = match.groupValues[3].uppercase(Locale.US)
                return ParsedMovieUrl(
                    normalizedUrl = extractedUrl,
                    movieTitle = formatSlugToTitle(movieSlug),
                    movieSlug = movieSlug,
                    citySlug = citySlug,
                    eventCode = eventCode,
                    platform = SourcePlatform.BMS_PRIMARY,
                    extractedDateCode = extractedDate
                )
            }

            bmsShortMoviesRegex.find(extractedUrl)?.let { match ->
                val movieSlug = match.groupValues[1].lowercase(Locale.US)
                val eventCode = match.groupValues[2].uppercase(Locale.US)
                return ParsedMovieUrl(
                    normalizedUrl = extractedUrl,
                    movieTitle = formatSlugToTitle(movieSlug),
                    movieSlug = movieSlug,
                    citySlug = "chennai",
                    eventCode = eventCode,
                    platform = SourcePlatform.BMS_PRIMARY,
                    extractedDateCode = extractedDate
                )
            }

            val eventCode = bmsEventCodeRegex.find(trimmed)?.groupValues?.getOrNull(1)?.uppercase(Locale.US).orEmpty()
            val fallbackSlug = extractLastReadablePathSlug(extractedUrl, exclude = eventCode)
            val title = if (fallbackSlug.isNotBlank()) {
                formatSlugToTitle(fallbackSlug)
            } else {
                extractTitleFromShareProse(trimmed)
            }
            return ParsedMovieUrl(
                normalizedUrl = extractedUrl,
                movieTitle = title,
                movieSlug = fallbackSlug,
                citySlug = "chennai",
                eventCode = eventCode,
                platform = SourcePlatform.BMS_PRIMARY,
                extractedDateCode = extractedDate
            )
        }

        // 2. District URL patterns (district.in/movies/...)
        if (lowerUrl.contains("district.in")) {
            val rawSlug = districtMoviesRegex.find(extractedUrl)?.groupValues?.getOrNull(1)
                ?: extractLastReadablePathSlug(extractedUrl)
            val districtId = districtIdRegex.find(rawSlug)?.groupValues?.getOrNull(1)?.uppercase(Locale.US).orEmpty()
            val slugWithoutId = rawSlug.replace(districtIdRegex, "")
            val citySlug = districtCityRegex.find(slugWithoutId)?.groupValues?.getOrNull(1)?.lowercase(Locale.US) ?: "chennai"

            val cleanedSlug = slugWithoutId
                .replace(districtCityRegex, "")
                .removeSuffix("-movie-tickets")
                .removeSuffix("-tickets")
                .trim('-')

            return ParsedMovieUrl(
                normalizedUrl = extractedUrl,
                movieTitle = formatSlugToTitle(cleanedSlug).ifBlank { extractTitleFromShareProse(trimmed) },
                movieSlug = cleanedSlug,
                citySlug = citySlug.ifBlank { "chennai" },
                eventCode = districtId,
                platform = SourcePlatform.DISTRICT,
                extractedDateCode = extractedDate
            )
        }

        // 3. Manual / plain text movie title or unrecognized URL
        val isUrl = lowerUrl.startsWith("http://") || lowerUrl.startsWith("https://")
        val manualTitle = if (isUrl) {
            formatSlugToTitle(extractLastReadablePathSlug(extractedUrl))
        } else {
            trimmed
        }

        return ParsedMovieUrl(
            normalizedUrl = extractedUrl,
            movieTitle = manualTitle,
            movieSlug = manualTitle.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "-").trim('-'),
            citySlug = "chennai",
            eventCode = "",
            platform = SourcePlatform.MANUAL,
            extractedDateCode = extractedDate
        )
    }

    fun formatSlugToTitle(slug: String): String {
        if (slug.isBlank()) return ""
        return slug
            .split('-', '_')
            .filter { it.isNotBlank() }
            .joinToString(" ") { token ->
                val upper = token.uppercase(Locale.US)
                if (upper in uppercaseAcronyms) {
                    upper
                } else {
                    token.lowercase(Locale.US).replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
                    }
                }
            }
    }

    private fun extractLastReadablePathSlug(url: String, exclude: String = ""): String {
        val withoutQuery = url.substringBefore('?').substringBefore('#').trimEnd('/')
        val segments = withoutQuery.substringAfter("://", withoutQuery)
            .split('/')
            .drop(1)
            .filter { segment ->
                segment.isNotBlank() &&
                    !segment.equals(exclude, ignoreCase = true) &&
                    !segment.equals("movies", ignoreCase = true) &&
                    !segment.equals("buytickets", ignoreCase = true) &&
                    !segment.matches(Regex("\\d{8}"))
            }
        return segments.lastOrNull().orEmpty()
    }

    private fun extractTitleFromShareProse(text: String): String {
        val withoutUrl = urlExtractRegex.replace(text, "").trim()
        val cleaned = withoutUrl
            .replace(Regex("(?i)check out|book tickets for|on bookmyshow|on district|now!?"), "")
            .trim(' ', '-', ':', '|', '!', '"', '\'')
        return cleaned.take(64)
    }
}
