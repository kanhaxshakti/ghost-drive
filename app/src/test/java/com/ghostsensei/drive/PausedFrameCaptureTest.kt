package com.ghostsensei.drive

import com.ghostsensei.drive.player.adjust.PausedFrame
import com.ghostsensei.drive.player.adjust.PausedFrameCapture
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class PausedFrameCaptureTest {
    private val frame = PausedFrame(1, 1, ByteBuffer.allocateDirect(4), 291_000_000)
    @Test fun captureIsOneShotNotOneReadbackPerSliderEvent() {
        val capture = PausedFrameCapture(); var count = 0
        capture.request { count++ }
        assertTrue(capture.wanted())
        val request = capture.begin()!!
        capture.publish(request, frame); capture.publish(request, frame)
        assertEquals(1, count); assertFalse(capture.wanted())
    }
    @Test fun seekResumeOrNewItemRejectsPendingCapture() {
        val capture = PausedFrameCapture(); var count = 0
        capture.request { count++ }; val request = capture.begin()!!
        capture.invalidate(); capture.publish(request, frame)
        assertEquals(0, count); assertFalse(capture.wanted())
    }
    @Test fun freshRequestAfterInvalidationPublishesOnlyToCurrentOwner() {
        val capture = PausedFrameCapture(); var oldCount = 0; var currentCount = 0
        capture.request { oldCount++ }; capture.invalidate(); capture.request { currentCount++ }
        capture.publish(capture.begin()!!, frame)
        assertEquals(0, oldCount); assertEquals(1, currentCount)
    }
    @Test fun oldGpuReadbackCannotConsumeNewSeekRequest() {
        val capture = PausedFrameCapture(); var oldCount = 0; var newCount = 0
        capture.request { oldCount++ }; val old = capture.begin()!!
        capture.invalidate(); capture.request { newCount++ }
        capture.publish(old, frame)
        assertEquals(0, oldCount); assertEquals(0, newCount); assertTrue(capture.wanted())
        capture.publish(capture.begin()!!, frame); assertEquals(1, newCount)
    }

}
