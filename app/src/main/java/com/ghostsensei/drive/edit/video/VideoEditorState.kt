package com.ghostsensei.drive.edit.video

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.edit.VideoOps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.File

/** Everything the editor screen holds: the project with undo/redo, selection, playhead and clip preparation. */
internal class VideoEditorState {
    var project by mutableStateOf(VProject())
        private set
    private val undoStack = ArrayDeque<VProject>()
    private val redoStack = ArrayDeque<VProject>()
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set
    /** project edits since opening (asks before discarding) */
    var dirty by mutableStateOf(false); private set

    var selectedId by mutableStateOf<String?>(null)
    var selectedTextId by mutableStateOf<String?>(null)
    var playheadMs by mutableLongStateOf(0L)
    var playing by mutableStateOf(false)
    /** a trim handle is being dragged (the preview playlist waits until it ends) */
    var dragging by mutableStateOf(false)
    /** file key → 0..1 while it is being downloaded / copied */
    val progress = mutableStateMapOf<String, Float>()
    val errors = mutableStateMapOf<String, String>()
    var exported = false

    /** drive files this editor downloaded (were not on the phone before): deleted on close unless an export uses them */
    val tempDrive = ArrayList<Pair<Long, Int>>()
    /** phone files copied into the staging folder */
    val staged = ArrayList<File>()

    /** drive items by key, for a retry after a failed download */
    private val driveItems = HashMap<String, ItemEntity>()

    val selectedIndex: Int get() = project.clips.indexOfFirst { it.id == selectedId }

    fun commit(p: VProject) {
        if (p == project) return
        undoStack.addLast(project); if (undoStack.size > 80) undoStack.removeFirst()
        redoStack.clear()
        project = Timeline.normalize(p); dirty = true; flags()
    }
    /** start of a drag: one undo step for the whole gesture */
    fun beginGesture() { undoStack.addLast(project); if (undoStack.size > 80) undoStack.removeFirst(); redoStack.clear(); flags() }
    fun live(p: VProject) { project = p; dirty = true }
    /** internal updates (a clip finished downloading): no undo step */
    fun silent(f: (VProject) -> VProject) { project = f(project) }

    fun undo() { val p = undoStack.removeLastOrNull() ?: return; redoStack.addLast(project); project = p; dirty = true; flags() }
    fun redo() { val p = redoStack.removeLastOrNull() ?: return; undoStack.addLast(project); project = p; dirty = true; flags() }
    private fun flags() { canUndo = undoStack.isNotEmpty(); canRedo = redoStack.isNotEmpty() }

    /** every clip is on the phone (music that failed to load doesn't block: the export tries it once more, or goes without) */
    val allReady: Boolean get() = project.clips.isNotEmpty() && project.clips.all { it.path.isNotBlank() } &&
        project.music.let { m -> m == null || m.path.isNotBlank() || errors.containsKey(m.key) }

    /** a clip that failed and isn't coming (phone copy failed / drive download failed) */
    val failedClip: VClip? get() = project.clips.firstOrNull { it.path.isBlank() && errors.containsKey(it.key) }

    /** Tries failed drive downloads again. */
    fun retry(scope: CoroutineScope, ctx: Context) {
        errors.keys.toList().forEach { k -> driveItems[k]?.let { errors.remove(k); fetchDrive(scope, ctx, it) } }
    }

    /** Removes a clip that can't be loaded (even the last one; the editor then shows the empty state). */
    fun dropClip(id: String) {
        val list = project.clips.filter { it.id != id }
        commit(project.copy(clips = list))
        if (selectedId == id) selectedId = list.firstOrNull()?.id
    }

    // ------------------------------------------------------------------ preparing files

    /** Adds drive videos after the selected clip (or at the end) and fetches them. */
    fun addDrive(scope: CoroutineScope, ctx: Context, items: List<ItemEntity>) {
        val at = (selectedIndex.takeIf { it >= 0 }?.plus(1)) ?: project.clips.size
        val clips = items.filter { it.kind == "VIDEO" || it.mime.startsWith("video/") || items.size == 1 }.map { item ->
            val known = item.duration * 1000L
            VClip(Timeline.newId(), "m:${item.messageId}", item.name, sourceMs = known.coerceAtLeast(1000), width = item.width, height = item.height)
        }
        if (clips.isEmpty()) return
        val list = project.clips.toMutableList().apply { addAll(at.coerceIn(0, size), clips) }
        if (project.clips.isEmpty()) silent { it.copy(clips = list) } else commit(project.copy(clips = list))
        if (selectedId == null) selectedId = clips.first().id
        items.distinctBy { it.messageId }.forEach { fetchDrive(scope, ctx, it) }
    }

    private fun fetchDrive(scope: CoroutineScope, ctx: Context, item: ItemEntity) {
        val key = "m:${item.messageId}"
        driveItems[key] = item
        if (progress.containsKey(key)) return
        progress[key] = 0f; errors.remove(key)
        scope.launch {
            try {
                val repo = Graph.repo
                Graph.readyTd() ?: throw java.io.IOException("Telegram")
                val before = runCatching { repo.td().send(TdApi.GetFile(item.fileId)) }.getOrNull()
                val wasLocal = before?.local?.isDownloadingCompleted == true
                val f = repo.downloadLocal(item, priority = 24) { d, t -> if (t > 0) progress[key] = (d.toFloat() / t).coerceIn(0f, 1f) }
                if (!wasLocal) {
                    val fid = repo.refreshItem(item.messageId)?.fileId ?: item.fileId
                    synchronized(tempDrive) { tempDrive += item.messageId to fid }
                }
                repo.pinnedPaths += f.absolutePath
                ready(ctx, key, f)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                errors[key] = e.message ?: e.javaClass.simpleName
            } finally { progress.remove(key) }
        }
    }

    /** Copies phone videos (or a music file) into the staging folder; [asMusic] makes the first one the music track. */
    fun addPhone(scope: CoroutineScope, ctx: Context, uris: List<Uri>, asMusic: Boolean = false) {
        if (uris.isEmpty()) return
        val dir = VideoExportJobs.stagingDir(ctx)
        val at = (selectedIndex.takeIf { it >= 0 }?.plus(1)) ?: project.clips.size
        val entries = uris.map { u ->
            val name = displayName(ctx, u) ?: (if (asMusic) "music" else "video") + ".${if (asMusic) "m4a" else "mp4"}"
            val ext = name.substringAfterLast('.', if (asMusic) "m4a" else "mp4").take(5)
            val f = File(dir, "${System.nanoTime()}.$ext")
            Triple(u, name, f)
        }
        if (asMusic) {
            val (_, name, f) = entries.first()
            commit(project.copy(music = VMusic("f:${f.absolutePath}", name, sourceMs = 1000)))
        } else {
            val clips = entries.map { (_, name, f) -> VClip(Timeline.newId(), "f:${f.absolutePath}", name, sourceMs = 1000) }
            val list = project.clips.toMutableList().apply { addAll(at.coerceIn(0, size), clips) }
            commit(project.copy(clips = list))
            if (selectedId == null) selectedId = clips.first().id
        }
        for ((u, _, f) in (if (asMusic) entries.take(1) else entries)) {
            val key = "f:${f.absolutePath}"
            progress[key] = 0f
            synchronized(staged) { staged += f }
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val total = runCatching { ctx.contentResolver.openFileDescriptor(u, "r")?.use { it.statSize } }.getOrNull() ?: -1L
                        ctx.contentResolver.openInputStream(u)?.use { input ->
                            f.outputStream().use { out ->
                                val buf = ByteArray(1 shl 16); var done = 0L
                                while (true) {
                                    val n = input.read(buf); if (n < 0) break
                                    out.write(buf, 0, n); done += n
                                    if (total > 0) progress[key] = (done.toFloat() / total).coerceIn(0f, 1f)
                                }
                            }
                        } ?: throw java.io.IOException("read")
                    }
                    ready(ctx, key, f)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errors[key] = e.message ?: e.javaClass.simpleName
                } finally { progress.remove(key) }
            }
        }
    }

    /** Music from the drive (an audio or video file; video is used for its sound). */
    fun setDriveMusic(scope: CoroutineScope, ctx: Context, item: ItemEntity) {
        val key = "m:${item.messageId}"
        commit(project.copy(music = VMusic(key, item.name, sourceMs = (item.duration * 1000L).coerceAtLeast(1000))))
        // the same file may already be a clip
        project.clips.firstOrNull { it.key == key && it.path.isNotBlank() }?.let { c ->
            silent { p -> p.copy(music = p.music?.let { m -> fixMusic(m.copy(path = c.path), c.sourceMs) }) }
            return
        }
        fetchDrive(scope, ctx, item)
    }

    private suspend fun ready(ctx: Context, key: String, f: File) {
        val probe = withContext(Dispatchers.IO) { VideoOps.probe(ctx, Uri.fromFile(f)) }
        val dur = probe?.durationMs?.takeIf { it > 0 }
        withContext(Dispatchers.Main) {
            silent { p ->
                p.copy(
                    clips = p.clips.map { c ->
                        if (c.key != key) c else {
                            val d = dur ?: c.sourceMs
                            val wasFull = c.endMs >= c.sourceMs
                            val end = if (wasFull) d else c.endMs.coerceAtMost(d)
                            c.copy(path = f.absolutePath, sourceMs = d, width = probe?.width?.takeIf { it > 0 } ?: c.width,
                                height = probe?.height?.takeIf { it > 0 } ?: c.height,
                                startMs = c.startMs.coerceAtMost((end - Timeline.MIN_CLIP_MS).coerceAtLeast(0)), endMs = end)
                        }
                    },
                    music = p.music?.let { m -> if (m.key != key) m else fixMusic(m.copy(path = f.absolutePath), dur ?: m.sourceMs) },
                )
            }
            if (dur == null) errors[key] = "?"
        }
    }

    private fun fixMusic(m: VMusic, d: Long): VMusic {
        val wasFull = m.endMs >= m.sourceMs
        return Timeline.setMusicTrim(m.copy(sourceMs = d), m.startMs, if (wasFull) d else m.endMs)
    }

    private fun displayName(ctx: Context, u: Uri): String? = runCatching {
        ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    /** Called when the editor closes: drops what only the editor needed. */
    fun cleanup() {
        val repo = runCatching { Graph.repo }.getOrNull() ?: return
        project.clips.forEach { c -> if (c.path.isNotBlank()) repo.pinnedPaths -= c.path }
        project.music?.let { if (it.path.isNotBlank()) repo.pinnedPaths -= it.path }
        if (exported) return   // the export worker fetches/cleans the same files itself
        val temp = synchronized(tempDrive) { tempDrive.toList() }
        if (temp.isNotEmpty()) Graph.scope.launch {
            for ((msg, fid) in temp) if (fid != 0 && !repo.prefs.isPermanentDownload(msg, fid)) runCatching { repo.td().send(TdApi.DeleteFile(fid)) }
        }
        synchronized(staged) { staged.forEach { runCatching { it.delete() } } }
    }
}
