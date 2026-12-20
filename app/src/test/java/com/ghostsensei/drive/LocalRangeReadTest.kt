package com.ghostsensei.drive

import com.ghostsensei.drive.player.LocalRangeRead
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class LocalRangeReadTest {
    @Test fun readsExactRequestedRangeWithoutEarlierBytes() {
        val f = File.createTempFile("ghost-range", ".bin")
        try {
            f.writeBytes(ByteArray(256) { it.toByte() })
            assertArrayEquals(byteArrayOf(120, 121, 122), LocalRangeRead.readConfirmed(f.path, 120, 3))
            assertArrayEquals(byteArrayOf(-1), LocalRangeRead.readConfirmed(f.path, 255, 1))
        } finally { f.delete() }
    }
    @Test fun shortOrMissingCacheFallsBackRatherThanReadingGarbage() {
        val f = File.createTempFile("ghost-range", ".bin")
        f.writeBytes(byteArrayOf(1, 2))
        assertNull(LocalRangeRead.readConfirmed(f.path, 1, 2))
        f.delete()
        assertNull(LocalRangeRead.readConfirmed(f.path, 0, 1))
    }
    @Test fun rejectsInvalidRanges() {
        assertNull(LocalRangeRead.readConfirmed(null, 0, 1))
        assertNull(LocalRangeRead.readConfirmed("", 0, 1))
        assertNull(LocalRangeRead.readConfirmed("unused", -1, 1))
        assertNull(LocalRangeRead.readConfirmed("unused", 0, 0))
    }
    @Test fun replacementAtSamePathReadsCurrentFile() {
        val f = File.createTempFile("ghost-range", ".bin")
        try {
            f.writeBytes(byteArrayOf(1, 2, 3))
            assertArrayEquals(byteArrayOf(1), LocalRangeRead.readConfirmed(f.path, 0, 1))
            f.delete()
            f.writeBytes(byteArrayOf(4, 5, 6))
            assertArrayEquals(byteArrayOf(4), LocalRangeRead.readConfirmed(f.path, 0, 1))
        } finally { f.delete() }
    }
}
