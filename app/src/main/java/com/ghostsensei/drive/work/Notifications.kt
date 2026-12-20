package com.ghostsensei.drive.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.ForegroundInfo
import com.ghostsensei.drive.MainActivity
import com.ghostsensei.drive.R

object Notifications {
    const val CH_TRANSFER = "transfers"
    const val CH_DONE = "done"

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CH_TRANSFER, "Uploads & downloads", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_DONE, "Finished transfers", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun progressInfo(context: Context, id: Int, title: String, text: String, done: Long, total: Long, cancel: PendingIntent?): ForegroundInfo {
        val pct = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else 0
        val b = NotificationCompat.Builder(context, CH_TRANSFER)
            .setSmallIcon(R.drawable.ic_stat_ghost)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(openApp(context))
            .setProgress(100, pct, total <= 0)
        if (cancel != null) b.addAction(0, "Cancel", cancel)
        val n = b.build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(id, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(id, n)
    }

    fun done(context: Context, id: Int, title: String, text: String, intent: PendingIntent? = null) {
        if (!NotificationChoices.enabled(context, NotificationChoices.DONE)) return
        val n = NotificationCompat.Builder(context, CH_DONE)
            .setSmallIcon(R.drawable.ic_stat_ghost)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(intent ?: openApp(context))
            .build()
        val allowed = Build.VERSION.SDK_INT < 33 || androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.POST_NOTIFICATIONS,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!allowed) return
        try { NotificationManagerCompat.from(context).notify(id, n) } catch (e: SecurityException) { /* permission revoked */ }
    }
}
