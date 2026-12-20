package com.ghostsensei.drive.jobs

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.GhostAiEngine
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.data.DriveRepository
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.edit.EditWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * v2.7 Activity registry: every long job in one list — WorkManager transfers + edits/exports (tag "transfer"),
 * in-app AI jobs started from the photo editor ([InAppJobs]), [OfflineProgress] downloads, and the Ghost AI model download.
 */
object ActivityJobs {
    private const val TAG = "GhostActivity"

    fun snap(wi: WorkInfo): WorkSnap {
        val p = wi.progress
        val o = wi.outputData
        return WorkSnap(
            id = wi.id.toString(), tags = wi.tags, state = wi.state.name,
            name = p.getString("name") ?: o.getString("name"),
            phase = p.getString("phase") ?: "", done = p.getLong("done", 0L), total = p.getLong("total", 0L),
            waiting = p.getBoolean(ActivityLogic.KEY_WAITING, false),
            error = o.getString("error"),
            outName = o.getString("name"), outPath = o.getString(ActivityLogic.KEY_OUT),
            seq = 0L,
        )
    }

    private fun modelSnap(): Flow<ModelSnap?> = flow {
        val f = runCatching { GhostAiEngine.modelState }.getOrNull()
        if (f == null) emit(null) else emitAll(f.map { m -> ModelSnap(m.downloading, m.ready, m.downloadedBytes, m.totalBytes, m.error) })
    }.catch { emit(null) }

    private val cache = ConcurrentHashMap<Int, Flow<List<JobRow>>>()

    /** The whole Activity list, ordered (running → waiting → finished). Never shows empty while a download is active. */
    fun rows(context: Context): Flow<List<JobRow>> {
        val app = context.applicationContext
        return cache.getOrPut(0) {
            val work: Flow<List<WorkInfo>> = runCatching { WorkManager.getInstance(app).getWorkInfosByTagFlow(DriveRepository.TAG_TRANSFER) }
                .getOrElse { flowOf(emptyList()) }
                .catch { Log.w(TAG, "work infos", it); emit(emptyList()) }
            combine(work, InAppJobs.snaps, modelSnap(), OfflineProgress.snaps) { infos, inApp, model, offline ->
                ActivityLogic.reduce(inApp + offline + infos.map(::snap), model)
            }
        }
    }

    /**
     * Cancels an active job from the Activity sheet or item 3-dot menu, killing the active download job
     * and cleaning up any partial `.part` or temporary files.
     */
    fun cancel(context: Context, row: JobRow) {
        runCatching {
            when {
                row.id.startsWith("offline:") -> {
                    val msgId = OfflineProgress.messageIdOf(row.id)
                    OfflineProgress.cancel(row.id)
                    if (msgId != null) {
                        Graph.scope.launch(Dispatchers.IO) {
                            runCatching {
                                Graph.repo.dao.item(msgId)?.let { Graph.repo.clearPendingOffline(it) }
                            }
                        }
                    }
                }
                row.kind == JobKind.MODEL -> GhostAiEngine.pauseDownload()
                row.inApp -> InAppJobs.cancel(row.id)
                else -> WorkManager.getInstance(context.applicationContext).cancelWorkById(UUID.fromString(row.id))
            }
        }.onFailure { Log.w(TAG, "cancel", it) }
    }

    fun clearFinished(context: Context) {
        InAppJobs.clearFinished()
        OfflineProgress.clearFinished()
        runCatching { WorkManager.getInstance(context.applicationContext).pruneWork() }
    }

    /** The uploaded result of a finished edit (newest drive item with that name), or null while it is still uploading. */
    suspend fun findResult(row: JobRow): ItemEntity? = withContext(Dispatchers.IO) {
        val n = row.outName ?: row.outPath?.let { File(it).name } ?: return@withContext null
        runCatching { Graph.repo.dao.allItemsNow().filter { it.name == n }.maxByOrNull { it.date } }.getOrNull()
    }

    /** Opens the local result file in a viewer (used while the upload is still running). */
    fun openLocal(context: Context, row: JobRow): Boolean {
        val f = row.outPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0 } ?: return false
        return runCatching {
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
            val mime = when (f.extension.lowercase()) { "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "webp" -> "image/webp"; "mp4" -> "video/mp4"; "m4a" -> "audio/mp4"; else -> "*/*" }
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }
}

/**
 * Jobs that run inside the app process (photo-editor AI tools on a phone photo / custom sky photo), app-scoped so they
 * survive leaving the editor. One heavy job at a time: they share [EditWorker.gate] with the background edits.
 */
object InAppJobs {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val seq = AtomicLong(0)
    private val _snaps = MutableStateFlow<List<WorkSnap>>(emptyList())
    val snaps: StateFlow<List<WorkSnap>> = _snaps.asStateFlow()
    private val jobs = ConcurrentHashMap<String, Job>()

    private fun set(id: String, f: (WorkSnap) -> WorkSnap) = _snaps.update { l -> l.map { if (it.id == id) f(it) else it } }

    fun start(name: String, op: String, kind: JobKind = JobKind.AI, errorText: (Throwable) -> String = { it.message ?: it.javaClass.simpleName },
              block: suspend ((Float) -> Unit) -> File?): String {
        val id = "inapp-" + UUID.randomUUID().toString()
        val tags = setOf(if (kind == JobKind.EXPORT) ActivityLogic.TAG_KIND_EXPORT else ActivityLogic.TAG_KIND_AI, ActivityLogic.TAG_OP + op, ActivityLogic.TAG_IN_APP, "name:$name")
        _snaps.update { it + WorkSnap(id, tags, "ENQUEUED", name = name, seq = -1_000_000_000L + seq.incrementAndGet()) }
        val app = runCatching { Graph.app }.getOrNull()
        app?.let { InAppKeepAliveWorker.ensure(it) }
        jobs[id] = scope.launch {
            try {
                EditWorker.gate.withPermit {
                    set(id) { it.copy(state = "RUNNING", total = 100, done = 0) }
                    var last = -1L
                    val out = block { f ->
                        val pct = (f.coerceIn(0f, 1f) * 100).toLong()
                        if (pct != last) { last = pct; set(id) { it.copy(done = pct) } }
                    }
                    set(id) { it.copy(state = "SUCCEEDED", done = 100, outName = out?.name, outPath = out?.absolutePath) }
                    app?.let { runCatching { com.ghostsensei.drive.work.Notifications.done(it, id.hashCode(), tr("Ready ✓", "Ready ✓", "तैयार ✓"), name) } }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                set(id) { it.copy(state = "CANCELLED") }
            } catch (e: OutOfMemoryError) {
                set(id) { it.copy(state = "FAILED", error = tr("Not enough memory on phone. Try on a smaller photo", "Phone ki memory kam pad gayi. Chhoti photo pe try karo", "फ़ोन की मेमोरी कम पड़ गई। छोटी फ़ोटो पर कोशिश करें")) }
            } catch (e: Throwable) {
                Log.w("GhostActivity", "in-app job $op", e)
                set(id) { it.copy(state = "FAILED", error = runCatching { errorText(e) }.getOrDefault(e.javaClass.simpleName)) }
                app?.let { runCatching { com.ghostsensei.drive.work.Notifications.done(it, id.hashCode(), tr("Couldn't finish", "Poora nahi hua", "पूरा नहीं हुआ"), name) } }
            } finally {
                jobs.remove(id)
            }
        }
        return id
    }

    fun cancel(id: String) { jobs[id]?.cancel() ?: set(id) { if (it.state == "ENQUEUED" || it.state == "RUNNING") it.copy(state = "CANCELLED") else it } }

    fun clearFinished() = _snaps.update { l -> l.filter { it.state == "ENQUEUED" || it.state == "RUNNING" } }

    /** Notification "Cancel": stops every app-side job. */
    fun cancelAll() { jobs.keys.toList().forEach { cancel(it) } }
}
