package com.ghostsensei.drive.ai

import android.content.Context
import android.net.Uri
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.chat.LangPick
import com.ghostsensei.drive.ai.chat.PhotoOpRouter
import com.ghostsensei.drive.ai.chat.ReplyLang
import com.ghostsensei.drive.core.formatBytes
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * v2.7: a chat-started edit posts its result back into the chat — thumbnail (tap to open) + "Drive mein save ho
 * gaya" — or an honest error, in the chat's language.
 */
object ChatResults {
    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun langOf(sid: Long): ReplyLang {
        LangPick.decode(Graph.prefs.chatLang(sid))?.takeIf { it.script != "auto" }?.let { return it.lang }
        val last = AiChat.dao.lastMessages(sid, 6).firstOrNull { it.fromUser }?.text.orEmpty()
        return com.ghostsensei.drive.ai.chat.ChatLang.detect(last)?.lang ?: when (Graph.prefs.lang.value) {
            com.ghostsensei.drive.data.AppLang.HINDI -> ReplyLang.HINDI
            com.ghostsensei.drive.data.AppLang.ENGLISH -> ReplyLang.ENGLISH
            else -> ReplyLang.HINGLISH
        }
    }

    suspend fun done(context: Context, sid: Long, op: String, out: File, uri: Uri) {
        val l = langOf(sid)
        val label = PhotoOpRouter.label(op, l)
        val mime = if (out.name.endsWith(".png", true)) "image/png" else "image/jpeg"
        val att = ChatAttachment.phone(uri.toString(), out.name, "IMAGE", out.length(), mime)
        val text = when (l) {
            ReplyLang.HINDI -> "✅ $label हो गया: **${out.name}** (${formatBytes(out.length())})\nड्राइव में सेव हो गया — अपलोड पूरा होते ही फ़ाइलों में दिखेगा। फ़ोटो पर टैप करके खोलिए।"
            ReplyLang.ENGLISH -> "✅ $label done: **${out.name}** (${formatBytes(out.length())})\nSaved to your drive — it shows in your files once the upload finishes. Tap the photo to open it."
            else -> "✅ $label ho gaya: **${out.name}** (${formatBytes(out.length())})\nDrive mein save ho gaya — upload hote hi files mein dikhega. Photo pe tap karke kholo."
        }
        AiChat.dao.insertMessage(AiMessageEntity(sessionId = sid, fromUser = false, text = text, createdAt = System.currentTimeMillis(),
            action = json.encodeToString(StoredAction("result", listOf(att.key), op = op, attachments = listOf(att), summary = label)), actionDone = true,
            meta = "on-device"))
    }

    suspend fun failed(sid: Long, op: String, name: String, error: String) {
        val l = langOf(sid)
        val label = PhotoOpRouter.label(op, l)
        val text = when (l) {
            ReplyLang.HINDI -> "⚠️ **$name** पर $label नहीं हो पाया: $error"
            ReplyLang.ENGLISH -> "⚠️ Couldn't do $label on **$name**: $error"
            else -> "⚠️ **$name** pe $label nahi ho paya: $error"
        }
        AiChat.dao.insertMessage(AiMessageEntity(sessionId = sid, fromUser = false, text = text, createdAt = System.currentTimeMillis(), status = "done", meta = "on-device"))
    }
}
