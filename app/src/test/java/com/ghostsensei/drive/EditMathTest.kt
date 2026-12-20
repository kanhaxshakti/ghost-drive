package com.ghostsensei.drive

import com.ghostsensei.drive.edit.EditMath
import com.ghostsensei.drive.edit.VideoSpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditMathTest {
    @Test fun trimAndCutSegments() {
        assertEquals(listOf(0L until 60_000L), EditMath.segments(100_000, VideoSpec(trimEndMs = 60_000)))
        assertEquals(listOf(15_000L until 100_000L), EditMath.segments(100_000, VideoSpec(trimStartMs = 15_000)))
        assertEquals(listOf(0L until 40_000L, 60_000L until 100_000L), EditMath.segments(100_000, VideoSpec(cutStartMs = 40_000, cutEndMs = 60_000)))
        assertEquals(listOf(10_000L until 30_000L, 50_000L until 80_000L),
            EditMath.segments(100_000, VideoSpec(trimStartMs = 10_000, trimEndMs = 80_000, cutStartMs = 30_000, cutEndMs = 50_000)))
        assertTrue(EditMath.segments(100_000, VideoSpec(trimStartMs = 50_000, trimEndMs = 50_050)).isEmpty())
    }

    @Test fun centreCropNdc() {
        // 16:9 → 1:1 keeps the middle 9/16 of the width
        val c = EditMath.cropNdc(1920, 1080, "1:1")
        assertArrayEquals(floatArrayOf(-0.5625f, 0.5625f, -1f, 1f), c, 1e-4f)
        // 16:9 → 9:16
        val v = EditMath.cropNdc(1920, 1080, "9:16")
        assertEquals(0.3164f, v[1], 1e-3f)
        // portrait 9:16 → 16:9 crops height
        val h = EditMath.cropNdc(1080, 1920, "16:9")
        assertArrayEquals(floatArrayOf(-1f, 1f, -0.3164f, 0.3164f), h, 1e-3f)
    }

    @Test fun tilesCoverWithOverlap() {
        assertEquals(listOf(0), EditMath.tiles(100, 128, 8))
        val t = EditMath.tiles(300, 128, 8)
        assertEquals(0, t.first()); assertEquals(300 - 128, t.last())
        // consecutive tiles overlap by at least 2*overlap
        t.zipWithNext().forEach { (a, b) -> assertTrue(a + 128 - b >= 16) }
    }

    @Test fun levelsAndPercentile() {
        val (s, o) = EditMath.levels(20, 220)
        assertEquals(255f / 200f, s, 1e-4f); assertEquals(-20f * s, o, 1e-3f)
        val (s2, _) = EditMath.levels(100, 105)   // never stretches a flat image wildly
        assertEquals(255f / 40f, s2, 1e-4f)
        val hist = IntArray(256).also { it[10] = 50; it[200] = 50 }
        assertEquals(10, EditMath.percentile(hist, 0.01f)); assertEquals(200, EditMath.percentile(hist, 0.99f))
    }
}
