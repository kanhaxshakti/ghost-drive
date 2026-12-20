package com.ghostsensei.drive

import com.ghostsensei.drive.core.ReleasePlan
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.9.46 (Shakti: close/back cancels the temporary download at once; the local cache copy clears only after
 * the configured grace; Telegram/Drive originals and permanent downloads are NEVER deleted): the close/back
 * decision rules used by DriveRepository.releaseStreamedFile.
 */
class ReleasePlanTest {

    @Test fun closingAStreamedVideoCancelsItsTemporaryDownloadAtOnce() {
        assertTrue(ReleasePlan.mayCancelNow(isPermanent = false))
    }

    @Test fun aPermanentDownloadIsNeverCancelledOnClose() {
        assertFalse(ReleasePlan.mayCancelNow(isPermanent = true))
    }

    @Test fun theCacheCopyIsDeletedOnlyAfterTheGrace() {
        assertTrue(
            ReleasePlan.mayDeleteAfterGrace(isPermanent = false, fullDownloadActive = false, sameAccount = true),
        )
    }

    @Test fun aPermanentCopySurvivesTheGraceTimer() {
        assertFalse(
            ReleasePlan.mayDeleteAfterGrace(isPermanent = true, fullDownloadActive = false, sameAccount = true),
        )
    }

    @Test fun aRestartedFullDownloadProtectsTheCopy() {
        assertFalse(
            ReleasePlan.mayDeleteAfterGrace(isPermanent = false, fullDownloadActive = true, sameAccount = true),
        )
    }

    @Test fun anAccountSwitchStopsThePendingDelete() {
        // The grace job was scheduled under account A; by fire time account B is active: never touch the file.
        assertFalse(
            ReleasePlan.mayDeleteAfterGrace(isPermanent = false, fullDownloadActive = false, sameAccount = false),
        )
    }
}
