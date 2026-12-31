package com.orlandonell.tailtrack.data

import com.orlandonell.tailtrack.domain.AtisDecoder
import com.orlandonell.tailtrack.domain.DecodedAtis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/** Current weather (METAR) and forecast (TAF) for an airport, from aviationweather.gov. */
data class AirportWeather(
    val ident: String,
    val raw: String,
    val flightCategory: String?,   // VFR / MVFR / IFR / LIFR
    val windSummary: String?,
    val visibility: String?,
    val temperatureC: Double?,
    val taf: String?,
)

class WeatherService(private val http: OkHttpClient = AdsbClient.defaultHttp()) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private suspend fun get(url: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url(url).header("User-Agent", AdsbClient.USER_AGENT).build()).execute().use {
                if (it.isSuccessful) it.body?.string() else null
            }
        }.getOrNull()
    }

    suspend fun metars(idents: List<String>): List<AirportWeather> = coroutineScope {
        val codes = idents.map { it.trim().uppercase() }.filter { it.isNotEmpty() }
        if (codes.isEmpty()) return@coroutineScope emptyList()
        val tafs = async { tafs(codes) }
        val body = get("https://aviationweather.gov/api/data/metar?ids=${codes.joinToString(",")}&format=json")
            ?: return@coroutineScope emptyList()
        val rows = runCatching { json.parseToJsonElement(body).jsonArray }.getOrNull() ?: return@coroutineScope emptyList()
        val forecasts = tafs.await()
        rows.mapNotNull { el ->
            val row = el as? JsonObject ?: return@mapNotNull null
            val ident = row.s("icaoId") ?: return@mapNotNull null
            val raw = row.s("rawOb") ?: return@mapNotNull null
            var wind: String? = null
            val speed = row.n("wspd")?.toInt()
            if (speed != null) {
                wind = if (speed == 0) "Calm" else {
                    val dirNum = row.n("wdir")?.toInt()
                    val dir = dirNum?.let { "%03d°".format(it) } ?: if (row.s("wdir") == "VRB") "Variable" else "—"
                    var t = "$dir at $speed kt"
                    row.n("wgst")?.toInt()?.let { t += " (G$it)" }
                    t
                }
            }
            val vis = row.n("visib")?.let { v -> if (v % 1.0 == 0.0) "${v.toInt()} SM" else "$v SM" }
                ?: row.s("visib")?.let { "$it SM" }
            AirportWeather(ident, raw, row.s("fltCat"), wind, vis, row.n("temp"), forecasts[ident])
        }
    }

    private suspend fun tafs(codes: List<String>): Map<String, String> {
        val body = get("https://aviationweather.gov/api/data/taf?ids=${codes.joinToString(",")}&format=json") ?: return emptyMap()
        val rows = runCatching { json.parseToJsonElement(body).jsonArray }.getOrNull() ?: return emptyMap()
        val out = HashMap<String, String>()
        for (el in rows) {
            val o = el as? JsonObject ?: continue
            val id = o.s("icaoId") ?: continue
            val raw = o.s("rawTAF")?.takeIf { it.isNotEmpty() } ?: continue
            out[id] = raw
        }
        return out
    }
}

private fun JsonObject.s(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.content
private fun JsonObject.n(k: String): Double? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull

// region ATIS

/** One digital ATIS broadcast. */
data class AtisReport(val airport: String, val kind: Kind, val letter: String?, val text: String) {
    enum class Kind { ARRIVAL, COMBINED, DEPARTURE }
    val id get() = "$airport-$kind"
    val title get() = when (kind) { Kind.COMBINED -> "ATIS"; Kind.ARRIVAL -> "Arrival ATIS"; Kind.DEPARTURE -> "Departure ATIS" }
    val decoded: DecodedAtis get() = AtisDecoder.decode(text)
}

/**
 * Digital ATIS from the FAA's D-ATIS feed via the free mirror at datis.clowd.io.
 * D-ATIS exists at roughly eighty larger US airports only; others get an empty answer.
 */
class AtisService(private val http: OkHttpClient = AdsbClient.defaultHttp()) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val faaCode = Regex("^(K[A-Z]{3}|P[A-Z]{3}|TJ[A-Z]{2}|TI[A-Z]{2})$")

    suspend fun reports(idents: List<String>): Map<String, List<AtisReport>> = coroutineScope {
        idents.map { it.uppercase() }.distinct().map { id -> async { id to reports(id) } }
            .map { it.await() }.filter { it.second.isNotEmpty() }.toMap()
    }

    suspend fun reports(ident: String): List<AtisReport> = withContext(Dispatchers.IO) {
        val code = ident.uppercase()
        if (!faaCode.matches(code)) return@withContext emptyList()
        val body = runCatching {
            http.newCall(Request.Builder().url("https://datis.clowd.io/api/$code").header("User-Agent", AdsbClient.USER_AGENT).build())
                .execute().use { if (it.isSuccessful) it.body?.string() else null }
        }.getOrNull() ?: return@withContext emptyList()
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return@withContext emptyList()
        val rows = when (root) { is JsonArray -> root.mapNotNull { it as? JsonObject }; is JsonObject -> listOf(root); else -> emptyList() }
        rows.mapNotNull { row ->
            val text = (row.s("datis") ?: row.s("text"))?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val type = (row.s("type") ?: "").lowercase()
            val kind = when { type.startsWith("arr") -> AtisReport.Kind.ARRIVAL; type.startsWith("dep") -> AtisReport.Kind.DEPARTURE; else -> AtisReport.Kind.COMBINED }
            AtisReport(code, kind, row.s("code")?.uppercase() ?: letterIn(text), text)
        }.sortedBy { it.kind.name.lowercase() }
    }

    companion object {
        /** "SFO ATIS INFO B 1856Z" → "B". */
        fun letterIn(text: String): String? =
            Regex("\\bINFO(?:RMATION)?\\s+([A-Z])\\b").find(text.uppercase())?.groupValues?.get(1)
    }
}

// endregion

// region Frequencies

@Serializable
data class AirportFrequency(val type: String, val description: String, val mhz: Double) {
    val isWeatherBroadcast: Boolean
        get() = "$type $description".uppercase().let { h -> listOf("ATIS", "AWOS", "ASOS", "AWIS").any { h.contains(it) } }

    /** "125.90", "135.275", "119.65": the way pilots write them. */
    val formatted: String
        get() {
            var t = "%.3f".format(java.util.Locale.US, mhz)
            while (t.endsWith("0") && t.substringAfter('.').length > 2) t = t.dropLast(1)
            return t
        }

    val label: String
        get() {
            val names = mapOf("TWR" to "Tower", "GND" to "Ground", "CLD" to "Clearance", "CTAF" to "CTAF",
                "UNIC" to "UNICOM", "ATIS" to "ATIS", "AWOS" to "AWOS", "ASOS" to "ASOS")
            val d = description.trim()
            if (type in listOf("AWOS", "ASOS", "ATIS") && d.uppercase().startsWith(type)) return d.uppercase()
            return names[type] ?: d.ifEmpty { type }.lowercase().replaceFirstChar { it.uppercase() }
        }

    val sortRank: Int
        get() = if (isWeatherBroadcast) 0 else mapOf("CLD" to 1, "GND" to 2, "TWR" to 3, "CTAF" to 4, "UNIC" to 5)[type] ?: 6
}

/** Airport radio frequencies from OurAirports (public domain), cached and refreshed monthly. */
class FrequencyDirectory(private val cacheDir: File, private val http: OkHttpClient = AdsbClient.defaultHttp()) {
    private val sources = listOf(
        "https://davidmegginson.github.io/ourairports-data/airport-frequencies.csv",
        "https://raw.githubusercontent.com/davidmegginson/ourairports-data/main/airport-frequencies.csv",
    )
    private val kept = setOf("ATIS", "AWOS", "ASOS", "AWIS", "CLD", "GND", "TWR", "CTAF", "UNIC")
    private val maxAge = 30L * 86_400_000
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = MapSerializer(String.serializer(), ListSerializer(AirportFrequency.serializer()))
    private val cacheFile get() = File(cacheDir, "airport-frequencies.json")
    @Volatile private var table: Map<String, List<AirportFrequency>>? = null
    private val mutex = kotlinx.coroutines.sync.Mutex()

    /** Changes pilots have reported that the community data hasn't caught up with yet. */
    private val corrections = mapOf("KSQL" to listOf(AirportFrequency("GND", "GROUND", 118.025)))

    suspend fun frequencies(ident: String): List<AirportFrequency> {
        val key = ident.uppercase()
        val list = (loadTable()[key] ?: emptyList()).toMutableList()
        for (fix in corrections[key] ?: emptyList()) {
            list.removeAll { it.type.uppercase() == fix.type }
            list += fix
        }
        return list.sortedWith(compareBy({ it.sortRank }, { it.mhz }))
    }

    private suspend fun loadTable(): Map<String, List<AirportFrequency>> = mutex.withLock_ {
        table?.let { return@withLock_ it }
        val result = cachedOrDownloaded()
        if (result.isNotEmpty()) table = result
        result
    }

    private suspend fun cachedOrDownloaded(): Map<String, List<AirportFrequency>> = withContext(Dispatchers.IO) {
        val f = cacheFile
        val cached = if (f.exists()) runCatching { json.decodeFromString(serializer, f.readText()) }.getOrNull() else null
        if (cached != null && System.currentTimeMillis() - f.lastModified() < maxAge) return@withContext cached
        for (url in sources) {
            val text = runCatching {
                http.newCall(Request.Builder().url(url).header("User-Agent", AdsbClient.USER_AGENT).build()).execute()
                    .use { if (it.isSuccessful) it.body?.string() else null }
            }.getOrNull() ?: continue
            val parsed = parse(text)
            if (parsed.size < 1000) continue
            runCatching { f.writeText(json.encodeToString(serializer, parsed)) }
            return@withContext parsed
        }
        cached ?: emptyMap()
    }

    fun clearCache() { cacheFile.delete(); table = null }

    /** airport-frequencies.csv: id,airport_ref,airport_ident,type,description,frequency_mhz */
    fun parse(text: String): Map<String, List<AirportFrequency>> {
        val lines = text.lineSequence().filter { it.isNotBlank() }.iterator()
        if (!lines.hasNext()) return emptyMap()
        val header = AirportStore.splitCsvLine(lines.next())
        val identCol = header.indexOf("airport_ident").takeIf { it >= 0 } ?: return emptyMap()
        val typeCol = header.indexOf("type").takeIf { it >= 0 } ?: return emptyMap()
        val mhzCol = header.indexOf("frequency_mhz").takeIf { it >= 0 } ?: return emptyMap()
        val descCol = header.indexOf("description").takeIf { it >= 0 }
        val need = maxOf(identCol, typeCol, mhzCol)
        val table = HashMap<String, MutableList<AirportFrequency>>()
        while (lines.hasNext()) {
            val f = AirportStore.splitCsvLine(lines.next().trim())
            if (f.size <= need) continue
            val mhz = f[mhzCol].toDoubleOrNull()?.takeIf { it > 100 } ?: continue
            val type = f[typeCol].uppercase()
            val freq = AirportFrequency(type, descCol?.takeIf { it < f.size }?.let { f[it] } ?: "", mhz)
            if (type !in kept && !freq.isWeatherBroadcast) continue
            val list = table.getOrPut(f[identCol].uppercase()) { ArrayList() }
            if (freq !in list) list += freq
        }
        return table
    }
}

private suspend inline fun <T> kotlinx.coroutines.sync.Mutex.withLock_(crossinline block: suspend () -> T): T {
    lock()
    try { return block() } finally { unlock() }
}

// endregion
