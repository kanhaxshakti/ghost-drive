package com.ghostsensei.drive.work

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ghostsensei.drive.Graph
import java.util.concurrent.TimeUnit

/** Every ~15 min: new camera photos/videos (DCIM/Camera) are uploaded into the "Camera Backup" folder. */
class AutoBackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    companion object {
        const val NAME = "camera-backup"
        const val FOLDER = "Camera Backup"

        fun schedule(context: Context, wifiOnly: Boolean) {
            val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
        }

        fun cancel(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(NAME)
    }

    override suspend fun doWork(): Result {
        val prefs = Graph.prefs
        if (!prefs.autoBackup) return Result.success()
        Graph.readyTd() ?: return Result.retry()
        val since = prefs.autoBackupSince
        val found = mutableListOf<Pair<android.net.Uri, Long>>()
        for (collection in listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)) {
            val pathCol = if (Build.VERSION.SDK_INT >= 29) MediaStore.MediaColumns.RELATIVE_PATH else MediaStore.MediaColumns.DATA
            val proj = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_ADDED, pathCol)
            runCatching {
                applicationContext.contentResolver.query(
                    collection, proj, "${MediaStore.MediaColumns.DATE_ADDED} > ?", arrayOf(since.toString()),
                    "${MediaStore.MediaColumns.DATE_ADDED} ASC",
                )?.use { c ->
                    val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val dCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                    val pCol = c.getColumnIndexOrThrow(pathCol)
                    while (c.moveToNext()) {
                        val path = c.getString(pCol) ?: continue
                        if (!path.contains("DCIM/Camera", ignoreCase = true)) continue
                        found += ContentUris.withAppendedId(collection, c.getLong(idCol)) to c.getLong(dCol)
                    }
                }
            }
        }
        if (found.isEmpty()) return Result.success()
        val folder = Graph.repo.ensureFolder(FOLDER)
        Graph.repo.enqueueUploads(found.map { it.first }, folder.id, persist = false, wifiOnly = prefs.autoBackupWifiOnly)
        prefs.autoBackupSince = found.maxOf { it.second }
        return Result.success()
    }
}
