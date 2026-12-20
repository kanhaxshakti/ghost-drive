package com.ghostsensei.drive.core

/**
 * v2.7: the line every Ghost Drive upload carries in its Telegram caption, every single time, so nobody
 * deletes the message in Telegram by mistake (deleting it there removes the file from Ghost Drive too).
 *
 * Layout of a built caption (lines): [user text] / [metadata lines] / warning. Telegram's 1024-char limit:
 * the user text is trimmed first; metadata and the warning are never cut.
 * [strip] removes the warning on read (any of the 3 language variants, matched on the "📁 Ghost Drive" prefix)
 * so it never shows inside the app as a caption / description / tag.
 * Not used for the ghostdrive-index file (own caption) or share-link channel copies (captions stripped there).
 */
object UploadCaption {
    const val PREFIX = "📁 Ghost Drive"
    const val MAX = 1024
    const val HINGLISH = "📁 Ghost Drive file — ise delete mat karna. Yahan se delete kiya to Ghost Drive se bhi hat jayegi."
    const val ENGLISH = "📁 Ghost Drive file — don't delete this. Deleting it here also removes it from Ghost Drive."
    const val HINDI = "📁 Ghost Drive फ़ाइल — इसे डिलीट मत करना। यहाँ से डिलीट किया तो Ghost Drive से भी हट जाएगी।"
    val ALL = listOf(HINGLISH, ENGLISH, HINDI)

    /** [lang]: 0 English, 1 Hinglish (default), 2 Hindi — same codes as UploadLimits. */
    fun warning(lang: Int = 1): String = when (lang) { 0 -> ENGLISH; 2 -> HINDI; else -> HINGLISH }

    fun isWarningLine(line: String): Boolean = line.trimStart().startsWith(PREFIX)

    /** The caption to send: user text (trimmed to fit), metadata (never cut), warning (always present). */
    fun build(userText: String = "", metadata: String = "", lang: Int = 1): String {
        val warn = warning(lang)
        val meta = strip(metadata).trim()
        val fixed = listOf(meta, warn).filter { it.isNotEmpty() }.joinToString("\n")
        var user = strip(userText).trim()
        if (user.isEmpty()) return fixed
        val room = MAX - fixed.length - 1   // 1 = the newline before the fixed part
        if (room <= 0) return fixed
        if (user.length > room) {
            var cut = if (room > 1) room - 1 else room
            // never split a surrogate pair (emoji)
            if (cut > 0 && Character.isHighSurrogate(user[cut - 1])) cut--
            user = user.substring(0, cut).trimEnd() + if (room > 1) "…" else ""
        }
        return if (user.isEmpty()) fixed else user + "\n" + fixed
    }

    /** The caption as the app shows / parses it: every warning line removed, blank edges trimmed. */
    fun strip(caption: String?): String {
        if (caption.isNullOrEmpty()) return ""
        if (!caption.contains(PREFIX)) return caption
        return caption.split('\n').filterNot { isWarningLine(it) }.joinToString("\n").trim()
    }

    fun hasWarning(caption: String?): Boolean = caption != null && caption.split('\n').any { isWarningLine(it) }
}
