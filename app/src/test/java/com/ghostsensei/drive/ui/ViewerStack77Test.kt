package com.ghostsensei.drive.ui

import org.junit.Assert.*
import org.junit.Test

class ViewerStack77Test {
    @Test fun backgroundMiniIsNotAReturnDestinationForANewVideo() {
        val stack = ViewerStack<String>()
        assertEquals("blue", stack.push("red-mini", "blue", rememberCurrent = false))
        assertEquals(0, stack.depth())
        assertNull(stack.pop())
    }
    @Test fun libraryOpenAlsoForgetsOlderHiddenMiniChain() {
        val stack = ViewerStack<String>()
        stack.push(null, "old")
        stack.push("old", "older-mini")
        stack.push("older-mini", "red-mini")
        assertEquals(2, stack.depth())
        stack.push("red-mini", "blue", rememberCurrent = false)
        assertEquals(0, stack.depth())
        assertNull(stack.pop())
    }
    @Test fun foregroundPhotoToVideoStillReturnsToPhoto() {
        val stack = ViewerStack<String>()
        stack.push(null, "photo")
        stack.push("photo", "video")
        assertEquals("photo", stack.pop())
        assertNull(stack.pop())
    }
    @Test fun openingFromListStillClearsPreviousViewers() {
        val stack = ViewerStack<String>()
        stack.push("photo", "video")
        stack.push(null, "new")
        assertEquals(0, stack.depth())
        assertNull(stack.pop())
    }
}
