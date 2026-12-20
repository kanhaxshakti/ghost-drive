package com.ghostsensei.drive.player.adjust

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import java.util.concurrent.atomic.AtomicReference

/**
 * Drives ExoPlayer.setVideoEffects for Smart Adjust. The effect chain is installed once per player
 * ([Presentation] 1080p cap when the source is bigger + [GradePrepEffect] + [SmartAdjustGlEffect]); every later change is a uniform
 * swap through [live] — no effect rebuild, no re-prepare. Any failure turns the feature off for good on this phone
 * (remembered) and playback carries on.
 */
@UnstableApi
class SmartAdjustEngine(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(SmartAdjustStore.PREFS, Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val live = AtomicReference(GpuUniforms.NEUTRAL)
    private val effect = SmartAdjustGlEffect(live)
    /** v2.9.11 AI Enhance: frame samples from the GPU (see [GradePrepEffect]). */
    val tap = FrameTap()
    private val pausedCapture = PausedFrameCapture()
    private val prep = GradePrepEffect(live, tap, pausedCapture)
    private var lastParams = AdjustParams.NEUTRAL
    private var lastCompare = false
    private var grade = GradeLook.IDENTITY
    private var gradeTauMs = AutoGrade.TAU_CUT_MS
    private var gradeLimited = false
    /** Render path for the auto-grade (set once by the controller from the phone's specs). */
    var quality: GradeQuality = GradeQuality.FULL
    private var player: ExoPlayer? = null
    private var cap: Pair<Int, Int>? = null
    private var redrawPending = false
    private var redrawTries = 0
    private val pausedRedraw = PausedRedraw()
    private var preview: PausedAdjustPreview? = null
    private var pausedFrame: PausedFrame? = null
    private var previewEpoch = 0L
    private var capturePending = false
    private var previewFailed = false
    private var ownSeekTarget: Long? = null
    private val previewListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) invalidatePreview()
        }
        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            val own = ownSeekTarget
            ownSeekTarget = null
            if (reason == Player.DISCONTINUITY_REASON_SEEK && own != null && kotlin.math.abs(new.positionMs - own) <= 1L) return
            invalidatePreview()
        }
        override fun onMediaItemTransition(item: androidx.media3.common.MediaItem?, reason: Int) { invalidatePreview() }
    }

    private fun invalidatePreview() {
        previewEpoch++; pausedCapture.invalidate(); capturePending = false
        redrawPending = false; redrawTries = 0
        pausedFrame = null; previewFailed = false; ownSeekTarget = null
        preview?.hideFrame(); pausedRedraw.reset()
    }

    internal fun createPreview(context: Context): PausedAdjustPreview {
        return PausedAdjustPreview(context, live, onDrawn = { frame ->
            if (pausedFrame === frame && player?.isPlaying == false) {
                preview?.alpha = 1f
                preview?.invalidate()
            }
        }, onFailure = {
            previewFailed = true; pausedFrame = null; capturePending = false; pausedCapture.invalidate()
            redrawIfPaused()
        }).also { preview = it; pausedFrame?.let(it::showFrame) }
    }

    internal fun releasePreview(view: PausedAdjustPreview) {
        if (preview === view) { preview = null; invalidatePreview() }
        view.dispose()
    }

    /** Screenshots must use the visible paused preview, not the old backing decoder surface. */
    fun displayedTexture(backing: TextureView?): TextureView? = preview?.takeIf { it.alpha > 0f } ?: backing

    private fun tryPreview(p: ExoPlayer): Boolean {
        val view = preview ?: return false
        if (previewFailed) return false
        val format = p.videoFormat ?: return false
        if (format.rotationDegrees != 0 || format.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 ||
            format.colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG) return false
        pausedFrame?.let {
            view.requestRender()
            view.postInvalidateOnAnimation()
            return true
        }
        if (!capturePending) {
            capturePending = true
            val epoch = previewEpoch
            pausedCapture.request { frame -> main.post {
                if (previewEpoch == epoch && player === p && !p.isPlaying && preview === view) {
                    capturePending = false; pausedFrame = frame; view.showFrame(frame)
                }
            } }
        }
        return false
    }

    /** Effects are on the current player. */
    var installed: Boolean = false
        private set

    val supported: Boolean get() = deviceOk && prefs.getInt(KEY_GL_FAILED_BUILD, -1) != failedMark()

    var deviceOk: Boolean = true

    var onUnsupported: ((String) -> Unit)? = null

    fun isPlaying(): Boolean = player?.isPlaying == true

    fun bind(p: ExoPlayer) {
        if (player !== p) {
            player?.removeListener(previewListener); invalidatePreview()
            player = p; p.addListener(previewListener); installed = false; cap = null
        }
    }

    /** Pushes uniforms; a retained paused picture redraws immediately on every slider drag tick (`onProgressChanged`). */
    fun push(params: AdjustParams, compare: Boolean) {
        lastParams = params; lastCompare = compare
        live.set(GpuUniforms.of(params, compare, grade, gradeTauMs, quality, gradeLimited))
        if (pausedFrame != null && player?.isPlaying == false) {
            preview?.requestRender()
            preview?.postInvalidateOnAnimation()
        }
        if (installed) redrawIfPaused()
    }

    fun pushGrade(look: GradeLook, tauMs: Long, limited: Boolean = false) {
        val changed = look != grade
        grade = look; gradeTauMs = tauMs; gradeLimited = limited
        live.set(GpuUniforms.of(lastParams, lastCompare, grade, gradeTauMs, quality, gradeLimited))
        if (installed && changed) redrawIfPaused()
    }

    /** Paused: render the current frame again (e.g. so the GPU can hand AI Enhance a sample). */
    fun requestRedraw() { if (installed) redrawIfPaused() }

    private fun effectList(): List<Effect> = buildList {
        cap?.let { (w, h) -> add(Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT)) }
        add(prep)
        add(effect)
    }

    private fun trySet(p: ExoPlayer): Boolean = try {
        p.setVideoEffects(effectList()); true
    } catch (t: Throwable) {
        markFailed(); false
    }

    /** Before setMediaItem/prepare: costs nothing extra, no picture blink. */
    fun installBeforePrepare(videoW: Int, videoH: Int): Boolean {
        val p = player ?: return false
        if (!supported) return false
        cap = VideoCap.capSize(videoW, videoH)
        if (installed) return trySet(p).also { installed = it }
        installed = trySet(p)
        return installed
    }

    /** While playing: set effects, then re-enable the video renderer so they take effect now. */
    fun installLive(videoW: Int, videoH: Int): Boolean {
        val p = player ?: return false
        if (!supported) return false
        if (installed) return true
        cap = VideoCap.capSize(videoW, videoH)
        if (!trySet(p)) return false
        installed = true
        try {
            val before = p.trackSelectionParameters
            if (!before.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO)) {
                p.trackSelectionParameters = before.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
                main.postDelayed({
                    runCatching {
                        if (player === p) p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false).build()
                    }
                }, 60)
            }
        } catch (_: Throwable) { /* effects still apply from the next renderer enable */ }
        return true
    }

    /** Real video size known (onVideoSizeChanged): adjust the 1080p cap if it changed. */
    fun onVideoSize(w: Int, h: Int) {
        val p = player ?: return
        val newCap = VideoCap.capSize(w, h)
        if (installed && newCap != cap) { cap = newCap; trySet(p).also { if (!it) installed = false } }
        else if (!installed) cap = newCap
    }

    private fun redrawIfPaused() {
        val p = player ?: return
        if (p.isPlaying) { pausedRedraw.reset(); return }
        if (tryPreview(p)) return
        if (redrawPending) return
        redrawPending = true
        redrawTries = 0
        val epoch = previewEpoch
        main.postDelayed({ runRedraw(p, epoch) }, PausedRedraw.DEBOUNCE_MS)
    }

    private fun runRedraw(p: ExoPlayer, epoch: Long) {
        if (previewEpoch != epoch) return
        redrawPending = false
        if (player !== p) return
        runCatching {
            if (p.isPlaying) { pausedRedraw.reset(); return@runCatching }
            if (tryPreview(p)) return@runCatching
            if (p.playbackState != androidx.media3.common.Player.STATE_READY) {
                if (redrawTries++ < PausedRedraw.MAX_RETRIES) {
                    redrawPending = true
                    main.postDelayed({ runRedraw(p, epoch) }, PausedRedraw.DEBOUNCE_MS)
                }
                return@runCatching
            }
            val target = pausedRedraw.nextTarget(false, true, installed, p.currentPosition, p.duration) ?: return@runCatching
            val before = p.seekParameters
            if (before != SeekParameters.EXACT) p.setSeekParameters(SeekParameters.EXACT)
            ownSeekTarget = target
            p.seekTo(target)
            if (before != SeekParameters.EXACT) p.setSeekParameters(before)
        }
    }

    fun consumesError(error: PlaybackException): Boolean {
        val p = player ?: return false
        if (!installed || !isEffectsError(error)) return false
        markFailed()
        invalidatePreview()
        installed = false
        live.set(GpuUniforms.NEUTRAL)
        grade = GradeLook.IDENTITY; tap.wantEveryMs = 0L; tap.requestOnce.set(false)
        runCatching {
            val pos = p.currentPosition
            p.setVideoEffects(emptyList())
            p.prepare()
            p.seekTo(pos)
        }
        return true
    }

    private fun markFailed() {
        prefs.edit().putInt(KEY_GL_FAILED_BUILD, failedMark()).apply()
        installed = false
    }

    /** Bitmap of what the TextureView shows, scaled. Main thread only. */
    fun grab(textureView: TextureView?, w: Int, h: Int): Bitmap? =
        runCatching { displayedTexture(textureView)?.takeIf { it.isAvailable }?.getBitmap(w.coerceAtLeast(8), h.coerceAtLeast(8)) }.getOrNull()

    companion object {
        private const val KEY_GL_FAILED_BUILD = "gl_failed_build"
        const val APP_VERSION_MARK = 3

        internal fun failedMarkFor(versionCode: Int, shaderMark: Int): Int = versionCode * 100 + shaderMark
        private fun failedMark(): Int = failedMarkFor(com.ghostsensei.drive.BuildConfig.VERSION_CODE, APP_VERSION_MARK)

        fun isEffectsError(e: Throwable?): Boolean {
            if (e is PlaybackException && (e.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED ||
                    e.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED)) return true
            var c: Throwable? = e; var depth = 0
            while (c != null && depth < 8) { if (c is VideoFrameProcessingException) return true; c = c.cause; depth++ }
            return false
        }
    }
}
