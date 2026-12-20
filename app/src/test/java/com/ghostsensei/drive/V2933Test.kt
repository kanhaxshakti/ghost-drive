package com.ghostsensei.drive

import com.ghostsensei.drive.core.PremiumGate
import com.ghostsensei.drive.data.PlaylistMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.33 (Kanha): playlists inside Ghost Drive, the premium gate in front of the AI edits. */
class V2933Test {
    @Test fun playlistNameIsTrimmedAndCapped() {
        assertEquals("Movies", PlaylistMath.cleanName("  Movies  "))
        assertNull(PlaylistMath.cleanName("   "))
        assertEquals(60, PlaylistMath.cleanName("x".repeat(100))!!.length)
    }

    @Test fun addingAVideoTwiceKeepsOneCopyAtTheEnd() {
        val a = PlaylistMath.add(listOf(1L, 2L), 3L)
        assertEquals(listOf(1L, 2L, 3L), a)
        assertEquals(listOf(1L, 2L, 3L), PlaylistMath.add(a, 2L))
    }

    @Test fun removingAVideoLeavesTheOthersInOrder() {
        assertEquals(listOf(1L, 3L), PlaylistMath.remove(listOf(1L, 2L, 3L), 2L))
        assertEquals(listOf(1L), PlaylistMath.remove(listOf(1L), 9L))
    }

    @Test fun aiEditsGateIsOpenWithoutAPurchaseHook() {
        assertTrue(PremiumGate.aiEditsUnlocked())
        PremiumGate.entitled = { false }
        assertFalse(PremiumGate.aiEditsUnlocked())
        PremiumGate.entitled = { throw IllegalStateException("x") }
        assertFalse(PremiumGate.aiEditsUnlocked())
        PremiumGate.entitled = { true }
    }
}
