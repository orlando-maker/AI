package com.orlandonell.tailtrack.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.orlandonell.tailtrack.domain.Format
import com.orlandonell.tailtrack.model.RadioLogEntry
import com.orlandonell.tailtrack.model.Squawk
import com.orlandonell.tailtrack.ui.theme.TailTheme

/** The flight's radio log: squawk codes and ATIS log themselves; frequencies, clearances and notes are typed in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadioLogSheet(onDismiss: () -> Unit) {
    val container = rememberContainer()
    val ctx = LocalContext.current
    val c = TailTheme.colors
    val s by container.tracker.state.collectAsState()
    val useZulu by container.settings.useZulu.collectAsState(false)
    val playing by container.radio.playing.collectAsState()
    val streams by container.radio.streams.collectAsState()
    var adding by remember { mutableStateOf<RadioLogEntry.Kind?>(null) }
    val log = (s.flight?.radioLog ?: emptyList()).sortedByDescending { it.time }
    val ident = s.flight?.destination?.ident ?: s.flight?.departure?.ident

    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.paper) {
        Column(Modifier.fillMaxHeight(0.92f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("Radio", style = MaterialTheme.typography.titleLarge, color = c.ink)
            Text("Squawk codes log themselves from ADS-B. Where the airport publishes a digital ATIS, it logs itself at departure and about 40 nm out; elsewhere, tap ATIS to note the letter you heard.",
                style = MaterialTheme.typography.bodySmall, color = c.secondary)
            SectionTitle("Log")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(RadioLogEntry.Kind.ATIS, RadioLogEntry.Kind.FREQUENCY, RadioLogEntry.Kind.CLEARANCE).forEach { k ->
                    AssistChip({ adding = k }, { Text(k.label) })
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(RadioLogEntry.Kind.SQUAWK, RadioLogEntry.Kind.ALTIMETER, RadioLogEntry.Kind.NOTE).forEach { k ->
                    AssistChip({ adding = k }, { Text(k.label) })
                }
            }
            SectionTitle("Timeline")
            TailCard {
                if (log.isEmpty()) Text("Nothing logged yet.", color = c.secondary)
                log.forEach { e ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                        Text(Format.clockTime(e.time, useZulu), Modifier.width(64.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = c.secondary)
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(e.text, fontWeight = FontWeight.SemiBold, color = if (Squawk.isEmergency(e.text.filter { it.isDigit() })) MaterialTheme.colorScheme.error else c.ink)
                                if (e.isAutomatic) { Spacer(Modifier.width(6.dp)); Text("AUTO", style = MaterialTheme.typography.labelSmall, color = c.accent) }
                            }
                            e.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.secondary) }
                        }
                        IconButton({ container.tracker.deleteRadioEntry(e.id) }) { Icon(Icons.Filled.Delete, "Delete", tint = c.tertiary) }
                    }
                }
            }
            SectionTitle("Listen live")
            TailCard {
                if (streams.isEmpty()) Text("Add your own receiver in Settings → My receivers to listen here.", color = c.secondary)
                streams.forEach { st ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(st.name, Modifier.weight(1f), color = c.ink)
                        TextButton({ container.radio.toggle(st) }) { Text(if (playing?.id == st.id) "Stop" else "Play") }
                    }
                }
                ident?.let { TextButton({ openUrl(ctx, "https://www.liveatc.net/search/?icao=$it") }) { Text("$it on LiveATC.net") } }
            }
            FooterNote("LiveATC opens in its own app or website; its terms don't allow other apps to play its streams. Your own receivers play right here, even with the screen off.")
        }
    }

    adding?.let { kind -> AddRadioEntryDialog(kind, { adding = null }) { text, detail ->
        container.tracker.logRadio(kind, text, detail); adding = null } }
}

@Composable
private fun AddRadioEntryDialog(kind: RadioLogEntry.Kind, onDismiss: () -> Unit, onSave: (String, String?) -> Unit) {
    var value by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf("") }
    val hint = when (kind) {
        RadioLogEntry.Kind.SQUAWK -> "Four digits, each 0 to 7."
        RadioLogEntry.Kind.ATIS -> "Information letter (A–Z) and airport"
        RadioLogEntry.Kind.FREQUENCY -> "e.g. Tower 120.5"
        RadioLogEntry.Kind.CLEARANCE -> "C·R·A·F·T: clearance limit, route, altitude, frequency, transponder."
        RadioLogEntry.Kind.ALTIMETER -> "e.g. 29.92"
        RadioLogEntry.Kind.NOTE -> "Note"
    }
    val valid = when (kind) { RadioLogEntry.Kind.SQUAWK -> Squawk.isValid(value); else -> value.isNotBlank() }
    AlertDialog(onDismiss, title = { Text("Log ${kind.label}") },
        text = { Column {
            OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), label = { Text(kind.label) }, supportingText = { Text(hint) },
                singleLine = kind != RadioLogEntry.Kind.CLEARANCE && kind != RadioLogEntry.Kind.NOTE,
                keyboardOptions = KeyboardOptions(keyboardType = if (kind == RadioLogEntry.Kind.SQUAWK) KeyboardType.Number else KeyboardType.Text))
            if (kind == RadioLogEntry.Kind.ATIS || kind == RadioLogEntry.Kind.FREQUENCY || kind == RadioLogEntry.Kind.SQUAWK) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(detail, { detail = it }, Modifier.fillMaxWidth(), label = { Text("Detail (optional)") }, singleLine = true)
            }
        } },
        confirmButton = { TextButton({
            val text = when (kind) { RadioLogEntry.Kind.SQUAWK -> "Squawk $value"; RadioLogEntry.Kind.ATIS -> "ATIS ${value.uppercase()}"
                RadioLogEntry.Kind.ALTIMETER -> "Altimeter $value"; else -> value.trim() }
            onSave(text, detail.trim().ifEmpty { if (kind == RadioLogEntry.Kind.SQUAWK) Squawk.meaning(value) else null })
        }, enabled = valid) { Text("Add") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}
