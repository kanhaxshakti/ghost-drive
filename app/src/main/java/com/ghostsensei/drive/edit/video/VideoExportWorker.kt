package com.ghostsensei.drive.edit.video

import android.content.Context
import android.util.Log
import androidx.core.content.FileProvider
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.R
import com.ghostsensei.drive.core.Mp4Faststart
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.DriveRepository
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.edit.EditWorker
import com.ghostsensei.drive.edit.VideoOps
import com.ghostsensei.drive.work.Notifications
import com.ghostsensei.drive.work.UploadWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.UUID

/** Starts a video-editor export in the background ([VideoExportWorker]). */
object VideoExportJobs {
    internal val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** Where phone clips / music are copied while the editor is open (the picker's permission ends with the app). */
    fun stagingDir(context: Context): File = File(context.cacheDir, "vedit/src").apply { mkdirs() }

    fun enqueue(context: Context, project: VProject, name: String): UUID {
        val dir = File(context.filesDir, "vedit/jobs").apply { mkdirs() }
        val f = File(dir, "${System.currentTimeMillis()}.json")
        f.writeText(json.encodeToString(VProject.serializer(), project))
        val req = OneTimeWorkRequestBuilder<VideoExportWorker>()
            .setInputData(workDataOf(VideoExportWorker.KEY_PROJECT to f.absolutePath, VideoExportWorker.KEY_NAME to name))
            .setConstraints(Constraints.Builder().setRequiresStorageNotLow(true).build())
            .addTag(DriveRepository.TAG_TRANSFER).addTag("edit").addTag("name:$name")
            .addTag(com.ghostsensei.drive.jobs.ActivityLogic.TAG_OP + "VIDEO_EXPORT").addTag(com.ghostsensei.drive.jobs.ActivityLogic.TAG_KIND_EXPORT)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("vedit-${f.name}", ExistingWorkPolicy.KEEP, req)
        return req.id
    }

    /** Output file name: "<first clip> (edited).mp4". */
    fun outName(project: VProject): String {
        val base = project.clips.firstOrNull()?.name?.substringBeforeLast('.')?.ifBlank { null } ?: "video"
        return "$base (edited).mp4"
    }
}

/**
 * Exports a multi-clip project: drive clips are fetched from Telegram (or the cache), the composition is rendered on
 * the phone with Media3 Transformer (H.264 + AAC), and the result is uploaded as a NEW drive file. Originals are never
 * changed. Runs one at a time with the other edits (shares [EditWorker.gate]).
 */
class VideoExportWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    companion object {
        const val KEY_PROJECT = "project"; const val KEY_NAME = "name"
        private const val TAG = "GhostVEdit"
    }

    private val notifId = id.hashCode()
    private var lastNotify = 0L
    private fun s(res: Int, vararg a: Any) = applicationContext.getString(res, *a)

    private fun report(name: String, phase: String, done: Long, total: Long, force: Boolean = false, waiting: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotify < 700) return
        lastNotify = now
        setProgressAsync(workDataOf(UploadWorker.P_NAME to name, UploadWorker.P_PHASE to phase, UploadWorker.P_DONE to done, UploadWorker.P_TOTAL to total,
            com.ghostsensei.drive.jobs.ActivityLogic.KEY_WAITING to waiting))
        runCatching {
            setForegroundAsync(Notifications.progressInfo(applicationContext, notifId, "$phase: $name",
                if (total == 100L) "$done%" else if (total > 0) "${formatBytes(done)} / ${formatBytes(total)}" else "",
                done, total, WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)))
        }
    }

    override suspend fun doWork(): Result {
        val jobFile = inputData.getString(KEY_PROJECT)?.let { File(it) } ?: return Result.failure()
        val name = inputData.getString(KEY_NAME) ?: "video.mp4"
        val project = runCatching { VideoExportJobs.json.decodeFromString(VProject.serializer(), jobFile.readText()) }.getOrNull()
            ?: return fail(name, s(R.string.rend_err_read), jobFile, null)
        if (project.clips.isEmpty()) return fail(name, s(R.string.rend_err_read), jobFile, project)
        report(name, s(R.string.edit_phase_waiting), 0, 0, force = true, waiting = true)
        val needsTd = project.clips.any { it.key.startsWith("m:") } || project.music?.key?.startsWith("m:") == true
        if (needsTd) Graph.readyTd() ?: return if (runAttemptCount < 5) Result.retry() else fail(name, s(R.string.rend_err_login), jobFile, project)
        val repo = Graph.repo

        return EditWorker.gate.withPermit {
            val work = File(applicationContext.cacheDir, "vedit/out-${System.currentTimeMillis()}").apply { mkdirs() }
            val downloaded = ArrayList<Pair<ItemEntity, Int>>()
            val pinned = ArrayList<String>()
            var firstDrive: ItemEntity? = null
            try {
                suspend fun local(key: String, label: String): File {
                    if (key.startsWith("m:")) {
                        val id = key.removePrefix("m:").toLongOrNull() ?: throw java.io.IOException(s(R.string.rend_err_gone))
                        val item = repo.dao.item(id) ?: repo.refreshItem(id) ?: throw java.io.IOException(s(R.string.rend_err_gone))
                        if (firstDrive == null) firstDrive = item
                        report(item.name, s(R.string.rend_phase_download), 0, item.size, force = true)
                        val f = repo.downloadLocal(item, priority = 8) { d, t -> report(item.name, s(R.string.rend_phase_download), d, t) }
                        if (downloaded.none { it.first.messageId == item.messageId }) downloaded += item to (repo.refreshItem(item.messageId)?.fileId ?: item.fileId)
                        repo.pinnedPaths += f.absolutePath; pinned += f.absolutePath
                        return f
                    }
                    val f = File(key.removePrefix("f:"))
                    if (!f.exists() || f.length() <= 0) throw java.io.IOException("${s(R.string.rend_err_read)} ($label)")
                    return f
                }
                // the same drive video used twice (split / duplicate) is fetched once
                val cache = HashMap<String, File>()
                val files = project.clips.map { c -> cache.getOrPut(c.key) { local(c.key, c.name) } }
                val musicFile = project.music?.let { m -> runCatching { cache.getOrPut(m.key) { local(m.key, m.name) } }.getOrNull() }

                val phase = s(R.string.edit_phase_editing)
                report(name, phase, 0, 100, force = true)
                val composition = VideoComposer.build(project, files, musicFile)
                val (w, h) = Timeline.outputSize(project)
                val raw = File(work, "raw.mp4")
                VideoOps.export(applicationContext, composition, raw, audioOnly = false, videoBitrate = Timeline.bitrate(w, h, project.fps)) { pct ->
                    report(name, phase, pct.toLong(), 100)
                }
                val out = File(work, name)
                if (runCatching { Mp4Faststart.process(raw, out) }.getOrDefault(false)) raw.delete() else raw.renameTo(out)
                if (!out.exists() || out.length() <= 0) throw java.io.IOException("empty output")

                val folder = project.folderId ?: firstDrive?.folderId
                val uri = FileProvider.getUriForFile(applicationContext, applicationContext.packageName + ".files", out)
                withContext(Dispatchers.Main) { repo.enqueueUploads(listOf(uri), folder, persist = false) }
                Notifications.done(applicationContext, notifId, s(R.string.edit_done_title), s(R.string.edit_done_text, out.name))
                cleanupStaging(project)
                jobFile.delete()
                Result.success(workDataOf(UploadWorker.P_NAME to out.name, com.ghostsensei.drive.jobs.ActivityLogic.KEY_OUT to out.absolutePath))
            } catch (e: kotlinx.coroutines.CancellationException) {
                work.deleteRecursively()
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "export", e)
                work.deleteRecursively()
                fail(name, e.message ?: e.javaClass.simpleName, jobFile, project)
            } finally {
                pinned.forEach { repo.pinnedPaths -= it }
                for ((item, fid) in downloaded) {
                    if (fid != 0 && !repo.prefs.isPermanentDownload(item.messageId, fid)) {
                        withContext(NonCancellable) { runCatching { repo.td().send(TdApi.DeleteFile(fid)) } }
                    }
                }
            }
        }
    }

    /** Phone clips / music were copied for this export only. */
    private fun cleanupStaging(p: VProject) {
        val staging = VideoExportJobs.stagingDir(applicationContext).absolutePath
        (p.clips.map { it.key } + listOfNotNull(p.music?.key)).filter { it.startsWith("f:") }.map { File(it.removePrefix("f:")) }
            .filter { it.absolutePath.startsWith(staging) }.forEach { runCatching { it.delete() } }
    }

    private fun fail(name: String, msg: String, jobFile: File, p: VProject?): Result {
        Notifications.done(applicationContext, notifId, s(R.string.edit_failed_title), "$name: $msg")
        runCatching { jobFile.delete() }
        p?.let { cleanupStaging(it) }
        return Result.failure(workDataOf(UploadWorker.P_NAME to name, "error" to msg))
    }
}
