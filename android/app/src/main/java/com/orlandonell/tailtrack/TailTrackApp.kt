package com.orlandonell.tailtrack

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.orlandonell.tailtrack.billing.ProStore
import com.orlandonell.tailtrack.data.AdsbClient
import com.orlandonell.tailtrack.data.AirportStore
import com.orlandonell.tailtrack.data.AtisService
import com.orlandonell.tailtrack.data.FleetStore
import com.orlandonell.tailtrack.data.FrequencyDirectory
import com.orlandonell.tailtrack.data.LogbookStore
import com.orlandonell.tailtrack.data.SettingsStore
import com.orlandonell.tailtrack.data.TailTrackDatabase
import com.orlandonell.tailtrack.data.WeatherService
import com.orlandonell.tailtrack.service.Notifier
import com.orlandonell.tailtrack.tracking.ActiveFlightFile
import com.orlandonell.tailtrack.tracking.FlightTracker
import com.orlandonell.tailtrack.tracking.TrackerHooks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/** Hand-rolled service locator: one instance of each store for the process. */
class AppContainer(val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val http = AdsbClient.defaultHttp()
    val adsb = AdsbClient(http)
    val db = TailTrackDatabase.create(app)
    val settings = SettingsStore(app, scope)
    val logbook = LogbookStore(db, scope)
    val fleet = FleetStore(db, scope)
    val airports = AirportStore(app, http)
    val weather = WeatherService(http)
    val atis = AtisService(http)
    val frequencies = FrequencyDirectory(app.cacheDir, http)
    val pro = ProStore(app, scope, settings)
    val notifier = Notifier(app)
    val radio = com.orlandonell.tailtrack.service.RadioController(app, scope, settings)

    val pathFinder = com.orlandonell.tailtrack.data.PastFlightPathFinder(scope, adsb, logbook, fleet, airports)

    @Volatile var showTraffic: Boolean = true

    val tracker = FlightTracker(
        scope = scope, client = adsb, airports = airports, logbook = logbook,
        activeStore = ActiveFlightFile(app), trafficEnabled = { showTraffic }, atis = atis, weather = weather,
    )

    init {
        scope.launch { settings.showTraffic.collect { showTraffic = it } }
        tracker.hooks = object : TrackerHooks {
            override fun notify(title: String, body: String) = notifier.alert(title, body)
            override fun trackingStarted() = com.orlandonell.tailtrack.service.TrackingService.start(app)
            override fun trackingEnded() = com.orlandonell.tailtrack.service.TrackingService.stop(app)
        }
        scope.launch {
            airports.load()
            tracker.resumeInterruptedFlightIfAny()
            if (airports.state.value.cacheIsStale && airports.state.value.usingFullDatabase) airports.downloadFullDatabase()
        }
    }

    /**
     * Erases TailTrack's data from this phone: flights, aircraft, photos, settings and every cache.
     * With [keepAccount] (the Profile tab's "Erase all TailTrack data") the pilot profile, its photo, the
     * sign-in link and the accepted terms stay, so the user remains signed in; Pro lives in Google Play and
     * is untouched either way.
     */
    suspend fun deleteEverything(keepAccount: Boolean = false) {
        val avatar = if (keepAccount) settings.profile.value?.avatarFileName else null
        tracker.reset()
        radio.eraseAll()
        logbook.deleteAll()
        fleet.deleteAll()
        if (keepAccount) settings.clearAllExceptAccount() else settings.clearAll()
        airports.clearCache()
        frequencies.clearCache()
        com.orlandonell.tailtrack.data.AppLog.clear()
        // Everything in app storage except the DataStore folder (and the kept avatar photo).
        app.filesDir.listFiles()?.forEach { f ->
            when {
                f.name == "datastore" -> {}
                f.name == "photos" && f.isDirectory -> f.listFiles()?.forEach { p -> if (p.name != avatar) p.deleteRecursively() }
                else -> f.deleteRecursively()
            }
        }
        app.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        airports.load()   // back to the built-in starter list; the full database downloads again next launch
    }
}

class TailTrackApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        com.orlandonell.tailtrack.data.AppLog.init(this)
        com.orlandonell.tailtrack.data.AppLog.log("app", "launch")
        container = AppContainer(this)
        Notifier.createChannels(this)
    }
}

val Context.container: AppContainer get() = (applicationContext as TailTrackApp).container
