package com.orlandonell.tailtrack.ui

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.alpha
import androidx.navigation.NavController
import com.orlandonell.tailtrack.BuildConfig
import com.orlandonell.tailtrack.billing.ProductIds
import com.orlandonell.tailtrack.ui.theme.Accent
import com.orlandonell.tailtrack.ui.theme.AppIconChoice
import com.orlandonell.tailtrack.ui.theme.Palette
import com.orlandonell.tailtrack.ui.theme.TailTheme
import kotlinx.coroutines.launch

private val quips = listOf(
    "A good landing is any landing you can walk away from. A great one is when the airplane can fly again.",
    "Remember: the three most useless things in aviation are altitude above you, runway behind you, and fuel in the truck.",
    "Takeoffs are optional. Landings are mandatory.",
    "Aviate, navigate, communicate. In that order.",
    "Your logbook never lies. Your hobbs meter occasionally does.",
    "The pattern is full of Cessnas, and one of them is you.",
    "Always keep your airspeed up, and your sense of humor higher.",
)

const val PLAY_REDEEM_URL = "https://play.google.com/redeem"

private fun versionLabel(context: Context): String {
    val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
    return "${info?.versionName ?: "1.0"} (${info?.longVersionCode ?: 1})"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen(nav: NavController) {
    val container = rememberContainer()
    val ctx = LocalContext.current
    val c = TailTheme.colors
    val scope = rememberCoroutineScope()
    val isPro by container.pro.isPro.collectAsState()
    val appearance by container.settings.appearance.collectAsState("system")
    val airportState by container.airports.state.collectAsState()
    val showTraffic by container.settings.showTraffic.collectAsState(true)
    var taps by remember { mutableIntStateOf(0) }
    var showEgg by remember { mutableStateOf(false) }
    var foundFirst by remember { mutableStateOf(false) }
    var showSecret by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    var quip by remember { mutableStateOf(quips[0]) }

    TailScreen("Settings") {
        SectionTitle("Appearance")
        TailCard {
            val options = listOf("system" to "System", "light" to "Light", "dark" to "Dark")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                options.forEachIndexed { i, (id, label) ->
                    SegmentedButton(appearance == id, { scope.launch { container.settings.setAppearance(id) } },
                        SegmentedButtonDefaults.itemShape(i, options.size)) { Text(label) }
                }
            }
            NavRow("Customize", icon = Icons.Filled.Palette) { nav.navigate(Routes.CUSTOMIZE) }
        }

        SectionTitle("TailTrack Pro")
        TailCard {
            if (isPro) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Verified, null, tint = Palette.ProGold)
                    Spacer(Modifier.width(10.dp))
                    Text("TailTrack Pro is active", color = Palette.ProGold, fontWeight = FontWeight.SemiBold)
                }
            } else {
                Row(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.PAYWALL) }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Upgrade to TailTrack Pro", fontWeight = FontWeight.Bold, color = c.ink)
                        Text("Unlimited aircraft, exports, satellite maps", style = MaterialTheme.typography.bodySmall, color = c.secondary)
                    }
                    Icon(Icons.Filled.Flight, null, tint = Palette.ProGold)
                }
                Spacer(Modifier.height(8.dp))
                TextButton({ scope.launch { container.pro.restorePurchases() } }) { Text("Restore Purchases") }
                TextButton({ openUrl(ctx, PLAY_REDEEM_URL) }) { Text("Redeem Code") }
                val err by container.pro.purchaseError.collectAsState()
                err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        }

        SectionTitle("Live map")
        TailCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Nearby traffic", fontWeight = FontWeight.Medium, color = c.ink)
                    Text("Show other aircraft near yours on the live map.", style = MaterialTheme.typography.bodySmall, color = c.secondary)
                }
                Switch(showTraffic, { scope.launch { container.settings.setShowTraffic(it) } })
            }
        }

        SectionTitle("Airports")
        TailCard {
            KeyValueRow("Database", airportState.statusDescription)
            if (airportState.isDownloading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp)); Text("Downloading OurAirports data…", color = c.secondary)
                }
            } else {
                TextButton({ scope.launch { container.airports.downloadFullDatabase() } }) {
                    Text(if (airportState.usingFullDatabase) "Update airport database" else "Download full airport database")
                }
            }
            airportState.downloadError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        FooterNote("Worldwide airport data from OurAirports (public domain, ~10 MB, cached on device). Includes every US field — from private strips and tiny GA fields up to KATL and KSFO. Downloads automatically and refreshes itself monthly; the button forces an immediate update.")

        SectionTitle("Radio")
        TailCard { NavRow("My receivers", icon = Icons.Filled.Sensors) { nav.navigate(Routes.RECEIVERS) } }
        FooterNote("Play live ATC from a receiver you run yourself. LiveATC.net is linked from each airport, but its terms don't allow other apps to play its streams.")

        SectionTitle("Open data sources")
        TailCard {
            NavRow("adsb.lol — community ADS-B network", icon = Icons.Filled.Language) { openUrl(ctx, "https://adsb.lol") }
            Divider0()
            NavRow("OurAirports", icon = Icons.Filled.Language) { openUrl(ctx, "https://ourairports.com") }
        }
        FooterNote("TailTrack reads live positions from adsb.lol, a free, community-run ADS-B network (data under the Open Database License). Consider feeding them from a Raspberry Pi receiver at your home field — coverage where you fly gets better and the networks stay free.")

        SectionTitle("About")
        TailCard {
            Row(Modifier.fillMaxWidth().combinedClickable(
                onClick = {
                    taps += 1
                    if (taps >= 7) { taps = 0; foundFirst = true; quip = quips.random(); showEgg = true }
                },
                onLongClick = { if (foundFirst) showSecret = true },
            ).padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Version", color = c.ink); Text(versionLabel(ctx), color = c.secondary)
            }
            Divider0()
            NavRow("Legal", icon = Icons.Filled.Gavel) { nav.navigate(Routes.LEGAL) }
            Divider0()
            NavRow("tailtrackapp.com", icon = Icons.Filled.Language) { openUrl(ctx, LegalDocuments.WEBSITE_URL) }
            Divider0()
            NavRow("Contact support", icon = Icons.Filled.Email) { openUrl(ctx, "mailto:${LegalDocuments.SUPPORT_EMAIL}") }
            Divider0()
            NavRow("Report a Problem", icon = Icons.Filled.BugReport) { reporting = true }
        }
        FooterNote("TailTrack is a logging and flight-following companion. It is not a certified navigation, traffic, or separation tool — never use it for navigation, traffic avoidance, or flight decisions. ADS-B coverage of low-altitude GA flight varies by terrain and receiver density.")
        if (BuildConfig.DEBUG) {
            val forced by container.pro.debugProOverride.collectAsState()
            SectionTitle("Debug")
            TailCard { Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Force Pro entitlement", Modifier.weight(1f), color = c.ink)
                Switch(forced, { container.pro.setDebugPro(it) })
            } }
        }
    }

    if (reporting) ReportProblemDialog { reporting = false }
    if (showEgg) AlertDialog({ showEgg = false }, confirmButton = { TextButton({ showEgg = false }) { Text("Roger") } },
        title = { Text("Cleared for takeoff ✈️") },
        text = { Text("$quip\n\nTailTrack was designed and built by a student pilot at KSQL. Blue skies.") })
    if (showSecret) AlertDialog({ showSecret = false },
        confirmButton = { TextButton({ openUrl(ctx, "mailto:${LegalDocuments.SUPPORT_EMAIL}?subject=Cleared%20for%20takeoff&body=FLAPS30") }) { Text("Email the code word") } },
        dismissButton = { TextButton({ showSecret = false; openUrl(ctx, PLAY_REDEEM_URL) }) { Text("Got a code? Redeem it") } },
        title = { Text("Secret hangar") },
        text = { Text("Nobody finds this. You did, and that's exactly the kind of pilot TailTrack is for.\n\nEmail the word FLAPS30 and I'll send you a free Pro promo code.") })
}

// region Customize

fun applyAppIcon(context: Context, choice: AppIconChoice) {
    val pm = context.packageManager
    AppIconChoice.entries.forEach { opt ->
        val component = ComponentName(context.packageName, "com.orlandonell.tailtrack.Launcher${opt.aliasSuffix}")
        pm.setComponentEnabledSetting(component,
            if (opt == choice) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP)
    }
}

@Composable
fun CustomizeScreen(nav: NavController) {
    val container = rememberContainer()
    val ctx = LocalContext.current
    val c = TailTheme.colors
    val scope = rememberCoroutineScope()
    val isPro by container.pro.isPro.collectAsState()
    val accentId by container.settings.accent.collectAsState("safetyOrange")
    val iconId by container.settings.appIcon.collectAsState("paper")
    val zulu by container.settings.useZulu.collectAsState(false)

    TailScreen("Customize", onBack = { nav.popBackStack() }) {
        SectionTitle("Accent color")
        TailCard {
            Accent.entries.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    row.forEach { a ->
                        val locked = a.requiresPro && !isPro
                        Column(Modifier.clickable {
                            if (locked) nav.navigate(Routes.PAYWALL) else scope.launch { container.settings.setAccent(a.id) }
                        }.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(52.dp).clip(CircleShape).background(a.color).alpha(if (locked) 0.55f else 1f), contentAlignment = Alignment.Center) {
                                if (accentId == a.id) Icon(Icons.Filled.Check, null, tint = Color.White)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(a.displayName, fontSize = 12.sp, color = c.ink, textAlign = TextAlign.Center)
                            if (locked) ProBadge()
                        }
                    }
                }
            }
        }
        FooterNote("Safety Orange is the TailTrack brand color. The rest come with Pro.")

        SectionTitle("App icon")
        TailCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                AppIconChoice.entries.forEach { opt ->
                    val locked = opt.requiresPro && !isPro
                    val (bg, fg) = when (opt) {
                        AppIconChoice.Paper -> Color(0xFFF2EBDC) to Color(0xFFF05421)
                        AppIconChoice.Ink -> Color(0xFF14161F) to Color(0xFFF2EBDC)
                        AppIconChoice.Sunset -> Color(0xFFF05421) to Color(0xFFFFF1D6)
                        AppIconChoice.Night -> Color(0xFF0B1236) to Color(0xFFF2BF40)
                    }
                    Column(Modifier.clickable {
                        if (locked) nav.navigate(Routes.PAYWALL) else {
                            scope.launch { container.settings.setAppIcon(opt.id) }
                            applyAppIcon(ctx, opt)
                        }
                    }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(60.dp).clip(RoundedCornerShape(14.dp)).background(bg), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Flight, null, tint = fg, modifier = Modifier.size(34.dp))
                            if (iconId == opt.id) Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).size(18.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
                            }
                        }
                        Text(opt.displayName, fontSize = 12.sp, color = c.ink)
                        if (locked) ProBadge()
                    }
                }
            }
        }
        FooterNote("Your launcher may take a moment to refresh after switching. Pro unlocks the alternate icons.")

        SectionTitle("Times")
        TailCard {
            val opts = listOf(false to "Local", true to "Zulu (UTC)")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                opts.forEachIndexed { i, (z, label) ->
                    SegmentedButton(zulu == z, { scope.launch { container.settings.setZulu(z) } },
                        SegmentedButtonDefaults.itemShape(i, opts.size)) { Text(label) }
                }
            }
        }
        FooterNote("Zulu is the clock ATIS, ATC and flight plans use. Flight stories you share stay in local time.")
    }
}

// endregion

// region Legal

@Composable
fun LegalScreen(nav: NavController) {
    val ctx = LocalContext.current
    TailScreen("Legal", onBack = { nav.popBackStack() }) {
        Spacer(Modifier.height(8.dp))
        TailCard {
            NavRow("Terms of Service") { openUrl(ctx, LegalDocuments.TERMS_URL) }
            Divider0()
            NavRow("Privacy Policy") { openUrl(ctx, LegalDocuments.PRIVACY_URL) }
            Divider0()
            NavRow("Acknowledgements & Data Sources") { nav.navigate(Routes.legalDoc("acknowledgements")) }
            Divider0()
            NavRow("Terms of Service (offline copy)") { nav.navigate(Routes.legalDoc("terms")) }
            Divider0()
            NavRow("Privacy Policy (offline copy)") { nav.navigate(Routes.legalDoc("privacy")) }
        }
        Spacer(Modifier.height(12.dp))
        TailCard {
            NavRow("tailtrackapp.com", icon = Icons.Filled.Language) { openUrl(ctx, LegalDocuments.WEBSITE_URL) }
            Divider0()
            NavRow(LegalDocuments.SUPPORT_EMAIL, icon = Icons.Filled.Email) { openUrl(ctx, "mailto:${LegalDocuments.SUPPORT_EMAIL}") }
        }
        FooterNote("© 2026 Orlando Nell. TailTrack is an independent app and is not affiliated with the FAA or any data provider.")
    }
}

@Composable
fun LegalDocumentScreen(doc: String, nav: NavController) {
    val (title, text) = when (doc) {
        "terms" -> "Terms of Service" to LegalDocuments.termsOfService
        "privacy" -> "Privacy Policy" to LegalDocuments.privacyPolicy
        else -> "Acknowledgements" to LegalDocuments.acknowledgements
    }
    TailScreen(title, onBack = { nav.popBackStack() }) {
        Text(text, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall, color = TailTheme.colors.ink)
    }
}

// endregion

// region Receivers

@Composable
fun ReceiversScreen(nav: NavController) {
    val container = rememberContainer()
    val radio = container.radio
    val streams by radio.streams.collectAsState()
    val playing by radio.playing.collectAsState()
    val buffering by radio.isBuffering.collectAsState()
    val error by radio.errorMessage.collectAsState()
    val c = TailTheme.colors
    var name by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }

    TailScreen("Receivers", onBack = { nav.popBackStack() }) {
        SectionTitle("Your receivers")
        TailCard {
            if (streams.isEmpty()) Text("None yet.", color = c.secondary)
            streams.forEach { s ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ radio.toggle(s) }) {
                        if (playing?.id == s.id && buffering) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Icon(if (playing?.id == s.id) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, tint = c.accent)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(s.name, fontWeight = FontWeight.Medium, color = c.ink)
                        Text(s.url, style = MaterialTheme.typography.bodySmall, color = c.secondary, maxLines = 1)
                    }
                    IconButton({ radio.delete(s) }) { Icon(Icons.Filled.Delete, "Delete", tint = c.secondary) }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        SectionTitle("Add a receiver")
        TailCard {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name (optional)") }, singleLine = true)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(address, { address = it; invalid = false }, Modifier.fillMaxWidth(), label = { Text("Stream address") },
                placeholder = { Text("http://192.168.1.20:8000/ksql") }, singleLine = true, isError = invalid)
            if (invalid) Text("That isn't a stream address. It should start with http:// or https://.", color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Button({ if (radio.add(name, address)) { name = ""; address = "" } else invalid = true }, enabled = address.isNotBlank()) { Text("Add receiver") }
        }
        FooterNote("Build your own with RTLSDR-Airband, free and open source: a Raspberry Pi and an RTL-SDR dongle tuned to your field's tower, ground and ATIS, streaming through Icecast. Paste the Icecast address here, like http://192.168.1.20:8000/ksql. Only add streams you own or have permission to use, and follow your country's rules on listening to and sharing ATC audio.")
    }
}

// endregion

// region Paywall

@Composable
fun PaywallScreen(nav: NavController) {
    val container = rememberContainer()
    val pro = container.pro
    val activity = LocalContext.current.findActivity()
    val ctx = LocalContext.current
    val c = TailTheme.colors
    val scope = rememberCoroutineScope()
    val isPro by pro.isPro.collectAsState()
    val plans by pro.plans.collectAsState()
    val loading by pro.isLoading.collectAsState()
    val error by pro.purchaseError.collectAsState()
    androidx.compose.runtime.LaunchedEffect(Unit) { pro.loadProducts() }
    androidx.compose.runtime.LaunchedEffect(isPro) { if (isPro) nav.popBackStack() }
    val trial = pro.trialLength

    TailScreen("", onBack = { nav.popBackStack() }) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Palette.Sky).padding(vertical = 28.dp, horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Flight, null, tint = Palette.ProGold, modifier = Modifier.size(56.dp))
            Text("TailTrack Pro", fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            Text(trial?.let { "Try everything free for $it." } ?: "For pilots who fly more than one plane —\nand want their data everywhere.",
                color = Color.White.copy(alpha = 0.75f), textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(16.dp))
        TailCard(radius = 18.dp, padding = 18.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ProFeature("Unlimited aircraft", "Free covers one plane; Pro covers the whole hangar and rentals.")
                ProFeature("Crew Mode", "Track any airline flight by callsign — DAL, AAL, UAL, and everyone else.")
                ProFeature("Pilot Stats", "Hours by month, personal records, most-visited airports.")
                ProFeature("Logbook page scanning", "Photograph your paper logbook — on-device recognition imports the entries.")
                ProFeature("Past flight paths", "TailTrack finds the real ADS-B track of flights you flew before you had the app, back as far as the archives go.")
                ProFeature("Exports & share cards", "GPX and CSV per flight, your whole logbook as one CSV, and shareable flight cards.")
                ProFeature("Satellite maps", "Satellite imagery on the live map.")
                ProFeature("Customize TailTrack", "Five more accent colors and three alternate app icons.")
            }
        }
        Spacer(Modifier.height(16.dp))
        if (plans.isEmpty()) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (loading) CircularProgressIndicator()
                Text(error ?: "Products unavailable. Install TailTrack from Google Play (or an internal test track) to purchase.",
                    style = MaterialTheme.typography.bodySmall, color = c.secondary, textAlign = TextAlign.Center)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                plans.forEach { p ->
                    val best = p.productId == ProductIds.YEARLY
                    val subtitle = when {
                        p.freeTrial != null -> "${p.freeTrial} free, then ${p.price} a ${if (p.productId == ProductIds.MONTHLY) "month" else "year"}"
                        p.productId == ProductIds.MONTHLY -> "Billed monthly · cancel anytime"
                        p.productId == ProductIds.YEARLY -> "Best value — under $2/month"
                        else -> "One purchase, yours forever"
                    }
                    val title = when (p.productId) { ProductIds.MONTHLY -> "Monthly"; ProductIds.YEARLY -> "Yearly"; else -> "Lifetime" }
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.card)
                        .then(if (best) Modifier.border2(Palette.ProGold) else Modifier)
                        .clickable { pro.purchase(activity, p) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(title, fontWeight = FontWeight.Bold, color = c.ink)
                            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.secondary)
                        }
                        Text(p.price, fontWeight = FontWeight.Bold, color = c.ink)
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        }
        Spacer(Modifier.height(16.dp))
        TailCard(radius = 18.dp, padding = 18.dp) {
            Text("By a pilot, for pilots", fontWeight = FontWeight.Bold, color = c.ink)
            Spacer(Modifier.height(6.dp))
            Text("TailTrack is designed and built by a high school student pilot. Subscribing supports a student's work and keeps TailTrack independent, ad-free and growing, for student pilots, seasoned pilots and anyone who just loves to fly.",
                color = c.secondary)
        }
        Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            TextButton({ scope.launch { pro.restorePurchases() } }) { Text("Restore Purchases") }
            TextButton({ openUrl(ctx, PLAY_REDEEM_URL) }) { Text("Redeem Code") }
            Row { TextButton({ openUrl(ctx, LegalDocuments.TERMS_URL) }) { Text("Terms of Service") }
                TextButton({ openUrl(ctx, LegalDocuments.PRIVACY_URL) }) { Text("Privacy Policy") } }
            val renewal = "Subscriptions renew automatically until cancelled in Google Play → Payments & subscriptions → Subscriptions. Prices shown in your local currency at purchase."
            Text(if (trial != null) "The free trial is for new subscribers. After $trial, the subscription starts at the price shown unless you cancel at least 24 hours before the trial ends. $renewal" else renewal,
                style = MaterialTheme.typography.labelSmall, color = c.tertiary, textAlign = TextAlign.Center)
        }
    }
}

private fun Modifier.border2(color: Color): Modifier = this.border(2.dp, color, RoundedCornerShape(14.dp))

@Composable
private fun ProFeature(title: String, detail: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Filled.Check, null, tint = TailTheme.colors.accent, modifier = Modifier.size(22.dp))
        Column {
            Text(title, fontWeight = FontWeight.Bold, color = TailTheme.colors.ink)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = TailTheme.colors.secondary)
        }
    }
}

// endregion
