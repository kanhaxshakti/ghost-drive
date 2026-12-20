package com.ghostsensei.drive.edit.video

import kotlinx.serialization.Serializable
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * v2.6 multi-clip video editor: the project model and all of its timeline math (pure Kotlin, unit-tested in
 * VideoTimelineTest). Times are milliseconds. "Source" times are positions inside a clip's own file; "output" or
 * "timeline" times are positions in the finished video (after trims and speed changes).
 */
@Serializable
data class VClip(
    val id: String,
    /** "m:<messageId>" = a drive video, "f:<absolute path>" = a phone video copied into the app's cache */
    val key: String,
    val name: String,
    /** local file once ready (drive clips are downloaded first); blank while downloading */
    val path: String = "",
    val sourceMs: Long,
    val width: Int = 0,
    val height: Int = 0,
    val startMs: Long = 0,
    val endMs: Long = sourceMs,
    val speed: Float = 1f,
    /** 0..2 (2 = 200 %) */
    val volume: Float = 1f,
    val muted: Boolean = false,
    val filter: String = VFilter.NONE.name,
    /** transition from the previous clip into this one (for the first clip: an intro from black) */
    val transitionIn: String = VTransition.NONE.name,
    /** v2.7: fade this clip's own audio in and out over this many ms (0 = off) */
    val audioFadeMs: Long = 0,
)

@Serializable
data class VText(
    val id: String,
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val color: Long = 0xFFFFFFFF,
    /** text height as a fraction of the video's short side */
    val size: Float = 0.07f,
    val pos: String = TextPos.BOTTOM.name,
    val bold: Boolean = true,
    val background: Boolean = true,
    /** v2.7: TextAnim name (fade / slide / typewriter / pop) */
    val anim: String = "NONE",
    /** v2.7: an emoji sticker (no background, bigger) */
    val sticker: Boolean = false,
    /** v2.7: horizontal anchor −0.85 (left) .. 0.85 (right) */
    val x: Float = 0f,
)

@Serializable
data class VMusic(
    val key: String,
    val name: String,
    val path: String = "",
    val sourceMs: Long,
    val startMs: Long = 0,
    val endMs: Long = sourceMs,
    /** 0..1.5 */
    val volume: Float = 0.8f,
    val fadeInMs: Long = 0,
    val fadeOutMs: Long = 0,
    val loop: Boolean = true,
)

@Serializable
data class VProject(
    val clips: List<VClip> = emptyList(),
    val texts: List<VText> = emptyList(),
    val music: VMusic? = null,
    val aspect: String = VAspect.ORIGINAL.name,
    /** 0 / 90 / 180 / 270, clockwise */
    val rotate: Int = 0,
    /** output short side in px; 0 = source */
    val quality: Int = 720,
    /** 0 = keep the source frame rate */
    val fps: Int = 0,
    /** fade to black at the very end */
    val outroFade: Boolean = false,
    /** where the result goes (null = next to the first drive clip, or My Drive) */
    val folderId: String? = null,
    /** v2.7: lower the clips' own sound while added music plays */
    val duckMusic: Boolean = false,
)

enum class VAspect(val ratio: Float) { ORIGINAL(0f), R9_16(9f / 16f), R16_9(16f / 9f), R1_1(1f), R4_5(4f / 5f) }
enum class TextPos { TOP, CENTER, BOTTOM }
enum class VTransition {
    NONE, FADE, SLIDE, ZOOM,
    // v2.7 (each clip's own edge motion; not a true overlap of two clips, so the motion ones are Beta)
    DISSOLVE, ZOOM_OUT, SLIDE_UP, SLIDE_DOWN, SLIDE_RIGHT, SPIN;
    /** Fades through black as part of the move. */
    val fades get() = this == FADE || this == ZOOM || this == DISSOLVE || this == ZOOM_OUT || this == SPIN
    val moves get() = this == SLIDE || this == ZOOM || this == ZOOM_OUT || this == SLIDE_UP || this == SLIDE_DOWN || this == SLIDE_RIGHT || this == SPIN
}
enum class VFilter { NONE, VIVID, WARM, COOL, MONO, SEPIA, VINTAGE, FADED, DRAMA, NOIR, CINEMATIC, ANIME_POP, VINTAGE_WARM, BW_HIGH, BW_SOFT, FADE_COOL, ICE, SUNSET }

object Timeline {
    const val MIN_CLIP_MS = 300L
    const val MIN_SPEED = 0.25f
    const val MAX_SPEED = 4f
    const val TRANSITION_MS = 600L
    const val MIN_TEXT_MS = 200L

    fun newId(): String = UUID.randomUUID().toString().take(8)

    /** Length of a clip in the finished video. */
    fun outMs(c: VClip): Long = max(1L, ((c.endMs - c.startMs) / c.speed.toDouble()).roundToLong())

    fun totalMs(p: VProject): Long = p.clips.sumOf { outMs(it) }

    /** Timeline start of every clip. */
    fun clipStarts(p: VProject): LongArray {
        val out = LongArray(p.clips.size)
        var t = 0L
        p.clips.forEachIndexed { i, c -> out[i] = t; t += outMs(c) }
        return out
    }

    /** Where timeline time [t] falls: clip index, offset inside its output, and the matching source position. */
    data class Pos(val index: Int, val offsetMs: Long, val sourceMs: Long)

    fun locate(p: VProject, t: Long): Pos? {
        if (p.clips.isEmpty()) return null
        val tt = t.coerceIn(0, max(0, totalMs(p) - 1))
        var start = 0L
        p.clips.forEachIndexed { i, c ->
            val d = outMs(c)
            if (tt < start + d || i == p.clips.lastIndex) {
                val off = (tt - start).coerceIn(0, d - 1)
                return Pos(i, off, (c.startMs + off * c.speed.toDouble()).roundToLong().coerceIn(c.startMs, max(c.startMs, c.endMs - 1)))
            }
            start += d
        }
        return null
    }

    /** Timeline time for the player's position inside clip [index] (position is relative to the clip's trim start, in source ms). */
    fun timelineMs(p: VProject, index: Int, positionInClipMs: Long): Long {
        if (index !in p.clips.indices) return 0
        val c = p.clips[index]
        val off = (positionInClipMs.coerceAtLeast(0) / c.speed.toDouble()).roundToLong().coerceAtMost(outMs(c))
        return clipStarts(p)[index] + off
    }

    /** Splits the clip under [t] in two; null when either half would be shorter than [MIN_CLIP_MS] (source). */
    fun split(p: VProject, t: Long, idGen: () -> String = ::newId): VProject? {
        val pos = locate(p, t) ?: return null
        val c = p.clips[pos.index]
        val cut = pos.sourceMs
        if (cut - c.startMs < MIN_CLIP_MS || c.endMs - cut < MIN_CLIP_MS) return null
        val a = c.copy(endMs = cut)
        val b = c.copy(id = idGen(), startMs = cut, transitionIn = VTransition.NONE.name)
        val list = p.clips.toMutableList()
        list[pos.index] = a
        list.add(pos.index + 1, b)
        return p.copy(clips = list)
    }

    fun setTrimStart(p: VProject, i: Int, ms: Long): VProject = update(p, i) { c ->
        c.copy(startMs = ms.coerceIn(0, c.endMs - MIN_CLIP_MS).coerceAtLeast(0))
    }.let(::normalize)

    fun setTrimEnd(p: VProject, i: Int, ms: Long): VProject = update(p, i) { c ->
        c.copy(endMs = ms.coerceIn(min(c.sourceMs, c.startMs + MIN_CLIP_MS), c.sourceMs))
    }.let(::normalize)

    fun setSpeed(p: VProject, i: Int, s: Float): VProject = update(p, i) { it.copy(speed = s.coerceIn(MIN_SPEED, MAX_SPEED)) }.let(::normalize)

    fun setVolume(p: VProject, i: Int, v: Float): VProject = update(p, i) { it.copy(volume = v.coerceIn(0f, 2f)) }

    fun move(p: VProject, from: Int, to: Int): VProject {
        if (from !in p.clips.indices) return p
        val t = to.coerceIn(0, p.clips.lastIndex)
        if (t == from) return p
        val list = p.clips.toMutableList()
        val c = list.removeAt(from)
        list.add(t, c)
        return p.copy(clips = list)
    }

    fun delete(p: VProject, i: Int): VProject {
        if (i !in p.clips.indices || p.clips.size <= 1) return p   // the last clip stays (an empty project can't export)
        return normalize(p.copy(clips = p.clips.filterIndexed { k, _ -> k != i }))
    }

    fun duplicate(p: VProject, i: Int, idGen: () -> String = ::newId): VProject {
        if (i !in p.clips.indices) return p
        val list = p.clips.toMutableList()
        list.add(i + 1, p.clips[i].copy(id = idGen(), transitionIn = VTransition.NONE.name))
        return p.copy(clips = list)
    }

    private inline fun update(p: VProject, i: Int, f: (VClip) -> VClip): VProject =
        if (i !in p.clips.indices) p else p.copy(clips = p.clips.toMutableList().also { it[i] = f(it[i]) })

    /** Keeps texts inside the video after it got shorter (a text that falls off the end is dropped). */
    fun normalize(p: VProject): VProject {
        val total = totalMs(p)
        val texts = p.texts.mapNotNull { t ->
            if (t.startMs >= total - MIN_TEXT_MS / 2) null
            else t.copy(endMs = t.endMs.coerceAtMost(total)).takeIf { it.endMs - it.startMs >= 1 }
        }
        return if (texts == p.texts) p else p.copy(texts = texts)
    }

    fun addText(p: VProject, text: String, at: Long, lengthMs: Long = 3000, idGen: () -> String = ::newId): VProject {
        val total = totalMs(p)
        if (total <= 0 || text.isBlank()) return p
        val s = at.coerceIn(0, max(0, total - MIN_TEXT_MS))
        val e = min(total, s + max(MIN_TEXT_MS, lengthMs))
        return p.copy(texts = p.texts + VText(idGen(), text.trim(), s, e))
    }

    fun textVisible(t: VText, at: Long): Boolean = at >= t.startMs && at < t.endMs

    /** The part of [t] that is on screen during clip [i], as clip-local output times [first, last) ; null = not in this clip. */
    fun textWindowInClip(p: VProject, t: VText, i: Int): LongRange? {
        if (i !in p.clips.indices) return null
        val cs = clipStarts(p)[i]
        val ce = cs + outMs(p.clips[i])
        val s = max(t.startMs, cs)
        val e = min(t.endMs, ce)
        if (e <= s) return null
        return (s - cs) until (e - cs)
    }

    /** Length of the transition into clip [i] (each side): at most half of either clip. */
    fun transitionMs(p: VProject, i: Int): Long {
        if (i !in p.clips.indices) return 0
        val c = p.clips[i]
        if (VTransition.valueOf(c.transitionIn) == VTransition.NONE) return 0
        var d = min(TRANSITION_MS, outMs(c) / 2)
        if (i > 0) d = min(d, outMs(p.clips[i - 1]) / 2)
        return d
    }

    /** Fade/transition-out length at the end of clip [i] (into the next clip, or the outro). */
    fun transitionOutMs(p: VProject, i: Int): Long = when {
        i !in p.clips.indices -> 0
        i < p.clips.lastIndex -> transitionMs(p, i + 1)
        p.outroFade -> min(TRANSITION_MS, outMs(p.clips[i]) / 2)
        else -> 0
    }

    /** 0..1 multiplier of a fade at clip-local time [localMs] (1 = full picture). */
    fun fadeFactor(localMs: Long, clipMs: Long, inMs: Long, outMs: Long): Float {
        var f = 1f
        if (inMs > 0 && localMs < inMs) f = min(f, localMs.coerceAtLeast(0).toFloat() / inMs)
        if (outMs > 0 && localMs > clipMs - outMs) f = min(f, ((clipMs - localMs).coerceAtLeast(0)).toFloat() / outMs)
        return f.coerceIn(0f, 1f)
    }

    /** Displayed (rotation-applied) size of the first clip, then the project's rotation. */
    fun baseSize(p: VProject): Pair<Int, Int> {
        val c = p.clips.firstOrNull() ?: return 1280 to 720
        var w = if (c.width > 0) c.width else 1280
        var h = if (c.height > 0) c.height else 720
        if (((p.rotate % 360) + 360) % 180 == 90) { val t = w; w = h; h = t }
        return w to h
    }

    /** Output width × height (even numbers) for the chosen aspect and quality (quality = short side; 0 = source). */
    fun outputSize(p: VProject): Pair<Int, Int> {
        val (bw, bh) = baseSize(p)
        val aspect = VAspect.valueOf(p.aspect)
        val ratio = if (aspect == VAspect.ORIGINAL) bw.toFloat() / bh else aspect.ratio   // width / height
        val srcShort = min(bw, bh)
        val short = (if (p.quality <= 0) srcShort else min(p.quality, srcShort)).coerceIn(144, 2160)
        val (w, h) = if (ratio >= 1f) (short * ratio).roundToInt() to short else short to (short / ratio).roundToInt()
        return even(w) to even(h)
    }

    private fun even(v: Int) = max(2, (v + 1) / 2 * 2)

    /** Target video bitrate (bits/s): ~0.1 bit per pixel per frame, 1–20 Mbps. */
    fun bitrate(w: Int, h: Int, fps: Int): Int {
        val f = if (fps <= 0) 30 else fps
        return (w.toLong() * h * f * 0.1).toLong().coerceIn(1_000_000, 20_000_000).toInt()
    }

    /** Rough size of the export in bytes (video + 128 kbps audio). */
    fun estimateBytes(p: VProject): Long {
        val (w, h) = outputSize(p)
        val bits = bitrate(w, h, p.fps).toLong() + 128_000
        return totalMs(p) * bits / 8 / 1000
    }

    /** Music for the export: the trimmed part, looped or cut to the video's length. */
    data class MusicPlan(val startMs: Long, val endMs: Long, val loop: Boolean)

    fun musicPlan(p: VProject): MusicPlan? {
        val m = p.music ?: return null
        val total = totalMs(p)
        if (total <= 0) return null
        val len = (m.endMs - m.startMs).coerceAtLeast(0)
        if (len < MIN_CLIP_MS) return null
        return if (len >= total) MusicPlan(m.startMs, m.startMs + total, false)
        else MusicPlan(m.startMs, m.endMs, m.loop)
    }

    fun setMusicTrim(m: VMusic, start: Long, end: Long): VMusic {
        val s = start.coerceIn(0, max(0, m.sourceMs - MIN_CLIP_MS))
        val e = end.coerceIn(min(m.sourceMs, s + MIN_CLIP_MS), m.sourceMs)
        return m.copy(startMs = s, endMs = e)
    }

    fun fmt(ms: Long): String {
        val s = ms.coerceAtLeast(0) / 1000
        val tenth = (ms.coerceAtLeast(0) % 1000) / 100
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d.%d".format(s / 60, s % 60, tenth)
    }
}
