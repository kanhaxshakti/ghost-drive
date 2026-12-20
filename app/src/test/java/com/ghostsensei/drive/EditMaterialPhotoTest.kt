package com.ghostsensei.drive

import com.ghostsensei.drive.edit.photo.CollageMath
import com.ghostsensei.drive.edit.photo.ColorMath
import com.ghostsensei.drive.edit.photo.FrameMath
import com.ghostsensei.drive.edit.photo.FrameStyle
import com.ghostsensei.drive.edit.photo.MemeMath
import com.ghostsensei.drive.edit.photo.NRect
import com.ghostsensei.drive.edit.photo.PhotoFilter
import com.ghostsensei.drive.edit.photo.ShapeKind
import com.ghostsensei.drive.edit.photo.StickerCatalog
import com.ghostsensei.drive.edit.photo.StraightenDialMath
import com.ghostsensei.drive.edit.photo.TextLayer
import com.ghostsensei.drive.edit.photo.TurnAnimMath
import com.ghostsensei.drive.edit.photo.WatermarkMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.7 editing material: pure logic. */
class EditMaterialPhotoTest {
    @Test fun straightenDialSnapsTicksAndLabels() {
        assertEquals(0f, StraightenDialMath.snap(0.7f), 0f)
        assertEquals(0f, StraightenDialMath.snap(-0.9f), 0f)
        assertEquals(12.5f, StraightenDialMath.snap(12.4f), 0f)
        assertEquals(45f, StraightenDialMath.snap(80f), 0f)
        assertEquals(-45f, StraightenDialMath.snap(-80f), 0f)
        assertTrue(StraightenDialMath.crossedTick(14.5f, 15f))
        assertTrue(StraightenDialMath.crossedTick(14f, 16f))
        assertTrue(StraightenDialMath.crossedTick(2f, 0f))
        assertTrue(StraightenDialMath.crossedTick(0.5f, -1f))
        assertFalse(StraightenDialMath.crossedTick(3f, 4f))
        assertFalse(StraightenDialMath.crossedTick(5f, 5f))
        // finger right = angle down
        assertTrue(StraightenDialMath.dragTo(0f, 70f, 7f) < 0f)
        assertEquals(-10f, StraightenDialMath.dragTo(0f, 70f, 7f), 1e-4f)
        assertEquals("0°", StraightenDialMath.label(0f))
        assertEquals("+12.5°", StraightenDialMath.label(12.5f))
        assertEquals("−3.0°", StraightenDialMath.label(-3f))
    }

    @Test fun turnAnimationScalesToTheTurnedFit() {
        // a 400×200 photo shown in a 400×300 box; turned (200×400) it must shrink to 300 tall → ×0.75 at 90°
        assertEquals(1f, TurnAnimMath.turnScale(400f, 200f, 400f, 300f, 0f), 1e-4f)
        assertEquals(0.75f, TurnAnimMath.turnScale(400f, 200f, 400f, 300f, 90f), 1e-4f)
        assertEquals(0.75f, TurnAnimMath.turnScale(400f, 200f, 400f, 300f, -90f), 1e-4f)
        assertEquals(0.875f, TurnAnimMath.turnScale(400f, 200f, 400f, 300f, 45f), 1e-4f)
        assertEquals(1f, TurnAnimMath.turnScale(400f, 200f, 400f, 400f, 90f), 1e-4f)   // square box: fits either way
        val r = TurnAnimMath.lerp(NRect(0f, 0f, 1f, 1f), NRect(0.2f, 0.2f, 0.8f, 0.6f), 0.5f)
        assertEquals(0.1f, r.l, 1e-5f); assertEquals(0.8f, r.b, 1e-5f)
    }

    @Test fun watermarkNineGrid() {
        val (x0, y0) = WatermarkMath.centre(0, 0.2f, 0.1f, 0.03f)
        assertEquals(0.13f, x0, 1e-5f); assertEquals(0.08f, y0, 1e-5f)
        val (x4, y4) = WatermarkMath.centre(4, 0.2f, 0.1f); assertEquals(0.5f, x4, 0f); assertEquals(0.5f, y4, 0f)
        val (x8, y8) = WatermarkMath.centre(8, 0.2f, 0.1f, 0.03f)
        assertEquals(0.87f, x8, 1e-5f); assertEquals(0.92f, y8, 1e-5f)
        // out-of-range cells clamp; a huge box stays inside 0..1
        val (xa, ya) = WatermarkMath.centre(99, 3f, 3f); assertTrue(xa in 0f..1f && ya in 0f..1f)
    }

    @Test fun collageLayoutsCoverEveryCount() {
        for (n in 2..9) {
            val ls = CollageMath.layouts(n)
            assertTrue("layouts for $n", ls.size >= 3)
            for (l in ls) {
                assertEquals("cells for $n", n, l.size)
                var area = 0f
                for (c in l) { assertTrue(c.l >= 0f && c.t >= 0f && c.r <= 1.0001f && c.b <= 1.0001f && c.w > 0f && c.h > 0f); area += c.w * c.h }
                assertEquals("area for $n", 1f, area, 1e-3f)
            }
        }
        // spacing: edges get a full gap, inner sides half
        val px = CollageMath.cellPx(CollageMath.Cell(0f, 0f, 0.5f, 1f), 1000, 500, 20f)
        assertEquals(20f, px[0], 0f); assertEquals(20f, px[1], 0f); assertEquals(490f, px[2], 0f); assertEquals(480f, px[3], 0f)
        // centre-crop to fill
        val cov = CollageMath.cover(400, 200, 100f, 100f)
        assertEquals(100, cov[0]); assertEquals(0, cov[1]); assertEquals(200, cov[2]); assertEquals(200, cov[3])
        assertEquals(2048 to 1152, CollageMath.canvas(16f / 9f))
        assertEquals(1638 to 2048, CollageMath.canvas(0.8f))
    }

    @Test fun newFiltersBehave() {
        listOf(PhotoFilter.BW_HIGH, PhotoFilter.BW_SOFT, PhotoFilter.MONO, PhotoFilter.NOIR).forEach { f ->
            val p = ColorMath.applyRgb(f.matrix(), 200, 30, 90); assertEquals(f.name, p[0], p[1]); assertEquals(f.name, p[1], p[2])
        }
        val sep = ColorMath.applyRgb(PhotoFilter.BW_SEPIA.matrix(), 120, 120, 120); assertTrue(sep[0] > sep[2])           // warm brown
        val warm = ColorMath.applyRgb(PhotoFilter.SUNSET.matrix(), 128, 128, 128); assertTrue(warm[0] > warm[2])
        val cool = ColorMath.applyRgb(PhotoFilter.ICE.matrix(), 128, 128, 128); assertTrue(cool[2] > cool[0])
        val pop = ColorMath.applyRgb(PhotoFilter.ANIME_POP.matrix(), 200, 100, 100); val plain = intArrayOf(200, 100, 100)
        assertTrue(pop[0] - pop[1] > plain[0] - plain[1])                                                               // more saturated
        assertTrue(PhotoFilter.entries.size >= 37)
        assertEquals(PhotoFilter.CINEMATIC, PhotoFilter.of("CINEMATIC"))
    }

    @Test fun frameCatalogLayouts() {
        assertTrue(FrameStyle.entries.size >= 16)
        for (f in FrameStyle.entries) {
            val l = FrameMath.layout(f, 400, 300)
            assertTrue(f.name, l.outW >= 400 && l.outH >= 300 && l.left >= 0 && l.top >= 0)
            assertTrue(f.name, l.left + 400 <= l.outW && l.top + 300 <= l.outH)
        }
        assertFalse(FrameStyle.GOLD.usesColor); assertTrue(FrameStyle.NEON.usesColor); assertFalse(FrameStyle.NONE.usesColor)
    }

    @Test fun stickersAndShapes() {
        assertTrue(StickerCatalog.packs.size >= 8)
        StickerCatalog.packs.forEach { assertTrue(it.en, it.items.size >= 12) }
        assertTrue(StickerCatalog.allEmoji.size >= 100)
        assertTrue(StickerCatalog.shapes.size >= 12)
        for (s in ShapeKind.entries) assertEquals(s, ShapeKind.fromText(s.text))
        assertNull(ShapeKind.fromText("🔥")); assertNull(ShapeKind.fromText("§shape:NOPE"))
        assertEquals(ShapeKind.HEART, TextLayer(1, ShapeKind.HEART.text, sticker = true).shape)
        assertNull(TextLayer(1, ShapeKind.HEART.text, sticker = false).shape)
        assertEquals("HELLO WORLD", MemeMath.text("  hello world "))
    }
}
