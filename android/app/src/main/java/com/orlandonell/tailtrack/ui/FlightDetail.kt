package com.orlandonell.tailtrack.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.toArgb
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.orlandonell.tailtrack.data.PastFlightCandidate
import com.orlandonell.tailtrack.data.PastFlightPaths
import com.orlandonell.tailtrack.data.Photos
import com.orlandonell.tailtrack.domain.FlightExport
import com.orlandonell.tailtrack.domain.Format
import com.orlandonell.tailtrack.domain.detectedLandings
import com.orlandonell.tailtrack.domain.story
import com.orlandonell.tailtrack.model.Flight
import com.orlandonell.tailtrack.ui.map.MapContent
import com.orlandonell.tailtrack.ui.map.MapStyles
import com.orlandonell.tailtrack.ui.map.TailMap
import com.orlandonell.tailtrack.ui.theme.TailTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.FileOutputStream

@Composable
fun FlightDetailScreen(id: String, nav: NavController) {
    val container = rememberContainer()
    val ctx = LocalContext.current
    val c = TailTheme.colors
    val scope = rememberCoroutineScope()
    val flights by container.logbook.flights.collectAsState()
    val isPro by container.pro.isPro.collectAsState()
    val useZulu by container.settings.useZulu.collectAsState(false)
    val satPref by container.settings.satelliteMap.collectAsState(false)
    val flight = flights.firstOrNull { it.id == id }
    if (flight == null) { LaunchedEffect(Unit) { nav.popBackStack() }; return }

    var confirmDelete by remember { mutableStateOf(false) }
    var notes by remember(flight.notes) { mutableStateOf(flight.notes) }
    var finding by remember { mutableStateOf(false) }
    var findMessage by remember { mutableStateOf<String?>(null) }
    var choices by remember { mutableStateOf<List<PastFlightCandidate>?>(null) }
    var cursor by remember { mutableLongStateOf(flight.track.firstOrNull()?.time ?: 0L) }
    var playing by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(30) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { Photos.saveFromUri(ctx, uri)?.let { n -> container.logbook.update(flight.copy(photoFileNames = (flight.photoFileNames ?: emptyList()) + n)) } }
    }
    val hasTrack = flight.track.size > 1
    val t0 = flight.track.firstOrNull()?.time ?: 0L
    val t1 = flight.track.lastOrNull()?.time ?: 0L

    LaunchedEffect(playing, speed, hasTrack) {
        var last = System.nanoTime()
        while (playing && hasTrack) {
            delay(50)
            val now = System.nanoTime()
            cursor += ((now - last) / 1_000_000L) * speed
            last = now
            if (cursor >= t1) { cursor = t1; playing = false }
        }
    }
    val cursorPoint = remember(cursor, flight.track) { interpolate(flight.track, cursor) }

    TailScreen(flight.routeTitle, onBack = { nav.popBackStack() }, actions = {
        IconButton({ confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete flight") }
    }) {
        Spacer(Modifier.height(8.dp))
        if (hasTrack) {
            Box(Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(18.dp))) {
                TailMap(MapContent(track = flight.track, plannedRoute = if (flight.track.size < 2) flight.plannedRouteAirports.map { it.latitude to it.longitude } else emptyList(),
                    airports = flight.plannedRouteAirports,
                    aircraft = cursorPoint?.let { Triple(it.latitude, it.longitude, it.trackDeg ?: 0.0) }),
                    satellite = satPref && isPro && MapStyles.satelliteAvailable, accentArgb = c.accent.toArgb())
                if (MapStyles.satelliteAvailable) Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                    MapButton(androidx.compose.material.icons.Icons.Filled.Layers, satPref && isPro) {
                        if (isPro) scope.launch { container.settings.setSatellite(!satPref) } else nav.navigate(Routes.PAYWALL)
                    }
                }
            }
        } else {
            TailCard {
                Text("No flight path yet", fontWeight = FontWeight.Bold, color = c.ink)
                Text("TailTrack can look up ${flight.tailNumber}'s real ADS-B track for this day, with the map, altitude profile and replay, just like a live-tracked flight.", color = c.secondary)
                Spacer(Modifier.height(8.dp))
                Button({
                    if (!isPro) { nav.navigate(Routes.PAYWALL); return@Button }
                    scope.launch {
                        finding = true; findMessage = null
                        val hex = PastFlightPaths.hex(flight, container.fleet.aircraft.value)
                        if (hex == null) findMessage = "TailTrack can't look up this aircraft's ADS-B identity. Add it to your Aircraft tab with a hex code."
                        else {
                            val (saw, cands) = PastFlightPaths.candidates(container.adsb, hex, flight.startedTracking, container.airports)
                            val open = cands.filter { !PastFlightPaths.isAlreadyLogged(it.segment, flight, flights) }
                            when {
                                open.isEmpty() -> findMessage = if (saw) "No complete flights found for that day." else "No ADS-B history for this aircraft that day: no coverage, or it's older than the archives."
                                else -> choices = open
                            }
                        }
                        finding = false
                    }
                }, enabled = !finding) {
                    Icon(if (isPro) Icons.Filled.Search else Icons.Filled.Lock, null); Spacer(Modifier.width(8.dp))
                    Text(if (finding) "Looking for it now…" else if (isPro) "Find the flight path" else "Find the flight path with Pro")
                }
                findMessage?.let { Text(it, Modifier.padding(top = 6.dp), color = c.secondary, style = MaterialTheme.typography.bodySmall) }
            }
        }

        Spacer(Modifier.height(12.dp))
        TailCard {
            Text("Flight story", fontWeight = FontWeight.Bold, color = c.ink)
            Text(flight.story, color = c.secondary)
        }

        if (flight.track.size > 1 && flight.landingsCount == null && flight.detectedLandings > 0) {
            Spacer(Modifier.height(12.dp))
            TailCard {
                Text("TailTrack counted ${flight.detectedLandings} landings from the track. ADS-B gets patchy at pattern altitude, so confirm the number before it's recorded — this is your data, not ours.", color = c.ink)
                Row {
                    TextButton({ container.logbook.updateLandings(flight.id, flight.detectedLandings) }) { Text("Confirm") }
                    listOf(1, flight.detectedLandings - 1, flight.detectedLandings + 1).filter { it > 0 && it != flight.detectedLandings }.distinct().forEach { n ->
                        TextButton({ container.logbook.updateLandings(flight.id, n) }) { Text("$n") } }
                }
            }
        }

        SectionTitle("Stats")
        val tiles = buildList {
            add("Distance" to Format.nm(flight.distanceFlownNM)); add("Direct" to (flight.routeDistanceNM?.let { Format.nm(it) } ?: "—"))
            add("Max alt" to (flight.maxAltitudeFt?.let { Format.feet(it) } ?: "—")); add("Max GS" to (flight.maxGroundSpeedKt?.let { Format.knots(it) } ?: "—"))
            add("Avg GS" to (flight.averageGroundSpeedKt?.let { Format.knots(it) } ?: "—")); add("Cruise GS" to (flight.cruiseGroundSpeedKt?.let { Format.knots(it) } ?: "—"))
            flight.hobbsTime?.let { add("Hobbs" to "%.1f".format(it)) }; flight.tachTime?.let { add("Tach" to "%.1f".format(it)) }
            (flight.landingsCount ?: flight.detectedLandings.takeIf { it > 0 })?.let { add("Landings" to "$it") }
            flight.plannedDestinationIdent?.let { add("Planned dest" to it) }
            flight.flightTimeSeconds?.let { add("Time" to Format.duration(it)) }
            flight.takeoffTime?.let { add("Wheels up" to Format.clockTime(it, useZulu)) }
            flight.landingTime?.let { add("Landing" to Format.clockTime(it, useZulu)) }
        }
        tiles.chunked(2).forEach { pair -> Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEach { (l, v) -> StatTile(l, v, Modifier.weight(1f)) }; if (pair.size == 1) Spacer(Modifier.weight(1f)) } }

        if (hasTrack) {
            SectionTitle("Altitude & replay")
            TailCard {
                AltitudeProfile(flight.track, cursor)
                Slider((cursor - t0).toFloat(), { cursor = t0 + it.toLong(); playing = false }, valueRange = 0f..(t1 - t0).coerceAtLeast(1).toFloat())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ if (cursor >= t1) cursor = t0; playing = !playing }) { Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pause" else "Play", tint = c.accent) }
                    listOf(30, 120, 480).forEach { s -> FilterChip(speed == s, { speed = s }, { Text("${s}×") }, Modifier.padding(end = 6.dp)) }
                    Spacer(Modifier.weight(1f))
                    cursorPoint?.let { Text(listOfNotNull(it.altitudeFt?.let { a -> Format.feet(a) }, it.groundSpeedKt?.let { g -> Format.knots(g) }).joinToString(" · "), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = c.secondary) }
                }
            }
        }

        flight.radioLog?.takeIf { it.isNotEmpty() }?.let { log ->
            SectionTitle("Radio log")
            TailCard { log.sortedBy { it.time }.forEach { e ->
                Row(Modifier.padding(vertical = 4.dp)) { Text(Format.clockTime(e.time, useZulu), Modifier.width(64.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = c.secondary)
                    Column { Text(e.text, color = c.ink, fontWeight = FontWeight.SemiBold); e.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.secondary) } } } } }
        }
        if (flight.departureMetar != null || flight.arrivalMetar != null) {
            SectionTitle("Weather at the time")
            TailCard {
                flight.departureMetar?.let { Text("${flight.departure?.ident ?: "Departure"}", fontWeight = FontWeight.Bold, color = c.ink); Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = c.secondary) }
                if (flight.departureMetar != null && flight.arrivalMetar != null) Spacer(Modifier.height(10.dp))
                flight.arrivalMetar?.let { Text("${flight.destination?.ident ?: "Arrival"}", fontWeight = FontWeight.Bold, color = c.ink); Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = c.secondary) }
            }
        }

        SectionTitle("Photos")
        TailCard {
            val names = flight.photoFileNames ?: emptyList()
            if (names.isEmpty()) Text("Add photos from the flight: the view, the airplane, the sunset.", color = c.secondary)
            else LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(names) { n ->
                val file = Photos.file(ctx, n)
                Box { AsyncImage(file, null, Modifier.size(110.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                    IconButton({ Photos.delete(ctx, n); container.logbook.update(flight.copy(photoFileNames = names - n)) }, Modifier.align(Alignment.TopEnd)) { Icon(Icons.Filled.Delete, "Remove photo", tint = androidx.compose.ui.graphics.Color.White) } } } }
            TextButton({ photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Icon(Icons.Filled.AddPhotoAlternate, null); Spacer(Modifier.width(6.dp)); Text("Add") }
        }

        SectionTitle("Notes")
        TailCard {
            OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), minLines = 3)
            if (notes != flight.notes) TextButton({ container.logbook.update(flight.copy(notes = notes)) }) { Text("Save Notes") }
        }

        SectionTitle("Export")
        TailCard {
            if (isPro) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip({ ShareHelpers.shareFile(ctx, "${FlightExport.baseFileName(flight)}.png", "image/png") { f ->
                    FileOutputStream(f).use { ShareCard.render(flight, c.accent.toArgb()).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } } }, { Text("Share card") })
                AssistChip({ ShareHelpers.shareText(ctx, "${FlightExport.baseFileName(flight)}.gpx", FlightExport.gpx(flight), "application/gpx+xml") }, { Text("GPX") })
                AssistChip({ ShareHelpers.shareText(ctx, "${FlightExport.baseFileName(flight)}.csv", FlightExport.csv(flight), "text/csv") }, { Text("CSV") })
            } else NavRow("Unlock GPX & CSV export with Pro", icon = Icons.Filled.Lock, trailing = "PRO") { nav.navigate(Routes.PAYWALL) }
        }
    }

    if (confirmDelete) AlertDialog({ confirmDelete = false }, title = { Text("Delete this flight?") }, text = { Text("This removes it from your logbook.") },
        confirmButton = { TextButton({ confirmDelete = false; container.logbook.delete(flight.id); nav.popBackStack() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } })

    choices?.let { list ->
        AlertDialog({ choices = null }, title = { Text(if (list.size == 1) "Is this the correct flight?" else "Which flight was it?") },
            text = { Column { list.forEach { cand ->
                Column(Modifier.fillMaxWidth().clickable {
                    PastFlightPaths.hex(flight, container.fleet.aircraft.value)?.let { container.logbook.attachHistoricalTrack(flight.id, cand.segment, cand.from, cand.to, it) }
                    choices = null }.padding(vertical = 8.dp)) {
                    Text("${cand.from?.ident ?: "———"} → ${cand.to?.ident ?: "———"}", fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    Text("${Format.clockTime(cand.segment.takeoff, useZulu)} · ${Format.duration(cand.segment.durationSeconds)}", style = MaterialTheme.typography.bodySmall)
                } } } },
            confirmButton = {}, dismissButton = { TextButton({ choices = null }) { Text("Cancel") } })
    }
}

private fun interpolate(track: List<com.orlandonell.tailtrack.model.TrackPoint>, t: Long): com.orlandonell.tailtrack.model.TrackPoint? {
    if (track.isEmpty()) return null
    if (t <= track.first().time) return track.first()
    if (t >= track.last().time) return track.last()
    val i = track.indexOfFirst { it.time >= t }.coerceAtLeast(1)
    val a = track[i - 1]; val b = track[i]
    val span = (b.time - a.time).coerceAtLeast(1)
    if (span > 10 * 60_000) return a   // across a coverage gap, hold at the last known position
    val f = (t - a.time).toDouble() / span
    return a.copy(time = t, latitude = a.latitude + (b.latitude - a.latitude) * f, longitude = a.longitude + (b.longitude - a.longitude) * f,
        altitudeFt = if (a.altitudeFt != null && b.altitudeFt != null) a.altitudeFt + (b.altitudeFt - a.altitudeFt) * f else a.altitudeFt,
        groundSpeedKt = a.groundSpeedKt, trackDeg = b.trackDeg ?: a.trackDeg)
}
