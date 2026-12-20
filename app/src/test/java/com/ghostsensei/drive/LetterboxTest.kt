package com.ghostsensei.drive

import com.ghostsensei.drive.player.Letterbox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.7: letterbox bars stay pure black; seek effects are confined to the picture's rectangle. */
class LetterboxTest {
    @Test fun barsArePureBlack() = assertEquals(0xFF000000L, Letterbox.BAR_ARGB)

    @Test fun landscapeVideoOnPortraitPhoneHasBars() {
        // 1080x2340 screen, 16:9 video fitted to the width → 1080x607.5
        val (w, h) = Letterbox.frame(1080f, 2340f, 1080f, 607.5f, 1f, 1f)
        assertEquals(1080f, w, 0.01f); assertEquals(607.5f, h, 0.01f)
        assertTrue(Letterbox.hasBars(1080f, 2340f, w, h))
    }

    @Test fun zoomNeverExceedsScreen() {
        val (w, h) = Letterbox.frame(1080f, 2340f, 1080f, 607.5f, 1f, 3f)
        assertEquals(1080f, w, 0.01f); assertEquals(1822.5f, h, 0.01f)
        val (w2, h2) = Letterbox.frame(1080f, 2340f, 1080f, 607.5f, 1f, 10f)
        assertEquals(2340f, h2, 0.01f); assertFalse(Letterbox.hasBars(1080f, 2340f, w2, h2))
    }
}
