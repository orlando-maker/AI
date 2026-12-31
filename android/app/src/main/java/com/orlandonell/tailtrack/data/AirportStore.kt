package com.orlandonell.tailtrack.data

import android.content.Context
import com.orlandonell.tailtrack.domain.GreatCircle
import com.orlandonell.tailtrack.model.Airport
import com.orlandonell.tailtrack.model.LatLon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import kotlin.math.abs

/**
 * Airport database. Ships with a curated starter list so the app works out
 * of the box, and can download the full worldwide OurAirports dataset
 * (public domain) on demand, cached locally as JSON.
 */
class AirportStore(private val context: Context, private val http: OkHttpClient = AdsbClient.defaultHttp()) {

    data class State(
        val usingFullDatabase: Boolean = false,
        val isDownloading: Boolean = false,
        val downloadError: String? = null,
        val lastUpdated: Long? = null,
        val count: Int = 0,
    ) {
        val cacheIsStale: Boolean get() = lastUpdated == null || System.currentTimeMillis() - lastUpdated > 30L * 86_400_000
        val statusDescription: String
            get() = if (usingFullDatabase) "%,d airports (OurAirports)".format(count)
            else "%,d built-in airports — download the full database for worldwide coverage".format(count)
    }

    private class SearchKey(val ident: String, val iata: String?, val name: String, val municipality: String)

    @Volatile private var airports: List<Airport> = emptyList()
    @Volatile private var byIdent: Map<String, Airport> = emptyMap()
    @Volatile private var byIata: Map<String, Airport> = emptyMap()
    @Volatile private var keys: List<SearchKey> = emptyList()

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val json = Json { ignoreUnknownKeys = true }
    private val cacheFile get() = File(context.filesDir, "airports-full.json")

    companion object {
        private const val CSV_URL = "https://davidmegginson.github.io/ourairports-data/airports.csv"

        /** Airports renamed before the free database catches up. */
        private val renamedCodes = mapOf("KDJT" to "KPBI", "DJT" to "KPBI")
        private val homeRegions = setOf("US", "CA", "MX", "GU", "MP", "PR", "VI", "BS", "KY", "JM", "DO", "BM", "TC")

        private fun regionRank(a: Airport): Int =
            if ((a.region?.substringBefore('-') ?: "") in homeRegions) 0 else 1

        private fun sizeRank(a: Airport) = when (a.kind) { "large_airport" -> 0; "medium_airport" -> 1; else -> 2 }

        fun parseOurAirportsCsv(text: String): List<Airport> {
            val lines = text.lineSequence().filter { it.isNotEmpty() }.iterator()
            if (!lines.hasNext()) return emptyList()
            val header = splitCsvLine(lines.next())
            fun col(n: String) = header.indexOf(n).takeIf { it >= 0 }
            val identCol = col("ident") ?: return emptyList()
            val typeCol = col("type") ?: return emptyList()
            val nameCol = col("name") ?: return emptyList()
            val latCol = col("latitude_deg") ?: return emptyList()
            val lonCol = col("longitude_deg") ?: return emptyList()
            val elevCol = col("elevation_ft"); val regionCol = col("iso_region")
            val muniCol = col("municipality"); val iataCol = col("iata_code")
            val keep = setOf("small_airport", "medium_airport", "large_airport", "seaplane_base")
            val need = maxOf(identCol, typeCol, nameCol, latCol, lonCol)
            val out = ArrayList<Airport>(60_000)
            while (lines.hasNext()) {
                val f = splitCsvLine(lines.next())
                if (f.size <= need || f[typeCol] !in keep) continue
                val lat = f[latCol].toDoubleOrNull() ?: continue
                val lon = f[lonCol].toDoubleOrNull() ?: continue
                val ident = f[identCol]
                if (ident.isEmpty()) continue
                fun field(i: Int?) = i?.takeIf { it < f.size }?.let { f[it] }?.ifEmpty { null }
                out += Airport(ident, f[nameCol], lat, lon, field(elevCol)?.toDoubleOrNull()?.toInt(),
                    field(iataCol), field(muniCol), field(regionCol), f[typeCol])
            }
            return out
        }

        /** Minimal RFC-4180 splitter (quoted fields with commas and doubled quotes). */
        fun splitCsvLine(line: String): List<String> {
            val fields = ArrayList<String>()
            val cur = StringBuilder()
            var inQuotes = false
            var i = 0
            while (i < line.length) {
                val ch = line[i]
                if (inQuotes) {
                    if (ch == '"') {
                        if (i + 1 < line.length && line[i + 1] == '"') { cur.append('"'); i++ } else inQuotes = false
                    } else cur.append(ch)
                } else when (ch) {
                    '"' -> inQuotes = true
                    ',' -> { fields += cur.toString(); cur.clear() }
                    '\r' -> {}
                    else -> cur.append(ch)
                }
                i++
            }
            fields += cur.toString()
            return fields
        }
    }

    /** Loads the starter list instantly, then swaps in the cached full database if present. */
    suspend fun load() = withContext(Dispatchers.IO) {
        val starter = runCatching {
            context.assets.open("airports-starter.json").use { json.decodeFromString(ListSerializer(Airport.serializer()), it.readBytes().decodeToString()) }
        }.getOrDefault(emptyList())
        apply(starter, full = false, updated = null)
        val f = cacheFile
        if (f.exists()) {
            val list = runCatching { json.decodeFromString(ListSerializer(Airport.serializer()), f.readText()) }.getOrNull()
            if (list != null && list.size > 1000) apply(list, true, f.lastModified())
        }
    }

    private fun apply(list: List<Airport>, full: Boolean, updated: Long?) {
        airports = list
        byIdent = list.associateBy({ it.ident.uppercase() }, { it }).let { m ->
            val out = LinkedHashMap<String, Airport>(); for (a in list) out.putIfAbsent(a.ident.uppercase(), a); out
        }
        val iata = LinkedHashMap<String, Airport>()
        for (a in list) a.iata?.let { iata.putIfAbsent(it.uppercase(), a) }
        byIata = iata
        keys = list.map { SearchKey(it.ident.uppercase(), it.iata?.uppercase(), it.name.uppercase(), it.municipality?.uppercase() ?: "") }
        _state.value = _state.value.copy(usingFullDatabase = full, lastUpdated = updated, count = list.size)
    }

    fun lookup(code: String): Airport? {
        val c = code.trim().uppercase()
        if (c.isEmpty()) return null
        renamedCodes[c]?.let { t -> byIdent[t]?.let { return it } }
        return byIdent[c] ?: airports.firstOrNull { it.iata == c }
    }

    fun search(query: String, limit: Int = 40): List<Airport> {
        val q = query.trim().uppercase()
        if (q.isEmpty()) return emptyList()
        val exact = ArrayList<Airport>()
        val exactIdents = HashSet<String>()
        fun addExact(a: Airport?) { if (a != null && exactIdents.add(a.ident.uppercase())) exact += a }
        renamedCodes[q]?.let { addExact(byIdent[it]) }
        addExact(byIdent[q]); addExact(byIata[q])
        if (q.length == 3) addExact(byIdent["K$q"])

        val identPrefix = ArrayList<Airport>()
        val other = ArrayList<Airport>()
        val prefixCap = limit * 2
        val list = airports
        for ((i, k) in keys.withIndex()) {
            if (identPrefix.size >= prefixCap && other.size >= limit) break
            if (k.ident in exactIdents) continue
            if (k.ident.startsWith(q) || (q.length == 3 && k.ident.startsWith("K$q"))) {
                if (identPrefix.size < prefixCap) identPrefix += list[i]
            } else if (other.size < limit && (k.name.contains(q) || k.municipality.contains(q))) other += list[i]
        }
        identPrefix.sortWith(compareBy<Airport>({ it.ident.length }, { regionRank(it) }, { sizeRank(it) }))
        other.sortWith(compareBy<Airport>({ regionRank(it) }, { sizeRank(it) }))
        return (exact + identPrefix + other).take(limit)
    }

    /** Closest airport to a coordinate, for auto-detecting departure and landing fields. */
    fun nearest(to: LatLon, withinNm: Double = 8.0): Airport? {
        var best: Airport? = null
        var bestDist = withinNm
        for (a in airports) {
            if (abs(a.latitude - to.lat) > 0.6) continue
            var lonDiff = abs(a.longitude - to.lon)
            if (lonDiff > 180) lonDiff = 360 - lonDiff
            if (lonDiff > 0.8) continue
            val d = GreatCircle.distanceNM(to, a.coordinate)
            if (d < bestDist) { best = a; bestDist = d }
        }
        return best
    }

    suspend fun downloadFullDatabase() {
        if (_state.value.isDownloading) return
        _state.value = _state.value.copy(isDownloading = true, downloadError = null)
        try {
            val parsed = withContext(Dispatchers.IO) {
                val req = Request.Builder().url(CSV_URL).header("User-Agent", AdsbClient.USER_AGENT).build()
                val text = http.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) error("HTTP ${r.code}")
                    r.body!!.string()
                }
                val list = parseOurAirportsCsv(text)
                require(list.size > 1000) { "Unexpected airport data" }
                cacheFile.writeText(json.encodeToString(ListSerializer(Airport.serializer()), list))
                list
            }
            apply(parsed, true, System.currentTimeMillis())
            _state.value = _state.value.copy(isDownloading = false)
        } catch (e: Exception) {
            _state.value = _state.value.copy(isDownloading = false, downloadError = e.message ?: "Download failed")
        }
    }

    /** Wipes the downloaded database (Delete Account / reset). */
    fun clearCache() { cacheFile.delete() }
}
