package com.example.network

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONTokener
import kotlin.coroutines.resume

/**
 * Memory-safe off-screen Chromium WebView fallback scraper engine.
 *
 * - Runs all WebView lifecycle calls on Dispatchers.Main bridged via withContext + suspendCancellableCoroutine.
 * - Reuses a single application-scoped WebView instance serialized by a Mutex to prevent memory leaks over 24h+.
 * - Disables image loading (loadsImagesAutomatically = false, blockNetworkImage = true) to save RAM & data.
 * - Polls evaluateJavascript up to 6 times (every 800ms) after onPageFinished so passive Cloudflare JS checks
 *   resolve automatically and window.__INITIAL_STATE__ / window.__NEXT_DATA__ hydrates cleanly.
 * - Properly unescapes Android WebView's quoted JS string return value via JSONTokener before returning raw JSON.
 * - Syncs CookieManager cookies (cf_clearance & session cookies) back into RadarHttpClient's CookieJar.
 * - Always stops loading and resets to about:blank in a finally block after each fetch.
 */
class StealthWebViewFetcher(
    context: Context,
    private val cookieJar: RadarCookieJar
) {
    private val appContext = context.applicationContext
    private val fetchMutex = Mutex()
    private var reusableWebView: WebView? = null

    /**
     * Fetches a BookMyShow, District, or Directory page using the stealth off-screen WebView,
     * extracting hydrated window.__INITIAL_STATE__ or window.__NEXT_DATA__ JSON (with 25s cap).
     */
    suspend fun fetchHydratedState(
        url: String,
        sourceType: TargetSourceType
    ): FetchResult = fetchMutex.withLock {
        val startNs = System.nanoTime()
        val result = withTimeoutOrNull(TOTAL_TIMEOUT_MS) {
            withContext(Dispatchers.Main.immediate) {
                val webView = getOrCreateWebView()
                try {
                    loadAndWaitForPageFinished(webView, url)

                    val jsExpr = when (sourceType) {
                        TargetSourceType.DISTRICT -> JS_EXTRACT_NEXT_DATA
                        else -> JS_EXTRACT_INITIAL_STATE
                    }

                    var unescapedJson: String? = null
                    var resolvedUrl: String = webView.url ?: url

                    for (attempt in 1..MAX_POLL_ATTEMPTS) {
                        resolvedUrl = webView.url ?: resolvedUrl
                        val rawEval = evaluateJsSuspend(webView, jsExpr)
                        val candidate = unescapeJsEvalResult(rawEval)
                        if (!candidate.isNullOrBlank() && candidate.trimStart().startsWith("{")) {
                            unescapedJson = candidate
                            break
                        }
                        if (attempt < MAX_POLL_ATTEMPTS) {
                            delay(POLL_INTERVAL_MS)
                        }
                    }

                    syncCookiesToJar(resolvedUrl)
                    val latencyMs = (System.nanoTime() - startNs) / 1_000_000L

                    if (!unescapedJson.isNullOrBlank()) {
                        val syntheticBody = when (sourceType) {
                            TargetSourceType.DISTRICT ->
                                "<script id=\"__NEXT_DATA__\" type=\"application/json\">$unescapedJson</script>"
                            else ->
                                "window.__INITIAL_STATE__ = $unescapedJson;"
                        }
                        FetchResult(
                            url = resolvedUrl,
                            httpCode = 200,
                            bodyText = syntheticBody,
                            payloadBytes = unescapedJson.toByteArray(Charsets.UTF_8).size,
                            latencyMs = latencyMs,
                            verdict = FetchVerdict.Ok,
                            engine = FetchEngine.WEBVIEW,
                            extractedJsonState = unescapedJson
                        )
                    } else {
                        // Inspect rendered HTML to determine if Cloudflare challenge persisted
                        val rawHtml = unescapeJsEvalResult(
                            evaluateJsSuspend(webView, JS_EXTRACT_OUTER_HTML)
                        ).orEmpty()
                        val sample = rawHtml.take(100_000).lowercase(Locale.US)
                        val stillChallenged = RadarHttpClient.CHALLENGE_MARKERS.any { sample.contains(it) }
                        FetchResult(
                            url = resolvedUrl,
                            httpCode = if (stillChallenged) 403 else 200,
                            bodyText = rawHtml,
                            payloadBytes = rawHtml.toByteArray(Charsets.UTF_8).size,
                            latencyMs = latencyMs,
                            verdict = if (stillChallenged) {
                                FetchVerdict.Challenge(empty = rawHtml.isBlank())
                            } else {
                                FetchVerdict.NoData
                            },
                            engine = FetchEngine.WEBVIEW
                        )
                    }
                } finally {
                    cleanupAfterFetch(webView)
                }
            }
        }

        result ?: run {
            withContext(Dispatchers.Main.immediate) {
                reusableWebView?.let { cleanupAfterFetch(it) }
            }
            val latencyMs = (System.nanoTime() - startNs) / 1_000_000L
            FetchResult(
                url = url,
                httpCode = null,
                bodyText = "",
                payloadBytes = 0,
                latencyMs = latencyMs,
                verdict = FetchVerdict.NetworkError("WebViewTimeout"),
                engine = FetchEngine.WEBVIEW
            )
        }
    }

    /**
     * Loads a URL in the stealth WebView and scrapes both hydrated __INITIAL_STATE__ (if present)
     * and rendered DOM HTML / anchor links (used for Tier 2 movie search fallback scraping).
     */
    suspend fun fetchRenderedHtml(url: String): FetchResult = fetchMutex.withLock {
        val startNs = System.nanoTime()
        val result = withTimeoutOrNull(TOTAL_TIMEOUT_MS) {
            withContext(Dispatchers.Main.immediate) {
                val webView = getOrCreateWebView()
                try {
                    loadAndWaitForPageFinished(webView, url)

                    var html = ""
                    var resolvedUrl = webView.url ?: url

                    for (attempt in 1..MAX_POLL_ATTEMPTS) {
                        resolvedUrl = webView.url ?: resolvedUrl
                        val rawEval = evaluateJsSuspend(webView, JS_EXTRACT_OUTER_HTML)
                        val candidate = unescapeJsEvalResult(rawEval).orEmpty()
                        val lower = candidate.take(60_000).lowercase(Locale.US)
                        val isChallenge = RadarHttpClient.CHALLENGE_MARKERS.any { lower.contains(it) }
                        if (candidate.length > 500 && !isChallenge) {
                            html = candidate
                            break
                        }
                        if (attempt < MAX_POLL_ATTEMPTS) {
                            delay(POLL_INTERVAL_MS)
                        }
                    }

                    syncCookiesToJar(resolvedUrl)
                    val latencyMs = (System.nanoTime() - startNs) / 1_000_000L
                    val bytes = html.toByteArray(Charsets.UTF_8).size

                    FetchResult(
                        url = resolvedUrl,
                        httpCode = if (html.isNotBlank()) 200 else 403,
                        bodyText = html,
                        payloadBytes = bytes,
                        latencyMs = latencyMs,
                        verdict = if (html.isNotBlank()) FetchVerdict.Ok else FetchVerdict.Challenge(empty = true),
                        engine = FetchEngine.WEBVIEW
                    )
                } finally {
                    cleanupAfterFetch(webView)
                }
            }
        }

        result ?: run {
            withContext(Dispatchers.Main.immediate) {
                reusableWebView?.let { cleanupAfterFetch(it) }
            }
            FetchResult(
                url = url,
                httpCode = null,
                bodyText = "",
                payloadBytes = 0,
                latencyMs = (System.nanoTime() - startNs) / 1_000_000L,
                verdict = FetchVerdict.NetworkError("WebViewTimeout"),
                engine = FetchEngine.WEBVIEW
            )
        }
    }

    /**
     * Syncs CookieManager cookies for BookMyShow, District, and the current URL origin
     * into RadarHttpClient's CookieJar. Returns total imported cookies from this sync.
     */
    fun syncCookiesToJar(activeUrl: String? = null): Int {
        return runCatching {
            val cm = CookieManager.getInstance()
            cm.flush()
            var imported = 0
            val origins = buildList {
                add("https://in.bookmyshow.com")
                add("https://www.district.in")
                if (!activeUrl.isNullOrBlank() && activeUrl.startsWith("http")) {
                    add(activeUrl)
                }
            }.distinct()

            for (origin in origins) {
                val rawHeader = cm.getCookie(origin)
                if (!rawHeader.isNullOrBlank()) {
                    imported += cookieJar.importBrowserCookieHeader(origin, rawHeader)
                }
            }
            imported
        }.getOrDefault(0)
    }

    suspend fun release() = fetchMutex.withLock {
        withContext(Dispatchers.Main.immediate) {
            reusableWebView?.let { wv ->
                cleanupAfterFetch(wv)
                wv.destroy()
            }
            reusableWebView = null
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun getOrCreateWebView(): WebView {
        reusableWebView?.let { return it }

        val webView = WebView(appContext).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = false
            settings.blockNetworkImage = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.userAgentString = RadarHttpClient.CHROME_ANDROID_USER_AGENT
            settings.mediaPlaybackRequiresUserGesture = true
            settings.setSupportZoom(false)
        }

        runCatching {
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(webView, true)
        }

        reusableWebView = webView
        return webView
    }

    private suspend fun loadAndWaitForPageFinished(webView: WebView, url: String) {
        withTimeoutOrNull(PAGE_LOAD_TIMEOUT_MS) {
            suspendCancellableCoroutine<Unit> { cont ->
                var resumed = false
                fun finishOnce() {
                    if (!resumed && cont.isActive) {
                        resumed = true
                        cont.resume(Unit)
                    }
                }

                webView.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                        if (finishedUrl != null && finishedUrl != "about:blank") {
                            finishOnce()
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true) {
                            finishOnce()
                        }
                    }
                }

                cont.invokeOnCancellation {
                    webView.stopLoading()
                }

                webView.loadUrl(
                    url,
                    mapOf("Accept-Language" to "en-IN,en;q=0.9")
                )
            }
        }
    }

    private suspend fun evaluateJsSuspend(webView: WebView, script: String): String? =
        suspendCancellableCoroutine { cont ->
            webView.evaluateJavascript(script) { value ->
                if (cont.isActive) {
                    cont.resume(value)
                }
            }
        }

    private fun cleanupAfterFetch(webView: WebView) {
        runCatching {
            webView.webViewClient = WebViewClient()
            webView.stopLoading()
            webView.loadUrl("about:blank")
        }
    }

    companion object {
        private const val TOTAL_TIMEOUT_MS = 25_000L
        private const val PAGE_LOAD_TIMEOUT_MS = 14_000L
        private const val MAX_POLL_ATTEMPTS = 6
        private const val POLL_INTERVAL_MS = 800L

        private const val JS_EXTRACT_INITIAL_STATE =
            "(function(){ try { return window.__INITIAL_STATE__ ? JSON.stringify(window.__INITIAL_STATE__) : null; } catch(e) { return null; } })();"

        private const val JS_EXTRACT_NEXT_DATA =
            "(function(){ try { if(window.__NEXT_DATA__) return JSON.stringify(window.__NEXT_DATA__); var el = document.getElementById('__NEXT_DATA__'); return el ? el.textContent : null; } catch(e) { return null; } })();"

        private const val JS_EXTRACT_OUTER_HTML =
            "(function(){ try { return document.documentElement ? document.documentElement.outerHTML : ''; } catch(e) { return ''; } })();"

        /**
         * CRITICAL Android WebView JSON unescaping helper.
         * WebView.evaluateJavascript("JSON.stringify(window.__INITIAL_STATE__)") returns a JS
         * string literal wrapped in outer quotes with escaped inner quotes (e.g. "{\"key\":\"val\"}")
         * or literal "null" / "undefined". This method cleanly unescapes it via JSONTokener
         * before handing the raw JSON string to BmsParser or DistrictParser.
         */
        fun unescapeJsEvalResult(rawResult: String?): String? {
            if (rawResult.isNullOrBlank()) return null
            val trimmed = rawResult.trim()
            if (trimmed == "null" || trimmed == "undefined" || trimmed == "\"\"") {
                return null
            }

            val firstPass = runCatching {
                when (val decoded = JSONTokener(trimmed).nextValue()) {
                    is String -> decoded
                    else -> trimmed
                }
            }.getOrNull() ?: return null

            val clean = firstPass.trim()
            if (clean.isEmpty() || clean == "null" || clean == "undefined") return null

            // Guard against double-encoded JSON string literals
            if (clean.startsWith("\"") && clean.endsWith("\"") && clean.length >= 2) {
                val secondPass = runCatching {
                    JSONTokener(clean).nextValue() as? String
                }.getOrNull()
                if (!secondPass.isNullOrBlank()) {
                    return secondPass
                }
            }
            return clean
        }
    }
}
