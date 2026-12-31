package com.orlandonell.tailtrack

import com.orlandonell.tailtrack.domain.AtisDecoder
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class AtisDecoderTest {
    private val now = Instant.parse("2026-10-02T19:10:00Z").toEpochMilli()

    @Test fun decodesAFullBroadcast() {
        val atis = AtisDecoder.decode("SFO ATIS INFO B 1856Z. 28012KT 10SM FEW008 SCT200 17/12 A2992 (TWO NINER NINER TWO). " +
            "SIMUL CHARTED VISUAL FLIGHT PROCEDURES IN USE. LNDG RWYS 28L, 28R. DEPG RWYS 1L, 1R. " +
            "NOTAMS... TWY F BTN TWY A AND TWY B CLSD. RWY 10/28 CLSD 0600Z TO 1300Z. CTC CLNC DEL ON 118.2. ...ADVS YOU HAVE INFO B.", now)
        assertEquals("Bravo", atis.information)
        assertEquals("1856Z", atis.issuedZulu)
        assertEquals(Instant.parse("2026-10-02T18:56:00Z").toEpochMilli(), atis.issuedAt)
        assertEquals("280° at 12 kt", atis.wind)
        assertEquals("10 statute miles", atis.visibility)
        assertEquals(listOf("Few at 800 ft", "Scattered at 20,000 ft"), atis.sky)
        assertEquals("17°C, dew point 12°C", atis.temperature)
        assertEquals("29.92 inHg", atis.altimeter)
        assertEquals(listOf("Simultaneous charted visual flight procedures in use."), atis.approaches)
        assertEquals(listOf("Landing runways 28L, 28R."), atis.landing)
        assertEquals(listOf("Departing runways 1L, 1R."), atis.departing)
        // The runway pair and the notice's own Zulu times must not be mistaken for weather; the frequency keeps its decimal.
        assertEquals(listOf("Taxiway F between taxiway A and taxiway B closed.", "Runway 10/28 closed 0600Z to 1300Z.",
            "Contact clearance delivery on 118.2."), atis.notices)
    }

    @Test fun gustsVariableWindWeatherAndCeiling() {
        val atis = AtisDecoder.decode("DEN DEP INFO K 2053Z. 18010G22KT 150V210 10SM -TSRA BKN080CB OVC120 24/M01 " +
            "A3014 (THREE ZERO ONE FOUR). DEPG RWYS 17L, 25. ADVS YOU HAVE INFO K.", now)
        assertEquals("Kilo", atis.information)
        assertEquals("180° at 10 kt, gusting 22 kt, varying 150°–210°", atis.wind)
        assertEquals(listOf("Light thunderstorm with rain"), atis.weather)
        assertEquals("Broken at 8,000 ft (cumulonimbus) · ceiling", atis.sky.first())
        assertEquals("24°C, dew point -1°C", atis.temperature)
        assertEquals(listOf("Departing runways 17L, 25."), atis.departing)
        assertTrue(atis.notices.isEmpty())
    }

    @Test fun issueTimeJustBeforeMidnightIsYesterday() {
        val late = Instant.parse("2026-10-03T00:10:00Z").toEpochMilli()
        val atis = AtisDecoder.decode("SFO ATIS INFO C 2350Z. 00000KT 10SM CLR 15/10 A3001.", late)
        assertEquals(Instant.parse("2026-10-02T23:50:00Z").toEpochMilli(), atis.issuedAt)
        assertEquals("Calm", atis.wind)
        assertEquals(listOf("Clear"), atis.sky)
    }
}
