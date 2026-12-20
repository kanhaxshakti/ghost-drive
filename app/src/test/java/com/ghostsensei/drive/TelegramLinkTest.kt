package com.ghostsensei.drive

import com.ghostsensei.drive.core.TelegramLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TelegramLinkTest {
    @Test fun serverIdIsTdlibIdShr20() {
        assertEquals(1L, TelegramLink.serverMessageId(1L shl 20))
        assertEquals(12345L, TelegramLink.serverMessageId(12345L shl 20))
        assertEquals(Int.MAX_VALUE.toLong(), TelegramLink.serverMessageId(Int.MAX_VALUE.toLong() shl 20))
        assertEquals(987654L, TelegramLink.serverMessageId(1035630280704L))
    }

    @Test fun localOrInvalidIdsHaveNoServerId() {
        assertNull(TelegramLink.serverMessageId(0L))
        assertNull(TelegramLink.serverMessageId(-1L))
        assertNull(TelegramLink.serverMessageId((5L shl 20) + 1))   // yet-to-send local message
        assertNull(TelegramLink.serverMessageId((5L shl 20) or 4L)) // scheduled message
    }

    @Test fun links() {
        assertEquals("tg://openmessage?user_id=777000123&message_id=42", TelegramLink.savedMessageLink(777000123L, 42L shl 20))
        assertNull(TelegramLink.savedMessageLink(0L, 42L shl 20))
        assertNull(TelegramLink.savedMessageLink(777000123L, (42L shl 20) + 3))
        assertEquals("tg://openmessage?user_id=777000123", TelegramLink.savedChatLink(777000123L))
        assertNull(TelegramLink.savedChatLink(0L))
    }
}
