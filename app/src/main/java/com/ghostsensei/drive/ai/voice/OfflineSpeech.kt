package com.ghostsensei.drive.ai.voice

import android.content.Context
import android.media.*
import android.os.Handler
import android.os.Looper
import com.ghostsensei.drive.ai.ui.VoiceOutput
import com.k2fsa.sherpa.onnx.*
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Another app took audio focus permanently; the in-flight playback reports an honest error. */
internal class PlaybackInterrupted : Exception()

/**
 * Narrow IO seam around AudioTrack so the EXACT production playback loop below runs in plain
 * JVM tests with a scripted fake (stall, perpetual focus pause, permanent loss, cancellation).
 * All policy lives in [pumpPlayback]; production passes the real track, tests pass a script.
 */
internal class PlaybackIo(
    val write: (samples: FloatArray, offset: Int, length: Int) -> Int, // nonblocking; <0 = error
    val head: () -> Long,          // frames rendered so far (unsigned)
    val now: () -> Long,           // monotonic ms
    val sleep: suspend (Long) -> Unit,
)

/**
 * The one nonblocking write+drain loop used by [OfflineSpeech.play]. WRITE_NON_BLOCKING can
 * never park inside native code while the track is focus-paused, so cancellation and focus
 * interruption are observed every iteration. Progress (bytes accepted or playhead advance)
 * must be monotonic: 2.5 s without progress while not focus-paused is an explicit visible
 * failure. The hard deadline (expected duration + 30 s) is checked BEFORE the pause branch,
 * so an endless transient focus loss fails honestly instead of hanging. Completion requires
 * the playhead to render EVERY frame; anything short of full render is a visible error.
 */
internal suspend fun pumpPlayback(
    samples: FloatArray, rate: Int, io: PlaybackIo,
    cancelled: () -> Boolean, focusPaused: () -> Boolean, focusInterrupted: () -> Boolean,
    onStarted: () -> Unit,
) {
    val total = samples.size
    var offset = 0
    var started = false
    var lastProgressAt = io.now()
    var lastHead = -1L
    val hardDeadline = io.now() + total * 1000L / rate + 30_000
    while (true) {
        currentCoroutineContext().ensureActive()
        if (cancelled()) throw CancellationException()
        if (focusInterrupted()) throw PlaybackInterrupted()
        val now = io.now()
        check(now <= hardDeadline) { "Audio output stalled on this device. Try again or use phone TTS." }
        if (focusPaused()) { lastProgressAt = now; io.sleep(100); continue }
        if (offset < total) {
            val n = io.write(samples, offset, minOf(4096, total - offset))
            check(n >= 0) { "Audio playback was interrupted." }
            if (n > 0) { offset += n; lastProgressAt = now }
        }
        val head = io.head()
        if (head > 0L && !started) {
            started = true
            // Actual output start: the playhead has rendered real frames.
            onStarted()
        }
        if (head >= total) break
        if (head != lastHead) { lastHead = head; lastProgressAt = now }
        check(now - lastProgressAt <= 2_500) { "Audio output stalled on this device. Try again or use phone TTS." }
        io.sleep(if (offset < total) 5 else 20)
    }
    if (!started) onStarted()
}

/** Text is passed only to local JNI. This class has no network path or user-audio export. */
class OfflineSpeech(context: Context) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val generation = AtomicLong()
    // Constructor attach / shutdown detach are exactly balanced: the constructor cannot be
    // cancelled, and tornDown makes shutdown idempotent. No coroutine can be lost between them.
    private val tornDown = AtomicBoolean(false)
    private var job: Job? = null
    @Volatile private var track: AudioTrack? = null
    val speaking get() = job?.isActive == true

    init { voiceModelCache.attach() }

    fun speak(text: String, language: String, sid: Int, onError: (String) -> Unit, done: () -> Unit, onStarted: () -> Unit = {}) {
        stop()
        val token = generation.get()
        val requested = android.os.SystemClock.elapsedRealtime()
        diagnostics.value = SpeechDiagnostics(null,0,0,0,0)
        job = scope.launch {
            try {
                // All model access is serialized by the cache. The gate re-checks pack state
                // inside the lock, so it cannot race a pack deletion; generation + playback hold
                // the lock (one native model at a time, as before); the model is loaded at most
                // once per pack revision instead of once per spoken reply.
                voiceModelCache.use({ OfflineVoicePack.revision }, gate = {
                    check(OfflineVoicePack.state.value.ready && OfflineVoicePack.agreed(app)) { "Install the offline voice pack first." }
                    require(sid in 0..9) { "Choose an available voice." }
                    require(language in VoiceCatalog.languages) { "This language is not included in the offline pack. Choose phone TTS or a supported language." }
                    val directory = OfflineVoicePack.model(app)
                    // Detect deletion/truncation without repeating a 145 MB hash for every short sentence.
                    if (!VoiceFiles.entries.all { (n, s) -> File(directory, n).isFile && File(directory, n).length() == s.bytes }) {
                        OfflineVoicePack.markNeedsRepair(app)
                        error("Voice files are incomplete. Download the pack again to repair, or choose phone TTS.")
                    }
                }, loader = {
                    val directory = OfflineVoicePack.model(app)
                    fun path(name: String) = File(directory, name).absolutePath
                    OfflineTts(config = OfflineTtsConfig(model = OfflineTtsModelConfig(
                        supertonic = OfflineTtsSupertonicModelConfig(
                            durationPredictor = path("duration_predictor.int8.onnx"),
                            textEncoder = path("text_encoder.int8.onnx"),
                            vectorEstimator = path("vector_estimator.int8.onnx"),
                            vocoder = path("vocoder.int8.onnx"), ttsJson = path("tts.json"),
                            unicodeIndexer = path("unicode_indexer.bin"), voiceStyle = path("voice.bin")),
                        numThreads = 2, debug = false, provider = "cpu")))
                }) { native ->
                    var totalGenerationMs = 0L
                    var totalAudioMs = 0L
                    var chunksPlayed = 0
                    var firstAudioMs: Long? = null
                    var previousEnd = 0L
                    var gaps = 0
                    orderedAudioPipeline(speechChunks(text), generate = { chunk ->
                        ensureActive()
                        val started = android.os.SystemClock.elapsedRealtime()
                        val callback = NativeSpeechCallback { generation.get() == token && isActive }
                        val audio = native.generateWithConfigAndCallback(chunk,
                            GenerationConfig(sid = sid, numSteps = 5, extra = mapOf("lang" to language)), callback)
                        ensureActive()
                        check(audio.sampleRate in 8000..96000 && audio.samples.isNotEmpty()) { "This text could not be read by the selected voice." }
                        totalGenerationMs += android.os.SystemClock.elapsedRealtime() - started
                        totalAudioMs += audio.samples.size * 1000L / audio.sampleRate
                        audio
                    }, play = { audio ->
                        val began = android.os.SystemClock.elapsedRealtime()
                        if (previousEnd != 0L && began - previousEnd > 100) gaps++
                        play(audio.samples, audio.sampleRate, token) {
                            if (firstAudioMs == null) {
                                firstAudioMs = android.os.SystemClock.elapsedRealtime() - requested
                                onStarted()
                            }
                        }
                        previousEnd = android.os.SystemClock.elapsedRealtime()
                        chunksPlayed++
                        diagnostics.value = SpeechDiagnostics(firstAudioMs, totalGenerationMs, totalAudioMs, chunksPlayed, gaps)
                    })
                }
                if (generation.get() == token) main.post { if (generation.get() == token) done() }
            } catch (_: CancellationException) {
                // A stop, voice switch or closing Ghost AI must not restart listening or show an error.
            } catch (_: PlaybackInterrupted) {
                if (generation.get() == token) main.post { if (generation.get() == token) onError("Audio was interrupted by another app. Tap again to replay.") }
            } catch (_: OutOfMemoryError) {
                if (generation.get() == token) main.post { if (generation.get() == token) onError("Not enough free memory for this voice. Close other apps or choose phone TTS.") }
            } catch (_: LinkageError) {
                if (generation.get() == token) main.post { if (generation.get() == token) onError("The offline voice runtime cannot start on this device. Choose phone TTS.") }
            } catch (e: Exception) {
                if (generation.get() == token) main.post { if (generation.get() == token) onError(e.message?.take(180) ?: "Offline speech failed. Try phone TTS.") }
            }
        }
    }

    private suspend fun play(samples: FloatArray, rate: Int, token: Long, onStarted: () -> Unit) {
        val manager = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        // Honest preconditions instead of silent playback. Volume is only READ, never changed.
        check(manager.getStreamVolume(AudioManager.STREAM_MUSIC) > 0) {
            "Media volume is zero. Turn up the volume and tap again."
        }
        check(hasAudibleSamples(samples)) {
            "The generated audio was silent. Try another voice, another language, or phone TTS."
        }
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        // Focus policy: a transient loss (notification, navigation prompt, duck) PAUSES playback
        // and gain resumes it; only a permanent loss interrupts, and that surfaces as a visible
        // error through PlaybackInterrupted instead of silently killing the job.
        val focusInterrupted = AtomicBoolean(false)
        val focusPaused = AtomicBoolean(false)
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener({ change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> focusInterrupted.set(true)
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                        focusPaused.set(true); runCatching { track?.pause() }
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        focusPaused.set(false)
                        runCatching { if (track?.playState == AudioTrack.PLAYSTATE_PAUSED) track?.play() }
                    }
                }
            }, main).build()
        check(manager.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { "Audio is busy. Try again after the other audio stops." }
        var local: AudioTrack? = null
        try {
            currentCoroutineContext().ensureActive()
            val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            check(min > 0) { "This phone cannot play the generated audio format." }
            val player = AudioTrack.Builder().setAudioAttributes(attributes)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build())
                .setBufferSizeInBytes(maxOf(min, rate / 5 * 4)).setTransferMode(AudioTrack.MODE_STREAM).build()
            local = player; track = player
            check(player.state == AudioTrack.STATE_INITIALIZED) { "Audio output could not start." }
            player.play()
            // The exact loop lives in pumpPlayback (top of file) so host tests drive the
            // production policy with a scripted sink; this is only the AudioTrack wiring.
            pumpPlayback(samples, rate,
                PlaybackIo(
                    write = { buf, off, len -> player.write(buf, off, len, AudioTrack.WRITE_NON_BLOCKING) },
                    head = { player.playbackHeadPosition.toLong() and 0xFFFFFFFFL },
                    now = { android.os.SystemClock.elapsedRealtime() },
                    sleep = { ms -> delay(ms) },
                ),
                cancelled = { generation.get() != token },
                focusPaused = { focusPaused.get() },
                focusInterrupted = { focusInterrupted.get() },
            ) { if (generation.get() == token) main.post { if (generation.get() == token) onStarted() } }
        } finally {
            if (track === local) track = null
            runCatching { local?.stop() }; runCatching { local?.release() }
            manager.abandonAudioFocusRequest(focus)
        }
    }

    fun stop() { generation.incrementAndGet(); job?.cancel(); runCatching { track?.pause() }; runCatching { track?.flush() } }
    fun shutdown() {
        if (!tornDown.compareAndSet(false, true)) return
        stop(); scope.cancel()
        // Nonblocking: eviction (when this was the last consumer) runs on voiceModelCleanup under
        // the cache's own lock, never on this caller — screen disposal on the main thread returns
        // immediately, and an in-flight generation finishes before the release it was blocking.
        voiceModelCache.detach(voiceModelCleanup)
    }

    data class SpeechDiagnostics(val firstAudioMs: Long?, val generationMs: Long, val audioMs: Long, val playedChunks: Int, val betweenChunkWaits: Int) {
        val realTimeFactor: Double? get() = if (audioMs > 0) generationMs.toDouble() / audioMs else null
    }
    companion object {
        internal val diagnostics = kotlinx.coroutines.flow.MutableStateFlow(SpeechDiagnostics(null, 0, 0, 0, 0))
        /** True when the buffer carries real signal (pure, tested). */
        internal fun hasAudibleSamples(samples: FloatArray): Boolean {
            for (s in samples) if (s > 1e-4f || s < -1e-4f) return true
            return false
        }
    }
}
