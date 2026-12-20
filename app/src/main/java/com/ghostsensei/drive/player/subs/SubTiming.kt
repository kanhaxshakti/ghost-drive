package com.ghostsensei.drive.player.subs

import com.ghostsensei.drive.player.SubtitleCue
import com.ghostsensei.drive.player.SubtitleSync
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * v2.9.10 subtitle timing maths (pure, unit-tested).
 *
 * offsetMs: + shows every line later, − earlier (same sign as 2.9.9's sync).
 * speed: subtitle time-scale for files made for another frame rate (0.90–1.10). A cue at file time t is
 * shown at video time t / speed + offset; so the file time for video position p is (p − offset) × speed.
 */
object SubTiming {
    const val SPEED_MIN = 0.90f
    const val SPEED_MAX = 1.10f
    const val SPEED_STEP = 0.005f

    fun clampSpeed(s: Float): Float = if (s.isNaN()) 1f else s.coerceIn(SPEED_MIN, SPEED_MAX)

    fun stepSpeed(speed: Float, steps: Int): Float =
        clampSpeed(((speed + steps * SPEED_STEP) * 1000f).let { kotlin.math.round(it) } / 1000f)

    fun speedLabel(speed: Float): String = "%.3fx".format(java.util.Locale.US, clampSpeed(speed))

    /** File time to look up for the video position (see class doc). */
    fun fileTimeMs(videoPosMs: Long, offsetMs: Long, speed: Float = 1f): Long =
        ((videoPosMs - offsetMs) * clampSpeed(speed).toDouble()).roundToLong()

    /** When (video time) a file time is shown. */
    fun videoTimeMs(fileTimeMs: Long, offsetMs: Long, speed: Float = 1f): Long =
        (fileTimeMs / clampSpeed(speed).toDouble()).roundToLong() + offsetMs

    /** Text of the external cues shown at this video position with offset + speed applied. */
    fun activeText(cues: List<SubtitleCue>, videoPosMs: Long, offsetMs: Long, speed: Float = 1f): String =
        SubtitleSync.activeText(cues, fileTimeMs(videoPosMs, offsetMs, speed), 0L)

    /** Index of the cue on screen (or the last one started) at this video position, -1 before the first. */
    fun cueIndexAt(cues: List<SubtitleCue>, videoPosMs: Long, offsetMs: Long, speed: Float = 1f): Int {
        val t = fileTimeMs(videoPosMs, offsetMs, speed)
        var lo = 0; var hi = cues.size - 1; var idx = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= t) { idx = mid; lo = mid + 1 } else hi = mid - 1
        }
        return idx
    }

    /** Video time to seek to so that this cue shows (Panel: tap a line to jump to it). */
    fun seekTargetMs(cue: SubtitleCue, offsetMs: Long, speed: Float = 1f): Long =
        videoTimeMs(cue.startMs, offsetMs, speed).coerceAtLeast(0L)

    /** Cues moved to video time (what you actually see), used when saving a synced copy. */
    fun shifted(cues: List<SubtitleCue>, offsetMs: Long, speed: Float = 1f): List<SubtitleCue> =
        cues.map { c ->
            val s = videoTimeMs(c.startMs, offsetMs, speed).coerceAtLeast(0L)
            val e = videoTimeMs(c.endMs, offsetMs, speed).coerceAtLeast(s)
            c.copy(startMs = s, endMs = e)
        }

    /**
     * Embedded tracks: the text renderer is asked to render at (position − offset), so a +offset shows the
     * line later and a −offset earlier (it then needs lines a little ahead, which the player has buffered).
     */
    fun rendererPositionUs(positionUs: Long, offsetUs: Long): Long = positionUs - offsetUs

    /** "+1.5 s" style label (same as 2.9.9). */
    fun offsetLabel(offsetMs: Long): String = SubtitleSync.label(offsetMs)

    fun sameSpeed(a: Float, b: Float): Boolean = abs(a - b) < 0.0001f
}
