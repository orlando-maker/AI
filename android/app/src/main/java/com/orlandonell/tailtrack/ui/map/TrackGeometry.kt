package com.orlandonell.tailtrack.ui.map

import com.orlandonell.tailtrack.domain.FlightSegmenter
import com.orlandonell.tailtrack.model.TrackPoint

/** A drawable stretch of a track: one altitude band, or a dashed hole in ADS-B coverage. */
data class TrackSegment(val coords: List<Pair<Double, Double>>, val band: Int, val isGap: Boolean = false)

object TrackGeometry {
    const val BAND_COUNT = 5

    /** The flight's altitude spread, or null when too small to colour meaningfully. */
    fun altitudeRange(track: List<TrackPoint>): ClosedFloatingPointRange<Double>? {
        val alts = track.mapNotNull { it.altitudeFt }
        val low = alts.minOrNull() ?: return null
        val high = alts.maxOrNull() ?: return null
        return if (high - low >= 400) low..high else null
    }

    private fun bandIndex(alt: Double?, range: ClosedFloatingPointRange<Double>?): Int {
        if (alt == null || range == null) return 0
        val f = (alt - range.start) / (range.endInclusive - range.start)
        return (f * BAND_COUNT).toInt().coerceIn(0, BAND_COUNT - 1)
    }

    /** Splits a track into altitude-banded runs; silences longer than the coverage gap become dashed holes. */
    fun segments(track: List<TrackPoint>): List<TrackSegment> {
        if (track.size < 2) return emptyList()
        val range = altitudeRange(track)
        val out = ArrayList<TrackSegment>()
        var coords = arrayListOf(track[0].latitude to track[0].longitude)
        var band = bandIndex(track[0].altitudeFt, range)
        var previous = track[0]
        for (p in track.drop(1)) {
            if (p.time - previous.time > FlightSegmenter.COVERAGE_GAP_MS) {
                if (coords.size > 1) out += TrackSegment(coords, band)
                out += TrackSegment(listOf(previous.latitude to previous.longitude, p.latitude to p.longitude), 0, isGap = true)
                coords = arrayListOf(p.latitude to p.longitude)
                band = bandIndex(p.altitudeFt, range)
                previous = p
                continue
            }
            previous = p
            val pb = bandIndex(p.altitudeFt, range)
            coords += p.latitude to p.longitude
            if (pb != band) {
                out += TrackSegment(coords, band)
                coords = arrayListOf(p.latitude to p.longitude)
                band = pb
            }
        }
        if (coords.size > 1) out += TrackSegment(coords, band)
        return out
    }
}
