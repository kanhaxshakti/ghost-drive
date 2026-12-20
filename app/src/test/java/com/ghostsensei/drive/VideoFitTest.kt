package com.ghostsensei.drive

import com.ghostsensei.drive.player.VideoFit
import org.junit.Assert.assertEquals
import org.junit.Test

class VideoFitTest {
    @Test fun portraitPhone_169Video_touchesLeftRight_withBarsAboveBelow() {
        val (w, h) = VideoFit.fit(1080f, 2340f, 16f / 9f)
        assertEquals(1080f, w, 0.01f); assertEquals(607.5f, h, 0.01f)
    }
    @Test fun landscapePhone_169Video_touchesTopBottom() {
        val (w, h) = VideoFit.fit(2340f, 1080f, 16f / 9f)
        assertEquals(1920f, w, 0.01f); assertEquals(1080f, h, 0.01f)
    }
    @Test fun squareVideo_portrait() {
        val (w, h) = VideoFit.fit(1080f, 2340f, 1f)
        assertEquals(1080f, w, 0.01f); assertEquals(1080f, h, 0.01f)
    }
    @Test fun portraitVideo_portraitPhone_touchesTopBottomOrSides() {
        val (w, h) = VideoFit.fit(1080f, 2340f, 9f / 16f)
        assertEquals(1080f, w, 0.01f); assertEquals(1920f, h, 0.01f)
    }
    @Test fun badRatio_fallsBackTo169() {
        val (w, _) = VideoFit.fit(1080f, 2340f, Float.NaN)
        assertEquals(1080f, w, 0.01f)
    }
}
