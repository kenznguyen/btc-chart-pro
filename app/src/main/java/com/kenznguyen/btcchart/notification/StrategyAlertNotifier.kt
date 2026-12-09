package com.kenznguyen.btcchart.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.kenznguyen.btcchart.MainActivity
import com.kenznguyen.btcchart.R
import com.kenznguyen.btcchart.strategy.StrategyEvent
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** Two channels: a quiet persistent monitor channel and a high-importance strategy alert channel. */
internal object StrategyAlertNotifier {
    const val MONITOR_CHANNEL = "strategy_monitor_v1"
    const val ALERT_CHANNEL = "strategy_alerts_v1"
    const val MONITOR_ID = 1001
    private val alertIds = AtomicInteger(2_000)
    private val VIBRATION = longArrayOf(0, 250, 150, 250)

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                MONITOR_CHANNEL,
                context.getString(R.string.alert_channel_monitor),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setLockscreenVisibility(Notification.VISIBILITY_PUBLIC)
                setSound(null, null)
                enableVibration(false)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                ALERT_CHANNEL,
                context.getString(R.string.alert_channel),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                enableVibration(true)
                vibrationPattern = VIBRATION
                // The chime is played by AlertSound so it does not depend on the system player.
                setSound(null, null)
            },
        )
    }

    fun monitorNotification(
        context: Context,
        price: Double?,
        summary: String,
        stale: Boolean = false,
        muted: Boolean = false,
    ): Notification {
        val text = context.getString(
            if (stale) R.string.alert_monitor_stale else R.string.alert_monitor_text,
            price?.let { String.format(Locale.US, "%,.2f", it) } ?: "—",
            summary,
        ) + if (muted) " · " + context.getString(R.string.alert_monitor_muted) else ""
        return NotificationCompat.Builder(context, MONITOR_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(context.getString(R.string.alert_monitor_title))
            .setContentText(text)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(openApp(context))
            .build()
    }

    fun updateMonitor(
        context: Context,
        price: Double?,
        summary: String,
        stale: Boolean = false,
        muted: Boolean = false,
    ) {
        notifySafely(context, MONITOR_ID, monitorNotification(context, price, summary, stale, muted))
    }

    fun notifyTest(context: Context, price: Double?) {
        createChannels(context)
        AlertSound.play(context)
        val text = if (price != null && price.isFinite()) {
            context.getString(R.string.alert_test_text, String.format(Locale.US, "%,.2f", price))
        } else {
            context.getString(R.string.alert_test_text_no_price)
        }
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(context.getString(R.string.alert_test_title))
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build()
        notifySafely(context, alertIds.getAndIncrement(), notification)
    }

    fun notifyStrategyEvent(context: Context, event: StrategyEvent, settings: AlertSettings) {
        if (settings.soundEnabled) AlertSound.play(context)
        val roe = event.roePct?.takeIf { it.isFinite() }
            ?.let { "ROE " + String.format(Locale.US, "%+.2f%%", it) }
        val text = listOfNotNull(
            event.side,
            "Giá " + String.format(Locale.US, "%,.2f", event.price) + " USDT",
            roe,
        ).joinToString(" · ") + if (event.note.isNotBlank()) "\n" + event.note else ""
        val tag = strategyTag(event.source)
        val title = context.getString(R.string.alert_strategy_title, if (tag != null) "$tag ${event.kind}" else event.kind)
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVibrate(if (settings.vibrationEnabled) VIBRATION else longArrayOf(0))
            .setOnlyAlertOnce(false)
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .addAction(0, context.getString(R.string.alert_action_open), openApp(context))
            .addAction(0, context.getString(R.string.alert_action_mute), muteAlerts(context))
            .build()
        notifySafely(context, alertIds.getAndIncrement(), notification)
    }

    private fun notifySafely(context: Context, id: Int, notification: Notification) {
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // Notification permission can be revoked while the service keeps running.
        }
    }

    private fun muteAlerts(context: Context): PendingIntent {
        val intent = Intent(context, StrategyAlertService::class.java)
            .setAction(StrategyAlertService.ACTION_MUTE_1H)
        return PendingIntent.getService(
            context,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openApp(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
