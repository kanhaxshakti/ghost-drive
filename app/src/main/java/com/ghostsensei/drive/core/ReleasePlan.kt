package com.ghostsensei.drive.core

/**
 * v2.9.46 (Shakti: "band/back karte hi temporary download cancel ho jayega; originals kabhi delete nahi"):
 * the close/back decision for a streamed video, pure and JVM-tested. DriveRepository.releaseStreamedFile
 * runs these rules:
 *  - AT CLOSE: the temporary download is cancelled immediately ([mayCancelNow]).
 *  - AFTER the configured grace: the local copy is deleted ([mayDeleteAfterGrace]) - only if nothing
 *    restarted it meanwhile and the ACCOUNT did not change. A job scheduled under one Telegram account
 *    must never fire its deletes under another account's session after a switch.
 * Permanent downloads and Telegram/Drive originals are never cancelled or deleted on this path.
 */
object ReleasePlan {

    /** Cancel the ongoing temporary download the moment the player closes (unless it is a permanent save). */
    fun mayCancelNow(isPermanent: Boolean): Boolean = !isPermanent

    /**
     * Delete the local cache copy when the grace timer fires - only when the file is not a permanent
     * download, no full-file download is running for it again, and the firing client is the SAME account
     * session that scheduled the release.
     */
    fun mayDeleteAfterGrace(isPermanent: Boolean, fullDownloadActive: Boolean, sameAccount: Boolean): Boolean =
        !isPermanent && !fullDownloadActive && sameAccount
}
