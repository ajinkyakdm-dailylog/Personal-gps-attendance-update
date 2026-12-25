package com.personal.attendance.v2.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.personal.attendance.v2.R
import com.personal.attendance.v2.ui.MainActivity

object NotificationHelper {
    const val CHANNEL_EVENTS = "attendance_v2_events"
    const val CHANNEL_ALERTS = "attendance_v2_alerts"

    private const val ID_CHECK_IN = 2001
    private const val ID_PENDING_EXIT = 2002
    private const val ID_CHECK_OUT = 2003
    private const val ID_ALERT = 2004

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val eventsChannel = NotificationChannel(
            CHANNEL_EVENTS,
            context.getString(R.string.channel_events_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.channel_events_desc)
            enableVibration(true)
        }

        val alertsChannel = NotificationChannel(
            CHANNEL_ALERTS,
            context.getString(R.string.channel_alerts_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.channel_alerts_desc)
        }

        nm.createNotificationChannel(eventsChannel)
        nm.createNotificationChannel(alertsChannel)
    }

    private fun canPost(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun showCheckIn(context: Context, title: String, message: String) {
        post(context, CHANNEL_EVENTS, ID_CHECK_IN, title, message)
    }

    fun showPendingExit(context: Context, title: String, message: String) {
        post(context, CHANNEL_EVENTS, ID_PENDING_EXIT, title, message)
    }

    fun showCheckOut(context: Context, title: String, message: String) {
        post(context, CHANNEL_EVENTS, ID_CHECK_OUT, title, message)
    }

    fun showAlert(context: Context, title: String, message: String) {
        post(context, CHANNEL_ALERTS, ID_ALERT, title, message)
    }

    private fun post(context: Context, channelId: String, id: Int, title: String, message: String) {
        ensureChannels(context)
        if (!canPost(context)) return

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_attendance)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(openAppIntent(context))
            .setAutoCancel(true)
            .setPriority(
                if (channelId == CHANNEL_EVENTS) NotificationCompat.PRIORITY_HIGH
                else NotificationCompat.PRIORITY_DEFAULT
            )
            .build()

        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // Permission revoked concurrently; safely ignore.
        }
    }
}
