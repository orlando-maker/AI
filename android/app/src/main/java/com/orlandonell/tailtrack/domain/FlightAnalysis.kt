package com.orlandonell.tailtrack.domain

import com.orlandonell.tailtrack.model.Flight

/**
 * Post-flight analysis: landing detection, pattern-work recognition, and the
 * auto-generated flight story. All of it is recorded data presented back to
 * the pilot; landing counts always go through pilot confirmation before
 * they're stored.
 */

/** Conservative landing count from track transitions (airborne → on ground). */
val Flight.detectedLandings: Int
    get() {
        var count = 0
        var airborne = false
        for (point in track) {
            if (!point.onGround) {
                airborne = true
            } else if (airborne) {
                count += 1
                airborne = false
            }
        }
        if (airborne && landingTime != null) count += 1
        if (count == 0 && landingTime != null) count = 1
        return count
    }

/** Same field out and back with multiple landings → pattern work. */
val Flight.isLikelyPatternWork: Boolean
    get() {
        val dep = departure?.ident ?: return false
        val dest = destination?.ident ?: return false
        return dep == dest && (landingsCount ?: detectedLandings) >= 2
    }

/** "N610SP departed San Carlos at 9:12 AM, climbed to 4,500 ft, flew 62 nm, …" */
val Flight.story: String
    get() {
        val parts = mutableListOf<String>()
        takeoffTime?.let {
            val name = departure?.municipality ?: departure?.ident ?: "the field"
            parts += "departed $name at ${Format.localTime(it)}"
        }
        maxAltitudeFt?.let { if (it > 100) parts += "climbed to ${Format.feet(it)}" }
        val distance = if (track.isEmpty()) (routeDistanceNM ?: 0.0) else distanceFlownNM
        if (distance > 1) parts += "flew ${Format.nm(distance)}"
        maxGroundSpeedKt?.let { if (it > 20) parts += "hit ${Format.knots(it)} over the ground" }
        if (isLikelyPatternWork) {
            destination?.ident?.let { parts += "logged ${landingsCount ?: detectedLandings} landings in the pattern at $it" }
        }
        landingTime?.let {
            val name = destination?.municipality ?: destination?.ident ?: "the destination"
            parts += "landed at $name at ${Format.localTime(it)}"
        }
        if (parts.isEmpty()) return "A flight in $tailNumber."
        var text = "$tailNumber " + parts.joinToString(", ") + "."
        plannedDestinationIdent?.let { text += " Planned for $it — diverted." }
        return text
    }
