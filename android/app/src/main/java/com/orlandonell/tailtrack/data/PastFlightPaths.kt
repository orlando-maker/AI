package com.orlandonell.tailtrack.data

import com.orlandonell.tailtrack.domain.FlightSegment
import com.orlandonell.tailtrack.domain.FlightSegmenter
import com.orlandonell.tailtrack.domain.ForeignRegistration
import com.orlandonell.tailtrack.domain.NNumber
import com.orlandonell.tailtrack.model.Airport
import com.orlandonell.tailtrack.model.Flight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.max

data class PastFlightCandidate(val segment: FlightSegment, val from: Airport?, val to: Airport?) { val id get() = segment.id }

/** Finds the real ADS-B track of a logged flight from the networks' daily history archives. */
object PastFlightPaths {
    fun hex(flight: Flight, fleet: List<com.orlandonell.tailtrack.model.Aircraft>): String? {
        flight.icaoHex?.takeIf { it.isNotEmpty() }?.let { return it.lowercase() }
        val tail = NNumber.normalize(flight.tailNumber)
        fleet.firstOrNull { NNumber.normalize(it.tailNumber) == tail }?.let { return it.resolvedHex }
        return NNumber.icaoHex(tail) ?: ForeignRegistration.canadianHex(tail)
    }

    fun startOfDay(ms: Long): Long = Calendar.getInstance().apply {
        timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    suspend fun candidates(client: AdsbClient, hex: String, dayMs: Long, airports: AirportStore): Pair<Boolean, List<PastFlightCandidate>> {
        val dayStart = startOfDay(dayMs)
        val dayEnd = Calendar.getInstance().apply { timeInMillis = dayStart; add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
        val points = client.dayTrack(hex, dayStart)
        val flights = FlightSegmenter.flights(points).filter { it.takeoff in dayStart until dayEnd }.map { seg ->
            PastFlightCandidate(seg, seg.firstPoint?.let { airports.nearest(it.coordinate) }, seg.lastPoint?.let { airports.nearest(it.coordinate) })
        }
        return points.isNotEmpty() to flights
    }

    fun isAlreadyLogged(seg: FlightSegment, flight: Flight, flights: List<Flight>): Boolean {
        val tail = NNumber.normalize(flight.tailNumber)
        return flights.any { o -> o.id != flight.id && NNumber.normalize(o.tailNumber) == tail && o.track.size > 1 &&
            (o.takeoffTime?.let { abs(it - seg.takeoff) < 5 * 60_000 } ?: false) }
    }

    fun fits(c: PastFlightCandidate, flight: Flight): Boolean {
        flight.departure?.ident?.let { if (c.from?.ident != it) return false }
        flight.destination?.ident?.let { if (c.to?.ident != it) return false }
        val logged = flight.flightTimeSeconds
        if (flight.landingTime != null && logged != null) {
            val tolerance = max(30 * 60.0, logged * 0.4)
            if (abs(logged - c.segment.durationSeconds) > tolerance) return false
        }
        knownTakeoff(flight)?.let { if (abs(c.segment.takeoff - it) > 45 * 60_000) return false }
        return true
    }

    /** A takeoff time the pilot actually typed: manual entries default to noon, which means "unknown". */
    fun knownTakeoff(flight: Flight): Long? {
        val t = flight.takeoffTime ?: return null
        val cal = Calendar.getInstance().apply { timeInMillis = t }
        return if (cal.get(Calendar.HOUR_OF_DAY) == 12 && cal.get(Calendar.MINUTE) == 0 && cal.get(Calendar.SECOND) == 0) null else t
    }
}

/** Bulk "find missing flight paths" job; one shared queue so a long run survives screen changes. */
class PastFlightPathFinder(private val scope: CoroutineScope, private val client: AdsbClient, private val logbook: LogbookStore,
                           private val fleet: FleetStore, private val airports: AirportStore) {
    data class Report(val found: Int = 0, val needsPick: Int = 0, val notFound: Int = 0) {
        val isEmpty get() = found == 0 && needsPick == 0 && notFound == 0
        val summary: String
            get() = buildList {
                add(if (found == 1) "Found 1 flight path." else "Found $found flight paths.")
                if (needsPick > 0) add(if (needsPick == 1) "1 flight had more than one possible match that day. Open it and tap Find the flight path to pick."
                    else "$needsPick flights had more than one possible match that day. Open them and tap Find the flight path to pick.")
                if (notFound > 0) add(if (notFound == 1) "1 flight has no ADS-B history: no coverage there, or it's older than the archives."
                    else "$notFound flights have no ADS-B history: no coverage there, or they're older than the archives.")
            }.joinToString(" ")
    }

    data class Progress(val running: Boolean = false, val done: Int = 0, val total: Int = 0, val report: Report? = null)
    private enum class Outcome { FOUND, NEEDS_PICK, NOT_FOUND }

    private val _progress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = _progress.asStateFlow()
    private val queue = ArrayDeque<String>()
    private var current: String? = null
    private val dayCache = HashMap<String, List<PastFlightCandidate>>()

    fun isPending(id: String) = current == id || id in queue
    fun dismissReport() { _progress.value = _progress.value.copy(report = null) }

    fun findPaths(ids: List<String>) {
        val fresh = ids.filter { !isPending(it) }
        if (fresh.isEmpty()) return
        queue.addAll(fresh)
        val wasRunning = _progress.value.running
        _progress.value = _progress.value.copy(total = _progress.value.total + fresh.size, report = null, running = true)
        if (wasRunning) return
        scope.launch {
            var found = 0; var pick = 0; var none = 0
            while (queue.isNotEmpty()) {
                val id = queue.removeFirst(); current = id
                when (findPath(id)) { Outcome.FOUND -> found++; Outcome.NEEDS_PICK -> pick++; Outcome.NOT_FOUND -> none++; null -> {} }
                _progress.value = _progress.value.copy(done = _progress.value.done + 1)
            }
            current = null; dayCache.clear()
            val report = Report(found, pick, none)
            _progress.value = Progress(false, 0, 0, report.takeIf { !it.isEmpty })
        }
    }

    private suspend fun findPath(id: String): Outcome? {
        val flight = logbook.get(id)?.takeIf { it.track.size < 2 } ?: return null
        val hex = PastFlightPaths.hex(flight, fleet.aircraft.value) ?: return Outcome.NOT_FOUND
        val day = PastFlightPaths.startOfDay(flight.startedTracking)
        val key = "$hex|$day"
        val candidates = dayCache.getOrPut(key) { PastFlightPaths.candidates(client, hex, flight.startedTracking, airports).second }
        val entry = logbook.get(id)?.takeIf { it.track.size < 2 } ?: return null
        val open = candidates.filter { !PastFlightPaths.isAlreadyLogged(it.segment, entry, logbook.flights.value) }
        val fitting = open.filter { PastFlightPaths.fits(it, entry) }
        val unambiguous = open.size == 1 || PastFlightPaths.knownTakeoff(entry) != null
        if (unambiguous && fitting.size == 1) {
            val m = fitting.first()
            logbook.attachHistoricalTrack(id, m.segment, m.from, m.to, hex)
            return Outcome.FOUND
        }
        return if (open.isEmpty()) Outcome.NOT_FOUND else Outcome.NEEDS_PICK
    }
}
