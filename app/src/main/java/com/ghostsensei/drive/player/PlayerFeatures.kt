package com.ghostsensei.drive.player

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * v2.6 Ghost Player: the pure (JVM-testable) logic behind the MX-style features.
 * Nothing here touches Android; PlayerScreen calls it. Tests: PlayerFeaturesTest.
 */
object PlayerGestures {
    /** Fraction of the screen height a vertical swipe needs to move volume by 100 points / brightness by 100 %. */
    const val VERTICAL_SPAN = 0.6f

    /** Right-half vertical swipe: absolute volume (0..200 %) from where the swipe started; up = louder. */
    fun volumeFor(startPct: Int, dyPx: Float, heightPx: Float): Int {
        val h = heightPx.coerceAtLeast(1f)
        val delta = (-dyPx / (h * VERTICAL_SPAN)) * 100f
        return (startPct + delta).roundToInt().coerceIn(0, 200)
    }

    /** Left-half vertical swipe: absolute window brightness (0.01..1) from where the swipe started; up = brighter. */
    fun brightnessFor(start: Float, dyPx: Float, heightPx: Float): Float {
        val h = heightPx.coerceAtLeast(1f)
        return (start + (-dyPx / (h * VERTICAL_SPAN))).coerceIn(0.01f, 1f)
    }

    /** How many ms one full-width horizontal swipe seeks: scales with the video (60 s .. 5 min). */
    fun msPerWidth(durationMs: Long): Long = (durationMs / 10).coerceIn(60_000L, 300_000L)

    /** Horizontal swipe target (preview while dragging, the stream jumps once on release). */
    fun seekTarget(startMs: Long, dxPx: Float, widthPx: Float, durationMs: Long): Long {
        val w = widthPx.coerceAtLeast(1f)
        val delta = ((dxPx / w) * msPerWidth(durationMs)).toLong()
        val max = if (durationMs > 0) durationMs else Long.MAX_VALUE
        return (startMs + delta).coerceIn(0L, max)
    }

    /** Which drag mode a gesture locks into once it passes the slop: 0 none yet, 1 seek, 2 brightness, 3 volume. */
    fun classify(dx: Float, dy: Float, startX: Float, widthPx: Float, slop: Float): Int = when {
        abs(dx) > slop && abs(dx) > abs(dy) * 1.3f -> 1
        abs(dy) > slop && abs(dy) > abs(dx) * 1.3f -> if (startX < widthPx / 2f) 2 else 3
        else -> 0
    }

    /** The top/bottom 8 % of the screen belong to the system (notification shade / home gesture). */
    fun isSystemEdge(y: Float, heightPx: Float): Boolean = y < heightPx * 0.08f || y > heightPx * 0.92f

    /** Double-tap zone: -1 left (back 10 s), +1 right (forward 10 s), 0 middle (play/pause). */
    fun doubleTapSide(x: Float, widthPx: Float): Int {
        val w = widthPx.coerceAtLeast(1f)
        return if (x < w * 0.4f) -1 else if (x > w * 0.6f) 1 else 0
    }

    /** Volume above 100 % is a LoudnessEnhancer gain in millibels: +15 dB at 200 %. */
    fun boostMillibels(volumePct: Int): Int = ((volumePct.coerceIn(0, 200) - 100).coerceAtLeast(0) * 15)

    /** The system stream volume (0..max) for a 0..200 % player volume (above 100 % the stream stays at max). */
    fun systemVolumeFor(volumePct: Int, maxSysVol: Int): Int {
        val max = maxSysVol.coerceAtLeast(1)
        return ((volumePct.coerceIn(0, 100) / 100f) * max).roundToInt().coerceIn(0, max)
    }
}

/** A-B repeat: tap 1 = A, tap 2 = B (must be after A, else A moves), tap 3 = clear. */
data class AbRepeat(val a: Long? = null, val b: Long? = null) {
    val active: Boolean get() = a != null && b != null && b > a

    fun tap(positionMs: Long): AbRepeat = when {
        a == null -> AbRepeat(positionMs.coerceAtLeast(0L), null)
        b == null && positionMs > a + MIN_LOOP_MS -> AbRepeat(a, positionMs)
        b == null -> AbRepeat(positionMs.coerceAtLeast(0L), null)   // tapped at/behind A: A moves here
        else -> AbRepeat()
    }

    /** Where to seek now, or null: at/after B jumps back to A. Seeking before A by hand is allowed. */
    fun seekFor(positionMs: Long): Long? {
        val aa = a ?: return null
        val bb = b ?: return null
        if (bb <= aa) return null
        return if (positionMs >= bb) aa else null
    }

    companion object { const val MIN_LOOP_MS = 500L }
}

/** Sleep timer: minutes from now, or "end of video". */
data class SleepTimer(val endAtMs: Long = 0L, val atVideoEnd: Boolean = false) {
    val isOn: Boolean get() = endAtMs > 0L || atVideoEnd

    fun remainingMs(nowMs: Long): Long = if (endAtMs > 0L) (endAtMs - nowMs).coerceAtLeast(0L) else 0L

    fun expired(nowMs: Long): Boolean = endAtMs in 1..nowMs

    /** "12:05" style countdown, "" when off or end-of-video. */
    fun label(nowMs: Long): String {
        if (endAtMs <= 0L) return ""
        val s = (remainingMs(nowMs) + 999) / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }

    companion object {
        val OPTIONS_MIN = listOf(15, 30, 45, 60)
        fun minutes(mins: Int, nowMs: Long): SleepTimer = if (mins <= 0) SleepTimer() else SleepTimer(endAtMs = nowMs + mins * 60_000L)
        fun endOfVideo(): SleepTimer = SleepTimer(atVideoEnd = true)
    }
}

/** Subtitle sync: a +delay shows each line later, -delay earlier; steps of 0.1 s. */
object SubtitleSync {
    const val STEP_MS = 100L
    const val LIMIT_MS = 600_000L

    fun step(delayMs: Long, steps: Int): Long = (delayMs + steps * STEP_MS).coerceIn(-LIMIT_MS, LIMIT_MS)

    fun label(delayMs: Long): String {
        val sign = if (delayMs > 0) "+" else if (delayMs < 0) "-" else ""
        return "$sign%.1f s".format(abs(delayMs) / 1000f)
    }

    /** Text of all cues active at [positionMs] with [delayMs] applied (cues sorted by start). */
    fun activeText(cues: List<SubtitleCue>, positionMs: Long, delayMs: Long): String {
        if (cues.isEmpty()) return ""
        val t = positionMs - delayMs
        // binary search: last cue that starts at or before t; overlapping cues are scanned backwards a little
        var lo = 0
        var hi = cues.size - 1
        var idx = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= t) { idx = mid; lo = mid + 1 } else hi = mid - 1
        }
        if (idx < 0) return ""
        val out = ArrayList<String>(2)
        var i = idx
        var scanned = 0
        while (i >= 0 && scanned < 32) {
            val c = cues[i]
            if (t in c.startMs..c.endMs) out += c.text
            i--; scanned++
        }
        return out.asReversed().joinToString("\n")
    }

    fun isSubtitleName(name: String): Boolean {
        val n = name.lowercase()
        return n.endsWith(".srt") || n.endsWith(".vtt") || n.endsWith(".ass") || n.endsWith(".ssa")
    }

    // ---- v2.9.50 (Shakti, Nov 20): best-fit external-subtitle hint ----
    // Telegram deta hai video aur subtitle ko alag files mein. Green hint = the app's best guess from NAME
    // (episode/release/word tokens) + LENGTH (last cue vs video duration). This is a heuristic only — it is
    // NEVER proof of real dialogue sync, so weak or ambiguous evidence must abstain (no hint at all).

    /** Overlapping cues are sorted by start, not by end; the last list entry need not finish last. */
    fun subtitleEndMs(cues: List<SubtitleCue>): Long? = cues.asSequence()
        .filter { it.endMs > it.startMs && it.endMs > 0L }
        .maxOfOrNull { it.endMs }

    /** Normalized episode tag like "s01e02", or null when the name carries no series episode marker. */
    fun episodeTag(name: String): String? {
        val n = name.lowercase()
        val se = Regex("s(\\d{1,2})[ ._-]?e(\\d{1,3})").find(n)
        if (se != null) return "s%02de%02d".format(se.groupValues[1].toInt(), se.groupValues[2].toInt())
        val x = Regex("(\\d{1,2})x(\\d{1,3})").find(n)
        if (x != null) return "s%02de%02d".format(x.groupValues[1].toInt(), x.groupValues[2].toInt())
        val ep = Regex("(?:^|[^\\p{L}\\p{N}])ep?(\\d{2,3})(?:[^\\p{L}\\p{N}]|$)").find(n)
        if (ep != null) return "e%02d".format(ep.groupValues[1].toInt())
        return null
    }

    /** Release tokens (1080p, web-dl, x265…) — matching the rip is the strongest real-world predictor of a fitting sub. */
    fun releaseTags(name: String): Set<String> {
        val n = name.lowercase()
        return Regex("2160p|1080p|720p|480p|web[ ._-]?dl|webrip|web|bluray|bdrip|brrip|hdtv|hdrip|dvdrip|x264|x265|h264|h265|hevc|avc|aac|ac3|eac3|ddp5[ ._-]?1|atmos|10bit|hdr|sdr|proper|repack|amzn|nf|dsnp|hindi|eng|multi")
            .findAll(n).map { it.value.replace(Regex("[ ._-]"), "") }.toSet()
    }

    /**
     * Fit score for one candidate. [subLastCueEndMs] null = not parsed yet (length unknown).
     * Green needs ≥ [FIT_GREEN_MIN]; episode mismatch is a hard disqualifier (-1).
     */
    const val FIT_GREEN_MIN = 600
    const val FIT_TIE_GAP = 100

    fun fitScore(videoName: String, videoDurationSec: Int, subName: String, subLastCueEndMs: Long?): Int {
        val vBase = videoName.substringBeforeLast('.').lowercase()
        val sBase = subName.substringBeforeLast('.').lowercase()
        // A matching filename cannot overrule parsed timing that clearly belongs to another cut.
        // Keep name-only matching when timing is unavailable, but do not turn contradictory evidence green.
        if (subLastCueEndMs != null && videoDurationSec > 0) {
            val videoMs = videoDurationSec * 1000L
            if (subLastCueEndMs <= 0L || kotlin.math.abs(subLastCueEndMs - videoMs) > videoMs / 4) return -1
        }
        if (sBase == vBase) return 1000
        val vEp = episodeTag(vBase)
        val sEp = episodeTag(sBase)
        if (vEp != null && sEp != null && vEp != sEp) return -1 // wrong episode: never suggest
        var score = 0
        if (vEp != null && vEp == sEp) score += 400
        val vWords = vBase.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }.toSet()
        val sWords = sBase.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }.toSet()
        score += (vWords intersect sWords).size * 10
        // every word of the sub's name lives in the video's name → the sub was named from this release
        if (sWords.size >= 2 && vWords.containsAll(sWords)) score += 400
        val vYear = Regex("(?:19|20)\\d{2}").find(vBase)?.value
        if (vYear != null && sBase.contains(vYear)) score += 50
        score += (releaseTags(vBase) intersect releaseTags(sBase)).size * 30
        if (subLastCueEndMs != null && videoDurationSec > 0) {
            val videoMs = videoDurationSec * 1000L
            val diff = kotlin.math.abs(subLastCueEndMs - videoMs)
            val tol = maxOf(90_000L, videoMs * 3 / 100)
            score += if (diff <= tol) 300 else if (diff > videoMs / 4) -400 else 0
        }
        return score
    }

    /**
     * Index of the best candidate, or null to ABSTAIN: below-threshold evidence or a near-tie shows no hint
     * (arbitrary top-pick on weak evidence would lie about confidence).
     */
    fun pickBest(videoName: String, videoDurationSec: Int, candidates: List<Pair<String, Long?>>): Int? {
        if (candidates.isEmpty()) return null
        val scored = candidates.mapIndexed { i, (n, end) -> i to fitScore(videoName, videoDurationSec, n, end) }
        val best = scored.maxByOrNull { it.second } ?: return null
        if (best.second < FIT_GREEN_MIN) return null
        val second = scored.filter { it.first != best.first }.maxByOrNull { it.second }?.second ?: Int.MIN_VALUE
        if (second >= 0 && best.second - second < FIT_TIE_GAP) return null
        return best.first
    }

    /** Subtitle files ordered for a video: same base name first, then names sharing words, then A→Z. */
    fun <T> rankFor(videoName: String, subs: List<T>, nameOf: (T) -> String): List<T> {
        val base = videoName.substringBeforeLast('.').lowercase()
        val words = base.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }.toSet()
        fun score(n: String): Int {
            val b = n.substringBeforeLast('.').lowercase()
            if (b == base) return 1000
            if (b.startsWith(base) || base.startsWith(b)) return 500
            val w = b.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }.toSet()
            return (w intersect words).size * 10
        }
        return subs.sortedWith(compareByDescending<T> { score(nameOf(it)) }.thenBy { nameOf(it).lowercase() })
    }
}

/** Decodes a subtitle file whatever its encoding: BOM (UTF-8/16), strict UTF-8, else Windows-1252. */
object SubtitleText {
    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte())
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte())
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte())
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        // UTF-16 without BOM: every other byte zero in the first part
        if (bytes.size >= 8) {
            val sample = bytes.size.coerceAtMost(400) and 0x7FFFFFFE
            var zEven = 0; var zOdd = 0
            for (i in 0 until sample) if (bytes[i] == 0.toByte()) { if (i % 2 == 0) zEven++ else zOdd++ }
            if (zOdd > sample / 4 && zEven == 0) return String(bytes, Charsets.UTF_16LE)
            if (zEven > sample / 4 && zOdd == 0) return String(bytes, Charsets.UTF_16BE)
        }
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1))
        }
    }
}

/** Picture-in-Picture and aspect math. */
object PlayerMath {
    /** Android accepts PiP ratios between 1:2.39 and 2.39:1; anything else throws. Returns (num, den). */
    fun pipAspect(w: Int, h: Int): Pair<Int, Int> {
        if (w <= 0 || h <= 0) return 16 to 9
        val r = w.toDouble() / h
        return when {
            r > 2.39 -> 239 to 100
            r < 1 / 2.39 -> 100 to 239
            else -> {
                // keep the numbers small (Rational is fine with any ints, but this keeps logs readable)
                val g = gcd(w, h)
                (w / g) to (h / g)
            }
        }
    }

    private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

    /** Extra scale over the FIT size for each aspect mode (STRETCH/16:9/4:3 change the box, not the scale). */
    fun modeScale(mode: AspectRatioMode, boxW: Float, boxH: Float, fitW: Float, fitH: Float): Float = when (mode) {
        AspectRatioMode.FILL -> maxOf(boxW / fitW.coerceAtLeast(1f), boxH / fitH.coerceAtLeast(1f))
        AspectRatioMode.CROP -> maxOf(boxW / fitW.coerceAtLeast(1f), boxH / fitH.coerceAtLeast(1f)) * 1.25f
        else -> 1f
    }

    /** Screenshot size: the video's own size, longest side capped (memory), never 0. */
    fun shotSize(videoW: Int, videoH: Int, viewW: Int, viewH: Int, maxSide: Int = 1920): Pair<Int, Int> {
        var w = if (videoW > 0) videoW else viewW
        var h = if (videoH > 0) videoH else viewH
        if (w <= 0 || h <= 0) return 0 to 0
        val longest = maxOf(w, h)
        if (longest > maxSide) {
            val s = maxSide.toFloat() / longest
            w = (w * s).roundToInt().coerceAtLeast(1); h = (h * s).roundToInt().coerceAtLeast(1)
        }
        return w to h
    }
}
