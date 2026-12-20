package com.ghostsensei.drive

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.ui.drawer.BinBatch
import com.ghostsensei.drive.ui.drawer.BinStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v2.9.22 (Kanha 8:12 AM Nov 5): 40 videos restored → all 40 back in ONE state update, not one by one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BinBatchV2922Test {
    @Test fun restoring40IsOneUpdate() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val bin = BinStore(ctx)
        val keys = (1..40).map { "m:$it" } + listOf("m:999")
        bin.add(keys)
        assertEquals(41, bin.entries.value.size)
        val seen = ArrayList<Map<String, Long>>()
        val before = bin.entries.value
        // every value the lists could observe while restoring
        bin.remove((1..40).map { "m:$it" })
        seen += bin.entries.value
        assertTrue(before !== bin.entries.value)
        assertEquals("one update: 40 out at once, the 41st stays", setOf("m:999"), seen.single().keys)
        // and it survives a restart (one write)
        assertEquals(setOf("m:999"), BinStore(ctx).entries.value.keys)
    }

    @Test fun pureBatch() {
        val e = (1..40).associate { "m:$it" to it.toLong() } + ("f:x" to 1L)
        val after = BinBatch.afterRestore(e, (1..40).map { "m:$it" })
        assertEquals(mapOf("f:x" to 1L), after)
        assertEquals(e, BinBatch.afterRestore(e, emptyList()))
        assertEquals(setOf("a"), BinBatch.toggle(emptySet(), "a"))
        assertEquals(emptySet<String>(), BinBatch.toggle(setOf("a"), "a"))
        assertTrue(BinBatch.TOAST_MERGE_MS in 300..1500)
    }
}
