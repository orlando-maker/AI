package com.orlandonell.tailtrack.domain

import com.orlandonell.tailtrack.model.LatLon
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Great-circle math on a spherical Earth. Plenty accurate for GA planning. */
object GreatCircle {
    const val EARTH_RADIUS_NM = 3440.065

    private fun Double.rad() = this * PI / 180
    private fun Double.deg() = this * 180 / PI

    fun distanceNM(a: LatLon, b: LatLon): Double {
        val p1 = a.lat.rad()
        val p2 = b.lat.rad()
        val dp = (b.lat - a.lat).rad()
        val dl = (b.lon - a.lon).rad()
        val h = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * EARTH_RADIUS_NM * asin(min(1.0, sqrt(h)))
    }

    /** Initial true course from a to b, degrees 0–360. */
    fun initialBearing(a: LatLon, b: LatLon): Double {
        val p1 = a.lat.rad()
        val p2 = b.lat.rad()
        val dl = (b.lon - a.lon).rad()
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (atan2(y, x).deg() + 360) % 360
    }

    /** Points along the great circle from a to b (inclusive), for drawing the planned route. */
    fun routePoints(a: LatLon, b: LatLon, count: Int = 48): List<LatLon> {
        if (count < 2) return listOf(a, b)
        val p1 = a.lat.rad()
        val l1 = a.lon.rad()
        val p2 = b.lat.rad()
        val l2 = b.lon.rad()
        val d = 2 * asin(
            min(
                1.0,
                sqrt(
                    sin((p2 - p1) / 2) * sin((p2 - p1) / 2) +
                        cos(p1) * cos(p2) * sin((l2 - l1) / 2) * sin((l2 - l1) / 2),
                ),
            ),
        )
        if (d <= 1e-9) return listOf(a, b)
        return (0 until count).map { i ->
            val f = i.toDouble() / (count - 1)
            val aa = sin((1 - f) * d) / sin(d)
            val bb = sin(f * d) / sin(d)
            val x = aa * cos(p1) * cos(l1) + bb * cos(p2) * cos(l2)
            val y = aa * cos(p1) * sin(l1) + bb * cos(p2) * sin(l2)
            val z = aa * sin(p1) + bb * sin(p2)
            LatLon(atan2(z, sqrt(x * x + y * y)).deg(), atan2(y, x).deg())
        }
    }
}
