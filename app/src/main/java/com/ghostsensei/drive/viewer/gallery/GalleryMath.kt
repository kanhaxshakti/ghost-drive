package com.ghostsensei.drive.viewer.gallery

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A 2D vector (pure Kotlin, so the math is JVM-testable without Compose). */
data class Vec(val x: Float, val y: Float) {
    operator fun plus(o: Vec) = Vec(x + o.x, y + o.y)
    operator fun minus(o: Vec) = Vec(x - o.x, y - o.y)
    operator fun times(f: Float) = Vec(x * f, y * f)
    companion object { val Zero = Vec(0f, 0f) }
}

/**
 * Zoom / pan / dismiss math for the gallery viewer. The image is drawn ContentScale.Fit in a box, then scaled
 * around the box centre by `scale` and translated by `offset` (graphicsLayer defaults).
 */
object GalleryMath {
    const val MIN_SCALE = 1f
    const val MAX_SCALE = 5f
    const val DOUBLE_TAP_SCALE = 2.5f
    /** below this the photo counts as "not zoomed" (pager swipes, swipe-down closes) */
    const val ZOOMED_EPS = 1.02f

    /** Size of the photo drawn with ContentScale.Fit in a box (unknown image size → fills the box). */
    fun fitSize(imgW: Int, imgH: Int, boxW: Float, boxH: Float): Vec {
        if (imgW <= 0 || imgH <= 0 || boxW <= 0f || boxH <= 0f) return Vec(max(boxW, 0f), max(boxH, 0f))
        val s = min(boxW / imgW, boxH / imgH)
        return Vec(imgW * s, imgH * s)
    }

    /** How far the scaled photo may move from centre on each axis before an edge leaves the screen edge. */
    fun maxOffset(fit: Vec, box: Vec, scale: Float): Vec =
        Vec(max(0f, (fit.x * scale - box.x) / 2f), max(0f, (fit.y * scale - box.y) / 2f))

    fun clampOffset(offset: Vec, fit: Vec, box: Vec, scale: Float): Vec {
        val m = maxOffset(fit, box, scale)
        // + 0f turns -0.0 into 0.0 so "not moved" compares equal to Vec.Zero
        return Vec(offset.x.coerceIn(-m.x, m.x) + 0f, offset.y.coerceIn(-m.y, m.y) + 0f)
    }

    fun clampScale(s: Float): Float = if (s.isNaN()) MIN_SCALE else s.coerceIn(MIN_SCALE, MAX_SCALE)

    /**
     * New offset after zooming from [oldScale] to [newScale] while the point under [focus] (relative to the box centre)
     * stays under the finger; [pan] is added (two-finger drag). The result is clamped.
     */
    fun zoomAround(offset: Vec, oldScale: Float, newScale: Float, focus: Vec, pan: Vec, fit: Vec, box: Vec): Vec {
        val s0 = if (oldScale <= 0f) 1f else oldScale
        val raw = focus - (focus - offset) * (newScale / s0) + pan
        return if (newScale <= ZOOMED_EPS) Vec.Zero else clampOffset(raw, fit, box, newScale)
    }

    /**
     * v2.9.17: double-tap zoom level. At least [DOUBLE_TAP_SCALE], and for a photo that does not fill the screen (a wide
     * photo on a tall phone) a bit past "fills the screen", so the photo can move on both axes and the tapped spot can
     * stay under the finger instead of the zoom snapping to the middle.
     */
    fun doubleTapScale(fit: Vec, box: Vec): Float {
        if (fit.x <= 0f || fit.y <= 0f) return DOUBLE_TAP_SCALE
        val fill = max(box.x / fit.x, box.y / fit.y)
        return clampScale(max(DOUBLE_TAP_SCALE, fill * 1.4f))
    }

    /** Double tap: zoomed → back to 1x; not zoomed → [doubleTapScale] with the tapped point kept in place (as far as the edges allow). */
    fun doubleTap(scale: Float, offset: Vec, tap: Vec, fit: Vec, box: Vec): Pair<Float, Vec> =
        if (scale > ZOOMED_EPS) 1f to Vec.Zero
        else doubleTapScale(fit, box).let { s -> s to zoomAround(offset, scale, s, tap, Vec.Zero, fit, box) }

    /** v2.9.17: pinch step without edge clamping (the spot between the fingers stays exactly under them); edges are applied on release by [settle]. */
    fun zoomAroundFree(offset: Vec, oldScale: Float, newScale: Float, focus: Vec, pan: Vec): Vec {
        val s0 = if (oldScale <= 0f) 1f else oldScale
        return focus - (focus - offset) * (newScale / s0) + pan
    }

    /** Where a released pinch animates to: back to 1x when (almost) not zoomed, else the same scale with the offset inside the edges. */
    fun settle(scale: Float, offset: Vec, fit: Vec, box: Vec): Pair<Float, Vec> {
        val s = clampScale(scale)
        return if (s <= ZOOMED_EPS) 1f to Vec.Zero else s to clampOffset(offset, fit, box, s)
    }

    // ---------------------------------------------------------------- swipe down to close

    /** 0..1: how far the swipe-down has gone (drives background fade + photo shrink). */
    fun dismissProgress(dy: Float, height: Float): Float = if (height <= 0f) 0f else (abs(dy) / (height * 0.5f)).coerceIn(0f, 1f)

    /** Close when dragged a fifth of the screen, or flung fast enough in the drag's direction. */
    fun shouldDismiss(dy: Float, velocityY: Float, height: Float): Boolean {
        if (height <= 0f) return false
        if (abs(dy) > height * 0.2f) return true
        return abs(velocityY) > 1800f && abs(dy) > 24f && (dy > 0) == (velocityY > 0)
    }

    /** Photo scale while dragging to close (1 → 0.8). */
    fun dismissScale(progress: Float): Float = 1f - 0.2f * progress.coerceIn(0f, 1f)

    // ---------------------------------------------------------------- pages

    /** Start page: the tapped photo, else the first one. */
    fun startIndex(ids: List<Long>, initial: Long): Int = ids.indexOf(initial).coerceAtLeast(0)

    /** After removing [removedIndex] while showing [current]: the page to show (the next photo, or the previous one at the end); -1 when empty. */
    fun indexAfterRemoval(sizeBefore: Int, removedIndex: Int, current: Int): Int {
        val sizeAfter = sizeBefore - 1
        if (sizeAfter <= 0) return -1
        return when {
            current > removedIndex -> current - 1
            current == removedIndex -> min(removedIndex, sizeAfter - 1)
            else -> current
        }.coerceIn(0, sizeAfter - 1)
    }

    /** Neighbour pages worth pre-loading (current ± 1, inside bounds). */
    fun neighbours(current: Int, size: Int): List<Int> = listOf(current - 1, current + 1).filter { it in 0 until size }

    /** "3 / 12" */
    fun counter(current: Int, size: Int): String = if (size <= 0) "" else "${(current + 1).coerceIn(1, size)} / $size"

    /** inSampleSize so the decoded long side is at most [maxSide] (power of two, like BitmapFactory wants). */
    fun sampleSize(w: Int, h: Int, maxSide: Int): Int {
        if (w <= 0 || h <= 0 || maxSide <= 0) return 1
        var s = 1
        while (max(w, h) / (s * 2) >= maxSide) s *= 2
        return s
    }
}

/**
 * Delete → Trash with Undo. Pure state: the viewer removes the photo from its pages at once, the repository move runs,
 * and Undo puts it back at the same page and moves it back to its old folder.
 */
data class TrashEntry<T>(val item: T, val index: Int, val fromFolderId: String?)

class TrashUndo<T> {
    var pending: TrashEntry<T>? = null
        private set

    /** Records a trashed item; a previous one can no longer be undone (its snackbar is gone). */
    fun trashed(item: T, index: Int, fromFolderId: String?): TrashEntry<T> = TrashEntry(item, index, fromFolderId).also { pending = it }

    /** Undo: returns the entry to restore (once), or null when there is nothing to undo. */
    fun undo(): TrashEntry<T>? = pending.also { pending = null }

    /** The snackbar timed out / was dismissed. */
    fun expire() { pending = null }

    companion object {
        /** Where an undone item goes back in [list]. */
        fun <T> restoreInto(list: List<T>, entry: TrashEntry<T>): List<T> {
            val out = list.toMutableList()
            out.add(entry.index.coerceIn(0, out.size), entry.item)
            return out
        }
    }
}
