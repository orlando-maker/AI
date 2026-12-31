package com.orlandonell.tailtrack.domain

import com.orlandonell.tailtrack.model.Flight
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Logbook export formats: GPX 1.1 track files (ForeFlight, Google Earth, …) and CSV. */
object FlightExport {
    private fun iso(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

    private fun day(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getDefault() }.format(Date(ms))

    private fun f(fmt: String, v: Double) = String.format(Locale.US, fmt, v)

    fun gpx(flight: Flight): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<gpx version=\"1.1\" creator=\"TailTrack\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n  <trk>\n")
        append("    <name>${xml(flight.routeTitle)} ${xml(flight.tailNumber)}</name>\n    <trkseg>\n")
        for (p in flight.track) {
            append("      <trkpt lat=\"${p.latitude}\" lon=\"${p.longitude}\">\n")
            p.altitudeFt?.let { append("        <ele>${f("%.1f", it * 0.3048)}</ele>\n") }
            append("        <time>${iso(p.time)}</time>\n      </trkpt>\n")
        }
        append("    </trkseg>\n  </trk>\n</gpx>")
    }

    fun csv(flight: Flight): String = buildString {
        append("time,latitude,longitude,altitude_ft,groundspeed_kt,track_deg,vertical_rate_fpm,on_ground\n")
        for (p in flight.track) {
            append(listOf(iso(p.time), p.latitude.toString(), p.longitude.toString(),
                p.altitudeFt?.let { f("%.0f", it) } ?: "", p.groundSpeedKt?.let { f("%.1f", it) } ?: "",
                p.trackDeg?.let { f("%.1f", it) } ?: "", p.verticalRateFpm?.let { f("%.0f", it) } ?: "",
                if (p.onGround) "1" else "0").joinToString(",")).append('\n')
        }
    }

    /** One-row-per-flight CSV of the whole logbook: backup, spreadsheet, or import into another logbook app. */
    fun logbookCsv(flights: List<Flight>): String = buildString {
        append("date,tail_number,type,from,to,takeoff,landing,flight_time_hours,distance_nm,max_altitude_ft,hobbs,tach,notes\n")
        for (fl in flights.sortedBy { it.startedTracking }) {
            append(listOf(day(fl.startedTracking), fl.tailNumber, fl.typeCode, fl.departure?.ident ?: "", fl.destination?.ident ?: "",
                fl.takeoffTime?.let { iso(it) } ?: "", fl.landingTime?.let { iso(it) } ?: "",
                fl.flightTimeSeconds?.let { f("%.2f", it / 3600) } ?: "",
                f("%.1f", if (fl.track.isEmpty()) (fl.routeDistanceNM ?: 0.0) else fl.distanceFlownNM),
                fl.maxAltitudeFt?.let { f("%.0f", it) } ?: "", fl.hobbsTime?.let { f("%.1f", it) } ?: "",
                fl.tachTime?.let { f("%.1f", it) } ?: "", csvEscape(fl.notes)).joinToString(",")).append('\n')
        }
    }

    fun baseFileName(flight: Flight): String {
        val route = flight.routeTitle.replace(" → ", "-").replace("———", "X")
        return "${day(flight.startedTracking)}_${flight.tailNumber}_$route"
    }

    private fun csvEscape(v: String) = if (v.contains(',') || v.contains('"') || v.contains('\n')) "\"" + v.replace("\"", "\"\"") + "\"" else v
    private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
