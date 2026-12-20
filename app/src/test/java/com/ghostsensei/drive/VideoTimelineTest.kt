package com.ghostsensei.drive

import com.ghostsensei.drive.edit.video.Timeline
import com.ghostsensei.drive.edit.video.VAspect
import com.ghostsensei.drive.edit.video.VClip
import com.ghostsensei.drive.edit.video.VMusic
import com.ghostsensei.drive.edit.video.VProject
import com.ghostsensei.drive.edit.video.VText
import com.ghostsensei.drive.edit.video.VTransition
import com.ghostsensei.drive.edit.video.VideoExportJobs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoTimelineTest {
    private var n = 0
    private val ids = { "id${n++}" }
    private fun clip(id: String, src: Long, start: Long = 0, end: Long = src, speed: Float = 1f, w: Int = 1920, h: Int = 1080) =
        VClip(id, "m:$id", "$id.mp4", "/x/$id.mp4", src, w, h, start, end, speed)
    private fun proj(vararg c: VClip) = VProject(clips = c.toList())

    @Test fun totalWithTrimAndSpeed() {
        val p = proj(clip("a", 10_000), clip("b", 20_000, 5_000, 15_000, speed = 2f), clip("c", 4_000, speed = 0.5f))
        assertEquals(10_000, Timeline.outMs(p.clips[0]))
        assertEquals(5_000, Timeline.outMs(p.clips[1]))
        assertEquals(8_000, Timeline.outMs(p.clips[2]))
        assertEquals(23_000, Timeline.totalMs(p))
        assertEquals(listOf(0L, 10_000L, 15_000L), Timeline.clipStarts(p).toList())
    }

    @Test fun timeToClipMapping() {
        val p = proj(clip("a", 10_000), clip("b", 20_000, 5_000, 15_000, speed = 2f))
        val a = Timeline.locate(p, 2_500)!!
        assertEquals(0, a.index); assertEquals(2_500, a.sourceMs)
        val b = Timeline.locate(p, 11_000)!!            // 1 s into clip b at 2× → 2 s of source after 5 s
        assertEquals(1, b.index); assertEquals(1_000, b.offsetMs); assertEquals(7_000, b.sourceMs)
        val end = Timeline.locate(p, 99_999)!!          // past the end → last frame of the last clip
        assertEquals(1, end.index); assertTrue(end.sourceMs < 15_000)
        // player position (relative to the clip's trim start, source ms) → timeline
        assertEquals(11_000, Timeline.timelineMs(p, 1, 2_000))
        assertEquals(0, Timeline.timelineMs(p, 5, 100))
        assertNull(Timeline.locate(VProject(), 10))
    }

    @Test fun splitAtPlayhead() {
        val p = proj(clip("a", 10_000), clip("b", 20_000, 5_000, 15_000, speed = 2f))
        val s = Timeline.split(p, 12_000, ids)!!
        assertEquals(3, s.clips.size)
        assertEquals(5_000, s.clips[1].startMs); assertEquals(9_000, s.clips[1].endMs)
        assertEquals(9_000, s.clips[2].startMs); assertEquals(15_000, s.clips[2].endMs)
        assertEquals(Timeline.totalMs(p), Timeline.totalMs(s))
        assertEquals("id0", s.clips[2].id)
        // too close to an edge
        assertNull(Timeline.split(p, 100, ids))
        assertNull(Timeline.split(p, 9_900, ids))
    }

    @Test fun trimClamps() {
        val p = proj(clip("a", 10_000))
        assertEquals(2_000, Timeline.setTrimStart(p, 0, 2_000).clips[0].startMs)
        assertEquals(0, Timeline.setTrimStart(p, 0, -500).clips[0].startMs)
        assertEquals(10_000 - Timeline.MIN_CLIP_MS, Timeline.setTrimStart(p, 0, 50_000).clips[0].startMs)
        val e = Timeline.setTrimEnd(Timeline.setTrimStart(p, 0, 4_000), 0, 1_000).clips[0]
        assertEquals(4_000 + Timeline.MIN_CLIP_MS, e.endMs)
        assertEquals(10_000, Timeline.setTrimEnd(p, 0, 99_000).clips[0].endMs)
        assertEquals(Timeline.MAX_SPEED, Timeline.setSpeed(p, 0, 10f).clips[0].speed)
        assertEquals(Timeline.MIN_SPEED, Timeline.setSpeed(p, 0, 0.01f).clips[0].speed)
        assertEquals(2f, Timeline.setVolume(p, 0, 5f).clips[0].volume)
        assertEquals(p, Timeline.setTrimStart(p, 7, 100))   // bad index = no change
    }

    @Test fun reorderDeleteDuplicate() {
        val p = proj(clip("a", 1_000), clip("b", 1_000), clip("c", 1_000))
        assertEquals(listOf("b", "c", "a"), Timeline.move(p, 0, 2).clips.map { it.id })
        assertEquals(listOf("c", "a", "b"), Timeline.move(p, 2, -5).clips.map { it.id })
        assertEquals(listOf("a", "c"), Timeline.delete(p, 1).clips.map { it.id })
        assertEquals(1, Timeline.delete(proj(clip("a", 1_000)), 0).clips.size)  // the last clip stays
        val d = Timeline.duplicate(p, 1, ids)
        assertEquals(listOf("a", "b", "id0", "c"), d.clips.map { it.id })
    }

    @Test fun textTimingAndNormalize() {
        val p = proj(clip("a", 10_000), clip("b", 10_000))
        val withText = Timeline.addText(p, " Hello ", 8_000, 4_000, ids)
        val t = withText.texts.single()
        assertEquals("Hello", t.text); assertEquals(8_000, t.startMs); assertEquals(12_000, t.endMs)
        assertTrue(Timeline.textVisible(t, 8_000)); assertTrue(!Timeline.textVisible(t, 12_000))
        assertEquals(8_000L until 10_000L, Timeline.textWindowInClip(withText, t, 0))
        assertEquals(0L until 2_000L, Timeline.textWindowInClip(withText, t, 1))
        assertNull(Timeline.textWindowInClip(withText, t.copy(startMs = 0, endMs = 5_000), 1))
        // deleting the second clip cuts the text at the new end
        val cut = Timeline.delete(withText, 1)
        assertEquals(10_000, cut.texts.single().endMs)
        // a text entirely past the end is dropped
        val late = withText.copy(texts = listOf(VText("x", "late", 15_000, 18_000)))
        assertTrue(Timeline.delete(late, 1).texts.isEmpty())
        // blank text is ignored, a text at the very end is pulled inside
        assertEquals(p, Timeline.addText(p, "  ", 0))
        val end = Timeline.addText(p, "end", 20_000, idGen = ids).texts.single()
        assertTrue(end.startMs < 20_000 && end.endMs <= 20_000)
    }

    @Test fun transitionsAndFades() {
        val p = proj(clip("a", 10_000), clip("b", 800).copy(transitionIn = VTransition.FADE.name))
        assertEquals(400, Timeline.transitionMs(p, 1))              // half of the short clip
        assertEquals(400, Timeline.transitionOutMs(p, 0))
        assertEquals(0, Timeline.transitionMs(p, 0))
        assertEquals(0, Timeline.transitionOutMs(p, 1))
        assertEquals(400, Timeline.transitionOutMs(p.copy(outroFade = true), 1))
        assertEquals(0f, Timeline.fadeFactor(0, 1_000, 500, 0), 1e-4f)
        assertEquals(0.5f, Timeline.fadeFactor(250, 1_000, 500, 0), 1e-4f)
        assertEquals(1f, Timeline.fadeFactor(600, 1_000, 500, 0), 1e-4f)
        assertEquals(0.5f, Timeline.fadeFactor(750, 1_000, 0, 500), 1e-4f)
        assertEquals(0f, Timeline.fadeFactor(1_000, 1_000, 0, 500), 1e-4f)
    }

    @Test fun exportSizeAndBitrate() {
        val p = proj(clip("a", 1_000, w = 1920, h = 1080))
        assertEquals(1280 to 720, Timeline.outputSize(p.copy(quality = 720)))
        assertEquals(1920 to 1080, Timeline.outputSize(p.copy(quality = 1080)))
        assertEquals(1920 to 1080, Timeline.outputSize(p.copy(quality = 0)))
        assertEquals(1920 to 1080, Timeline.outputSize(p.copy(quality = 2160)))      // never upscaled past the source
        assertEquals(720 to 1280, Timeline.outputSize(p.copy(quality = 720, aspect = VAspect.R9_16.name)))
        assertEquals(720 to 720, Timeline.outputSize(p.copy(quality = 720, aspect = VAspect.R1_1.name)))
        assertEquals(720 to 1280, Timeline.outputSize(p.copy(quality = 720, rotate = 90)))
        assertEquals(480 to 854, Timeline.outputSize(proj(clip("p", 1_000, w = 1080, h = 1920)).copy(quality = 480)))
        val (w, h) = Timeline.outputSize(proj(clip("odd", 1_000, w = 1001, h = 601)).copy(quality = 0))
        assertTrue(w % 2 == 0 && h % 2 == 0)
        assertEquals(2_764_800, Timeline.bitrate(1280, 720, 30))
        assertEquals(1_000_000, Timeline.bitrate(320, 240, 24))
        assertEquals(20_000_000, Timeline.bitrate(3840, 2160, 60))
        assertTrue(Timeline.estimateBytes(p.copy(quality = 720)) > 0)
    }

    @Test fun musicPlan() {
        val p = proj(clip("a", 10_000))
        assertNull(Timeline.musicPlan(p))
        val long = p.copy(music = VMusic("m:1", "song", sourceMs = 60_000, startMs = 5_000, endMs = 60_000))
        assertEquals(Timeline.MusicPlan(5_000, 15_000, false), Timeline.musicPlan(long))
        val short = p.copy(music = VMusic("m:1", "beat", sourceMs = 3_000))
        assertEquals(Timeline.MusicPlan(0, 3_000, true), Timeline.musicPlan(short))
        val m = Timeline.setMusicTrim(VMusic("m:1", "x", sourceMs = 5_000), 4_900, 1_000)
        assertTrue(m.endMs - m.startMs >= Timeline.MIN_CLIP_MS && m.endMs <= 5_000)
    }

    @Test fun projectSurvivesJson() {
        val p = proj(clip("a", 10_000), clip("b", 2_000).copy(transitionIn = "ZOOM"))
            .copy(texts = listOf(VText("t", "Hi", 0, 1_000)), music = VMusic("f:/c/song.m4a", "song", sourceMs = 9_000), aspect = "R9_16", rotate = 90)
        val s = VideoExportJobs.json.encodeToString(VProject.serializer(), p)
        assertEquals(p, VideoExportJobs.json.decodeFromString(VProject.serializer(), s))
        assertEquals("a (edited).mp4", VideoExportJobs.outName(p))
        assertNotNull(Timeline.fmt(3_723_000))
        assertEquals("1:02:03", Timeline.fmt(3_723_000))
        assertEquals("0:05.5", Timeline.fmt(5_500))
    }
}
