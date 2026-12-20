package com.ghostsensei.drive.ai.voice

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Call
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** Process-scoped installation. A killed process leaves only a resumable .part, never a ready model. */
object OfflineVoicePack {
    data class State(val ready: Boolean = false, val busy: Boolean = false, val bytes: Long = 0,
                     val stage: String = "Not installed", val error: String? = null, val needsRepair: Boolean = false, val detail: String = "", val stageBytes: Long = 0, val stageTotal: Long = 0, val checkedFiles: Int = 0)
    data class Choice(val sid: Int = -1, val language: String = "auto")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutable = MutableStateFlow(State())
    val state = mutable.asStateFlow()
    private val selected = MutableStateFlow(Choice())
    val choice = selected.asStateFlow()
    private var job: Job? = null
    @Volatile private var call: Call? = null
    @Volatile private var discard = false
    private var initialized = false
    // Bumped whenever the installed model's files change (install completion, removal). OfflineSpeech
    // ties its cached native model to this revision, so remove/reinstall invalidates the cache.
    private val rev = java.util.concurrent.atomic.AtomicLong(0)
    val revision: Long get() = rev.get()
    private val client = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS).followRedirects(true).build()
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("offline_reading_voice", Context.MODE_PRIVATE)
    fun root(c: Context) = File(c.filesDir, "reading_voices").apply { mkdirs() }
    fun model(c: Context) = File(root(c), VoiceCatalog.VERSION)
    private fun part(c: Context) = File(root(c), VoiceCatalog.VERSION + ".part")
    fun agreed(c: Context) = prefs(c).getString("license", "") == VoiceCatalog.LICENSE_VERSION
    fun agree(c: Context) { prefs(c).edit().putString("license", VoiceCatalog.LICENSE_VERSION).apply() }

    // Startup fast path: after a fully verified install, remember a per-file fingerprint (every
    // member's name + exact length + mtime) of the model folder, keyed to the model version. A later
    // cold start skips re-hashing 145 MB only when the fingerprint matches exactly; a change to ANY
    // member (even same total size / non-newest file) falls back to full SHA-256 verification.
    private val markerKey get() = "verified_fp_" + VoiceCatalog.VERSION
    private fun fingerprint(dir: File): String? {
        val files = VoiceFiles.entries.keys.map { File(dir, it) }
        if (!files.all { it.isFile }) return null
        return VoiceCatalog.fingerprint(files.map { Triple(it.name, it.length(), it.lastModified()) })
    }
    private fun markVerified(c: Context, dir: File) {
        fingerprint(dir)?.let { prefs(c).edit().putString(markerKey, it).apply() }
    }
    private fun markerMatches(c: Context, dir: File): Boolean {
        val saved = prefs(c).getString(markerKey, "").orEmpty()
        val current = fingerprint(dir) ?: return false
        return VoiceCatalog.markerCurrent(saved, current)
    }

    @Synchronized fun initialize(context: Context) {
        if (initialized) return
        initialized = true
        val app = context.applicationContext
        selected.value = Choice(prefs(app).getInt("speaker", -1).takeIf { it in 0..9 } ?: -1,
            prefs(app).getString("language", "auto").orEmpty().takeIf { it == "auto" || it in VoiceCatalog.languages } ?: "auto")
        mutable.value = State(busy = true, stage = "Checking installed voices")
        job = scope.launch {
            File(root(app), "installing").deleteRecursively()
            val ok = runCatching {
                agreed(app) && (markerMatches(app, model(app)) ||
                    VoicePackIO.verify(model(app)).also { if (it) markVerified(app, model(app)) })
            }.getOrDefault(false)
            mutable.value = State(ready = ok, bytes = part(app).length(), stage = if (ok) "Installed · offline" else "Not installed")
        }
    }
    /** Called only after the in-lock runtime file check detects missing/truncated model data.
     * Preserve the selected voice rather than silently switching to phone TTS. No file mutation.
     */
    fun markNeedsRepair(context: Context) {
        prefs(context).edit().remove(markerKey).apply()
        mutable.value = State(stage = "Needs repair", needsRepair = true,
            error = "Voice files are missing or incomplete. Download the pack again to repair, or choose phone TTS.")
    }

    fun select(context: Context, sid: Int) {
        require(sid == -1 || sid in 0..9)
        if (sid >= 0 && (!state.value.ready || !agreed(context))) return
        selected.value = selected.value.copy(sid = sid)
        prefs(context).edit().putInt("speaker", sid).apply()
    }
    fun language(context: Context, language: String) {
        require(language == "auto" || language in VoiceCatalog.languages)
        selected.value = selected.value.copy(language = language)
        prefs(context).edit().putString("language", language).apply()
    }
    @Synchronized fun install(context: Context) {
        if (job?.isActive == true || state.value.ready || !agreed(context)) return
        val app = context.applicationContext
        discard = false
        mutable.value = State(busy = true, bytes = part(app).length(), stage = "Starting download")
        job = scope.launch {
            val partial = part(app)
            val staging = File(root(app), "installing")
            val self = currentCoroutineContext()
            val checkpoint = { self.ensureActive(); Unit }
            var moved = false
            var completed = false
            var heartbeat = android.os.SystemClock.elapsedRealtime()
            var installationStarted = false
            val stallWatch = launch {
                while (isActive) {
                    delay(5_000)
                    if (installationStarted && android.os.SystemClock.elapsedRealtime() - heartbeat >= 30_000) {
                        mutable.value = mutable.value.copy(detail = "No file progress for 30 seconds. The phone may be busy. Pause then Resume retries installation without downloading again.")
                    }
                }
            }
            try {
                staging.deleteRecursively()
                check(VoiceCatalog.enoughSpace(StatFs(root(app).path).availableBytes, partial.length())) {
                    "Not enough storage. Free at least 310 MB for download and installation, then retry."
                }
                var last = 0L
                VoicePackIO.download(client, VoiceCatalog.URL, partial, VoiceCatalog.BYTES, checkpoint,
                    onCall = { call = it }, progress = { bytes ->
                        val now = System.currentTimeMillis()
                        if (now - last >= 150) { mutable.value = State(busy = true, bytes = bytes, stage = "Downloading"); last = now }
                    })
                checkpoint()
                installationStarted = true
                heartbeat = android.os.SystemClock.elapsedRealtime()
                mutable.value = State(busy = true, bytes = VoiceCatalog.BYTES, stage = "Verifying download", detail = "Download finished. Checking the complete archive before opening it.", stageTotal = VoiceCatalog.BYTES)
                if (VoiceCatalog.hash(partial, checkpoint) { done ->
                    heartbeat = android.os.SystemClock.elapsedRealtime()
                    if (heartbeat - last >= 150 || done == VoiceCatalog.BYTES) {
                        mutable.value = mutable.value.copy(stageBytes = done)
                        last = heartbeat
                    }
                } != VoiceCatalog.SHA256) {
                    partial.delete(); error("Download integrity check failed. Retry for a fresh copy.")
                }
                mutable.value = State(busy = true, bytes = VoiceCatalog.BYTES, stage = "Installing and checking voices")
                var progressAt = 0L
                VoicePackIO.extract(partial, staging, checkpoint = checkpoint, progress = { step, done, total, checked ->
                    val now = android.os.SystemClock.elapsedRealtime()
                    heartbeat = now
                    if (now - progressAt >= 150 || done == total) {
                        mutable.value = State(busy = true, bytes = VoiceCatalog.BYTES, stage = step,
                            detail = "Download complete. Preparing voices on this phone; no new download.",
                            stageBytes = done, stageTotal = total, checkedFiles = checked)
                        progressAt = now
                    }
                })
                checkpoint()
                // Keep the full model terms with the installation, not the archive's unrelated MIT code license.
                app.assets.open("legal/supertonic3-LICENSE.txt").use { input -> File(staging, "MODEL-LICENSE.txt").outputStream().use { input.copyTo(it) } }
                app.assets.open("legal/supertonic3-README.md").use { input -> File(staging, "MODEL-README.md").outputStream().use { input.copyTo(it) } }
                checkpoint()
                val final = model(app)
                // Replace files only inside the model cache's gate: any loaded native model is
                // released FIRST and no load/generation can interleave, so no ONNX session can
                // hold the old (possibly mmap-backed) files open while they disappear.
                mutable.value = State(busy = true, bytes = VoiceCatalog.BYTES, stage = "Finalizing installation", detail = "All 7 voice files checked. Waiting for voice engine cleanup and saving files.", checkedFiles = 7)
                voiceModelCache.evictAnd {
                    check(!final.exists() || final.deleteRecursively()) { "Cannot replace incomplete installation." }
                    check(staging.renameTo(final)) { "Cannot finish voice installation." }
                    rev.incrementAndGet()
                }
                moved = true
                checkpoint()
                partial.delete()
                markVerified(app, final)
                completed = true
                mutable.value = State(ready = true, stage = "Installed · offline")
            } catch (e: CancellationException) {
                mutable.value = State(bytes = if (discard) 0 else partial.length(), stage = if (discard) "Download cancelled" else "Paused · resume anytime")
            } catch (e: Exception) {
                mutable.value = if (!self.isActive) State(bytes = if (discard) 0 else partial.length(),
                    stage = if (discard) "Download cancelled" else "Paused · resume anytime")
                else State(bytes = partial.length(), stage = "Not installed",
                    error = (e.message?.take(150) ?: "Voice installation failed.") + if (partial.length() == VoiceCatalog.BYTES) " Completed download kept. Tap Resume to retry installation." else " Tap Resume to continue.")
            } catch (_: OutOfMemoryError) {
                mutable.value = State(bytes = partial.length(), stage = "Installation stopped", error = "Not enough memory while preparing voices. Download kept. Close other apps and tap Resume.")
            } finally {
                stallWatch.cancel()
                if (mutable.value.busy) mutable.value = State(bytes = partial.length(), stage = "Installation stopped", error = "Installation did not finish. Download kept; tap Resume to retry.")
                call = null; staging.deleteRecursively()
                // Rollback of a moved-but-incomplete install goes through the same model-cache
                // gate as remove(), on NonCancellable: even a cancelled/paused job finishes the
                // cleanup, and no load or generation can hold the (mmap-backed) files while
                // they are deleted.
                if (moved && !completed) withContext(NonCancellable) {
                    voiceModelCache.evictAnd { model(app).deleteRecursively() }
                }
                if (discard) partial.delete()
            }
        }
    }
    fun pause() { job?.cancel(); call?.cancel() }
    @Synchronized fun cancel(context: Context) {
        discard = true
        if (job?.isActive == true) { job?.cancel(); call?.cancel() }
        else { part(context).delete(); File(root(context), "installing").deleteRecursively(); mutable.value = State(stage = "Download cancelled") }
    }
    /** Safe while a native model is loaded: deletion goes through the model cache's gate, which
     *  releases the loaded model first and keeps any load/generation out until files are gone. */
    @Synchronized fun remove(context: Context) {
        // Cancel any active download/install first; previously remove() silently did nothing while a job
        // was active. The deletion coroutine then JOINS the cancelled job so its finally block (staging
        // cleanup, state writes) fully finishes before removal starts: no interleaved state or staging.
        val previous = job
        if (previous?.isActive == true) { discard = true; previous.cancel(); call?.cancel() }
        select(context, -1)
        prefs(context).edit().remove(markerKey).apply()
        mutable.value = State(busy = true, stage = "Removing voices")
        job = scope.launch {
            previous?.join()
            // Evict any loaded native model and delete files as one critical section against
            // speech: no generation/load can be in flight while the (possibly mmap-backed)
            // files disappear.
            voiceModelCache.evictAnd {
                val ok = model(context.applicationContext).deleteRecursively()
                part(context).delete(); File(root(context), "installing").deleteRecursively()
                rev.incrementAndGet()
                mutable.value = State(stage = "Not installed", error = if (ok) null else "Could not remove all voice files. Retry.")
            }
        }
    }
}
