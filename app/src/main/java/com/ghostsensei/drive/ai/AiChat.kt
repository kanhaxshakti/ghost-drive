package com.ghostsensei.drive.ai

import android.content.Context
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.core.FileKind
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.data.ThemeMode
import com.ghostsensei.drive.edit.EditJobs
import com.ghostsensei.drive.ai.chat.ChatLang
import com.ghostsensei.drive.ai.chat.ChatTools
import com.ghostsensei.drive.ai.chat.FileFact
import com.ghostsensei.drive.ai.chat.FillerFilter
import com.ghostsensei.drive.ai.chat.Grounding
import com.ghostsensei.drive.ai.chat.Honesty
import com.ghostsensei.drive.ai.chat.LangPick
import com.ghostsensei.drive.ai.chat.PhotoOpRouter
import com.ghostsensei.drive.ai.chat.ReplyLang
import com.ghostsensei.drive.ai.chat.ToolCall
import com.ghostsensei.drive.ai.chat.ToolParse
import com.ghostsensei.drive.ai.chat.ToolTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** Commands from the AI to an open player (e.g. "volume 200% kar do"). */
object PlayerBus {
    @Volatile var openItemId: Long = 0L
    val volume = MutableSharedFlow<Int>(extraBufferCapacity = 4)
}

/** v2.6: the chat asks the screen to open the picker (no file for a command) or to open a file ("play karo"). */
object AttachBus {
    data class PickRequest(val sessionId: Long, val messageId: Long, val command: String, val filter: PickFilter, val min: Int, val keep: List<ChatAttachment>)
    data class OpenRequest(val item: ItemEntity? = null, val uri: String? = null, val mime: String? = null)
    val pick = MutableStateFlow<PickRequest?>(null)
    val open = MutableSharedFlow<OpenRequest>(extraBufferCapacity = 4)
}

/** Opens the photo/video editor for a drive item (the Drive screen listens). */
object EditorBus {
    val open = MutableStateFlow<Long?>(null)
    /** v2.7: the photo editor tab to open with ("AI", "AI_ERASE"); read once by the screen that opens the editor */
    val tool = MutableStateFlow<String?>(null)
}

/**
 * Ghost AI chat: parse → act instantly for drive commands, how-tos and settings; the language model only for
 * free questions, generated in [AiGenerationService] so leaving the screen or app never cuts the answer.
 * Everything is saved in [AiDb].
 */
object AiChat {
    private val json = Json { ignoreUnknownKeys = true }
    val dao: AiDao get() = AiDb.get(Graph.app).dao()
    /** live text of messages being written (id → text so far) */
    val live = MutableStateFlow<Map<Long, String>>(emptyMap())
    /** how many chat screens are open (completion notification only when none) */
    val visibleScreens = AtomicInteger(0)

    data class Ctx(val currentItem: ItemEntity? = null, val folderId: String? = null, val attachments: List<ChatAttachment> = emptyList())

    /** v2.6: files opened from this chat (session → newest last), so "is video" can mean them */
    private val opened = java.util.concurrent.ConcurrentHashMap<Long, MutableList<Pair<Long, ChatAttachment>>>()

    fun noteOpened(sessionId: Long?, item: ItemEntity) {
        if (sessionId == null) return
        opened.getOrPut(sessionId) { java.util.Collections.synchronizedList(ArrayList()) }
            .add(System.currentTimeMillis() to ChatAttachment.drive(item.messageId, item.name, item.kind, item.size))
    }

    fun attachmentOf(item: ItemEntity) = ChatAttachment.drive(item.messageId, item.name, item.kind, item.size)

    /** v2.9.22: the files AND folders of the newest answer that showed any (for "inko Mandir folder me daal do"). */
    private suspend fun lastShownItems(sid: Long): List<DriveItem> {
        val m = dao.lastMessages(sid, 20).firstOrNull { !it.fromUser && (it.itemKeys.contains("m:") || it.itemKeys.contains("f:")) } ?: return emptyList()
        val folders = if (m.itemKeys.contains("f:")) Graph.repo.dao.allFolders() else emptyList()
        return m.itemKeys.split(",").mapNotNull { k ->
            when {
                k.startsWith("m:") -> k.removePrefix("m:").toLongOrNull()?.let { Graph.repo.dao.item(it) }?.let { DriveItem.File(it) }
                k.startsWith("f:") -> folders.firstOrNull { it.id == k.removePrefix("f:") }?.let { DriveItem.Folder(it) }
                else -> null
            }
        }
    }

    /** The files of the newest answer that showed files (all of them, no cap). */
    private suspend fun lastShown(sid: Long): List<ChatAttachment> {
        val m = dao.lastMessages(sid, 20).firstOrNull { !it.fromUser && it.itemKeys.contains("m:") } ?: return emptyList()
        return m.itemKeys.split(",").filter { it.startsWith("m:") }.mapNotNull { k -> k.removePrefix("m:").toLongOrNull()?.let { Graph.repo.dao.item(it) } }.map { attachmentOf(it) }
    }

    /**
     * v2.6 rule 4: "is photo / is video" = the last file attached, opened or shown in this chat (newest first).
     * The file open on screen right now (player/viewer) comes first. A list answer with many files is not "this".
     */
    private suspend fun contextRefs(sid: Long, ctx: Ctx): List<ChatAttachment> {
        val out = ArrayList<Pair<Long, ChatAttachment>>()
        ctx.currentItem?.let { out += Long.MAX_VALUE to attachmentOf(it) }
        opened[sid]?.let { l -> synchronized(l) { out += l.toList() } }
        val byId = HashMap<Long, ItemEntity?>()
        suspend fun item(id: Long) = byId.getOrPut(id) { Graph.repo.dao.item(id) }
        for (m in dao.lastMessages(sid, 40)) {
            val act = decodeAction(m.action)
            if (m.fromUser) {
                act?.takeIf { it.type == "attach" }?.attachments?.forEachIndexed { i, a -> out += (m.createdAt - i) to a }
            } else {
                val keys = m.itemKeys.split(",").filter { it.startsWith("m:") }
                if (keys.size in 1..3) keys.forEachIndexed { i, k ->
                    k.removePrefix("m:").toLongOrNull()?.let { item(it) }?.let { out += (m.createdAt - i) to attachmentOf(it) }
                }
            }
        }
        return out.sortedByDescending { it.first }.map { it.second }.distinctBy { it.key }
    }

    /** v2.7: replies follow the language the user writes in (or the sticky "Hindi main bol"); set per message. */
    @Volatile private var turnLang: LangPick? = null
    private val lang: AppLang get() = when (turnLang?.lang) {
        ReplyLang.HINDI -> AppLang.HINDI; ReplyLang.ENGLISH -> AppLang.ENGLISH; ReplyLang.HINGLISH -> AppLang.HINGLISH
        else -> Graph.prefs.lang.value
    }
    private fun appPick(): LangPick {
        // v2.9.17: an international app language (Spanish, Arabic, Japanese…) → Ghost AI answers in it ("Reply ONLY in Japanese")
        val u = runCatching { Graph.prefs.uiLocale.value }.getOrNull()
        if (u != null && u.international) ChatLang.worldForUiTag(u.tag)?.let { return LangPick(ReplyLang.OTHER, it.name) }
        return when (Graph.prefs.lang.value) { AppLang.HINDI -> LangPick(ReplyLang.HINDI); AppLang.ENGLISH -> LangPick(ReplyLang.ENGLISH); AppLang.HINGLISH -> LangPick(ReplyLang.HINGLISH) }
    }
    private fun replyLang(): LangPick = turnLang ?: appPick()

    /** The reply language for [q] in session [sid]: sticky preference, else this message, else recent user messages, else the app language. */
    suspend fun langFor(sid: Long, q: String): LangPick {
        val sticky = LangPick.decode(Graph.prefs.chatLang(sid))
        val hist = dao.lastMessages(sid, 8).filter { it.fromUser }.map { it.text }.reversed()
        return ChatLang.effective(sticky, q, hist, appPick())
    }
    private fun t(en: String, hing: String, hi: String) = when (lang) { AppLang.ENGLISH -> en; AppLang.HINDI -> hi; AppLang.HINGLISH -> hing }

    suspend fun newSession(title: String = ""): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        dao.insertSession(AiSessionEntity(title = title.ifBlank { t("New chat", "Nayi chat", "नई चैट") }, createdAt = now, updatedAt = now))
    }

    suspend fun renameSession(id: Long, title: String) = withContext(Dispatchers.IO) { dao.renameSession(id, title.take(60)) }
    suspend fun deleteSession(id: Long) = withContext(Dispatchers.IO) { dao.deleteMessagesOf(id); dao.deleteSession(id) }

    fun decodeAction(s: String?): StoredAction? = s?.let { runCatching { json.decodeFromString<StoredAction>(it) }.getOrNull() }

    /** Sends a user message. Returns the session id (a new one when [sessionId] is null). */
    suspend fun send(context: Context, sessionId: Long?, text: String, ctx: Ctx): Long = withContext(Dispatchers.IO) {
        val q = text.trim()
        val sid = sessionId ?: newSession(q.take(40))
        val now = System.currentTimeMillis()
        val atts = ctx.attachments
        dao.insertMessage(AiMessageEntity(sessionId = sid, fromUser = true, text = q, createdAt = now,
            action = if (atts.isEmpty()) null else json.encodeToString(StoredAction("attach", atts.map { it.key }, attachments = atts, summary = "${atts.size} attached")),
            actionDone = true, itemKeys = atts.filter { it.isDrive }.joinToString(",") { it.key }))
        dao.session(sid)?.let { if (it.title == t("New chat", "Nayi chat", "नई चैट")) dao.renameSession(sid, q.take(40)) }
        dao.touch(sid, now)

        respondTo(context, sid, q, ctx)
        sid
    }

    /** v2.7: Gemini-style "regenerate": drops [msg] (a Ghost AI answer) and answers the user message before it again. */
    suspend fun regenerate(context: Context, msg: AiMessageEntity, ctx: Ctx = Ctx()) = withContext(Dispatchers.IO) {
        if (msg.fromUser) return@withContext
        val prev = dao.lastMessages(msg.sessionId, 60).firstOrNull { it.fromUser && it.id < msg.id } ?: return@withContext
        if (msg.status == "writing") stopGenerating()
        dao.deleteMessage(msg.id)
        val atts = decodeAction(prev.action)?.takeIf { it.type == "attach" }?.attachments.orEmpty()
        respondTo(context, msg.sessionId, prev.text, ctx.copy(attachments = atts))
    }

    suspend fun markAction(id: Long, a: StoredAction) = dao.setAction(id, json.encodeToString(a))

    /** v2.7: the "switch to Light" button after Smart failed to load. */
    suspend fun switchToLight(context: Context) {
        GhostAiEngine.switchModel(AiModel.LIGHT)
        GhostAiEngine.checkModel(context)
        if (!GhostAiEngine.modelState.value.ready) GhostAiEngine.startOrResumeDownload(context, Graph.prefs.currentModelUrl())
    }

    /** v2.7: the stop button while an answer is being written. */
    fun stopGenerating() { GhostAiEngine.cancel(); OnlineAi.cancel(); OnlineCustom.cancel() }

    private suspend fun respondTo(context: Context, sid: Long, q: String, ctx: Ctx): Long = withContext(Dispatchers.IO) {
        val atts = ctx.attachments
        // v2.7 language: "Hindi main bol" / "English mein bolo" is sticky for this chat; otherwise the message's own language
        ChatLang.stickyFrom(q)?.let { pick ->
            Graph.prefs.setChatLang(sid, if (pick.script == "auto") "" else pick.encode())
            if (ChatLang.isOnlyPreference(q)) {
                turnLang = if (pick.script == "auto") null else pick
                dao.insertMessage(AiMessageEntity(sessionId = sid, fromUser = false, createdAt = System.currentTimeMillis(),
                    text = ChatLang.confirm(pick, Graph.prefs.userName.value), meta = "instant"))
                return@withContext sid
            }
        }
        turnLang = langFor(sid, q)
        lastShownNow = lastShownItems(sid)

        val t0 = SystemClock.elapsedRealtime()
        val items = Graph.repo.dao.allItemsNow()
        val folders = Graph.repo.dao.allFolders()
        val engine = DriveQueryEngine(items, folders, MediaProbe.load(), lang, content = ContentIndex.hay(Graph.app))
        val folderNames = folders.map { it.name }
        fun ms() = SystemClock.elapsedRealtime() - t0
        val scanned = t("${engine.files.size} files scanned", "${engine.files.size} files check kiye", "${engine.files.size} फ़ाइलें जाँचीं")

        // v2.7 honest "can't do": AI video, calls, sending messages, alarms, live internet → a short polite no + the closest thing
        Honesty.unsupported(q)?.let { u ->
            dao.insertMessage(AiMessageEntity(sessionId = sid, fromUser = false, createdAt = System.currentTimeMillis(), text = Honesty.cannot(u, replyLang().lang), meta = "instant"))
            return@withContext sid
        }

        // v2.7 photo AI tools from chat: "isko blur karke do", "chehre blur karo", "background blur", "sky badlo", "9:16 expand"
        if (pendingTool[sid] == null) PhotoOpRouter.parse(q)?.let { op ->
            val refs = if (atts.isEmpty()) contextRefs(sid, ctx) else emptyList()
            val images = atts.ifEmpty { refs }.filter { it.isImage }
            val strong = PhotoOpRouter.isStrong(op.op)
            if (images.isNotEmpty() && (atts.isNotEmpty() || strong || PhotoOpRouter.mentionsPhoto(q))) {
                applyCmd(context, sid, AttachRoute.Apply(FileCmd.Photo(op.op, op.a), images.take(10), fromContext = atts.isEmpty()), ctx, engine, t0)
                return@withContext sid
            }
            if (strong && atts.none { it.isImage } && (atts.isEmpty() || atts.all { it.isVideo })) {
                if (atts.isNotEmpty()) {
                    dao.insertMessage(AiMessageEntity(sessionId = sid, fromUser = false, createdAt = System.currentTimeMillis(), meta = "instant",
                        text = t("${PhotoOpRouter.label(op.op, replyLang().lang)} works on photos right now, not on videos — I can't do it on a video yet. Pick a photo 👇",
                            "${PhotoOpRouter.label(op.op, replyLang().lang)} abhi sirf photo pe hota hai, video pe ye main abhi nahi kar sakta. Photo chuno 👇",
                            "${PhotoOpRouter.label(op.op, replyLang().lang)} अभी सिर्फ़ फ़ोटो पर होता है, वीडियो पर यह मैं अभी नहीं कर सकता। फ़ोटो चुनें 👇")))
                }
                askPick(sid, q, FileCmd.Photo(op.op, op.a), PickFilter.IMAGE, 1, emptyList(), emptyList(), null)
                return@withContext sid
            }
        }
        // v2.7 a tool the model chose that needed a file: the file was just picked → run it
        pendingTool.remove(sid)?.takeIf { atts.isNotEmpty() }?.let { call ->
            runTool(context, sid, call, ctx.copy(attachments = atts), engine, t0)
            return@withContext sid
        }

        // v2.6 📎 attached files / "is photo" / no file → picker
        when (val route = AttachRouter.route(q, atts, if (atts.isEmpty()) contextRefs(sid, ctx) else emptyList(), folderNames, if (atts.isEmpty()) lastShown(sid) else emptyList())) {
            is AttachRoute.Apply -> { applyCmd(context, sid, route, ctx, engine, t0); return@withContext sid }
            is AttachRoute.Pick -> { askPick(sid, q, route.cmd, route.filter, route.min, route.have, route.keep, null); return@withContext sid }
            AttachRoute.PassThrough -> Unit
        }
        val ctx = if (ctx.currentItem == null && atts.any { it.isDrive }) ctx.copy(currentItem = atts.first { it.isDrive }.let { Graph.repo.dao.item(it.messageId) }) else ctx

        // v2.5 (1) "aur dikhao" / "sab dikhao" → the next page / the whole list of the last data answer
        if (DataQueryParser.isMore(q) || DataQueryParser.isShowAll(q)) {
            val last = dao.lastMessages(sid, 20).firstOrNull { !it.fromUser && decodeAction(it.action)?.type == "query" }
            val lastQ = last?.let { decodeAction(it.action)?.name }?.let { runCatching { json.decodeFromString<DataQuery>(it) }.getOrNull() }
            if (lastQ != null) {
                val next = if (DataQueryParser.isShowAll(q)) lastQ.copy(all = true, page = 0) else lastQ.copy(page = lastQ.page + 1)
                saveAnswer(sid, engine.run(next, ctx.currentItem), "${ms()} ms · $scanned")
                return@withContext sid
            }
        }
        // v2.6 "mera naam X hai" / "mujhe X bulao" → remember the name
        nameFrom(q)?.let { n ->
            Graph.prefs.setUserName(n)
            dao.insertMessage(AiMessageEntity(sessionId = sid, fromUser = false, createdAt = System.currentTimeMillis(),
                text = t("Nice to meet you, **$n**! I'll call you $n from now on 🙂", "Achha laga milke, **$n**! Ab se tumhe $n hi bulaunga 🙂", "आपसे मिलकर अच्छा लगा, **$n**! अब से आपको $n ही बुलाऊँगा 🙂"),
                meta = t("instant", "turant", "तुरंत")))
            return@withContext sid
        }
        if (Regex("(mera|meraa)\\s+naam\\s+(kya|kia)|what'?s?\\s+(is\\s+)?my\\s+name|mujhe\\s+kya\\s+(bulate|bulaoge)|मेरा\\s+नाम\\s+क्या", RegexOption.IGNORE_CASE).containsMatchIn(q)) {
            val n = Graph.prefs.userName.value
            dao.insertMessage(AiMessageEntity(sessionId = sid, fromUser = false, createdAt = System.currentTimeMillis(), meta = t("instant", "turant", "तुरंत"),
                text = if (n.isBlank()) t("You haven't told me yet — say \"my name is …\" (or set it in Settings).", "Abhi tak bataya nahi — bolo \"mera naam … hai\" (ya Settings mein daalo).", "अभी बताया नहीं — कहिए \"मेरा नाम … है\"।")
                else t("You're **$n** 🙂", "Tum **$n** ho 🙂", "आप **$n** हैं 🙂")))
            return@withContext sid
        }
        val smallTalk = ChatRouter.isSmallTalk(q)
        // v2.5 (2) questions about the drive's data → the data engine over the WHOLE index, no model needed.
        // v2.6: only when the question is clear — a search word that matched nothing goes to the chat model instead
        if (!smallTalk && GhostAiPrompt.looksLikeDrive(q)) DataQueryParser.parse(q, folderNames)?.let { dq ->
            val a = engine.run(dq, ctx.currentItem)
            if (ChatRouter.trustData(dq.op, dq.words, dq.target, a.total)) {
                val extra = if (dq.op == QOp.CONTENT && a.subject != null) contentLook(a.subject) else ""
                saveAnswer(sid, a, "${ms()} ms · $scanned", extra)
                return@withContext sid
            }
        }
        val intent = if (smallTalk) AiIntent.Chat(q) else IntentParser.parse(q)
        var chatLane = intent is AiIntent.Chat
        if (intent !is AiIntent.Chat) {
            val r = when (intent) {
                is AiIntent.Find -> {
                    val words = intent.query.split(" ").filter { it.isNotBlank() && it.lowercase(Locale.ROOT) !in ChatRouter.FILLER }
                    val a = engine.run(DataQuery(op = QOp.LIST, sort = QSort.DATE, words = words), ctx.currentItem)
                    if (a.total > 0 && words.isNotEmpty()) { saveAnswer(sid, a, "${ms()} ms · $scanned"); return@withContext sid }
                    null // nothing matched: it's a conversation, not a search
                }
                AiIntent.Summary -> { saveAnswer(sid, engine.run(DataQuery(op = QOp.OVERVIEW)), "${ms()} ms · $scanned"); return@withContext sid }
                else -> handle(context, intent, ctx, engine, q)
            }
            if (r != null) {
                val mid = dao.insertMessage(
                    AiMessageEntity(
                        sessionId = sid, fromUser = false, text = r.text, createdAt = System.currentTimeMillis(),
                        action = r.action?.let { json.encodeToString(it) }, actionDone = r.done,
                        itemKeys = r.items.joinToString(",") { it.key },
                        meta = t("instant", "turant", "तुरंत") + " · ${ms()} ms",
                    )
                )
                // v2.6: a named file that wasn't found → the picker opens instead of a dead end
                if (r.action?.type == "pick") r.action.let { a ->
                    AttachBus.pick.value = AttachBus.PickRequest(sid, mid, a.name ?: q, runCatching { PickFilter.valueOf(a.op ?: "ANY") }.getOrDefault(PickFilter.ANY), a.a?.toInt() ?: 1, emptyList())
                }
                return@withContext sid
            }
            chatLane = true
        }
        // v2.6 (3) a conversation: the model (on-device, or Online with the user's key) with chat history + drive facts.
        // Files whose names really match the message's words are attached under the answer (no cap).
        val words = ChatRouter.meaningfulWords(q)
        val loose = if (smallTalk || !GhostAiPrompt.looksLikeDrive(q) || words.isEmpty()) null else DataQueryParser.parseLoose(words.joinToString(" "), folderNames)?.let { engine.run(it.copy(all = true), ctx.currentItem) }?.takeIf { it.total > 0 }
        // v2.9.22 (Kanha 8:14 AM: "sab chahiye the, 2 bataya"): "saari … batao / list / kaun kaun si" with files that
        // match (by name OR by what's in them) → the complete list straight from the index, every match, with the count
        if (loose != null && AiPlan.wantsList(q)) { saveAnswer(sid, loose, "${ms()} ms · $scanned"); return@withContext sid }
        GhostAiEngine.checkModel(context)
        if (!OnlineAi.ready && !OnlineCustom.active && !GhostAiEngine.modelState.value.ready) {
            dao.insertMessage(AiMessageEntity(sessionId = sid, fromUser = false, createdAt = System.currentTimeMillis(), text = offlineChat(q, engine, loose, smallTalk),
                itemKeys = loose?.keys?.joinToString(",").orEmpty(), meta = "${ms()} ms · $scanned"))
            return@withContext sid
        }
        val mid = dao.insertMessage(
            AiMessageEntity(
                sessionId = sid, fromUser = false, text = "", createdAt = System.currentTimeMillis(), status = "writing",
                itemKeys = "",   // v2.7: cards only for files the answer actually names (set after generation)
                actionDone = true,
            )
        )
        chatJobs[mid] = ChatJob(q, replyLang(), atts, if (atts.isEmpty() && GhostAiPrompt.needsPreviousFile(q)) contextRefs(sid, ctx) else emptyList(), ctx.folderId)
        AiGenerationService.start(context, mid, sid, ctx.folderId, ctx.currentItem?.messageId ?: 0L)
        sid
    }

    /** "mera naam Kanha hai", "mujhe Kanha bulao", "my name is Kanha", "call me Kanha" → "Kanha" */
    fun nameFrom(q: String): String? {
        val s = q.trim().replace(Regex("[.!?।]+$"), "")
        val pats = listOf(
            Regex("^(?:mera|meraa|mra)\\s+naam\\s+(.{1,30}?)\\s+(?:hai|h|he|hy)$", RegexOption.IGNORE_CASE),
            Regex("^(?:mera|meraa|mra)\\s+naam\\s+(?:hai|h|he)\\s+(.{1,30})$", RegexOption.IGNORE_CASE),
            Regex("^(?:mujhe|muje|mujhko)\\s+(.{1,30}?)\\s+(?:bulao|bulaao|bolo|bulaya\\s+karo|kaho|bula)$", RegexOption.IGNORE_CASE),
            Regex("^(?:my\\s+name\\s+is|call\\s+me|i\\s+am\\s+called)\\s+(.{1,30})$", RegexOption.IGNORE_CASE),
            Regex("^मेरा\\s+नाम\\s+(.{1,30}?)\\s+है$"),
            Regex("^मुझे\\s+(.{1,30}?)\\s+(?:बुलाओ|बोलो|कहो)$"),
        )
        for (p in pats) p.find(s)?.let { m ->
            val n = m.groupValues[1].trim().trim('"', '\'', '“', '”')
            if (n.lowercase(Locale.ROOT).split(" ").any { it in setOf("kya", "kia", "kyaa", "what", "kaun", "kon", "क्या", "कौन") }) return null
            if (n.isNotBlank() && n.split(" ").size <= 3) return n.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        }
        return null
    }

    /** No model and no Online key: still a friendly conversation, never a dead end. */
    private fun offlineChat(q: String, engine: DriveQueryEngine, loose: DriveQueryEngine.Answer?, smallTalk: Boolean): String {
        val name = Graph.prefs.userName.value
        val hi = if (name.isNotBlank()) name else t("there", "dost", "दोस्त")
        val s = " " + q.lowercase(Locale.ROOT) + " "
        val offer = t(
            "_For open-ended chat, open the model selector above and install a local model, or enable your connected online model in Ghost AI settings. Selected does not mean installed._",
            "_Khuli baat-cheet ke liye upar model selector se local model install karo, ya Ghost AI settings mein connected online model chalao. Selected ka matlab installed nahi hai._",
            "_बातचीत के लिए ऊपर मॉडल चुनकर लोकल मॉडल इंस्टॉल करें, या Ghost AI सेटिंग्स में अपना जुड़ा ऑनलाइन मॉडल चालू करें। चयनित का अर्थ इंस्टॉल होना नहीं है।_")
        if (smallTalk) {
            val reply = when {
                Regex("\\b(thanks?|thank you|thx|shukriya|dhanyavad)\\b").containsMatchIn(s) -> t("Anytime, $hi! 🙌", "Koi baat nahi, $hi! 🙌", "कोई बात नहीं, $hi! 🙌")
                Regex("\\b(kaun|who)\\b").containsMatchIn(s) -> t("I'm **Ghost AI**, the assistant inside Ghost Drive by Cloud Ghost. Ask me anything.", "Main **Ghost AI** hoon — Ghost Drive (by Cloud Ghost) ka assistant. Kuch bhi poochho.", "मैं **Ghost AI** हूँ — Ghost Drive (Cloud Ghost) का असिस्टेंट।")
                Regex("\\b(kaise ho|kya haal|how are you)\\b").containsMatchIn(s) -> t("All good, $hi! How are you?", "Mast hoon, $hi! Tum batao, kaise ho?", "बढ़िया हूँ, $hi! बताइए क्या करें?")
                else -> t("Hi $hi! 👋 How can I help?", "Hi $hi! 👋 Batao, kis baare mein baat karein?", "नमस्ते $hi! 👋 बताइए, किस बारे में बात करें?")
            }
            return reply+"\n\n"+t("Basic offline reply, not generated by the selected model.\n", "Yeh basic offline reply hai, selected model ka generated jawab nahi.\n", "यह बेसिक ऑफ़लाइन जवाब है, चुने मॉडल का बनाया जवाब नहीं।\n")+offer
        }
        val topic = AppGuide.topicFor(s)
        val sb = StringBuilder()
        if (loose != null) {
            sb.append(t("Here's what in your drive matches \"${loose.query.words.joinToString(" ")}\":", "Tumhari drive mein \"${loose.query.words.joinToString(" ")}\" se ye mila:", "आपकी ड्राइव में यह मिला:")).append("\n").append(loose.text).append("\n\n")
        }
        topic?.let { sb.append(AppGuide.answer(it, lang)).append("\n\n") }
        if (loose == null && topic == null) sb.append(t(
            "$hi, I'm on the basic offline file/help mode. No conversational model is loaded right now.",
            "$hi, abhi sirf basic offline file/help mode hai; conversational model load nahi hua — khuli baat-cheet ke liye online model connect karo ya local model install karo.",
            "$hi, अभी केवल बेसिक ऑफ़लाइन फ़ाइल/मदद मोड है; बातचीत का मॉडल लोड नहीं है — बातचीत के लिए ऑनलाइन मॉडल जोड़ें या लोकल मॉडल इंस्टॉल करें।")).append("\n\n")
        sb.append(offer)
        return sb.toString()
    }

    /** Saves a data answer; remembers its query so "aur dikhao" continues it; starts a media scan when facts are missing. */

    // ------------------------------------------------------------------ v2.6 attachments

    /** Asks for files: saves a "pick" message and tells the screen to open the picker right away. */
    private suspend fun askPick(sid: Long, q: String, cmd: FileCmd, filter: PickFilter, min: Int, have: List<ChatAttachment>, keep: List<ChatAttachment>, prefix: String?): Long {
        val what = when (filter) {
            PickFilter.IMAGE -> t(if (min > 1) "photos" else "photo", if (min > 1) "photos" else "photo", "फ़ोटो")
            PickFilter.VIDEO -> t(if (min > 1) "videos" else "video", if (min > 1) "videos" else "video", "वीडियो")
            PickFilter.MEDIA -> t("photo/video", "photo/video", "फ़ोटो/वीडियो")
            PickFilter.ANY -> t("file", "file", "फ़ाइल")
        }
        val sb = StringBuilder()
        if (!prefix.isNullOrBlank()) sb.append(prefix).append("\n\n")
        if (have.isNotEmpty()) {
            val names = have.joinToString(", ") { "**${it.name}**" }
            sb.append(t("$names won't work for this — it needs a $what.", "$names pe ye nahi hoga — iske liye $what chahiye.", "$names पर यह नहीं होगा — इसके लिए $what चाहिए।")).append("\n")
        }
        if (min > 1) {
            val more = (min - keep.size).coerceAtLeast(1)
            sb.append(t("Pick $more more $what (or more) — I'll join them in the order you pick.", "$more aur $what chuno (ya zyada) — jis order mein chunoge usi mein jodunga.", "$more और $what चुनें — जिस क्रम में चुनेंगे उसी में जोड़ूँगा।"))
        } else sb.append(t("Which $what? Pick it 👇 and I'll do it right away.", "Kaunsi $what? Chun lo 👇, chunte hi kar dunga.", "कौन-सी $what? चुनें 👇, चुनते ही कर दूँगा।"))
        val id = dao.insertMessage(AiMessageEntity(sessionId = sid, fromUser = false, text = sb.toString(), createdAt = System.currentTimeMillis(),
            action = json.encodeToString(StoredAction("pick", keep.map { it.key }, name = q, op = filter.name, a = min.toDouble(), attachments = keep, summary = "Pick")),
            meta = t("needs a file", "file chahiye", "फ़ाइल चाहिए")))
        AttachBus.pick.value = AttachBus.PickRequest(sid, id, q, filter, min, keep)
        return id
    }

    /** The user picked files for a "pick" message: run the waiting command on them. */
    suspend fun resumePick(context: Context, msg: AiMessageEntity, picked: List<ChatAttachment>, ctx: Ctx): Long = withContext(Dispatchers.IO) {
        val a = decodeAction(msg.action)
        val keep = a?.attachments.orEmpty()
        val all = (keep + picked).distinctBy { it.key }
        dao.markActionDone(msg.id, "✓ " + t("${picked.size} picked", "${picked.size} chuni", "${picked.size} चुनी"))
        if (AttachBus.pick.value?.messageId == msg.id) AttachBus.pick.value = null
        send(context, msg.sessionId, a?.name ?: "", ctx.copy(attachments = all))
    }

    /** A pick message the user can (re)open from its button. */
    fun pickRequestOf(msg: AiMessageEntity): AttachBus.PickRequest? {
        val a = decodeAction(msg.action)?.takeIf { it.type == "pick" } ?: return null
        val f = runCatching { PickFilter.valueOf(a.op ?: "ANY") }.getOrDefault(PickFilter.ANY)
        return AttachBus.PickRequest(msg.sessionId, msg.id, a.name ?: "", f, a.a?.toInt() ?: 1, a.attachments)
    }

    private suspend fun applyCmd(context: Context, sid: Long, route: AttachRoute.Apply, ctx: Ctx, engine: DriveQueryEngine, t0: Long) {
        val repo = Graph.repo
        val targets = route.targets
        val drive = targets.filter { it.isDrive }.mapNotNull { a -> repo.dao.item(a.messageId) }
        val phone = targets.filter { !it.isDrive }
        val gone = targets.count { it.isDrive } - drive.size
        val via = if (route.fromContext) "_" + t("(the file from this chat: ${targets.first().name})", "(is chat wali file: ${targets.first().name})", "(इस चैट की फ़ाइल: ${targets.first().name})") + "_\n" else ""
        fun ms() = SystemClock.elapsedRealtime() - t0
        suspend fun save(text: String, keys: List<String> = drive.map { "m:${it.messageId}" }, action: StoredAction? = null, done: Boolean = true) {
            dao.insertMessage(AiMessageEntity(sessionId = sid, fromUser = false, text = text, createdAt = System.currentTimeMillis(),
                action = action?.let { json.encodeToString(it) }, actionDone = done, itemKeys = keys.joinToString(","),
                meta = t("instant", "turant", "तुरंत") + " · ${ms()} ms"))
        }
        if (drive.isEmpty() && phone.isEmpty()) {
            save(t("That file isn't in the drive any more.", "Wo file ab drive mein nahi hai.", "वह फ़ाइल अब ड्राइव में नहीं है।")); return
        }
        val goneNote = if (gone > 0) "\n" + t("($gone attached file(s) are no longer in the drive.)", "($gone file ab drive mein nahi hai.)", "($gone फ़ाइल अब ड्राइव में नहीं है।)") else ""
        val modelOp=when(val cmd=route.cmd){is FileCmd.Edit->cmd.op.name;is FileCmd.Photo->cmd.op;else->null}
        if(modelOp in com.ghostsensei.drive.edit.ai.PhotoModelPolicy.disabledOps){save(com.ghostsensei.drive.edit.ai.PhotoModelPolicy.message);return}
        when (val cmd = route.cmd) {
            is FileCmd.Edit -> {
                if (cmd.op == EditOp.OPEN_EDITOR) {
                    val d = drive.firstOrNull()
                    if (d != null) {
                        EditorBus.open.value = d.messageId
                        save(via + t("Opening the editor for **${d.name}**.", "**${d.name}** ka editor khol raha hoon.", "**${d.name}** का एडिटर खोल रहा हूँ।"))
                    } else save(t("The editor opens drive files. For a phone file just tell me what to do: \"background hata do\", \"upscale karo\", \"1 min tak trim karo\"…",
                        "Editor drive ki files kholta hai. Phone file ke liye bas bolo kya karna hai: \"background hata do\", \"upscale karo\", \"1 min tak trim karo\"…",
                        "एडिटर ड्राइव की फ़ाइल खोलता है। फ़ोन फ़ाइल के लिए बताइए क्या करना है।"))
                    return
                }
                val outFolder = ctx.folderId
                val label = EditJobs.label(cmd.op.name, lang)
                if (cmd.op == EditOp.MERGE) {
                    val kind = "VIDEO"
                    EditJobs.enqueueSources(context, targets.filter { !it.isDrive || drive.any { d -> d.messageId == it.messageId } }.map { it.key },
                        targets.map { it.name }, kind, "MERGE", folderId = if (drive.isEmpty()) outFolder else null, toRoot = drive.isEmpty() && outFolder == null)
                    val order = targets.mapIndexed { i, a -> "${i + 1}. ${a.name}" }.joinToString("\n")
                    save(t("Joining ${targets.size} videos in this order:\n$order\n\nIt runs in the background (see Transfers); the merged video is saved as a new file.",
                        "${targets.size} videos is order mein jod raha hoon:\n$order\n\nBackground mein chalega (Transfers mein dekho), judi hui video nayi file banegi.",
                        "${targets.size} वीडियो इस क्रम में जोड़ रहा हूँ:\n$order\n\nनई फ़ाइल बनेगी।") + goneNote,
                        action = StoredAction("edit", targets.map { it.key }, op = "MERGE", summary = "Merge"))
                    return
                }
                for (d in drive) EditJobs.enqueue(context, d, cmd.op.name, cmd.a, cmd.b)
                for (p in phone) EditJobs.enqueueSources(context, listOf(p.key), listOf(p.name), p.kind, cmd.op.name, cmd.a, cmd.b, folderId = outFolder, toRoot = outFolder == null)
                val names = targets.filter { !it.isDrive || drive.any { d -> d.messageId == it.messageId } }.joinToString(", ") { "**${it.name}**" }
                val phoneNote = if (phone.isNotEmpty()) "\n" + t("Phone files: edited on the phone, only the result goes to your drive.", "Phone wali file phone pe hi edit hogi, sirf result drive mein jayega.", "फ़ोन की फ़ाइल फ़ोन पर ही एडिट होगी, सिर्फ़ नतीजा ड्राइव में जाएगा।") else ""
                save(via + t("On it: $label for $names. It runs in the background (see Transfers) and saves a new file; the original stays as it is.",
                    "Shuru: $names — $label. Background mein chalega (Transfers mein dekho), nayi file banegi, original waise hi rahega.",
                    "शुरू: $names — $label। नई फ़ाइल बनेगी, ओरिजिनल वैसा ही रहेगा।") + phoneNote + goneNote,
                    action = StoredAction("edit", targets.map { it.key }, op = cmd.op.name, a = cmd.a, b = cmd.b, summary = "Edit"))
            }
            is FileCmd.Photo -> {
                val label = PhotoOpRouter.label(cmd.op, replyLang().lang)
                val imgsDrive = drive.filter { it.kind == "IMAGE" }
                val imgsPhone = phone.filter { it.kind == "IMAGE" }
                if (imgsDrive.isEmpty() && imgsPhone.isEmpty()) {
                    save(t("$label works on photos — this isn't a photo. Attach a photo with 📎.", "$label sirf photo pe hota hai — ye photo nahi hai. 📎 se photo lagao.", "$label सिर्फ़ फ़ोटो पर होता है — यह फ़ोटो नहीं है। 📎 से फ़ोटो लगाइए।")); return
                }
                if (cmd.op == "ERASE") {
                    val d = imgsDrive.firstOrNull()
                    if (d != null) {
                        EditorBus.tool.value = "AI_ERASE"
                        EditorBus.open.value = d.messageId
                        save(via + t("AI Erase needs you to brush over the thing to remove — opening **${d.name}** in the editor (AI → Erase). Brush over it and tap Erase.",
                            "AI Erase ke liye jo hatana hai uspe ungli se brush karna padega — **${d.name}** editor mein khol raha hoon (AI → Erase). Brush karke Erase dabao.",
                            "AI इरेज़ के लिए जो हटाना है उस पर ब्रश करना होगा — **${d.name}** एडिटर में खोल रहा हूँ (AI → Erase)।"))
                    } else save(t("AI Erase works on drive photos: save the photo to the drive first, then ask again.", "AI Erase drive ki photo pe chalta hai: pehle photo drive mein daalo, phir bolo.", "AI इरेज़ ड्राइव की फ़ोटो पर चलता है।"))
                    return
                }
                val outFolder = ctx.folderId
                for (d in imgsDrive) EditJobs.enqueue(context, d, cmd.op, cmd.a, chat = sid)
                for (p in imgsPhone) EditJobs.enqueueSources(context, listOf(p.key), listOf(p.name), p.kind, cmd.op, cmd.a, folderId = outFolder, toRoot = outFolder == null, chat = sid)
                val names = (imgsDrive.map { it.name } + imgsPhone.map { it.name }).joinToString(", ") { "**$it**" }
                save(via + t("Doing $label on $names… I'll post the result here and save it to your drive as a new file (the original stays).",
                    "$names pe $label kar raha hoon… result yahin dikhaunga aur nayi file Drive mein save hogi (original waise hi rahega).",
                    "$names पर $label कर रहा हूँ… नतीजा यहीं दिखाऊँगा और नई फ़ाइल ड्राइव में सेव होगी।") + goneNote,
                    action = StoredAction("edit", targets.map { it.key }, op = cmd.op, a = cmd.a, summary = label))
            }
            is FileCmd.Details -> {
                val parts = ArrayList<String>()
                val signals = ArrayList<String>()
                val frames = ArrayList<java.io.File>()
                for (d in drive) {
                    val a = engine.run(DataQuery(op = if (cmd.content) QOp.CONTENT else QOp.DETAILS, target = "this"), d)
                    var block = a.text
                    if (cmd.content) {
                        val look = runCatching { kotlinx.coroutines.withTimeoutOrNull(45_000) { ContentLook.look(d) } }.getOrNull()
                        block += if (look == null || look.text.isBlank()) "\n\n" + t("(I couldn't read the thumbnail/frames right now — offline or not loaded.)", "(Abhi thumbnail/frames nahi padh paya — net ya load ki dikkat.)", "(अभी थंबनेल/फ़्रेम नहीं पढ़ पाया।)") else "\n\n" + look.text
                        look?.let { signals += "${d.name} (${d.kind.lowercase()}, ${formatBytes(d.size)}): ${it.summary}"; frames += it.frames }
                    }
                    parts += block
                }
                for (p in phone) {
                    var block = phoneDetails(context, p)
                    if (cmd.content) {
                        val look = runCatching { kotlinx.coroutines.withTimeoutOrNull(45_000) { ContentLook.lookLocal(context, android.net.Uri.parse(p.uri), p.kind) } }.getOrNull()
                        if (look != null && look.text.isNotBlank()) { block += "\n\n" + look.text; signals += "${p.name} (${p.kind.lowercase()}): ${look.summary}"; frames += look.frames }
                    }
                    parts += block
                }
                save(via + parts.joinToString("\n\n———\n\n") + goneNote)
                // v2.6: then Ghost AI writes a natural description from what the phone saw (Online: it also sees the frames)
                GhostAiEngine.checkModel(context)
                if (cmd.content && signals.isNotEmpty() && (OnlineAi.ready || OnlineCustom.active || GhostAiEngine.modelState.value.ready)) {
                    val mid = dao.insertMessage(AiMessageEntity(sessionId = sid, fromUser = false, text = "", createdAt = System.currentTimeMillis(), status = "writing", actionDone = true))
                    describeJobs[mid] = DescribeJob(pendingQuestion(sid), signals.joinToString("\n"), frames.take(16))
                    AiGenerationService.start(context, mid, sid, ctx.folderId, 0L)
                }
            }
            FileCmd.Play -> {
                val d = drive.firstOrNull()
                if (d != null) {
                    noteOpened(sid, d)
                    AttachBus.open.tryEmit(AttachBus.OpenRequest(item = d))
                    save(via + t("Playing **${d.name}**…", "**${d.name}** chala raha hoon…", "**${d.name}** चला रहा हूँ…"),
                        action = StoredAction("play", listOf("m:${d.messageId}"), summary = "Play"), done = false)
                } else {
                    val p = phone.first()
                    AttachBus.open.tryEmit(AttachBus.OpenRequest(uri = p.uri, mime = p.mime))
                    save(t("Opening **${p.name}** from the phone…", "Phone se **${p.name}** khol raha hoon…", "फ़ोन से **${p.name}** खोल रहा हूँ…"), keys = emptyList())
                }
            }
            // v2.9.22: delete = to the Bin, rename — both as a plan with Confirm (AiPlan)
            FileCmd.Delete, is FileCmd.Rename -> {
                val files = drive.map { DriveItem.File(it) }
                val r = if (cmd is FileCmd.Rename) planReply(context, AiPlan.Op.RENAME, files.take(1), files.firstOrNull()?.let { withExtension(cmd.newName, it.name) } ?: cmd.newName, repo.dao.allFolders(), cmd.newName)
                    else planReply(context, AiPlan.Op.TRASH, files, null, repo.dao.allFolders(), "")
                save(via + r.text + goneNote, keys = r.items.map { it.key }, action = r.action, done = r.done)
            }
        }
    }

    private suspend fun pendingQuestion(sid: Long): String = dao.lastMessages(sid, 6).firstOrNull { it.fromUser }?.text.orEmpty()

    /** "Holiday" for "IMG_1.jpg" → "Holiday.jpg" (keeps the type so it still opens). */
    fun withExtension(newName: String, oldName: String): String {
        val n = newName.trim()
        val ext = oldName.substringAfterLast('.', "")
        return if (ext.isNotEmpty() && ext.length <= 5 && !n.contains('.')) "$n.$ext" else n
    }

    private fun phoneDetails(context: Context, p: ChatAttachment): String {
        val uri = android.net.Uri.parse(p.uri)
        val sb = StringBuilder("**${p.name}** · " + t("phone file", "phone ki file", "फ़ोन की फ़ाइल") + "\n")
        sb.append("• ").append(t("Size", "Size", "साइज़")).append(": ").append(formatBytes(p.size)).append("\n")
        sb.append("• ").append(t("Type", "Type", "प्रकार")).append(": ").append(p.mime ?: p.kind.lowercase()).append("\n")
        if (p.isVideo) com.ghostsensei.drive.edit.VideoOps.probe(context, uri)?.let { pr ->
            val s = pr.durationMs / 1000
            sb.append("• ").append(t("Duration", "Duration", "अवधि")).append(": ").append(if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)).append("\n")
            if (pr.width > 0) sb.append("• ").append(t("Resolution", "Resolution", "रिज़ॉल्यूशन")).append(": ${pr.width}×${pr.height}\n")
        }
        if (p.isImage) runCatching {
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
            if (o.outWidth > 0) sb.append("• ").append(t("Resolution", "Resolution", "रिज़ॉल्यूशन")).append(": ${o.outWidth}×${o.outHeight}\n")
        }
        sb.append("_").append(t("Not in your drive (picked from the phone).", "Drive mein nahi hai (phone se chuni).", "ड्राइव में नहीं है (फ़ोन से चुनी)।")).append("_")
        return sb.toString()
    }

    private suspend fun saveAnswer(sid: Long, a: DriveQueryEngine.Answer, meta: String, extra: String = "", prefix: String = "") {
        dao.insertMessage(
            AiMessageEntity(
                sessionId = sid, fromUser = false, text = prefix + a.text + extra, createdAt = System.currentTimeMillis(),
                action = json.encodeToString(StoredAction("query", name = json.encodeToString(a.query.copy(page = a.page)), a = a.page.toDouble(), b = a.pages.toDouble(), summary = "Data")),
                actionDone = true,
                itemKeys = a.keys.joinToString(","),
                meta = t("instant", "turant", "तुरंत") + " · " + meta,
            )
        )
        if (a.unknownMeta.isNotEmpty()) MediaProbe.scan(a.unknownMeta)
    }

    /** "Is video mein kya hai": looks at the thumbnail and a few frames on the phone (no upload anywhere). */
    private suspend fun contentLook(item: ItemEntity): String {
        val r = runCatching { kotlinx.coroutines.withTimeoutOrNull(45_000) { ContentLook.describe(item) } }.getOrNull()
        return if (r.isNullOrBlank()) "\n\n" + t("(I couldn't read the thumbnail/frames right now — offline or not loaded.)", "(Abhi thumbnail/frames nahi padh paya — net ya load ki dikkat.)", "(अभी थंबनेल/फ़्रेम नहीं पढ़ पाया।)")
        else "\n\n$r"
    }

    /** v2.7: what the model call for a message needs (the user's words, reply language, attached / "this" files). */
    data class ChatJob(val question: String, val lang: LangPick, val attachments: List<ChatAttachment>, val refs: List<ChatAttachment>, val folderId: String?)
    val chatJobs = java.util.concurrent.ConcurrentHashMap<Long, ChatJob>()
    /** v2.7: a tool the model chose that needs a file the user is picking now (session → call) */
    private val pendingTool = java.util.concurrent.ConcurrentHashMap<Long, ToolCall>()

    private fun factOf(i: ItemEntity, facts: Map<Long, MediaFacts>, folderPath: (String?) -> String, extra: String? = null): FileFact {
        val f = facts[i.messageId]
        val dur = f?.durationSec?.takeIf { it > 0 }?.toLong()
        val res = f?.let { if (it.width > 0 && it.height > 0) "${it.width}x${it.height}" else null }
        return FileFact(i.name, i.kind, i.size, folderPath(i.folderId), java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, java.util.Locale.US).format(java.util.Date(i.date * 1000L)), dur, res, i.mime, extra)
    }

    /** v2.7 grounded prompt: rules + capabilities + tools + drive facts + the conversation, one block (the model bundle adds its own chat template). */
    suspend fun buildGrounded(sessionId: Long, uptoMessageId: Long, job: ChatJob, online: Boolean, image: Boolean, small: Boolean = false): ChatPrompt = withContext(Dispatchers.IO) {
        val name = Graph.prefs.userName.value
        val items = Graph.repo.dao.allItemsNow()
        val folders = Graph.repo.dao.allFolders()
        val facts = MediaProbe.load()
        val engine = DriveQueryEngine(items, folders, facts, lang, content = ContentIndex.hay(Graph.app))
        val byId = folders.associateBy { it.id }
        fun path(id: String?): String {
            val parts = ArrayList<String>(); var cur = id; var guard = 0
            while (cur != null && guard++ < 20) { val f = byId[cur] ?: break; parts += f.name; cur = f.parentId }
            return parts.reversed().joinToString("/")
        }
        val focusAtts = job.attachments.ifEmpty { job.refs.take(1) }
        val focus = ArrayList<FileFact>()
        val frames = ArrayList<java.io.File>()
        for ((idx, a) in focusAtts.take(4).withIndex()) {
            if (a.isDrive) {
                val it = items.firstOrNull { x -> x.messageId == a.messageId } ?: continue
                val look = if (idx < 2 && (it.kind == "IMAGE" || it.kind == "VIDEO")) runCatching { kotlinx.coroutines.withTimeoutOrNull(12_000) { ContentLook.look(it) } }.getOrNull() else null
                look?.frames?.let { f -> frames += f }
                focus += factOf(it, facts, ::path, look?.summary)
            } else {
                val look = if (idx < 2 && (a.isImage || a.isVideo)) runCatching { kotlinx.coroutines.withTimeoutOrNull(12_000) { ContentLook.lookLocal(Graph.app, android.net.Uri.parse(a.uri), a.kind) } }.getOrNull() else null
                look?.frames?.let { f -> frames += f }
                focus += FileFact(a.name, a.kind, a.size, "phone (not in drive)", "", mime = a.mime, extra = look?.summary)
            }
        }
        // the data-engine answer this message implies (exact numbers/files from the whole index)
        val words = ChatRouter.meaningfulWords(job.question).joinToString(" ")
        val folderNames = folders.map { it.name }
        val dq = DataQueryParser.parse(job.question, folderNames) ?: if (words.isBlank()) null else DataQueryParser.parseLoose(words, folderNames)
        val qa = dq?.takeIf { GhostAiPrompt.looksLikeDrive(job.question) || focus.isNotEmpty() }?.let { runCatching { engine.run(it, items.firstOrNull { x -> focusAtts.firstOrNull()?.messageId == x.messageId }) }.getOrNull() }?.takeIf { it.total > 0 }
        // v2.9.8 (Kanha): Ghost AI is a normal general chat assistant. The prompt is tiny (fast first words, most of
        // all on the phone's own model, which reads the whole prompt before it writes anything): drive facts and the
        // file tools only when this message is about the user's files (attached / "this" file, or a drive question).
        // v2.9.16: a drive-sounding question with no exact engine answer still gets the drive overview (counts/sizes by type,
        // folders, newest and biggest files — details only, never contents), so Ghost AI answers as the drive's assistant.
        val driveAsk = GhostAiPrompt.looksLikeDrive(job.question)
        val fileContext = focus.isNotEmpty() || qa != null || driveAsk
        val budget = if (online) 3000 else if (small) 400 else 800
        val overviewFacts = if (driveAsk && qa == null) items.map { factOf(it, facts, ::path) } else emptyList()
        val recentFacts = if (driveAsk && qa == null) (items.sortedByDescending { it.date }.take(8) + items.sortedByDescending { it.size }.take(4)).distinctBy { it.messageId }.map { factOf(it, facts, ::path) } else emptyList()
        val data = if (fileContext) Grounding.build(overviewFacts, if (driveAsk && qa == null) folders.map { path(it.id) } else emptyList(), recentFacts, focus,
            qa?.text?.let { com.ghostsensei.drive.ui.Markdown.strip(it) }, budget) else ""
        val history = dao.lastMessages(sessionId, if (online) 13 else 5).reversed().filter { it.id < uptoMessageId && it.status != "error" && it.text.isNotBlank() }
        val rule = ChatLang.rule(job.lang)
        val sys = buildString {
            append(GhostAiPrompt.base(name, fileContext)).append("\n")
            if (fileContext) {
                append("For questions about the user's own files use only the DRIVE FACTS below; never invent file names or numbers.\n")
                if (focus.isNotEmpty()) {
                    append("TOOLS: if the user wants an action on the file, reply with ONLY one JSON line, e.g. {\"tool\":\"blur\",\"args\":{}}. ")
                    append("Available: ").append(ChatTools.PROMPT).append(". Otherwise answer normally.\n")
                }
                if (image && frames.isNotEmpty() && focus.firstOrNull()?.kind == "IMAGE") append("The user's photo is attached to this message; look at it to answer.\n")
                append(data)
            }
            append(rule)
        }
        val turns = history.takeLast(if (online) 12 else if (small) 2 else 4).map { m -> OnlineAi.Turn(m.fromUser, if (online) m.text.take(1500) else m.text.take(300)) }
        ChatPrompt(sys, turns, frames.filter { it.exists() }.take(if (online) 4 else 1))
    }

    /** The on-device prompt: everything in one user turn (the .task bundle wraps it in the model's own chat template). */
    fun flatten(p: ChatPrompt, lang: LangPick, stronger: Boolean): String = buildString {
        append(p.system).append("\n\n")
        val prev = p.turns.dropLast(1)
        if (prev.isNotEmpty()) {
            append("CONVERSATION SO FAR:\n")
            prev.forEach { t -> append(if (t.fromUser) "User: " else "Ghost AI: ").append(t.text.replace('\n', ' ')).append("\n") }
            append("\n")
        }
        append("USER'S NEW MESSAGE: ").append(p.turns.lastOrNull()?.text.orEmpty()).append("\n\n")
        append(if (stronger) ChatLang.strongerRule(lang) else ChatLang.rule(lang))
    }

    data class Final(val text: String, val itemKeys: String, val tool: ToolCall?)

    /** v2.7 post-processing of a model reply: tool JSON → validated call; filler stripped; honest fallback; cards only for named files. */
    suspend fun finish(raw: String, job: ChatJob?): Final = withContext(Dispatchers.IO) {
        val l = job?.lang?.lang ?: replyLang().lang
        when (val p = ChatTools.parse(raw)) {
            is ToolParse.Call -> if (job != null && (GhostAiPrompt.looksLikeDrive(job.question) || job.attachments.isNotEmpty() || job.refs.isNotEmpty())) Final(FillerFilter.clean(p.text), "", p.call) else Final(FillerFilter.clean(p.text).ifBlank { Honesty.noAnswer(l) }, "", null)
            is ToolParse.Invalid -> {
                val t = FillerFilter.clean(p.text)
                Final(t.ifBlank { Honesty.noAnswer(l) }, "", null)
            }
            is ToolParse.Text -> {
                val t = FillerFilter.clean(p.text)
                if (t.isBlank()) Final(Honesty.noAnswer(l), "", null)
                else {
                    val requestedFiles = job != null && (GhostAiPrompt.looksLikeDrive(job.question) || job.attachments.isNotEmpty())
                    val files = if (requestedFiles) Graph.repo.dao.allItemsNow().filter { !it.caption.contains("#gd-rendition") } else emptyList()
                    val named = Grounding.mentioned(t, files.map { it.name }).toSet()
                    val keys = files.filter { it.name in named }.take(12).joinToString(",") { "m:${it.messageId}" }
                    Final(t, keys, null)
                }
            }
        }
    }

    /** v2.7: run a tool the model chose (validated). Posts its own messages. */
    suspend fun runTool(context: Context, sid: Long, call: ToolCall, ctx: Ctx, engine0: DriveQueryEngine? = null, t0: Long = SystemClock.elapsedRealtime()) = withContext(Dispatchers.IO) {
        val items = Graph.repo.dao.allItemsNow()
        val folders = Graph.repo.dao.allFolders()
        val engine = engine0 ?: DriveQueryEngine(items, folders, MediaProbe.load(), lang, content = ContentIndex.hay(Graph.app))
        val d = call.tool
        // the files it works on: attached → named in args → this chat's context
        val named = call.str("file")?.let { n -> GhostAiEngine.retrieveRelevantItems(n, items, folders, ctx.folderId).filterIsInstance<DriveItem.File>().map { attachmentOf(it.f) } }.orEmpty()
        val refs = ctx.attachments.ifEmpty { named.take(1).ifEmpty { contextRefs(sid, ctx) } }
        fun fits(a: ChatAttachment) = when (d.target) { ToolTarget.IMAGE -> a.isImage; ToolTarget.VIDEO, ToolTarget.VIDEOS -> a.isVideo; else -> true }
        val targets = refs.filter(::fits)
        suspend fun say(text: String, keys: String = "") { dao.insertMessage(AiMessageEntity(sessionId = sid, fromUser = false, text = text, createdAt = System.currentTimeMillis(), itemKeys = keys, meta = "Ghost AI")) }
        when (d.id) {
            "search", "list" -> {
                val words = (call.str("query") ?: "").split(" ").filter { it.isNotBlank() }
                val sort = when (call.str("sort")) { "size" -> QSort.SIZE; "duration" -> QSort.DURATION; "name" -> QSort.NAME; else -> QSort.DATE }
                val type = call.str("type")?.takeIf { it != "any" }
                val folderTarget = call.str("folder")
                val q = DataQuery(op = if (folderTarget != null) QOp.FOLDER_CONTENTS else QOp.LIST, sort = sort, words = words + listOfNotNull(type), target = folderTarget)
                saveAnswer(sid, engine.run(q), "Ghost AI")
            }
            "plan" -> {
                // v2.9.22: the model proposed a drive change → ALL matching files, a plan, and Confirm (always, for the model)
                val op = when (call.str("action")) {
                    "move" -> AiPlan.Op.MOVE; "rename" -> AiPlan.Op.RENAME; "star" -> AiPlan.Op.STAR; "unstar" -> AiPlan.Op.UNSTAR
                    "folder" -> AiPlan.Op.NEW_FOLDER; "share_link" -> AiPlan.Op.SHARE_LINK; "restore" -> AiPlan.Op.RESTORE; "trash" -> AiPlan.Op.TRASH
                    else -> null
                }
                if (op == null) { say(Honesty.noAnswer(replyLang().lang)); return@withContext }
                lastShownNow = lastShownItems(sid)
                val what = call.str("files").orEmpty()
                fun findAll(w: String): List<DriveItem> {
                    DataQueryParser.parseTarget(w, folders.map { it.name })?.let { dq ->
                        val a = engine.run(dq.copy(all = true))
                        val byId = items.associateBy { it.messageId }
                        val hit = a.keys.mapNotNull { k -> k.removePrefix("m:").toLongOrNull()?.let { byId[it] } }.map { DriveItem.File(it) }
                        if (hit.isNotEmpty()) return hit
                    }
                    val loose = DataQueryParser.parseLoose(w, folders.map { it.name })?.let { engine.run(it.copy(all = true)) }
                    val byId = items.associateBy { it.messageId }
                    return loose?.keys?.mapNotNull { k -> k.removePrefix("m:").toLongOrNull()?.let { byId[it] } }?.map { DriveItem.File(it) }.orEmpty()
                }
                val attached = ctx.attachments.filter { it.isDrive }.mapNotNull { a -> items.firstOrNull { it.messageId == a.messageId } }.map { DriveItem.File(it) }
                val targets = when {
                    op == AiPlan.Op.NEW_FOLDER -> emptyList()
                    attached.isNotEmpty() -> attached
                    op == AiPlan.Op.RESTORE -> restoreTargets(context, what.ifBlank { "sab" }, ::findAll)
                    else -> targetsFor(what.ifBlank { "this" }, ::findAll)
                }
                val name = when (op) { AiPlan.Op.MOVE -> call.str("folder"); AiPlan.Op.NEW_FOLDER -> call.str("name") ?: call.str("folder"); AiPlan.Op.RENAME -> call.str("name"); else -> null }
                val r = planReply(context, op, targets, name, folders, what, fromModel = true)
                dao.insertMessage(AiMessageEntity(sessionId = sid, fromUser = false, text = r.text, createdAt = System.currentTimeMillis(),
                    action = r.action?.let { json.encodeToString(it) }, actionDone = r.done, itemKeys = r.items.joinToString(",") { it.key }, meta = "Ghost AI"))
            }
            else -> {
                val cmd: FileCmd? = when (d.id) {
                    "open", "play" -> FileCmd.Play
                    "details" -> FileCmd.Details(false)
                    "describe" -> FileCmd.Details(true)
                    "rotate" -> FileCmd.Edit(EditOp.ROTATE)
                    "remove_bg" -> FileCmd.Edit(EditOp.REMOVE_BG)
                    "trim" -> FileCmd.Edit(EditOp.TRIM, call.num("start") ?: 0.0, call.num("end"))
                    "merge" -> FileCmd.Edit(EditOp.MERGE)
                    else -> ChatTools.opOf(call)?.let { (op, a) -> FileCmd.Photo(op, a) }
                }
                if (cmd == null) { say(Honesty.noAnswer(replyLang().lang)); return@withContext }
                val min = if (d.target == ToolTarget.VIDEOS) 2 else 1
                if (targets.size < min) {
                    pendingTool[sid] = call
                    val filter = when (d.target) { ToolTarget.IMAGE -> PickFilter.IMAGE; ToolTarget.VIDEO, ToolTarget.VIDEOS -> PickFilter.VIDEO; else -> PickFilter.ANY }
                    askPick(sid, chatJobsQuestion(sid), cmd, filter, min, refs.filterNot(::fits), targets, null)
                    return@withContext
                }
                applyCmd(context, sid, AttachRoute.Apply(cmd, targets, fromContext = ctx.attachments.isEmpty()), ctx, engine, t0)
            }
        }
    }

    private suspend fun chatJobsQuestion(sid: Long): String = dao.lastMessages(sid, 6).firstOrNull { it.fromUser }?.text.orEmpty()

    /** v2.6: a describe job for the model / Online vision (what the phone saw, the frames, the question) */
    data class DescribeJob(val question: String, val signals: String, val frames: List<java.io.File>)
    val describeJobs = java.util.concurrent.ConcurrentHashMap<Long, DescribeJob>()

    /** What the model gets: rules + drive facts (system), the conversation turns, images (Online only). */
    data class ChatPrompt(val system: String, val turns: List<OnlineAi.Turn>, val images: List<java.io.File> = emptyList())

    private fun langRule(): String = ChatLang.rule(replyLang())

    suspend fun buildChat(sessionId: Long, uptoMessageId: Long, folderId: String?, online: Boolean): ChatPrompt = withContext(Dispatchers.IO) {
        val name = Graph.prefs.userName.value
        describeJobs.remove(uptoMessageId)?.let { d ->
            val sys = buildString {
                append(GhostAiPrompt.base(name, fileContext = false)).append(" ").append(langRule())
                if (name.isNotBlank()) append(" The user's name is $name.")
                append(" By default describe what is in the user's photo/video naturally in 3-6 sentences; follow the user's requested length or format instead: the scene, people, objects, any visible text and its meaning. ")
                if (online) append("You are given the image(s)/frames; also use the on-phone signals. ")
                else append("You cannot see the image; you only get signals detected on the phone (labels, text, faces). Describe from them and don't invent details beyond them. ")
            }
            return@withContext ChatPrompt(sys, listOf(OnlineAi.Turn(true, "Question: ${d.question}\nOn-phone signals: ${d.signals}")), if (online) d.frames else emptyList())
        }
        val history = dao.lastMessages(sessionId, if (online) 21 else 9).reversed().filter { it.id < uptoMessageId && it.status != "error" && it.text.isNotBlank() }
        val question = history.lastOrNull { it.fromUser }?.text.orEmpty()
        val items = Graph.repo.dao.allItemsNow()
        val folders = Graph.repo.dao.allFolders()
        val engine = DriveQueryEngine(items, folders, MediaProbe.load(), lang, content = ContentIndex.hay(Graph.app))
        // retrieval over the whole index with the message's meaningful words (filler like "je/he/main" dropped)
        val words = ChatRouter.meaningfulWords(question).joinToString(" ")
        val matches = if (words.isBlank() || !GhostAiPrompt.looksLikeDrive(question)) emptyList() else DataQueryParser.parseLoose(words, folders.map { it.name })?.let { q ->
            val a = engine.run(q.copy(all = true))
            a.keys.mapNotNull { k -> k.removePrefix("m:").toLongOrNull() }.mapNotNull { id -> engine.files.firstOrNull { it.messageId == id } }
        }.orEmpty()
        // v2.9.16: a drive question with no word match still gets the drive overview (details only, never contents)
        val overview = matches.isEmpty() && GhostAiPrompt.looksLikeDrive(question)
        val shown = if (overview) (items.sortedByDescending { it.date }.take(8) + items.sortedByDescending { it.size }.take(4)).distinctBy { it.messageId } else matches
        val data = if (shown.isEmpty()) "" else engine.modelContext(shown, if (online) 3000 else 500)
        val sys = buildString {
            // v2.9.8: a general assistant too; drive facts when the message's words matched the user's files or sound like a drive ask
            append(GhostAiPrompt.base(name, overview || matches.isNotEmpty())).append(" ").append(langRule())
            if (overview) append("\nDRIVE OVERVIEW: ").append(items.size).append(" files, ").append(com.ghostsensei.drive.ai.chat.Grounding.bytes(items.sumOf { it.size }))
                .append(", ").append(folders.size).append(" folders; by type: ")
                .append(items.groupBy { it.kind.lowercase() }.entries.sortedByDescending { it.value.size }.joinToString(", ") { (k, l) -> "$k ${l.size}" }).append(".")
            if (data.isNotBlank()) append("\nIf the question is about the user's own files, use only these drive facts (newest and biggest shown when nothing matched):\n").append(data)
        }
        val turns = history.takeLast(if (online) 12 else 4).map { m -> OnlineAi.Turn(m.fromUser, if (online) m.text.take(1500) else m.text.take(200)) }
        ChatPrompt(sys, turns)
    }

    /** The on-device model's prompt (Gemma chat format) from the same pieces; small context. */
    suspend fun buildPrompt(sessionId: Long, uptoMessageId: Long, folderId: String?): String {
        val p = buildChat(sessionId, uptoMessageId, folderId, online = false)
        return buildString {
            append("<start_of_turn>user\n").append(p.system).append("\n")
            p.turns.dropLast(1).forEach { t -> append(if (t.fromUser) "User: " else "Ghost AI: ").append(t.text).append("\n") }
            append(p.turns.lastOrNull()?.text.orEmpty()).append("<end_of_turn>\n<start_of_turn>model\n")
        }
    }

    // ------------------------------------------------------------------ deterministic handling

    data class Reply(val text: String, val action: StoredAction? = null, val items: List<DriveItem> = emptyList(), val done: Boolean = false)

    private suspend fun handle(context: Context, intent: AiIntent, ctx: Ctx, engine: DriveQueryEngine? = null, pendingCommand: String = ""): Reply {
        val repo = Graph.repo
        val items = repo.dao.allItemsNow()
        val folders = repo.dao.allFolders()
        fun find(target: String): List<DriveItem> {
            if (target == "this") return listOfNotNull(ctx.currentItem?.let { DriveItem.File(it) })
            // v2.5: "sabse badi video chalao", "kal wali photo delete karo" → the data engine picks the file
            if (engine != null) {
                DataQueryParser.parseTarget(target, folders.map { it.name })?.let { dq ->
                    val a = engine.run(dq.copy(all = true), ctx.currentItem)
                    val byId = items.associateBy { it.messageId }
                    val hit = a.keys.mapNotNull { k -> k.removePrefix("m:").toLongOrNull()?.let { byId[it] } }.map { DriveItem.File(it) }
                    if (hit.isNotEmpty()) return if (dq.op == QOp.TOP && dq.limit != null) hit.take(dq.limit) else hit
                }
            }
            return GhostAiEngine.retrieveRelevantItems(target, items, folders, ctx.folderId)
        }
        fun folderByName(n: String): FolderEntity? {
            val l = n.lowercase(Locale.ROOT).removeSuffix(" folder").trim()
            return folders.firstOrNull { it.name.lowercase(Locale.ROOT) == l } ?: folders.firstOrNull { it.name.lowercase(Locale.ROOT).contains(l) }
        }
        fun notFound(target: String) = Reply(t("I couldn't find \"$target\" in your drive.", "\"$target\" drive mein nahi mila.", "\"$target\" ड्राइव में नहीं मिला।"))
        // v2.6: no file found for a command → say so and open the picker (the command runs after picking)
        fun pickInstead(target: String, cmd: FileCmd): Reply {
            val head = if (target == "this" || AttachRouter.isGeneric(target)) t("Which file? Pick it 👇 and I'll do it right away.", "Kaunsi file? Chun lo 👇, chunte hi kar dunga.", "कौन-सी फ़ाइल? चुनें 👇, चुनते ही कर दूँगा।")
                else notFound(target).text + " " + t("Pick it 👇 and I'll do it right away.", "Chun lo 👇, chunte hi kar dunga.", "चुनें 👇, चुनते ही कर दूँगा।")
            val f = cmd.filter.let { fl -> AttachRouter.kindHint(target)?.takeIf { fl.accepts(it) && (fl == PickFilter.ANY || fl == PickFilter.MEDIA) }?.let { if (it == "IMAGE") PickFilter.IMAGE else PickFilter.VIDEO } ?: fl }
            return Reply(head, action = StoredAction("pick", name = pendingCommand, op = f.name, a = cmd.min.toDouble(), summary = "Pick"), done = false)
        }

        return when (intent) {
            is AiIntent.HowTo -> Reply(AppGuide.answer(intent.topic, lang))
            AiIntent.Help -> Reply(AppGuide.answer(null, lang))
            is AiIntent.Find -> {
                val hits = find(intent.query)   // v2.9.22: every match, no cap
                Reply(GhostAiEngine.synthesizeLocalAnswer(intent.query, hits, paths(hits, folders), null, false, items.size, lang), items = hits)
            }
            AiIntent.Summary -> Reply(summary(items, folders))
            // v2.9.22: drive work again, the safe way — find ALL files → short plan → Confirm (see AiPlan)
            is AiIntent.CreateFolder -> planReply(context, AiPlan.Op.NEW_FOLDER, emptyList(), intent.name, folders, "")
            is AiIntent.Rename -> targetsFor(intent.target, ::find).let { tg ->
                val one = tg.firstOrNull()
                planReply(context, AiPlan.Op.RENAME, tg, if (one is DriveItem.File) withExtension(intent.newName, one.name) else intent.newName, folders, intent.target)
            }
            is AiIntent.Move -> planReply(context, AiPlan.Op.MOVE, targetsFor(intent.target, ::find), intent.folder, folders, intent.target)
            is AiIntent.Delete -> planReply(context, AiPlan.Op.TRASH, targetsFor(intent.target, ::find), null, folders, intent.target)
            is AiIntent.Star -> planReply(context, if (intent.star) AiPlan.Op.STAR else AiPlan.Op.UNSTAR, targetsFor(intent.target, ::find), null, folders, intent.target)
            is AiIntent.Restore -> planReply(context, AiPlan.Op.RESTORE, restoreTargets(context, intent.target, ::find), null, folders, intent.target)
            is AiIntent.ShareLink -> planReply(context, AiPlan.Op.SHARE_LINK, targetsFor(intent.target, ::find), null, folders, intent.target)
            is AiIntent.Sort -> {
                val name = when (intent.key) { SortKey.SIZE -> "SIZE"; SortKey.DATE -> "DATE"; SortKey.NAME, SortKey.TYPE -> "NAME" }
                SortBus.sort.value = name
                Reply(t("Files are now sorted by ${name.lowercase()}.", "Files ab ${name.lowercase()} ke hisaab se sorted hain.", "फ़ाइलें अब ${name.lowercase()} से क्रमित हैं।"), done = true)
            }
            is AiIntent.Play -> {
                val f = find(intent.target).filterIsInstance<DriveItem.File>().firstOrNull() ?: return pickInstead(intent.target, FileCmd.Play)
                Reply(t("Opening **${f.name}**…", "**${f.name}** khol raha hoon…", "**${f.name}** खोल रहा हूँ…"), items = listOf(f),
                    action = StoredAction("play", listOf(f.key), summary = "Play"), done = false)
            }
            is AiIntent.Setting -> setting(intent)
            is AiIntent.Edit -> {
                val f = find(intent.target).filterIsInstance<DriveItem.File>().firstOrNull { file ->
                    val k = file.f.kind
                    // v2.9.33: the video editor is gone; "open the editor" only fits photos
                    (intent.op.forImage && k == FileKind.IMAGE.name) || (intent.op.forVideo && k == FileKind.VIDEO.name && intent.op != EditOp.OPEN_EDITOR)
                } ?: return pickInstead(intent.target, FileCmd.Edit(intent.op, intent.a, intent.b))
                if (intent.op == EditOp.OPEN_EDITOR) {
                    EditorBus.open.value = f.f.messageId
                    return Reply(t("Opening the editor for **${f.name}**.", "**${f.name}** ka editor khol raha hoon.", "**${f.name}** का एडिटर खोल रहा हूँ।"), items = listOf(f), done = true)
                }
                val job = EditJobs.enqueue(context, f.f, intent.op.name, intent.a, intent.b)
                Reply(
                    t("On it: ${EditJobs.label(intent.op.name, lang)} for **${f.name}**. It runs in the background (see Transfers) and saves a new file next to the original.",
                        "Shuru: **${f.name}** — ${EditJobs.label(intent.op.name, lang)}. Background mein chalega (Transfers mein dekho), original ke paas nayi file banegi.",
                        "शुरू: **${f.name}** — ${EditJobs.label(intent.op.name, lang)}। नई फ़ाइल ओरिजिनल के पास बनेगी।") + if (job == null) "" else "",
                    items = listOf(f), done = true, action = StoredAction("edit", listOf(f.key), op = intent.op.name, a = intent.a, b = intent.b, summary = "Edit"))
            }
            is AiIntent.Chat -> Reply(intent.text)
        }
    }

    /** v2.9.22: the files an ask means — "inko / these / sab" = every file of the last answer that showed files. */
    @Volatile private var lastShownNow: List<DriveItem> = emptyList()

    private fun targetsFor(target: String, find: (String) -> List<DriveItem>): List<DriveItem> =
        if (AttachRouter.isGeneric(target) && target != "this" && lastShownNow.isNotEmpty()) lastShownNow
        else find(target).ifEmpty { if (AttachRouter.isGeneric(target)) lastShownNow else emptyList() }

    /** "restore X": the files in the Bin that match X ("sab" / "all" = the whole Bin). */
    private suspend fun restoreTargets(context: Context, target: String, find: (String) -> List<DriveItem>): List<DriveItem> {
        val bin = com.ghostsensei.drive.ui.drawer.BinStore.get(context).entries.value
        val all = com.ghostsensei.drive.ui.drawer.BinView.resolve(bin, Graph.repo.dao.allItemsNow(), Graph.repo.dao.allFolders()).map { it.first }
        if (AttachRouter.isGeneric(target)) return all
        val hit = find(target).map { it.key }.toSet()
        return all.filter { it.key in hit }
    }

    /** Plan → run now (small, safe) or ask for one tap on Confirm. */
    private suspend fun planReply(context: Context, op: AiPlan.Op, targets: List<DriveItem>, name: String?, folders: List<FolderEntity>, asked: String, fromModel: Boolean = false): Reply {
        val inBin = com.ghostsensei.drive.ui.drawer.BinStore.get(context).entries.value.keys
        val plan = AiPlan.build(op, targets, inBin, name, folders, fromModel)
            ?: return Reply(if (op == AiPlan.Op.RESTORE && targets.isEmpty() && inBin.isEmpty()) t("The Bin is empty.", "Bin khali hai.", "बिन खाली है।") else AiPlan.nothingFound(lang, asked))
        val byKey = targets.associateBy { it.key }
        val shown = plan.keys.mapNotNull { byKey[it] }
        val first = shown.singleOrNull()?.name
        if (!AiPlan.needsConfirm(plan)) {
            val r = AiPlan.execute(context, plan, lang)
            return Reply(r.text, items = shown, done = true)
        }
        return Reply(AiPlan.question(plan, lang, first), action = AiPlan.toStored(plan), items = shown, done = false)
    }

    private fun setting(s: AiIntent.Setting): Reply {
        val p = Graph.prefs
        return when (s.key) {
            "theme" -> { p.setTheme(ThemeMode.valueOf(s.value)); Reply(t("Theme set to ${s.value.lowercase()}.", "Theme ${s.value.lowercase()} kar di.", "थीम ${s.value.lowercase()} कर दी।"), done = true) }
            "lang" -> { p.setLang(AppLang.valueOf(s.value)); Reply(t("Language changed.", "Language badal di.", "भाषा बदल दी।"), done = true) }
            "volume" -> {
                val pct = s.value.toInt()
                if (PlayerBus.openItemId != 0L) {
                    PlayerBus.volume.tryEmit(pct)
                    Reply(t("Volume set to $pct%.", "Volume $pct% kar diya.", "वॉल्यूम $pct% कर दिया।"), done = true)
                } else Reply(t("Open a video first, then tell me again — or swipe up on the right side in the player.\n\n", "Pehle video kholo, phir bolo — ya player mein right side upar swipe karo.\n\n", "पहले वीडियो खोलें, फिर कहें।\n\n") + AppGuide.answer("volume", lang))
            }
            else -> Reply(AppGuide.answer(null, lang))
        }
    }

    private fun paths(hits: List<DriveItem>, folders: List<FolderEntity>): Map<String, String> {
        val byId = folders.associateBy { it.id }
        fun path(id: String?): String {
            if (id == null) return "My Drive"
            val names = generateSequence(byId[id]) { f -> f.parentId?.let { byId[it] } }.take(10).map { it.name }.toList().reversed()
            return (listOf("My Drive") + names).joinToString(" / ")
        }
        return hits.associate { d -> d.key to when (d) { is DriveItem.File -> path(d.f.folderId); is DriveItem.Folder -> path(d.f.parentId) } }
    }

    private fun summary(items: List<ItemEntity>, folders: List<FolderEntity>): String {
        val total = items.sumOf { it.size }
        val byKind = items.groupBy { it.kind }.mapValues { (_, l) -> l.size to l.sumOf { it.size } }.entries.sortedByDescending { it.value.second }
        val topFolders = items.groupBy { it.folderId }.mapValues { (_, l) -> l.size to l.sumOf { it.size } }.entries
            .sortedByDescending { it.value.second }.take(5)
        val names = folders.associate { it.id to it.name }
        val kinds = byKind.joinToString("\n") { (k, v) -> "• ${k.lowercase().replaceFirstChar { it.uppercase() }}: ${v.first} (${formatBytes(v.second)})" }
        val tops = topFolders.joinToString("\n") { (id, v) -> "• ${names[id] ?: "My Drive"}: ${v.first} files, ${formatBytes(v.second)}" }
        return t("**${items.size} files · ${formatBytes(total)} · ${folders.size} folders**\n$kinds\n\nBiggest folders:\n$tops",
            "**${items.size} files · ${formatBytes(total)} · ${folders.size} folders**\n$kinds\n\nSabse bade folders:\n$tops",
            "**${items.size} फ़ाइलें · ${formatBytes(total)} · ${folders.size} फ़ोल्डर**\n$kinds\n\nसबसे बड़े फ़ोल्डर:\n$tops")
    }


    /**
     * v2.9.17 (Kanha 10:10 AM, after "Remove this photo's background" put 4 of his photos in a "Trash" folder):
     * Ghost AI is READ-ONLY. It can find, count, describe, open and play files, but it never deletes, trashes, moves,
     * renames, stars or creates anything in the drive. This is the one reply for every such ask.
     */
    fun readOnlyText(): String = t(
        "I can't change your files — Ghost AI only looks (find, count, details, open, play). To delete, move or rename, long-press the file in Drive (⋮ menu).",
        "Main files badal nahi sakta — Ghost AI sirf dekhta hai (dhundhna, ginti, details, kholna, chalana). Delete, move ya rename ke liye Drive mein file pe long-press karo (⋮ menu).",
        "मैं फ़ाइलें बदल नहीं सकता — Ghost AI सिर्फ़ देखता है (ढूँढना, गिनती, जानकारी, खोलना, चलाना)। डिलीट, मूव या नाम बदलने के लिए Drive में फ़ाइल पर देर तक दबाएँ (⋮ मेनू)।",
    )

    /** v2.9.22: "Cancel" under a plan — nothing changes. */
    suspend fun cancelPlan(msg: AiMessageEntity) = withContext(Dispatchers.IO) {
        dao.markActionDone(msg.id, "✕ " + AiPlan.cancelledText(lang))
    }

    /** Runs a play action or a confirmed plan (old trash chips are inert since v2.9.17). Returns a short result line. */
    suspend fun runAction(context: Context, msg: AiMessageEntity, onPlay: (ItemEntity) -> Unit): String = withContext(Dispatchers.IO) {
        val a = decodeAction(msg.action) ?: return@withContext ""
        val repo = Graph.repo
        val items = a.keys.mapNotNull { k ->
            when {
                k.startsWith("m:") -> k.removePrefix("m:").toLongOrNull()?.let { repo.dao.item(it) }?.let { DriveItem.File(it) }
                k.startsWith("f:") -> repo.dao.allFolders().firstOrNull { it.id == k.removePrefix("f:") }?.let { DriveItem.Folder(it) }
                else -> null
            }
        }
        // v2.9.22: a plan the user just confirmed → run it on the drive, report the result
        AiPlan.fromStored(a)?.let { plan ->
            val r = runCatching { AiPlan.execute(context, plan, lang) }.getOrElse { e ->
                AiPlan.Result(0, plan.count, t("Couldn't do it: ${e.message ?: "error"}", "Nahi ho paya: ${e.message ?: "error"}", "नहीं हो पाया: ${e.message ?: "error"}"))
            }
            dao.markActionDone(msg.id, "✓ " + r.text.lineSequence().first().take(120))
            dao.insertMessage(AiMessageEntity(sessionId = msg.sessionId, fromUser = false, text = r.text, createdAt = System.currentTimeMillis(), meta = t("instant", "turant", "तुरंत")))
            return@withContext r.text
        }
        val result = when (a.type) {
            // v2.9.17: an old "Move to Trash?" chip saved in a chat from 2.9.16 or earlier does nothing now (read-only)
            "trash" -> t("Nothing changed — Ghost AI no longer moves files.", "Kuch nahi badla — Ghost AI ab files move nahi karta.", "कुछ नहीं बदला — Ghost AI अब फ़ाइलें नहीं हटाता।")
            "play" -> { (items.firstOrNull() as? DriveItem.File)?.let { withContext(Dispatchers.Main) { onPlay(it.f) } }; t("Opened.", "Khol diya.", "खोल दिया।") }
            else -> ""
        }
        dao.markActionDone(msg.id, "✓ $result")
        result
    }
}

/** Sort requests from the AI to the Files tab. */
object SortBus {
    val sort = MutableStateFlow<String?>(null)
}
