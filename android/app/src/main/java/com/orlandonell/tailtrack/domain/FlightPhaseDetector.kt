package com.orlandonell.tailtrack.domain

import kotlinx.serialization.Serializable
import kotlin.math.abs

/** One position report, reduced to what flight-phase decisions need. Times are epoch millis. */
data class PositionSample(
    /** When the aircraft was actually at this position. */
    val positionTime: Long,
    /** When TailTrack received the report. */
    val receivedAt: Long,
    val latitude: Double,
    val longitude: Double,
    val baroAltitudeFt: Double? = null,
    /** GNSS altitude; tracks field elevation far better than barometric altitude. */
    val geoAltitudeFt: Double? = null,
    val groundSpeedKt: Double? = null,
    val verticalRateFpm: Double? = null,
    /** The transponder's own air/ground flag. Many GA installs never set it. */
    val onGround: Boolean = false,
)

/** What TailTrack knows about airports around one sample. */
data class FieldContext(
    /** Elevation of an airport close enough to be landing at (about 2.5 nm). */
    val nearbyFieldElevationFt: Double? = null,
    /** Ground reference for "clearly flying": the departure field, else the nearest airport within ~10 nm. */
    val referenceElevationFt: Double? = null,
) {
    companion object { val NONE = FieldContext() }
}

/**
 * Decides takeoff, landing, touch-and-goes and signal loss from a stream of
 * ADS-B reports. Pure and deterministic: no networking, timers or UI, so
 * recorded sequences can be replayed through it in tests and after the app
 * restarts. It is the same rule set as the iOS app:
 *
 * - Stale reports never change state; they only count as silence.
 * - "On the ground" needs the ground flag, or slow + near an airport + close to
 *   that airport's elevation.
 * - A landing needs 20 s of ground evidence across at least two reports.
 * - A declared landing isn't final: flying again turns it into a stop-and-go.
 * - Signal loss is measured from the last *fresh* position.
 */
@Serializable
class FlightPhaseDetector {

    @Serializable
    enum class Mode { WAITING, AIRBORNE, ROLLOUT, LANDED }

    sealed class Event {
        data class Takeoff(val at: Long) : Event()
        /** Touchdown time and place of a sustained landing. */
        data class Landed(val at: Long, val latitude: Double, val longitude: Double) : Event()
        /** Brief ground contact, then flying again. */
        data class TouchAndGo(val at: Long) : Event()
        /** Airborne again after a declared landing. */
        data class ResumedAfterLanding(val landedAt: Long) : Event()
        /** No fresh position for [SIGNAL_LOSS_SECONDS] while flying. */
        data class SignalLost(val lastFresh: Long) : Event()
    }

    enum class Classification { AIRBORNE, GROUND, UNCLEAR }

    var mode: Mode = Mode.WAITING
        private set
    var lastFreshPosition: Long? = null
        private set
    /** Touchdowns this flight: touch-and-goes plus landings. */
    var landingCount: Int = 0
        private set
    var landedAt: Long? = null
        private set

    private var lastPositionTime: Long? = null
    private var rolloutStart: Long? = null
    private var rolloutLatitude = 0.0
    private var rolloutLongitude = 0.0
    private var rolloutSamples = 0
    private var rolloutNearField = false
    private var signalLossReported = false

    val hasFlown: Boolean get() = mode != Mode.WAITING

    fun isFresh(sample: PositionSample): Boolean =
        (sample.receivedAt - sample.positionTime) / 1000.0 <= MAX_POSITION_AGE

    fun ingest(sample: PositionSample, context: FieldContext): List<Event> {
        if (!isFresh(sample)) return noContact(sample.receivedAt)
        lastPositionTime?.let { last ->
            // The same position served again carries no new information.
            if (sample.positionTime <= last) return noContact(sample.receivedAt)
        }
        lastPositionTime = sample.positionTime
        lastFreshPosition = sample.positionTime
        signalLossReported = false

        val classification = classify(sample, context)
        val events = mutableListOf<Event>()

        when {
            mode == Mode.WAITING && classification == Classification.AIRBORNE -> {
                mode = Mode.AIRBORNE
                events += Event.Takeoff(sample.positionTime)
            }
            mode == Mode.AIRBORNE && classification == Classification.GROUND -> {
                mode = Mode.ROLLOUT
                rolloutStart = sample.positionTime
                rolloutLatitude = sample.latitude
                rolloutLongitude = sample.longitude
                rolloutSamples = 1
                rolloutNearField = context.nearbyFieldElevationFt != null
            }
            mode == Mode.ROLLOUT && classification == Classification.GROUND -> {
                rolloutSamples += 1
                rolloutNearField = rolloutNearField || context.nearbyFieldElevationFt != null
                val start = rolloutStart
                if (start != null && rolloutSamples >= 2 &&
                    (sample.positionTime - start) / 1000.0 >= SUSTAINED_GROUND_SECONDS
                ) {
                    mode = Mode.LANDED
                    landedAt = start
                    landingCount += 1
                    events += Event.Landed(start, rolloutLatitude, rolloutLongitude)
                    rolloutStart = null
                }
            }
            mode == Mode.ROLLOUT && classification == Classification.AIRBORNE -> {
                // Real ground contact at a field is a touch-and-go; a lone ground flag in mid-air is a glitch.
                val start = rolloutStart
                if (start != null && (rolloutNearField || rolloutSamples >= 2)) {
                    landingCount += 1
                    events += Event.TouchAndGo(start)
                }
                mode = Mode.AIRBORNE
                rolloutStart = null
            }
            mode == Mode.LANDED && classification == Classification.AIRBORNE -> {
                mode = Mode.AIRBORNE
                landedAt?.let { events += Event.ResumedAfterLanding(it) }
                landedAt = null
            }
        }
        return events
    }

    /** Nothing fresh this poll: the networks returned nothing, or only a stale position. */
    fun noContact(now: Long): List<Event> {
        val last = lastFreshPosition
        if ((mode != Mode.AIRBORNE && mode != Mode.ROLLOUT) || signalLossReported || last == null ||
            (now - last) / 1000.0 <= SIGNAL_LOSS_SECONDS
        ) return emptyList()
        signalLossReported = true
        return listOf(Event.SignalLost(last))
    }

    /** The tracker concluded a landing on its own (after signal loss, last seen low at an airport). */
    fun markLanded(time: Long) {
        mode = Mode.LANDED
        landedAt = time
        landingCount += 1
        rolloutStart = null
    }

    companion object {
        const val MAX_POSITION_AGE = 60.0
        const val AIRBORNE_SPEED_KT = 55.0
        const val TAXI_SPEED_CEILING_KT = 35.0
        const val LIFT_ABOVE_REFERENCE_FT = 1200.0
        const val GEO_HEIGHT_TOLERANCE_FT = 250.0
        const val BARO_HEIGHT_TOLERANCE_FT = 600.0
        const val SUSTAINED_GROUND_SECONDS = 20.0
        const val SIGNAL_LOSS_SECONDS = 480.0

        fun classify(sample: PositionSample, context: FieldContext): Classification {
            if (sample.onGround) return Classification.GROUND
            val speed = sample.groundSpeedKt

            // Slow, low, and right at an airport: on the ground even without a ground flag.
            val field = context.nearbyFieldElevationFt
            if (field != null && speed != null && speed < TAXI_SPEED_CEILING_KT) {
                val geo = sample.geoAltitudeFt
                val baro = sample.baroAltitudeFt
                when {
                    geo != null -> if (geo - field < GEO_HEIGHT_TOLERANCE_FT) return Classification.GROUND
                    baro != null -> if (baro - field < BARO_HEIGHT_TOLERANCE_FT) return Classification.GROUND
                    else -> return Classification.GROUND
                }
            }

            val climbOrDescent = abs(sample.verticalRateFpm ?: 0.0) >= 400
            val reference = context.referenceElevationFt
            val altitude = sample.baroAltitudeFt ?: sample.geoAltitudeFt
            val clearlyAbove = reference != null && altitude != null && altitude > reference + LIFT_ABOVE_REFERENCE_FT
            if ((speed ?: 0.0) >= AIRBORNE_SPEED_KT || climbOrDescent || clearlyAbove) return Classification.AIRBORNE
            return Classification.UNCLEAR
        }
    }
}
