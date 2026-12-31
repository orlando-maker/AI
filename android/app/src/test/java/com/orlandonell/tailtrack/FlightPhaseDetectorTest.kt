package com.orlandonell.tailtrack

import com.orlandonell.tailtrack.domain.FieldContext
import com.orlandonell.tailtrack.domain.FlightPhaseDetector
import com.orlandonell.tailtrack.domain.FlightPhaseDetector.Event
import com.orlandonell.tailtrack.domain.PositionSample
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

/** Recorded-style ADS-B sequences replayed through the detector, same scenarios as the iOS tests. Reports every 8 s. */
class FlightPhaseDetectorTest {
    private val base = 1_790_000_000_000L
    private val ksql = 5.0
    private val atField = FieldContext(ksql, ksql)
    private val practiceArea = FieldContext(null, ksql)

    private sealed class Poll {
        class Report(val s: PositionSample, val ctx: FieldContext) : Poll()
        class Silence(val at: Double) : Poll()
    }

    private fun sample(t: Double, gs: Double?, alt: Double? = null, geo: Double? = null, vr: Double = 0.0,
                       ground: Boolean = false, receivedAt: Double? = null) =
        PositionSample(base + (t * 1000).toLong(), base + ((receivedAt ?: (t + 1)) * 1000).toLong(), 37.5, -122.25, alt, geo, gs, vr, ground)

    private fun reports(from: Int, to: Int, ctx: FieldContext, step: Int = 8, make: (Double) -> PositionSample): List<Poll> =
        (from until to step step).map { Poll.Report(make(it.toDouble()), ctx) }

    private fun run(polls: List<Poll>): Pair<FlightPhaseDetector, List<Event>> {
        val d = FlightPhaseDetector(); val events = ArrayList<Event>()
        for (p in polls) when (p) { is Poll.Report -> events += d.ingest(p.s, p.ctx); is Poll.Silence -> events += d.noContact(base + (p.at * 1000).toLong()) }
        return d to events
    }

    private fun kinds(e: List<Event>) = e.map { when (it) { is Event.Takeoff -> "takeoff"; is Event.Landed -> "landed"; is Event.TouchAndGo -> "touchAndGo"
        is Event.ResumedAfterLanding -> "resumed"; is Event.SignalLost -> "signalLost" } }

    @Test fun normalDepartureAndLanding() {
        val polls = reports(0, 120, atField) { sample(it, 8.0, ground = true) } + reports(120, 136, atField) { sample(it, 45.0, ground = true) } +
            reports(136, 1800, practiceArea) { sample(it, 105.0, 3500.0, vr = if (it < 400) 500.0 else 0.0) } +
            reports(1800, 1900, atField) { sample(it, 70.0, 600.0, vr = -500.0) } + reports(1904, 2100, atField) { sample(it, 20.0, ground = true) }
        val (_, events) = run(polls)
        assertEquals(listOf("takeoff", "landed"), kinds(events))
        assertEquals(Event.Takeoff(base + 136_000), events.first())
        assertEquals(base + 1904_000, (events.last() as Event.Landed).at)
    }

    /** The transponder never sets its ground flag; three touch-and-goes and a full stop must stay ONE flight with four landings. */
    @Test fun patternWorkWithoutGroundFlag() {
        var polls = reports(0, 60, atField) { sample(it, 5.0, 0.0, 0.0) } + reports(60, 400, atField) { sample(it, 75.0, 900.0, 880.0, 600.0) }
        var t = 400
        repeat(3) {
            polls = polls + Poll.Report(sample(t.toDouble(), 30.0, 10.0, 8.0), atField) + reports(t + 8, t + 400, atField) { sample(it, 75.0, 900.0, 880.0, 500.0) }
            t += 400
        }
        polls = polls + reports(t, t + 200, atField) { sample(it, 15.0, 8.0, 6.0) }
        val (d, events) = run(polls)
        assertEquals(listOf("takeoff", "touchAndGo", "touchAndGo", "touchAndGo", "landed"), kinds(events))
        assertEquals(4, d.landingCount)
    }

    @Test fun slowFlightInThePracticeAreaIsNotALanding() {
        val polls = listOf<Poll>(Poll.Report(sample(0.0, 90.0, 3000.0, vr = 600.0), practiceArea)) +
            reports(8, 600, practiceArea) { sample(it, 28.0, 3000.0) } + reports(600, 900, practiceArea) { sample(it, 28.0, 2000.0) }
        val (d, events) = run(polls)
        assertEquals(listOf("takeoff"), kinds(events)); assertEquals(FlightPhaseDetector.Mode.AIRBORNE, d.mode)
    }

    @Test fun slowFlightOverAnAirportIsNotALanding() {
        val polls = listOf<Poll>(Poll.Report(sample(0.0, 90.0, 2000.0, 1990.0, 600.0), atField)) + reports(8, 300, atField) { sample(it, 30.0, 2005.0, 1995.0) }
        val (d, events) = run(polls)
        assertEquals(listOf("takeoff"), kinds(events)); assertEquals(FlightPhaseDetector.Mode.AIRBORNE, d.mode)
    }

    @Test fun shortCoverageGapKeepsFlying() {
        val polls = listOf<Poll>(Poll.Report(sample(0.0, 100.0, 3500.0, vr = 600.0), practiceArea)) +
            (8 until 300 step 8).map { Poll.Silence(it.toDouble()) } + reports(300, 400, practiceArea) { sample(it, 100.0, 3500.0) }
        val (d, events) = run(polls)
        assertEquals(listOf("takeoff"), kinds(events)); assertEquals(FlightPhaseDetector.Mode.AIRBORNE, d.mode)
    }

    @Test fun signalLossIsTimedFromTheLastFreshPosition() {
        val polls = listOf<Poll>(Poll.Report(sample(0.0, 100.0, 3500.0, vr = 600.0), practiceArea)) + (8 until 600 step 8).map { Poll.Silence(it.toDouble()) }
        val (_, events) = run(polls)
        assertEquals(listOf(Event.Takeoff(base), Event.SignalLost(base)), events)
    }

    /** An aggregator that keeps serving the same old position with a new fetch time must still end in signal loss. */
    @Test fun stalePositionServedForeverEndsInSignalLoss() {
        val polls = listOf<Poll>(Poll.Report(sample(0.0, 100.0, 3500.0, vr = 600.0), practiceArea)) +
            (8 until 600 step 8).map { Poll.Report(sample(0.0, 100.0, 3500.0, receivedAt = it.toDouble()), practiceArea) }
        val (_, events) = run(polls)
        assertEquals(listOf("takeoff", "signalLost"), kinds(events))
    }

    @Test fun joiningMidFlight() {
        val (_, events) = run(reports(5000, 5200, practiceArea) { sample(it, 110.0, 4500.0) })
        assertEquals(listOf<Event>(Event.Takeoff(base + 5_000_000)), events)
    }

    @Test fun oneBogusGroundFlagInCruiseIsIgnored() {
        val polls = listOf<Poll>(Poll.Report(sample(0.0, 100.0, 3500.0, vr = 600.0), practiceArea), Poll.Report(sample(8.0, 100.0, 3500.0, ground = true), practiceArea)) +
            reports(16, 200, practiceArea) { sample(it, 100.0, 3500.0) }
        val (d, events) = run(polls)
        assertEquals(listOf("takeoff"), kinds(events)); assertEquals(0, d.landingCount)
    }

    @Test fun stopAndGoContinuesTheSameFlight() {
        val polls = listOf<Poll>(Poll.Report(sample(0.0, 90.0, 900.0, vr = 600.0), atField)) + reports(8, 128, atField) { sample(it, 10.0, ground = true) } +
            reports(128, 300, atField) { sample(it, 75.0, 900.0, vr = 600.0) }
        val (d, events) = run(polls)
        assertEquals(listOf("takeoff", "landed", "resumed"), kinds(events)); assertEquals(FlightPhaseDetector.Mode.AIRBORNE, d.mode)
    }

    @Test fun parkedTransponderNeverTakesOff() {
        val (d, events) = run(reports(0, 900, atField) { sample(it, 0.0, 40.0) })
        assertTrue(events.isEmpty()); assertEquals(FlightPhaseDetector.Mode.WAITING, d.mode)
    }

    @Test fun fastTaxiWithoutGroundFlagIsNotATakeoff() {
        val (_, events) = run(reports(0, 300, atField) { sample(it, 30.0, 20.0, 10.0) })
        assertTrue(events.isEmpty())
    }

    @Test fun stateRoundTripsThroughJson() {
        val d = FlightPhaseDetector()
        d.ingest(sample(0.0, 90.0, 900.0, vr = 600.0), atField); d.ingest(sample(8.0, 10.0, ground = true), atField)
        val json = Json { encodeDefaults = true }
        val restored = json.decodeFromString(FlightPhaseDetector.serializer(), json.encodeToString(FlightPhaseDetector.serializer(), d))
        assertEquals(d.mode, restored.mode); assertEquals(d.landingCount, restored.landingCount); assertEquals(d.lastFreshPosition, restored.lastFreshPosition)
    }
}
