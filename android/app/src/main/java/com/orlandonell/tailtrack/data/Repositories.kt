package com.orlandonell.tailtrack.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.orlandonell.tailtrack.model.Aircraft
import com.orlandonell.tailtrack.model.Flight
import com.orlandonell.tailtrack.model.PilotProfile
import com.orlandonell.tailtrack.model.RadioStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

val AppJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; isLenient = true }

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "tailtrack_prefs")

/** Everything the user's logbook holds: completed flights, persisted as JSON rows in Room. */
class LogbookStore(private val db: TailTrackDatabase, private val scope: CoroutineScope) {
    val flights: StateFlow<List<Flight>> = db.flights().observeAll()
        .map { rows -> rows.mapNotNull { runCatching { AppJson.decodeFromString(Flight.serializer(), it.json) }.getOrNull() } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Adds or replaces a flight (landed flights are re-saved as radio log and weather arrive). */
    fun add(flight: Flight) {
        scope.launch { db.flights().upsert(FlightRow(flight.id, flight.takeoffTime ?: flight.startedTracking,
            AppJson.encodeToString(Flight.serializer(), flight))) }
    }

    fun update(flight: Flight) = add(flight)
    fun delete(id: String) { scope.launch { db.flights().delete(id) } }
    fun get(id: String): Flight? = flights.value.firstOrNull { it.id == id }

    fun attachWeather(flightId: String, departure: String?, arrival: String?) {
        val f = get(flightId) ?: return
        add(f.copy(departureMetar = departure ?: f.departureMetar, arrivalMetar = arrival ?: f.arrivalMetar))
    }

    suspend fun deleteAll() = db.flights().deleteAll()
}

/** The user's fleet of aircraft. */
class FleetStore(private val db: TailTrackDatabase, private val scope: CoroutineScope) {
    val aircraft: StateFlow<List<Aircraft>> = db.aircraft().observeAll()
        .map { rows -> rows.mapNotNull { runCatching { AppJson.decodeFromString(Aircraft.serializer(), it.json) }.getOrNull() } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    fun save(a: Aircraft) {
        scope.launch { db.aircraft().upsert(AircraftRow(a.id, a.tailNumber, AppJson.encodeToString(Aircraft.serializer(), a))) }
    }
    fun delete(id: String) { scope.launch { db.aircraft().delete(id) } }
    suspend fun deleteAll() = db.aircraft().deleteAll()
}

/** Small settings and the local pilot profile, in DataStore. */
class SettingsStore(private val context: Context, scope: CoroutineScope) {
    private val ds get() = context.dataStore

    private object K {
        val profile = stringPreferencesKey("profile")
        val termsAccepted = longPreferencesKey("terms_accepted_at")
        val accent = stringPreferencesKey("accent")
        val icon = stringPreferencesKey("app_icon")
        val zulu = booleanPreferencesKey("use_zulu")
        val traffic = booleanPreferencesKey("show_nearby_traffic")
        val satellite = booleanPreferencesKey("satellite_map")
        val proCache = stringPreferencesKey("pro_cache")
        val trialStart = longPreferencesKey("pro_trial_start")
        val streams = stringPreferencesKey("radio_streams")
        val pastPathsUsed = stringPreferencesKey("past_path_flights")
        val homeAirport = stringPreferencesKey("home_airport")
    }

    val profile: StateFlow<PilotProfile?> = ds.data.map { p ->
        p[K.profile]?.let { runCatching { AppJson.decodeFromString(PilotProfile.serializer(), it) }.getOrNull() }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    val termsAcceptedAt: Flow<Long?> = ds.data.map { it[K.termsAccepted] }
    val accent: Flow<String> = ds.data.map { it[K.accent] ?: "safetyOrange" }
    val appIcon: Flow<String> = ds.data.map { it[K.icon] ?: "paper" }
    val useZulu: Flow<Boolean> = ds.data.map { it[K.zulu] ?: false }
    val showTraffic: Flow<Boolean> = ds.data.map { it[K.traffic] ?: true }
    val satelliteMap: Flow<Boolean> = ds.data.map { it[K.satellite] ?: false }
    val proCache: Flow<Boolean> = ds.data.map { it[K.proCache] == "pro" }
    val trialStart: Flow<Long?> = ds.data.map { it[K.trialStart] }
    val homeAirport: Flow<String?> = ds.data.map { it[K.homeAirport] }
    val streams: Flow<List<RadioStream>> = ds.data.map { p ->
        p[K.streams]?.let { runCatching { AppJson.decodeFromString(ListSerializer(RadioStream.serializer()), it) }.getOrNull() } ?: emptyList()
    }

    suspend fun saveProfile(p: PilotProfile) = ds.edit { it[K.profile] = AppJson.encodeToString(PilotProfile.serializer(), p) }
    suspend fun acceptTerms() = ds.edit { it[K.termsAccepted] = System.currentTimeMillis() }
    suspend fun setAccent(id: String) = ds.edit { it[K.accent] = id }
    suspend fun setAppIcon(id: String) = ds.edit { it[K.icon] = id }
    suspend fun setZulu(v: Boolean) = ds.edit { it[K.zulu] = v }
    suspend fun setShowTraffic(v: Boolean) = ds.edit { it[K.traffic] = v }
    suspend fun setSatellite(v: Boolean) = ds.edit { it[K.satellite] = v }
    suspend fun setProCache(v: Boolean) = ds.edit { if (v) it[K.proCache] = "pro" else it.remove(K.proCache) }
    suspend fun startTrialIfNeeded() = ds.edit { if (it[K.trialStart] == null) it[K.trialStart] = System.currentTimeMillis() }
    suspend fun setHomeAirport(ident: String?) = ds.edit { if (ident == null) it.remove(K.homeAirport) else it[K.homeAirport] = ident }
    suspend fun saveStreams(list: List<RadioStream>) =
        ds.edit { it[K.streams] = AppJson.encodeToString(ListSerializer(RadioStream.serializer()), list) }

    /** Delete Account: wipes the profile and every setting; the next launch starts onboarding again. */
    suspend fun clearAll() = ds.edit { it.clear() }
}
