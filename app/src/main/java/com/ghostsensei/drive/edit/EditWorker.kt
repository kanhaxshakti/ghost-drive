package com.ghostsensei.drive.edit

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.R
import com.ghostsensei.drive.core.FileKind
import com.ghostsensei.drive.core.Mp4Faststart
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.work.Notifications
import com.ghostsensei.drive.work.UploadWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.drinkless.tdlib.TdApi
import java.io.File

/**
 * One photo/video edit in the background: original from Telegram (or the cache) → edit on the phone →
 * new file uploaded next to the original (the original is never changed).
 */
class EditWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    companion object {
        const val KEY_MSG = "msg"; const val KEY_NAME = "name"; const val KEY_OP = "op"
        const val KEY_A = "a"; const val KEY_B = "b"; const val KEY_SPEC = "spec"
        /** v2.7: Ghost AI chat session to post the result to (0 = none) */
        const val KEY_CHAT = "chat"
        /** v2.6: source keys ("m:<id>" / "p:<uri>"), their names, the kind of a phone source, the output folder ([ROOT] = My Drive) */
        const val KEY_SRC = "src"; const val KEY_NAMES = "names"; const val KEY_KIND = "kind"; const val KEY_FOLDER = "folder"
        const val ROOT = "__root__"
        /** v2.7: ERASE mask (PNG path, white = erase) */
        const val KEY_MASK = "mask"
        /** v2.7: ops the classic image() branch handles itself; every other AiPhotoOps op goes to AiPhotoOps.apply */
        private val CLASSIC_IMAGE_OPS = setOf("REMOVE_BG", "ENHANCE", "GRAYSCALE", "ROTATE", "UPSCALE_2X", "UPSCALE_4X")
        private const val TAG = "GhostEdit"
        val gate = Semaphore(1)
    }

    private val notifId = id.hashCode()
    private var lastNotify = 0L
    private fun s(res: Int, vararg a: Any) = applicationContext.getString(res, *a)

    private fun report(name: String, phase: String, done: Long, total: Long, force: Boolean = false, waiting: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotify < 700) return
        lastNotify = now
        // v2.7: "waiting" = queued behind another heavy job (the ⇅ Activity sheet shows "Line mein #n")
        setProgressAsync(workDataOf(UploadWorker.P_NAME to name, UploadWorker.P_PHASE to phase, UploadWorker.P_DONE to done, UploadWorker.P_TOTAL to total,
            com.ghostsensei.drive.jobs.ActivityLogic.KEY_WAITING to waiting))
        runCatching {
            setForegroundAsync(Notifications.progressInfo(applicationContext, notifId, "$phase: $name",
                if (total == 100L) "$done%" else if (total > 0) "${formatBytes(done)} / ${formatBytes(total)}" else "",
                done, total, WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)))
        }
    }

    override suspend fun doWork(): Result {
        val msgId = inputData.getLong(KEY_MSG, 0L)
        val name = inputData.getString(KEY_NAME) ?: "file"
        val op = inputData.getString(KEY_OP) ?: return Result.failure()
        val a = inputData.getDouble(KEY_A, Double.NaN).takeIf { !it.isNaN() }
        val b = inputData.getDouble(KEY_B, Double.NaN).takeIf { !it.isNaN() }
        var spec = inputData.getString(KEY_SPEC)?.let { runCatching { Json.decodeFromString(VideoSpec.serializer(), it) }.getOrNull() }
        // v2.6: sources as keys ("m:<messageId>" drive / "p:<uri>" phone); the first is edited, the rest are merged after it
        val keys = inputData.getStringArray(KEY_SRC)?.toList()?.filter { it.isNotBlank() }.orEmpty().ifEmpty { listOf("m:$msgId") }
        val outFolderArg = inputData.getString(KEY_FOLDER)
        // v2.6: second integrity check before any editing (a re-signed copy doesn't edit)
        if (!com.ghostsensei.drive.Integrity.ok(applicationContext)) return fail(name, s(R.string.tamper_title))
        report(name, s(R.string.edit_phase_waiting), 0, 0, force = true, waiting = true)
        Graph.readyTd() ?: return if (runAttemptCount < 5) Result.retry() else fail(name, s(R.string.rend_err_login))
        val repo = Graph.repo
        // resolve drive sources up front (a gone file fails fast)
        val driveItems = HashMap<String, com.ghostsensei.drive.data.ItemEntity>()
        for (k in keys) if (k.startsWith("m:")) {
            val id = k.removePrefix("m:").toLongOrNull() ?: return fail(name, s(R.string.rend_err_gone))
            driveItems[k] = repo.dao.item(id) ?: repo.refreshItem(id) ?: return fail(name, s(R.string.rend_err_gone))
        }
        val first = keys.first()
        val firstItem = driveItems[first]
        val kind = firstItem?.kind ?: inputData.getString(KEY_KIND) ?: FileKind.VIDEO.name
        val outFolder: String? = when {
            outFolderArg == ROOT -> null
            outFolderArg != null -> outFolderArg
            else -> firstItem?.folderId
        }
        return gate.withPermit {
            val work = File(applicationContext.cacheDir, "edit/${first.hashCode()}-${System.currentTimeMillis()}").apply { mkdirs() }
            val downloaded = ArrayList<Pair<com.ghostsensei.drive.data.ItemEntity, Int>>()
            val pinned = ArrayList<String>()
            try {
                val srcFiles = ArrayList<File>()
                for ((i, k) in keys.withIndex()) {
                    val item = driveItems[k]
                    if (item != null) {
                        report(item.name, s(R.string.rend_phase_download), 0, item.size, force = true)
                        val f = repo.downloadLocal(item, priority = 8) { d, t -> report(item.name, s(R.string.rend_phase_download), d, t) }
                        downloaded += item to (repo.refreshItem(item.messageId)?.fileId ?: item.fileId)
                        repo.pinnedPaths += f.absolutePath; pinned += f.absolutePath
                        srcFiles += f
                    } else {
                        // phone file: copy it into the job's folder (the picker's permission may end with the app)
                        val uri = Uri.parse(k.removePrefix("p:"))
                        val ext = (inputData.getStringArray(KEY_NAMES)?.getOrNull(i) ?: name).substringAfterLast('.', if (kind == FileKind.IMAGE.name) "jpg" else "mp4")
                        val f = File(work, "src$i.$ext")
                        report(name, s(R.string.edit_phase_waiting), 0, 0, force = true)
                        applicationContext.contentResolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it, 1 shl 16) } }
                            ?: throw java.io.IOException(s(R.string.rend_err_read))
                        srcFiles += f
                    }
                }
                val src = srcFiles.first()
                if (op == "MERGE") {
                    if (srcFiles.size < 2) throw java.io.IOException("merge needs 2+ videos")
                    spec = (spec ?: VideoSpec()).copy(mergeUris = srcFiles.drop(1).map { Uri.fromFile(it).toString() })
                }
                val out: File = if (kind == FileKind.IMAGE.name) image(name, src, op, a, work) else video(name, src, op, a, b, spec, work)
                // upload as a new file (next to the original, or where the chat asked)
                val uri = FileProvider.getUriForFile(applicationContext, applicationContext.packageName + ".files", out)
                withContext(Dispatchers.Main) { repo.enqueueUploads(listOf(uri), outFolder, persist = false) }
                Notifications.done(applicationContext, notifId, s(R.string.edit_done_title), s(R.string.edit_done_text, out.name))
                inputData.getLong(KEY_CHAT, 0L).takeIf { it != 0L }?.let { sid -> runCatching { com.ghostsensei.drive.ai.ChatResults.done(applicationContext, sid, op, out, uri) } }
                Result.success(workDataOf(UploadWorker.P_NAME to out.name, com.ghostsensei.drive.jobs.ActivityLogic.KEY_OUT to out.absolutePath))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "edit $op", e)
                work.deleteRecursively()
                inputData.getLong(KEY_CHAT, 0L).takeIf { it != 0L }?.let { sid -> runCatching { com.ghostsensei.drive.ai.ChatResults.failed(sid, op, name, e.message ?: e.javaClass.simpleName) } }
                fail(name, e.message ?: e.javaClass.simpleName)
            } finally {
                pinned.forEach { repo.pinnedPaths -= it }
                for ((item, fid) in downloaded) {
                    if (fid != 0 && !repo.prefs.isPermanentDownload(item.messageId, fid)) {
                        withContext(NonCancellable) { runCatching { Graph.repo.td().send(TdApi.DeleteFile(fid)) } }
                    }
                }
                // the phone copies are only needed for this job
                work.listFiles()?.filter { it.name.startsWith("src") }?.forEach { it.delete() }
            }
        }
    }

    private suspend fun image(name: String, src: File, op: String, a: Double?, work: File): File = withContext(Dispatchers.Default) {
        com.ghostsensei.drive.edit.ai.PhotoModelPolicy.requireAllowed(op)
        val bmp = try { ImageOps.load(src, Int.MAX_VALUE) } catch(e:OutOfMemoryError) {
            throw java.io.IOException("Not enough memory for this full-size edit. No smaller copy was saved.",e)
        } ?: throw java.io.IOException(s(R.string.rend_err_read))
        val phase = s(R.string.edit_phase_editing)
        report(name, phase, 0, 100, force = true)
        // v2.7: AI photo tools (blur, faces, bokeh, sky, expand, erase, cutout, colour, crop, Ultra HD …)
        if (op !in CLASSIC_IMAGE_OPS && op in com.ghostsensei.drive.edit.ai.AiPhotoOps.OPS) {
            val mask = inputData.getString(KEY_MASK)?.let { p -> android.graphics.BitmapFactory.decodeFile(p) }
            val result = try {
                com.ghostsensei.drive.edit.ai.AiPhotoOps.apply(applicationContext, bmp, op, a, mask) { f -> report(name, phase, (f * 100).toLong().coerceIn(0, 100), 100) }
            } catch (e: com.ghostsensei.drive.edit.ai.AiToolException) {
                throw java.io.IOException(e.userMessage)
            }
            val png=result.hasAlpha() || com.ghostsensei.drive.edit.ai.AiPhotoOps.outputMime(op)=="image/png"
            val outputName=com.ghostsensei.drive.edit.ai.AiOpSpec.outName(name,op).let { if(png) it.substringBeforeLast('.')+".png" else it }
            val out = File(work,outputName)
            ImageOps.save(result,out,png,quality=100)
            return@withContext out
        }
        val (result, suffix, png) = when (op) {
            "REMOVE_BG" -> Triple(BackgroundRemover.remove(bmp) { report(name, s(R.string.edit_phase_model), 0, 0, true) }, "no background", true)
            "ENHANCE" -> Triple(ImageOps.autoEnhance(bmp), "enhanced", false)
            "GRAYSCALE" -> Triple(ImageOps.apply(bmp, ImageOps.matrixFor(ImageOps.Filter.MONO)), "b&w", false)
            "ROTATE" -> Triple(ImageOps.rotate(bmp, (a ?: 90.0).toInt()), "rotated", false)
            "UPSCALE_2X", "UPSCALE_4X" -> {
                val f = if (op == "UPSCALE_4X") 4 else 2
                Upscaler.ensureModel(applicationContext) { d, t -> report(name, s(R.string.edit_phase_model), d, t) }
                Triple(Upscaler.upscale(applicationContext, bmp, f) { n, t -> report(name, phase, (n * 100L / t), 100) }, "${f}x", false)
            }
            else -> throw IllegalArgumentException("unknown photo edit $op")
        }
        val lossless=png || result.hasAlpha()
        val out = File(work, ImageOps.outName(name, suffix, if (lossless) "png" else "jpg"))
        ImageOps.save(result, out, lossless,quality=100)
        out
    }

    private suspend fun video(name: String, src: File, op: String, a: Double?, b: Double?, spec: VideoSpec?, work: File): File {
        val uri = Uri.fromFile(src)
        val p = VideoOps.probe(applicationContext, uri) ?: throw java.io.IOException(s(R.string.rend_err_read))
        val sp = spec ?: VideoOps.specFor(op, a, b, p.durationMs)
        val audioOnly = sp.extractAudio
        val base = name.substringBeforeLast('.').ifBlank { "video" }
        val suffix = when (op) { "MERGE" -> "merged"; "TRIM" -> "trim"; "MUTE" -> "muted"; "SPEED" -> "${sp.speed}x"; "ROTATE" -> "rotated"; "COMPRESS" -> "small"; "EXTRACT_AUDIO" -> "audio"; else -> "edited" }
        val raw = File(work, "raw.mp4")
        val phase = s(R.string.edit_phase_editing)
        report(name, phase, 0, 100, force = true)
        val bitrate = if (sp.compressHeight > 0) (sp.compressHeight * sp.compressHeight * 16 / 9 * 30 * 0.1).toInt().coerceIn(500_000, 4_000_000) else 0
        VideoOps.export(applicationContext, VideoOps.composition(applicationContext, uri, sp), raw, audioOnly, bitrate) { pct -> report(name, phase, pct.toLong(), 100) }
        val out = File(work, "$base ($suffix).${if (audioOnly) "m4a" else "mp4"}")
        if (!audioOnly && runCatching { Mp4Faststart.process(raw, out) }.getOrDefault(false)) raw.delete() else raw.renameTo(out)
        if (out.length() <= 0) throw java.io.IOException("empty output")
        return out
    }

    private fun fail(name: String, msg: String): Result {
        Notifications.done(applicationContext, notifId, s(R.string.edit_failed_title), "$name: $msg")
        return Result.failure(workDataOf(UploadWorker.P_NAME to name, "error" to msg))
    }
}
