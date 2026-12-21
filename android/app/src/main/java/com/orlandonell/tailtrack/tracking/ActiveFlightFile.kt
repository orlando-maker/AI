package com.orlandonell.tailtrack.tracking

import android.content.Context
import com.orlandonell.tailtrack.data.AppJson
import com.orlandonell.tailtrack.domain.FlightPhaseDetector
import com.orlandonell.tailtrack.model.Aircraft
import com.orlandonell.tailtrack.model.Flight
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
internal data class ActiveSnapshot(
    val savedAt: Long,
    val phase: Phase,
    val flight: Flight,
    val aircraft: Aircraft?,
    val targetCallsign: String?,
    val discoveredHex: String?,
    val detector: FlightPhaseDetector,
    val visitedViaIdents: List<String>,
    val lastSquawk: String?,
    val loggedArrivalAtis: Boolean,
    val preLanding: PreLandingState?,
)

/** The flight in progress, kept in app-private storage and removed as soon as it is finished or discarded. */
class ActiveFlightFile(context: Context) {
    private val file = File(context.filesDir, "active-flight.json")

    internal fun save(snapshot: ActiveSnapshot) {
        runCatching {
            val tmp = File(file.parentFile, "active-flight.tmp")
            tmp.writeText(AppJson.encodeToString(ActiveSnapshot.serializer(), snapshot))
            tmp.renameTo(file)
        }
    }

    internal fun load(): ActiveSnapshot? =
        runCatching { if (file.exists()) AppJson.decodeFromString(ActiveSnapshot.serializer(), file.readText()) else null }.getOrNull()

    fun clear() { file.delete() }
}
