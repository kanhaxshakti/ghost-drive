package com.ghostsensei.drive.player.subs

/** Pure picture/panel geometry shared by the live video and subtitle overlay. */
object SubLayout {
    /**
     * Gap (px) between the bottom of the drawn picture and the bottom of the area it is centred in.
     * [ratio] = picture width / height; [scale] = extra size factor (Original = 0.85). A picture taller than the
     * area (fill / zoom) has no gap.
     */
    fun pictureBottomGapPx(areaW: Float, areaH: Float, ratio: Float, scale: Float = 1f, topAligned: Boolean = false): Float {
        if (areaW <= 0f || areaH <= 0f || ratio <= 0f) return 0f
        val fitH = if (areaW / areaH > ratio) areaH else areaW / ratio
        val picH = fitH * scale
        return ((areaH - picH) / if (topAligned) 1f else 2f).coerceAtLeast(0f)
    }

    /** Keep the complete video above a scrollable list, rather than leaving most portrait space unused. */
    fun panelHeightFraction(width: Float, height: Float, ratio: Float): Float {
        if (width <= 0f || height <= 0f || !ratio.isFinite() || ratio <= 0f) return 0.4f
        val videoFraction = (width / ratio / height).coerceIn(0.2f, 0.6f)
        return 1f - videoFraction
    }

    /** Same for the left/right black bars (a tall picture on a wide screen). */
    fun pictureSideGapPx(areaW: Float, areaH: Float, ratio: Float, scale: Float = 1f): Float {
        if (areaW <= 0f || areaH <= 0f || ratio <= 0f) return 0f
        val fitW = if (areaW / areaH > ratio) areaH * ratio else areaW
        return ((areaW - fitW * scale) / 2f).coerceAtLeast(0f)
    }

    /** Dragging the line by [dyPx] (down = positive) changes the bottom margin; result in dp, clamped. */
    fun dragMargin(marginDp: Float, dyPx: Float, density: Float): Float =
        (marginDp - dyPx / density.coerceAtLeast(0.1f)).coerceIn(0f, SubStyle.MARGIN_MAX)
}
