package com.ghostsensei.drive.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.ghostsensei.drive.MainActivity
import com.ghostsensei.drive.R
import com.ghostsensei.drive.ui.Markdown
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * Writes AI answers in a foreground service ("AI likh raha hai…"), so the answer keeps going with the screen off or
 * the app closed; the text is saved to chat history as it streams, and a notification says when it's done.
 */
class AiGenerationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<Job>(Channel.UNLIMITED)
    private var wake: PowerManager.WakeLock? = null

    data class Job(val messageId: Long, val sessionId: Long, val folderId: String?, val itemId: Long)

    override fun onBind(intent: Intent?): IBinder? = null

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)   // Channel.isEmpty
    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        val n = progressNotification(getString(R.string.ai_writing))
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIF_ID, n)
        wake = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ghostdrive:ai").apply { acquire(10 * 60_000L) }
        scope.launch {
            for (job in queue) {
                runCatching { generate(job) }.onFailure{e->
                    val prior=AiChat.dao.message(job.messageId)
                    if(prior?.status=="writing")AiChat.dao.updateMessage(job.messageId,"⚠️ "+(e.message ?: "Answer interrupted"),"error","")
                    AiChat.live.value=AiChat.live.value-job.messageId
                }
                if (queue.isEmpty) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val mid = intent?.getLongExtra(EXTRA_MSG, 0L) ?: 0L
        if (mid != 0L) {
            queue.trySend(Job(mid, intent!!.getLongExtra(EXTRA_SESSION, 0L), intent.getStringExtra(EXTRA_FOLDER), intent.getLongExtra(EXTRA_ITEM, 0L)))
        }
        return START_NOT_STICKY
    }

    // v2.9.63: which online chat path serves this message — the user's OpenAI-compatible custom endpoint when
    // he configured and chose one, otherwise Gemini exactly as before. Media goes only to Gemini; a custom
    // endpoint is text-only and is TOLD (via OnlineCustom.mediaNote) that the attachment was not sent.
    private fun onlineActive(): Boolean = if (OnlineCustom.active) true else OnlineAi.ready
    private suspend fun onlineChat(system: String, turns: List<OnlineAi.Turn>, images: List<java.io.File>, video: List<OnlineAi.FilePart>, onPartial: (String) -> Unit): String {
        val hasMedia = images.isNotEmpty() || video.isNotEmpty()
        // v2.9.63 r2: media keeps going to Gemini whenever a Gemini key exists, even while the custom
        // provider answers text. A text-only endpoint is never silently handed a message whose
        // attachment it cannot receive; with no Gemini key it is TOLD the attachment was not sent.
        return if (OnlineCustom.active && !(hasMedia && OnlineAi.ready))
            OnlineCustom.stream(system + OnlineCustom.mediaNote(hasMedia), turns, onPartial)
        else OnlineAi.stream(system + if (video.isNotEmpty()) "\nThe video the user is asking about is attached." else "", turns, images, video, onPartial = onPartial)
    }

    private suspend fun generate(job: Job) {
        val dao = AiChat.dao
        val t0 = SystemClock.elapsedRealtime()
        var lastSave = 0L
        var lastNotif = 0L
        val onPartial: (String) -> Unit = { partial ->
            AiChat.live.value = AiChat.live.value + (job.messageId to partial)
            val now = SystemClock.elapsedRealtime()
            if (now - lastSave > 700) {
                lastSave = now
                scope.launch { dao.updateWriting(job.messageId, partial) }
            }
            if (now - lastNotif > 1500) {
                lastNotif = now
                notify(progressNotification(Markdown.strip(partial).takeLast(90)))
            }
        }
        // v2.6: a re-signed / modified copy doesn't run the AI
        if (!com.ghostsensei.drive.Integrity.ok(this)) {
            dao.updateMessage(job.messageId, getString(R.string.tamper_title), "error", "")
            return
        }
        // v2.6: Ghost AI Online (the user's own key) first when it's on; on any error the on-device model answers
        var engineLabel = ""
        val describe = AiChat.describeJobs[job.messageId]
        // v2.7: a grounded chat answer (language-locked, filler-free, may call a tool)
        val chat = if (describe == null) AiChat.chatJobs.remove(job.messageId) else null
        if (chat != null) { chatAnswer(job, chat, onPartial, t0); return }
        val text: String? = run {
            if (onlineActive()) {
                val p = AiChat.buildChat(job.sessionId, job.messageId, job.folderId, online = true)
                val r = runCatching { onlineChat(p.system, p.turns, p.images, emptyList(), onPartial) }
                r.getOrNull()?.let { engineLabel = "Ghost AI Online"; return@run it }
                val err = r.exceptionOrNull()?.message ?: "error"
                GhostAiEngine.checkModel(this)
                if (!GhostAiEngine.modelState.value.ready) return@run "⚠️ Ghost AI Online: $err"
                if (describe != null) AiChat.describeJobs[job.messageId] = describe   // buildChat consumed it; the local path needs it again
                onPartial("_Online: ${err}_ \n\n")
            }
            val prompt = AiChat.buildPrompt(job.sessionId, job.messageId, job.folderId)
            engineLabel = Graph_modelLabel() + " · " + GhostAiEngine.backendLabel
            runCatching { GhostAiEngine.generateStreaming(this, prompt, onPartial) }.getOrElse { e -> "⚠️ " + (e.message ?: "AI error") }
        }
        val ms = SystemClock.elapsedRealtime() - t0
        val final = text?.ifBlank { null } ?: getString(R.string.ai_no_answer)
        val meta = "$engineLabel · ${"%.1f".format(ms / 1000.0)} s"
        dao.updateMessage(job.messageId, final, if (text == null) "error" else "done", meta)
        AiChat.live.value = AiChat.live.value - job.messageId
        if (AiChat.visibleScreens.get() == 0 && com.ghostsensei.drive.work.NotificationChoices.enabled(this, com.ghostsensei.drive.work.NotificationChoices.AI)) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(DONE_ID, NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_ghost)
                .setContentTitle(getString(R.string.ai_done))
                .setContentText(Markdown.strip(final).take(120))
                .setStyle(NotificationCompat.BigTextStyle().bigText(Markdown.strip(final).take(600)))
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .build())
        }
    }

    private suspend fun chatAnswer(job: Job, chat: AiChat.ChatJob, onPartial0: (String) -> Unit, t0: Long) {
        val dao = AiChat.dao
        // tool JSON is not shown while it streams
        val onPartial: (String) -> Unit = { p -> val s = p.trimStart(); if (!s.startsWith("{") && !s.startsWith("```")) onPartial0(p) }
        var engineLabel = ""
        var raw: String? = null
        if (onlineActive()) {
            val p = AiChat.buildGrounded(job.sessionId, job.messageId, chat, online = true, image = false)
            // v2.9.8: a video analysed in this chat stays attached, so the user can keep asking about it
            val video = VideoAi.sessionVideo[job.sessionId]?.let { listOf(it) }.orEmpty()
            val r = runCatching { onlineChat(p.system, p.turns, p.images, video, onPartial) }
            raw = r.getOrNull()
            if (raw != null) engineLabel = "Ghost AI Online"
            else {
                GhostAiEngine.checkModel(this)
                if (!GhostAiEngine.modelState.value.ready) raw = "⚠️ Ghost AI Online: " + (r.exceptionOrNull()?.message ?: "error")
            }
        }
        if (raw == null) {
            val loaded = kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { GhostAiEngine.prepareModel(this@AiGenerationService) }.getOrDefault(false) }
            if (!loaded && com.ghostsensei.drive.Graph.prefs.aiModel.value == AiModel.SMART) {
                // Smart didn't load (usually too little free RAM) → say so and offer Light with one tap
                val l = chat.lang.lang
                dao.updateMessage(job.messageId, when (l) {
                    com.ghostsensei.drive.ai.chat.ReplyLang.HINDI -> "Smart मॉडल इस फ़ोन पर लोड नहीं हो पाया (लोड त्रुटि जाँचें; RAM कम होने का प्रमाण नहीं)। Light मॉडल (1.6 GB) पर चलाएँ? नीचे बटन दबाइए।"
                    com.ghostsensei.drive.ai.chat.ReplyLang.ENGLISH -> "The Smart model couldn't load on this phone (see the load error; this is not proof of insufficient RAM). Switch to Light (1.6 GB)? Tap the button below."
                    else -> "Smart model is phone pe load nahi ho paya (load error dekhein; RAM kam hone ka proof nahi). Light model (1.6 GB) pe chalayein? Neeche button dabao."
                }, "done", "")
                AiChat.markAction(job.messageId, StoredAction("switch_light", summary = "Light"))
                AiChat.live.value = AiChat.live.value - job.messageId
                return
            }
            val vision = GhostAiEngine.visionReady
            var p = AiChat.buildGrounded(job.sessionId, job.messageId, chat, online = false, image = vision)
            // Preserve the grounded context. Engine rejects an over-limit input explicitly, never silently shrinks it.
            val bmp = if (vision) p.images.firstOrNull()?.let { f -> runCatching { decodeScaled(f, 768) }.getOrNull() } else null
            raw = runCatching { GhostAiEngine.generate(this, AiChat.flatten(p, chat.lang, false), bmp, onPartial) }.getOrElse { e -> "⚠️ " + (e.message ?: "AI error") }
            engineLabel = Graph_modelLabel() + " · " + GhostAiEngine.backendLabel
            // v2.9.8: no second "language post-check" generation any more — it could double the wait for an answer.
            bmp?.recycle()
        }
        val ms = SystemClock.elapsedRealtime() - t0
        // v2.7 (Kanha): no "Ghost AI Better · CPU" line under every answer — only the time
        val meta = "%.1f s".format(ms / 1000.0)
        val text = raw
        if (text == null || text.startsWith("⚠️")) {
            dao.updateMessage(job.messageId, text ?: getString(R.string.ai_no_answer), "error", meta)
            AiChat.live.value = AiChat.live.value - job.messageId
            return
        }
        val fin = AiChat.finish(text, chat)
        val shown = when {
            fin.tool != null && fin.text.isBlank() -> when (chat.lang.lang) {
                com.ghostsensei.drive.ai.chat.ReplyLang.HINDI -> "ठीक है, कर रहा हूँ 👍"
                com.ghostsensei.drive.ai.chat.ReplyLang.ENGLISH -> "On it 👍"
                else -> "Theek hai, kar raha hoon 👍"
            }
            else -> fin.text
        }
        dao.updateMessage(job.messageId, shown, "done", meta)
        if (fin.itemKeys.isNotBlank()) dao.setItemKeys(job.messageId, fin.itemKeys)
        AiChat.live.value = AiChat.live.value - job.messageId
        fin.tool?.let { call ->
            val item = if (job.itemId != 0L) com.ghostsensei.drive.Graph.repo.dao.item(job.itemId) else null
            runCatching { AiChat.runTool(this, job.sessionId, call, AiChat.Ctx(item, job.folderId, chat.attachments)) }
                .onFailure { e -> dao.insertMessage(AiMessageEntity(sessionId = job.sessionId, fromUser = false, text = "⚠️ " + (e.message ?: "error"), createdAt = System.currentTimeMillis(), status = "error")) }
        }
        if (AiChat.visibleScreens.get() == 0 && com.ghostsensei.drive.work.NotificationChoices.enabled(this, com.ghostsensei.drive.work.NotificationChoices.AI)) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(DONE_ID, NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_ghost)
                .setContentTitle(getString(R.string.ai_done))
                .setContentText(Markdown.strip(shown).take(120))
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .build())
        }
    }

    private fun decodeScaled(f: java.io.File, max: Int): android.graphics.Bitmap? {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(f.absolutePath, o)
        var s = 1
        while (o.outWidth / (s * 2) >= max || o.outHeight / (s * 2) >= max) s *= 2
        val b = android.graphics.BitmapFactory.decodeFile(f.absolutePath, android.graphics.BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        val k = max.toFloat() / maxOf(b.width, b.height)
        return if (k < 1f) android.graphics.Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true).also { if (it !== b) b.recycle() } else b
    }

    private fun Graph_modelLabel(): String = "Ghost AI " + com.ghostsensei.drive.Graph.prefs.aiModel.value.label.substringBefore(" ·")

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 7, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("open_ai", true),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun progressNotification(text: String): Notification = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_ghost)
        .setContentTitle(getString(R.string.ai_writing))
        .setContentText(text)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setContentIntent(openApp())
        .build()

    private fun notify(n: Notification) = getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n)

    override fun onDestroy() {
        runCatching { wake?.release() }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "ai"
        private const val NOTIF_ID = 4401
        private const val DONE_ID = 4402
        private const val EXTRA_MSG = "msg"
        private const val EXTRA_SESSION = "session"
        private const val EXTRA_FOLDER = "folder"
        private const val EXTRA_ITEM = "item"

        fun ensureChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Ghost AI", NotificationManager.IMPORTANCE_LOW))
            }
        }

        fun start(ctx: Context, messageId: Long, sessionId: Long, folderId: String?, itemId: Long) {
            val i = Intent(ctx, AiGenerationService::class.java)
                .putExtra(EXTRA_MSG, messageId).putExtra(EXTRA_SESSION, sessionId)
                .putExtra(EXTRA_FOLDER, folderId).putExtra(EXTRA_ITEM, itemId)
            ContextCompat.startForegroundService(ctx, i)
        }
    }
}
