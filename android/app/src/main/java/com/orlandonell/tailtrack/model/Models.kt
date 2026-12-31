package com.orlandonell.tailtrack.model

import com.orlandonell.tailtrack.domain.GreatCircle
import kotlinx.serialization.Serializable
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

/** A latitude/longitude pair. Plain data so the domain layer has no Android dependency. */
data class LatLon(val lat: Double, val lon: Double)

/** One ADS-B position sample recorded during tracking. Times are epoch milliseconds. */
@Serializable
data class TrackPoint(
    val time: Long,
    val latitude: Double,
    val longitude: Double,
    val altitudeFt: Double? = null,      // barometric; null while on the ground
    val groundSpeedKt: Double? = null,
    val trackDeg: Double? = null,
    val verticalRateFpm: Double? = null,
    val onGround: Boolean = false,
) {
    val coordinate: LatLon get() = LatLon(latitude, longitude)
}

/** One airport row, from the OurAirports public-domain dataset (or the bundled starter list). */
@Serializable
data class Airport(
    val ident: String,          // ICAO/GPS code, e.g. KSQL
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val elevationFt: Int? = null,
    val iata: String? = null,
    val municipality: String? = null,
    val region: String? = null, // ISO region, e.g. US-CA
    val kind: String? = null,   // small_airport / medium_airport / large_airport / seaplane_base
) {
    val coordinate: LatLon get() = LatLon(latitude, longitude)

    /** "San Carlos, CA" style secondary line. */
    val locationDescription: String
        get() = listOfNotNull(municipality, regionDescription).filter { it.isNotEmpty() }.joinToString(", ")

    /**
     * OurAirports region codes, read the way a pilot would say them:
     * "US-CA" → "CA", "CA-BC" → "BC, Canada", "BS-NP" → "Bahamas".
     */
    val regionDescription: String?
        get() {
            val r = region
            if (r.isNullOrEmpty()) return null
            val parts = r.split("-", limit = 2)
            val country = parts.firstOrNull() ?: return null
            val subdivision = parts.getOrNull(1) ?: ""
            if (country == "US") return subdivision.ifEmpty { "USA" }
            val countryName = java.util.Locale("", country).displayCountry.ifEmpty { country }
            if (country == "CA" && subdivision.isNotEmpty()) return "$subdivision, $countryName"
            return countryName
        }
}

/** A saved aircraft in the user's fleet. */
@Serializable
data class Aircraft(
    val id: String = newId(),
    val tailNumber: String = "",        // e.g. N1234C
    val typeCode: String = "",          // ICAO type designator, e.g. C152
    val nickname: String = "",
    val cruiseSpeedKt: Double = 110.0,  // planning true airspeed
    val icaoHexOverride: String = "",   // manual Mode S hex for non-US or edge cases
    val photoFileName: String? = null,  // user-added photo of the aircraft
    val homeAirportIdent: String? = null,
    /** Club planes are quick-added by tail number alone. */
    val isClubPlane: Boolean = false,
) {
    /** The Mode S hex used for ADS-B lookups: manual override, else computed from the N-number. */
    val resolvedHex: String?
        get() {
            val override = icaoHexOverride.trim().lowercase()
            if (override.isNotEmpty()) return override
            return com.orlandonell.tailtrack.domain.NNumber.icaoHex(tailNumber)
        }

    val displayName: String
        get() = nickname.ifEmpty { com.orlandonell.tailtrack.domain.NNumber.normalize(tailNumber) }

    val subtitle: String
        get() {
            val type = typeCode.ifEmpty { "Unknown type" }
            return if (nickname.isEmpty()) type else "${com.orlandonell.tailtrack.domain.NNumber.normalize(tailNumber)} · $type"
        }
}


/** Built-in performance presets for common GA types. Values are typical cruise TAS. */
object AircraftLibrary {
    data class Preset(val typeCode: String, val name: String, val cruiseKt: Double)

    val presets: List<Preset> = listOf(
        Preset("C120", "Cessna 120", 89.0), Preset("C140", "Cessna 140", 91.0),
        Preset("C150", "Cessna 150", 100.0), Preset("C152", "Cessna 152", 107.0),
        Preset("C170", "Cessna 170", 104.0), Preset("C172", "Cessna 172 Skyhawk", 122.0),
        Preset("C177", "Cessna 177 Cardinal", 134.0), Preset("C180", "Cessna 180 Skywagon", 141.0),
        Preset("C185", "Cessna 185 Skywagon", 145.0), Preset("C182", "Cessna 182 Skylane", 145.0),
        Preset("C206", "Cessna 206 Stationair", 150.0), Preset("C210", "Cessna 210 Centurion", 170.0),
        Preset("P28A", "Piper Cherokee / Archer", 124.0), Preset("P28B", "Piper Dakota", 143.0),
        Preset("P28R", "Piper Arrow", 137.0), Preset("PA18", "Piper Super Cub", 100.0),
        Preset("PA24", "Piper Comanche", 160.0), Preset("PA32", "Piper Saratoga / Six", 150.0),
        Preset("PA46", "Piper Malibu / Mirage", 200.0), Preset("M20P", "Mooney M20", 155.0),
        Preset("SR20", "Cirrus SR20", 155.0), Preset("SR22", "Cirrus SR22", 180.0),
        Preset("BE23", "Beechcraft Musketeer", 117.0), Preset("BE33", "Beechcraft Debonair", 165.0),
        Preset("BE35", "Beechcraft Bonanza 35", 165.0), Preset("AA5", "Grumman Traveler / Cheetah", 127.0),
        Preset("BE36", "Beechcraft Bonanza 36", 176.0), Preset("BE58", "Beechcraft Baron 58", 195.0),
        Preset("DA20", "Diamond DA20", 138.0), Preset("DA40", "Diamond DA40", 150.0),
        Preset("DA62", "Diamond DA62", 190.0), Preset("DA42", "Diamond DA42 Twin Star", 165.0),
        Preset("RV6", "Van's RV-6", 158.0), Preset("RV7", "Van's RV-7", 165.0),
        Preset("RV8", "Van's RV-8", 170.0), Preset("RV10", "Van's RV-10", 175.0),
        Preset("RV12", "Van's RV-12", 108.0), Preset("J3", "Piper J-3 Cub", 70.0),
        Preset("CH7A", "Citabria", 105.0), Preset("8KCAB", "Decathlon", 128.0),
        Preset("PC12", "Pilatus PC-12", 270.0), Preset("TBM9", "TBM 900 series", 320.0),
        Preset("SF50", "Cirrus Vision Jet", 300.0),
    )

    fun preset(typeCode: String): Preset? = presets.firstOrNull { it.typeCode.equals(typeCode, ignoreCase = true) }
}

/** A tracked flight: live while in progress, then saved to the logbook. */
@Serializable
data class Flight(
    val id: String = newId(),
    val tailNumber: String,
    val typeCode: String = "",
    val icaoHex: String? = null,
    val departure: Airport? = null,
    val destination: Airport? = null,
    /** Planned stops along the route (KSQL → KPAO → KSLC). */
    val via: List<Airport>? = null,
    val startedTracking: Long,
    val firstContact: Long? = null,
    val takeoffTime: Long? = null,
    val landingTime: Long? = null,
    val track: List<TrackPoint> = emptyList(),
    val notes: String = "",
    /** Optional engine times logged at shutdown (Hobbs / tach reading). */
    val hobbsTime: Double? = null,
    val tachTime: Double? = null,
    /** Set when the flight diverted: the destination that was planned. */
    val plannedDestinationIdent: String? = null,
    /** METARs captured at landing so the flight keeps its weather forever. */
    val departureMetar: String? = null,
    val arrivalMetar: String? = null,
    /** Pilot-confirmed landing count (touch-and-gos included). */
    val landingsCount: Int? = null,
    /** Frequencies, clearances, squawk codes and ATIS heard on this flight. */
    val radioLog: List<RadioLogEntry>? = null,
    /** Photos attached to this flight (file names in app storage). */
    val photoFileNames: List<String>? = null,
) {
    /** The planned route through any via stops: departure → stops → destination. */
    val plannedRouteAirports: List<Airport>
        get() = (listOf(departure) + (via ?: emptyList()) + listOf(destination)).filterNotNull()

    val routeDistanceNM: Double?
        get() {
            val stops = plannedRouteAirports
            if (stops.size < 2) return null
            var total = 0.0
            for (i in 1 until stops.size) {
                total += GreatCircle.distanceNM(stops[i - 1].coordinate, stops[i].coordinate)
            }
            return total
        }

    /** Block-style flight time in seconds: first airborne sample to landing (or now while live). */
    val flightTimeSeconds: Double?
        get() {
            val takeoff = takeoffTime ?: return null
            return ((landingTime ?: System.currentTimeMillis()) - takeoff) / 1000.0
        }

    private val airbornePoints: List<TrackPoint> get() = track.filter { !it.onGround }

    /**
     * Distance over the ground as ADS-B observed it: straight lines between
     * consecutive airborne reports. Across a reception gap that line is shorter
     * than the path really flown, so this is a floor, not a measurement.
     */
    val distanceFlownNM: Double
        get() {
            val pts = airbornePoints
            if (pts.size < 2) return 0.0
            var total = 0.0
            for (i in 1 until pts.size) total += GreatCircle.distanceNM(pts[i - 1].coordinate, pts[i].coordinate)
            return total
        }

    val maxAltitudeFt: Double? get() = airbornePoints.mapNotNull { it.altitudeFt }.maxOrNull()

    /** Ignores lone glitches in the ADS-B data: anything far above the typical speed doesn't count. */
    val maxGroundSpeedKt: Double?
        get() {
            val speeds = airbornePoints.mapNotNull { it.groundSpeedKt }.sorted()
            if (speeds.isEmpty()) return null
            val median = speeds[speeds.size / 2]
            val ceiling = maxOf(median * 1.8, median + 60)
            return speeds.lastOrNull { it <= ceiling } ?: median
        }

    val averageGroundSpeedKt: Double? get() = timeWeightedSpeed(airbornePoints)

    /** Average groundspeed while in the cruise band (within 85% of max altitude). */
    val cruiseGroundSpeedKt: Double?
        get() {
            val maxAlt = maxAltitudeFt ?: return null
            if (maxAlt <= 0) return null
            return timeWeightedSpeed(airbornePoints.filter { (it.altitudeFt ?: 0.0) >= maxAlt * 0.85 })
        }

    val routeTitle: String
        get() {
            val dep = departure?.ident ?: "———"
            val dest = destination?.ident ?: "———"
            val stops = (via ?: emptyList()).map { it.ident }
            return (listOf(dep) + stops + listOf(dest)).joinToString(" → ")
        }

    /** Whether this flight captured enough to be worth keeping in the logbook. */
    val isMeaningful: Boolean get() = takeoffTime != null && airbornePoints.size >= 2

    companion object {
        /**
         * Each report's speed counts for the time until the next report, so bursts
         * of fast polling don't outweigh quiet stretches. Gaps longer than two
         * minutes are left out.
         */
        fun timeWeightedSpeed(points: List<TrackPoint>): Double? {
            var weighted = 0.0
            var seconds = 0.0
            if (points.size > 1) {
                for (i in 0 until points.size - 1) {
                    val speed = points[i].groundSpeedKt ?: continue
                    val interval = (points[i + 1].time - points[i].time) / 1000.0
                    if (interval <= 0 || interval > 120) continue
                    weighted += speed * interval
                    seconds += interval
                }
            }
            if (seconds > 0) return weighted / seconds
            val speeds = points.mapNotNull { it.groundSpeedKt }
            return if (speeds.isEmpty()) null else speeds.sum() / speeds.size
        }
    }
}

/** A certificate, rating, or endorsement the pilot holds. */
@Serializable
data class RatingEntry(
    val id: String = newId(),
    val name: String = "",
    val dateEarned: Long? = null,
)

/** One step in the training checklist. */
@Serializable
data class TrainingMilestone(
    val id: String = newId(),
    val title: String,
    val completed: Boolean = false,
    val date: Long? = null,
) {
    companion object {
        /** Standard private-pilot journey, used to seed the checklist. */
        fun defaultSyllabus(): List<TrainingMilestone> = listOf(
            "First lesson", "First landing", "Pre-solo written", "First solo",
            "First solo cross-country", "Long solo cross-country", "Night training complete",
            "FAA written passed", "Checkride passed",
        ).map { TrainingMilestone(title = it) }
    }
}

/** Someone who gets the prepped "wheels up" / "landed safe" texts. */
@Serializable
data class TextRecipient(
    val id: String = newId(),
    val name: String = "",
    val phone: String = "",
)

/** The pilot's local profile card. Everything lives on the device. */
@Serializable
data class PilotProfile(
    val name: String = "",
    /** Free-form certificate/ratings headline, e.g. "Student Pilot" or "PPL · IR". */
    val certificateLine: String = "",
    /** Home airports, primary first. */
    val homeAirportIdents: List<String> = emptyList(),
    val avatarFileName: String? = null,
    val googleUserID: String? = null,
    val ratings: List<RatingEntry> = emptyList(),
    val milestones: List<TrainingMilestone> = TrainingMilestone.defaultSyllabus(),
    val flightTextRecipients: List<TextRecipient> = emptyList(),
    /** Certificate progress ring: the hours target (40 for private) and hours flown before TailTrack. */
    val trainingGoalHours: Double = 40.0,
    val priorHours: Double = 0.0,
) {
    val isSignedIn: Boolean get() = !googleUserID.isNullOrEmpty()
    val signedInProviders: String get() = if (isSignedIn) "Google" else ""
    val primaryHomeAirportIdent: String? get() = homeAirportIdents.firstOrNull()

    fun withHomeAirport(ident: String): PilotProfile {
        val code = ident.trim().uppercase()
        if (code.isEmpty() || homeAirportIdents.contains(code)) return this
        return copy(homeAirportIdents = homeAirportIdents + code)
    }

    fun withPrimaryHomeAirport(ident: String): PilotProfile {
        val index = homeAirportIdents.indexOf(ident)
        if (index <= 0) return this
        return copy(homeAirportIdents = listOf(ident) + homeAirportIdents.filterIndexed { i, _ -> i != index })
    }

    companion object {
        val certificatePresets = listOf(
            "Student Pilot", "Sport Pilot", "Private Pilot", "Private Pilot · Instrument",
            "Commercial Pilot", "Commercial · Instrument", "ATP", "CFI", "CFII",
        )
    }
}

/** One line in a flight's radio log: something heard on, or set from, the radio. */
@Serializable
data class RadioLogEntry(
    val id: String = newId(),
    val time: Long,
    val kind: Kind,
    val text: String,
    val detail: String? = null,
    /** Written by TailTrack from ADS-B or the ATIS feed, not typed in. */
    val isAutomatic: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitudeFt: Double? = null,
) {
    @Serializable
    enum class Kind(val label: String) {
        ATIS("ATIS"), FREQUENCY("Frequency"), CLEARANCE("Clearance"),
        SQUAWK("Squawk"), ALTIMETER("Altimeter"), NOTE("Note"),
    }
}

/** Transponder codes, as a pilot reads them. */
object Squawk {
    /** Four octal digits: each is 0–7. */
    fun isValid(code: String): Boolean = code.length == 4 && code.all { it in '0'..'7' }

    fun meaning(code: String): String = when (code) {
        "1200" -> "VFR, not talking to ATC"
        "7500" -> "Unlawful interference code"
        "7600" -> "Radio failure code"
        "7700" -> "Emergency code"
        "1202" -> "VFR glider"
        "1255" -> "Firefighting"
        "1277" -> "Search and rescue"
        else -> "Discrete code from ATC: flight following or a clearance"
    }

    fun isEmergency(code: String): Boolean = code in setOf("7500", "7600", "7700")
}

/** A live audio feed the pilot owns or has permission to use, such as their own airband receiver. */
@Serializable
data class RadioStream(
    val id: String = newId(),
    val name: String,
    val url: String,
)
