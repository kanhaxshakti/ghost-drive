package com.ghostsensei.drive.edit.video

import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.TextOverlay
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Media3 effects of the v2.6 video editor. Every time-based effect below finds its clip's start from the first
 * real frame it sees, so it works whether Media3 hands it clip-local or composition-wide timestamps.
 */
internal class ClipClock {
    private var startUs = Long.MIN_VALUE
    /** clip-local output time (µs) of a frame at [presentationTimeUs] */
    fun local(presentationTimeUs: Long): Long {
        if (presentationTimeUs <= 0L && startUs == Long.MIN_VALUE) return 0L
        if (startUs == Long.MIN_VALUE && presentationTimeUs > 0L) startUs = presentationTimeUs
        if (startUs == Long.MIN_VALUE) return 0L
        return (presentationTimeUs - startUs).coerceAtLeast(0L)
    }
    fun markZero() { if (startUs == Long.MIN_VALUE) startUs = 0L }
}

/** Color filters: a 3×3 RGB mix (row-major, out = M·in) plus a contrast (-1..1, Media3's Contrast meaning). */
object FilterSpecs {
    data class Spec(val m: FloatArray, val contrast: Float)

    private val ID = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    private fun sat(s: Float): FloatArray {
        val lr = 0.2126f; val lg = 0.7152f; val lb = 0.0722f
        return floatArrayOf(
            (1 - s) * lr + s, (1 - s) * lg, (1 - s) * lb,
            (1 - s) * lr, (1 - s) * lg + s, (1 - s) * lb,
            (1 - s) * lr, (1 - s) * lg, (1 - s) * lb + s,
        )
    }
    private fun diag(r: Float, g: Float, b: Float) = floatArrayOf(r, 0f, 0f, 0f, g, 0f, 0f, 0f, b)
    private fun mul(a: FloatArray, b: FloatArray): FloatArray {
        val o = FloatArray(9)
        for (r in 0..2) for (c in 0..2) o[r * 3 + c] = (0..2).sumOf { (a[r * 3 + it] * b[it * 3 + c]).toDouble() }.toFloat()
        return o
    }
    private fun mix(a: FloatArray, b: FloatArray, t: Float) = FloatArray(9) { a[it] * (1 - t) + b[it] * t }
    private val SEPIA = floatArrayOf(0.393f, 0.769f, 0.189f, 0.349f, 0.686f, 0.168f, 0.272f, 0.534f, 0.131f)

    fun of(f: VFilter): Spec = when (f) {
        VFilter.NONE -> Spec(ID, 0f)
        VFilter.VIVID -> Spec(sat(1.45f), 0.08f)
        VFilter.WARM -> Spec(mul(diag(1.08f, 1.0f, 0.86f), sat(1.1f)), 0f)
        VFilter.COOL -> Spec(mul(diag(0.9f, 1.0f, 1.12f), sat(1.05f)), 0f)
        VFilter.MONO -> Spec(sat(0f), 0f)
        VFilter.SEPIA -> Spec(SEPIA, 0f)
        VFilter.VINTAGE -> Spec(mul(diag(1.0f, 0.95f, 0.85f), mix(ID, SEPIA, 0.45f)), -0.08f)
        VFilter.FADED -> Spec(sat(0.6f), -0.18f)
        VFilter.DRAMA -> Spec(sat(1.15f), 0.25f)
        VFilter.NOIR -> Spec(sat(0f), 0.35f)
        VFilter.CINEMATIC -> Spec(mul(floatArrayOf(1.12f, 0f, -0.1f, -0.02f, 1.02f, 0.02f, -0.08f, 0.06f, 1.1f), sat(0.92f)), 0.14f)
        VFilter.ANIME_POP -> Spec(sat(1.9f), 0.2f)
        VFilter.VINTAGE_WARM -> Spec(mul(diag(1.08f, 1.0f, 0.86f), mix(ID, SEPIA, 0.35f)), -0.06f)
        VFilter.BW_HIGH -> Spec(sat(0f), 0.5f)
        VFilter.BW_SOFT -> Spec(sat(0f), -0.15f)
        VFilter.FADE_COOL -> Spec(mul(diag(0.94f, 1.0f, 1.1f), sat(0.7f)), -0.16f)
        VFilter.ICE -> Spec(mul(diag(0.9f, 1.0f, 1.15f), sat(0.8f)), 0.05f)
        VFilter.SUNSET -> Spec(mul(diag(1.14f, 0.98f, 0.86f), sat(1.15f)), 0.06f)
    }

    /** The same filter as an android.graphics.ColorMatrix array (4×5, 0..255 offsets) for the live preview. */
    fun androidMatrix(f: VFilter): FloatArray {
        val s = of(f)
        val k = (1 + s.contrast) / (1 - s.contrast)     // contrast: (x - .5)·k + .5
        val off = 127.5f * (1 - k)
        val m = s.m
        return floatArrayOf(
            m[0] * k, m[1] * k, m[2] * k, 0f, off,
            m[3] * k, m[4] * k, m[5] * k, 0f, off,
            m[6] * k, m[7] * k, m[8] * k, 0f, off,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    /** Media3 RgbMatrix layout: 4×4 column-major. */
    fun media3Matrix(m: FloatArray, scale: Float = 1f): FloatArray {
        val o = FloatArray(16)
        for (r in 0..2) for (c in 0..2) o[c * 4 + r] = m[r * 3 + c] * scale
        o[15] = 1f
        return o
    }
}

/** A filter's color mix (contrast is added separately with Media3's Contrast). */
@OptIn(UnstableApi::class)
internal class FilterMatrix(private val f: VFilter) : RgbMatrix {
    private val mat = FilterSpecs.media3Matrix(FilterSpecs.of(f).m)
    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray = mat
    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = f == VFilter.NONE
}

/** Fade from / to black at the clip's start and end (the "fade" transition, and part of "zoom"). */
@OptIn(UnstableApi::class)
internal class FadeMatrix(private val clipMs: Long, private val inMs: Long, private val outMs: Long) : RgbMatrix {
    private val clock = ClipClock()
    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
        val f = Timeline.fadeFactor(clock.local(presentationTimeUs) / 1000, clipMs, inMs, outMs)
        return FilterSpecs.media3Matrix(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), f)
    }
    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = inMs <= 0 && outMs <= 0
}

/** Edge motion of a clip: slide (4 directions), zoom in/out, spin — entering with [inType], leaving with [outType]. */
@OptIn(UnstableApi::class)
internal class MotionTransition(
    private val inType: VTransition, private val outType: VTransition, private val clipMs: Long, private val inMs: Long, private val outMs: Long,
) : MatrixTransformation {
    /** v2.6 shape: zoom = ZOOM both ways, else SLIDE both ways. */
    constructor(zoom: Boolean, clipMs: Long, inMs: Long, outMs: Long) :
        this(if (zoom) VTransition.ZOOM else VTransition.SLIDE, if (zoom) VTransition.ZOOM else VTransition.SLIDE, clipMs, inMs, outMs)

    private val clock = ClipClock()
    override fun getMatrix(presentationTimeUs: Long): Matrix {
        val local = clock.local(presentationTimeUs) / 1000
        val m = Matrix()
        val pin = if (inMs > 0 && local < inMs) 1f - local.toFloat() / inMs else 0f                  // 1 → 0 while entering
        val pout = if (outMs > 0 && local > clipMs - outMs) 1f - (clipMs - local).coerceAtLeast(0).toFloat() / outMs else 0f   // 0 → 1 while leaving
        val mo = VideoAnimMath.motion(inType, outType, pin, pout)
        m.postScale(mo[2], mo[2])
        if (mo[3] != 0f) m.postRotate(mo[3])
        m.postTranslate(mo[0], mo[1])     // NDC: 2 = one full width
        return m
    }
    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = inMs <= 0 && outMs <= 0
}

/** A text shown during [window] (clip-local, ms) of one clip. */
@OptIn(UnstableApi::class)
internal class TimedText(
    private val t: VText, private val window: LongRange, private val outShortSide: Int,
) : TextOverlay() {
    private val clock = ClipClock()
    private val span: SpannableString = run {
        val s = SpannableString(" ${t.text} ")
        val px = (outShortSide * t.size).toInt().coerceIn(12, 400)
        val all = Spanned.SPAN_INCLUSIVE_EXCLUSIVE
        s.setSpan(AbsoluteSizeSpan(px), 0, s.length, all)
        s.setSpan(ForegroundColorSpan(t.color.toInt()), 0, s.length, all)
        if (t.bold) s.setSpan(StyleSpan(Typeface.BOLD), 0, s.length, all)
        if (t.background && !t.sticker) s.setSpan(BackgroundColorSpan(Color.argb(140, 0, 0, 0)), 0, s.length, all)
        s
    }
    private val y = when (runCatching { TextPos.valueOf(t.pos) }.getOrDefault(TextPos.BOTTOM)) { TextPos.TOP -> 0.78f; TextPos.CENTER -> 0f; TextPos.BOTTOM -> -0.78f }
    private val x = t.x.coerceIn(-0.85f, 0.85f)
    private val anim = runCatching { TextAnim.valueOf(t.anim) }.getOrDefault(TextAnim.NONE)
    private val shown = OverlaySettings.Builder().setBackgroundFrameAnchor(x, y).build()
    private val hidden = OverlaySettings.Builder().setBackgroundFrameAnchor(x, y).setAlphaScale(0f).build()
    private val typedCache = HashMap<Int, SpannableString>()

    override fun getText(presentationTimeUs: Long): SpannableString {
        if (anim != TextAnim.TYPEWRITER) return span
        val ms = clock.local(presentationTimeUs) / 1000
        val f = VideoAnimMath.text(anim, ms - window.first, window.last - window.first)
        val n = VideoAnimMath.typed(t.text, f.chars)
        if (n >= t.text.length) return span
        // keep the full width (invisible tail) so the line does not jump while typing
        return typedCache.getOrPut(n) {
            SpannableString(span).apply {
                val start = 1 + n; val end = span.length - 1
                if (start < end) setSpan(ForegroundColorSpan(Color.TRANSPARENT), start, end, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
                if (start < end && t.background) setSpan(BackgroundColorSpan(Color.TRANSPARENT), start, end, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
            }
        }
    }
    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val ms = clock.local(presentationTimeUs) / 1000
        if (ms < window.first || ms > window.last) return hidden
        if (anim == TextAnim.NONE) return shown
        val f = VideoAnimMath.text(anim, ms - window.first, window.last - window.first)
        if (f.alpha >= 0.999f && f.dy == 0f && f.scale == 1f) return shown
        return OverlaySettings.Builder().setBackgroundFrameAnchor(x, y + f.dy).setAlphaScale(f.alpha.coerceIn(0f, 1f)).setScale(f.scale, f.scale).build()
    }
}

/** Constant speed for SpeedChangeEffect / SpeedChangingAudioProcessor. */
@OptIn(UnstableApi::class)
internal class ConstantSpeed(private val speed: Float) : SpeedProvider {
    override fun getSpeed(timeUs: Long): Float = speed
    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
}

/**
 * Volume (0..2) with optional fade in/out over a known output length, on 16-bit or float PCM. Other encodings pass
 * through untouched. The position survives flushes so a looping music track fades out at the video's real end.
 */
@OptIn(UnstableApi::class)
internal class GainProcessor(
    private val volume: Float, private val fadeInMs: Long = 0, private val fadeOutMs: Long = 0, private val totalMs: Long = 0,
) : BaseAudioProcessor() {
    private var frames = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val ok = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT || inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (!ok) return AudioProcessor.AudioFormat.NOT_SET
        if (volume == 1f && fadeInMs <= 0 && fadeOutMs <= 0) return AudioProcessor.AudioFormat.NOT_SET
        return inputAudioFormat
    }

    private fun gainAt(frame: Long): Float {
        val rate = inputAudioFormat.sampleRate.coerceAtLeast(1)
        val ms = frame * 1000 / rate
        var g = volume
        if (fadeInMs > 0 && ms < fadeInMs) g *= ms.toFloat() / fadeInMs
        if (fadeOutMs > 0 && totalMs > 0 && ms > totalMs - fadeOutMs) g *= ((totalMs - ms).coerceAtLeast(0)).toFloat() / fadeOutMs
        return g
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val ch = inputAudioFormat.channelCount.coerceAtLeast(1)
        val out = replaceOutputBuffer(remaining).order(ByteOrder.nativeOrder())
        inputBuffer.order(ByteOrder.nativeOrder())
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) {
            val bpf = 2 * ch
            while (inputBuffer.remaining() >= bpf) {
                val g = gainAt(frames)
                repeat(ch) {
                    val v = (inputBuffer.short * g).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    out.putShort(v.toShort())
                }
                frames++
            }
        } else {
            val bpf = 4 * ch
            while (inputBuffer.remaining() >= bpf) {
                val g = gainAt(frames)
                repeat(ch) { out.putFloat((inputBuffer.float * g).coerceIn(-1f, 1f)) }
                frames++
            }
        }
        while (inputBuffer.hasRemaining()) out.put(inputBuffer.get())   // a partial frame: pass it on
        out.flip()
    }

    override fun onReset() { frames = 0 }
}
