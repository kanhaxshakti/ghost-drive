package com.ghostsensei.drive.data

import kotlin.math.max
import kotlin.math.min

/** The same geometry drives the preview and saved icon. Pan is relative to available overflow. */
object IconCrop {
    enum class Mode(val label: String) { SQUARE("Square"), CIRCLE("Circle"), FULL("Full image") }
    data class Selection(val mode: Mode = Mode.SQUARE, val zoom: Float = 1f, val panX: Float = 0f, val panY: Float = 0f)
    data class Placement(val left: Float, val top: Float, val width: Float, val height: Float)
    /** Keep the image under the gesture centroid and pan one image pixel per gesture pixel. */
    fun transform(sourceW: Int, sourceH: Int, size: Float, selection: Selection,
        centroidX: Float, centroidY: Float, deltaX: Float, deltaY: Float, zoomChange: Float): Selection {
        if (selection.mode == Mode.FULL) return selection
        val before = placement(sourceW, sourceH, size, selection)
        val zoom = (selection.zoom * zoomChange).coerceIn(1f, 5f)
        val next = selection.copy(zoom = zoom, panX = 0f, panY = 0f)
        val centered = placement(sourceW, sourceH, size, next)
        val scale = centered.width / before.width
        fun pan(oldStart: Float, centerStart: Float, extent: Float, centroid: Float, delta: Float): Float {
            val overflow = max(0f, (extent - size) / 2f)
            return if (overflow <= 0f) 0f else
                ((centroid - (centroid - oldStart) * scale + delta - centerStart) / overflow).coerceIn(-1f, 1f)
        }
        return next.copy(panX = pan(before.left, centered.left, centered.width, centroidX, deltaX),
            panY = pan(before.top, centered.top, centered.height, centroidY, deltaY))
    }
    fun placement(sourceW: Int, sourceH: Int, size: Float, selection: Selection): Placement {
        require(sourceW > 0 && sourceH > 0 && size > 0f)
        val full = selection.mode == Mode.FULL
        val base = if (full) min(size / sourceW, size / sourceH) else max(size / sourceW, size / sourceH)
        val z = if (full) 1f else selection.zoom.coerceIn(1f, 5f)
        val w = sourceW * base * z
        val h = sourceH * base * z
        val dx = if (full) 0f else selection.panX.coerceIn(-1f, 1f) * max(0f, (w - size) / 2f)
        val dy = if (full) 0f else selection.panY.coerceIn(-1f, 1f) * max(0f, (h - size) / 2f)
        return Placement((size - w) / 2f + dx, (size - h) / 2f + dy, w, h)
    }
}
