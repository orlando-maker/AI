package com.orlandonell.tailtrack.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Airlines
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.orlandonell.tailtrack.data.Photos
import com.orlandonell.tailtrack.domain.AchievementCatalog
import com.orlandonell.tailtrack.domain.Format
import com.orlandonell.tailtrack.domain.detectedLandings
import com.orlandonell.tailtrack.model.PilotProfile
import com.orlandonell.tailtrack.model.RatingEntry
import com.orlandonell.tailtrack.model.TextRecipient
import com.orlandonell.tailtrack.model.TrainingMilestone
import com.orlandonell.tailtrack.ui.theme.Palette
import com.orlandonell.tailtrack.ui.theme.TailTheme
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(nav: NavController) {
    val container = rememberContainer()
    val ctx = LocalContext.current
    val activity = ctx.findActivity()
    val c = TailTheme.colors
    val scope = rememberCoroutineScope()
    val profile by container.settings.profile.collectAsState()
    val flights by container.logbook.flights.collectAsState()
    val isPro by container.pro.isPro.collectAsState()
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmErase by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val p = profile ?: return

    val unlocked = AchievementCatalog.unlockedIds(flights).size
    val done = p.milestones.count { it.completed }
    val totalSeconds = flights.sumOf { it.flightTimeSeconds ?: 0.0 } + p.priorHours * 3600

    TailScreen("Profile", actions = { TextButton({ nav.navigate(Routes.PROFILE_EDIT) }) { Text("Edit") } }) {
        Spacer(Modifier.height(8.dp))
        // Pilot card
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Palette.Sky).padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(p, 64.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                        if (isPro) { Spacer(Modifier.width(8.dp)); ProBadge() }
                    }
                    if (p.certificateLine.isNotEmpty()) Text(p.certificateLine, color = Color.White.copy(alpha = 0.75f))
                    if (p.homeAirportIdents.isNotEmpty()) Text("Home: " + p.homeAirportIdents.joinToString(" · "), color = Color.White.copy(alpha = 0.75f), fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassTile("Total time", Format.logbookHours(totalSeconds), Modifier.weight(1f))
                GlassTile("Flights", flights.size.toString(), Modifier.weight(1f))
                GlassTile("Landings", flights.sumOf { it.landingsCount ?: minOf(it.detectedLandings, 1) }.toString(), Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(12.dp))
        TailCard(padding = 4.dp, onClick = { nav.navigate(Routes.TRAINING) }) {
            NavRow("Training & Ratings", subtitle = if (done == p.milestones.size && p.milestones.isNotEmpty()) "All ${p.milestones.size} milestones complete 🎉"
                else "$done of ${p.milestones.size} complete" + (p.milestones.firstOrNull { !it.completed }?.let { " · next: ${it.title}" } ?: ""), icon = Icons.Filled.School) { nav.navigate(Routes.TRAINING) }
        }
        Spacer(Modifier.height(12.dp))
        TailCard(padding = 4.dp) {
            NavRow("Achievements", trailing = "$unlocked of ${AchievementCatalog.all.size}", icon = Icons.Filled.EmojiEvents) { nav.navigate(Routes.ACHIEVEMENTS) }
        }

        Spacer(Modifier.height(12.dp))
        if (p.isSignedIn) TailCard {
            Text("Signed in with ${p.signedInProviders}", fontWeight = FontWeight.SemiBold, color = c.ink)
            TextButton({ scope.launch { container.settings.saveProfile(p.copy(googleUserID = null)) } }) { Text("Sign out") }
        } else if (GoogleAuth.isConfigured) TailCard {
            OutlinedButton({ scope.launch { try { val r = GoogleAuth.signIn(activity); container.settings.saveProfile(p.copy(googleUserID = r.id)) }
                catch (e: androidx.credentials.exceptions.GetCredentialCancellationException) {} catch (e: Exception) { error = e.message ?: "Sign-in failed" } } }, Modifier.fillMaxWidth()) { Text("Continue with Google") }
            Text("By signing up you agree to the Terms of Service and Privacy Policy.", style = MaterialTheme.typography.bodySmall, color = c.secondary)
            TextButton({ nav.navigate(Routes.LEGAL) }) { Text("Read Terms · Privacy · Legal") }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Spacer(Modifier.height(20.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            TextButton({ reporting = true }) { Text("Report a Problem", color = c.secondary, fontSize = 13.sp) }
            TextButton({ confirmDelete = true }) { Text("Delete Account", color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
            TextButton({ confirmErase = true }) { Text("Erase all TailTrack data", color = c.secondary, fontSize = 12.sp) }
        }
    }

    if (reporting) ReportProblemDialog { reporting = false }
    if (confirmDelete) AlertDialog({ confirmDelete = false }, title = { Text("Delete your TailTrack account?") },
        text = { Text("This removes your name, photo, home airports and any Google sign-in link from this device. Your logbook and aircraft stay until you delete them.") },
        confirmButton = { TextButton({
            confirmDelete = false
            Photos.delete(ctx, p.avatarFileName)
            scope.launch { container.settings.clearProfile() }
        }) { Text("Delete Account", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } })
    if (confirmErase) AlertDialog({ confirmErase = false }, title = { Text("Erase everything?") },
        text = { Text("This permanently deletes every flight, aircraft, photo, setting and cached file from this phone. You stay signed in and TailTrack Pro stays on. This can't be undone.") },
        confirmButton = { TextButton({ confirmErase = false; scope.launch { container.deleteEverything(keepAccount = true) } }) { Text("Erase All Data", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ confirmErase = false }) { Text("Cancel") } })
}

@Composable
fun Avatar(p: PilotProfile, size: androidx.compose.ui.unit.Dp) {
    val ctx = LocalContext.current
    val file = remember(p.avatarFileName) { Photos.file(ctx, p.avatarFileName) }
    Box(Modifier.size(size).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        if (file != null) AsyncImage(file, null, Modifier.size(size), contentScale = ContentScale.Crop)
        else Text(p.name.split(" ").mapNotNull { it.firstOrNull()?.uppercase() }.take(2).joinToString(""), color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.36f).sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileEditScreen(nav: NavController) {
    val container = rememberContainer()
    val ctx = LocalContext.current
    val c = TailTheme.colors
    val scope = rememberCoroutineScope()
    val saved by container.settings.profile.collectAsState()
    var p by remember { mutableStateOf(saved ?: PilotProfile()) }
    var certOpen by remember { mutableStateOf(false) }
    var addingHome by remember { mutableStateOf(false) }
    var addRecipient by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { Photos.saveFromUri(ctx, uri)?.let { n -> Photos.delete(ctx, p.avatarFileName); p = p.copy(avatarFileName = n) } }
    }
    TailScreen("Edit Profile", onBack = { nav.popBackStack() }, actions = {
        TextButton({ scope.launch { container.settings.saveProfile(p) }; nav.popBackStack() }, enabled = p.name.isNotBlank()) { Text("Save") }
    }) {
        Spacer(Modifier.height(8.dp))
        TailCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.background(c.ink.copy(alpha = 0.55f), CircleShape)) { Avatar(p, 64.dp) }
                Spacer(Modifier.width(12.dp))
                TextButton({ picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Choose profile photo") }
            }
            OutlinedTextField(p.name, { p = p.copy(name = it) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
            Spacer(Modifier.height(8.dp))
            ExposedDropdownMenuBox(certOpen, { certOpen = it }) {
                OutlinedTextField(p.certificateLine.ifEmpty { "Custom…" }, { p = p.copy(certificateLine = it) }, Modifier.fillMaxWidth().menuAnchor(), label = { Text("Certificate") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(certOpen) })
                ExposedDropdownMenu(certOpen, { certOpen = false }) {
                    PilotProfile.certificatePresets.forEach { s -> DropdownMenuItem({ Text(s) }, { p = p.copy(certificateLine = s); certOpen = false }) }
                }
            }
        }
        SectionTitle("Home airports")
        TailCard {
            p.homeAirportIdents.forEachIndexed { i, id ->
                Row(Modifier.fillMaxWidth().clickable { p = p.withPrimaryHomeAirport(id) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(id, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = c.ink)
                    if (i == 0) { Spacer(Modifier.width(8.dp)); Text("PRIMARY", style = MaterialTheme.typography.labelSmall, color = c.accent) }
                    Spacer(Modifier.weight(1f))
                    IconButton({ p = p.copy(homeAirportIdents = p.homeAirportIdents - id) }) { Icon(Icons.Filled.Delete, "Remove", tint = c.tertiary) }
                }
            }
            TextButton({ addingHome = true }) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text("Add home airport") }
        }
        FooterNote("Add every field you fly from — flying clubs, rentals, your tiedown. Tap one to make it primary.")
        SectionTitle("Certificate progress")
        TailCard {
            OutlinedTextField("%.0f".format(p.trainingGoalHours), { p = p.copy(trainingGoalHours = it.toDoubleOrNull() ?: p.trainingGoalHours) }, Modifier.fillMaxWidth(),
                label = { Text("Goal hours") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Spacer(Modifier.height(8.dp))
            OutlinedTextField("%.1f".format(p.priorHours), { p = p.copy(priorHours = it.toDoubleOrNull() ?: p.priorHours) }, Modifier.fillMaxWidth(),
                label = { Text("Hours flown before TailTrack") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        }
        SectionTitle("Flight texts")
        TailCard {
            p.flightTextRecipients.forEach { r -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(r.name, color = c.ink); Text(r.phone, style = MaterialTheme.typography.bodySmall, color = c.secondary) }
                IconButton({ p = p.copy(flightTextRecipients = p.flightTextRecipients - r) }) { Icon(Icons.Filled.Delete, "Remove", tint = c.tertiary) } } }
            TextButton({ addRecipient = true }) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text("Add someone to text") }
        }
        FooterNote("At wheels-up and landing, TailTrack preps a text to these people — \"Just took off from KSQL in N123AB, headed to KPAO\" — and you tap Send. (Android doesn't let apps send texts by themselves.)")
    }
    if (addingHome) AirportPickerSheet("Add home airport", { addingHome = false }) { p = p.withHomeAirport(it.ident) }
    if (addRecipient) {
        var name by remember { mutableStateOf("") }; var phone by remember { mutableStateOf("") }
        AlertDialog({ addRecipient = false }, title = { Text("Add someone to text") },
            text = { Column { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true); Spacer(Modifier.height(8.dp))
                OutlinedTextField(phone, { phone = it }, label = { Text("Phone") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)) } },
            confirmButton = { TextButton({ p = p.copy(flightTextRecipients = p.flightTextRecipients + TextRecipient(name = name.trim(), phone = phone.trim())); addRecipient = false }, enabled = phone.isNotBlank()) { Text("Add") } },
            dismissButton = { TextButton({ addRecipient = false }) { Text("Cancel") } })
    }
}

@Composable
fun TrainingScreen(nav: NavController) {
    val container = rememberContainer()
    val c = TailTheme.colors
    val scope = rememberCoroutineScope()
    val saved by container.settings.profile.collectAsState()
    val flights by container.logbook.flights.collectAsState()
    val p = saved ?: return
    var newMilestone by remember { mutableStateOf("") }
    var newRating by remember { mutableStateOf("") }
    fun save(np: PilotProfile) { scope.launch { container.settings.saveProfile(np) } }
    val hours = (flights.sumOf { it.flightTimeSeconds ?: 0.0 } / 3600) + p.priorHours
    val done = p.milestones.count { it.completed }

    TailScreen("Training & Ratings", onBack = { nav.popBackStack() }) {
        Spacer(Modifier.height(8.dp))
        TailCard {
            Text("%.1f of %.0f hours".format(hours, p.trainingGoalHours), fontWeight = FontWeight.Bold, color = c.ink)
            LinearProgressIndicator({ (hours / p.trainingGoalHours.coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(vertical = 8.dp), color = c.accent)
            Text("$done of ${p.milestones.size} milestones", color = c.secondary)
            LinearProgressIndicator({ if (p.milestones.isEmpty()) 0f else done / p.milestones.size.toFloat() }, Modifier.fillMaxWidth().padding(top = 6.dp), color = Palette.Ok)
        }
        SectionTitle("Milestones")
        TailCard {
            p.milestones.forEach { m ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(m.completed, { ck -> save(p.copy(milestones = p.milestones.map { if (it.id == m.id) it.copy(completed = ck, date = if (ck) System.currentTimeMillis() else null) else it })) })
                    Column(Modifier.weight(1f)) { Text(m.title, color = c.ink); m.date?.takeIf { m.completed }?.let { Text(Format.date(it), style = MaterialTheme.typography.bodySmall, color = c.secondary) } }
                    IconButton({ save(p.copy(milestones = p.milestones.filterNot { it.id == m.id })) }) { Icon(Icons.Filled.Delete, "Remove", tint = c.tertiary) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(newMilestone, { newMilestone = it }, Modifier.weight(1f), label = { Text("Add a milestone") }, singleLine = true)
                IconButton({ if (newMilestone.isNotBlank()) { save(p.copy(milestones = p.milestones + TrainingMilestone(title = newMilestone.trim()))); newMilestone = "" } }) { Icon(Icons.Filled.Add, "Add") }
            }
        }
        SectionTitle("Ratings & endorsements")
        TailCard {
            p.ratings.forEach { r -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(r.name, color = c.ink); r.dateEarned?.let { Text(Format.date(it), style = MaterialTheme.typography.bodySmall, color = c.secondary) } }
                IconButton({ save(p.copy(ratings = p.ratings.filterNot { it.id == r.id })) }) { Icon(Icons.Filled.Delete, "Remove", tint = c.tertiary) } } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(newRating, { newRating = it }, Modifier.weight(1f), label = { Text("Add a rating") }, singleLine = true)
                IconButton({ if (newRating.isNotBlank()) { save(p.copy(ratings = p.ratings + RatingEntry(name = newRating.trim(), dateEarned = System.currentTimeMillis()))); newRating = "" } }) { Icon(Icons.Filled.Add, "Add") }
            }
        }
    }
}

@Composable
fun AchievementsScreen(nav: NavController) {
    val container = rememberContainer()
    val c = TailTheme.colors
    val flights by container.logbook.flights.collectAsState()
    val unlocked = AchievementCatalog.unlockedIds(flights).toSet()
    TailScreen("Achievements", onBack = { nav.popBackStack() }) {
        Spacer(Modifier.height(8.dp))
        Text("${unlocked.size} of ${AchievementCatalog.all.size}", fontWeight = FontWeight.Bold, fontSize = 22.sp, color = c.ink)
        FooterNote("Badges unlock from your logbook and stay on this phone. Their IDs are stable so they can be wired to Google Play Games later.")
        AchievementCatalog.all.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { a ->
                    val on = a.id in unlocked
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(c.card).padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(52.dp).clip(CircleShape).background(if (on) Palette.ProGold.copy(alpha = 0.18f) else c.hairline), contentAlignment = Alignment.Center) {
                            Icon(if (on) Icons.Filled.Flight else Icons.Filled.Lock, null, tint = if (on) Palette.ProGold else c.secondary)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(a.title, fontWeight = FontWeight.Bold, color = c.ink, textAlign = TextAlign.Center)
                        Text(a.detail, style = MaterialTheme.typography.bodySmall, color = c.secondary, textAlign = TextAlign.Center)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
