package com.orlandonell.tailtrack.domain

import java.util.Calendar
import java.util.TimeZone

/** A D-ATIS broadcast decoded into plain English. Anything not understood stays in [notices]. */
data class DecodedAtis(
    val information: String? = null,       // "Bravo"
    val issuedZulu: String? = null,        // "1856Z"
    val issuedAt: Long? = null,
    val wind: String? = null,
    val visibility: String? = null,
    val weather: List<String> = emptyList(),
    val sky: List<String> = emptyList(),
    val temperature: String? = null,
    val altimeter: String? = null,
    val approaches: List<String> = emptyList(),
    val landing: List<String> = emptyList(),
    val departing: List<String> = emptyList(),
    val notices: List<String> = emptyList(),
) {
    /** One line for the radio log: wind, altimeter, and the runway in use. */
    val kneeboardSummary: String
        get() {
            val parts = ArrayList<String>()
            wind?.let { parts += "Wind $it" }
            altimeter?.let { parts += "Altimeter $it" }
            (landing.firstOrNull() ?: departing.firstOrNull() ?: approaches.firstOrNull())?.let {
                parts += it.removeSuffix(".")
            }
            return parts.joinToString(" · ")
        }
}

/** Turns FAA D-ATIS text into readable parts. Pure and deterministic. */
object AtisDecoder {

    private class Builder {
        var information: String? = null
        var issuedZulu: String? = null
        var issuedAt: Long? = null
        var wind: String? = null
        var visibility: String? = null
        val weather = ArrayList<String>()
        val sky = ArrayList<String>()
        var temperature: String? = null
        var altimeter: String? = null
        val approaches = ArrayList<String>()
        val landing = ArrayList<String>()
        val departing = ArrayList<String>()
        val notices = ArrayList<String>()
        fun build() = DecodedAtis(information, issuedZulu, issuedAt, wind, visibility, weather, sky,
            temperature, altimeter, approaches, landing, departing, notices)
    }

    fun decode(raw: String, now: Long = System.currentTimeMillis()): DecodedAtis {
        val r = Builder()
        val text = raw.uppercase().replace("\n", " ").replace(Regex("\\(.*?\\)"), " ")

        // Sentences end with periods; frequencies like 118.1 keep their decimal point.
        val sentences = ArrayList<String>()
        for (piece in text.split(".")) {
            val last = sentences.lastOrNull()
            if (last != null && last.lastOrNull()?.isDigit() == true && piece.firstOrNull()?.isDigit() == true) {
                sentences[sentences.size - 1] = "$last.$piece"
            } else sentences += piece
        }
        for (s in sentences.map { it.trim() }.filter { it.isNotEmpty() }) {
            val tokens = s.split(" ").filter { it.isNotEmpty() }
            if (decodeWeather(tokens, r, now)) continue

            val words = tokens.map { it.trim { c -> !c.isLetterOrDigit() && c != '/' } }.toSet()
            if ("ADVS" in words || "ADVISE" in words || (s.startsWith("NOTAMS") && tokens.size <= 1)) continue
            val plain = plainEnglish(tokens)
            if (plain.isEmpty()) continue
            when {
                words.any { it in setOf("APCH", "APCHS", "APPROACH", "APPROACHES", "VISUAL") } -> r.approaches += plain
                words.any { it in setOf("LNDG", "LDG", "LANDING", "ARRIVING", "ARRIVALS") } -> r.landing += plain
                words.any { it in setOf("DEPG", "DEPTG", "DEPARTING", "DEPARTURES") } -> r.departing += plain
                else -> r.notices += plain
            }
        }
        return r.build()
    }

    private fun decodeWeather(tokens: List<String>, r: Builder, now: Long): Boolean {
        val cleaned = tokens.map { it.trim(',', ';') }
        val awaitingTime = r.issuedZulu == null
        val isWeather = cleaned.withIndex().any { (i, token) ->
            decodeWind(token) != null ||
                match(token, "^[AQ]\\d{4}$") != null ||
                (awaitingTime && match(token, "^\\d{4}Z$") != null) ||
                ((token == "INFO" || token == "INFORMATION") && i + 1 < cleaned.size && phonetic[cleaned[i + 1]] != null)
        }
        if (!isWeather) return false

        var matched = false
        var inRemarks = false
        var index = 0
        while (index < tokens.size) {
            val token = tokens[index].trim(',', ';')
            try {
                if (inRemarks) continue
                if (token == "RMK") { inRemarks = true; matched = true; continue }
                if ((token == "INFO" || token == "INFORMATION") && index + 1 < tokens.size && r.information == null) {
                    val letter = tokens[index + 1].trim { !it.isLetterOrDigit() }
                    val word = if (letter.length == 1) phonetic[letter] else null
                    if (word != null) { r.information = word; index += 1; matched = true; continue }
                }
                val time = match(token, "^(\\d{2})(\\d{2})Z$")
                if (time != null && r.issuedZulu == null) {
                    r.issuedZulu = token
                    r.issuedAt = zuluDate(time[1].toInt(), time[2].toInt(), now)
                    matched = true; continue
                }
                val wind = decodeWind(token)
                if (wind != null) { r.wind = wind; matched = true; continue }
                val range = match(token, "^(\\d{3})V(\\d{3})$")
                if (range != null && r.wind != null) {
                    r.wind = r.wind + ", varying ${range[1]}°–${range[2]}°"; matched = true; continue
                }
                if (Regex("^\\d$").matches(token) && index + 1 < tokens.size) {
                    val fraction = match(tokens[index + 1], "^(\\d/\\d)SM$")
                    if (fraction != null) {
                        r.visibility = "$token ${fraction[1]} statute miles"
                        index += 1; matched = true; continue
                    }
                }
                val vis = match(token, "^([PM])?(\\d{1,2}|\\d/\\d)SM$")
                if (vis != null) {
                    val amount = vis[2]
                    r.visibility = when (vis[1]) {
                        "P" -> "Better than $amount statute miles"
                        "M" -> "Less than $amount statute mile"
                        else -> "$amount statute mile${if (amount == "1") "" else "s"}"
                    }
                    matched = true; continue
                }
                val sky = decodeSky(token)
                if (sky != null) { r.sky += sky; matched = true; continue }
                if (r.temperature == null) {
                    val t = match(token, "^(M?\\d{2})/(M?\\d{2})?$")
                    if (t != null && (t[2].isEmpty() || celsiusValue(t[2]) <= celsiusValue(t[1]))) {
                        var s = "${celsiusValue(t[1])}°C"
                        if (t[2].isNotEmpty()) s += ", dew point ${celsiusValue(t[2])}°C"
                        r.temperature = s; matched = true; continue
                    }
                }
                val alt = match(token, "^A(\\d{2})(\\d{2})$")
                if (alt != null) { r.altimeter = "${alt[1]}.${alt[2]} inHg"; matched = true; continue }
                val qnh = match(token, "^Q(\\d{4})$")
                if (qnh != null) { r.altimeter = "${qnh[1].toInt()} hPa"; matched = true; continue }
                val wx = decodePhenomena(token)
                if (wx != null) { r.weather += wx; matched = true; continue }
            } finally {
                index += 1
            }
        }
        return matched
    }

    private fun decodeWind(token: String): String? {
        val w = match(token, "^(VRB|\\d{3})(\\d{2,3})(?:G(\\d{2,3}))?KT$") ?: return null
        val speed = w[2].toIntOrNull() ?: 0
        if (speed == 0) return "Calm"
        var text = if (w[1] == "VRB") "Variable at $speed kt" else "${w[1]}° at $speed kt"
        if (w[3].isNotEmpty()) w[3].toIntOrNull()?.let { text += ", gusting $it kt" }
        return text
    }

    private fun decodeSky(token: String): String? {
        if (token == "CLR" || token == "SKC") return "Clear"
        val s = match(token, "^(FEW|SCT|BKN|OVC|VV)(\\d{3})(CB|TCU)?$") ?: return null
        val hundreds = s[2].toIntOrNull() ?: return null
        val names = mapOf("FEW" to "Few", "SCT" to "Scattered", "BKN" to "Broken", "OVC" to "Overcast",
            "VV" to "Sky obscured, vertical visibility")
        val height = "%,d".format(java.util.Locale.US, hundreds * 100)
        var text = "${names[s[1]] ?: s[1]} at $height ft"
        if (s[3] == "CB") text += " (cumulonimbus)"
        if (s[3] == "TCU") text += " (towering cumulus)"
        if (s[1] in setOf("BKN", "OVC", "VV")) text += " · ceiling"
        return text
    }

    private fun decodePhenomena(token: String): String? {
        val p = match(token, "^([-+]|VC)?(MI|PR|BC|DR|BL|SH|TS|FZ)?((?:DZ|RA|SN|SG|IC|PL|GR|GS|UP|BR|FG|FU|VA|DU|SA|HZ|PY|PO|SQ|FC|SS|DS)+)$")
            ?: return null
        val intensity = mapOf("-" to "Light", "+" to "Heavy", "VC" to "In the vicinity:")[p[1]]
        val descriptor = mapOf("MI" to "shallow", "PR" to "partial", "BC" to "patches of", "DR" to "drifting",
            "BL" to "blowing", "SH" to "showers of", "TS" to "thunderstorm with", "FZ" to "freezing")[p[2]]
        val names = mapOf("DZ" to "drizzle", "RA" to "rain", "SN" to "snow", "SG" to "snow grains",
            "IC" to "ice crystals", "PL" to "ice pellets", "GR" to "hail", "GS" to "small hail",
            "UP" to "unknown precipitation", "BR" to "mist", "FG" to "fog", "FU" to "smoke",
            "VA" to "volcanic ash", "DU" to "dust", "SA" to "sand", "HZ" to "haze", "PY" to "spray",
            "PO" to "dust whirls", "SQ" to "squalls", "FC" to "funnel cloud", "SS" to "sandstorm", "DS" to "duststorm")
        val what = p[3].chunked(2).mapNotNull { names[it] }.joinToString(" and ")
        val phrase = listOfNotNull(intensity, descriptor, what).joinToString(" ")
        if (phrase.isEmpty()) return null
        return phrase.replaceFirstChar { it.uppercase() }
    }

    private fun plainEnglish(tokens: List<String>): String {
        val words = tokens.mapNotNull { token ->
            val core = token.trim(',', ';', ':')
            val trailing = token.drop(core.length)
            if (core.isEmpty()) return@mapNotNull null
            val word = when {
                abbreviations[core] != null -> abbreviations.getValue(core)
                core in keepAsIs || core.any { it.isDigit() } || core.length == 1 ||
                    (core.length == 2 && core !in shortWords) -> core
                else -> core.lowercase()
            }
            word + trailing
        }
        val sentence = words.joinToString(" ")
        if (sentence.isEmpty()) return ""
        return sentence.replaceFirstChar { it.uppercase() } + "."
    }

    val phonetic = mapOf(
        "A" to "Alpha", "B" to "Bravo", "C" to "Charlie", "D" to "Delta", "E" to "Echo", "F" to "Foxtrot",
        "G" to "Golf", "H" to "Hotel", "I" to "India", "J" to "Juliett", "K" to "Kilo", "L" to "Lima",
        "M" to "Mike", "N" to "November", "O" to "Oscar", "P" to "Papa", "Q" to "Quebec", "R" to "Romeo",
        "S" to "Sierra", "T" to "Tango", "U" to "Uniform", "V" to "Victor", "W" to "Whiskey",
        "X" to "X-ray", "Y" to "Yankee", "Z" to "Zulu",
    )

    private val shortWords = setOf("IN", "ON", "TO", "OF", "AT", "BE", "IS", "OR", "NO", "UP", "AN", "AS",
        "BY", "IT", "IF", "DO", "GO", "WE", "US", "ME", "MY", "SO", "AM")

    private val keepAsIs = setOf("ILS", "RNAV", "GPS", "VOR", "LOC", "DME", "LDA", "NDB", "RNP", "PAPI", "VASI",
        "ALS", "ASR", "RVR", "ATC", "ATIS", "VFR", "IFR", "SID", "STAR", "CTAF", "UNICOM", "AGL", "MSL", "NM",
        "FICON", "TFR", "LAHSO", "UAS", "NOTAM", "PCL", "MALSR", "REIL", "HIRL", "TDZ")

    private val abbreviations = mapOf(
        "APCH" to "approach", "APCHS" to "approaches", "APP" to "approach", "ARR" to "arrival",
        "ARRS" to "arrivals", "DEP" to "departure", "DEPS" to "departures", "DEPG" to "departing",
        "DEPTG" to "departing", "LNDG" to "landing", "LDG" to "landing", "RWY" to "runway",
        "RWYS" to "runways", "TWY" to "taxiway", "TWYS" to "taxiways", "CLSD" to "closed",
        "BTN" to "between", "BTWN" to "between", "VCNTY" to "vicinity", "ARPT" to "airport",
        "ACFT" to "aircraft", "CTC" to "contact", "FREQ" to "frequency", "OPS" to "operations",
        "OPN" to "open", "SIMUL" to "simultaneous", "SIMULT" to "simultaneous", "PARL" to "parallel",
        "LCL" to "local", "OTS" to "out of service", "U/S" to "unserviceable", "AVBL" to "available",
        "UNAVBL" to "unavailable", "ACTV" to "active", "INOP" to "inoperative", "ACT" to "activity",
        "WI" to "within", "FT" to "feet", "FLT" to "flight", "HDG" to "heading", "CLNC" to "clearance",
        "DEL" to "delivery", "GND" to "ground", "TWR" to "tower", "CONST" to "construction",
        "CONSTR" to "construction", "EQUIP" to "equipment", "TFC" to "traffic", "PRKG" to "parking",
        "RMP" to "ramp", "LGT" to "light", "LGTS" to "lights", "LGTD" to "lighted", "OBST" to "obstruction",
        "SFC" to "surface", "WND" to "wind", "INFO" to "information", "INSTRS" to "instructions",
        "INSTR" to "instruction", "REQ" to "request", "REQD" to "required", "HAZ" to "hazard",
        "MAINT" to "maintenance", "PTRN" to "pattern", "ALT" to "altitude", "ALTM" to "altimeter",
        "EXPT" to "expect", "EXP" to "expect", "VIS" to "visibility", "VSBY" to "visibility",
        "BRKG" to "braking", "ACTN" to "action", "CNTRLN" to "centerline", "THR" to "threshold",
        "DSPLCD" to "displaced", "NOTAMS" to "NOTAMs", "ASSOC" to "associated", "AUTH" to "authorized",
        "BCN" to "beacon", "CAUTN" to "caution", "CHG" to "change", "DLA" to "delay", "DLY" to "daily",
        "FLD" to "field", "HEL" to "helicopter", "HELI" to "helicopter", "INTL" to "international",
        "OBSC" to "obscured", "PERM" to "permanent", "PSN" to "position", "PROC" to "procedure",
        "PROCS" to "procedures", "RDR" to "radar", "SVC" to "service", "TEMP" to "temporary",
        "TKOF" to "takeoff", "TRML" to "terminal", "UFN" to "until further notice", "VEH" to "vehicle",
        "WIP" to "work in progress", "XNG" to "crossing", "DEPARTURE" to "departure",
    )

    /** Capture groups of a whole-token regex match (unmatched groups as ""); null if no match. */
    private fun match(token: String, pattern: String): List<String>? {
        val m = Regex(pattern).find(token) ?: return null
        return m.groups.map { it?.value ?: "" }
    }

    private fun celsiusValue(v: String): Int =
        if (v.startsWith("M")) -(v.drop(1).toIntOrNull() ?: 0) else (v.toIntOrNull() ?: 0)

    private fun zuluDate(hour: Int, minute: Int, now: Long): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.timeInMillis = now
        cal.set(Calendar.HOUR_OF_DAY, hour); cal.set(Calendar.MINUTE, minute)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        if (cal.timeInMillis > now + 10 * 60_000) cal.add(Calendar.DAY_OF_YEAR, -1)
        return cal.timeInMillis
    }
}
