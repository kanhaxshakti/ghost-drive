package com.ghostsensei.drive

import com.ghostsensei.drive.edit.video.FilterSpecs
import com.ghostsensei.drive.edit.video.TextAnim
import com.ghostsensei.drive.edit.video.VFilter
import com.ghostsensei.drive.edit.video.VProject
import com.ghostsensei.drive.edit.video.VText
import com.ghostsensei.drive.edit.video.VTransition
import com.ghostsensei.drive.edit.video.VideoAnimMath
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.7 video material: text animation curves, edge motion, filters, audio, defaults. */
class EditMaterialVideoTest {
    @Test fun textAnimationCurves() {
        val len = 3000L
        // fade: 0 at the start, 1 in the middle, 0 at the end
        assertEquals(0f, VideoAnimMath.text(TextAnim.FADE, 0, len).alpha, 1e-4f)
        assertEquals(1f, VideoAnimMath.text(TextAnim.FADE, 1500, len).alpha, 1e-4f)
        assertEquals(0f, VideoAnimMath.text(TextAnim.FADE, len, len).alpha, 1e-4f)
        // slide rises into place
        assertTrue(VideoAnimMath.text(TextAnim.SLIDE, 0, len).dy < 0f)
        assertEquals(0f, VideoAnimMath.text(TextAnim.SLIDE, 1000, len).dy, 1e-4f)
        // pop overshoots then settles
        val peak = (0..450 step 10).maxOf { VideoAnimMath.text(TextAnim.POP, it.toLong(), len).scale }
        assertTrue(peak > 1.05f)
        assertEquals(1f, VideoAnimMath.text(TextAnim.POP, 1500, len).scale, 1e-4f)
        // typewriter reveals characters over time
        val a = VideoAnimMath.text(TextAnim.TYPEWRITER, 100, len).chars; val b = VideoAnimMath.text(TextAnim.TYPEWRITER, 1500, len).chars
        assertTrue(a < b); assertEquals(1f, VideoAnimMath.text(TextAnim.TYPEWRITER, 2500, len).chars, 1e-4f)
        assertEquals(0, VideoAnimMath.typed("hello", 0f)); assertEquals(5, VideoAnimMath.typed("hello", 1f)); assertEquals(2, VideoAnimMath.typed("hello", 0.5f))
        // none = always fully shown; outside the window = hidden
        assertEquals(1f, VideoAnimMath.text(TextAnim.NONE, 0, len).alpha, 0f)
        assertEquals(0f, VideoAnimMath.text(TextAnim.FADE, -5, len).alpha, 0f)
        // a very short window still works
        assertTrue(VideoAnimMath.text(TextAnim.POP, 50, 100).alpha in 0f..1f)
    }

    @Test fun edgeMotion() {
        val none = VideoAnimMath.motion(VTransition.SLIDE, VTransition.SLIDE, 0f, 0f)
        assertEquals(0f, none[0], 0f); assertEquals(1f, none[2], 0f)
        assertEquals(2f, VideoAnimMath.motion(VTransition.SLIDE, VTransition.NONE, 1f, 0f)[0], 1e-5f)       // starts one width right
        assertEquals(-2f, VideoAnimMath.motion(VTransition.NONE, VTransition.SLIDE, 0f, 1f)[0], 1e-5f)      // leaves to the left
        assertEquals(-2f, VideoAnimMath.motion(VTransition.SLIDE_RIGHT, VTransition.NONE, 1f, 0f)[0], 1e-5f)
        assertEquals(-2f, VideoAnimMath.motion(VTransition.SLIDE_UP, VTransition.NONE, 1f, 0f)[1], 1e-5f)
        assertEquals(1.5f, VideoAnimMath.motion(VTransition.ZOOM, VTransition.NONE, 1f, 0f)[2], 1e-5f)
        assertTrue(VideoAnimMath.motion(VTransition.ZOOM_OUT, VTransition.NONE, 1f, 0f)[2] < 1f)
        val spin = VideoAnimMath.motion(VTransition.SPIN, VTransition.NONE, 0.5f, 0f); assertEquals(90f, spin[3], 1e-4f)
        // the fade/move split covers every transition sensibly
        assertTrue(VTransition.DISSOLVE.fades && !VTransition.DISSOLVE.moves)
        assertTrue(VTransition.SLIDE_UP.moves && !VTransition.SLIDE_UP.fades)
        assertTrue(!VTransition.NONE.fades && !VTransition.NONE.moves)
    }

    @Test fun filtersAudioAndDefaults() {
        VFilter.entries.forEach { assertEquals(20, FilterSpecs.androidMatrix(it).size) }
        listOf(VFilter.BW_HIGH, VFilter.BW_SOFT).forEach { f ->
            val m = FilterSpecs.of(f).m; assertEquals(m[0], m[3], 1e-5f); assertEquals(m[3], m[6], 1e-5f)
        }
        assertTrue(VFilter.entries.size >= 18)
        assertEquals(0.35f, VideoAnimMath.duckedVolume(1f, true, true), 1e-5f)
        assertEquals(1f, VideoAnimMath.duckedVolume(1f, true, false), 0f)
        assertEquals(1f, VideoAnimMath.duckedVolume(1f, false, true), 0f)
        assertEquals(1080, VideoAnimMath.qualityFromPref("high")); assertEquals(720, VideoAnimMath.qualityFromPref(" Medium "))
        assertEquals(480, VideoAnimMath.qualityFromPref("low")); assertEquals(null, VideoAnimMath.qualityFromPref("")); assertEquals(null, VideoAnimMath.qualityFromPref(null))
        // a v2.6 project without the new fields still loads (defaults)
        val old = """{"clips":[],"texts":[{"id":"a","text":"hi","startMs":0,"endMs":1000}]}"""
        val p = Json { ignoreUnknownKeys = true }.decodeFromString(VProject.serializer(), old)
        assertEquals("NONE", p.texts[0].anim); assertEquals(false, p.duckMusic); assertEquals(0f, p.texts[0].x, 0f)
        val t = VText("b", "🔥", 0, 1000, sticker = true, anim = TextAnim.POP.name)
        assertEquals(t, Json.decodeFromString(VText.serializer(), Json.encodeToString(VText.serializer(), t)))
    }
}
