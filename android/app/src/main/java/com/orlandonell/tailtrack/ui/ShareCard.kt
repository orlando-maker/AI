package com.orlandonell.tailtrack.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.orlandonell.tailtrack.domain.Format
import com.orlandonell.tailtrack.model.Flight
import com.orlandonell.tailtrack.ui.map.TrackGeometry
import com.orlandonell.tailtrack.ui.theme.Palette
import androidx.compose.ui.graphics.toArgb
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** Renders a shareable flight card (1080×1350) on the TailTrack cream-and-ink palette. */
object ShareCard {
    fun render(f: Flight, accent: Int): Bitmap {
        val w = 1080; val h = 1350
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.parseColor("#EFEADC"))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        p.color = Color.parseColor("#FAF6EC"); c.drawRoundRect(48f, 48f, w - 48f, h - 48f, 48f, 48f, p)
        p.color = accent; p.textSize = 34f; p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); p.letterSpacing = 0.12f
        c.drawText("TAILTRACK", 100f, 128f, p)
        p.letterSpacing = 0f

        p.color = Color.parseColor("#14161F"); p.textSize = 96f; p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        c.drawText(f.routeTitle, 100f, 262f, p)
        p.textSize = 40f; p.typeface = Typeface.DEFAULT; p.color = Color.parseColor("#6B6E78")
        c.drawText("${f.tailNumber}${if (f.typeCode.isNotEmpty()) " · ${f.typeCode}" else ""} · ${Format.date(f.takeoffTime ?: f.startedTracking)}", 100f, 322f, p)

        // Track
        val area = android.graphics.RectF(100f, 370f, w - 100f, 930f)
        p.color = Color.parseColor("#EFEADC"); c.drawRoundRect(area, 32f, 32f, p)
        val pts = f.track
        if (pts.size > 1) {
            val minLat = pts.minOf { it.latitude }; val maxLat = pts.maxOf { it.latitude }
            val minLon = pts.minOf { it.longitude }; val maxLon = pts.maxOf { it.longitude }
            val midLat = (minLat + maxLat) / 2
            val kx = cos(Math.toRadians(midLat)).coerceAtLeast(0.2)
            val spanX = max((maxLon - minLon) * kx, 1e-4); val spanY = max(maxLat - minLat, 1e-4)
            val s = min((area.width() - 80) / spanX, (area.height() - 80) / spanY)
            val ox = area.centerX() - ((minLon + maxLon) / 2 * kx) * s
            val oy = area.centerY() + ((minLat + maxLat) / 2) * s
            fun x(lon: Double) = (ox + lon * kx * s).toFloat()
            fun y(lat: Double) = (oy - lat * s).toFloat()
            p.style = Paint.Style.STROKE; p.strokeWidth = 12f; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
            for (seg in TrackGeometry.segments(pts)) {
                val path = Path()
                seg.coords.forEachIndexed { i, (la, lo) -> if (i == 0) path.moveTo(x(lo), y(la)) else path.lineTo(x(lo), y(la)) }
                p.color = if (seg.isGap) Color.parseColor("#8A8D96") else Palette.AltitudeBands[seg.band].toArgb()
                p.pathEffect = if (seg.isGap) android.graphics.DashPathEffect(floatArrayOf(18f, 18f), 0f) else null
                c.drawPath(path, p)
            }
            p.pathEffect = null; p.style = Paint.Style.FILL
            p.color = Color.parseColor("#14161F"); c.drawCircle(x(pts.first().longitude), y(pts.first().latitude), 14f, p)
            p.color = accent; c.drawCircle(x(pts.last().longitude), y(pts.last().latitude), 14f, p)
        }

        // Stats
        val stats = listOf("TIME" to (f.flightTimeSeconds?.let { Format.duration(it) } ?: "—"),
            "DISTANCE" to Format.nm(if (f.track.isEmpty()) f.routeDistanceNM ?: 0.0 else f.distanceFlownNM),
            "MAX ALT" to (f.maxAltitudeFt?.let { Format.feet(it) } ?: "—"))
        val colW = (w - 200f) / 3
        stats.forEachIndexed { i, (label, value) ->
            val x = 100f + i * colW
            p.color = Color.parseColor("#6B6E78"); p.textSize = 30f; p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            c.drawText(label, x, 1030f, p)
            p.color = Color.parseColor("#14161F"); p.textSize = 52f; p.typeface = Typeface.DEFAULT_BOLD
            c.drawText(value, x, 1096f, p)
        }
        p.color = Color.parseColor("#6B6E78"); p.textSize = 30f; p.typeface = Typeface.DEFAULT
        c.drawText("Logged with TailTrack: Flight Logbook", 100f, 1250f, p)
        return bmp
    }
}
