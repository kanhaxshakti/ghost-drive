package com.ghostsensei.drive.ai

/**
 * v2.9.30 (Kanha 1:56 PM: "many files there … make the active file the only one that gets bandwidth during playback"):
 * background work (the content index, the media-fact probe) must not download or cancel anything while a video is open.
 * Pure rules, JVM-tested in V2930Test. [openItemId] is PlayerBus.openItemId (0 = no player open).
 */
object PlaybackGate {
    /** Background downloads (content index, media probe) may run only when no video is open. */
    fun backgroundMayDownload(openItemId: Long): Boolean = openItemId == 0L

    /**
     * A background probe may cancel or delete the TDLib download of its own file only when that file is not the one
     * being played: the player's partial download is the same TDLib file and must not be cancelled under it.
     */
    fun probeMayCancelOwnFile(openItemId: Long, probedItemId: Long): Boolean = openItemId != probedItemId
}
