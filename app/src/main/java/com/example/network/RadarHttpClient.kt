package com.example.network

import androidx.compose.runtime.Immutable
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.roundToInt

enum class TargetSourceType {
    BMS,
    DISTRICT,
    DIRECTORY,
    JSON_API
}

@Immutable
enum class FetchEngine(val shortTag: String, val displayLabel: String) {
    OKHTTP("OKHTTP", "OkHttp"),
    WEBVIEW("WV", "WebView")
}

@Immutable
sealed interface FetchVerdict {
    val shortLabel: String
    val isChallengeOrBlocked: Boolean
        get() = this is Challenge || this is Blocked

    @Immutable
    data object Ok : FetchVerdict {
        override val shortLabel: String = "OK"
    }

    @Immutable
    data class Challenge(val empty: Boolean = false) : FetchVerdict {
        override val shortLabel: String = if (empty) "CHALLENGE (empty)" else "CHALLENGE"
    }

    @Immutable
    data object Blocked : FetchVerdict {
        override val shortLabel: String = "BLOCKED"
    }

    @Immutable
    data object NoData : FetchVerdict {
        override val shortLabel: String = "NO DATA"
    }

    @Immutable
    data class HttpError(val code: Int) : FetchVerdict {
        override val shortLabel: String = "HTTP $code"
    }

    @Immutable
    data class NetworkError(val reason: String) : FetchVerdict {
        override val shortLabel: String = reason
    }
}

@Immutable
data class FetchResult(
    val url: String,
    val httpCode: Int?,
    val bodyText: String,
    val payloadBytes: Int,
    val latencyMs: Long,
    val verdict: FetchVerdict,
    val engine: FetchEngine = FetchEngine.OKHTTP,
    val extractedJsonState: String? = null
) {
    val payloadKb: Int
        get() = (payloadBytes / 1024.0).roundToInt()

    fun compactSizeString(): String =
        if (payloadBytes >= 1024) "${payloadKb}KB" else "${payloadBytes}B"

    fun formattedSizeString(): String =
        if (payloadBytes >= 1024) String.format(Locale.US, "%,d KB", payloadKb) else "$payloadBytes B"
}

class RadarHttpClient(
    val cookieJar: RadarCookieJar = RadarCookieJar()
) {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    suspend fun fetchHtml(
        url: String,
        sourceType: TargetSourceType
    ): FetchResult = withContext(Dispatchers.IO) {
        val acceptHeader = if (sourceType == TargetSourceType.JSON_API) {
            "application/json, text/plain, */*"
        } else {
            "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        }

        val startNs = System.nanoTime()
        val requestBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", CHROME_ANDROID_USER_AGENT)
            .header("Accept", acceptHeader)
            .header("Accept-Language", "en-IN,en;q=0.9")
            .header("Cache-Control", "no-cache")
            .header("Pragma", "no-cache")

        if (sourceType == TargetSourceType.JSON_API) {
            requestBuilder.header("Referer", "https://in.bookmyshow.com/")
            requestBuilder.header("Origin", "https://in.bookmyshow.com")
            requestBuilder.header("X-Requested-With", "XMLHttpRequest")
        }

        val request = requestBuilder.build()

        try {
            client.newCall(request).execute().use { response ->
                val rawBytes = response.body?.bytes() ?: ByteArray(0)
                val bodyText = rawBytes.toString(Charsets.UTF_8)
                val latencyMs = (System.nanoTime() - startNs) / 1_000_000L

                val headersMap = buildMap<String, String> {
                    for (i in 0 until response.headers.size) {
                        put(response.headers.name(i).lowercase(Locale.US), response.headers.value(i))
                    }
                }

                val verdict = classifyResponse(
                    statusCode = response.code,
                    headers = headersMap,
                    bodyText = bodyText,
                    sourceType = sourceType
                )

                FetchResult(
                    url = response.request.url.toString(),
                    httpCode = response.code,
                    bodyText = bodyText,
                    payloadBytes = rawBytes.size,
                    latencyMs = latencyMs,
                    verdict = verdict,
                    engine = FetchEngine.OKHTTP
                )
            }
        } catch (e: IOException) {
            val latencyMs = (System.nanoTime() - startNs) / 1_000_000L
            FetchResult(
                url = url,
                httpCode = null,
                bodyText = "",
                payloadBytes = 0,
                latencyMs = latencyMs,
                verdict = FetchVerdict.NetworkError(e.javaClass.simpleName.ifBlank { "IOException" }),
                engine = FetchEngine.OKHTTP
            )
        } catch (e: IllegalArgumentException) {
            val latencyMs = (System.nanoTime() - startNs) / 1_000_000L
            FetchResult(
                url = url,
                httpCode = null,
                bodyText = "",
                payloadBytes = 0,
                latencyMs = latencyMs,
                verdict = FetchVerdict.NetworkError("InvalidURL"),
                engine = FetchEngine.OKHTTP
            )
        }
    }

    /**
     * Follows HTTP 301/302 redirects on Dispatchers.IO (e.g. bmshw.co short share links)
     * and returns the final resolved URL from response.request.url.toString().
     */
    suspend fun resolveRedirectUrl(shortUrl: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(shortUrl)
            .header("User-Agent", CHROME_ANDROID_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-IN,en;q=0.9")
            .build()

        runCatching {
            client.newCall(request).execute().use { response ->
                response.request.url.toString()
            }
        }.getOrDefault(shortUrl)
    }

    companion object {
        const val BMS_STATE_MARKER = "window.__INITIAL_STATE__"
        const val DISTRICT_NEXT_DATA_MARKER = "__NEXT_DATA__"
        const val DISTRICT_NEXT_FLIGHT_MARKER = "self.__next_f"

        /**
         * Shared realistic Chrome 131 Android User-Agent used by BOTH StealthWebViewFetcher
         * and RadarHttpClient so Cloudflare cf_clearance cookies synced from WebView match OkHttp.
         */
        const val CHROME_ANDROID_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.6778.200 Mobile Safari/537.36"

        const val CHROME_131_USER_AGENT = CHROME_ANDROID_USER_AGENT

        // Exact challenge markers from bms_watch.py (checked ONLY when embedded state JSON is absent)
        val CHALLENGE_MARKERS: List<String> = listOf(
            "just a moment",
            "cf-chl",
            "attention required",
            "captcha",
            "challenge-platform",
            "are you a robot",
            "access denied",
            "request unsuccessful",
            "px-captcha",
            "verify you are human"
        )

        fun classifyResponse(
            statusCode: Int,
            headers: Map<String, String>,
            bodyText: String,
            sourceType: TargetSourceType
        ): FetchVerdict {
            val lowerHeaders = headers.entries.associate { (k, v) -> k.lowercase(Locale.US) to v }
            val trimmedBody = bodyText.trimStart()
            val hasData = when (sourceType) {
                TargetSourceType.BMS, TargetSourceType.DIRECTORY ->
                    bodyText.contains(BMS_STATE_MARKER)
                TargetSourceType.DISTRICT ->
                    bodyText.contains(DISTRICT_NEXT_DATA_MARKER) ||
                        bodyText.contains(DISTRICT_NEXT_FLIGHT_MARKER)
                TargetSourceType.JSON_API -> {
                    // Never require window.__INITIAL_STATE__ for JSON API responses
                    val looksLikeJson = trimmedBody.startsWith("{") || trimmedBody.startsWith("[")
                    val looksLikeJsonp = trimmedBody.contains("({") || trimmedBody.contains("([")
                    val contentTypeJson = lowerHeaders["content-type"]?.contains("json", ignoreCase = true) == true
                    val isHtml = trimmedBody.startsWith("<!doctype", ignoreCase = true) ||
                        trimmedBody.startsWith("<html", ignoreCase = true)
                    !isHtml && (looksLikeJson || looksLikeJsonp || (contentTypeJson && trimmedBody.isNotBlank()))
                }
            }

            if (lowerHeaders["cf-mitigated"].equals("challenge", ignoreCase = true)) {
                return FetchVerdict.Challenge(empty = bodyText.isBlank())
            }

            if (!hasData) {
                val sample = bodyText.take(200_000).lowercase(Locale.US)
                if (CHALLENGE_MARKERS.any { marker -> sample.contains(marker) }) {
                    return FetchVerdict.Challenge(empty = false)
                }
            }

            if (lowerHeaders.containsKey("cf-ray") && bodyText.isBlank()) {
                return FetchVerdict.Challenge(empty = true)
            }

            if (statusCode == 403 || statusCode == 429) {
                return FetchVerdict.Blocked
            }

            if (statusCode != 200) {
                return FetchVerdict.HttpError(statusCode)
            }

            return if (hasData) FetchVerdict.Ok else FetchVerdict.NoData
        }
    }
}
