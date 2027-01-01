package com.example.cloudnest.work

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.cloudnest.MainActivity
import com.example.cloudnest.R
import com.example.cloudnest.data.hasNotificationPermission
import com.example.cloudnest.ui.formatSize

object Notifier {

    const val CHANNEL_DONE = "done"
    private const val ID_DONE = 2001

    private fun post(context: Context, notification: Notification) {
        if (!hasNotificationPermission(context)) return
        try {
            NotificationManagerCompat.from(context).notify(ID_DONE, notification)
        } catch (e: SecurityException) {
            // notifications are switched off
        }
    }

    /** "Everything is in Telegram. Delete it from this phone?" with a one-tap action. */
    fun backupDone(context: Context, count: Int, bytes: Long) {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(
            context, 10,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            flags,
        )
        val free = PendingIntent.getService(
            context, 11,
            Intent(context, BackupService::class.java).setAction(BackupService.ACTION_FREE_NOW),
            flags,
        )
        val text = context.getString(R.string.notif_done_body, count, formatSize(bytes))
        post(
            context,
            NotificationCompat.Builder(context, CHANNEL_DONE)
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentTitle(context.getString(R.string.notif_done_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(open)
                .addAction(0, context.getString(R.string.notif_delete_action), free)
                .build(),
        )
    }

    fun freed(context: Context, removed: Int) {
        post(
            context,
            NotificationCompat.Builder(context, CHANNEL_DONE)
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentTitle(context.getString(R.string.notif_freed_title))
                .setContentText(
                    if (removed > 0) context.getString(R.string.notif_freed_body, removed)
                    else context.getString(R.string.notif_freed_none)
                )
                .setAutoCancel(true)
                .build(),
        )
    }
}
