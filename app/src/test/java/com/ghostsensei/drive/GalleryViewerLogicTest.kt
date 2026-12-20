package com.ghostsensei.drive

import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.viewer.gallery.GalleryImages
import com.ghostsensei.drive.viewer.gallery.GalleryMath
import com.ghostsensei.drive.viewer.gallery.TrashUndo
import com.ghostsensei.drive.viewer.gallery.Vec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryViewerLogicTest {
    private val box = Vec(1080f, 2160f)
    private fun near(a: Float, b: Float) = assertEquals(b, a, 0.5f)

    @Test fun fitLandscapeAndPortrait() {
        val land = GalleryMath.fitSize(4000, 3000, 1080f, 2160f)
        near(land.x, 1080f); near(land.y, 810f)
        val port = GalleryMath.fitSize(1000, 4000, 1080f, 2160f)
        near(port.x, 540f); near(port.y, 2160f)
        // unknown size → fills the box, no crash
        assertEquals(Vec(1080f, 2160f), GalleryMath.fitSize(0, 0, 1080f, 2160f))
    }

    @Test fun noPanAtOneX() {
        val fit = GalleryMath.fitSize(4000, 3000, box.x, box.y)
        assertEquals(Vec.Zero, GalleryMath.maxOffset(fit, box, 1f))
        assertEquals(Vec.Zero, GalleryMath.clampOffset(Vec(300f, -500f), fit, box, 1f))
    }

    @Test fun panClampedToEdges() {
        val fit = GalleryMath.fitSize(4000, 3000, box.x, box.y) // 1080 x 810
        val m = GalleryMath.maxOffset(fit, box, 3f) // 3240x2430 in 1080x2160 → 1080, 135
        near(m.x, 1080f); near(m.y, 135f)
        val c = GalleryMath.clampOffset(Vec(5000f, -5000f), fit, box, 3f)
        near(c.x, 1080f); near(c.y, -135f)
    }

    @Test fun zoomKeepsFocusPointStill() {
        val fit = GalleryMath.fitSize(4000, 3000, box.x, box.y)
        val focus = Vec(200f, 0f) // y can't move: the zoomed photo is still shorter than the screen
        val o = GalleryMath.zoomAround(Vec.Zero, 1f, 2f, focus, Vec.Zero, fit, box)
        // content point under focus: v = (focus - o0)/s0 = focus; after: screen = v*s1 + o1 must equal focus
        near(focus.x * 2f + o.x, focus.x); near(focus.y * 2f + o.y, focus.y)
        // zooming back to 1x recentres
        assertEquals(Vec.Zero, GalleryMath.zoomAround(o, 2f, 1f, focus, Vec.Zero, fit, box))
    }

    @Test fun doubleTapZoomsAtTapThenResets() {
        val fit = GalleryMath.fitSize(4000, 3000, box.x, box.y)
        val (s, o) = GalleryMath.doubleTap(1f, Vec.Zero, Vec(100f, 0f), fit, box)
        assertEquals(GalleryMath.doubleTapScale(fit, box), s, 0.001f)
        assertTrue(s >= GalleryMath.DOUBLE_TAP_SCALE)
        near(100f * s + o.x, 100f); near(o.y, 0f)
        val (s2, o2) = GalleryMath.doubleTap(s, o, Vec(0f, 0f), fit, box)
        assertEquals(1f, s2, 0.001f); assertEquals(Vec.Zero, o2)
    }

    @Test fun doubleTapNearCornerIsClamped() {
        val fit = GalleryMath.fitSize(4000, 3000, box.x, box.y)
        val (s, o) = GalleryMath.doubleTap(1f, Vec.Zero, Vec(540f, 1000f), fit, box) // tap far below the photo
        val m = GalleryMath.maxOffset(fit, box, s)
        assertTrue(kotlin.math.abs(o.x) <= m.x + 0.01f && kotlin.math.abs(o.y) <= m.y + 0.01f)
    }

    @Test fun scaleClamp() {
        assertEquals(1f, GalleryMath.clampScale(0.3f), 0f)
        assertEquals(GalleryMath.MAX_SCALE, GalleryMath.clampScale(50f), 0f)
        assertEquals(1f, GalleryMath.clampScale(Float.NaN), 0f)
    }

    @Test fun swipeDownToClose() {
        val h = 2000f
        assertFalse(GalleryMath.shouldDismiss(100f, 0f, h))
        assertTrue(GalleryMath.shouldDismiss(450f, 0f, h))
        assertTrue(GalleryMath.shouldDismiss(-450f, 0f, h)) // up works too
        assertTrue(GalleryMath.shouldDismiss(80f, 3000f, h)) // fling
        assertFalse(GalleryMath.shouldDismiss(80f, -3000f, h)) // fling against the drag
        assertFalse(GalleryMath.shouldDismiss(500f, 0f, 0f))
        assertEquals(0f, GalleryMath.dismissProgress(0f, h), 0f)
        assertEquals(1f, GalleryMath.dismissProgress(5000f, h), 0f)
        assertEquals(0.8f, GalleryMath.dismissScale(1f), 0.0001f)
    }

    @Test fun startAndNeighbours() {
        assertEquals(2, GalleryMath.startIndex(listOf(10L, 11L, 12L), 12L))
        assertEquals(0, GalleryMath.startIndex(listOf(10L, 11L), 99L))
        assertEquals(listOf(1), GalleryMath.neighbours(0, 3))
        assertEquals(listOf(0, 2), GalleryMath.neighbours(1, 3))
        assertEquals(emptyList<Int>(), GalleryMath.neighbours(0, 1))
        assertEquals("3 / 12", GalleryMath.counter(2, 12))
        assertEquals("", GalleryMath.counter(0, 0))
    }

    @Test fun pageAfterDelete() {
        assertEquals(2, GalleryMath.indexAfterRemoval(5, 2, 2)) // next photo slides in
        assertEquals(3, GalleryMath.indexAfterRemoval(5, 4, 4)) // last one → previous
        assertEquals(1, GalleryMath.indexAfterRemoval(5, 0, 2)) // removed before current
        assertEquals(1, GalleryMath.indexAfterRemoval(5, 3, 1)) // removed after current
        assertEquals(-1, GalleryMath.indexAfterRemoval(1, 0, 0)) // nothing left → close
    }

    @Test fun trashUndoOnce() {
        val u = TrashUndo<String>()
        assertNull(u.undo())
        u.trashed("a.jpg", 3, "f1")
        val e = u.undo()!!
        assertEquals("a.jpg", e.item); assertEquals(3, e.index); assertEquals("f1", e.fromFolderId)
        assertNull(u.undo()) // only once
        u.trashed("b.jpg", 0, null); u.expire()
        assertNull(u.undo())
        // a second delete replaces the first (its snackbar is gone)
        u.trashed("c", 1, null); u.trashed("d", 2, "x")
        assertEquals("d", u.undo()!!.item)
    }

    @Test fun undoRestoresAtSamePlace() {
        val list = listOf("a", "c", "d")
        val e = TrashUndo<String>().trashed("b", 1, null)
        assertEquals(listOf("a", "b", "c", "d"), TrashUndo.restoreInto(list, e))
        val far = TrashUndo<String>().trashed("z", 99, null)
        assertEquals(listOf("a", "c", "d", "z"), TrashUndo.restoreInto(list, far))
    }

    @Test fun sampleSizeForBigPhotos() {
        assertEquals(1, GalleryMath.sampleSize(2000, 1500, 2560))
        assertEquals(2, GalleryMath.sampleSize(6000, 4000, 2560))
        assertEquals(4, GalleryMath.sampleSize(12000, 9000, 2560))
        assertEquals(1, GalleryMath.sampleSize(0, 0, 2560))
    }

    @Test fun folderPathForDetails() {
        val fs = listOf(
            FolderEntity("a", "Photos", null, 0),
            FolderEntity("b", "Trip", "a", 0),
            FolderEntity("c", "Goa", "b", 0),
            FolderEntity("x", "Loop1", "y", 0),
            FolderEntity("y", "Loop2", "x", 0),
        )
        assertEquals("My Drive", GalleryImages.folderPath(null, fs))
        assertEquals("My Drive / Photos / Trip / Goa", GalleryImages.folderPath("c", fs))
        assertEquals("My Drive", GalleryImages.folderPath("missing", fs))
        assertTrue(GalleryImages.folderPath("x", fs).startsWith("My Drive / ")) // a cycle doesn't hang
    }
}
