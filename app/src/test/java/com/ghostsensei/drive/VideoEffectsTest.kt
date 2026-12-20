package com.ghostsensei.drive

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SpeedChangingAudioProcessor
import androidx.media3.effect.Contrast
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.SpeedChangeEffect
import com.ghostsensei.drive.edit.video.FilterSpecs
import com.ghostsensei.drive.edit.video.Timeline
import com.ghostsensei.drive.edit.video.VClip
import com.ghostsensei.drive.edit.video.VFilter
import com.ghostsensei.drive.edit.video.VMusic
import com.ghostsensei.drive.edit.video.VProject
import com.ghostsensei.drive.edit.video.VText
import com.ghostsensei.drive.edit.video.VTransition
import com.ghostsensei.drive.edit.video.VideoComposer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VideoEffectsTest {

    @Test fun filterMatrices() {
        val none = FilterSpecs.androidMatrix(VFilter.NONE)
        assertEquals(1f, none[0], 1e-5f); assertEquals(1f, none[6], 1e-5f); assertEquals(1f, none[12], 1e-5f); assertEquals(0f, none[4], 1e-5f)
        // black & white: every output channel uses the same weights
        val mono = FilterSpecs.of(VFilter.MONO).m
        for (c in 0..2) { assertEquals(mono[c], mono[3 + c], 1e-5f); assertEquals(mono[c], mono[6 + c], 1e-5f) }
        // Media3 layout is column-major 4×4
        val m3 = FilterSpecs.media3Matrix(floatArrayOf(1f, 2f, 3f, 4f, 5f, 6f, 7f, 8f, 9f))
        assertEquals(2f, m3[4], 0f); assertEquals(4f, m3[1], 0f); assertEquals(1f, m3[15], 0f)
        // contrast > 0 pushes the offset negative (darker darks)
        assertTrue(FilterSpecs.androidMatrix(VFilter.NOIR)[4] < 0f)
        VFilter.entries.forEach { assertEquals(20, FilterSpecs.androidMatrix(it).size) }
    }

    private fun pcm16(vararg v: Short): ByteBuffer {
        val b = ByteBuffer.allocateDirect(v.size * 2).order(ByteOrder.nativeOrder())
        v.forEach { b.putShort(it) }; b.flip(); return b
    }

    private fun gain(volume: Float, fadeIn: Long = 0, fadeOut: Long = 0, total: Long = 0): AudioProcessor {
        val k = Class.forName("com.ghostsensei.drive.edit.video.GainProcessor")
        val ctor = k.getDeclaredConstructor(Float::class.java, Long::class.java, Long::class.java, Long::class.java)
        ctor.isAccessible = true
        return ctor.newInstance(volume, fadeIn, fadeOut, total) as AudioProcessor
    }

    @Test fun gainScalesPcm() {
        val p = gain(0.5f)
        p.configure(AudioProcessor.AudioFormat(1000, 2, C.ENCODING_PCM_16BIT))
        p.flush()
        assertTrue(p.isActive)
        p.queueInput(pcm16(1000, -1000, 20000, 30000))
        val out = p.output.order(ByteOrder.nativeOrder())
        assertEquals(500, out.short.toInt()); assertEquals(-500, out.short.toInt()); assertEquals(10000, out.short.toInt()); assertEquals(15000, out.short.toInt())
        // 200 % clips instead of wrapping around
        val loud = gain(2f)
        loud.configure(AudioProcessor.AudioFormat(1000, 1, C.ENCODING_PCM_16BIT)); loud.flush()
        loud.queueInput(pcm16(30000))
        assertEquals(Short.MAX_VALUE.toInt(), loud.output.order(ByteOrder.nativeOrder()).short.toInt())
        // volume 1 with no fades does nothing (inactive)
        val unity = gain(1f)
        unity.configure(AudioProcessor.AudioFormat(1000, 1, C.ENCODING_PCM_16BIT))
        assertTrue(!unity.isActive)
    }

    @Test fun gainFadesIn() {
        val p = gain(1f, fadeIn = 1000, fadeOut = 1000, total = 3000)   // 1000 Hz → 1 frame = 1 ms
        p.configure(AudioProcessor.AudioFormat(1000, 1, C.ENCODING_PCM_16BIT)); p.flush()
        val samples = ShortArray(3000) { 10000 }
        p.queueInput(pcm16(*samples))
        val out = p.output.order(ByteOrder.nativeOrder())
        val got = IntArray(3000) { out.short.toInt() }
        assertEquals(0, got[0])
        assertEquals(5000.0, got[500].toDouble(), 20.0)
        assertEquals(10000, got[1500])
        assertEquals(5000.0, got[2500].toDouble(), 20.0)
        assertTrue(got[2999] < 50)
    }

    private fun clip(id: String, src: Long) = VClip(id, "m:$id", "$id.mp4", "/x/$id.mp4", src, 1920, 1080)

    @Test fun compositionBuilds() {
        val p = VProject(
            clips = listOf(
                clip("a", 10_000).copy(speed = 2f, filter = VFilter.NOIR.name, volume = 1.5f),
                clip("b", 8_000).copy(startMs = 1_000, endMs = 5_000, transitionIn = VTransition.FADE.name, muted = true),
                clip("c", 4_000).copy(transitionIn = VTransition.SLIDE.name),
            ),
            texts = listOf(VText("t", "Hello", 4_000, 7_000)),
            music = VMusic("f:/tmp/song.m4a", "song", sourceMs = 3_000),
            aspect = "R9_16", rotate = 90, quality = 720, fps = 30, outroFade = true,
        )
        val song = File.createTempFile("song", ".m4a").apply { writeBytes(ByteArray(10)) }
        val c = VideoComposer.build(p, p.clips.map { File(it.path) }, song)
        assertEquals(2, c.sequences.size)
        val seq = c.sequences[0].editedMediaItems
        assertEquals(3, seq.size)
        val a = seq[0]
        assertEquals(10_000L, a.mediaItem.clippingConfiguration.endPositionMs)
        assertTrue(a.effects.videoEffects.any { it is SpeedChangeEffect })
        assertTrue(a.effects.videoEffects.any { it is Contrast })
        assertTrue(a.effects.videoEffects.any { it is Presentation })
        assertTrue(a.effects.videoEffects.any { it is OverlayEffect })   // text 4–5 s is inside clip a (0–5 s)
        assertTrue(a.effects.audioProcessors.any { it is SpeedChangingAudioProcessor })
        val b = seq[1]
        assertEquals(1_000L, b.mediaItem.clippingConfiguration.startPositionMs)
        assertTrue(b.effects.videoEffects.any { it is OverlayEffect })   // and 5–7 s inside clip b
        assertTrue(b.effects.videoEffects.any { it.javaClass.simpleName == "FadeMatrix" })
        assertTrue(seq[2].effects.videoEffects.any { it.javaClass.simpleName == "MotionTransition" })
        assertTrue(seq[2].effects.videoEffects.any { it.javaClass.simpleName == "FadeMatrix" })  // outro
        val music = c.sequences[1]
        assertTrue(music.isLooping)                                   // 3 s of music under 13 s of video
        assertTrue(music.editedMediaItems[0].removeVideo)
        assertEquals(13_000, Timeline.totalMs(p))     // 10 s at 2× + 4 s + 4 s
        song.delete()
    }

    @Test fun compositionWithoutMusicFile() {
        val p = VProject(clips = listOf(clip("a", 5_000)), music = VMusic("m:9", "gone", sourceMs = 9_000))
        val c = VideoComposer.build(p, listOf(File("/x/a.mp4")), null)
        assertEquals(1, c.sequences.size)
        assertTrue(c.sequences[0].editedMediaItems[0].effects.audioProcessors.isEmpty())
    }
}
