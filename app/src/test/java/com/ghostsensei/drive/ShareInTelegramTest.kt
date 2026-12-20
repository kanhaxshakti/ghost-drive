package com.ghostsensei.drive

import com.ghostsensei.drive.ui.ShareInTelegram
import com.ghostsensei.drive.ui.TgChat
import org.junit.Assert.assertEquals
import org.junit.Test

/** v2.9.49: Share in Telegram picker search — pure filter logic. */
class ShareInTelegramTest {

    private val chats = listOf(
        TgChat(1L, "Kanha", "Person", "@kanha_dev"),
        TgChat(2L, "Anime Fans", "Group", ""),
        TgChat(3L, "Ghost Drive Updates", "Channel", ""),
        TgChat(4L, "Riya Sharma", "Person", ""),
    )

    @Test
    fun blankQueryReturnsEverything() {
        assertEquals(4, ShareInTelegram.filter(chats, "").size)
        assertEquals(4, ShareInTelegram.filter(chats, "   ").size)
    }

    @Test
    fun titleMatchIsCaseInsensitive() {
        assertEquals(listOf(2L), ShareInTelegram.filter(chats, "anime").map { it.id })
        assertEquals(listOf(4L), ShareInTelegram.filter(chats, "RIYA").map { it.id })
    }

    @Test
    fun usernameMatchFindsPeople() {
        assertEquals(listOf(1L), ShareInTelegram.filter(chats, "@kanha").map { it.id })
    }

    @Test
    fun noMatchIsEmpty() {
        assertEquals(0, ShareInTelegram.filter(chats, "zzzz").size)
    }
}
