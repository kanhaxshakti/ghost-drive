package com.ghostsensei.drive

import com.ghostsensei.drive.ui.drawer.StorageCategory
import com.ghostsensei.drive.ui.drawer.StorageMath
import org.junit.Assert.assertEquals
import org.junit.Test

class StorageBreakdownTest {
    @Test fun totalsPerTypeAndFractions() {
        val b = StorageMath.breakdown(listOf(
            "VIDEO" to 600L, "VIDEO" to 200L, "IMAGE" to 100L, "PDF" to 40L, "DOC" to 10L,
            "SHEET" to 10L, "AUDIO" to 20L, "APK" to 15L, "ARCHIVE" to 5L, "WEIRD" to 0L,
        ))
        assertEquals(1000L, b.totalBytes)
        assertEquals(10, b.totalCount)
        val by = b.slices.associateBy { it.category }
        assertEquals(800L, by.getValue(StorageCategory.VIDEOS).bytes)
        assertEquals(2, by.getValue(StorageCategory.VIDEOS).count)
        assertEquals(100L, by.getValue(StorageCategory.PHOTOS).bytes)
        assertEquals(60L, by.getValue(StorageCategory.DOCUMENTS).bytes)
        assertEquals(3, by.getValue(StorageCategory.DOCUMENTS).count)
        assertEquals(20L, by.getValue(StorageCategory.AUDIO).bytes)
        assertEquals(20L, by.getValue(StorageCategory.OTHER).bytes)
        assertEquals(3, by.getValue(StorageCategory.OTHER).count)   // APK, ARCHIVE, unknown kind
        assertEquals(0.8f, by.getValue(StorageCategory.VIDEOS).fraction, 1e-6f)
        assertEquals(1f, b.slices.sumOf { it.fraction.toDouble() }.toFloat(), 1e-5f)
        assertEquals(StorageCategory.entries.toList(), b.slices.map { it.category })
    }

    @Test fun emptyDriveAndNegativeSizes() {
        val e = StorageMath.breakdown(emptyList())
        assertEquals(0L, e.totalBytes)
        assertEquals(5, e.slices.size)
        e.slices.forEach { assertEquals(0f, it.fraction, 0f) }
        val n = StorageMath.breakdown(listOf("IMAGE" to -5L, "IMAGE" to 10L))
        assertEquals(10L, n.totalBytes)
        assertEquals(2, n.slices.first { it.category == StorageCategory.PHOTOS }.count)
    }

    @Test fun categoryMapping() {
        assertEquals(StorageCategory.DOCUMENTS, StorageMath.categoryOf("TEXT"))
        assertEquals(StorageCategory.DOCUMENTS, StorageMath.categoryOf("CODE"))
        assertEquals(StorageCategory.DOCUMENTS, StorageMath.categoryOf("SLIDES"))
        assertEquals(StorageCategory.OTHER, StorageMath.categoryOf(""))
        assertEquals(StorageCategory.AUDIO, StorageMath.categoryOf("AUDIO"))
    }
}
