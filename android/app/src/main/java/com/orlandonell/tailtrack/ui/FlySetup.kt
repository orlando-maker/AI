package com.orlandonell.tailtrack.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.WbCloudy
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.orlandonell.tailtrack.domain.Format
import com.orlandonell.tailtrack.domain.GreatCircle
import com.orlandonell.tailtrack.domain.NNumber
import com.orlandonell.tailtrack.model.Aircraft
import com.orlandonell.tailtrack.model.Airport
import com.orlandonell.tailtrack.ui.theme.TailTheme

/** Switches between the flight setup form and the live tracking screen. */
@Composable
fun FlyScreen(nav: NavController) {
    val container = rememberContainer()
    val state by container.tracker.state.collectAsState()
    if (state.isActive) LiveFlightScreen(nav) else FlightSetupScreen(nav)
}

private data class PlanSummary(val distanceNm: Double, val courseDeg: Double, val eteSeconds: Double?)

private fun plan(dep: Airport?, via: List<Airport>, dest: Airport?, cruiseKt: Double?): PlanSummary? {
    val stops = listOfNotNull(dep) + via + listOfNotNull(dest)
    if (dep == null || dest == null || stops.size < 2) return null
    var total = 0.0
    for (i in 1 until stops.size) total += GreatCircle.distanceNM(stops[i - 1].coordinate, stops[i].coordinate)
    val course = GreatCircle.initialBearing(stops[0].coordinate, stops[1].coordinate)
    val ete = cruiseKt?.takeIf { it > 10 }?.let { total / it * 3600 }
    return PlanSummary(total, course, ete)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlightSetupScreen(nav: NavController) {
    val container = rememberContainer()
    val c = TailTheme.colors
    val fleet by container.fleet.aircraft.collectAsState()
    val isPro by container.pro.isPro.collectAsState()
    val useZulu by container.settings.useZulu.collectAsState(false)
    var crewMode by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var callsign by rememberSaveable { mutableStateOf("") }
    var departure by remember { mutableStateOf<Airport?>(null) }
    var destination by remember { mutableStateOf<Airport?>(null) }
    val via = remember { mutableStateListOf<Airport>() }
    var picking by remember { mutableStateOf<String?>(null) }   // "dep" | "dest" | "via"
    var aircraftOpen by remember { mutableStateOf(false) }
    var briefing by remember { mutableStateOf<String?>(null) }

    val selected = fleet.firstOrNull { it.id == selectedId } ?: fleet.firstOrNull()
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val summary = plan(departure, via, destination, selected?.cruiseSpeedKt)
    val canStart = if (crewMode) callsign.isNotBlank() else selected != null

    fun start() {
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        if (crewMode) {
            if (!isPro) { nav.navigate(Routes.PAYWALL); return }
            container.tracker.startCrewFlight(callsign, departure, destination)
        } else selected?.let { container.tracker.start(it, departure, destination, via.toList()) }
    }

    TailScreen("TailTrack") {
        Spacer(Modifier.height(8.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(!crewMode, { crewMode = false }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("My Aircraft") }
            SegmentedButton(crewMode, { crewMode = true }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("Crew Mode") }
        }

        if (!crewMode) {
            SectionTitle("Aircraft")
            TailCard {
                if (fleet.isEmpty()) {
                    NavRow("Add your aircraft", icon = Icons.Filled.AddCircle) { nav.navigate(Routes.aircraftEdit("new")) }
                    Divider0()
                    NavRow("Add a club fleet (tail numbers only)", icon = Icons.Filled.Groups) { nav.navigate(Routes.CLUB_ADD) }
                } else {
                    ExposedDropdownMenuBox(aircraftOpen, { aircraftOpen = it }) {
                        OutlinedTextField(selected?.let { "${NNumber.normalize(it.tailNumber)} · ${it.typeCode.ifEmpty { "live lookup" }}" } ?: "Choose",
                            {}, Modifier.fillMaxWidth().menuAnchor(), readOnly = true, label = { Text("Aircraft") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(aircraftOpen) })
                        ExposedDropdownMenu(aircraftOpen, { aircraftOpen = false }) {
                            fleet.forEach { a ->
                                DropdownMenuItem({ Column { Text(a.displayName, fontWeight = FontWeight.SemiBold)
                                    Text(NNumber.normalize(a.tailNumber) + (a.resolvedHex?.let { " · ${it.uppercase()}" } ?: " · live lookup"),
                                        style = MaterialTheme.typography.bodySmall) } }, { selectedId = a.id; aircraftOpen = false })
                            }
                        }
                    }
                    Divider0()
                    NavRow("Add another aircraft", icon = Icons.Filled.AddCircle) {
                        if (!isPro && fleet.size >= 1) nav.navigate(Routes.PAYWALL) else nav.navigate(Routes.aircraftEdit("new"))
                    }
                    Divider0()
                    NavRow("Add club planes", icon = Icons.Filled.Groups) { nav.navigate(Routes.CLUB_ADD) }
                }
            }
        } else {
            SectionTitle("Airline flight")
            TailCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(callsign, { callsign = it.uppercase() }, Modifier.weight(1f), label = { Text("Flight number or callsign") },
                        placeholder = { Text("AA776, DL123, DAL123") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
                    if (!isPro) { Spacer(Modifier.width(8.dp)); ProBadge() }
                }
            }
            FooterNote("Type the flight number as you know it — AA776, DL123, WN2011 — or the ICAO callsign (AAL776); both work. The aircraft type and the flown trail so far fill in automatically once it's found.")
        }

        SectionTitle("Route")
        TailCard {
            AirportRow("Departure", departure) { picking = "dep" }
            Divider0()
            AirportRow("Destination", destination) { picking = "dest" }
            if (!crewMode) {
                via.forEachIndexed { i, a ->
                    Divider0()
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Via", color = c.secondary, modifier = Modifier.width(96.dp))
                        Text(a.ident, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = c.ink, modifier = Modifier.weight(1f))
                        IconButton({ via.removeAt(i) }) { Icon(Icons.Filled.Close, "Remove stop", tint = c.secondary) }
                    }
                }
                Divider0()
                NavRow("Add a stop along the way", icon = Icons.Filled.AddCircle) { picking = "via" }
            }
            if (departure != null || destination != null) {
                Divider0()
                NavRow("Swap", icon = Icons.Filled.SwapVert) { val d = departure; departure = destination; destination = d; via.reverse() }
            }
        }
        FooterNote("Optional — leave blank to just follow the aircraft. Add stops for multi-leg days (KSQL → KPAO → KSLC); the planned line, distance, and time follow the whole path. TailTrack fills in the departure and arrival airports automatically from where you take off and land.")

        if (departure != null || destination != null) {
            SectionTitle("ATIS & Weather")
            TailCard {
                departure?.let { NavRow("${it.ident} — ATIS, weather & frequencies", icon = Icons.Filled.WbCloudy) { briefing = it.ident } }
                if (departure != null && destination != null) Divider0()
                destination?.let { NavRow("${it.ident} — ATIS, weather & frequencies", icon = Icons.Filled.WbCloudy) { briefing = it.ident } }
            }
        }

        summary?.let { p ->
            SectionTitle("Plan")
            TailCard {
                if (via.isNotEmpty()) KeyValueRow("Route", (listOfNotNull(departure?.ident) + via.map { it.ident } + listOfNotNull(destination?.ident)).joinToString(" → "))
                KeyValueRow("Distance", Format.nm(p.distanceNm))
                KeyValueRow("Initial course", Format.degrees(p.courseDeg) + " true")
                p.eteSeconds?.let {
                    KeyValueRow("Time enroute", Format.duration(it))
                    KeyValueRow("Arrive (if wheels up now)", Format.clockTime(System.currentTimeMillis() + (it * 1000).toLong(), useZulu))
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Button(::start, Modifier.fillMaxWidth().height(52.dp), enabled = canStart) {
            Icon(Icons.Filled.Sensors, null); Spacer(Modifier.width(8.dp)); Text("Start Tracking", fontWeight = FontWeight.Bold)
        }
        FooterNote("Uses the free community ADS-B network adsb.lol. Coverage over remote terrain can be spotty — gaps fill in as the aircraft returns to coverage.")
        FooterNote("TailTrack is not for navigation, traffic avoidance, or flight decisions.")
    }

    picking?.let { which ->
        AirportPickerSheet(when (which) { "dep" -> "Departure"; "dest" -> "Destination"; else -> "Stop Along the Way" }, { picking = null }) { a ->
            when (which) { "dep" -> departure = a; "dest" -> destination = a; else -> via += a }
        }
    }
    briefing?.let { WeatherSheet(it) { briefing = null } }
}

@Composable
private fun AirportRow(label: String, airport: Airport?, onClick: () -> Unit) {
    val c = TailTheme.colors
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = c.secondary, modifier = Modifier.width(96.dp))
        if (airport != null) Column(Modifier.weight(1f)) {
            Text(airport.ident, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = c.ink)
            Text(airport.name, style = MaterialTheme.typography.bodySmall, color = c.secondary, maxLines = 1)
        } else Text("Optional", color = c.tertiary, modifier = Modifier.weight(1f))
    }
}
