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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.orlandonell.tailtrack.data.OpenImageClient
import com.orlandonell.tailtrack.data.OpenImageResult
import com.orlandonell.tailtrack.data.Photos
import com.orlandonell.tailtrack.domain.Format
import com.orlandonell.tailtrack.domain.NNumber
import com.orlandonell.tailtrack.domain.detectedLandings
import com.orlandonell.tailtrack.model.Aircraft
import com.orlandonell.tailtrack.model.AircraftLibrary
import com.orlandonell.tailtrack.ui.theme.TailTheme
import com.orlandonell.tailtrack.ui.map.MapContent
import com.orlandonell.tailtrack.ui.map.TailMap
import kotlinx.coroutines.launch

/** Tail numbers separated by spaces, commas, semicolons or new lines. */
fun parseRegistrations(text: String): List<String> {
    val seen = HashSet<String>()
    val out = ArrayList<String>()
    for (raw in text.uppercase().split(Regex("[\\s,;]+"))) {
        val cleaned = raw.trim()
        if (cleaned.length !in 3..8 || !cleaned.all { it.isLetterOrDigit() || it == '-' }) continue
        val n = NNumber.normalize(cleaned)
        if (seen.add(n)) out += n
    }
    return out
}

@Composable
fun AircraftArt(aircraft: Aircraft, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val c = TailTheme.colors
    val photo = remember(aircraft.photoFileName) { Photos.file(ctx, aircraft.photoFileName) }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background0(c.paper), contentAlignment = Alignment.Center) {
        if (photo != null) AsyncImage(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Filled.Flight, null, tint = c.accent, modifier = Modifier.size(28.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FleetScreen(nav: NavController) {
    val container = rememberContainer()
    val c = TailTheme.colors
    val fleet by container.fleet.aircraft.collectAsState()
    val isPro by container.pro.isPro.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Aircraft?>(null) }
    val mine = fleet.filterNot { it.isClubPlane }
    val club = fleet.filter { it.isClubPlane }

    TailScreen("Aircraft", actions = {
        Box {
            IconButton({ menu = true }) { Icon(Icons.Filled.Add, "Add") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Add My Aircraft") }, {
                    menu = false
                    if (mine.isNotEmpty() && !isPro) nav.navigate(Routes.PAYWALL) else nav.navigate(Routes.aircraftEdit("new"))
                })
                DropdownMenuItem({ Text("Add Club Planes by Tail Number") }, { menu = false; nav.navigate(Routes.CLUB_ADD) })
            }
        }
    }) {
        if (fleet.isEmpty()) EmptyState(Icons.Filled.Flight, "No aircraft yet", "Add the plane you fly — or paste your whole flying club's tail numbers at once.") {
            Button({ nav.navigate(Routes.aircraftEdit("new")) }) { Text("Add My Aircraft") }
            TextButton({ nav.navigate(Routes.CLUB_ADD) }) { Text("Add Club Planes by Tail Number") }
        }
        if (mine.isNotEmpty()) {
            SectionTitle("My Aircraft")
            TailCard(padding = 4.dp) { mine.forEachIndexed { i, a -> if (i > 0) Divider0(); AircraftRow(a, nav) { deleting = a } } }
        }
        if (club.isNotEmpty()) {
            SectionTitle("Club Fleet")
            TailCard(padding = 4.dp) { club.forEachIndexed { i, a -> if (i > 0) Divider0(); AircraftRow(a, nav) { deleting = a } } }
            FooterNote("Quick-added by tail number. Tap a plane to see its flights, or edit it later to add a type and photo.")
        }
    }
    deleting?.let { a -> AlertDialog({ deleting = null }, title = { Text("Delete ${a.displayName}?") },
        text = { Text("Flights already in your logbook are kept.") },
        confirmButton = { TextButton({ Photos.delete(container.app, a.photoFileName); container.fleet.delete(a.id); deleting = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } }) }
}

@Composable
private fun AircraftRow(a: Aircraft, nav: NavController, onDelete: () -> Unit) {
    val c = TailTheme.colors
    Row(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.aircraftHistory(a.id)) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        AircraftArt(a, Modifier.size(52.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(a.displayName, fontWeight = FontWeight.Bold, color = c.ink)
            Text(a.subtitle, style = MaterialTheme.typography.bodySmall, color = c.secondary)
        }
        IconButton(onDelete) { Icon(Icons.Filled.Delete, "Delete", tint = c.tertiary) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AircraftEditScreen(id: String, nav: NavController) {
    val container = rememberContainer()
    val ctx = LocalContext.current
    val c = TailTheme.colors
    val scope = rememberCoroutineScope()
    val existing = container.fleet.aircraft.value.firstOrNull { it.id == id }
    var a by remember { mutableStateOf(existing ?: Aircraft()) }
    var typeOpen by remember { mutableStateOf(false) }
    var pickingBase by remember { mutableStateOf(false) }
    var findPhoto by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { Photos.saveFromUri(ctx, uri)?.let { name -> Photos.delete(ctx, a.photoFileName); a = a.copy(photoFileName = name) } }
    }
    val preset = AircraftLibrary.presets.firstOrNull { it.typeCode == a.typeCode }
    val valid = a.tailNumber.isNotBlank()

    TailScreen(if (existing != null) "Edit Aircraft" else "Add Aircraft", onBack = { nav.popBackStack() }, actions = {
        TextButton({ container.fleet.save(a.copy(tailNumber = NNumber.normalize(a.tailNumber))); nav.popBackStack() }, enabled = valid) { Text("Save") }
    }) {
        SectionTitle("Photo")
        TailCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AircraftArt(a, Modifier.size(84.dp))
                Spacer(Modifier.width(14.dp))
                Column {
                    if (a.photoFileName == null) Text("Built-in artwork — add your own photo below", style = MaterialTheme.typography.bodySmall, color = c.secondary)
                    TextButton({ picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Icon(Icons.Filled.PhotoLibrary, null); Spacer(Modifier.width(6.dp)); Text("Choose photo") }
                    TextButton({ findPhoto = true }) { Icon(Icons.Filled.Search, null); Spacer(Modifier.width(6.dp)); Text("Find Open Photo") }
                    if (a.photoFileName != null) TextButton({ Photos.delete(ctx, a.photoFileName); a = a.copy(photoFileName = null) }) { Text("Remove photo") }
                }
            }
        }

        SectionTitle("Identity")
        TailCard {
            OutlinedTextField(a.tailNumber, { a = a.copy(tailNumber = it.uppercase()) }, Modifier.fillMaxWidth(), label = { Text("Tail number (N1234C)") },
                singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(a.nickname, { a = a.copy(nickname = it) }, Modifier.fillMaxWidth(), label = { Text("Nickname (optional)") }, singleLine = true)
            Spacer(Modifier.height(8.dp))
            ExposedDropdownMenuBox(typeOpen, { typeOpen = it }) {
                OutlinedTextField(if (preset != null) "${preset.typeCode} — ${preset.name}" else "Custom…", {}, Modifier.fillMaxWidth().menuAnchor(), readOnly = true,
                    label = { Text("Type") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(typeOpen) })
                ExposedDropdownMenu(typeOpen, { typeOpen = false }) {
                    DropdownMenuItem({ Text("Custom…") }, { a = a.copy(typeCode = ""); typeOpen = false })
                    AircraftLibrary.presets.forEach { p ->
                        DropdownMenuItem({ Text("${p.typeCode} — ${p.name}") }, { a = a.copy(typeCode = p.typeCode, cruiseSpeedKt = p.cruiseKt); typeOpen = false })
                    }
                }
            }
            if (preset == null) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(a.typeCode, { a = a.copy(typeCode = it.uppercase()) }, Modifier.fillMaxWidth(), label = { Text("Type code (e.g. C152)") }, singleLine = true)
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton({ pickingBase = true }, Modifier.fillMaxWidth()) { Text("Based at"); Spacer(Modifier.weight(1f)); Text(a.homeAirportIdent ?: "Optional") }
            if (a.homeAirportIdent != null) TextButton({ a = a.copy(homeAirportIdent = null) }) { Text("Clear base airport", color = MaterialTheme.colorScheme.error) }
        }

        SectionTitle("Performance")
        TailCard {
            OutlinedTextField("%.0f".format(a.cruiseSpeedKt), { a = a.copy(cruiseSpeedKt = it.toDoubleOrNull() ?: a.cruiseSpeedKt) }, Modifier.fillMaxWidth(),
                label = { Text("Cruise speed (kt)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        FooterNote("Used for time-enroute planning and as a fallback when live groundspeed isn't available.")

        SectionTitle("Transponder")
        TailCard {
            val hex = NNumber.icaoHex(a.tailNumber)
            KeyValueRow("ICAO hex", hex?.uppercase() ?: "live lookup by registration")
            OutlinedTextField(a.icaoHexOverride, { a = a.copy(icaoHexOverride = it.trim()) }, Modifier.fillMaxWidth(),
                label = { Text("Manual hex override (optional)") }, singleLine = true)
        }
        FooterNote("US N-numbers map to their ICAO 24-bit address automatically. For non-US registrations, enter the hex code from your transponder paperwork or adsbexchange.com.")
    }
    if (pickingBase) AirportPickerSheet("Based At", { pickingBase = false }) { a = a.copy(homeAirportIdent = it.ident) }
    if (findPhoto) OpenPhotoSheet(initialQuery = listOf(a.typeCode.takeIf { it.isNotEmpty() }?.let { t -> AircraftLibrary.presets.firstOrNull { it.typeCode == t }?.name ?: t } ?: "aircraft", "aircraft").distinct().joinToString(" ").trim(),
        onDismiss = { findPhoto = false }) { bytes ->
        Photos.saveBytes(ctx, bytes)?.let { name -> Photos.delete(ctx, a.photoFileName); a = a.copy(photoFileName = name) }
        findPhoto = false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenPhotoSheet(initialQuery: String, onDismiss: () -> Unit, onPicked: (ByteArray) -> Unit) {
    val c = TailTheme.colors
    val scope = rememberCoroutineScope()
    val client = remember { OpenImageClient() }
    var query by remember { mutableStateOf(initialQuery) }
    var results by remember { mutableStateOf<List<OpenImageResult>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun search() { scope.launch { busy = true; error = null
        try { results = client.search(query) } catch (e: Exception) { error = e.message ?: "Search failed" }
        busy = false } }
    LaunchedEffect(Unit) { search() }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.paper) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Text("Find Open Photo", style = MaterialTheme.typography.titleLarge, color = c.ink)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
                trailingIcon = { IconButton(::search) { Icon(Icons.Filled.Search, "Search") } })
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (results.isEmpty() && !busy && error == null) Text("No public-domain photos found. Try a different search.", color = c.secondary, modifier = Modifier.padding(8.dp))
            LazyVerticalGrid(GridCells.Fixed(3), Modifier.height(420.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(results, key = { it.id }) { r ->
                    Column(Modifier.clickable { scope.launch { runCatching { client.download(r.fullUrl) }.onSuccess(onPicked).onFailure { error = "Couldn't download that photo." } } }) {
                        AsyncImage(r.thumbnailUrl, r.title, Modifier.fillMaxWidth().height(90.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                        Text(r.licenseBadge, style = MaterialTheme.typography.labelSmall, color = c.secondary)
                    }
                }
            }
            FooterNote("Photos from Openverse, limited to CC0 and public-domain licenses that need no attribution. Only your search words are sent.")
        }
    }
}

@Composable
fun ClubAddScreen(nav: NavController) {
    val container = rememberContainer()
    val c = TailTheme.colors
    val fleet by container.fleet.aircraft.collectAsState()
    var text by rememberSaveable { mutableStateOf("") }
    val parsed = parseRegistrations(text)
    val existing = fleet.map { NNumber.normalize(it.tailNumber) }.toSet()
    val newOnes = parsed.filter { it !in existing }

    TailScreen("Add Club Planes", onBack = { nav.popBackStack() }, actions = {
        TextButton({ newOnes.forEach { container.fleet.save(Aircraft(tailNumber = it, isClubPlane = true)) }; nav.popBackStack() }, enabled = newOnes.isNotEmpty()) { Text("Add") }
    }) {
        SectionTitle("Tail numbers")
        TailCard {
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().height(130.dp), placeholder = { Text("N610SP N152CS C-GABC …") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
        }
        FooterNote("Separate with spaces, commas, or new lines — paste the whole club roster at once. US N-numbers get their ADS-B identity instantly; anything else is found by live registration lookup.")
        if (parsed.isNotEmpty()) {
            SectionTitle("Adding ${newOnes.size} plane${if (newOnes.size == 1) "" else "s"}")
            TailCard {
                parsed.forEach { reg ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(reg, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = c.ink)
                        Text(if (reg in existing) "Already in fleet" else NNumber.icaoHex(reg)?.uppercase() ?: "live lookup", color = c.secondary)
                    }
                }
            }
        }
    }
}

@Composable
fun AircraftHistoryScreen(id: String, nav: NavController) {
    val container = rememberContainer()
    val c = TailTheme.colors
    val fleet by container.fleet.aircraft.collectAsState()
    val allFlights by container.logbook.flights.collectAsState()
    val plane = fleet.firstOrNull { it.id == id }
    if (plane == null) { nav.popBackStack(); return }
    val tail = NNumber.normalize(plane.tailNumber)
    val flights = allFlights.filter { NNumber.normalize(it.tailNumber) == tail }

    TailScreen(plane.displayName, onBack = { nav.popBackStack() }, actions = {
        TextButton({ nav.navigate(Routes.aircraftEdit(plane.id)) }) { Text("Edit") }
    }) {
        Spacer(Modifier.height(8.dp))
        TailCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AircraftArt(plane, Modifier.size(72.dp)); Spacer(Modifier.width(14.dp))
                Column { Text(plane.displayName, fontWeight = FontWeight.Bold, color = c.ink); Text(plane.subtitle, color = c.secondary) }
            }
        }
        Spacer(Modifier.height(10.dp))
        val tracks = flights.flatMap { it.track }
        if (tracks.size > 1) Box(Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(18.dp))) {
            TailMap(MapContent(track = flights.flatMap { it.track.takeIf { t -> t.size > 1 } ?: emptyList() }), accentArgb = c.accent.toArgb())
        }
        Spacer(Modifier.height(10.dp))
        val rows = listOf(
            "First flight" to (flights.minOfOrNull { it.startedTracking }?.let { Format.date(it) } ?: "—"),
            "Last flight" to (flights.maxOfOrNull { it.startedTracking }?.let { Format.date(it) } ?: "—"),
            "Longest flight" to (flights.maxOfOrNull { it.distanceFlownNM }?.let { Format.nm(it) } ?: "—"),
            "Highest" to (flights.mapNotNull { it.maxAltitudeFt }.maxOrNull()?.let { Format.feet(it) } ?: "—"),
            "Landings" to flights.sumOf { it.landingsCount ?: minOf(it.detectedLandings, 1) }.toString(),
            "Cruise speed" to Format.knots(plane.cruiseSpeedKt),
        )
        rows.chunked(2).forEach { pair -> Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEach { (l, v) -> StatTile(l, v, Modifier.weight(1f)) } } }
        SectionTitle("Flights (${flights.size})")
        if (flights.isEmpty()) Text("No flights in the logbook for this plane yet.", color = c.secondary)
        TailCard(padding = 4.dp) {
            flights.forEachIndexed { i, f ->
                if (i > 0) Divider0()
                FlightRow(f) { nav.navigate(Routes.flight(f.id)) }
            }
        }
    }
}
