package me.chinmaysingh.pewceps.core.common.reminder

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import me.chinmaysingh.pewceps.core.common.R

const val REMINDER_CHANNEL_ID = "checkin_reminders"

fun hasNotificationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

/** Creates the "Check-in reminders" channel. Safe to call repeatedly. */
fun ensureReminderChannel(context: Context) {
    val channel = NotificationChannel(
        REMINDER_CHANNEL_ID,
        context.getString(R.string.reminder_channel_name),
        NotificationManager.IMPORTANCE_DEFAULT,
    ).apply { description = context.getString(R.string.reminder_channel_description) }
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
}

/** Posts the reminder for [kind]; tapping opens the app's launcher activity. No-op without permission. */
fun postReminderNotification(context: Context, kind: String, copy: ReminderCopy) {
    if (!hasNotificationPermission(context)) return
    ensureReminderChannel(context)
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
    val tap = launch?.let {
        PendingIntent.getActivity(
            context,
            kind.hashCode(),
            it,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
    val notification = NotificationCompat.Builder(context, REMINDER_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_reminder)
        .setContentTitle(copy.title)
        .setContentText(copy.text)
        .setAutoCancel(true)
        .setContentIntent(tap)
        .build()
    NotificationManagerCompat.from(context).notify(kind.hashCode(), notification)
}
