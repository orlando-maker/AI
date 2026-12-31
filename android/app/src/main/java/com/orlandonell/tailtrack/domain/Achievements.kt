package com.orlandonell.tailtrack.domain

import com.orlandonell.tailtrack.model.Flight

/**
 * A flying milestone. Badges unlock locally from the logbook. The IDs are
 * stable so they can be wired to Google Play Games achievements later.
 */
data class Achievement(
    val id: String,
    val title: String,
    val detail: String,
    val icon: String,   // key mapped to a Material icon in the UI layer
    val isUnlocked: (List<Flight>) -> Boolean,
)

object AchievementCatalog {
    val all: List<Achievement> = listOf(
        Achievement("tailtrack.first_flight", "First Tracked Flight", "Log your first flight", "airplane") { it.size >= 1 },
        Achievement("tailtrack.ten_flights", "Frequent Flyer", "Log 10 flights", "repeat") { it.size >= 10 },
        Achievement("tailtrack.fifty_flights", "Seasoned Pilot", "Log 50 flights", "star") { it.size >= 50 },
        Achievement("tailtrack.ten_hours", "Ten Hours Aloft", "10 hours of tracked flight time", "clock") { flights ->
            flights.mapNotNull { it.flightTimeSeconds }.sum() >= 10 * 3600
        },
        Achievement("tailtrack.cross_country", "Cross-Country", "One flight of 50+ nm", "map") { flights ->
            flights.any { it.distanceFlownNM >= 50 || (it.routeDistanceNM ?: 0.0) >= 50 }
        },
        Achievement("tailtrack.long_hauler", "Long Hauler", "One flight of 250+ nm", "globe") { flights ->
            flights.any { it.distanceFlownNM >= 250 }
        },
        Achievement("tailtrack.high_flyer", "High Flyer", "Reach 10,000 ft", "mountain") { flights ->
            flights.any { (it.maxAltitudeFt ?: 0.0) >= 10_000 }
        },
        Achievement("tailtrack.speedster", "Speed Demon", "150+ kt over the ground", "speed") { flights ->
            flights.any { (it.maxGroundSpeedKt ?: 0.0) >= 150 }
        },
        Achievement("tailtrack.explorer", "Airport Explorer", "Visit 5 different airports", "signpost") { flights ->
            val idents = mutableSetOf<String>()
            for (f in flights) {
                f.departure?.ident?.let { idents += it }
                f.destination?.ident?.let { idents += it }
            }
            idents.size >= 5
        },
    )

    fun unlockedIds(flights: List<Flight>): List<String> = all.filter { it.isUnlocked(flights) }.map { it.id }
}
