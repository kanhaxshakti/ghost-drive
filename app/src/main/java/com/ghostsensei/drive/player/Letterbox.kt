package com.ghostsensei.drive.player

/**
 * v2.7 (Kanha 5:05 PM): the letterbox bars above/below (or beside) the picture stay pure black at all times. Seek
 * effects (double-tap ripple + arc) are drawn only inside the picture's own rectangle, so the bars never turn grey.
 * Pure, JVM-tested.
 */
object Letterbox {
    /** The bars' colour (ARGB). */
    const val BAR_ARGB: Long = 0xFF000000

    /** On-screen size of the picture (px): the fitted/forced size × aspect-mode scale × pinch zoom, never larger than the screen. */
    fun frame(boxW: Float, boxH: Float, baseW: Float, baseH: Float, modeScale: Float, zoom: Float): Pair<Float, Float> {
        val k = (modeScale * zoom).coerceAtLeast(0f)
        val w = (baseW * k).coerceIn(0f, boxW)
        val h = (baseH * k).coerceIn(0f, boxH)
        return w to h
    }

    /** True when there are visible bars (the picture doesn't cover the screen). */
    fun hasBars(boxW: Float, boxH: Float, frameW: Float, frameH: Float): Boolean = frameW < boxW - 0.5f || frameH < boxH - 0.5f
}
