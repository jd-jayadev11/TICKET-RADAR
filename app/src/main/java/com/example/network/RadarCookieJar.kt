package com.example.network

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Thread-safe OkHttp CookieJar that supports two-way cookie syncing from Android's
 * WebView CookieManager (specifically cf_clearance and BMS/District session cookies)
 * so subsequent fast OkHttp polls pass Cloudflare natively without needing WebView.
 */
class RadarCookieJar : CookieJar {

    private val cookieStore = ConcurrentHashMap<String, ConcurrentHashMap<String, Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val now = System.currentTimeMillis()
        for (cookie in cookies) {
            val domainKey = normalizeDomainKey(cookie.domain.ifBlank { url.host })
            val bucket = cookieStore.getOrPut(domainKey) { ConcurrentHashMap() }
            if (cookie.expiresAt <= now) {
                bucket.remove(cookie.name)
            } else {
                bucket[cookie.name] = cookie
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val host = url.host.lowercase(Locale.US)
        val matched = LinkedHashMap<String, Cookie>()

        for ((domainKey, bucket) in cookieStore) {
            if (!domainMatches(host, domainKey)) continue
            val iterator = bucket.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                val cookie = entry.value
                if (cookie.expiresAt <= now) {
                    iterator.remove()
                } else {
                    matched[cookie.name] = cookie
                }
            }
        }
        return matched.values.toList()
    }

    /**
     * Parses a raw Cookie header string from android.webkit.CookieManager.getCookie(originUrl),
     * e.g. "cf_clearance=xyz; bms_sid=123", and imports all cookies into this OkHttp CookieJar.
     * Returns the number of cookies imported.
     */
    fun importBrowserCookieHeader(originUrl: String, rawCookieHeader: String?): Int {
        if (rawCookieHeader.isNullOrBlank()) return 0
        val httpUrl = originUrl.toHttpUrlOrNull() ?: return 0
        val domainKey = extractRegistrableDomain(httpUrl.host)
        val bucket = cookieStore.getOrPut(domainKey) { ConcurrentHashMap() }
        val expiresAt = System.currentTimeMillis() + DEFAULT_IMPORTED_TTL_MS

        var imported = 0
        val pairs = rawCookieHeader.split(';')
        for (pair in pairs) {
            val trimmed = pair.trim()
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx <= 0) continue
            val name = trimmed.substring(0, eqIdx).trim()
            val value = trimmed.substring(eqIdx + 1).trim()
            if (name.isEmpty()) continue

            val cookie = runCatching {
                Cookie.Builder()
                    .name(name)
                    .value(value)
                    .domain(domainKey)
                    .path("/")
                    .expiresAt(expiresAt)
                    .apply { if (httpUrl.isHttps) secure() }
                    .build()
            }.getOrNull() ?: continue

            bucket[name] = cookie
            imported++
        }
        return imported
    }

    fun totalCookieCount(): Int = cookieStore.values.sumOf { it.size }

    fun hasCookie(domainHint: String, cookieName: String): Boolean {
        val domainKey = normalizeDomainKey(domainHint)
        return cookieStore.entries.any { (key, bucket) ->
            domainMatches(domainKey, key) && bucket.containsKey(cookieName)
        }
    }

    fun clear() {
        cookieStore.clear()
    }

    private fun normalizeDomainKey(rawDomain: String): String =
        rawDomain.trim().trimStart('.').lowercase(Locale.US)

    private fun extractRegistrableDomain(host: String): String {
        val lower = host.lowercase(Locale.US)
        return when {
            lower.endsWith("bookmyshow.com") -> "bookmyshow.com"
            lower.endsWith("district.in") -> "district.in"
            else -> lower
        }
    }

    private fun domainMatches(host: String, domainKey: String): Boolean =
        host == domainKey || host.endsWith(".$domainKey")

    companion object {
        private const val DEFAULT_IMPORTED_TTL_MS = 12L * 60L * 60L * 1000L
    }
}
