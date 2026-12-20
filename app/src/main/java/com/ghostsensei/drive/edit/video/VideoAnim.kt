package com.ghostsensei.drive.edit.video

import kotlin.math.max
import kotlin.math.min

/** v2.7 text animations on video. */
enum class TextAnim { NONE, FADE, SLIDE, TYPEWRITER, POP }

/** Pure timing curves for v2.7 video text animations and edge transitions (unit-tested in EditMaterialVideoTest). */
object VideoAnimMath {
    const val TEXT_IN_MS = 450L
    const val TEXT_OUT_MS = 300L

    data class TextFrame(val alpha: Float, val dy: Float, val scale: Float, val chars: Float)

    fun easeOut(t: Float): Float { val x = t.coerceIn(0f, 1f); return 1f - (1f - x) * (1f - x) * (1f - x) }

    /** Overshoot ease (pop): 0 → ~1.1 → 1. */
    fun backOut(t: Float): Float {
        val x = t.coerceIn(0f, 1f) - 1f; val s = 1.70158f
        return 1f + x * x * ((s + 1f) * x + s)
    }

    /** Animation state [ms] into a text window of [len] ms. dy is in NDC (+ = up), chars is the visible fraction. */
    fun text(anim: TextAnim, ms: Long, len: Long): TextFrame {
        if (len <= 0 || ms < 0 || ms > len) return TextFrame(0f, 0f, 1f, 0f)
        val inMs = min(TEXT_IN_MS, len / 2).coerceAtLeast(1); val outMs = min(TEXT_OUT_MS, len / 3).coerceAtLeast(1)
        val pin = (ms.toFloat() / inMs).coerceIn(0f, 1f)
        val pout = ((len - ms).toFloat() / outMs).coerceIn(0f, 1f)
        return when (anim) {
            TextAnim.NONE -> TextFrame(1f, 0f, 1f, 1f)
            TextAnim.FADE -> TextFrame(min(easeOut(pin), pout), 0f, 1f, 1f)
            TextAnim.SLIDE -> TextFrame(min(pin * 1.5f, 1f).coerceAtMost(pout), -0.12f * (1f - easeOut(pin)), 1f, 1f)
            TextAnim.POP -> TextFrame(min(1f, pin * 3f).coerceAtMost(pout), 0f, max(0.05f, backOut(pin)), 1f)
            TextAnim.TYPEWRITER -> {
                val typeMs = min(len * 2 / 3, 60L * 40).coerceAtLeast(1)
                TextFrame(pout, 0f, 1f, (ms.toFloat() / typeMs).coerceIn(0f, 1f))
            }
        }
    }

    /** Number of characters shown for a typewriter fraction. */
    fun typed(text: String, frac: Float): Int = (text.length * frac.coerceIn(0f, 1f)).toInt().coerceIn(0, text.length)

    /** Edge motion: [pin] 1→0 while entering, [pout] 0→1 while leaving. Returns tx, ty (NDC), scale, rotation°. */
    fun motion(inType: VTransition, outType: VTransition, pin: Float, pout: Float): FloatArray {
        var tx = 0f; var ty = 0f; var s = 1f; var rot = 0f
        fun apply(t: VTransition, p: Float, entering: Boolean) {
            if (p <= 0f) return
            val sign = if (entering) 1f else -1f
            when (t) {
                VTransition.SLIDE -> tx += 2f * p * sign            // in from the right, out to the left
                VTransition.SLIDE_RIGHT -> tx -= 2f * p * sign       // in from the left, out to the right
                VTransition.SLIDE_UP -> ty -= 2f * p * sign          // in from below, out to the top
                VTransition.SLIDE_DOWN -> ty += 2f * p * sign
                VTransition.ZOOM -> s *= 1f + 0.5f * p
                VTransition.ZOOM_OUT -> s *= max(0.05f, 1f - 0.6f * p)
                VTransition.SPIN -> { rot += 180f * p * sign; s *= max(0.05f, 1f - 0.8f * p) }
                else -> Unit
            }
        }
        apply(inType, pin.coerceIn(0f, 1f), true)
        apply(outType, pout.coerceIn(0f, 1f), false)
        return floatArrayOf(tx, ty, s, rot)
    }

    /** Clip audio volume when music is ducking it. */
    fun duckedVolume(volume: Float, duck: Boolean, hasMusic: Boolean): Float = if (duck && hasMusic) volume * 0.35f else volume

    /** Export quality preference ("high"/"medium"/"low"/blank) → short side px, or null for the project's own. */
    fun qualityFromPref(pref: String?): Int? = when (pref?.trim()?.lowercase()) {
        "high" -> 1080; "medium" -> 720; "low" -> 480; else -> null
    }
}
