package com.ghostsensei.drive.jobs

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ghostsensei.drive.work.Notifications
import kotlinx.coroutines.delay

/**
 * v2.9.15 Minimize: while app-side jobs (editor AI tools, Save as new) run, this keeps the app alive in the background
 * with a progress notification (title, %, Cancel). Cancel in the notification stops those jobs. Ends by itself when
 * nothing is left; each finished job then gets its own "Ready ✓" notification (see [InAppJobs]).
 */
class InAppKeepAliveWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    companion object {
        const val NAME = "inapp-keepalive"
        private const val NOTIF_ID = 0x6A0B

        fun ensure(ctx: Context) {
            runCatching {
                WorkManager.getInstance(ctx).enqueueUniqueWork(
                    NAME, ExistingWorkPolicy.KEEP,
                    OneTimeWorkRequestBuilder<InAppKeepAliveWorker>().setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build(),
                )
            }
        }

        /** Pure (tested): the notification's title + text for the running jobs. */
        fun text(running: List<WorkSnap>): Pair<String, String> {
            val pct = running.filter { it.total > 0 }.map { it.done * 100 / it.total }.takeIf { it.isNotEmpty() }?.average()?.toInt()
            val title = if (running.size == 1) (running[0].name ?: tr("Working…", "Kaam chal raha hai…", "काम चल रहा है…"))
                else tr("${running.size} jobs running", "${running.size} kaam chal rahe hain", "${running.size} काम चल रहे हैं")
            val text = (pct?.let { "$it% · " } ?: "") + tr("Ghost Drive keeps working in the background", "Ghost Drive background mein kaam kar raha hai", "Ghost Drive बैकग्राउंड में काम कर रहा है")
            return title to text
        }
    }

    private fun info(): ForegroundInfo {
        val running = InAppJobs.snaps.value.filter { it.state == "RUNNING" || it.state == "ENQUEUED" }
        val (t, x) = text(running)
        val done = running.sumOf { if (it.total > 0) it.done * 100 / it.total else 0L }
        val cancel = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
        return Notifications.progressInfo(applicationContext, NOTIF_ID, t, x, done, if (running.any { it.total > 0 }) 100L * running.size else 0L, cancel)
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = info()

    override suspend fun doWork(): Result {
        runCatching { setForeground(info()) }
        try {
            var idle = 0
            while (idle < 3) {
                val active = InAppJobs.snaps.value.any { it.state == "RUNNING" || it.state == "ENQUEUED" }
                if (active) { idle = 0; runCatching { setForeground(info()) } } else idle++
                delay(700)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            InAppJobs.cancelAll()   // "Cancel" in the notification
            throw e
        }
        return Result.success()
    }
}

/** tr() that also works before the app is set up (tests, a worker started cold). */
private fun tr(en: String, hing: String, hi: String): String = runCatching { com.ghostsensei.drive.ai.tr(en, hing, hi) }.getOrDefault(hing)
