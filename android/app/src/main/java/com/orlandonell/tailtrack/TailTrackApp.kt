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

    /** Delete Account: erases every local trace of the user. */
    suspend fun deleteEverything() {
        tracker.reset()
        logbook.deleteAll()
        fleet.deleteAll()
        settings.clearAll()
        airports.clearCache()
        frequencies.clearCache()
        app.filesDir.listFiles()?.forEach { if (it.isFile && it.name != "datastore") it.delete() }
        app.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
    }
}

class TailTrackApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Notifier.createChannels(this)
    }
}

val Context.container: AppContainer get() = (applicationContext as TailTrackApp).container
