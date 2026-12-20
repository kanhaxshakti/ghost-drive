package com.ghostsensei.drive

import com.ghostsensei.drive.edit.photo.Adjustments
import com.ghostsensei.drive.edit.photo.AspectPreset
import com.ghostsensei.drive.edit.photo.AutoLevels
import com.ghostsensei.drive.edit.photo.BoxTransform
import com.ghostsensei.drive.edit.photo.ColorMath
import com.ghostsensei.drive.edit.photo.CropMath
import com.ghostsensei.drive.edit.photo.FrameMath
import com.ghostsensei.drive.edit.photo.FrameStyle
import com.ghostsensei.drive.edit.photo.Handle
import com.ghostsensei.drive.edit.photo.Kernels
import com.ghostsensei.drive.edit.photo.NRect
import com.ghostsensei.drive.edit.photo.PhotoEditState
import com.ghostsensei.drive.edit.photo.PhotoFilter
import com.ghostsensei.drive.edit.photo.RenderBudget
import com.ghostsensei.drive.edit.photo.StraightenMath
import com.ghostsensei.drive.edit.photo.TextBoxMath
import com.ghostsensei.drive.edit.photo.TextLayer
import com.ghostsensei.drive.edit.photo.ToneCurve
import com.ghostsensei.drive.edit.photo.UndoStack
import com.ghostsensei.drive.edit.photo.fitRect
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PhotoEditorLogicTest {
    private fun ratioPx(r: NRect, w: Int, h: Int) = (r.w * w) / (r.h * h)
    private fun inside(r: NRect) = r.l >= -1e-5f && r.t >= -1e-5f && r.r <= 1 + 1e-5f && r.b <= 1 + 1e-5f && r.r > r.l && r.b > r.t

    // ── colour ──
    @Test fun concatMatchesSequentialApplication() {
        val a = ColorMath.contrast(1.3f); val b = ColorMath.offset(10f, -5f, 20f); val c = ColorMath.saturation(0.4f)
        val m = ColorMath.chain(a, b, c)
        val px = intArrayOf(40, 120, 200)
        fun ap(m: FloatArray, p: IntArray): FloatArray = FloatArray(3) { i -> m[i * 5] * p[0] + m[i * 5 + 1] * p[1] + m[i * 5 + 2] * p[2] + m[i * 5 + 3] * 255 + m[i * 5 + 4] }
        val step = ap(c, ap(b, ap(a, px).map { it.toInt() }.toIntArray()).map { it.toInt() }.toIntArray())
        val once = ap(m, px)
        for (i in 0..2) assertEquals(step[i], once[i], 2.5f)
        assertTrue(ColorMath.isIdentity(ColorMath.concat(ColorMath.identity(), ColorMath.identity())))
    }

    @Test fun saturationZeroIsGreyAndOneIsIdentity() {
        val g = ColorMath.applyRgb(ColorMath.saturation(0f), 200, 50, 10)
        assertEquals(g[0], g[1]); assertEquals(g[1], g[2])
        assertTrue(ColorMath.isIdentity(ColorMath.saturation(1f)))
    }

    @Test fun intensityLerpsFromIdentityToFilter() {
        for (f in PhotoFilter.entries) {
            assertTrue(f.name, ColorMath.isIdentity(f.matrix(0f)))
            assertArrayEquals(f.name, f.matrix(), f.matrix(1f), 1e-4f)
            val half = f.matrix(0.5f); val full = f.matrix(); val id = ColorMath.identity()
            for (i in 0 until 20) assertEquals(f.name, (id[i] + full[i]) / 2, half[i], 1e-4f)
        }
        assertTrue("20+ filters", PhotoFilter.entries.size >= 21)
        assertEquals(PhotoFilter.NONE, PhotoFilter.of("nope")); assertEquals(PhotoFilter.SEPIA, PhotoFilter.of("SEPIA"))
    }

    @Test fun filtersKeepAlphaAndStayInRange() {
        for (f in PhotoFilter.entries) {
            val m = f.matrix()
            assertArrayEquals(f.name, floatArrayOf(0f, 0f, 0f, 1f, 0f), m.copyOfRange(15, 20), 1e-5f)
            for (c in listOf(intArrayOf(0, 0, 0), intArrayOf(255, 255, 255), intArrayOf(128, 64, 200))) {
                ColorMath.applyRgb(m, c[0], c[1], c[2]).forEach { assertTrue(it in 0..255) }
            }
        }
        // B&W really is grey; negative really inverts
        val bw = ColorMath.applyRgb(PhotoFilter.MONO.matrix(), 200, 30, 90); assertEquals(bw[0], bw[1]); assertEquals(bw[1], bw[2])
        assertArrayEquals(intArrayOf(255, 155, 0), ColorMath.applyRgb(PhotoFilter.INVERT.matrix(), 0, 100, 255))
    }

    @Test fun adjustmentsMatrix() {
        assertTrue(ColorMath.isIdentity(Adjustments().matrix()))
        val bright = ColorMath.applyRgb(Adjustments(brightness = 0.5f).matrix(), 100, 100, 100)
        assertArrayEquals(intArrayOf(140, 140, 140), bright)
        val warm = ColorMath.applyRgb(Adjustments(warmth = 1f).matrix(), 100, 100, 100)
        assertTrue(warm[0] > 100 && warm[2] < 100 && warm[1] == 100)
        val tint = ColorMath.applyRgb(Adjustments(tint = 1f).matrix(), 100, 100, 100)
        assertTrue("magenta tint lowers green", tint[1] < 100 && tint[0] > 100)
        val c = ColorMath.applyRgb(Adjustments(contrast = 1f).matrix(), 200, 60, 128)
        assertTrue(c[0] > 200 && c[1] < 60)
        assertTrue(Adjustments().isNeutral); assertFalse(Adjustments(vignette = 0.2f).isNeutral)
    }

    @Test fun stateColorMatrixIsFilterThenAdjust() {
        val s = PhotoEditState(filter = PhotoFilter.MONO, adjust = Adjustments(brightness = 0.25f))
        val px = ColorMath.applyRgb(s.colorMatrix(), 100, 100, 100)
        val mono = ColorMath.applyRgb(PhotoFilter.MONO.matrix(), 100, 100, 100)
        assertEquals(mono[0] + 20, px[0])
        // auto-enhance levels only when switched on
        val lv = AutoLevels.matrix(IntArray(256).also { for (i in 50..150) it[i] = 10 })
        assertArrayEquals(PhotoEditState().colorMatrix(lv), ColorMath.identity(), 1e-5f)
        assertFalse(ColorMath.isIdentity(PhotoEditState(autoEnhance = true).colorMatrix(lv)))
    }

    @Test fun toneCurveIdentityMonotonicAndDirectional() {
        assertArrayEquals(IntArray(256) { it }, ToneCurve.lut(0f, 0f))
        for (h in listOf(-1f, -0.5f, 0.5f, 1f)) for (s in listOf(-1f, 0f, 1f)) {
            val lut = ToneCurve.lut(h, s)
            for (i in 1..255) assertTrue("monotonic h=$h s=$s at $i", lut[i] >= lut[i - 1])
            assertEquals(0, lut[0]); assertEquals(255, lut[255])
        }
        assertTrue(ToneCurve.lut(0f, 1f)[60] > 60)       // shadows up lifts darks
        assertTrue(ToneCurve.lut(-1f, 0f)[200] < 200)    // highlights down darkens brights
        assertTrue("shadows barely touch brights", abs(ToneCurve.lut(0f, 1f)[230] - 230) <= 6)
    }

    @Test fun kernels() {
        val w = 8; val h = 6
        val flat = IntArray(w * h) { 0xFF336699.toInt() }
        assertArrayEquals(flat, Kernels.boxBlur(flat, w, h, 2))
        assertArrayEquals(flat, Kernels.sharpen(flat, w, h, 1f))
        assertArrayEquals(flat, Kernels.pixelate(flat, w, h, 4))
        // a single bright pixel spreads under blur and keeps total energy roughly
        val dot = IntArray(w * h) { 0xFF000000.toInt() }; dot[3 * w + 4] = 0xFFFFFFFF.toInt()
        val b = Kernels.boxBlur(dot, w, h, 1, passes = 1)
        assertTrue((b[3 * w + 4] and 255) in 1..254); assertTrue((b[2 * w + 3] and 255) > 0)
        // pixelate: each 2×2 block is one colour = its average
        val grad = IntArray(4) { i -> (0xFF shl 24) or (i * 40) }
        val p = Kernels.pixelate(grad, 2, 2, 2)
        assertTrue(p.all { it == p[0] }); assertEquals(60, p[0] and 255)
        assertTrue(Kernels.vignette(50f, 50f, 100f, 100f, 1f) > 0.99f)
        assertTrue(Kernels.vignette(0f, 0f, 100f, 100f, 1f) < 0.2f)
    }

    // ── crop ──
    @Test fun aspectPresetsFitInsideAndKeepRatio() {
        val w = 4000; val h = 3000
        for (a in AspectPreset.entries) {
            val r = CropMath.fitAspect(a.ratioFor(w, h), w, h)
            assertTrue(a.name, inside(r))
            a.ratioFor(w, h)?.let { assertEquals(a.name, it, ratioPx(r, w, h), 1e-3f) }
        }
        assertTrue(CropMath.fitAspect(AspectPreset.ORIGINAL.ratioFor(w, h), w, h).isFull())
        val sq = CropMath.fitAspect(1f, w, h); assertEquals(0.75f, sq.w, 1e-4f); assertEquals(1f, sq.h, 1e-4f); assertEquals(0.5f, sq.cx, 1e-4f)
        val tall = CropMath.fitAspect(9f / 16f, w, h); assertEquals(1f, tall.h, 1e-4f)
        // re-centring around an off-centre crop stays inside
        val off = CropMath.fitAspect(1f, w, h, NRect(0.8f, 0.1f, 1f, 0.3f)); assertTrue(inside(off)); assertEquals(1f, off.r, 1e-4f)
    }

    @Test fun dragFreeAndLockedHandlesClamp() {
        val w = 1000; val h = 500
        // free corner drag far out → clamped to the image
        val r1 = CropMath.drag(NRect.FULL, Handle.BR, 0.5f, 0.5f, null, w, h); assertEquals(NRect.FULL, r1)
        val r2 = CropMath.drag(NRect.FULL, Handle.TL, 0.2f, 0.1f, null, w, h); assertEquals(0.2f, r2.l, 1e-4f); assertEquals(0.1f, r2.t, 1e-4f); assertEquals(1f, r2.r, 1e-4f)
        // can't invert: dragging the left edge past the right stops at the minimum size
        val r3 = CropMath.drag(NRect.FULL, Handle.L, 2f, 0f, null, w, h); assertTrue(r3.w > 0f && inside(r3))
        assertEquals(CropMath.MIN * 500 / 1000, r3.w, 1e-3f)
        // locked 1:1 corner drags keep the ratio and stay inside, from any start
        var r = CropMath.fitAspect(1f, w, h)
        for ((hd, d) in listOf(Handle.BR to (0.3f to 0.3f), Handle.TL to (-0.5f to -0.2f), Handle.TR to (0.4f to -0.4f), Handle.BL to (-0.05f to 0.6f), Handle.R to (0.2f to 0f), Handle.B to (0f to 0.3f), Handle.T to (0f to 0.1f))) {
            r = CropMath.drag(r, hd, d.first, d.second, 1f, w, h)
            assertTrue("$hd $r", inside(r)); assertEquals("$hd", 1f, ratioPx(r, w, h), 2e-3f)
        }
        // move keeps size and stays in bounds
        val m = CropMath.drag(NRect(0.1f, 0.1f, 0.4f, 0.5f), Handle.MOVE, 5f, -5f, null, w, h)
        assertArrayEquals(floatArrayOf(0.7f, 0f, 1f, 0.4f), floatArrayOf(m.l, m.t, m.r, m.b), 1e-5f)
    }

    @Test fun cropHitAndPixels() {
        val r = NRect(0.2f, 0.2f, 0.8f, 0.8f)
        assertEquals(Handle.TL, CropMath.hit(r, 0.21f, 0.19f, 1000, 1000))
        assertEquals(Handle.BR, CropMath.hit(r, 0.79f, 0.82f, 1000, 1000))
        assertEquals(Handle.R, CropMath.hit(r, 0.8f, 0.5f, 1000, 1000))
        assertEquals(Handle.MOVE, CropMath.hit(r, 0.5f, 0.5f, 1000, 1000))
        assertEquals(null, CropMath.hit(r, 0.02f, 0.5f, 1000, 1000))
        assertArrayEquals(intArrayOf(0, 0, 100, 50), CropMath.pixels(NRect.FULL, 100, 50))
        val p = CropMath.pixels(NRect(0.999f, 0.999f, 1f, 1f), 100, 50); assertTrue(p[0] + p[2] <= 100 && p[1] + p[3] <= 50 && p[2] >= 1 && p[3] >= 1)
    }

    @Test fun rotateAndFlipMapTheCrop() {
        val c = NRect(0.1f, 0.2f, 0.5f, 0.4f)
        // four clockwise turns = identity; cw then ccw = identity
        var r = c; repeat(4) { r = CropMath.rotate90(r, true) }
        assertEquals(c.l, r.l, 1e-5f); assertEquals(c.b, r.b, 1e-5f)
        val back = CropMath.rotate90(CropMath.rotate90(c, true), false); assertEquals(c.t, back.t, 1e-5f); assertEquals(c.r, back.r, 1e-5f)
        // top-left region goes to the top-right after a clockwise turn
        val cw = CropMath.rotate90(NRect(0f, 0f, 0.2f, 0.1f), true); assertEquals(0.9f, cw.l, 1e-5f); assertEquals(0f, cw.t, 1e-5f)
        assertEquals(NRect(0.5f, 0.2f, 0.9f, 0.4f).r, CropMath.flipH(c).r, 1e-5f)
        // a state with one mirror turns the stored rotation the other way so the picture turns the way you tapped
        val s = PhotoEditState().mirror(true).turn(cw = true); assertEquals(270, s.rotation)
        assertEquals(90, PhotoEditState().turn(cw = true).rotation)
        assertEquals(90, PhotoEditState().mirror(true).mirror(false).turn(cw = true).rotation)
    }

    @Test fun straightenCoverScale() {
        assertEquals(1f, StraightenMath.coverScale(1000, 800, 0f), 1e-5f)
        val k = StraightenMath.coverScale(1000, 1000, 45f); assertEquals(1.4142f, k, 1e-3f)
        assertEquals(StraightenMath.coverScale(1600, 900, 10f), StraightenMath.coverScale(1600, 900, -10f), 1e-6f)
        assertTrue(StraightenMath.coverScale(1600, 900, 10f) > 1f)
    }

    @Test fun fitFramesAndBudget() {
        assertArrayEquals(floatArrayOf(0f, 25f, 100f, 50f), fitRect(200f, 100f, 100f, 100f), 1e-4f)
        assertArrayEquals(floatArrayOf(25f, 0f, 50f, 100f), fitRect(100f, 200f, 100f, 100f), 1e-4f)
        val none = FrameMath.layout(FrameStyle.NONE, 400, 300); assertEquals(400, none.outW); assertEquals(0, none.left)
        val pol = FrameMath.layout(FrameStyle.POLAROID, 400, 300)
        assertTrue(pol.outH - 300 - pol.top > pol.top * 3)      // big bottom margin
        assertEquals(pol.outW, 400 + 2 * pol.left)
        assertTrue(FrameMath.layout(FrameStyle.ROUNDED, 400, 300).corner > 0f)
        assertEquals(4096, RenderBudget.maxSide(2_000_000_000L, 6000, 4000))
        val small = RenderBudget.maxSide(100L * 1024 * 1024, 6000, 4000); assertTrue(small in 1024..4096)
        // budget: side² · (short/long) · 4 bytes · copies ≤ available
        val px = small.toLong() * (small * 4000L / 6000L); assertTrue(px * 4 * 6 <= 100L * 1024 * 1024)
        assertEquals(800, RenderBudget.maxSide(2_000_000_000L, 800, 600, floor = 512))
    }

    // ── text boxes ──
    @Test fun textBoxMath() {
        val (w, h) = TextBoxMath.box(listOf(100f, 60f), 20f)
        assertEquals(110f, w, 1e-4f); assertEquals(50f, h, 1e-4f)
        assertEquals(5f + 20f + 15f, TextBoxMath.baseline(1, 20f, 15f), 1e-4f)
        val (ew, eh) = TextBoxMath.box(emptyList(), 20f); assertEquals(10f, ew, 1e-4f); assertEquals(30f, eh, 1e-4f)
    }

    @Test fun boxTransformGestureAndHit() {
        val t = BoxTransform(cx = 0.5f, cy = 0.5f, size = 0.1f)
        val moved = t.gesture(100f, -50f, 2f, 30f, 1000f, 500f)
        assertEquals(0.6f, moved.cx, 1e-5f); assertEquals(0.4f, moved.cy, 1e-5f); assertEquals(0.2f, moved.size, 1e-5f); assertEquals(30f, moved.rotation, 1e-5f)
        // clamped to the photo and to sane sizes; rotation wraps
        val far = t.gesture(1e6f, 1e6f, 1000f, -400f, 1000f, 500f)
        assertEquals(1f, far.cx, 1e-6f); assertEquals(1f, far.cy, 1e-6f); assertEquals(0.8f, far.size, 1e-6f); assertEquals(320f, far.rotation, 1e-4f)
        assertEquals(300f, t.fontPx(4000, 3000), 1e-3f)
        // hit test on a 200×40 box at the centre of a 1000×500 photo
        assertTrue(t.hit(590f, 260f, 200f, 40f, 1000f, 500f, slop = 0f))
        assertFalse(t.hit(500f, 300f, 200f, 40f, 1000f, 500f, slop = 0f))
        // rotated 90°: the box is now tall
        val r = t.copy(rotation = 90f)
        assertTrue(r.hit(500f, 340f, 200f, 40f, 1000f, 500f, slop = 0f)); assertFalse(r.hit(590f, 250f, 200f, 40f, 1000f, 500f, slop = 0f))
    }

    // ── undo / redo + state ──
    @Test fun undoRedoStack() {
        val u = UndoStack(0, limit = 3)
        assertFalse(u.canUndo); assertEquals(0, u.undo())
        assertTrue(u.push(1)); assertFalse(u.push(1)); u.push(2); u.push(3)
        assertEquals(2, u.undo()); assertEquals(1, u.undo()); assertTrue(u.canRedo)
        assertEquals(2, u.redo())
        u.push(7); assertFalse("new step clears redo", u.canRedo)
        u.push(8); u.push(9); u.push(10)
        assertEquals(3, u.undoCount)      // bounded
        assertEquals(9, u.undo()); assertEquals(8, u.undo()); assertEquals(7, u.undo()); assertEquals(7, u.undo())
        u.reset(42); assertFalse(u.canUndo); assertFalse(u.canRedo); assertEquals(42, u.present)
    }

    @Test fun editStateHistoryWithLayers() {
        val u = UndoStack(PhotoEditState())
        val a = TextLayer(1, "Hello")
        u.push(u.present.withLayer(a))
        u.push(u.present.replaceLayer(a.copy(text = "Hi", t = a.t.copy(cx = 0.2f))))
        u.push(u.present.withLayer(TextLayer(2, "🔥", sticker = true)).bringToFront(1))
        assertEquals(listOf(2L, 1L), u.present.layers.map { it.id })
        assertEquals("Hi", (u.undo().layers.single() as TextLayer).text)
        assertEquals("Hello", (u.undo().layers.single() as TextLayer).text)
        assertTrue(u.undo().isUntouched)
        assertEquals(1, u.redo().layers.size)
        assertTrue(u.present.removeLayer(1).layers.isEmpty())
        assertTrue(PhotoEditState(bg = com.ghostsensei.drive.edit.photo.BgMode.Transparent).needsPng)
        assertFalse(PhotoEditState(bg = com.ghostsensei.drive.edit.photo.BgMode.Solid(-1)).needsPng)
    }
}
