package com.ghostsensei.drive.ui

/** v2.9.17: the pure numbers behind [rememberChatImeBottom] (unit-tested). */
object ChatImeMath {
    /** Keyboard height seen in the window frame; a gap under ~15 % of the window is a nav bar, not a keyboard. */
    fun frameKeyboardPx(rootHeight: Int, visibleBottom: Int): Int {
        val hidden = (rootHeight - visibleBottom).coerceAtLeast(0)
        return if (rootHeight > 0 && hidden > rootHeight * 0.15f) hidden else 0
    }

    /** Space to keep under the chat: the delivered keyboard inset wins; else the frame reading; never less than the nav bar. */
    fun bottomPx(imePx: Int, navPx: Int, frameKeyboardPx: Int, receivedImeInset: Boolean = false): Int {
        // A stale visible-frame reading must not reopen the gap after a delivered IME closes.
        val kb = if (imePx > 0 || receivedImeInset) imePx else frameKeyboardPx
        return maxOf(kb, navPx, 0)
    }
}
