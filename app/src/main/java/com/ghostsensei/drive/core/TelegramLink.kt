package com.ghostsensei.drive.core

/**
 * v2.7.3 "Show in Telegram": deep links into the official Telegram app.
 *
 * Every Ghost Drive file is a message in the user's Saved Messages (their own private chat).
 * TDLib message ids for messages that exist on the server are `serverId shl 20`; the low 20 bits
 * are non-zero only for local / still-sending / scheduled messages, which the server (and so the
 * Telegram app) does not know yet. getMessageLink does not work for private chats, so we build
 * Telegram's own `tg://openmessage` link, which Telegram Android opens and scrolls to the message.
 */
object TelegramLink {
    private const val SERVER_SHIFT = 20
    private const val LOCAL_MASK = (1L shl SERVER_SHIFT) - 1

    /** The server-side message id for a TDLib message id, or null when it is not a server message yet. */
    fun serverMessageId(tdlibMessageId: Long): Long? {
        if (tdlibMessageId <= 0L) return null
        if (tdlibMessageId and LOCAL_MASK != 0L) return null
        val id = tdlibMessageId shr SERVER_SHIFT
        return if (id in 1..Int.MAX_VALUE.toLong()) id else null
    }

    /** tg://openmessage?user_id=<me>&message_id=<serverId> — Saved Messages, scrolled to that message. */
    fun savedMessageLink(myUserId: Long, tdlibMessageId: Long): String? {
        if (myUserId <= 0L) return null
        val sid = serverMessageId(tdlibMessageId) ?: return null
        return "tg://openmessage?user_id=$myUserId&message_id=$sid"
    }

    /** tg://openmessage?user_id=<me> — just opens Saved Messages (fallback for apps that ignore message_id). */
    fun savedChatLink(myUserId: Long): String? =
        if (myUserId > 0L) "tg://openmessage?user_id=$myUserId" else null
}
