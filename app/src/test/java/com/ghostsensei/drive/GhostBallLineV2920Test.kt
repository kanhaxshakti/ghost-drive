package com.ghostsensei.drive

import com.ghostsensei.drive.ghostball.GbLineGesture
import com.ghostsensei.drive.ghostball.GbSide
import com.ghostsensei.drive.ghostball.GhostBallLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v2.9.20 Ghost Ball edge line: pull inward to open, vertical drag moves, tap opens; thinner/shorter line; no copy-layer button. */
class GhostBallLineV2920Test {
    private val slop = 8f
    private fun f(rel: String): File = listOf(File("src/main/$rel"), File("app/src/main/$rel")).first { it.exists() }
    private val open = 24f

    @Test fun inwardPullOpensFromLeft() {
        assertEquals(GbLineGesture.OPEN, GhostBallLogic.lineMove(30f, 4f, GbSide.LEFT, slop, open))
        assertEquals(GbLineGesture.NONE, GhostBallLogic.lineMove(15f, 2f, GbSide.LEFT, slop, open))   // not far enough yet
    }

    @Test fun inwardPullOpensFromRight() {
        assertEquals(GbLineGesture.OPEN, GhostBallLogic.lineMove(-30f, -5f, GbSide.RIGHT, slop, open))
        assertEquals(GbLineGesture.NONE, GhostBallLogic.lineMove(30f, 0f, GbSide.RIGHT, slop, open))  // outward: nothing
    }

    @Test fun outwardPullNeverOpens() {
        assertEquals(GbLineGesture.NONE, GhostBallLogic.lineMove(-40f, 0f, GbSide.LEFT, slop, open))
    }

    @Test fun verticalDragMovesTheLine() {
        assertEquals(GbLineGesture.MOVE, GhostBallLogic.lineMove(3f, 20f, GbSide.LEFT, slop, open))
        assertEquals(GbLineGesture.MOVE, GhostBallLogic.lineMove(-2f, -40f, GbSide.RIGHT, slop, open))
        // diagonal: dominant axis decides
        assertEquals(GbLineGesture.MOVE, GhostBallLogic.lineMove(26f, 40f, GbSide.LEFT, slop, open))
        assertEquals(GbLineGesture.OPEN, GhostBallLogic.lineMove(40f, 26f, GbSide.LEFT, slop, open))
    }

    @Test fun smallJitterDecidesNothing() {
        assertEquals(GbLineGesture.NONE, GhostBallLogic.lineMove(3f, 5f, GbSide.LEFT, slop, open))
    }

    @Test fun tapAndInwardReleaseOpen() {
        assertTrue(GhostBallLogic.lineReleaseOpens(0f, GbSide.LEFT, slop))      // tap
        assertTrue(GhostBallLogic.lineReleaseOpens(2f, GbSide.RIGHT, slop))     // tap with jitter
        assertTrue(GhostBallLogic.lineReleaseOpens(12f, GbSide.LEFT, slop))     // short inward swipe
        assertTrue(GhostBallLogic.lineReleaseOpens(-12f, GbSide.RIGHT, slop))
        assertFalse(GhostBallLogic.lineReleaseOpens(-20f, GbSide.LEFT, slop))   // outward flick
        assertFalse(GhostBallLogic.lineReleaseOpens(20f, GbSide.RIGHT, slop))
    }

    @Test fun lineIsThinnerAndShorterButEasyToGrab() {
        // 2.9.19: glow 9 dp, core 4 dp, 60 dp long, 26 x 92 dp touch window
        assertEquals(6.3f, GhostBallLogic.LINE_GLOW_W_DP, 0.01f)       // -30 %
        assertEquals(2.8f, GhostBallLogic.LINE_CORE_W_DP, 0.01f)       // -30 %
        assertEquals(48f, GhostBallLogic.LINE_HALF_LEN_DP * 2, 0.01f)  // -20 %
        assertTrue(GhostBallLogic.LINE_TOUCH_W_DP >= 24f)
        assertTrue(GhostBallLogic.LINE_TOUCH_H_DP >= GhostBallLogic.LINE_HALF_LEN_DP * 2 + 20f)
        assertEquals(24f, GhostBallLogic.LINE_PULL_OPEN_DP, 0f)
    }

    @Test fun copyLayerButtonIsGone() {
        val src = f("java/com/ghostsensei/drive/ghostball/GhostBallView.kt").readText()
        assertFalse(src.contains("Start copy layer"))
        assertFalse(src.contains("drawCopyChip"))
        assertFalse(src.contains("chooseCopyApp"))
        // the automatic capture request on the first effect stays
        val svc = f("java/com/ghostsensei/drive/ghostball/GhostBallService.kt").readText()
        assertTrue(svc.contains("askCaptureConsent()"))
        f("assets/i18n").listFiles()!!.filter { it.name.endsWith(".json") }.forEach {
            assertFalse(it.name, it.readText().contains("\"Start copy layer\""))
        }
    }
}
