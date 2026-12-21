package com.orlandonell.tailtrack

import com.orlandonell.tailtrack.data.AdsbClient
import com.orlandonell.tailtrack.data.AirportFrequency
import com.orlandonell.tailtrack.data.AirportStore
import com.orlandonell.tailtrack.data.FrequencyDirectory
import com.orlandonell.tailtrack.domain.FlightExport
import com.orlandonell.tailtrack.domain.FlightSegmenter
import com.orlandonell.tailtrack.domain.LogbookScanParser
import com.orlandonell.tailtrack.model.Airport
import com.orlandonell.tailtrack.model.Flight
import com.orlandonell.tailtrack.model.TrackPoint
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream

class ParsingTest {
    private fun pt(t: Long, lat: Double = 37.5, gs: Double? = 100.0, alt: Double? = 3000.0, ground: Boolean = false) =
        TrackPoint(t * 1000, lat, -122.2, alt, gs, 90.0, 0.0, ground)

    @Test fun gunzipHandlesGzipAndPassesPlainThrough() {
        val bos = ByteArrayOutputStream(); GZIPOutputStream(bos).use { it.write("""{"a":1}""".toByteArray()) }
        assertEquals("""{"a":1}""", AdsbClient.gunzipIfNeeded(bos.toByteArray()).decodeToString())
        val plain = """{"timestamp":1,"trace":[]}""".toByteArray()
        assertArrayEquals(plain, AdsbClient.gunzipIfNeeded(plain))
    }

    @Test fun tar1090TraceParsesAltitudeGroundAndRates() {
        val client = AdsbClient()
        val pts = client.parseTrace("""{"timestamp": 1700000000.0, "trace": [
            [0, 37.5, -122.2, "ground", 5, 90, 0, null],
            [8.5, 37.51, -122.21, 1200, 85, 91, 0, 700]]}""")
        assertEquals(2, pts.size)
        assertTrue(pts[0].onGround); assertNull(pts[0].altitudeFt)
        assertEquals(1_700_000_008_500L, pts[1].time); assertEquals(1200.0, pts[1].altitudeFt!!, 0.0); assertEquals(700.0, pts[1].verticalRateFpm!!, 0.0)
    }

    @Test fun thinningKeepsTheLastPoint() {
        val pts = (0 until 5000).map { pt(it.toLong()) }
        val thin = FlightSegmenter.thinned(pts, 1500)
        assertTrue(thin.size <= 1501); assertEquals(pts.last().time, thin.last().time); assertEquals(pts.first().time, thin.first().time)
    }

    @Test fun emptyAndGroundOnlyDaysHaveNoFlights() {
        assertTrue(FlightSegmenter.flights(emptyList()).isEmpty())
        assertTrue(FlightSegmenter.flights((0 until 100).map { pt(it * 8L, gs = 0.0, alt = null, ground = true) }).isEmpty())
    }

    @Test fun csvSplitsQuotedFields() {
        assertEquals(listOf("a", "b,c", "d\"e", ""), AirportStore.splitCsvLine("a,\"b,c\",\"d\"\"e\","))
    }

    @Test fun ourAirportsCsvParses() {
        val csv = "id,ident,type,name,latitude_deg,longitude_deg,elevation_ft,continent,iso_country,iso_region,municipality,scheduled_service,gps_code,iata_code\n" +
            "1,KSQL,small_airport,\"San Carlos Airport\",37.5119,-122.2495,5,NA,US,US-CA,San Carlos,no,KSQL,SQL\n" +
            "2,XX1,heliport,Pad,1,2,3,NA,US,US-CA,X,no,,\n"
        val list = AirportStore.parseOurAirportsCsv(csv)
        assertEquals(1, list.size); assertEquals("KSQL", list[0].ident); assertEquals("SQL", list[0].iata); assertEquals(5, list[0].elevationFt)
    }

    @Test fun frequenciesParseAndFormat() {
        val dir = FrequencyDirectory(File(System.getProperty("java.io.tmpdir")))
        val csv = "id,airport_ref,airport_ident,type,description,frequency_mhz\n1,1,KSQL,TWR,TOWER,119.0\n2,1,KSQL,ATIS,ATIS,125.9\n3,1,KSQL,FSS,Flight service,122.2\n"
        val table = dir.parse(csv)
        assertEquals(2, table["KSQL"]!!.size)
        assertEquals("125.90", AirportFrequency("ATIS", "ATIS", 125.9).formatted)
        assertEquals("135.275", AirportFrequency("TWR", "TOWER", 135.275).formatted)
        assertEquals("119.00", AirportFrequency("TWR", "TOWER", 119.0).formatted)
    }

    @Test fun scanParserReadsRowsAndPageYear() {
        val ksql = Airport("KSQL", "San Carlos", 37.5, -122.2); val kpao = Airport("KPAO", "Palo Alto", 37.4, -122.1)
        val rows = listOf("2025", "9/2  N152TT  KSQL  KPAO  1.3", "9/9/25 N1234C KPAO KSQL 0.8", "TOTAL 2.1")
        val entries = LogbookScanParser.parse(rows, { when (it) { "KSQL" -> ksql; "KPAO" -> kpao; else -> null } }, now = 1_790_000_000_000L)
        assertEquals(2, entries.size)
        assertEquals("N152TT", entries[0].tailNumber); assertEquals("KSQL", entries[0].fromIdent); assertEquals("KPAO", entries[0].toIdent); assertEquals(1.3, entries[0].hours, 0.0)
        assertEquals("N1234C", entries[1].tailNumber)
    }

    @Test fun exportsHaveHeadersAndEscaping() {
        val f = Flight(tailNumber = "N152TT", startedTracking = 1_700_000_000_000L, takeoffTime = 1_700_000_000_000L, landingTime = 1_700_003_600_000L,
            track = listOf(pt(1_700_000_000, 37.5), pt(1_700_000_010, 37.6)), notes = "Smooth, \"fun\" flight")
        assertTrue(FlightExport.gpx(f).contains("<trkpt lat=\"37.5\""))
        assertTrue(FlightExport.csv(f).startsWith("time,latitude"))
        assertTrue(FlightExport.logbookCsv(listOf(f)).contains("\"Smooth, \"\"fun\"\" flight\""))
    }
}
