package com.ghostsensei.drive

import com.ghostsensei.drive.viewer.ZoomMath
import com.ghostsensei.drive.viewer.gallery.GalleryMath
import com.ghostsensei.drive.viewer.gallery.Vec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** v2.9.17: pinch / double-tap zoom lands exactly at the finger spot (gallery + PDF viewer maths). */
class ZoomFocusV2917Test {
    private fun near(exp: Float, act: Float, eps: Float = 0.5f) = assertEquals(exp, act, eps)

    @Test fun focalKeepsTheContentPointUnderTheFinger() {
        for ((o0, s0, s1, f) in listOf(listOf(0f, 1f, 2.5f, 300f), listOf(-120f, 2f, 4f, 50f), listOf(-900f, 3f, 1.5f, 700f))) {
            val c = ZoomMath.contentAt(f, o0, s0)
            val o1 = ZoomMath.focal(o0, s0, s1, f)
            near(f, ZoomMath.screenOf(c, o1, s1), 0.01f)
        }
    }

    @Test fun clampEdgeNeverShowsEmptySpace() {
        assertEquals(0f, ZoomMath.clampEdge(250f, 1f, 1000f), 0f)
        assertEquals(0f, ZoomMath.clampEdge(-250f, 1f, 1000f), 0f)
        near(-1500f, ZoomMath.clampEdge(-9999f, 2.5f, 1000f))
        assertEquals(0f, ZoomMath.clampEdge(40f, 2.5f, 1000f), 0f)
        near(-300f, ZoomMath.clampEdge(-300f, 2.5f, 1000f))
        near(300f, ZoomMath.clampCentered(900f, 2f, 800f, 1000f))
        assertEquals(1f, ZoomMath.clampScale(0.2f), 0f); assertEquals(5f, ZoomMath.clampScale(30f), 0f); assertEquals(1f, ZoomMath.clampScale(Float.NaN), 0f)
    }

    @Test fun doubleTapAnimationKeepsTheTappedSpotPinnedAndEndsExactly() {
        val f = 640f; val s0 = 1f; val o0 = 0f; val s1 = 2.5f
        val o1 = ZoomMath.focal(o0, s0, s1, f)
        val c = ZoomMath.contentAt(f, o0, s0)
        var lastS = s0
        for (i in 0..25) {
            val t = ZoomMath.ease(i / 25f)
            val (s, o) = ZoomMath.animFrame(s0, o0, s1, o1, f, t)
            near(f, ZoomMath.screenOf(c, o, s), 0.01f)         // no drift during the animation
            assertTrue("scale grows smoothly", s >= lastS - 1e-4f && s - lastS < 0.25f); lastS = s
        }
        val (sEnd, oEnd) = ZoomMath.animFrame(s0, o0, s1, o1, f, 1f)
        assertEquals(s1, sEnd, 1e-4f); assertEquals(o1, oEnd, 1e-3f)
        // with an edge correction it still ends exactly on the clamped target, with no jump between frames
        val oClamped = o1 + 200f
        var prev = ZoomMath.animFrame(s0, o0, s1, oClamped, f, 0f).second
        for (i in 1..25) { val o = ZoomMath.animFrame(s0, o0, s1, oClamped, f, ZoomMath.ease(i / 25f)).second; assertTrue(abs(o - prev) < 200f); prev = o }
        near(oClamped, prev, 0.01f)
    }

    @Test fun easeIsSmoothAndBounded() {
        assertEquals(0f, ZoomMath.ease(0f), 0f); assertEquals(1f, ZoomMath.ease(1f), 0f); assertEquals(0.5f, ZoomMath.ease(0.5f), 1e-4f)
        assertEquals(1f, ZoomMath.ease(3f), 0f)
    }

    // ───────── gallery ─────────

    @Test fun galleryPinchKeepsMidpointUnderFingersEvenNearThePhotoTop() {
        val box = Vec(1080f, 2160f)
        val fit = GalleryMath.fitSize(4000, 3000, box.x, box.y) // wide photo on a tall phone: 1080 x 810
        val focus = Vec(-300f, -350f)                             // near the top-left of the photo (from box centre)
        var s = 1f; var o = Vec.Zero
        val content = Vec((focus.x - o.x) / s, (focus.y - o.y) / s)
        repeat(20) { val ns = GalleryMath.clampScale(s * 1.06f); o = GalleryMath.zoomAroundFree(o, s, ns, focus, Vec.Zero); s = ns }
        near(focus.x, content.x * s + o.x, 0.05f); near(focus.y, content.y * s + o.y, 0.05f)
        // the old clamped step pulled y back to the middle at this scale; release settles inside the edges
        val (ss, so) = GalleryMath.settle(s, o, fit, box)
        assertEquals(s, ss, 1e-4f)
        val m = GalleryMath.maxOffset(fit, box, ss)
        assertTrue(abs(so.x) <= m.x + 0.01f && abs(so.y) <= m.y + 0.01f)
        // pinching back under ~1x settles to exactly 1x, centred
        assertEquals(1f to Vec.Zero, GalleryMath.settle(1.01f, Vec(30f, -20f), fit, box))
    }

    @Test fun galleryDoubleTapOnWidePhotoKeepsTappedSpot() {
        val box = Vec(1080f, 2160f)
        val fit = GalleryMath.fitSize(4000, 3000, box.x, box.y)
        val tap = Vec(200f, -100f)                                // above the centre line, inside the photo
        val (s, o) = GalleryMath.doubleTap(1f, Vec.Zero, tap, fit, box)
        assertTrue(s in GalleryMath.DOUBLE_TAP_SCALE..GalleryMath.MAX_SCALE)
        near(tap.x, tap.x * s + o.x); near(tap.y, tap.y * s + o.y) // the tapped spot is still under the finger (y too, not snapped to centre)
        assertEquals(1f to Vec.Zero, GalleryMath.doubleTap(s, o, tap, fit, box)) // next double-tap: back to 1x
        assertEquals(5f, GalleryMath.MAX_SCALE, 0f)
    }

    // ───────── PDF (list scroll + top-left layer) ─────────

    /** A fake LazyColumn: [pos] in layout px, 0..[max]. */
    private class FakeList(var pos: Float, val max: Float) {
        fun scrollBy(d: Float): Float { val n = (pos + d).coerceIn(0f, max); val got = n - pos; pos = n; return got }
    }

    /** Absolute content y under screen y. */
    private fun contentY(list: FakeList, ty: Float, s: Float, y: Float) = list.pos + (y - ty) / s

    @Test fun pdfPinchZoomsAtTheFingersInTheMiddleOfTheDocument() {
        val w = 1080f; val h = 2000f
        val list = FakeList(5000f, 40000f)
        var s = 1f; var tx = 0f; var ty = 0f
        val fx = 800f; val fy = 1500f
        val cx = (fx - tx) / s; val cy = contentY(list, ty, s, fy)
        repeat(15) {
            val ns = ZoomMath.clampScale(s * 1.08f)
            tx = ZoomMath.pdfHorizontal(tx, s, ns, fx, 0f, w)
            ty = ZoomMath.pdfVertical(ty, s, ns, fy, 0f, h, list::scrollBy)
            s = ns
        }
        assertTrue(s > 2.5f)
        near(fx, cx * s + tx, 0.05f)                         // x: same page column under the finger
        near(cy, contentY(list, ty, s, fy), 0.05f)           // y: same line of text under the finger
        assertEquals(0f, ty, 0f)                             // mid-document the list scroll did all the vertical work
    }

    @Test fun pdfDoubleTapAtTheTopAndAtTheEnd() {
        val w = 1080f; val h = 2000f
        // top of the document, tap low on the screen: list scrolls forward so the tapped line stays put
        val top = FakeList(0f, 30000f)
        val c = contentY(top, 0f, 1f, 1800f)
        var s = 1f; var ty = 0f; var tx = 0f
        for (i in 1..15) { val v = ZoomMath.lerp(1f, 2.5f, ZoomMath.ease(i / 15f)); tx = ZoomMath.pdfHorizontal(tx, s, v, 100f, 0f, w); ty = ZoomMath.pdfVertical(ty, s, v, 1800f, 0f, h, top::scrollBy); s = v }
        near(c, contentY(top, ty, s, 1800f), 0.05f)
        near(100f, (100f - tx) / s, 0.05f)          // x: same column under the finger
        assertTrue(tx <= 0f)                                 // left edge clamp: never empty space left of the page
        // end of the document, tap low: the list can't scroll further, the layer moves up instead (bottom stays reachable)
        val end = FakeList(30000f, 30000f)
        val ce = contentY(end, 0f, 1f, 1900f)
        s = 1f; ty = 0f
        for (i in 1..15) { val v = ZoomMath.lerp(1f, 2.5f, ZoomMath.ease(i / 15f)); ty = ZoomMath.pdfVertical(ty, s, v, 1900f, 0f, h, end::scrollBy); s = v }
        near(ce, contentY(end, ty, s, 1900f), 0.05f)
        assertTrue(ty < 0f && ty >= h - h * s - 0.01f)
        // zoom back out (next double-tap) → 1x with no translation left
        for (i in 1..15) { val v = ZoomMath.lerp(2.5f, 1f, ZoomMath.ease(i / 15f)); ty = ZoomMath.pdfVertical(ty, s, v, 1900f, 0f, h, end::scrollBy); s = v }
        assertEquals(1f, s, 1e-4f); assertEquals(0f, ty, 0.01f)
    }

    @Test fun pdfPanIsClampedAtTheTop() {
        val h = 2000f
        val list = FakeList(0f, 30000f)
        val ty = ZoomMath.pdfVertical(0f, 2f, 2f, 0f, 600f, h, list::scrollBy) // drag down at the very top
        assertEquals(0f, ty, 0f); assertEquals(0f, list.pos, 0f)
        val ty2 = ZoomMath.pdfVertical(0f, 2f, 2f, 0f, -600f, h, list::scrollBy) // drag up → scrolls 300 layout px
        assertEquals(0f, ty2, 0f); near(300f, list.pos, 0.01f)
        near(0f, ZoomMath.pdfHorizontal(0f, 2f, 2f, 0f, 500f, 1080f)); near(-1080f, ZoomMath.pdfHorizontal(0f, 2f, 2f, 0f, -5000f, 1080f))
    }
}
