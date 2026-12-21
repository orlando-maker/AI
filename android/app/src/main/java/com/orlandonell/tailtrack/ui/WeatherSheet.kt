package com.orlandonell.tailtrack.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.orlandonell.tailtrack.data.AirportFrequency
import com.orlandonell.tailtrack.data.AirportWeather
import com.orlandonell.tailtrack.data.AtisReport
import com.orlandonell.tailtrack.domain.Format
import com.orlandonell.tailtrack.ui.theme.TailTheme

fun categoryColor(cat: String?): Color = when (cat?.uppercase()) {
    "VFR" -> Color(0xFF1F8F5C); "MVFR" -> Color(0xFF2178DB); "IFR" -> Color(0xFFD62938); "LIFR" -> Color(0xFFB02FD3)
    else -> Color(0xFF8A8D96)
}

/** ATIS (decoded), METAR, TAF and frequencies for one airport. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeatherSheet(ident: String, onDismiss: () -> Unit) {
    val container = rememberContainer()
    val ctx = LocalContext.current
    val c = TailTheme.colors
    var loading by remember { mutableStateOf(true) }
    var weather by remember { mutableStateOf<AirportWeather?>(null) }
    var atis by remember { mutableStateOf<List<AtisReport>>(emptyList()) }
    var freqs by remember { mutableStateOf<List<AirportFrequency>>(emptyList()) }

    LaunchedEffect(ident) {
        loading = true
        weather = container.weather.metars(listOf(ident)).firstOrNull()
        atis = container.atis.reports(ident)
        freqs = container.frequencies.frequencies(ident)
        loading = false
    }

    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.paper) {
        Column(Modifier.fillMaxHeight(0.92f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("$ident — ATIS & Weather", style = MaterialTheme.typography.titleLarge, color = c.ink)
            if (loading) Row(Modifier.padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("Getting the ATIS…", color = c.secondary)
            }
            atis.forEach { report ->
                val d = report.decoded
                SectionTitle(report.title)
                TailCard {
                    Text("INFORMATION ${(d.information ?: report.letter ?: "").uppercase()}", fontWeight = FontWeight.Bold, color = c.accent)
                    d.issuedZulu?.let { Text("Issued $it", style = MaterialTheme.typography.bodySmall, color = c.secondary) }
                    Spacer(Modifier.height(6.dp))
                    d.wind?.let { KeyValueRow("Wind", it) }
                    d.visibility?.let { KeyValueRow("Visibility", it) }
                    if (d.weather.isNotEmpty()) KeyValueRow("Weather", d.weather.joinToString(", "))
                    if (d.sky.isNotEmpty()) KeyValueRow("Sky", d.sky.joinToString("; "))
                    d.temperature?.let { KeyValueRow("Temperature", it) }
                    d.altimeter?.let { KeyValueRow("Altimeter", it) }
                    (d.landing + d.departing + d.approaches).forEach { Text(it, Modifier.padding(top = 4.dp), color = c.ink) }
                    d.notices.forEach { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = c.secondary) }
                    Spacer(Modifier.height(8.dp))
                    Text(report.text, style = MaterialTheme.typography.labelSmall, color = c.tertiary, fontFamily = FontFamily.Monospace)
                }
            }
            weather?.let { w ->
                SectionTitle("METAR")
                TailCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        w.flightCategory?.let { StatusChip(it, categoryColor(it)) }
                    }
                    w.windSummary?.let { KeyValueRow("Wind", it) }
                    w.visibility?.let { KeyValueRow("Visibility", it) }
                    w.temperatureC?.let { KeyValueRow("Temperature", "%.0f°C".format(it)) }
                    Spacer(Modifier.height(6.dp))
                    Text(w.raw, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = c.ink)
                }
                w.taf?.let { taf ->
                    SectionTitle("TAF")
                    TailCard { Text(taf, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = c.ink) }
                }
            }
            if (!loading && weather == null && atis.isEmpty()) {
                TailCard { Text("No weather reporting at $ident. Try a nearby airport with an AWOS or ASOS.", color = c.secondary) }
            }
            if (freqs.isNotEmpty()) {
                SectionTitle("Frequencies")
                TailCard {
                    freqs.forEach { f -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(f.label, color = c.ink); Text(f.formatted, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = c.ink)
                    } }
                }
            }
            TextButton({ openUrl(ctx, "https://www.liveatc.net/search/?icao=$ident") }) { Text("Listen to $ident on LiveATC.net") }
            Text("Advisory only. Always listen to the official ATIS and get a proper weather briefing before flight. Digital ATIS via datis.clowd.io; frequencies from OurAirports. Verify them in the Chart Supplement.",
                style = MaterialTheme.typography.bodySmall, color = c.secondary)
        }
    }
}
