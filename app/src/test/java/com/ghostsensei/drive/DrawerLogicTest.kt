package com.ghostsensei.drive

import com.ghostsensei.drive.ui.drawer.BinMath
import com.ghostsensei.drive.ui.drawer.DAY_MS
import com.ghostsensei.drive.ui.drawer.RecentMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerLogicTest {
    private val now = 1_800_000_000_000L

    @Test fun binExpiresAfterExactly30Days() {
        val e = mapOf(
            "m:1" to now - 30 * DAY_MS,          // exactly 30 days → expired
            "m:2" to now - 30 * DAY_MS + 1,      // 1 ms short → kept
            "f:abc" to now - 45 * DAY_MS,        // folder, old → expired
            "m:3" to now,                        // just binned
            "m:4" to 0L,                         // bad time → never auto-deleted
        )
        assertEquals(setOf("m:1", "f:abc"), BinMath.expired(e, now).toSet())
        assertEquals(setOf("m:1", "m:2", "f:abc"), BinMath.expired(e, now + 1).toSet())
        assertTrue(BinMath.expired(emptyMap(), now).isEmpty())
    }

    @Test fun binDaysLeft() {
        assertEquals(30, BinMath.daysLeft(now, now))
        assertEquals(30, BinMath.daysLeft(now - 1, now))              // 29.99 days → shows 30
        assertEquals(29, BinMath.daysLeft(now - DAY_MS, now))
        assertEquals(1, BinMath.daysLeft(now - 29 * DAY_MS - 5, now))
        assertEquals(0, BinMath.daysLeft(now - 30 * DAY_MS, now))
        assertEquals(0, BinMath.daysLeft(now - 400 * DAY_MS, now))
    }

    @Test fun binEncodeDecodeRoundTripAndJunk() {
        val m = linkedMapOf("m:12" to 5L, "f:9f1c-uuid" to now)
        assertEquals(m, BinMath.decode(BinMath.encode(m)))
        assertEquals(emptyMap<String, Long>(), BinMath.decode(null))
        assertEquals(emptyMap<String, Long>(), BinMath.decode(""))
        assertEquals(mapOf("m:7" to 3L), BinMath.decode("m:7=3;garbage;x:1=2;m:=4;m:8=notanumber;=5"))
    }

    @Test fun binnedFolderHidesEverythingInside() {
        // root ← A ← B ← C ; D separate
        val parents = mapOf("A" to null, "B" to "A", "C" to "B", "D" to null)
        val hidden = BinMath.hiddenFolders(setOf("f:B", "m:99"), parents)
        assertEquals(setOf("B", "C"), hidden)
        assertTrue(BinMath.isFileHidden(1, "C", setOf("f:B"), hidden))
        assertTrue(BinMath.isFileHidden(99, null, setOf("m:99"), hidden))
        assertFalse(BinMath.isFileHidden(2, "A", setOf("f:B"), hidden))
        assertFalse(BinMath.isFileHidden(3, null, setOf("f:B"), hidden))
        assertTrue(BinMath.hiddenFolders(setOf("m:1"), parents).isEmpty())
    }

    @Test fun hiddenFoldersSurvivesCycles() {
        val parents = mapOf("X" to "Y", "Y" to "X", "Z" to "X")
        assertEquals(setOf("X", "Y", "Z"), BinMath.hiddenFolders(setOf("f:X"), parents))
        assertEquals(emptySet<String>(), BinMath.hiddenFolders(setOf("f:Q"), parents) - "Q")
    }

    @Test fun recentOrderUsesOpenedOrAddedNewestFirst() {
        val items = listOf(
            Triple(1L, 0L, 100L),        // added at 100
            Triple(2L, 500L, 50L),       // opened at 500
            Triple(3L, 0L, 300L),        // added at 300
            Triple(4L, 300L, 10L),       // opened at 300 → tie with 3, newer id wins
        )
        assertEquals(listOf(2L, 4L, 3L, 1L), RecentMath.order(items))
        assertEquals(listOf(2L, 4L), RecentMath.order(items, limit = 2))
        assertTrue(RecentMath.order(emptyList()).isEmpty())
    }

    @Test fun recentBuckets() {
        assertEquals(0, RecentMath.bucket(now - 1000, now))
        assertEquals(1, RecentMath.bucket(now - 2 * DAY_MS, now))
        assertEquals(2, RecentMath.bucket(now - 8 * DAY_MS, now))
    }
}
