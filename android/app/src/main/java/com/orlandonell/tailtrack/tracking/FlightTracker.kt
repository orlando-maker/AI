package com.orlandonell.tailtrack.tracking

import com.orlandonell.tailtrack.data.AdsbClient
import com.orlandonell.tailtrack.data.AppLog
import com.orlandonell.tailtrack.data.AdsbSnapshot
import com.orlandonell.tailtrack.data.AirportStore
import com.orlandonell.tailtrack.data.AtisReport
import com.orlandonell.tailtrack.data.AtisService
import com.orlandonell.tailtrack.data.LogbookStore
import com.orlandonell.tailtrack.data.NearbyAircraft
import com.orlandonell.tailtrack.data.WeatherService
import com.orlandonell.tailtrack.domain.FieldContext
import com.orlandonell.tailtrack.domain.FlightPhaseDetector
import com.orlandonell.tailtrack.domain.FlightSegmenter
import com.orlandonell.tailtrack.domain.Format
import com.orlandonell.tailtrack.domain.GreatCircle
import com.orlandonell.tailtrack.domain.NNumber
import com.orlandonell.tailtrack.domain.PositionSample
import com.orlandonell.tailtrack.model.Aircraft
import com.orlandonell.tailtrack.model.Airport
import com.orlandonell.tailtrack.model.Flight
import com.orlandonell.tailtrack.model.LatLon
import com.orlandonell.tailtrack.model.RadioLogEntry
import com.orlandonell.tailtrack.model.Squawk
import com.orlandonell.tailtrack.model.TrackPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
enum class Phase(val label: String) {
    IDLE("Idle"), SEARCHING("Looking for aircraft"), PREFLIGHT("On ground"),
    ENROUTE("En route"), ARRIVED("Arrived"), SIGNAL_LOST("Signal lost"),
}

/** What a landing changed, kept so a touch-and-go can put it back. */
@Serializable
data class PreLandingState(val destination: Airport?, val notes: String, val plannedDestinationIdent: String?)

/** Hooks the Android side (service, notifications) implements. */
interface TrackerHooks {
    fun notify(title: String, body: String)
    fun trackingStarted()
    fun trackingEnded()
}

/** Everything the UI observes about the flight in progress. */
data class TrackerState(
    val phase: Phase = Phase.IDLE,
    val flight: Flight? = null,
    val latest: AdsbSnapshot? = null,
    val statusDetail: String = "",
    val aircraft: Aircraft? = null,
    val targetCallsign: String? = null,
    val nearbyTraffic: List<NearbyAircraft> = emptyList(),
    val visitedViaIdents: Set<String> = emptySet(),
    /** Bumped on every update so the UI recomputes ETA text. */
    val updatedAt: Long = 0,
) {
    val isActive get() = phase != Phase.IDLE

    val routeTotalNM: Double? get() = flight?.routeDistanceNM

    val remainingNM: Double?
        get() {
            val dest = flight?.destination ?: return null
            val l = latest ?: return null
            val here = LatLon(l.latitude, l.longitude)
            val pending = (flight?.via ?: emptyList()).filter { it.ident !in visitedViaIdents }
            val stops = pending + dest
            var total = GreatCircle.distanceNM(here, stops[0].coordinate)
            for (i in 1 until stops.size) total += GreatCircle.distanceNM(stops[i - 1].coordinate, stops[i].coordinate)
            return total
        }

    /** 0…1 along the planned route. */
    val progress: Double?
        get() {
            if (phase == Phase.ARRIVED) return 1.0
            val total = routeTotalNM?.takeIf { it > 0 } ?: return null
            val remaining = remainingNM ?: return null
            return (1 - remaining / total).coerceIn(0.0, 1.0)
        }

    val eteSeconds: Double?
        get() {
            if (phase != Phase.ENROUTE) return null
            val remaining = remainingNM ?: return null
            val gs = latest?.groundSpeedKt ?: 0.0
            val speed = if (gs > 40) gs else (aircraft?.cruiseSpeedKt ?: 0.0)
            if (speed <= 10) return null
            return remaining / speed * 3600
        }

    val etaMs: Long? get() = eteSeconds?.let { System.currentTimeMillis() + (it * 1000).toLong() }
    val contactAgeSeconds: Double? get() = latest?.let { (System.currentTimeMillis() - it.fetchedAt) / 1000.0 + it.positionAgeSeconds }
}

/**
 * Live flight-following engine. Polls the open ADS-B networks for one aircraft,
 * detects takeoff and landing, records the flown track and exposes progress numbers.
 * Mirrors the iOS FlightTracker, including mid-flight backfill and catch-up.
 */
class FlightTracker(
    private val scope: CoroutineScope,
    private val client: AdsbClient,
    private val airports: AirportStore,
    private val logbook: LogbookStore,
    private val activeStore: ActiveFlightFile,
    private val trafficEnabled: () -> Boolean,
    private val atis: AtisService = AtisService(),
    private val weather: WeatherService = WeatherService(),
) {
    var hooks: TrackerHooks? = null

    private val _state = MutableStateFlow(TrackerState())
    val state: StateFlow<TrackerState> = _state.asStateFlow()
    private val s get() = _state.value

    private var pollJob: Job? = null
    private var discoveredHex: String? = null
    private var detector = FlightPhaseDetector()
    private var preLanding: PreLandingState? = null
    private var lastPersisted = 0L
    private var lastRecordedPointTime: Long? = null
    private var didBackfillHistory = false
    private var backfillAttempts = 0
    private var lastTrafficFetch = 0L
    private var lastSquawk: String? = null
    private var pendingSquawk: String? = null
    private var pendingSquawkReports = 0
    private var loggedArrivalAtis = false
    private var isCatchingUp = false

    private fun update(block: TrackerState.() -> TrackerState) { _state.value = s.block().copy(updatedAt = System.currentTimeMillis()) }
    private fun updateFlight(block: (Flight) -> Flight) { s.flight?.let { f -> update { copy(flight = block(f)) } } }

    companion object {
        private const val POST_LANDING_WATCH = 10 * 60_000L
        private const val RESUME_WINDOW = 20 * 3_600_000L
        private const val BACKFILL_LOOKBACK = 24 * 3_600_000L

        private val iataToIcao = mapOf(
            "AA" to "AAL", "DL" to "DAL", "UA" to "UAL", "WN" to "SWA", "B6" to "JBU",
            "AS" to "ASA", "NK" to "NKS", "F9" to "FFT", "HA" to "HAL", "G4" to "AAY",
            "SY" to "SCX", "AC" to "ACA", "WS" to "WJA", "AM" to "AMX", "AV" to "AVA",
            "CM" to "CMP", "BA" to "BAW", "VS" to "VIR", "LH" to "DLH", "AF" to "AFR",
            "KL" to "KLM", "IB" to "IBE", "AY" to "FIN", "EI" to "EIN", "TK" to "THY",
            "EK" to "UAE", "QR" to "QTR", "QF" to "QFA", "NZ" to "ANZ", "SQ" to "SIA",
            "CX" to "CPA", "JL" to "JAL", "NH" to "ANA", "KE" to "KAL", "OZ" to "AAR",
        )

        /** "AA776" → "AAL776" so users needn't know the ICAO prefix. */
        fun normalizeCallsign(raw: String): String {
            val s = raw.uppercase().replace(" ", "")
            if (s.length < 3) return s
            val icao = iataToIcao[s.take(2)]
            return if (icao != null && s[2].isDigit()) icao + s.drop(2) else s
        }
    }

    val isActive get() = s.isActive

    // region Control

    private fun resetForNewFlight() {
        pollJob?.cancel()
        detector = FlightPhaseDetector()
        preLanding = null
        lastRecordedPointTime = null
        didBackfillHistory = false
        backfillAttempts = 0
        lastTrafficFetch = 0
        lastSquawk = null; pendingSquawk = null; pendingSquawkReports = 0; loggedArrivalAtis = false
    }

    fun start(aircraft: Aircraft, departure: Airport?, destination: Airport?, via: List<Airport> = emptyList()) {
        resetForNewFlight()
        discoveredHex = aircraft.resolvedHex
        val flight = Flight(
            tailNumber = NNumber.normalize(aircraft.tailNumber), typeCode = aircraft.typeCode, icaoHex = discoveredHex,
            departure = departure, destination = destination, via = via.ifEmpty { null },
            startedTracking = System.currentTimeMillis(),
        )
        _state.value = TrackerState(Phase.SEARCHING, flight, null, "Contacting ADS-B networks…", aircraft, null)
        AppLog.log("tracker", "started tracking (personal aircraft)")
        begin()
    }

    /** Crew mode: follow an airline flight by callsign or flight number. */
    fun startCrewFlight(callsign: String, departure: Airport?, destination: Airport?) {
        resetForNewFlight()
        val normalized = normalizeCallsign(callsign)
        discoveredHex = null
        val flight = Flight(tailNumber = normalized, departure = departure, destination = destination,
            startedTracking = System.currentTimeMillis())
        _state.value = TrackerState(Phase.SEARCHING, flight, null, "Contacting ADS-B networks…", null, normalized)
        AppLog.log("tracker", "started tracking (crew mode)")
        begin()
    }

    private fun begin() {
        resetRadioLog()
        persistActiveFlight(force = true)
        hooks?.trackingStarted()
        pollJob = scope.launch { runPollLoop() }
    }

    /** User-initiated stop. Saves the flight if it captured a takeoff. */
    fun endTracking() {
        pollJob?.cancel()
        s.flight?.let { f ->
            if (f.isMeaningful) {
                val saved = if (f.landingTime == null) f.copy(landingTime = f.track.lastOrNull()?.time ?: System.currentTimeMillis()) else f
                logbook.add(saved)
                captureWeather(saved)
            }
        }
        reset()
    }

    /** Dismisses the arrival summary card. */
    fun reset() {
        pollJob?.cancel()
        activeStore.clear()
        detector = FlightPhaseDetector()
        preLanding = null
        _state.value = TrackerState()
        hooks?.trackingEnded()
    }

    // endregion

    // region Poll loop

    private suspend fun runPollLoop() {
        while (scope.isActive && pollJob?.isActive != false) {
            if (s.phase == Phase.ARRIVED && !isWithinPostLandingWatch(System.currentTimeMillis())) {
                activeStore.clear()
                hooks?.trackingEnded()
                break
            }
            poll()
            if (s.phase == Phase.SIGNAL_LOST || s.phase == Phase.IDLE) break
            delay(when (s.phase) { Phase.SEARCHING -> 5_000L; Phase.ENROUTE -> 8_000L; else -> 15_000L })
        }
    }

    private suspend fun poll() {
        if (s.aircraft == null && s.targetCallsign == null) return
        try {
            val snap = client.snapshot(discoveredHex, s.aircraft?.let { NNumber.normalize(it.tailNumber) }, s.targetCallsign)
            if (snap != null) {
                handle(snap)
                backfillHistoryIfNeeded()
            } else handleNotSeen()
            refreshNearbyTraffic()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.log("tracker", "poll failed: ${e.message}")
            update { copy(statusDetail = e.message ?: "Network error") }
        }
    }

    private suspend fun refreshNearbyTraffic() {
        val latest = s.latest
        if (!trafficEnabled() || !s.isActive || latest == null) {
            if (s.nearbyTraffic.isNotEmpty()) update { copy(nearbyTraffic = emptyList()) }
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastTrafficFetch < 20_000) return
        lastTrafficFetch = now
        val traffic = client.nearbyAircraft(latest.latitude, latest.longitude, 30.0, discoveredHex ?: latest.hex)
        if (s.isActive) update { copy(nearbyTraffic = traffic) }
    }

    /** Joining a flight already in the air: pull the earlier part from trace data and put it in front. */
    private suspend fun backfillHistoryIfNeeded() {
        val hex = discoveredHex
        if (didBackfillHistory || !detector.hasFlown || hex.isNullOrEmpty()) return
        backfillAttempts += 1
        val since = (s.flight?.startedTracking ?: System.currentTimeMillis()) - BACKFILL_LOOKBACK
        val history = client.trackSince(hex, since)
        if (history.isEmpty()) { if (backfillAttempts >= 4) didBackfillHistory = true; return }
        didBackfillHistory = true
        AppLog.log("tracker", "backfill loaded ${history.size} earlier positions")
        val flight = s.flight ?: return

        val thisFlight = FlightSegmenter.currentFlight(history)
        val cutoff = flight.track.firstOrNull()?.time ?: System.currentTimeMillis()
        var older = thisFlight.filter { it.time < cutoff }
        if (older.size <= 1) return
        older = FlightSegmenter.thinned(older)

        var updated = flight.copy(track = older + flight.track)
        val first = older.first()
        if (first.onGround && older.any { FlightSegmenter.isAirborne(it) }) {
            updated = updated.copy(takeoffTime = older.first { FlightSegmenter.isAirborne(it) }.time)
        } else {
            val note = "Tracking joined mid-flight; the path before ${Format.clockTime(first.time, false)} wasn't available."
            updated = updated.copy(
                takeoffTime = minOf(updated.takeoffTime ?: first.time, first.time),
                notes = if (updated.notes.contains(note)) updated.notes else if (updated.notes.isEmpty()) note else updated.notes + "\n" + note,
            )
        }
        update { copy(flight = updated, statusDetail = "Live · earlier part of the flight loaded") }
        autoFillDeparture()
        persistActiveFlight(force = true)
    }

    private fun toSample(snap: AdsbSnapshot) = PositionSample(
        positionTime = snap.fetchedAt - (snap.positionAgeSeconds * 1000).toLong(), receivedAt = snap.fetchedAt,
        latitude = snap.latitude, longitude = snap.longitude, baroAltitudeFt = snap.baroAltitudeFt,
        geoAltitudeFt = snap.geoAltitudeFt, groundSpeedKt = snap.groundSpeedKt,
        verticalRateFpm = snap.verticalRateFpm, onGround = snap.onGround,
    )

    private fun handle(snap: AdsbSnapshot) {
        if (discoveredHex.isNullOrEmpty()) {
            discoveredHex = snap.hex
            updateFlight { it.copy(icaoHex = snap.hex) }
        }
        if (s.flight?.typeCode.isNullOrEmpty() && snap.typeCode != null) updateFlight { it.copy(typeCode = snap.typeCode) }

        val sample = toSample(snap)
        if (!detector.isFresh(sample) || sample.positionTime <= (detector.lastFreshPosition ?: Long.MIN_VALUE)) {
            handleNotSeen(snap); return
        }
        update { copy(latest = snap) }
        if (s.flight?.firstContact == null) updateFlight { it.copy(firstContact = snap.fetchedAt) }
        trackSquawk(snap)

        val remaining = s.remainingNM
        val dest = s.flight?.destination
        if (s.phase == Phase.ENROUTE && !loggedArrivalAtis && remaining != null && remaining < 40 && dest != null) {
            loggedArrivalAtis = true
            logAtis(dest.ident, arriving = true)
        }

        s.flight?.via?.takeIf { it.isNotEmpty() }?.let { via ->
            val here = LatLon(snap.latitude, snap.longitude)
            val visited = s.visitedViaIdents.toMutableSet()
            for (stop in via) if (stop.ident !in visited && GreatCircle.distanceNM(here, stop.coordinate) < 3) visited += stop.ident
            if (visited != s.visitedViaIdents) update { copy(visitedViaIdents = visited) }
        }

        val context = fieldContext(sample.latitude, sample.longitude)
        val classification = FlightPhaseDetector.classify(sample, context)
        val events = detector.ingest(sample, context)
        record(snap, sample.positionTime, classification == FlightPhaseDetector.Classification.GROUND ||
            (classification == FlightPhaseDetector.Classification.UNCLEAR &&
                (detector.mode == FlightPhaseDetector.Mode.WAITING || detector.mode == FlightPhaseDetector.Mode.LANDED)))
        updatePhase(snap.source)
        apply(events)
        persistActiveFlight()
    }

    private fun handleNotSeen(stale: AdsbSnapshot? = null) {
        val now = stale?.fetchedAt ?: System.currentTimeMillis()
        when (s.phase) {
            Phase.SEARCHING -> update {
                copy(statusDetail = if (stale != null) "Only an old position so far (${Format.age(stale.positionAgeSeconds)} old) — waiting for a live one."
                else "Not broadcasting yet — waiting for the transponder to come alive.")
            }
            Phase.PREFLIGHT, Phase.ENROUTE -> {
                val ago = detector.lastFreshPosition?.let { (now - it) / 1000.0 } ?: 0.0
                update { copy(statusDetail = "Signal lost · last contact ${Format.age(ago)}") }
                apply(detector.noContact(now))
            }
            else -> {}
        }
        persistActiveFlight()
    }

    private fun fieldContext(lat: Double, lon: Double): FieldContext {
        val here = LatLon(lat, lon)
        val landing = airports.nearest(here, 2.5)
        val local = airports.nearest(here, 10.0)
        return FieldContext(
            nearbyFieldElevationFt = landing?.elevationFt?.toDouble(),
            referenceElevationFt = (local?.elevationFt ?: s.flight?.departure?.elevationFt)?.toDouble(),
        )
    }

    private fun updatePhase(source: String) {
        val before = s.phase
        try { applyMode(source) } finally { if (s.phase != before) AppLog.log("tracker", "phase ${before.name} → ${s.phase.name}") }
    }

    private fun applyMode(source: String) {
        when (detector.mode) {
            FlightPhaseDetector.Mode.WAITING -> update { copy(phase = Phase.PREFLIGHT, statusDetail = "On ground via $source") }
            FlightPhaseDetector.Mode.AIRBORNE -> update { copy(phase = Phase.ENROUTE, statusDetail = "Live via $source") }
            FlightPhaseDetector.Mode.ROLLOUT -> update { copy(phase = Phase.ENROUTE, statusDetail = "Rolling out…") }
            FlightPhaseDetector.Mode.LANDED -> update { copy(phase = Phase.ARRIVED) }
        }
    }

    private fun apply(events: List<FlightPhaseDetector.Event>) {
        for (event in events) when (event) {
            is FlightPhaseDetector.Event.Takeoff -> {
                if (s.flight?.takeoffTime == null) updateFlight { it.copy(takeoffTime = event.at) }
                autoFillDeparture()
            }
            is FlightPhaseDetector.Event.TouchAndGo -> update { copy(statusDetail = "Touch-and-go · landing ${detector.landingCount}") }
            is FlightPhaseDetector.Event.Landed -> declareLanding(event.at, LatLon(event.latitude, event.longitude))
            is FlightPhaseDetector.Event.ResumedAfterLanding -> resumeAfterLanding()
            is FlightPhaseDetector.Event.SignalLost -> resolveSignalLoss()
        }
    }

    private fun resolveSignalLoss() {
        val last = s.flight?.track?.lastOrNull() ?: return endDueToSignalLoss()
        val field = airports.nearest(last.coordinate, 3.0)
        val lowAtField = last.altitudeFt?.let { alt -> field?.let { alt < (it.elevationFt ?: 0) + 1200 } } ?: false
        if (last.onGround || lowAtField) {
            detector.markLanded(last.time)
            declareLanding(last.time, last.coordinate)
        } else endDueToSignalLoss()
    }

    private fun isWithinPostLandingWatch(time: Long): Boolean {
        val landedAt = detector.landedAt ?: return false
        return time - landedAt < POST_LANDING_WATCH
    }

    private fun record(snap: AdsbSnapshot, time: Long, onGround: Boolean) {
        val last = lastRecordedPointTime
        if (last != null && time - last < 2000) return
        lastRecordedPointTime = time
        val point = TrackPoint(time, snap.latitude, snap.longitude,
            snap.baroAltitudeFt ?: if (onGround) null else snap.geoAltitudeFt,
            snap.groundSpeedKt, snap.trackDeg, snap.verticalRateFpm, onGround)
        updateFlight { it.copy(track = it.track + point) }
    }

    private fun autoFillDeparture() {
        val f = s.flight ?: return
        if (f.departure != null) return
        val first = f.track.firstOrNull() ?: return
        airports.nearest(first.coordinate)?.let { a -> updateFlight { it.copy(departure = a) } }
    }

    private fun declareLanding(time: Long, coordinate: LatLon) {
        val f = s.flight ?: return
        preLanding = PreLandingState(f.destination, f.notes, f.plannedDestinationIdent)
        var updated = f.copy(landingTime = time)
        val actual = airports.nearest(coordinate)
        if (actual != null) {
            val planned = updated.destination
            if (planned != null) {
                if (planned.ident != actual.ident) {
                    val note = if (updated.via?.any { it.ident == actual.ident } == true)
                        "Landed at planned stop ${actual.ident}, en route to ${planned.ident}."
                    else "Landed at ${actual.ident} (planned ${planned.ident})."
                    updated = updated.copy(plannedDestinationIdent = planned.ident, notes = note, destination = actual)
                }
            } else updated = updated.copy(destination = actual)
        }
        AppLog.log("tracker", "landing declared (${detector.landingCount} touchdowns)")
        update { copy(flight = updated, phase = Phase.ARRIVED, statusDetail = "Landed") }
        if (updated.isMeaningful) { logbook.add(updated); captureWeather(updated) }
        persistActiveFlight(force = true)
        hooks?.notify("Landed", "${updated.tailNumber} landed${updated.destination?.let { " at ${it.ident}" } ?: ""}.")
    }

    private fun resumeAfterLanding() {
        preLanding?.let { p ->
            updateFlight { it.copy(destination = p.destination, notes = p.notes, plannedDestinationIdent = p.plannedDestinationIdent) }
        }
        preLanding = null
        updateFlight { it.copy(landingTime = null) }
        update { copy(phase = Phase.ENROUTE, statusDetail = "Off again · landing ${detector.landingCount} logged") }
        persistActiveFlight(force = true)
    }

    // endregion

    // region Radio log

    fun logRadio(kind: RadioLogEntry.Kind, text: String, detail: String? = null) {
        appendRadio(RadioLogEntry(time = System.currentTimeMillis(), kind = kind, text = text, detail = detail))
        if (kind == RadioLogEntry.Kind.SQUAWK) { lastSquawk = text.filter { it.isDigit() }; pendingSquawk = null }
    }

    fun deleteRadioEntry(id: String) {
        updateFlight { f -> f.copy(radioLog = f.radioLog?.filterNot { it.id == id }) }
        persistIfLanded()
    }

    private fun resetRadioLog() {
        s.flight?.departure?.let { logAtis(it.ident, arriving = false) }
    }

    private fun appendRadio(entry: RadioLogEntry) {
        var e = entry
        val latest = s.latest
        if (e.latitude == null && latest != null) e = e.copy(latitude = latest.latitude, longitude = latest.longitude, altitudeFt = latest.baroAltitudeFt)
        updateFlight { it.copy(radioLog = (it.radioLog ?: emptyList()) + e) }
        persistIfLanded()
    }

    private fun persistIfLanded() {
        if (s.phase != Phase.ARRIVED && s.phase != Phase.SIGNAL_LOST) return
        s.flight?.takeIf { it.isMeaningful }?.let { logbook.add(it) }
    }

    /** Logs the transponder code once two reports in a row agree. */
    private fun trackSquawk(snap: AdsbSnapshot) {
        val code = snap.squawk?.trim() ?: return
        if (!Squawk.isValid(code)) return
        if (code == lastSquawk) { pendingSquawk = null; return }
        if (pendingSquawk == code) pendingSquawkReports += 1 else { pendingSquawk = code; pendingSquawkReports = 1 }
        if (pendingSquawkReports < 2) return
        val first = lastSquawk == null
        lastSquawk = code; pendingSquawk = null
        appendRadio(RadioLogEntry(time = snap.fetchedAt, kind = RadioLogEntry.Kind.SQUAWK, text = "Squawk $code",
            detail = if (first) "${Squawk.meaning(code)} · code when tracking began" else Squawk.meaning(code),
            isAutomatic = true, latitude = snap.latitude, longitude = snap.longitude, altitudeFt = snap.baroAltitudeFt))
        if (Squawk.isEmergency(code)) hooks?.notify("Emergency squawk $code", Squawk.meaning(code))
    }

    private fun logAtis(ident: String, arriving: Boolean) {
        val flightId = s.flight?.id
        scope.launch {
            val reports = atis.reports(ident)
            if (s.flight?.id != flightId) return@launch
            val preferred = if (arriving) AtisReport.Kind.ARRIVAL else AtisReport.Kind.DEPARTURE
            val report = reports.firstOrNull { it.kind == preferred } ?: reports.firstOrNull { it.kind == AtisReport.Kind.COMBINED }
                ?: reports.firstOrNull() ?: return@launch
            val decoded = report.decoded
            val name = decoded.information ?: report.letter ?: "?"
            appendRadio(RadioLogEntry(time = System.currentTimeMillis(), kind = RadioLogEntry.Kind.ATIS,
                text = "$ident ${report.title} $name", detail = decoded.kneeboardSummary.ifEmpty { null }, isAutomatic = true))
        }
    }

    /** Freezes the departure and arrival METARs into the flight. */
    private fun captureWeather(flight: Flight) {
        val dep = flight.departure?.ident
        val arr = flight.destination?.ident
        val idents = listOfNotNull(dep, arr)
        if (idents.isEmpty()) return
        scope.launch {
            val metars = weather.metars(idents)
            if (metars.isEmpty()) return@launch
            val d = metars.firstOrNull { it.ident == dep }?.raw
            val a = metars.firstOrNull { it.ident == arr }?.raw
            logbook.attachWeather(flight.id, d, a)
            if (s.flight?.id == flight.id) updateFlight { it.copy(departureMetar = d ?: it.departureMetar, arrivalMetar = a ?: it.arrivalMetar) }
        }
    }

    private fun endDueToSignalLoss() {
        AppLog.log("tracker", "signal lost; waiting for landing details")
        pollJob?.cancel()
        update { copy(phase = Phase.SIGNAL_LOST, statusDetail = "Transponder signal lost — set the landing time when you're down.") }
        activeStore.clear()
        hooks?.notify("Lost transponder signal",
            "${s.flight?.tailNumber ?: "Your aircraft"} hasn't been heard by the ADS-B networks for a while. Open TailTrack to log the landing time.")
        s.flight?.takeIf { it.isMeaningful }?.let { logbook.add(it) }
    }

    /** Pilot-entered landing details after a signal-loss ending, or engine times on a normal arrival. */
    fun recordLandingDetails(landingTime: Long?, hobbs: Double?, tach: Double?) {
        updateFlight { f -> f.copy(landingTime = landingTime ?: f.landingTime, hobbsTime = hobbs ?: f.hobbsTime, tachTime = tach ?: f.tachTime) }
        update { copy(phase = if (phase == Phase.SIGNAL_LOST) Phase.ARRIVED else phase, statusDetail = "Landed") }
        s.flight?.takeIf { it.isMeaningful }?.let { logbook.add(it) }
    }

    // endregion

    // region Surviving process death

    private fun persistActiveFlight(force: Boolean = false) {
        val flight = s.flight ?: return
        if (s.phase == Phase.IDLE) return
        val now = System.currentTimeMillis()
        if (!force && now - lastPersisted < 15_000) return
        lastPersisted = now
        activeStore.save(ActiveSnapshot(now, s.phase, flight, s.aircraft, s.targetCallsign, discoveredHex, detector,
            s.visitedViaIdents.toList(), lastSquawk, loggedArrivalAtis, preLanding))
    }

    /** Called at launch: if the process was ended mid-flight, picks the flight back up and replays what was missed. */
    fun resumeInterruptedFlightIfAny() {
        if (s.phase != Phase.IDLE) return
        val saved = activeStore.load() ?: return
        val stillCurrent = saved.phase != Phase.ARRIVED ||
            (saved.detector.landedAt?.let { System.currentTimeMillis() - it < POST_LANDING_WATCH } ?: false)
        if (System.currentTimeMillis() - saved.savedAt >= RESUME_WINDOW ||
            saved.phase !in listOf(Phase.SEARCHING, Phase.PREFLIGHT, Phase.ENROUTE, Phase.ARRIVED) || !stillCurrent) {
            activeStore.clear(); return
        }
        discoveredHex = saved.discoveredHex
        detector = saved.detector
        lastSquawk = saved.lastSquawk; pendingSquawk = null
        loggedArrivalAtis = saved.loggedArrivalAtis
        preLanding = saved.preLanding
        lastRecordedPointTime = saved.flight.track.lastOrNull()?.time
        didBackfillHistory = false; backfillAttempts = 0; lastTrafficFetch = 0
        _state.value = TrackerState(saved.phase, saved.flight, null,
            "Picked your flight back up — catching up on what TailTrack missed…", saved.aircraft, saved.targetCallsign,
            emptyList(), saved.visitedViaIdents.toSet(), System.currentTimeMillis())
        hooks?.trackingStarted()
        pollJob = scope.launch { catchUpAfterInterruption(); runPollLoop() }
    }

    /** The app went to the background; the foreground service keeps polling, so just save. */
    fun appDidEnterBackground() { if (s.isActive) persistActiveFlight(force = true) }

    /** Back on screen. If positions were missed (process frozen or doze), refill the gap and replay it. */
    fun appBecameActive() {
        if (!s.isActive || isCatchingUp) return
        if (s.phase !in listOf(Phase.SEARCHING, Phase.PREFLIGHT, Phase.ENROUTE, Phase.ARRIVED)) return
        val lastContact = detector.lastFreshPosition ?: s.flight?.startedTracking ?: System.currentTimeMillis()
        if (System.currentTimeMillis() - lastContact <= 60_000) return
        isCatchingUp = true
        pollJob?.cancel()
        update { copy(statusDetail = "Welcome back. Catching up on what TailTrack missed…") }
        pollJob = scope.launch {
            catchUpAfterInterruption()
            isCatchingUp = false
            runPollLoop()
        }
    }

    private suspend fun catchUpAfterInterruption() {
        val hex = discoveredHex
        val since = s.flight?.track?.lastOrNull()?.time ?: s.flight?.startedTracking
        if (hex.isNullOrEmpty() || since == null) return
        val history = client.trackSince(hex, since)
        val missed = FlightSegmenter.thinned(history.filter { it.time > since }.sortedBy { it.time }, limit = 2000)
        if (missed.isEmpty()) return
        val contexts = HashMap<String, FieldContext>()
        for (point in missed) {
            if (detector.mode == FlightPhaseDetector.Mode.LANDED && !isWithinPostLandingWatch(point.time)) break
            val key = "${Math.round(point.latitude * 50)}/${Math.round(point.longitude * 50)}"
            val ctx = contexts.getOrPut(key) { fieldContext(point.latitude, point.longitude) }
            val sample = PositionSample(point.time, point.time, point.latitude, point.longitude, point.altitudeFt, null,
                point.groundSpeedKt, point.verticalRateFpm, point.onGround)
            val events = detector.ingest(sample, ctx)
            updateFlight { it.copy(track = it.track + point) }
            lastRecordedPointTime = point.time
            updatePhase("flight history")
            apply(events)
        }
        AppLog.log("tracker", "caught up ${missed.size} missed positions")
        update { copy(statusDetail = "Caught up · ${missed.size} missed positions recovered") }
        persistActiveFlight(force = true)
    }

    // endregion
}
