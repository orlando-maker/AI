package com.orlandonell.tailtrack.domain

import com.orlandonell.tailtrack.model.TrackPoint

/** One flight carved out of a day's ADS-B history. */
data class FlightSegment(
    val takeoff: Long,
    val landing: Long,
    val points: List<TrackPoint>,
    val id: String = java.util.UUID.randomUUID().toString(),
) {
    val durationSeconds: Double get() = (landing - takeoff) / 1000.0
    val firstPoint: TrackPoint? get() = points.firstOrNull()
    val lastPoint: TrackPoint? get() = points.lastOrNull()
    val maxAltitudeFt: Double? get() = points.filter { !it.onGround }.mapNotNull { it.altitudeFt }.maxOrNull()
}

/**
 * Splits a day of position reports into individual flights, the way a pilot
 * would log them: touch-and-goes and short taxi-backs stay one flight; a full
 * stop of ten minutes or more, or a long silence, starts the next one.
 */
object FlightSegmenter {
    /** Ground time that ends a flight (a real stop, not a touch-and-go). */
    const val FULL_STOP_MS = 10 * 60 * 1000L
    /** Silence long enough that the aircraft has surely landed somewhere the networks can't hear. */
    const val SILENCE_SPLIT_MS = 25 * 60 * 1000L
    /** Shorter "flights" are noise: a hop across the ramp, a glitchy fix. */
    const val MINIMUM_DURATION_MS = 3 * 60 * 1000L
    /** Silence longer than this between two track points is a hole in coverage; the map draws it dashed. */
    const val COVERAGE_GAP_MS = 10 * 60 * 1000L

    fun flights(raw: List<TrackPoint>): List<FlightSegment> {
        val points = raw.sortedBy { it.time }
        if (points.size <= 2) return emptyList()

        val segments = mutableListOf<FlightSegment>()
        var firstAirborne: Int? = null
        var lastAirborne: Int? = null
        var groundSince: Long? = null

        fun close() {
            val first = firstAirborne
            val last = lastAirborne
            if (first != null && last != null) {
                // One ground sample either side pins the departure and arrival airports.
                val lower = if (first > 0 && points[first - 1].onGround) first - 1 else first
                val upper = if (last + 1 < points.size && points[last + 1].onGround &&
                    points[last + 1].time - points[last].time < 120_000
                ) last + 1 else last
                val takeoff = points[first].time
                val landing = points[upper].time
                if (landing - takeoff >= MINIMUM_DURATION_MS && last - first >= 3) {
                    segments += FlightSegment(takeoff, landing, points.subList(lower, upper + 1).toList())
                }
            }
            firstAirborne = null
            lastAirborne = null
        }

        for ((index, point) in points.withIndex()) {
            if (isAirborne(point)) {
                val last = lastAirborne
                if (last != null) {
                    val silent = point.time - points[last].time > SILENCE_SPLIT_MS
                    val stopped = groundSince?.let { point.time - it >= FULL_STOP_MS } ?: false
                    if (silent || stopped) close()
                }
                if (firstAirborne == null) firstAirborne = index
                lastAirborne = index
                groundSince = null
            } else if (lastAirborne != null && groundSince == null) {
                groundSince = point.time
            }
        }
        close()
        return segments
    }

    /**
     * The flight in progress at the end of a trace: from its takeoff (with the
     * last ground sample before it) to the newest point. A long silence while
     * the aircraft was cruising is a coverage gap inside the same flight (an
     * ocean crossing), not a landing; silence only splits flights when the
     * aircraft was last seen low or on the ground.
     */
    fun currentFlight(raw: List<TrackPoint>): List<TrackPoint> {
        val points = raw.sortedBy { it.time }
        var start: Int? = null
        var lastAirborne: Int? = null
        var groundSince: Long? = null

        for ((index, point) in points.withIndex()) {
            if (!isAirborne(point)) {
                if (lastAirborne != null && groundSince == null) groundSince = point.time
                continue
            }
            var begins = start == null
            val last = lastAirborne
            if (last != null) {
                val before = points[last]
                val silence = point.time - before.time
                val landedOutOfCoverage = silence > SILENCE_SPLIT_MS &&
                    (before.onGround || (before.altitudeFt ?: 0.0) < 3000)
                val stopped = groundSince?.let { point.time - it >= FULL_STOP_MS } ?: false
                if (landedOutOfCoverage || stopped) begins = true
            }
            if (begins) start = index
            lastAirborne = index
            groundSince = null
        }

        val first = start ?: return emptyList()
        val lower = if (first > 0 && !isAirborne(points[first - 1])) first - 1 else first
        return points.subList(lower, points.size).toList()
    }

    /** Positive evidence of flight. A parked transponder can report a numeric altitude, so speed is the tiebreaker. */
    fun isAirborne(point: TrackPoint): Boolean {
        if (point.onGround) return false
        point.groundSpeedKt?.let { return it >= 40 }
        return point.altitudeFt != null
    }

    /** Keeps a stored track light: very dense traces drop to about [limit] points, always keeping the final one. */
    fun thinned(points: List<TrackPoint>, limit: Int = 1500): List<TrackPoint> {
        if (points.size <= limit) return points
        val step = points.size / limit + 1
        val result = points.filterIndexed { i, _ -> i % step == 0 }.toMutableList()
        val last = points.last()
        if (result.last().time != last.time) result += last
        return result
    }
}
