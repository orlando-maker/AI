package com.orlandonell.tailtrack

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.orlandonell.tailtrack.data.AdsbSnapshot
import com.orlandonell.tailtrack.data.WeatherService
import com.orlandonell.tailtrack.domain.GreatCircle
import com.orlandonell.tailtrack.model.Aircraft
import com.orlandonell.tailtrack.model.Airport
import com.orlandonell.tailtrack.model.Flight
import com.orlandonell.tailtrack.model.LatLon
import com.orlandonell.tailtrack.model.PilotProfile
import com.orlandonell.tailtrack.model.TrackPoint
import com.orlandonell.tailtrack.model.TrainingMilestone
import com.orlandonell.tailtrack.service.TrackingService
import com.orlandonell.tailtrack.tracking.Phase
import com.orlandonell.tailtrack.tracking.TrackerState
import com.orlandonell.tailtrack.ui.LegalDocuments
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Calendar
import kotlin.math.abs

/**
 * Promo capture: fills the real app with made-up demo flights and photographs its own screens.
 * Nothing in the shipping app is changed; this only exists in the test APK.
 */
@RunWith(AndroidJUnit4::class)
class PromoCapture {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val dev = UiDevice.getInstance(inst)
    private val app = ApplicationProvider.getApplicationContext<TailTrackApp>()
    private val box get() = app.container
    private val out = File(app.getExternalFilesDir(null), "promo").apply { deleteRecursively(); mkdirs() }

    private fun sh(c: String) = runCatching { dev.executeShellCommand(c) }
    /** The clean status bar Android provides for screenshots. */
    private fun tidyBar() {
        val d = "am broadcast -a com.android.systemui.demo -e command"
        sh("$d enter"); sh("$d clock -e hhmm 1000"); sh("$d battery -e level 100 -e plugged false")
        sh("$d network -e mobile hide"); sh("$d network -e satellite hide"); sh("$d network -e wifi show -e level 4 -e fully true"); sh("$d notifications -e visible false")
    }

    private fun shot(name: String, settle: Long = 900, tree: Boolean = true) {
        if (tree) { tidyBar(); dev.waitForIdle(1500) }
        Thread.sleep(settle)
        inst.uiAutomation.takeScreenshot()?.let { b ->
            File(out, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        if (tree) runCatching { dev.dumpWindowHierarchy(File(out, "$name.xml")) }
    }

    private val only = InstrumentationRegistry.getArguments().getString("only")?.split(",")
    private fun step(name: String, block: () -> Unit) {
        if (only != null && name !in only) return
        runCatching(block).onFailure { e ->
            File(out, "errors.txt").appendText("$name: ${e.stackTraceToString().take(1500)}\n\n")
            runCatching { shot("FAIL-$name", 100) }
        }
    }

    private fun tap(text: String, wait: Long = 8000) {
        dev.wait(Until.hasObject(By.textContains(text)), wait)
        for (i in 0..4) { if (runCatching { dev.findObject(By.textContains(text)).click() }.isSuccess) return; Thread.sleep(600) }
        error("no '$text'")
    }
    private fun up() = repeat(4) { dev.swipe(dev.displayWidth / 2, dev.displayHeight * 35 / 100, dev.displayWidth / 2, dev.displayHeight * 80 / 100, 15) }
    private fun tab(name: String) {
        // The bottom bar is the lowest match for the label.
        dev.wait(Until.hasObject(By.text(name)), 8000)
        dev.findObjects(By.text(name)).maxByOrNull { it.visibleBounds.bottom }!!.click(); Thread.sleep(900)
    }
    private fun scroll(px: Int) { dev.swipe(dev.displayWidth / 2, dev.displayHeight * 7 / 10, dev.displayWidth / 2, dev.displayHeight * 7 / 10 - px, 60); Thread.sleep(700) }

    /** The round buttons floating on the map card. */
    private fun mapButtons() = dev.findObjects(By.clickable(true)).map { it.visibleBounds }
        .filter { it.width() in 60..220 && abs(it.width() - it.height()) < 8 && it.top > dev.displayHeight / 4 && it.top < dev.displayHeight * 85 / 100 }

    /** Scrolls by dragging the top of the page, so the map underneath is not panned. */
    private fun lift() { dev.swipe(40, dev.displayHeight * 60 / 100, 40, dev.displayHeight * 25 / 100, 60); Thread.sleep(700) }

    // region Demo data

    private fun ap(id: String): Airport = box.airports.let { s ->
        val f = s.javaClass.getDeclaredField("byIdent").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") (f.get(s) as Map<String, Airport>)[id] ?: error("no airport $id")
    }

    /** A plausible flight along [pts]: climb, cruise, descent, one report every 10 seconds. */
    private fun fly(pts: List<LatLon>, start: Long, cruiseFt: Double, kt: Double): List<TrackPoint> {
        val legs = pts.zipWithNext().map { (a, b) -> GreatCircle.distanceNM(a, b) }
        val total = legs.sum()
        val track = ArrayList<TrackPoint>()
        var d = 0.0; var t = start
        while (d < total) {
            var i = 0; var rem = d
            while (i < legs.size - 1 && rem > legs[i]) { rem -= legs[i]; i++ }
            val k = (rem / legs[i]).coerceIn(0.0, 1.0)
            val a = pts[i]; val b = pts[i + 1]
            val climb = (d / 7.0).coerceIn(0.0, 1.0); val down = ((total - d) / 9.0).coerceIn(0.0, 1.0)
            val alt = 100 + (cruiseFt - 100) * minOf(climb, down)
            val vs = if (climb < 1) 700.0 else if (down < 1) -500.0 else 0.0
            val gs = kt * (0.72 + 0.28 * minOf(climb, 1.0)) + (track.size % 5) * 0.6
            track += TrackPoint(t, a.lat + (b.lat - a.lat) * k, a.lon + (b.lon - a.lon) * k, alt, gs, GreatCircle.initialBearing(a, b), vs, false)
            d += gs / 360.0; t += 10_000
        }
        val e = pts.last()
        track += TrackPoint(t, e.lat, e.lon, null, 45.0, track.last().trackDeg, 0.0, true)
        return track
    }

    private fun day(month: Int, date: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance().apply { clear(); set(2026, month - 1, date, hour, minute, 0) }.timeInMillis

    private val coast = listOf(LatLon(37.468, -122.442), LatLon(37.115, -122.310), LatLon(36.935, -121.985))

    private fun seed() {
        val routes = listOf(
            listOf("KSQL", "KMRY", 13, 12, 10, 12), listOf("KMRY", "KSQL", 13, 12, 13, 5), listOf("KSQL", "KHAF", 10, 12, 15, 20),
            listOf("KSQL", "KLVK", 6, 12, 9, 40), listOf("KLVK", "KSQL", 6, 12, 11, 15), listOf("KSQL", "KWVI", 29, 11, 10, 30),
            listOf("KSQL", "KSTS", 22, 11, 9, 5), listOf("KSTS", "KSQL", 22, 11, 12, 10), listOf("KSQL", "KRHV", 14, 11, 14, 45),
            listOf("KSQL", "KHWD", 7, 11, 16, 0),
        )
        routes.forEachIndexed { i, r ->
            val a = ap(r[0] as String); val b = ap(r[1] as String)
            val start = day(r[3] as Int, r[2] as Int, r[4] as Int, r[5] as Int)
            val mid = when {
                a.ident == "KSQL" && b.ident == "KMRY" -> coast
                a.ident == "KMRY" && b.ident == "KSQL" -> coast.reversed()
                else -> { val m = LatLon((a.latitude + b.latitude) / 2 + 0.05, (a.longitude + b.longitude) / 2 - 0.05); listOf(m) }
            }
            val far = GreatCircle.distanceNM(a.coordinate, b.coordinate) > 35
            val tr = fly(listOf(a.coordinate) + mid + b.coordinate, start, if (far) 4500.0 else 2500.0, 112.0)
            box.logbook.add(Flight(id = "demo-$i", tailNumber = if (i == 3 || i == 4 || i == 9) "N54321" else "N12345", typeCode = "C172",
                departure = a, destination = b, startedTracking = start, firstContact = start, takeoffTime = start,
                landingTime = tr.last().time, track = tr, landingsCount = 1))
        }
        box.fleet.save(Aircraft(id = "demo-a", tailNumber = "N12345", typeCode = "C172", cruiseSpeedKt = 118.0))
        box.fleet.save(Aircraft(id = "demo-b", tailNumber = "N54321", typeCode = "C172", cruiseSpeedKt = 115.0, isClubPlane = true))
        val dates = listOf(day(10, 6, 12, 0), day(10, 24, 12, 0), day(11, 15, 12, 0), day(12, 5, 12, 0))
        runBlocking {
            box.settings.acceptTerms(LegalDocuments.VERSION)
            box.settings.saveProfile(PilotProfile(name = "Jamie Rivera", certificateLine = "Student Pilot", homeAirportIdents = listOf("KSQL"),
                milestones = TrainingMilestone.defaultSyllabus().mapIndexed { i, m -> if (i < 4) m.copy(completed = true, date = dates[i]) else m }, priorHours = 22.0))
            box.settings.setSetupDone(); box.settings.setAppearance("light"); box.settings.setShowTraffic(false)
        }
    }

    /** Weather for the demo airports, in the same format aviationweather.gov returns. */
    private fun stubWeather() {
        val metar = """[{"icaoId":"KMRY","rawOb":"METAR KMRY 301754Z 28006KT 10SM FEW025 16/08 A3020","wspd":6,"wdir":280,"visib":10,"temp":16,"fltCat":"VFR"}]"""
        val taf = """[{"icaoId":"KMRY","rawTAF":"TAF KMRY 301720Z 3018/3118 28007KT P6SM FEW025 FM310300 12004KT P6SM SKC"}]"""
        val http = OkHttpClient.Builder().addInterceptor { c ->
            val body = if (c.request().url.encodedPath.contains("taf")) taf else metar
            Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        box.javaClass.getDeclaredField("weather").apply { isAccessible = true }.set(box, WeatherService(http))
    }

    private lateinit var live: List<TrackPoint>

    /** Puts the tracker part-way through a flight, exactly as it looks with real reports coming in. */
    private fun setLive(fraction: Double) {
        val now = System.currentTimeMillis()
        val n = (live.size * fraction).toInt().coerceIn(2, live.size - 2)
        val last = live[n - 1]
        val shift = now - last.time
        val track = live.take(n).map { it.copy(time = it.time + shift) }
        val f = Flight(id = "live", tailNumber = "N12345", typeCode = "C172", departure = ap("KSQL"), destination = ap("KMRY"),
            startedTracking = track.first().time, firstContact = track.first().time, takeoffTime = track.first().time, track = track)
        val snap = AdsbSnapshot("a061d9", "N12345", "N12345", last.latitude, last.longitude, last.altitudeFt, last.altitudeFt, last.groundSpeedKt,
            last.trackDeg, last.verticalRateFpm, false, null, "C172", 0.4, now, "adsb.lol")
        val flow = box.tracker.javaClass.getDeclaredField("_state").apply { isAccessible = true }.get(box.tracker)
        @Suppress("UNCHECKED_CAST")
        (flow as MutableStateFlow<TrackerState>).value = TrackerState(Phase.ENROUTE, f, snap, "Live via adsb.lol",
            Aircraft(id = "demo-a", tailNumber = "N12345", typeCode = "C172", cruiseSpeedKt = 118.0), updatedAt = now)
    }

    // endregion

    @Test fun capture() {
        val auto = inst.uiAutomation
        runCatching { auto.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS) }
        val t0 = System.currentTimeMillis()
        while (box.airports.state.value.count == 0 && System.currentTimeMillis() - t0 < 20_000) Thread.sleep(200)
        seed(); stubWeather(); box.pro.setDebugPro(true)
        box.tracker.javaClass.getDeclaredField("isCatchingUp").apply { isAccessible = true }.set(box.tracker, true) // no network lookups for a made-up tail
        live = fly(listOf(ap("KSQL").coordinate) + coast + ap("KMRY").coordinate, 0L, 5500.0, 118.0)
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        sh("wm dismiss-keyguard"); dev.wait(Until.hasObject(By.text("Logbook")), 40_000); Thread.sleep(3000)

        step("logbook") { tab("Logbook"); shot("logbook", 1500); scroll(900); shot("logbook-flights"); scroll(900); shot("logbook-flights2") }
        step("detail") {
            tab("Logbook"); scroll(700); dev.findObjects(By.textContains("Dec 13, 2026, 10:12")).first().click()
            shot("detail", 9000); scroll(1100); shot("detail-2"); scroll(1100); shot("detail-3"); dev.pressBack(); Thread.sleep(800)
        }
        step("stats") { up(); tap("Pilot Stats"); shot("stats"); scroll(900); shot("stats-2"); dev.pressBack(); Thread.sleep(800) }
        step("passport") { tap("Airport Passport"); shot("passport"); dev.pressBack(); Thread.sleep(800) }
        step("wrapped") { tap("in the Air"); shot("wrapped"); dev.pressBack(); Thread.sleep(800) }
        step("profile") { tab("Profile"); shot("profile"); tap("Training & Ratings"); shot("training"); scroll(700); shot("training-2"); dev.pressBack(); Thread.sleep(800)
            tap("Achievements"); shot("achievements"); dev.pressBack(); Thread.sleep(800) }
        step("aircraft") { tab("Aircraft"); shot("aircraft") }
        step("live") {
            setLive(0.60); tab("Fly"); Thread.sleep(7000)
            mapButtons().last { it.right < mapButtons().maxOf { b -> b.right } }.let { dev.click(it.centerX(), it.centerY()) } // follow off
            Thread.sleep(800); setLive(0.60); shot("live", 9000); lift(); shot("live-2", 4000); lift(); shot("live-3", 2500)
        }
        step("weather") { tap("KMRY — ATIS"); shot("weather", 9000); scroll(900); shot("weather-2"); dev.pressBack(); Thread.sleep(1000) }
        step("notification") {
            setLive(0.60); TrackingService.start(app); Thread.sleep(3500)
            dev.pressHome(); shot("home", 2000)
            setLive(0.60); Thread.sleep(2500); dev.openNotification(); shot("shade", 2500)
            runCatching { dev.findObject(By.res("android:id/expand_button")).click() }; shot("shade-open", 1500)
            dev.pressBack(); Thread.sleep(700)
            dev.sleep(); Thread.sleep(1500); dev.wakeUp(); setLive(0.60); shot("lockscreen", 3500)
            dev.swipe(dev.displayWidth / 2, dev.displayHeight * 8 / 10, dev.displayWidth / 2, dev.displayHeight / 5, 20); Thread.sleep(1200)
        }
        step("map") {
            sh("wm dismiss-keyguard"); app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(3500)
            setLive(0.60); tab("Fly"); up(); Thread.sleep(800)
            // The full screen button is the right-most button on the map.
            mapButtons().maxByOrNull { it.right }!!.let { dev.click(it.centerX(), it.centerY()) }; shot("map", 12000)
            if (InstrumentationRegistry.getArguments().getString("quick") != null) return@step
            for (i in 0..77) { setLive(0.08 + 0.72 * i / 77.0); shot("map-%02d".format(i), 420, false) }
        }
        TrackingService.stop(app)
    }
}
