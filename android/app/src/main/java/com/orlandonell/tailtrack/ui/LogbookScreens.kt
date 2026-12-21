package com.orlandonell.tailtrack.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.orlandonell.tailtrack.domain.Format
import com.orlandonell.tailtrack.domain.FlightExport
import com.orlandonell.tailtrack.domain.NNumber
import com.orlandonell.tailtrack.domain.detectedLandings
import com.orlandonell.tailtrack.model.Airport
import com.orlandonell.tailtrack.model.Flight
import com.orlandonell.tailtrack.ui.theme.Palette
import com.orlandonell.tailtrack.ui.theme.TailTheme
import java.util.Calendar

@Composable
fun FlightRow(f: Flight, onClick: () -> Unit) {
    val c = TailTheme.colors
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(f.routeTitle, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = c.ink)
            Text("${f.tailNumber} · ${Format.dayAndTime(f.takeoffTime ?: f.startedTracking)}", style = MaterialTheme.typography.bodySmall, color = c.secondary)
            if (f.track.size < 2 && f.takeoffTime != null) Text("Imported", style = MaterialTheme.typography.labelSmall, color = c.tertiary)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(f.flightTimeSeconds?.let { Format.logbookHours(it) } ?: "—", fontWeight = FontWeight.SemiBold, color = c.ink)
            Text(if (f.track.isEmpty()) (f.routeDistanceNM?.let { Format.nm(it) } ?: "") else Format.nm(f.distanceFlownNM), style = MaterialTheme.typography.bodySmall, color = c.secondary)
        }
    }
}

@Composable
fun LogbookScreen(nav: NavController) {
    val container = rememberContainer()
    val ctx = LocalContext.current
    val c = TailTheme.colors
    val flights by container.logbook.flights.collectAsState()
    val isPro by container.pro.isPro.collectAsState()
    val progress by container.pathFinder.progress.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = flights.filter { f ->
        query.isBlank() || listOfNotNull(f.tailNumber, f.departure?.ident, f.destination?.ident, f.typeCode).any { it.contains(query, ignoreCase = true) }
    }
    val today = Calendar.getInstance()
    val onThisDay = flights.filter { f -> val d = Calendar.getInstance().apply { timeInMillis = f.startedTracking }
        d.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR) && d.get(Calendar.YEAR) < today.get(Calendar.YEAR) }

    TailScreen("Logbook", actions = {
        Box {
            IconButton({ menu = true }) { Icon(Icons.Filled.Add, "Add") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Add Past Flight") }, { menu = false; nav.navigate(Routes.ADD_PAST) })
                DropdownMenuItem({ Text(if (isPro) "Scan Logbook Page" else "Scan Logbook Page (Pro)") }, { menu = false; nav.navigate(if (isPro) Routes.SCAN else Routes.PAYWALL) })
                if (flights.any { it.track.size < 2 }) DropdownMenuItem({ Text(if (isPro) "Find Missing Flight Paths" else "Find Missing Flight Paths (Pro)") }, {
                    menu = false
                    if (isPro) container.pathFinder.findPaths(flights.filter { it.track.size < 2 }.map { it.id }) else nav.navigate(Routes.PAYWALL) })
                if (flights.isNotEmpty()) DropdownMenuItem({ Text(if (isPro) "Export Logbook (CSV)" else "Export Logbook (Pro)") }, {
                    menu = false
                    if (isPro) ShareHelpers.shareText(ctx, "TailTrack-logbook.csv", FlightExport.logbookCsv(flights), "text/csv") else nav.navigate(Routes.PAYWALL) })
            }
        }
    }) {
        if (progress.running) TailCard {
            Text("Finding flight paths… ${minOf(progress.done + 1, progress.total)} of ${progress.total}", color = c.ink)
            LinearProgressIndicator({ if (progress.total == 0) 0f else progress.done / progress.total.toFloat() }, Modifier.fillMaxWidth().padding(top = 8.dp))
        }
        progress.report?.let { r -> TailCard(onClick = { container.pathFinder.dismissReport() }) { Text(r.summary, color = c.ink); Text("Tap to dismiss", style = MaterialTheme.typography.labelSmall, color = c.tertiary) } }

        if (flights.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Search tail, airport, type") })
            SectionTitle("Insights")
            TailCard(padding = 4.dp) {
                NavRow("Pilot Stats — hours, records, top airports", icon = Icons.Filled.BarChart, trailing = if (isPro) null else "PRO") { nav.navigate(if (isPro) Routes.STATS else Routes.PAYWALL) }
                Divider0()
                NavRow("Airport Passport — every field you've visited", icon = Icons.Filled.Public) { nav.navigate(Routes.PASSPORT) }
                Divider0()
                NavRow("${Calendar.getInstance().get(Calendar.YEAR)} in the Air", subtitle = "Your year, wrapped — swipe through and share it", icon = Icons.Filled.CardGiftcard) { nav.navigate(Routes.WRAPPED) }
            }
            if (onThisDay.isNotEmpty()) {
                SectionTitle("On this day")
                TailCard(padding = 4.dp) { onThisDay.forEach { f ->
                    val years = (today.get(Calendar.YEAR) - Calendar.getInstance().apply { timeInMillis = f.startedTracking }.get(Calendar.YEAR)).coerceAtLeast(1)
                    Column(Modifier.clickable { nav.navigate(Routes.flight(f.id)) }.padding(12.dp)) {
                        Text("$years year${if (years == 1) "" else "s"} ago today", style = MaterialTheme.typography.labelSmall, color = c.accent)
                        Text("${f.routeTitle} in ${f.tailNumber}", color = c.ink)
                    } } }
            }
        }
        SectionTitle("Flights")
        if (flights.isEmpty()) EmptyState(Icons.Filled.Book, "No flights yet", "Track a flight from the Fly tab, or add past flights with the + button — type them in or scan a logbook page.") {
            Button({ nav.navigate(Routes.ADD_PAST) }) { Text("Add Past Flight") } }
        else TailCard(padding = 0.dp) { shown.forEachIndexed { i, f -> if (i > 0) Divider0(); FlightRow(f) { nav.navigate(Routes.flight(f.id)) } } }
    }
}

// region Add past flight

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddPastFlightScreen(nav: NavController) {
    val container = rememberContainer()
    val c = TailTheme.colors
    val fleet by container.fleet.aircraft.collectAsState()
    val isPro by container.pro.isPro.collectAsState()
    var dateMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var pickDate by remember { mutableStateOf(false) }
    var tail by rememberSaveable { mutableStateOf(fleet.firstOrNull()?.tailNumber ?: "") }
    var dep by remember { mutableStateOf<Airport?>(null) }
    var dest by remember { mutableStateOf<Airport?>(null) }
    var picking by remember { mutableStateOf<String?>(null) }
    var hours by rememberSaveable { mutableStateOf("") }
    var landings by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    val h = hours.toDoubleOrNull()

    TailScreen("Add Past Flight", onBack = { nav.popBackStack() }, actions = {
        TextButton({
            val noon = Calendar.getInstance().apply { timeInMillis = dateMs; set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
            val plane = fleet.firstOrNull { NNumber.normalize(it.tailNumber) == NNumber.normalize(tail) }
            val f = Flight(tailNumber = NNumber.normalize(tail), typeCode = plane?.typeCode ?: "", departure = dep, destination = dest,
                startedTracking = noon, takeoffTime = if (h != null && h > 0) noon else null,
                landingTime = if (h != null && h > 0) noon + (h * 3_600_000).toLong() else null,
                landingsCount = landings.toIntOrNull(), notes = notes.trim())
            container.logbook.add(f)
            if (isPro) container.pathFinder.findPaths(listOf(f.id))
            nav.popBackStack()
        }, enabled = tail.isNotBlank()) { Text("Save") }
    }) {
        SectionTitle("Flight")
        TailCard {
            OutlinedButton({ pickDate = true }, Modifier.fillMaxWidth()) { Text("Date"); Spacer(Modifier.weight(1f)); Text(Format.date(dateMs)) }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(tail, { tail = it.uppercase() }, Modifier.fillMaxWidth(), label = { Text("Tail number") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
            if (fleet.isNotEmpty()) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                fleet.take(4).forEach { a -> androidx.compose.material3.AssistChip({ tail = NNumber.normalize(a.tailNumber) }, { Text(NNumber.normalize(a.tailNumber)) }) } }
            Spacer(Modifier.height(8.dp))
            OutlinedButton({ picking = "dep" }, Modifier.fillMaxWidth()) { Text("From"); Spacer(Modifier.weight(1f)); Text(dep?.ident ?: "Optional") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton({ picking = "dest" }, Modifier.fillMaxWidth()) { Text("To"); Spacer(Modifier.weight(1f)); Text(dest?.ident ?: "Optional") }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(hours, { hours = it }, Modifier.fillMaxWidth(), label = { Text("Flight time (hours, e.g. 1.3)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(landings, { landings = it }, Modifier.fillMaxWidth(), label = { Text("Landings (optional)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Notes") }, minLines = 2)
        }
        FooterNote(if (isPro) "TailTrack will try to find this flight's real ADS-B path from the archives." else "With Pro, TailTrack can find the real ADS-B path of past flights and fill in times, map and altitude profile.")
    }
    if (pickDate) {
        val st = rememberDatePickerState(dateMs)
        DatePickerDialog({ pickDate = false }, confirmButton = { TextButton({ st.selectedDateMillis?.let {
            // The picker returns UTC midnight; keep the same calendar day locally.
            val u = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = it }
            dateMs = Calendar.getInstance().apply { clear(); set(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH), 12, 0) }.timeInMillis }
            pickDate = false }) { Text("OK") } }) { DatePicker(st) }
    }
    picking?.let { w -> AirportPickerSheet(if (w == "dep") "From" else "To", { picking = null }) { if (w == "dep") dep = it else dest = it } }
}

// endregion

// region Stats, passport, wrapped

@Composable
fun StatsScreen(nav: NavController) {
    val container = rememberContainer()
    val c = TailTheme.colors
    val flights by container.logbook.flights.collectAsState()
    val profile by container.settings.profile.collectAsState()
    val timed = flights.filter { it.flightTimeSeconds != null }
    val total = timed.sumOf { it.flightTimeSeconds ?: 0.0 } + (profile?.priorHours ?: 0.0) * 3600
    val landings = flights.sumOf { it.landingsCount ?: minOf(it.detectedLandings, 1) }
    val cal = Calendar.getInstance()
    val byMonth = DoubleArray(12)
    timed.filter { Calendar.getInstance().apply { timeInMillis = it.startedTracking }.get(Calendar.YEAR) == cal.get(Calendar.YEAR) }
        .forEach { byMonth[Calendar.getInstance().apply { timeInMillis = it.startedTracking }.get(Calendar.MONTH)] += (it.flightTimeSeconds ?: 0.0) / 3600 }
    val airports = flights.flatMap { listOfNotNull(it.departure?.ident, it.destination?.ident) }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(6)

    TailScreen("Pilot Stats", onBack = { nav.popBackStack() }) {
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Total time", Format.logbookHours(total), Modifier.weight(1f))
            StatTile("Flights", flights.size.toString(), Modifier.weight(1f))
            StatTile("Landings", landings.toString(), Modifier.weight(1f))
        }
        SectionTitle("Hours by month · ${cal.get(Calendar.YEAR)}")
        TailCard {
            val max = (byMonth.maxOrNull() ?: 0.0).coerceAtLeast(1.0)
            Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                byMonth.forEachIndexed { i, v ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                        Box(Modifier.fillMaxWidth().height((92 * (v / max)).dp.coerceAtLeast(2.dp)).clip(RoundedCornerShape(4.dp)).then(Modifier.background0(if (v > 0) c.accent else c.hairline)))
                        Text("JFMAMJJASOND"[i].toString(), fontSize = 10.sp, color = c.secondary)
                    }
                }
            }
        }
        SectionTitle("Most visited airports")
        TailCard { if (airports.isEmpty()) Text("No airports yet.", color = c.secondary)
            airports.forEach { (id, n) -> KeyValueRow(id, "$n ${if (n == 1) "visit" else "visits"}") } }
        SectionTitle("Personal records")
        TailCard {
            KeyValueRow("Longest flight", flights.maxOfOrNull { it.distanceFlownNM }?.takeIf { it > 0 }?.let { Format.nm(it) } ?: "—")
            KeyValueRow("Longest time", timed.maxOfOrNull { it.flightTimeSeconds ?: 0.0 }?.let { Format.duration(it) } ?: "—")
            KeyValueRow("Highest altitude", flights.mapNotNull { it.maxAltitudeFt }.maxOrNull()?.let { Format.feet(it) } ?: "—")
            KeyValueRow("Fastest ground speed", flights.mapNotNull { it.maxGroundSpeedKt }.maxOrNull()?.let { Format.knots(it) } ?: "—")
        }
    }
}

@Composable
fun PassportScreen(nav: NavController) {
    val container = rememberContainer()
    val c = TailTheme.colors
    val flights by container.logbook.flights.collectAsState()
    data class Stamp(val ident: String, val name: String, var count: Int, var first: Long)
    val stamps = LinkedHashMap<String, Stamp>()
    flights.sortedBy { it.startedTracking }.forEach { f -> listOfNotNull(f.departure, f.destination).distinctBy { it.ident }.forEach { a ->
        stamps.getOrPut(a.ident) { Stamp(a.ident, a.name, 0, f.startedTracking) }.count++ } }
    TailScreen("Airport Passport", onBack = { nav.popBackStack() }) {
        Spacer(Modifier.height(8.dp))
        Text("${stamps.size} airports · ${flights.size} flights", fontWeight = FontWeight.Bold, color = c.ink)
        if (stamps.isEmpty()) EmptyState(Icons.Filled.Public, "No stamps yet", "Every airport you fly from or to gets a stamp.")
        TailCard(padding = 4.dp) { stamps.values.sortedByDescending { it.count }.forEachIndexed { i, s ->
            if (i > 0) Divider0()
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(s.ident, Modifier.width(64.dp), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = c.accent)
                Column { Text(s.name, color = c.ink); Text("${s.count} ${if (s.count == 1) "visit" else "visits"} · since ${Format.date(s.first)}", style = MaterialTheme.typography.bodySmall, color = c.secondary) }
            } } }
    }
}

@Composable
fun WrappedScreen(nav: NavController) {
    val container = rememberContainer()
    val c = TailTheme.colors
    val ctx = LocalContext.current
    val flights by container.logbook.flights.collectAsState()
    val year = Calendar.getInstance().get(Calendar.YEAR)
    val mine = flights.filter { Calendar.getInstance().apply { timeInMillis = it.startedTracking }.get(Calendar.YEAR) == year }
    val hours = mine.sumOf { it.flightTimeSeconds ?: 0.0 } / 3600
    val nm = mine.sumOf { if (it.track.isEmpty()) it.routeDistanceNM ?: 0.0 else it.distanceFlownNM }
    val topAirport = mine.flatMap { listOfNotNull(it.departure?.ident, it.destination?.ident) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
    val topPlane = mine.groupingBy { it.tailNumber }.eachCount().maxByOrNull { it.value }?.key
    val highest = mine.mapNotNull { it.maxAltitudeFt }.maxOrNull()
    val slides = listOfNotNull(
        Triple("✈️", "${mine.size} flight${if (mine.size == 1) "" else "s"}", "You took to the sky ${mine.size} time${if (mine.size == 1) "" else "s"} this year."),
        Triple("⏱️", "%.1f hours".format(hours), "Logged in the air."),
        Triple("🧭", Format.nm(nm), "Flown, give or take a headwind."),
        topAirport?.let { Triple("📍", it, "Your most visited airport.") },
        topPlane?.let { Triple("🛩️", it, "Your most-flown airplane.") },
        highest?.let { Triple("⛰️", Format.feet(it), "Your highest point.") },
    )
    TailScreen("$year in the Air", onBack = { nav.popBackStack() }, actions = {
        TextButton({ ShareHelpers.shareText(ctx, "wrapped.txt", "My $year in the air: ${mine.size} flights, %.1f hours, ${Format.nm(nm)}. #TailTrack".format(hours)) }) { Text("Share") }
    }) {
        Spacer(Modifier.height(8.dp))
        if (mine.isEmpty()) EmptyState(Icons.Filled.CardGiftcard, "Nothing to wrap yet", "Fly (or log a flight) this year and your recap shows up here.")
        slides.forEach { (e, head, cap) ->
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(24.dp)).then(Modifier.background1(Palette.Sky)).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(e, fontSize = 48.sp); Text(head, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = Color.White); Text(cap, color = Color.White.copy(alpha = 0.75f))
            }
        }
        if (mine.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("🏁", fontSize = 40.sp); Text("That was $year.", fontWeight = FontWeight.Bold, color = c.ink); Text("Fly safe out there.", color = c.secondary) }
    }
}

fun Modifier.background1(brush: androidx.compose.ui.graphics.Brush): Modifier = this.then(Modifier.androidxBackground(brush))
private fun Modifier.androidxBackground(brush: androidx.compose.ui.graphics.Brush): Modifier = this.background(brush)

// endregion
