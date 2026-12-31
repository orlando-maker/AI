package com.orlandonell.tailtrack.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.orlandonell.tailtrack.domain.Format
import com.orlandonell.tailtrack.model.TrackPoint
import com.orlandonell.tailtrack.ui.theme.TailTheme

/** Altitude over time, with an optional replay cursor at [cursorTime]. */
@Composable
fun AltitudeProfile(track: List<TrackPoint>, cursorTime: Long? = null, modifier: Modifier = Modifier) {
    val c = TailTheme.colors
    val pts = track.filter { it.altitudeFt != null }
    if (pts.size < 2) return
    val t0 = pts.first().time; val t1 = pts.last().time
    val maxAlt = (pts.maxOf { it.altitudeFt!! }).coerceAtLeast(500.0)
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            val w = size.width; val h = size.height
            fun x(t: Long) = ((t - t0).toFloat() / (t1 - t0).coerceAtLeast(1)) * w
            fun y(a: Double) = (h - (a / maxAlt).toFloat() * (h - 6f)) - 2f
            val line = Path(); val fill = Path()
            pts.forEachIndexed { i, p -> val px = x(p.time); val py = y(p.altitudeFt!!)
                if (i == 0) { line.moveTo(px, py); fill.moveTo(px, h); fill.lineTo(px, py) } else { line.lineTo(px, py); fill.lineTo(px, py) } }
            fill.lineTo(x(pts.last().time), h); fill.close()
            drawPath(fill, c.accent.copy(alpha = 0.18f))
            drawPath(line, c.accent, style = Stroke(width = 4f))
            drawLine(c.hairline, Offset(0f, h - 1f), Offset(w, h - 1f), 2f)
            cursorTime?.let { ct ->
                val cx = x(ct.coerceIn(t0, t1))
                drawLine(c.ink.copy(alpha = 0.6f), Offset(cx, 0f), Offset(cx, h), 3f)
            }
        }
        Text("Peak ${Format.feet(maxAlt)}", style = MaterialTheme.typography.labelSmall, color = c.secondary)
    }
}
