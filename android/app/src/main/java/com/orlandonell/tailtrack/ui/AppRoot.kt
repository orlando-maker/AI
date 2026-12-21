package com.orlandonell.tailtrack.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.orlandonell.tailtrack.ui.theme.Accent
import com.orlandonell.tailtrack.ui.theme.AppIconChoice
import com.orlandonell.tailtrack.ui.theme.TailTheme
import com.orlandonell.tailtrack.ui.theme.TailTrackTheme
import kotlinx.coroutines.launch

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.FLY, "Fly", Icons.Filled.FlightTakeoff),
    Tab(Routes.LOGBOOK, "Logbook", Icons.AutoMirrored.Filled.MenuBook),
    Tab(Routes.AIRCRAFT, "Aircraft", Icons.Filled.Flight),
    Tab(Routes.PROFILE, "Profile", Icons.Filled.AccountCircle),
    Tab(Routes.SETTINGS, "Settings", Icons.Filled.Settings),
)

@Composable
fun TailTrackRoot() {
    val container = rememberContainer()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isPro by container.pro.isPro.collectAsState()
    val checked by container.pro.hasCheckedEntitlement.collectAsState()
    val accentId by container.settings.accent.collectAsState("safetyOrange")
    val appearance by container.settings.appearance.collectAsState("system")
    val iconId by container.settings.appIcon.collectAsState("paper")
    val legalVersion by container.settings.acceptedLegalVersion.collectAsState(-1)
    val setupDone by container.settings.setupDone.collectAsState(true)
    val profile by container.settings.profile.collectAsState()

    // A Pro colour falls back to the brand orange if Pro lapses, and returns if it's renewed.
    val accent = Accent.fromId(accentId).let { if (it.requiresPro && !isPro) Accent.SafetyOrange else it }
    val dark = when (appearance) { "light" -> false; "dark" -> true; else -> null }

    LaunchedEffect(isPro, checked, iconId) {
        if (checked && !isPro && AppIconChoice.fromId(iconId).requiresPro) {
            applyAppIcon(ctx, AppIconChoice.Paper); container.settings.setAppIcon("paper")
        }
    }

    TailTrackTheme(accent = accent, darkOverride = dark) {
        when {
            legalVersion < 0 -> androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background0(TailTheme.colors.paper))
            legalVersion < LegalDocuments.VERSION -> TermsGate { scope.launch { container.settings.acceptTerms(LegalDocuments.VERSION) } }
            !setupDone && (profile?.name.isNullOrEmpty()) -> CreateAccountScreen { p ->
                scope.launch { container.settings.saveProfile(p); container.settings.setSetupDone() }
            }
            else -> MainNav()
        }
    }
}

@Composable
private fun MainNav() {
    val nav = rememberNavController()
    val c = TailTheme.colors
    val back by nav.currentBackStackEntryAsState()
    val route = back?.destination?.route
    val showBar = route in Routes.topLevel

    Scaffold(
        containerColor = c.paper,
        bottomBar = {
            if (showBar) NavigationBar(containerColor = c.card) {
                tabs.forEach { t ->
                    NavigationBarItem(selected = route == t.route, onClick = {
                        nav.navigate(t.route) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true }
                    }, icon = { Icon(t.icon, t.label) }, label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = c.accent, selectedTextColor = c.accent, indicatorColor = c.accent.copy(alpha = 0.14f)))
                }
            }
        },
    ) { pad ->
        NavHost(nav, startDestination = Routes.FLY, modifier = Modifier.padding(pad)) {
            composable(Routes.FLY) { FlyScreen(nav) }
            composable(Routes.LOGBOOK) { LogbookScreen(nav) }
            composable(Routes.AIRCRAFT) { FleetScreen(nav) }
            composable(Routes.PROFILE) { ProfileScreen(nav) }
            composable(Routes.SETTINGS) { SettingsScreen(nav) }
            composable(Routes.PAYWALL) { PaywallScreen(nav) }
            composable(Routes.CUSTOMIZE) { CustomizeScreen(nav) }
            composable(Routes.LEGAL) { LegalScreen(nav) }
            composable(Routes.LEGAL_DOC, listOf(navArgument("doc") { type = NavType.StringType })) { LegalDocumentScreen(it.arguments?.getString("doc") ?: "", nav) }
            composable(Routes.RECEIVERS) { ReceiversScreen(nav) }
            composable(Routes.FLIGHT, listOf(navArgument("id") { type = NavType.StringType })) { FlightDetailScreen(it.arguments?.getString("id") ?: "", nav) }
            composable(Routes.ADD_PAST) { AddPastFlightScreen(nav) }
            composable(Routes.SCAN) { ScanScreen(nav) }
            composable(Routes.STATS) { StatsScreen(nav) }
            composable(Routes.PASSPORT) { PassportScreen(nav) }
            composable(Routes.WRAPPED) { WrappedScreen(nav) }
            composable(Routes.ACHIEVEMENTS) { AchievementsScreen(nav) }
            composable(Routes.TRAINING) { TrainingScreen(nav) }
            composable(Routes.AIRCRAFT_EDIT, listOf(navArgument("id") { type = NavType.StringType })) { AircraftEditScreen(it.arguments?.getString("id") ?: "new", nav) }
            composable(Routes.CLUB_ADD) { ClubAddScreen(nav) }
            composable(Routes.AIRCRAFT_HISTORY, listOf(navArgument("id") { type = NavType.StringType })) { AircraftHistoryScreen(it.arguments?.getString("id") ?: "", nav) }
            composable(Routes.PROFILE_EDIT) { ProfileEditScreen(nav) }
        }
    }
}
