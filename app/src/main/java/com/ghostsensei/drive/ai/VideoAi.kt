package com.ghostsensei.drive.ai

import android.content.Context
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.data.ItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ConcurrentHashMap

/**
 * v2.9.8 (Kanha): Ghost AI watches a video and tells, in as much detail as it can, what happens in it — only after
 * the user allows it for that video. The video goes to the AI service of Ghost AI Online (the user's own key) with
 * its sound; afterwards the user can keep chatting about it. The phone's temporary copy is deleted right after.
 */
object VideoAi {
    /** The AI service takes files up to 2 GB; stay a bit under. */
    const val MAX_BYTES = 1_900_000_000L

    /** chat session → the uploaded video (valid on the service for about 2 days) for follow-up questions */
    val sessionVideo = ConcurrentHashMap<Long, OnlineAi.FilePart>()
    /** video message ids the user allowed this run (the dialog asks once per video) */
    val allowed: MutableSet<Long> = java.util.Collections.newSetFromMap(ConcurrentHashMap())

    /** Detailed watching instructions (pure, tested). */
    fun prompt(question: String?): String = buildString {
        append("Watch this whole video carefully, with its sound, and describe it in as much detail as you can — the smallest details matter. ")
        append("Cover: 1) a short summary; 2) the story / what happens, as a timeline with timestamps (mm:ss); 3) every scene and setting (place, time of day, lighting); ")
        append("4) the people and characters (how they look, clothes, expressions, what each one does), animals and important objects; 5) actions and movements; ")
        append("6) any text on screen (read it out exactly) and logos/signs; 7) the audio: dialogue (quote key lines, in their language), narration, music, sound effects; ")
        append("8) camera work and editing (cuts, angles, effects); 9) the mood and the message of the video. Don't invent anything you can't see or hear; say when something is unclear.")
        if (!question.isNullOrBlank()) append(" The user also asks: \"").append(question.trim().take(500)).append("\" — answer that too.")
    }

    fun mimeOf(item: ItemEntity): String = item.mime.takeIf { it.startsWith("video/") } ?: "video/mp4"

    sealed interface Check { data object Ok : Check; data object NeedsOnline : Check; data object TooBig : Check }

    fun check(item: ItemEntity, onlineReady: Boolean): Check = when {
        !onlineReady -> Check.NeedsOnline
        item.size > MAX_BYTES -> Check.TooBig
        else -> Check.Ok
    }

    fun needsOnlineText(): String = tr(
        "Video understanding needs Ghost AI Online: add your own AI key in Settings › Ghost AI, then try again.",
        "Video samajhne ke liye Ghost AI Online chahiye: Settings › Ghost AI mein apni AI key daalo, phir try karo.",
        "वीडियो समझने के लिए Ghost AI Online चाहिए: Settings › Ghost AI में अपनी AI key डालें, फिर कोशिश करें।",
    )

    fun tooBigText(): String = tr(
        "This video is too big for the AI service (limit about 1.9 GB).",
        "Ye video AI service ke liye bahut badi hai (limit lagbhag 1.9 GB).",
        "यह वीडियो AI सेवा के लिए बहुत बड़ा है (सीमा लगभग 1.9 GB)।",
    )

    /** Runs the analysis into a new assistant message of [sid]; progress is shown in that message. */
    suspend fun analyze(context: Context, sid: Long, item: ItemEntity, question: String?) = withContext(Dispatchers.IO) {
        val dao = AiChat.dao
        val now = System.currentTimeMillis()
        dao.insertMessage(com.ghostsensei.drive.ai.AiMessageEntity(sessionId = sid, fromUser = true, text = "🎬 " + item.name + (question?.takeIf { it.isNotBlank() }?.let { "\n$it" } ?: ""), createdAt = now))
        val mid = dao.insertMessage(com.ghostsensei.drive.ai.AiMessageEntity(sessionId = sid, fromUser = false, text = "", createdAt = now + 1, status = "writing", actionDone = true))
        fun status(s: String) { AiChat.live.value = AiChat.live.value + (mid to "_${s}_") }
        val t0 = System.currentTimeMillis()
        when (check(item, OnlineAi.ready)) {
            Check.NeedsOnline -> { dao.updateMessage(mid, needsOnlineText(), "done", ""); AiChat.live.value = AiChat.live.value - mid; return@withContext }
            Check.TooBig -> { dao.updateMessage(mid, tooBigText(), "done", ""); AiChat.live.value = AiChat.live.value - mid; return@withContext }
            Check.Ok -> Unit
        }
        val repo = Graph.repo
        try {
            status(tr("Getting the video ready…", "Video taiyaar ho rahi hai…", "वीडियो तैयार हो रहा है…"))
            val local = repo.downloadLocal(item, priority = 32) { d, tot -> if (tot > 0) status(tr("Getting the video ready… ", "Video taiyaar ho rahi hai… ", "वीडियो तैयार हो रहा है… ") + "${(d * 100 / tot).coerceIn(0, 100)}%") }
            val (_, uri) = OnlineAi.uploadFile(local, mimeOf(item),
                onProgress = { p -> status(tr("Sending to AI… ", "AI ko bhej rahe hain… ", "AI को भेज रहे हैं… ") + "$p%") },
                onProcessing = { status(tr("AI is watching the video…", "AI video dekh raha hai…", "AI वीडियो देख रहा है…")) })
            val part = OnlineAi.FilePart(uri, mimeOf(item))
            sessionVideo[sid] = part
            status(tr("AI is watching the video…", "AI video dekh raha hai…", "AI वीडियो देख रहा है…"))
            val system = GhostAiPrompt.base(Graph.prefs.userName.value) + " " + com.ghostsensei.drive.ai.chat.ChatLang.rule(AiChat.langFor(sid, question ?: ""))
            val answer = OnlineAi.stream(system, listOf(OnlineAi.Turn(true, prompt(question))), files = listOf(part), maxTokens = 8192) { p ->
                AiChat.live.value = AiChat.live.value + (mid to p)
            }
            val secs = (System.currentTimeMillis() - t0) / 1000.0
            dao.updateMessage(mid, answer.ifBlank { OnlineAi.refusalText() }, "done", "%.1f s".format(secs))
        } catch (e: Exception) {
            dao.updateMessage(mid, "⚠️ " + (e.message ?: "video error"), "error", "")
        } finally {
            AiChat.live.value = AiChat.live.value - mid
            // the app keeps no video: drop the phone's temporary copy (the video stays in Telegram)
            if (!Graph.prefs.isPermanentDownload(item.messageId, item.fileId)) runCatching { repo.td().send(TdApi.DeleteFile(item.fileId)) }
            runCatching { java.io.File(context.cacheDir, "joined/${item.messageId}").deleteRecursively() }
        }
    }
}
