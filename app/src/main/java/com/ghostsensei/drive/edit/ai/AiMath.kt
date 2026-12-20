package com.ghostsensei.drive.edit.ai

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Pure geometry for the AI photo tools (no Android types, unit-tested on the JVM). */
object AiMath {
    /** l, t, r, b (r/b exclusive). */
    data class Box(val l: Int, val t: Int, val r: Int, val b: Int) {
        val w get() = r - l
        val h get() = b - t
        fun isEmpty() = w <= 0 || h <= 0
    }

    /** Canvas growth for Expand: new size and where the original sits inside it. The photo is never cropped. */
    data class Pad(val newW: Int, val newH: Int, val offX: Int, val offY: Int)

    /**
     * ERASE: the square region around the mask's bounding box that LaMa (512×512) works on. The box gets context
     * around the mask (half the mask size, at least [minMargin] px), is at least [minSide] px (or the whole photo
     * when smaller) and always stays inside the photo. Square so the 512² resize keeps the aspect.
     */
    fun eraseBox(mask: Box, imgW: Int, imgH: Int, minSide: Int = 512, minMargin: Int = 32): Box {
        if (mask.isEmpty() || imgW <= 0 || imgH <= 0) return Box(0, 0, 0, 0)
        val margin = max(minMargin, max(mask.w, mask.h) / 2)
        var side = max(max(mask.w, mask.h) + 2 * margin, minSide)
        side = min(side, min(imgW, imgH))
        val cx = (mask.l + mask.r) / 2; val cy = (mask.t + mask.b) / 2
        var l = cx - side / 2; var t = cy - side / 2
        l = l.coerceIn(0, imgW - side); t = t.coerceIn(0, imgH - side)
        var r = l + side; var b = t + side
        // a mask wider than the shorter side: fall back to a non-square box that covers mask + margin
        if (mask.l < l || mask.r > r || mask.t < t || mask.b > b) {
            l = max(0, min(l, mask.l - margin)); t = max(0, min(t, mask.t - margin))
            r = min(imgW, max(r, mask.r + margin)); b = min(imgH, max(b, mask.b + margin))
        }
        return Box(l, t, r, b)
    }

    /**
     * Separate erase regions: [grid] is a coarse occupancy grid (gw×gh, true = some mask pixel in the cell, cell = [cell] px).
     * 8-connected groups of cells become one box each (in photo pixels, clamped to w×h) so strokes far apart are
     * inpainted separately at full detail instead of one huge downscaled box.
     */
    fun maskRegions(grid: BooleanArray, gw: Int, gh: Int, cell: Int, w: Int, h: Int): List<Box> {
        val seen = BooleanArray(grid.size); val out = ArrayList<Box>()
        val q = IntArray(grid.size)
        for (start in grid.indices) {
            if (!grid[start] || seen[start]) continue
            var head = 0; var tail = 0; q[tail++] = start; seen[start] = true
            var minX = gw; var minY = gh; var maxX = -1; var maxY = -1
            while (head < tail) {
                val c = q[head++]; val cx = c % gw; val cy = c / gw
                minX = min(minX, cx); maxX = max(maxX, cx); minY = min(minY, cy); maxY = max(maxY, cy)
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = cx + dx; val ny = cy + dy
                    if (nx < 0 || ny < 0 || nx >= gw || ny >= gh) continue
                    val n = ny * gw + nx
                    if (grid[n] && !seen[n]) { seen[n] = true; q[tail++] = n }
                }
            }
            out += Box(minX * cell, minY * cell, min(w, (maxX + 1) * cell), min(h, (maxY + 1) * cell))
        }
        return out
    }

    /** Tiles of [tile] px with [overlap] px overlap that cover w×h (last tile is shifted back inside). */
    fun tiles(w: Int, h: Int, tile: Int, overlap: Int): List<Box> {
        if (w <= 0 || h <= 0 || tile <= overlap) return emptyList()
        fun starts(n: Int): List<Int> {
            if (n <= tile) return listOf(0)
            val step = tile - overlap
            val out = ArrayList<Int>(); var s = 0
            while (true) { if (s + tile >= n) { out += n - tile; break }; out += s; s += step }
            return out.distinct()
        }
        val out = ArrayList<Box>()
        for (y in starts(h)) for (x in starts(w)) out += Box(x, y, min(w, x + tile), min(h, y + tile))
        return out
    }

    /** Expand canvas of a w×h photo to ratio rw:rh, centred. */
    fun expandPad(w: Int, h: Int, rw: Int, rh: Int): Pad {
        if (w <= 0 || h <= 0 || rw <= 0 || rh <= 0) return Pad(w, h, 0, 0)
        // target width for current height
        val wantW = (h.toLong() * rw / rh).toInt()
        return if (wantW >= w) Pad(wantW, h, (wantW - w) / 2, 0)
        else { val wantH = (w.toLong() * rh / rw).toInt(); Pad(w, wantH, 0, (wantH - h) / 2) }
    }

    /** Centre crop box of a w×h photo to ratio rw:rh. */
    fun centerCrop(w: Int, h: Int, rw: Int, rh: Int): Box {
        if (w <= 0 || h <= 0 || rw <= 0 || rh <= 0) return Box(0, 0, w, h)
        val wantW = (h.toLong() * rw / rh).toInt()
        return if (wantW <= w) { val l = (w - wantW) / 2; Box(l, 0, l + wantW, h) }
        else { val wantH = (w.toLong() * rh / rw).toInt(); val t = (h - wantH) / 2; Box(0, t, w, t + wantH) }
    }

    /** Size after limiting the long side to [maxSide] (never upscales). */
    /**
     * v2.9.9 eraser refinement: [size]-px windows (stride [stride]) covering [region] plus a small margin, clipped to the
     * photo, keeping only windows that contain mask ([hasMask] gets l,t,r,b). At most [maxWin] windows, spread evenly.
     */
    fun refineWindows(region: Box, w: Int, h: Int, size: Int, stride: Int, maxWin: Int, hasMask: (Int, Int, Int, Int) -> Boolean): List<Box> {
        if (w <= 0 || h <= 0 || region.isEmpty()) return emptyList()
        val ww = minOf(size, w); val wh = minOf(size, h)
        val m = size / 8
        val x0 = (region.l - m).coerceIn(0, w - ww); val y0 = (region.t - m).coerceIn(0, h - wh)
        val x1 = (region.r + m - ww).coerceIn(x0, w - ww); val y1 = (region.b + m - wh).coerceIn(y0, h - wh)
        fun steps(a: Int, b: Int): List<Int> {
            if (b <= a) return listOf(a)
            val out = ArrayList<Int>(); var v = a
            while (v < b) { out += v; v += stride }
            out += b; return out.distinct()
        }
        val all = ArrayList<Box>()
        for (y in steps(y0, y1)) for (x in steps(x0, x1)) {
            val bx = Box(x, y, x + ww, y + wh)
            if (hasMask(bx.l, bx.t, bx.r, bx.b)) all += bx
        }
        if (all.size <= maxWin) return all
        return List(maxWin) { i -> all[i * all.size / maxWin] }
    }

    fun fitLong(w: Int, h: Int, maxSide: Int): Pair<Int, Int> {
        val l = max(w, h)
        if (l <= maxSide || l <= 0) return w to h
        val s = maxSide.toDouble() / l
        return max(1, (w * s).roundToInt()) to max(1, (h * s).roundToInt())
    }

    /** Scale (≤1) that letterboxes w×h into a side×side square, and the offset of the content. */
    fun letterbox(w: Int, h: Int, side: Int): Triple<Float, Int, Int> {
        val s = min(side.toFloat() / w, side.toFloat() / h)
        val cw = (w * s).roundToInt(); val ch = (h * s).roundToInt()
        return Triple(s, (side - cw) / 2, (side - ch) / 2)
    }

    /** Ratio for EXPAND_x_y / CROP_x_y op names. */
    fun ratioOf(op: String): Pair<Int, Int>? {
        val m = Regex("_(\\d+)_(\\d+)$").find(op) ?: return null
        val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt()
        return if (a > 0 && b > 0) a to b else null
    }

    /** Bokeh blur weight for a pixel: 0 on the subject, ramps to 1 with distance from it in depth (0..1, 1 = near). */
    fun bokehWeight(subject: Float, depthNear: Float, subjectDepth: Float): Float {
        val dist = (subjectDepth - depthNear).coerceAtLeast(0f)
        val w = (0.35f + dist * 1.6f).coerceIn(0f, 1f)
        return (1f - subject) * w
    }

    /** 0..1 smooth step. */
    fun smooth(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t)
    }

    /** Six sky presets: top colour, horizon colour (ARGB), cloud amount 0..1, stars. */
    data class SkyPreset(val nameHinglish: String, val top: Int, val horizon: Int, val clouds: Float, val stars: Boolean, val sun: Boolean)
    val SKIES = listOf(
        SkyPreset("Neela aasmaan", 0xFF2F6FD6.toInt(), 0xFFB9DCF7.toInt(), 0.35f, false, false),
        SkyPreset("Sunset", 0xFF3B2A6B.toInt(), 0xFFFF9A4D.toInt(), 0.25f, false, true),
        SkyPreset("Golden hour", 0xFF6C8FD0.toInt(), 0xFFFFD27A.toInt(), 0.2f, false, true),
        SkyPreset("Raat + taare", 0xFF050A1F.toInt(), 0xFF1E2E5C.toInt(), 0.0f, true, false),
        SkyPreset("Baadal", 0xFF7C8FA6.toInt(), 0xFFD9DFE6.toInt(), 0.8f, false, false),
        SkyPreset("Pink dreamy", 0xFF6A5ACD.toInt(), 0xFFFFB6C8.toInt(), 0.3f, false, false),
    )

    fun lerpColor(a: Int, b: Int, t: Float): Int {
        val tt = t.coerceIn(0f, 1f)
        fun ch(s: Int) = (((a shr s) and 255) + (((b shr s) and 255) - ((a shr s) and 255)) * tt).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** Deterministic value noise 0..1 (for procedural clouds); fbm of 4 octaves. */
    fun cloudNoise(x: Float, y: Float, seed: Int): Float {
        var amp = 0.5f; var freq = 1f; var sum = 0f; var norm = 0f
        repeat(4) { sum += amp * valueNoise(x * freq, y * freq, seed + it * 101); norm += amp; amp *= 0.5f; freq *= 2f }
        return sum / norm
    }

    private fun hash(ix: Int, iy: Int, seed: Int): Float {
        var h = ix * 374761393 + iy * 668265263 + seed * 2147483
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777215f
    }

    private fun valueNoise(x: Float, y: Float, seed: Int): Float {
        val ix = kotlin.math.floor(x).toInt(); val iy = kotlin.math.floor(y).toInt()
        val fx = x - ix; val fy = y - iy
        val sx = fx * fx * (3 - 2 * fx); val sy = fy * fy * (3 - 2 * fy)
        val a = hash(ix, iy, seed); val b = hash(ix + 1, iy, seed); val c = hash(ix, iy + 1, seed); val d = hash(ix + 1, iy + 1, seed)
        return (a + (b - a) * sx) + ((c + (d - c) * sx) - (a + (b - a) * sx)) * sy
    }
}

/** All coordinates use source-width units, so preview and full-size processing share one transform. */
data class ExpandGeometry(
    val left: Float, val top: Float, val right: Float, val bottom: Float,
    val photoX: Float = 0f, val photoY: Float = 0f, val photoScale: Float = 1f,
) {
    val width get() = right - left
    val height get() = bottom - top
    fun moved(dx: Float, dy: Float) = copy(photoX = photoX + dx, photoY = photoY + dy)
    fun zoomed(factor: Float, cx: Float, cy: Float): ExpandGeometry {
        val next = (photoScale * factor).coerceIn(0.15f, 4f)
        val f = next / photoScale
        return copy(photoX = cx + (photoX - cx) * f, photoY = cy + (photoY - cy) * f, photoScale = next)
    }
    fun resized(edge: Int, dx: Float, dy: Float): ExpandGeometry {
        var l=left; var t=top; var r=right; var b=bottom
        if (edge and 1 != 0) l=(l+dx).coerceIn(r-4f, r-0.25f)
        if (edge and 2 != 0) r=(r+dx).coerceIn(l+0.25f, l+4f)
        if (edge and 4 != 0) t=(t+dy).coerceIn(b-6f, b-0.25f)
        if (edge and 8 != 0) b=(b+dy).coerceIn(t+0.25f, t+6f)
        return copy(left=l,top=t,right=r,bottom=b)
    }
    companion object {
        fun preset(w: Int,h: Int,rw: Int,rh: Int): ExpandGeometry {
            val p=AiMath.expandPad(w,h,rw,rh)
            return ExpandGeometry(-p.offX.toFloat()/w,-p.offY.toFloat()/w,
                (p.newW-p.offX).toFloat()/w,(p.newH-p.offY).toFloat()/w)
        }
    }
}
