package com.orlandonell.tailtrack.data

import com.orlandonell.tailtrack.model.TrackPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/** One decoded live position report for an aircraft. */
data class AdsbSnapshot(
    val hex: String,
    val registration: String?,
    val callsign: String?,
    val latitude: Double,
    val longitude: Double,
    val baroAltitudeFt: Double?,   // null when the aircraft reports "ground"
    val geoAltitudeFt: Double?,
    val groundSpeedKt: Double?,
    val trackDeg: Double?,
    val verticalRateFpm: Double?,
    val onGround: Boolean,
    val squawk: String?,
    val typeCode: String?,
    val positionAgeSeconds: Double,
    val fetchedAt: Long,
    val source: String,
)

/** Another aircraft near the tracked one: the live traffic layer. */
data class NearbyAircraft(
    val hex: String,
    val label: String,
    val latitude: Double,
    val longitude: Double,
    val altitudeFt: Double?,
    val groundSpeedKt: Double?,
    val trackDeg: Double?,
    val onGround: Boolean,
)

class AdsbException(message: String) : IOException(message)

/**
 * Fetches live state from community ADS-B networks.
 *
 * adsb.lol publishes its data under the Open Database License, which allows
 * an app with attribution; other networks do not, so TailTrack uses adsb.lol
 * alone. No device location is ever used: aircraft are looked up by identity.
 */
class AdsbClient(
    private val http: OkHttpClient = defaultHttp(),
    private val v2Base: String = "https://api.adsb.lol/v2",
    private val globeHosts: List<String> = listOf("https://globe.adsb.lol"),
) {
    companion object {
        const val USER_AGENT = "TailTrack Android"

        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        /** Strips a gzip wrapper if present; anything else passes through untouched. */
        fun gunzipIfNeeded(data: ByteArray): ByteArray {
            if (data.size < 18 || data[0] != 0x1f.toByte() || data[1] != 0x8b.toByte()) return data
            return try {
                GZIPInputStream(ByteArrayInputStream(data)).use { it.readBytes() }
            } catch (_: IOException) {
                data
            }
        }

        private fun utcDayStart(ms: Long): Long = Calendar.getInstance(TimeZone.getTimeZone("UTC")).run {
            timeInMillis = ms
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            timeInMillis
        }

        private fun utcParts(ms: Long): Triple<Int, Int, Int> = Calendar.getInstance(TimeZone.getTimeZone("UTC")).run {
            timeInMillis = ms
            Triple(get(Calendar.YEAR), get(Calendar.MONTH) + 1, get(Calendar.DAY_OF_MONTH))
        }

        private const val DAY_MS = 86_400_000L
    }

    private suspend fun getBytes(url: String): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        http.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw AdsbException("HTTP ${resp.code}")
            resp.body?.bytes() ?: throw AdsbException("Empty body")
        }
    }

    // region Live snapshot

    /**
     * Looks up the aircraft by Mode S hex if known, else by callsign (crew
     * mode), else by registration. Returns null when the network is reachable
     * but the aircraft isn't currently broadcasting; throws when it can't be reached.
     */
    suspend fun snapshot(hex: String?, registration: String?, callsign: String? = null): AdsbSnapshot? {
        val path = when {
            !hex.isNullOrEmpty() -> "hex/$hex"
            !callsign.isNullOrEmpty() -> "callsign/$callsign"
            !registration.isNullOrEmpty() -> "registration/$registration"
            else -> return null
        }
        val root = try {
            json.parseToJsonElement(getBytes("$v2Base/$path").decodeToString()).jsonObject
        } catch (e: IOException) {
            throw AdsbException("Could not reach ADS-B data sources (adsb.lol: ${e.message})")
        }
        val ac = root["ac"] as? JsonArray ?: return null
        val obj = ac.map { it.jsonObject }.firstOrNull { it.num("lat") != null && it.num("lon") != null } ?: return null
        val (baro, ground) = obj.altitude()
        return AdsbSnapshot(
            hex = obj.str("hex")?.lowercase() ?: return null,
            registration = obj.str("r")?.trim(),
            callsign = obj.str("flight")?.trim(),
            latitude = obj.num("lat")!!,
            longitude = obj.num("lon")!!,
            baroAltitudeFt = baro,
            geoAltitudeFt = obj.num("alt_geom"),
            groundSpeedKt = obj.num("gs"),
            trackDeg = obj.num("track"),
            verticalRateFpm = obj.num("baro_rate") ?: obj.num("geom_rate"),
            onGround = ground,
            squawk = obj.str("squawk"),
            typeCode = obj.str("t"),
            positionAgeSeconds = obj.num("seen_pos") ?: 0.0,
            fetchedAt = System.currentTimeMillis(),
            source = "adsb.lol",
        )
    }

    // endregion

    // region Nearby traffic

    suspend fun nearbyAircraft(lat: Double, lon: Double, radiusNm: Double, excludingHex: String?): List<NearbyAircraft> {
        val radius = radiusNm.coerceIn(1.0, 250.0).toInt()
        val root = try {
            json.parseToJsonElement(getBytes("$v2Base/lat/$lat/lon/$lon/dist/$radius").decodeToString()).jsonObject
        } catch (_: Exception) {
            return emptyList()
        }
        val own = excludingHex?.lowercase()
        val out = ArrayList<NearbyAircraft>()
        for (el in root["ac"] as? JsonArray ?: return emptyList()) {
            val o = el.jsonObject
            val la = o.num("lat") ?: continue
            val lo = o.num("lon") ?: continue
            val hex = o.str("hex")?.lowercase() ?: continue
            if (hex == own) continue
            val (alt, ground) = o.altitude()
            val callsign = o.str("flight")?.trim().orEmpty()
            val reg = o.str("r")?.trim().orEmpty()
            val label = callsign.ifEmpty { reg.ifEmpty { hex.uppercase() } }
            out += NearbyAircraft(hex, label, la, lo, alt ?: o.num("alt_geom"), o.num("gs"), o.num("track"), ground)
            if (out.size >= 30) break
        }
        return out
    }

    // endregion

    // region Historical tracks

    /** The live tar1090 trace for the current UTC day. */
    suspend fun historicalTrack(hex: String): List<TrackPoint> {
        val h = hex.lowercase()
        val sub = h.takeLast(2)
        for (host in globeHosts) for (kind in listOf("full", "recent")) {
            val points = runCatching { fetchTrace("$host/data/traces/$sub/trace_${kind}_$h.json") }.getOrNull()
            if (points != null && points.size > 1) return points
        }
        return emptyList()
    }

    private suspend fun archivedTrace(hex: String, utcDayMs: Long): List<TrackPoint> {
        val (y, m, d) = utcParts(utcDayMs)
        val date = "%04d/%02d/%02d".format(y, m, d)
        val path = "globe_history/$date/traces/${hex.takeLast(2)}/trace_full_$hex.json"
        for (host in globeHosts) {
            val points = runCatching { fetchTrace("$host/$path") }.getOrNull()
            if (!points.isNullOrEmpty()) return points
        }
        return emptyList()
    }

    /** Everything recorded for this aircraft since [sinceMs], across UTC midnight. */
    suspend fun trackSince(hex: String, sinceMs: Long): List<TrackPoint> {
        val h = hex.lowercase()
        val today = utcDayStart(System.currentTimeMillis())
        val days = ArrayList<Long>()
        var day = utcDayStart(sinceMs)
        while (day <= today && days.size < 4) { days += day; day += DAY_MS }
        return fetchDays(h, days, today).filter { it.time >= sinceMs }.dedupe()
    }

    /** Every position recorded around one local calendar day (start..start+24h, plus 4h tail). */
    suspend fun dayTrack(hex: String, localDayStartMs: Long): List<TrackPoint> {
        val h = hex.lowercase()
        val end = localDayStartMs + DAY_MS + 4 * 3_600_000L
        val today = utcDayStart(System.currentTimeMillis())
        val days = ArrayList<Long>()
        var day = utcDayStart(localDayStartMs)
        while (day < end && day <= today) { days += day; day += DAY_MS }
        return fetchDays(h, days, today).filter { it.time in localDayStartMs until end }.dedupe()
    }

    private suspend fun fetchDays(hex: String, days: List<Long>, today: Long): List<TrackPoint> = coroutineScope {
        days.map { d ->
            async { if (d >= today) historicalTrack(hex) else archivedTrace(hex, d) }
        }.awaitAll().flatten()
    }

    private fun List<TrackPoint>.dedupe(): List<TrackPoint> {
        val seen = HashSet<Long>()
        return sortedBy { it.time }.filter { seen.add(it.time / 1000) }
    }

    /** tar1090: {"timestamp": base, "trace": [[secondsOffset, lat, lon, alt|"ground", gs, track, flags, vrate, …], …]} */
    private suspend fun fetchTrace(url: String): List<TrackPoint> {
        val data = gunzipIfNeeded(getBytes(url))
        return parseTrace(data.decodeToString())
    }

    internal fun parseTrace(text: String): List<TrackPoint> {
        val root = json.parseToJsonElement(text).jsonObject
        val base = root["timestamp"]?.jsonPrimitive_num() ?: throw AdsbException("Bad trace")
        val rows = root["trace"]?.jsonArray ?: throw AdsbException("Bad trace")
        val out = ArrayList<TrackPoint>(rows.size)
        for (rowEl in rows) {
            val row = rowEl.jsonArray
            if (row.size < 6) continue
            val offset = row[0].jsonPrimitive_num() ?: continue
            val lat = row[1].jsonPrimitive_num() ?: continue
            val lon = row[2].jsonPrimitive_num() ?: continue
            var alt: Double? = null
            var ground = false
            val altEl = row[3]
            if (altEl is JsonPrimitive) {
                alt = altEl.doubleOrNull
                if (alt == null && altEl.isString && altEl.content == "ground") ground = true
            }
            out += TrackPoint(
                time = ((base + offset) * 1000).toLong(),
                latitude = lat, longitude = lon,
                altitudeFt = alt,
                groundSpeedKt = row[4].jsonPrimitive_num(),
                trackDeg = row[5].jsonPrimitive_num(),
                verticalRateFpm = if (row.size > 7) row[7].jsonPrimitive_num() else null,
                onGround = ground,
            )
        }
        return out
    }

    // endregion
}

private fun JsonElement.jsonPrimitive_num(): Double? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull

private fun JsonObject.num(key: String): Double? = this[key]?.jsonPrimitive_num()
private fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.content

/** readsb alt_baro is either feet or the literal "ground". */
private fun JsonObject.altitude(): Pair<Double?, Boolean> {
    val p = this["alt_baro"] as? JsonPrimitive ?: return null to false
    p.doubleOrNull?.let { return it to false }
    return if (p.isString && p.content == "ground") null to true else null to false
}
