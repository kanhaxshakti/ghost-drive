package com.ghostsensei.drive

import com.ghostsensei.drive.data.DriveRepository
import org.junit.Assert.*
import org.junit.Test

/**
 * v2.9.45: durable download/offline-save unique-work names. Distinct per transfer kind, stable per
 * message - a re-tap while work exists is deduped by WorkManager (ExistingWorkPolicy.KEEP), and the
 * cancel path cancels BOTH names.
 */
class TransferWorkNamesTest {
    @Test fun namesAreStableDistinctAndKeyed() {
        assertEquals("down-42", DriveRepository.downWorkName(42))
        assertEquals("off-42", DriveRepository.offWorkName(42))
        assertNotEquals(DriveRepository.downWorkName(42), DriveRepository.offWorkName(42))
        assertNotEquals(DriveRepository.downWorkName(42), DriveRepository.downWorkName(43))
    }
}
