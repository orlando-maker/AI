package com.orlandonell.tailtrack.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.WbCloudy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import com.orlandonell.tailtrack.domain.Format
import com.orlandonell.tailtrack.model.RadioLogEntry
import com.orlandonell.tailtrack.tracking.Phase
import com.orlandonell.tailtrack.ui.map.MapContent
import com.orlandonell.tailtrack.ui.map.MapStyles
import com.orlandonell.tailtrack.ui.map.TailMap
import com.orlandonell.tailtrack.ui.theme.Palette
import com.orlandonell.tailtrack.ui.theme.TailTheme
import java.util.Calendar

fun heroBrush(phase: Phase): Brush = when (phase) { Phase.ENROUTE -> Palette.Sky; Phase.ARRIVED -> Palette.SunsetGradient; else -> Palette.Tarmac }

@Composable
fun LiveFlightScreen(nav: NavController) {
    val container = rememberContainer()
    val ctx = LocalContext.current
    val c = TailTheme.colors
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val s by container.tracker.state.collectAsState()
    val useZulu by container.settings.useZulu.collectAsState(false)
    val isPro by container.pro.isPro.collectAsState()
    val satellitePref by container.settings.satelliteMap.collectAsState(false)
    val profile by container.settings.profile.collectAsState()
    val flight = s.flight ?: return
    val latest = s.latest

    var confirmEnd by remember { mutableStateOf(false) }
    var showLanding by remember { mutableStateOf(false) }
    var weatherFor by remember { mutableStateOf<String?>(null) }
    var showRadio by remember { mutableStateOf(false) }
    var follow by remember { mutableStateOf(true) }
    var fullMap by remember { mutableStateOf(false) }
    val satellite = satellitePref && isPro && MapStyles.satelliteAvailable

    val mapContent = remember(s.updatedAt) {
        MapContent(
            track = flight.track,
            plannedRoute = flight.plannedRouteAirports.map { it.latitude to it.longitude },
            airports = flight.plannedRouteAirports,
            aircraft = latest?.let { Triple(it.latitude, it.longitude, it.trackDeg ?: flight.track.lastOrNull()?.trackDeg ?: 0.0) },
            nearby = s.nearbyTraffic,
        )
    }

    TailScreen(flight.tailNumber, actions = {
        IconButton({ confirmEnd = true }) { Icon(Icons.Filled.Close, "End tracking") }
    }) {
        Spacer(Modifier.height(8.dp))
        // Hero card
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(heroBrush(s.phase)).padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(flight.routeTitle, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, fontFamily = FontFamily.Monospace)
                    Text(listOf(flight.typeCode, flight.tailNumber).filter { it.isNotEmpty() }.joinToString(" · "), color = Color.White.copy(alpha = 0.75f))
                }
                StatusChip(s.phase.label, when (s.phase) { Phase.ENROUTE -> Color(0xFF7CE0A5); Phase.ARRIVED -> Color(0xFFB7F0CF); Phase.SIGNAL_LOST -> Color(0xFFFF8A8A); else -> Color(0xFFD4D6DD) })
            }
            s.progress?.let { Spacer(Modifier.height(10.dp)); RouteProgressBar(it) }
            Spacer(Modifier.height(10.dp))
            Text(s.statusDetail + (s.contactAgeSeconds?.takeIf { it > 20 }?.let { " · ${Format.age(it)}" } ?: ""), color = Color.White.copy(alpha = 0.7f),
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassTile("Altitude", latest?.baroAltitudeFt?.let { Format.feet(it) } ?: "—", Modifier.weight(1f))
                GlassTile("Speed", latest?.groundSpeedKt?.let { Format.knots(it) } ?: "—", Modifier.weight(1f))
                GlassTile("V/S", latest?.verticalRateFpm?.let { Format.fpm(it) } ?: "—", Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassTile("Heading", latest?.trackDeg?.let { Format.degrees(it) } ?: "—", Modifier.weight(1f))
                GlassTile("To go", s.remainingNM?.let { Format.nm(it) } ?: "—", Modifier.weight(1f))
                GlassTile(if (s.etaMs != null) "ETA" else "Time aloft", s.etaMs?.let { Format.clockTime(it, useZulu) } ?: (flight.flightTimeSeconds?.let { Format.duration(it) } ?: "—"), Modifier.weight(1f))
            }
        }

        if (s.phase == Phase.SIGNAL_LOST) {
            Spacer(Modifier.height(12.dp))
            TailCard {
                Text("Lost the transponder signal — coverage may have dropped, or the flight ended outside receiver range. If you've landed, add the landing time (and engine hours if you keep them). Everything captured so far is saved.", color = c.ink)
                Spacer(Modifier.height(8.dp))
                Button({ showLanding = true }) { Text("Add Landing Time") }
                TextButton({ container.tracker.reset() }) { Text("Done") }
            }
        }
        if (s.phase == Phase.ARRIVED) {
            Spacer(Modifier.height(12.dp))
            TailCard {
                Text("Landed${flight.destination?.let { " at ${it.ident}" } ?: ""}", fontWeight = FontWeight.Bold, color = c.ink)
                flight.flightTimeSeconds?.let { Text("Flight time ${Format.duration(it)} · ${Format.nm(flight.distanceFlownNM)} flown", color = c.secondary) }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ showLanding = true }) { Text("Log Engine Hours / Adjust Landing") }
                }
                Row {
                    TextButton({ nav.navigate(Routes.flight(flight.id)) }) { Text("Open in Logbook") }
                    TextButton({ container.tracker.reset() }) { Text("Done") }
                }
            }
        }

        // Map
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(18.dp))) {
            TailMap(mapContent, satellite = satellite, follow = follow && s.phase == Phase.ENROUTE,
                accentArgb = c.accent.toArgb(), onUserGesture = { follow = false })
            Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MapButton(Icons.Filled.MyLocation, follow) { follow = !follow }
                if (MapStyles.satelliteAvailable) MapButton(Icons.Filled.Layers, satellite) {
                    if (isPro) scope.launch { container.settings.setSatellite(!satellitePref) } else nav.navigate(Routes.PAYWALL)
                }
                MapButton(Icons.Filled.Fullscreen, false) { fullMap = true }
            }
        }
        if (s.nearbyTraffic.isNotEmpty()) FooterNote("${s.nearbyTraffic.size} other aircraft nearby — display only, not for traffic avoidance.")

        // Quick actions
        Spacer(Modifier.height(12.dp))
        TailCard {
            NavRow("Radio log", subtitle = "Squawk codes and ATIS log themselves. Tap to log a frequency, clearance or note.",
                trailing = flight.radioLog?.size?.takeIf { it > 0 }?.toString()) { showRadio = true }
            flight.destination?.let { Divider0(); NavRow("${it.ident} — ATIS & weather", icon = Icons.Filled.WbCloudy) { weatherFor = it.ident } }
            flight.departure?.let { Divider0(); NavRow("${it.ident} — ATIS & weather", icon = Icons.Filled.WbCloudy) { weatherFor = it.ident } }
            profile?.flightTextRecipients?.takeIf { it.isNotEmpty() }?.let { rec ->
                Divider0()
                NavRow("Text ${rec.joinToString { it.name.ifEmpty { it.phone } }}", icon = Icons.Filled.Sms) {
                    val dep = flight.departure?.ident ?: "here"
                    val msg = if (s.phase == Phase.ARRIVED) "Landed safe${flight.destination?.let { " at ${it.ident}" } ?: ""} in ${flight.tailNumber}."
                    else "Just took off from $dep in ${flight.tailNumber}${flight.destination?.let { ", headed to ${it.ident}" } ?: ""}."
                    val phones = rec.joinToString(";") { it.phone }
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phones")).putExtra("sms_body", msg)) }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton({ confirmEnd = true }, Modifier.fillMaxWidth().height(50.dp)) { Text("End Tracking") }
        FooterNote("TailTrack is not for navigation, traffic avoidance, or flight decisions. Data is community-sourced and may be delayed or incomplete.")
    }

    if (confirmEnd) AlertDialog({ confirmEnd = false },
        title = { Text("End tracking?") },
        text = { Text("Save this flight to your logbook, or discard it.") },
        confirmButton = { TextButton({ confirmEnd = false; container.tracker.endTracking() }) { Text("End & Save to Logbook") } },
        dismissButton = { Row {
            TextButton({ confirmEnd = false }) { Text("Keep Tracking") }
            TextButton({ confirmEnd = false; container.tracker.reset() }) { Text("Discard Flight", color = MaterialTheme.colorScheme.error) }
        } })
    if (showLanding) LandingDetailsDialog({ showLanding = false }) { t, h, tach -> container.tracker.recordLandingDetails(t, h, tach); showLanding = false }
    weatherFor?.let { WeatherSheet(it) { weatherFor = null } }
    if (showRadio) RadioLogSheet({ showRadio = false })
    if (fullMap) FullScreenMap(mapContent, satellite) { fullMap = false }
}

@Composable
fun MapButton(icon: androidx.compose.ui.graphics.vector.ImageVector, active: Boolean, onClick: () -> Unit) {
    val c = TailTheme.colors
    Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.92f)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = if (active) c.accent else Color(0xFF14161F), modifier = Modifier.size(22.dp))
    }
}

@Composable
fun FullScreenMap(content: MapContent, satellite: Boolean, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(onClose, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize()) {
            TailMap(content, satellite = satellite, accentArgb = TailTheme.colors.accent.toArgb())
            Box(Modifier.align(Alignment.TopEnd).padding(16.dp)) { MapButton(Icons.Filled.Close, false, onClose) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LandingDetailsDialog(onDismiss: () -> Unit, onSave: (Long?, Double?, Double?) -> Unit) {
    val now = remember { Calendar.getInstance() }
    val timeState = rememberTimePickerState(now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), is24Hour = true)
    var hobbs by remember { mutableStateOf("") }
    var tach by remember { mutableStateOf("") }
    AlertDialog(onDismiss, title = { Text("Landing details") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Landing time (local)", Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelMedium)
                TimePicker(timeState)
                OutlinedTextField(hobbs, { hobbs = it }, Modifier.fillMaxWidth(), label = { Text("Hobbs hours (optional)") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(tach, { tach = it }, Modifier.fillMaxWidth(), label = { Text("Tach hours (optional)") }, singleLine = true)
            }
        },
        confirmButton = { TextButton({
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, timeState.hour); set(Calendar.MINUTE, timeState.minute); set(Calendar.SECOND, 0)
                if (timeInMillis > System.currentTimeMillis() + 60_000) add(Calendar.DAY_OF_YEAR, -1)
            }
            onSave(cal.timeInMillis, hobbs.toDoubleOrNull(), tach.toDoubleOrNull())
        }) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}
