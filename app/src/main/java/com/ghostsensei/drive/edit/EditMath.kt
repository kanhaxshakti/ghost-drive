package com.ghostsensei.drive.edit

import kotlinx.serialization.Serializable

/** Everything the video editor can do in one job. Times in ms; 0 end = to the end. */
@Serializable
data class VideoSpec(
    val trimStartMs: Long = 0,
    val trimEndMs: Long = 0,
    val cutStartMs: Long = 0,
    val cutEndMs: Long = 0,
    /** "1:1", "9:16", "16:9", "4:5" or null */
    val crop: String? = null,
    val rotate: Int = 0,
    val speed: Float = 1f,
    val mute: Boolean = false,
    val audioUri: String? = null,
    /** 0 = keep; else output height (720 / 480 / 360) */
    val compressHeight: Int = 0,
    val mergeUris: List<String> = emptyList(),
    val extractAudio: Boolean = false,
)

/** Pure helpers (unit-tested). */
object EditMath {
    /** Which ranges of the source to keep: trim window minus an optional middle cut. */
    fun segments(durationMs: Long, s: VideoSpec): List<LongRange> {
        val start = s.trimStartMs.coerceIn(0, durationMs)
        val end = (if (s.trimEndMs <= 0) durationMs else if (s.trimEndMs < 0) durationMs + s.trimEndMs else s.trimEndMs).coerceIn(start, durationMs)
        if (end - start < 100) return emptyList()
        val cs = s.cutStartMs.coerceIn(start, end)
        val ce = s.cutEndMs.coerceIn(start, end)
        if (ce - cs < 100) return listOf(start until end)
        return listOf(start until cs, ce until end).filter { it.last - it.first >= 100 }
    }

    /** Crop rectangle in normalized device coordinates (left, right, bottom, top) for a centre crop to [ratio]. */
    fun cropNdc(srcW: Int, srcH: Int, ratio: String): FloatArray {
        val (a, b) = ratio.split(":").map { it.toFloat() }
        val target = a / b
        val src = srcW.toFloat() / srcH
        return if (target < src) { val h = target / src; floatArrayOf(-h, h, -1f, 1f) }
        else { val h = src / target; floatArrayOf(-1f, 1f, -h, h) }
    }

    /** Tile origins for a tiled model (tile size [t], [overlap] px on each side), covering [size]. */
    fun tiles(size: Int, t: Int, overlap: Int): List<Int> {
        if (size <= t) return listOf(0)
        val step = t - 2 * overlap
        val out = ArrayList<Int>()
        var x = 0
        while (true) {
            if (x + t >= size) { out += size - t; break }
            out += x
            x += step
        }
        return out.distinct()
    }

    /** Auto-enhance levels: map the [lo]..[hi] luminance (0..255) to 0..255 → (scale, offset). */
    fun levels(lo: Int, hi: Int): Pair<Float, Float> {
        val l = lo.coerceIn(0, 254)
        val h = hi.coerceIn(l + 1, 255)
        val span = (h - l).coerceAtLeast(40)          // never stretch more than ~6x
        val scale = 255f / span
        return scale to -l * scale
    }

    /** Percentile from a 256-bin histogram. */
    fun percentile(hist: IntArray, p: Float): Int {
        val total = hist.sum().coerceAtLeast(1)
        var acc = 0
        for (i in hist.indices) { acc += hist[i]; if (acc >= total * p) return i }
        return 255
    }
}
