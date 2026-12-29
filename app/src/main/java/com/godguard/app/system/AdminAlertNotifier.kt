package com.godguard.app.system

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import com.godguard.app.model.EventType

object AdminAlertNotifier {
    private const val CHANNEL_ID = "god_guard_admin_alerts"

    fun showAlert(context: Context, title: String, message: String, notificationId: Int) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Managed Device Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts for God Password use, offline devices, and tamper attempts."
            }
            nm.createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(notificationId, notification) }
    }

    fun isHighPriority(type: EventType): Boolean = when (type) {
        EventType.GOD_PASSWORD_USED,
        EventType.ACCESSIBILITY_DISABLED,
        EventType.CLOCK_CHANGED,
        EventType.EMERGENCY_UNLOCK_USED -> true
        else -> false
    }
}
