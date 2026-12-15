package com.example.parser

import com.example.data.ChennaiVenueCatalog
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Exact Kotlin port of norm(), fuzzy_contains(), venue_matches(), and screen_matches()
 * from bms_watch.py, including difflib.SequenceMatcher ratio and strict digit-token matching.
 */
object ScreenMatcher {

    const val DEFAULT_FUZZY_THRESHOLD = 0.85
    private val nonAlnumRegex = Regex("[^a-z0-9]+")

    fun norm(input: String?): String {
        if (input.isNullOrBlank()) return ""
        return nonAlnumRegex.replace(input.lowercase(Locale.US), " ")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .joinToString(" ")
    }

    /**
     * Port of Python's difflib.SequenceMatcher(None, a, b).ratio():
     * 2.0 * M / (len(a) + len(b)), where M is total length of recursively found
     * longest contiguous matching blocks.
     */
    fun sequenceRatio(a: String, b: String): Double {
        if (a.isEmpty() && b.isEmpty()) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0

        val totalLen = a.length + b.length
        val matched = matchingCharCount(a, 0, a.length, b, 0, b.length)
        return (2.0 * matched) / totalLen.toDouble()
    }

    private fun matchingCharCount(
        a: String,
        aLow: Int,
        aHigh: Int,
        b: String,
        bLow: Int,
        bHigh: Int
    ): Int {
        var bestI = aLow
        var bestJ = bLow
        var bestSize = 0

        val bLen = bHigh - bLow
        if (aHigh <= aLow || bLen <= 0) return 0

        var prev = IntArray(bLen + 1)
        var curr = IntArray(bLen + 1)

        for (i in aLow until aHigh) {
            val chA = a[i]
            for (jOffset in 0 until bLen) {
                val j = bLow + jOffset
                if (chA == b[j]) {
                    val length = prev[jOffset] + 1
                    curr[jOffset + 1] = length
                    if (length > bestSize) {
                        bestSize = length
                        bestI = i - length + 1
                        bestJ = j - length + 1
                    }
                } else {
                    curr[jOffset + 1] = 0
                }
            }
            val tmp = prev
            prev = curr
            curr = tmp
            curr.fill(0)
        }

        if (bestSize == 0) return 0

        var sum = bestSize
        if (aLow < bestI && bLow < bestJ) {
            sum += matchingCharCount(a, aLow, bestI, b, bLow, bestJ)
        }
        if (bestI + bestSize < aHigh && bestJ + bestSize < bHigh) {
            sum += matchingCharCount(a, bestI + bestSize, aHigh, b, bestJ + bestSize, bHigh)
        }
        return sum
    }

    fun fuzzyContains(
        needle: String?,
        haystack: String?,
        threshold: Double = DEFAULT_FUZZY_THRESHOLD
    ): Boolean {
        val n = norm(needle)
        val h = norm(haystack)
        if (n.isEmpty() || h.isEmpty()) return false

        val nt = n.split(' ')
        val ht = h.split(' ')

        // Words containing digits ("2d", "3d", "4k", "70mm", "audi 3") must match strictly
        val digitWords = nt.filterTo(HashSet()) { token -> token.any { it.isDigit() } }

        // Direct substring match only allowed when all digit words are strictly present as tokens
        val htSet = ht.toHashSet()
        if (digitWords.isEmpty() || htSet.containsAll(digitWords)) {
            if (h.contains(n) || h.replace(" ", "").contains(n.replace(" ", ""))) {
                return true
            }
        }

        val windowSizes = setOf(nt.size - 1, nt.size, nt.size + 1).filter { it >= 1 }
        for (size in windowSizes) {
            val maxStart = max(1, ht.size - size + 1)
            for (i in 0 until maxStart) {
                val endIdx = min(ht.size, i + size)
                val words = ht.subList(i, endIdx)
                if (digitWords.isNotEmpty() && !words.containsAll(digitWords)) {
                    continue
                }
                if (sequenceRatio(n, words.joinToString(" ")) >= threshold) {
                    return true
                }
            }
        }
        return false
    }

    fun venueMatches(
        targetBmsCode: String,
        targetDistrictCode: String,
        targetVenueNames: List<String>,
        parsedCode: String?,
        parsedName: String
    ): Boolean {
        val normalizedParsedCode = parsedCode.orEmpty().trim()
        if (targetBmsCode.isNotBlank() && normalizedParsedCode.equals(targetBmsCode.trim(), ignoreCase = true)) {
            return true
        }
        if (targetDistrictCode.isNotBlank() && normalizedParsedCode.equals(targetDistrictCode.trim(), ignoreCase = true)) {
            return true
        }
        return targetVenueNames.any { candidateName -> fuzzyContains(candidateName, parsedName) }
    }

    fun screenMatches(
        globalFilters: Set<String>,
        customPerVenueKeywords: String,
        screenAttr: String?,
        sectionTitle: String?,
        enrichedScreenName: String? = null
    ): Boolean {
        val perVenueTokens = customPerVenueKeywords
            .split(',', '|')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val activeKeywords = if (perVenueTokens.isNotEmpty()) {
            perVenueTokens
        } else {
            if (globalFilters.isEmpty() || ChennaiVenueCatalog.ALL_SCREENS_FILTER in globalFilters) {
                return true
            }
            globalFilters.toList()
        }

        val combinedText = listOfNotNull(screenAttr, sectionTitle, enrichedScreenName)
            .filter { it.isNotBlank() }
            .joinToString(" ")

        if (activeKeywords.any { keyword -> fuzzyContains(keyword, combinedText) }) {
            return true
        }

        val normalizedScreen = norm(enrichedScreenName)
        if (normalizedScreen.isNotEmpty() && activeKeywords.any { norm(it) == normalizedScreen }) {
            return true
        }

        return false
    }
}
