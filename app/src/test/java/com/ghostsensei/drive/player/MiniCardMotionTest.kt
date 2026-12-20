package com.ghostsensei.drive.player

import org.junit.Assert.assertEquals
import org.junit.Test

class MiniCardMotionTest {
    @Test fun canMoveLeftAndUpFromDefaultAnchor() {
        assertEquals(-80f to -120f, MiniCardMotion.clamp(-80f, -120f, 400f, 800f, 172f, 120f, 12f, 164f))
    }
    @Test fun clampsToAllVisibleBounds() {
        assertEquals(-204f to -504f, MiniCardMotion.clamp(-9999f, -9999f, 400f, 800f, 172f, 120f, 12f, 164f))
        assertEquals(0f to 152f, MiniCardMotion.clamp(9999f, 9999f, 400f, 800f, 172f, 120f, 12f, 164f))
    }
    @Test fun smallOrRotatedContainerNeverHasInvertedClampRange() {
        assertEquals(0f to 0f, MiniCardMotion.clamp(-30f, -40f, 100f, 100f, 172f, 120f, 12f, 164f))
    }
}
