package com.ghostsensei.drive.player

/** In-app mini-card bounds relative to its default bottom-end anchor. No system PiP behavior. */
object MiniCardMotion {
    fun clamp(x: Float, y: Float, width: Float, height: Float, cardWidth: Float, cardHeight: Float,
              margin: Float, bottomAnchor: Float): Pair<Float, Float> {
        val minX = (width - cardWidth - margin * 2).let { if (it > 0f) -it else 0f }
        val minY = (height - cardHeight - bottomAnchor - margin).let { if (it > 0f) -it else 0f }
        val maxY = (bottomAnchor - margin).coerceAtLeast(0f)
        return x.coerceIn(minX, 0f) to y.coerceIn(minY, maxY)
    }
}
