package com.ghostsensei.drive

import com.ghostsensei.drive.ui.ChatImeMath
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatImeMathTest {
    @Test fun staleFrameCannotReopenGapWhenDeliveredKeyboardCloses() {
        assertEquals(700, ChatImeMath.bottomPx(700, 48, 700, true))
        assertEquals(150, ChatImeMath.bottomPx(150, 48, 700, true))
        assertEquals(48, ChatImeMath.bottomPx(0, 48, 700, true))
    }
    @Test fun frameFallbackRemainsForWindowsWithoutImeInsets() {
        assertEquals(700, ChatImeMath.bottomPx(0, 48, 700, false))
        assertEquals(48, ChatImeMath.bottomPx(0, 48, 0, false))
    }
    @Test fun directInsetAlwaysWinsOverStaleLargerFrame() {
        assertEquals(300, ChatImeMath.bottomPx(300, 48, 700))
        assertEquals(0, ChatImeMath.bottomPx(-1, -1, -1, true))
    }
}
