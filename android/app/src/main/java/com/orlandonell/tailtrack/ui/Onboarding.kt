package com.orlandonell.tailtrack.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orlandonell.tailtrack.model.Airport
import com.orlandonell.tailtrack.model.PilotProfile
import com.orlandonell.tailtrack.ui.theme.TailTheme
import kotlinx.coroutines.launch

/** Compose's LocalContext can be a wrapper; walk up to the hosting Activity. */
tailrec fun android.content.Context.findActivity(): Activity = when (this) {
    is Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> error("No activity")
}

fun openUrl(context: android.content.Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** First-launch agreement gate: the app is unusable until the terms are accepted. */
@Composable
fun TermsGate(onAgree: () -> Unit) {
    val c = TailTheme.colors
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().background0(c.paper).padding(horizontal = 20.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 48.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Filled.Flight, null, tint = c.accent, modifier = Modifier.size(60.dp))
                Spacer(Modifier.height(8.dp))
                Text("Welcome to TailTrack", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = c.ink)
                Text("Before you fly, a few things to agree to.", color = c.secondary)
            }
            Bullet(Icons.Filled.Warning, Color(0xFFEF8A1F), "Not for navigation",
                "TailTrack is a logging companion. Never use it for navigation, traffic avoidance, or flight decisions — the pilot in command is always responsible.")
            Bullet(Icons.Filled.Sensors, Color(0xFF2178DB), "Community data",
                "Positions come from free, community ADS-B networks. Coverage and accuracy are not guaranteed.")
            Bullet(Icons.Filled.Lock, Color(0xFF1F8F5C), "Your data stays yours",
                "Profile, logbook, and photos live on your device only. No ads, no analytics, no tracking, and TailTrack never asks for your location.")
            Column {
                Text("By continuing you agree to the TailTrack Terms of Service and acknowledge the Privacy Policy.",
                    style = MaterialTheme.typography.bodySmall, color = c.secondary)
                Row {
                    TextButton({ openUrl(ctx, LegalDocuments.TERMS_URL) }) { Text("Read Terms of Service") }
                    TextButton({ openUrl(ctx, LegalDocuments.PRIVACY_URL) }) { Text("Privacy Policy") }
                }
            }
        }
        Button(onAgree, Modifier.fillMaxWidth().padding(vertical = 16.dp).height(52.dp)) { Text("Agree & Continue", fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun Bullet(icon: ImageVector, tint: Color, title: String, detail: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(30.dp))
        Column {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = TailTheme.colors.ink)
            Text(detail, color = TailTheme.colors.secondary)
        }
    }
}

fun Modifier.background0(color: Color): Modifier = this.background(color)

/** First-launch account creation: the on-device pilot card (no email, password or cloud). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateAccountScreen(onComplete: (PilotProfile) -> Unit) {
    val c = TailTheme.colors
    val activity = LocalContext.current.findActivity()
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var cert by remember { mutableStateOf(PilotProfile.certificatePresets.firstOrNull() ?: "Student Pilot") }
    var home by remember { mutableStateOf<Airport?>(null) }
    var pickingHome by remember { mutableStateOf(false) }
    var googleId by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var certOpen by remember { mutableStateOf(false) }
    val trimmed = name.trim()

    fun complete() {
        var p = PilotProfile(name = trimmed, certificateLine = cert, googleUserID = googleId)
        home?.let { p = p.withHomeAirport(it.ident) }
        onComplete(p)
    }

    Column(Modifier.fillMaxSize().background0(c.paper).verticalScroll(rememberScrollState()).padding(20.dp).padding(top = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.AccountCircle, null, tint = c.accent, modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(8.dp))
            Text("Create your pilot account", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = c.ink)
            Text("Your account lives on this phone — no email, no password, no cloud. It's your pilot card.",
                color = c.secondary, textAlign = TextAlign.Center)
        }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Your name") }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
        ExposedDropdownMenuBox(certOpen, { certOpen = it }) {
            OutlinedTextField(cert.ifEmpty { "I'll add this later" }, {}, Modifier.fillMaxWidth().menuAnchor(), readOnly = true,
                label = { Text("Certificate") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(certOpen) })
            ExposedDropdownMenu(certOpen, { certOpen = false }) {
                (PilotProfile.certificatePresets + "").forEach { preset ->
                    DropdownMenuItem({ Text(preset.ifEmpty { "I'll add this later" }) }, { cert = preset; certOpen = false })
                }
            }
        }
        OutlinedButton({ pickingHome = true }, Modifier.fillMaxWidth().height(52.dp)) {
            Text("Home airport", Modifier.weight(1f))
            Text(home?.ident ?: "Optional", fontWeight = FontWeight.Bold)
        }
        if (GoogleAuth.isConfigured) {
            OutlinedButton({
                scope.launch {
                    try {
                        val r = GoogleAuth.signIn(activity)
                        googleId = r.id
                        if (trimmed.isEmpty() && !r.name.isNullOrBlank()) name = r.name
                    } catch (e: androidx.credentials.exceptions.GetCredentialCancellationException) {
                    } catch (e: Exception) { error = e.message ?: "Sign-in failed" }
                }
            }, Modifier.fillMaxWidth().height(52.dp)) { Text(if (googleId != null) "Signed in with Google ✓" else "Sign up with Google") }
            Text("Signing in attaches an identity for future sync features — everything still stays on your device.",
                style = MaterialTheme.typography.bodySmall, color = c.secondary)
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(::complete, Modifier.fillMaxWidth().height(52.dp), enabled = trimmed.isNotEmpty()) { Text("Create Account", fontWeight = FontWeight.Bold) }
        Text(if (trimmed.isEmpty()) "Just your name — that's all it takes." else "Welcome aboard, $trimmed!",
            Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = c.secondary)
    }
    if (pickingHome) AirportPickerSheet("Home Airport", { pickingHome = false }) { home = it }
}
