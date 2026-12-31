package com.orlandonell.tailtrack.service

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.orlandonell.tailtrack.R
import com.orlandonell.tailtrack.container
import com.orlandonell.tailtrack.domain.Format
import com.orlandonell.tailtrack.tracking.Phase
import com.orlandonell.tailtrack.tracking.TrackerState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps the flight polling while TailTrack is in the background and shows
 * a live notification (the Android counterpart of the iOS Live Activity). On Android 16+ the
 * notification uses the progress-centric Live Updates style.
 */
class TrackingService : Service() {
    private var job: Job? = null

    companion object {
        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, TrackingService::class.java)) }
        }
        fun stop(context: Context) { context.stopService(Intent(context, TrackingService::class.java)) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val state = container.tracker.state.value
        startForegroundCompat(buildNotification(state))
        job?.cancel()
        job = container.scope.launch {
            container.tracker.state.sample(2000).collect { s ->
                if (!s.isActive) { stopSelf(); return@collect }
                getSystemService(android.app.NotificationManager::class.java).notify(Notifier.ID_TRACKING, buildNotification(s))
            }
        }
        return START_STICKY
    }

    private fun startForegroundCompat(n: Notification) {
        if (Build.VERSION.SDK_INT >= 29) startForeground(Notifier.ID_TRACKING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(Notifier.ID_TRACKING, n)
    }

    /** Android 15+: dataSync services are time-limited. Save state and stop; reopening the app resumes with catch-up. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        com.orlandonell.tailtrack.data.AppLog.log("service", "foreground service timed out (Android dataSync limit)")
        container.tracker.appDidEnterBackground()
        container.notifier.alert("Tracking paused", "Android limits background tracking. Open TailTrack to catch up on your flight.")
        stopSelf()
    }

    override fun onDestroy() { job?.cancel(); super.onDestroy() }

    private fun buildNotification(s: TrackerState): Notification {
        val f = s.flight
        val title = buildString {
            append(f?.tailNumber ?: "TailTrack")
            f?.let { append(" · ${it.routeTitle}") }
        }
        val parts = ArrayList<String>()
        parts += if (s.phase == Phase.ENROUTE || s.phase == Phase.PREFLIGHT || s.phase == Phase.ARRIVED) s.phase.label else s.statusDetail.ifEmpty { s.phase.label }
        s.latest?.baroAltitudeFt?.let { parts += Format.feet(it) }
        s.latest?.groundSpeedKt?.let { parts += Format.knots(it) }
        s.remainingNM?.takeIf { s.phase == Phase.ENROUTE }?.let { parts += Format.nm(it) + " to go" }
        s.etaMs?.let { parts += "ETA " + Format.clockTime(it, false) }
        val text = parts.joinToString(" · ")
        val updated = s.latest?.let { "Updated ${Format.localTime(it.fetchedAt)}" }

        val b = NotificationCompat.Builder(this, Notifier.CHANNEL_TRACKING)
            .setSmallIcon(R.drawable.ic_stat_plane).setContentTitle(title).setContentText(text)
            .setSubText(updated).setOngoing(true).setOnlyAlertOnce(true).setColor(getColor(R.color.notif_accent))
            .setContentIntent(Notifier.openAppIntent(this)).setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        s.progress?.let { b.setProgress(1000, (it * 1000).toInt(), false) }
        val n = b.build()
        if (Build.VERSION.SDK_INT >= 36) requestPromoted(n)
        return n
    }

    /** Android 16 Live Updates: ask for the promoted-ongoing treatment (requires only the manifest-free extra). */
    private fun requestPromoted(n: Notification) {
        runCatching { n.extras.putBoolean("android.requestPromotedOngoing", true) }
    }
}
