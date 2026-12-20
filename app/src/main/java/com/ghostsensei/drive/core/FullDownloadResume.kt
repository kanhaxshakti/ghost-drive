package com.ghostsensei.drive.core

/**
 * v2.9.47 (Shakti: "full download ho jaega" - the whole file must end up downloaded): pure rule for
 * completing a player-owned whole-file download after a seek moved its window forward. TDLib serves one
 * download window per file, so moveFullDownload re-issues the download from the playhead to the end and the
 * skipped middle would otherwise stay a hole forever. When that active window ENDS while the file is still
 * incomplete, the download is resumed from offset 0: TDLib keeps every part it already has and fills the
 * missing ranges in order, so the whole file completes with the same single window. Playback keeps priority:
 * any later far seek moves the window again exactly as before.
 */
object FullDownloadResume {

    /**
     * True only on the EDGE "download stream was active and just stopped while the file is incomplete" for a
     * player-owned whole-file download. Edge-triggered (wasActive && !isActive) so each stop yields one
     * resume candidate, never a request loop. Callers must re-check the live state before actually sending
     * the resume, because a stop can also come from a seek move or a player close (both cancel the stream);
     * the delayed re-check sees the new active request or the removed full-set entry and skips.
     */
    fun shouldResumeFromStart(inFullSet: Boolean, wasActive: Boolean, isActive: Boolean, isComplete: Boolean): Boolean =
        inFullSet && wasActive && !isActive && !isComplete

    /**
     * Delayed confirmation after a [shouldResumeFromStart] edge: the stream is still stopped, the file is
     * still incomplete and still player-owned - no seek move re-activated it and no close removed it.
     */
    fun shouldConfirmResume(inFullSet: Boolean, isActive: Boolean, isComplete: Boolean): Boolean =
        inFullSet && !isActive && !isComplete

    /**
     * Retry budget against persistent failure: a backfill resume is allowed only while the last one actually
     * downloaded new bytes. [lastResumeSize] is the downloaded size recorded when the previous resume was
     * sent; null means no resume sent yet. If nothing arrived since, the file is stuck (persistent error)
     * and resuming again would be an unbounded retry loop - stop until a user action (play/seek) resets it.
     */
    fun madeProgress(lastResumeSize: Long?, currentSize: Long): Boolean =
        lastResumeSize == null || currentSize > lastResumeSize
}
