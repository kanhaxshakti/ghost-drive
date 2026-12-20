package com.ghostsensei.drive.viewer

import kotlin.math.max
import kotlin.math.min

/**
 * v2.9.17 zoom maths shared by the gallery photo viewer and the PDF viewer (Kanha: "jaha 2 tap me mera finger touch ho,
 * wahi spot pe zoom ho"). All positions are on one axis, measured from the graphicsLayer transform origin:
 * screen = content × scale + offset.
 */
object ZoomMath {
    const val MIN = 1f
    const val MAX = 5f
    const val ANIM_MS = 250

    /** Content point (before scaling) that is under [screen]. */
    fun contentAt(screen: Float, offset: Float, scale: Float): Float = (screen - offset) / (if (scale <= 0f) 1f else scale)

    fun screenOf(content: Float, offset: Float, scale: Float): Float = content * scale + offset

    /** Offset after going from [s0] to [s1] so that the content point under [focus] stays exactly under it. */
    fun focal(offset: Float, s0: Float, s1: Float, focus: Float): Float {
        val a = if (s0 <= 0f || s0.isNaN()) 1f else s0
        return focus - (focus - offset) * (s1 / a)
    }

    fun clampScale(s: Float, lo: Float = MIN, hi: Float = MAX): Float = if (s.isNaN()) lo else s.coerceIn(lo, hi)

    /**
     * Top-left-origin layer whose content is exactly [viewport] long on this axis (PDF pages fit the width): at [scale]
     * the allowed offset is [viewport − viewport×scale, 0], so no empty space ever shows beside the page.
     */
    fun clampEdge(offset: Float, scale: Float, viewport: Float): Float {
        val lo = min(0f, viewport - viewport * scale)
        return offset.coerceIn(lo, 0f) + 0f
    }

    /** Centre-origin layer, content [content] long in a [viewport] box: |offset| ≤ (content×scale − viewport)/2. */
    fun clampCentered(offset: Float, scale: Float, content: Float, viewport: Float): Float {
        val m = max(0f, (content * scale - viewport) / 2f)
        return offset.coerceIn(-m, m) + 0f
    }

    /** Smooth ease-out-in curve (FastOutSlowIn-like) for 0..1. */
    fun ease(t: Float): Float { val x = t.coerceIn(0f, 1f); return x * x * (3f - 2f * x) }

    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /**
     * One frame of the double-tap animation (scale and offset move together, no jump):
     * the tapped point stays pinned under the finger while the scale moves from [s0] to [s1]; the edge correction
     * (o1 minus the pure focal offset) is blended in proportionally, so the last frame lands exactly on [o1].
     * [t] is the eased time 0..1, used when the scale does not change (a pure slide back inside the edges).
     */
    fun animFrame(s0: Float, o0: Float, s1: Float, o1: Float, focus: Float, t: Float): Pair<Float, Float> {
        val s = lerp(s0, s1, t)
        val frac = if (kotlin.math.abs(s1 - s0) < 1e-4f) t else ((s - s0) / (s1 - s0)).coerceIn(0f, 1f)
        val pinned = focal(o0, s0, s, focus)
        val corr = o1 - focal(o0, s0, s1, focus)
        return s to (pinned + corr * frac)
    }

    // ───────────── PDF: vertical axis = LazyColumn scroll + a translation used only past the end of the list ─────────────

    /**
     * Vertical step of the PDF viewer (layer origin at the top, screen y = layoutY × scale + ty).
     * Zooms from [s0] to [s1] around [focusY] and moves by [panY] screen px. The movement is done by scrolling the list
     * ([scrollBy] takes layout px, positive = towards the end, and returns what it really scrolled); whatever the list
     * cannot scroll (top / end of the document) becomes the translation, clamped to the edges. Returns the new ty.
     */
    fun pdfVertical(ty: Float, s0: Float, s1: Float, focusY: Float, panY: Float, viewport: Float, scrollBy: (Float) -> Float): Float {
        val a = if (s0 <= 0f) 1f else s0
        val b = if (s1 <= 0f) 1f else s1
        // content above the screen top, in screen px, measured from the current scroll position
        val v1 = (focusY - ty) * (b / a) - focusY - panY
        val got = scrollBy(v1 / b)
        return clampEdge(got * b - v1, b, viewport)
    }

    /** Horizontal step of the PDF viewer (pages are exactly the viewport wide). */
    fun pdfHorizontal(tx: Float, s0: Float, s1: Float, focusX: Float, panX: Float, viewport: Float): Float =
        clampEdge(focal(tx, s0, s1, focusX) + panX, s1, viewport)
}
