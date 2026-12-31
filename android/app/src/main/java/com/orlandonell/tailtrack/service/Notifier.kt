package com.orlandonell.tailtrack.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.orlandonell.tailtrack.MainActivity
import com.orlandonell.tailtrack.R

class Notifier(private val context: Context) {
    companion object {
        const val CHANNEL_TRACKING = "tracking"
        const val CHANNEL_ALERTS = "alerts"
        const val CHANNEL_PLAYBACK = "playback"
        const val ID_TRACKING = 1001
        private var alertId = 2000

        fun createChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_TRACKING, context.getString(R.string.tracking_channel),
                NotificationManager.IMPORTANCE_LOW).apply { description = "Shows your flight while TailTrack follows it."; setShowBadge(false) })
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ALERTS, context.getString(R.string.alerts_channel),
                NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Landing and signal-loss alerts." })
            nm.createNotificationChannel(NotificationChannel(CHANNEL_PLAYBACK, context.getString(R.string.playback_channel),
                NotificationManager.IMPORTANCE_LOW))
        }

        fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** One-off alert (landed, signal lost, emergency squawk). Silently skipped without notification permission. */
    fun alert(title: String, body: String) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            android.os.Build.VERSION.SDK_INT >= 33) return
        val n = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_plane).setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openAppIntent(context)).setAutoCancel(true).build()
        runCatching { NotificationManagerCompat.from(context).notify(alertId++, n) }
    }
}
