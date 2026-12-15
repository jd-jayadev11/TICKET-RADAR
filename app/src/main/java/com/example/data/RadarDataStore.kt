package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AlertEventType
import com.example.model.AlertHistoryItem
import com.example.model.FallbackMode
import com.example.model.MovieTarget
import com.example.model.PersistedWatchState
import com.example.model.SourcePlatform
import com.example.model.TheatreVenue
import com.example.model.WatchRules
import com.example.ui.theme.CinephileTheme
import com.example.ui.theme.ThemeMode
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.showRadarDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "show_radar_preferences"
)

data class PersistedRadarState(
    val cinephileTheme: CinephileTheme,
    val themeMode: ThemeMode,
    val isRadarArmed: Boolean,
    val movieTarget: MovieTarget,
    val watchRules: WatchRules,
    val venues: List<TheatreVenue>,
    val selectedFormatFilters: Set<String>,
    val pollIntervalSeconds: Int,
    val fallbackMode: FallbackMode,
    val enrichFromVenuePage: Boolean,
    val watchState: PersistedWatchState = PersistedWatchState(),
    val recentAlerts: List<AlertHistoryItem> = emptyList(),
    val batteryWarningDismissed: Boolean = false
)

class RadarDataStore(context: Context) {

    private val dataStore = context.applicationContext.showRadarDataStore

    private object Keys {
        val THEME = stringPreferencesKey("cinephile_theme")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val RADAR_ARMED = booleanPreferencesKey("radar_armed")
        val TARGET_RAW_INPUT = stringPreferencesKey("target_raw_input")
        val TARGET_RESOLVED_POLLING_URL = stringPreferencesKey("target_resolved_polling_url")
        val TARGET_FALLBACK_DISTRICT_URL = stringPreferencesKey("target_fallback_district_url")
        val TARGET_MOVIE_NAME = stringPreferencesKey("target_movie_name")
        val TARGET_MOVIE_SLUG = stringPreferencesKey("target_movie_slug")
        val TARGET_CITY_SLUG = stringPreferencesKey("target_city_slug")
        val TARGET_EVENT_CODE = stringPreferencesKey("target_event_code")
        val TARGET_PLATFORM = stringPreferencesKey("target_platform")
        val TARGET_DATES = stringSetPreferencesKey("target_dates")
        val TARGET_LOCKED = booleanPreferencesKey("target_locked")
        val RULE_NEW_SHOWS = booleanPreferencesKey("rule_new_shows")
        val RULE_SEATS_REOPEN = booleanPreferencesKey("rule_seats_reopen")
        val RULE_DATE_CITYWIDE = booleanPreferencesKey("rule_date_citywide")
        val FORMAT_FILTERS = stringSetPreferencesKey("format_filters")
        val POLL_INTERVAL = intPreferencesKey("poll_interval_seconds")
        val FALLBACK_MODE = stringPreferencesKey("fallback_mode")
        val ENRICH_FROM_VENUE_PAGE = booleanPreferencesKey("enrich_from_venue_page")
        val VENUES_JSON = stringPreferencesKey("venues_json")
        val BMS_WATCH_STATE_JSON = stringPreferencesKey("bms_watch_state_json")
        val RECENT_ALERTS_JSON = stringPreferencesKey("recent_alerts_json")
        val BATTERY_WARNING_DISMISSED = booleanPreferencesKey("battery_warning_dismissed")
    }

    val stateFlow: Flow<PersistedRadarState> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val savedVenues = deserializeVenues(prefs[Keys.VENUES_JSON])
            val mergedVenues = mergeWithDefaultCatalog(savedVenues)

            PersistedRadarState(
                cinephileTheme = CinephileTheme.fromId(prefs[Keys.THEME]),
                themeMode = ThemeMode.fromId(prefs[Keys.THEME_MODE]),
                isRadarArmed = prefs[Keys.RADAR_ARMED] ?: false,
                movieTarget = MovieTarget(
                    rawInput = prefs[Keys.TARGET_RAW_INPUT].orEmpty(),
                    resolvedPollingUrl = prefs[Keys.TARGET_RESOLVED_POLLING_URL].orEmpty(),
                    fallbackDistrictUrl = prefs[Keys.TARGET_FALLBACK_DISTRICT_URL].orEmpty(),
                    movieName = prefs[Keys.TARGET_MOVIE_NAME].orEmpty(),
                    movieSlug = prefs[Keys.TARGET_MOVIE_SLUG].orEmpty(),
                    citySlug = prefs[Keys.TARGET_CITY_SLUG]?.ifBlank { "chennai" } ?: "chennai",
                    eventCode = prefs[Keys.TARGET_EVENT_CODE].orEmpty(),
                    platform = SourcePlatform.fromId(prefs[Keys.TARGET_PLATFORM]),
                    selectedDateCodes = prefs[Keys.TARGET_DATES] ?: emptySet(),
                    isTargetLocked = prefs[Keys.TARGET_LOCKED] ?: false
                ),
                watchRules = WatchRules(
                    newShowsAdded = prefs[Keys.RULE_NEW_SHOWS] ?: true,
                    soldOutSeatsReopen = prefs[Keys.RULE_SEATS_REOPEN] ?: true,
                    dateOpensCitywide = prefs[Keys.RULE_DATE_CITYWIDE] ?: true
                ),
                venues = mergedVenues,
                selectedFormatFilters = prefs[Keys.FORMAT_FILTERS]
                    ?.takeIf { it.isNotEmpty() }
                    ?: setOf(ChennaiVenueCatalog.ALL_SCREENS_FILTER),
                pollIntervalSeconds = (prefs[Keys.POLL_INTERVAL] ?: 30).coerceIn(30, 120),
                fallbackMode = FallbackMode.fromId(prefs[Keys.FALLBACK_MODE]),
                enrichFromVenuePage = prefs[Keys.ENRICH_FROM_VENUE_PAGE] ?: true,
                watchState = deserializeWatchState(prefs[Keys.BMS_WATCH_STATE_JSON]),
                recentAlerts = deserializeRecentAlerts(prefs[Keys.RECENT_ALERTS_JSON]),
                batteryWarningDismissed = prefs[Keys.BATTERY_WARNING_DISMISSED] ?: false
            )
        }

    suspend fun saveTheme(theme: CinephileTheme) {
        dataStore.edit { it[Keys.THEME] = theme.id }
    }

    suspend fun saveThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = mode.id }
    }

    suspend fun saveRadarArmed(armed: Boolean) {
        dataStore.edit { it[Keys.RADAR_ARMED] = armed }
    }

    suspend fun saveMovieTarget(target: MovieTarget) {
        dataStore.edit { prefs ->
            prefs[Keys.TARGET_RAW_INPUT] = target.rawInput
            prefs[Keys.TARGET_RESOLVED_POLLING_URL] = target.resolvedPollingUrl
            prefs[Keys.TARGET_FALLBACK_DISTRICT_URL] = target.fallbackDistrictUrl
            prefs[Keys.TARGET_MOVIE_NAME] = target.movieName
            prefs[Keys.TARGET_MOVIE_SLUG] = target.movieSlug
            prefs[Keys.TARGET_CITY_SLUG] = target.citySlug
            prefs[Keys.TARGET_EVENT_CODE] = target.eventCode
            prefs[Keys.TARGET_PLATFORM] = target.platform.id
            prefs[Keys.TARGET_DATES] = target.selectedDateCodes
            prefs[Keys.TARGET_LOCKED] = target.isTargetLocked
        }
    }

    suspend fun saveWatchRules(rules: WatchRules) {
        dataStore.edit { prefs ->
            prefs[Keys.RULE_NEW_SHOWS] = rules.newShowsAdded
            prefs[Keys.RULE_SEATS_REOPEN] = rules.soldOutSeatsReopen
            prefs[Keys.RULE_DATE_CITYWIDE] = rules.dateOpensCitywide
        }
    }

    suspend fun saveFormatFilters(filters: Set<String>) {
        dataStore.edit { it[Keys.FORMAT_FILTERS] = filters }
    }

    suspend fun savePollInterval(seconds: Int) {
        dataStore.edit { it[Keys.POLL_INTERVAL] = seconds.coerceIn(30, 120) }
    }

    suspend fun saveFallbackMode(mode: FallbackMode) {
        dataStore.edit { it[Keys.FALLBACK_MODE] = mode.id }
    }

    suspend fun saveEnrichFromVenuePage(enabled: Boolean) {
        dataStore.edit { it[Keys.ENRICH_FROM_VENUE_PAGE] = enabled }
    }

    suspend fun saveVenues(venues: List<TheatreVenue>) {
        dataStore.edit { it[Keys.VENUES_JSON] = serializeVenues(venues) }
    }

    suspend fun saveWatchState(state: PersistedWatchState) {
        dataStore.edit { it[Keys.BMS_WATCH_STATE_JSON] = serializeWatchState(state) }
    }

    suspend fun saveRecentAlerts(alerts: List<AlertHistoryItem>) {
        dataStore.edit { it[Keys.RECENT_ALERTS_JSON] = serializeRecentAlerts(alerts.take(20)) }
    }

    suspend fun resetAlertMemory() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.BMS_WATCH_STATE_JSON)
            prefs.remove(Keys.RECENT_ALERTS_JSON)
        }
    }

    suspend fun saveBatteryWarningDismissed(dismissed: Boolean) {
        dataStore.edit { it[Keys.BATTERY_WARNING_DISMISSED] = dismissed }
    }

    private fun mergeWithDefaultCatalog(saved: List<TheatreVenue>?): List<TheatreVenue> {
        val defaults = ChennaiVenueCatalog.defaultVenues()
        if (saved.isNullOrEmpty()) return defaults

        val savedById = saved.associateBy { it.id }
        val mergedDefaults = defaults.map { defaultVenue ->
            val persisted = savedById[defaultVenue.id]
            if (persisted != null) {
                defaultVenue.copy(
                    isFavorite = persisted.isFavorite,
                    isSelected = persisted.isSelected,
                    customScreenKeywords = persisted.customScreenKeywords,
                    customUrl = persisted.customUrl
                )
            } else {
                defaultVenue
            }
        }
        val defaultIds = defaults.mapTo(HashSet()) { it.id }
        val customVenues = saved.filter { it.id !in defaultIds }
        return mergedDefaults + customVenues
    }

    private fun serializeVenues(venues: List<TheatreVenue>): String {
        val array = JSONArray()
        venues.forEach { venue ->
            val tagsArray = JSONArray()
            venue.tags.forEach { tagsArray.put(it) }
            val obj = JSONObject().apply {
                put("id", venue.id)
                put("name", venue.name)
                put("area", venue.area)
                put("bmsCode", venue.bmsCode)
                put("districtCode", venue.districtCode)
                put("tags", tagsArray)
                put("customUrl", venue.customUrl)
                put("customScreenKeywords", venue.customScreenKeywords)
                put("isFavorite", venue.isFavorite)
                put("isSelected", venue.isSelected)
                put("isCustom", venue.isCustom)
            }
            array.put(obj)
        }
        return array.toString()
    }

    private fun deserializeVenues(json: String?): List<TheatreVenue>? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            val array = JSONArray(json)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val tagsJson = obj.optJSONArray("tags")
                    val tags = if (tagsJson != null) {
                        List(tagsJson.length()) { idx -> tagsJson.optString(idx) }
                            .filter { it.isNotBlank() }
                    } else {
                        emptyList()
                    }
                    add(
                        TheatreVenue(
                            id = obj.getString("id"),
                            name = obj.getString("name"),
                            area = obj.optString("area", "Chennai"),
                            bmsCode = obj.optString("bmsCode", ""),
                            districtCode = obj.optString("districtCode", ""),
                            tags = tags,
                            customUrl = obj.optString("customUrl", ""),
                            customScreenKeywords = obj.optString("customScreenKeywords", ""),
                            isFavorite = obj.optBoolean("isFavorite", false),
                            isSelected = obj.optBoolean("isSelected", false),
                            isCustom = obj.optBoolean("isCustom", false)
                        )
                    )
                }
            }
        }.getOrNull()
    }

    companion object {
        fun serializeWatchState(state: PersistedWatchState): String {
            val showsObj = JSONObject()
            state.knownShowStatuses.forEach { (key, status) ->
                showsObj.put(key, status)
            }
            val datesArr = JSONArray()
            state.knownOpenDates.sorted().forEach { datesArr.put(it) }
            val mutedArr = JSONArray()
            state.mutedShowKeys.sorted().forEach { mutedArr.put(it) }
            return JSONObject().apply {
                put("eventCode", state.eventCode)
                put("knownShowStatuses", showsObj)
                put("knownOpenDates", datesArr)
                put("mutedShowKeys", mutedArr)
                put("updatedAtEpochMs", state.updatedAtEpochMs)
            }.toString()
        }

        fun deserializeWatchState(json: String?): PersistedWatchState {
            if (json.isNullOrBlank()) return PersistedWatchState()
            return runCatching {
                val root = JSONObject(json)
                val eventCode = root.optString("eventCode", "")
                val showsObj = root.optJSONObject("knownShowStatuses")
                val showMap = LinkedHashMap<String, String>()
                if (showsObj != null) {
                    val keys = showsObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        showMap[k] = showsObj.optString(k, "")
                    }
                }
                val datesArr = root.optJSONArray("knownOpenDates")
                val openDates = LinkedHashSet<String>()
                if (datesArr != null) {
                    for (i in 0 until datesArr.length()) {
                        val d = datesArr.optString(i).trim()
                        if (d.isNotEmpty()) openDates.add(d)
                    }
                }
                val mutedArr = root.optJSONArray("mutedShowKeys")
                val mutedKeys = LinkedHashSet<String>()
                if (mutedArr != null) {
                    for (i in 0 until mutedArr.length()) {
                        val mk = mutedArr.optString(i).trim()
                        if (mk.isNotEmpty()) mutedKeys.add(mk)
                    }
                }
                PersistedWatchState(
                    eventCode = eventCode,
                    knownShowStatuses = showMap,
                    knownOpenDates = openDates,
                    mutedShowKeys = mutedKeys,
                    updatedAtEpochMs = root.optLong("updatedAtEpochMs", 0L)
                )
            }.getOrElse { PersistedWatchState() }
        }

        fun serializeRecentAlerts(alerts: List<AlertHistoryItem>): String {
            val arr = JSONArray()
            alerts.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("timestampLabel", item.timestampLabel)
                        put("eventType", item.eventType.name)
                        put("title", item.title)
                        put("subtitle", item.subtitle)
                        put("statusDot", item.statusDot)
                        put("bookUrl", item.bookUrl)
                        put("showKey", item.showKey)
                    }
                )
            }
            return arr.toString()
        }

        fun deserializeRecentAlerts(json: String?): List<AlertHistoryItem> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(json)
                buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val typeName = obj.optString("eventType", AlertEventType.NEW_SHOW.name)
                        val type = AlertEventType.entries.firstOrNull { it.name == typeName }
                            ?: AlertEventType.NEW_SHOW
                        add(
                            AlertHistoryItem(
                                id = obj.optString("id"),
                                timestampLabel = obj.optString("timestampLabel"),
                                eventType = type,
                                title = obj.optString("title"),
                                subtitle = obj.optString("subtitle"),
                                statusDot = obj.optString("statusDot", "\uD83D\uDFE2"),
                                bookUrl = obj.optString("bookUrl"),
                                showKey = obj.optString("showKey")
                            )
                        )
                    }
                }
            }.getOrElse { emptyList() }
        }
    }
}
