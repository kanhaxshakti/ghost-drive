package com.ghostsensei.drive.bots

import com.ghostsensei.drive.td.TdClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi

/**
 * v2.9.9: creates / updates the Ghost bot folders in the user's Telegram (TDLib). Off the main thread, one call at a time.
 * Never sends a message to a bot and never presses Start: searchPublicChat only looks the bot up so it can be put in a folder.
 */
object BotFolders {
    data class BotFailure(val username: String, val reason: String)
    data class FolderResult(val name: String, val created: Boolean, val ok: Boolean, val added: Int, val error: String? = null, val dropped: List<String> = emptyList())
    data class Result(val folders: List<FolderResult>, val botFailures: List<BotFailure>, val skippedCategories: List<String>, val limitNote: String?)

    /** Telegram's caps for this account (Premium has higher ones). Defaults are the non-Premium values. */
    suspend fun limits(td: TdClient): BotFolderPlan.Limits = withContext(Dispatchers.IO) {
        suspend fun opt(name: String, def: Int): Int = runCatching {
            when (val v = td.send(TdApi.GetOption(name))) {
                is TdApi.OptionValueInteger -> v.value.toInt()
                else -> def
            }
        }.getOrDefault(def).takeIf { it > 0 } ?: def
        BotFolderPlan.Limits(opt("chat_folder_count_max", 10), opt("chat_folder_chosen_chat_count_max", 100))
    }

    @Volatile private var lastInfos: Array<TdApi.ChatFolderInfo>? = null

    /** Optional: call once when the TDLib client starts so the folder list is known without probing (see INTEGRATION.md). */
    fun onUpdate(u: TdApi.Object) { if (u is TdApi.UpdateChatFolders) lastInfos = u.chatFolders }

    /**
     * The user's folders (id + name). Uses the last updateChatFolders if [onUpdate] saw it; otherwise probes folder ids
     * with getChatFolder (ids are small numbers; a missing id answers an error quickly).
     */
    suspend fun existing(td: TdClient, maxProbe: Int = 64): List<BotFolderPlan.ExistingFolder> = withContext(Dispatchers.IO) {
        lastInfos?.let { infos -> return@withContext infos.map { BotFolderPlan.ExistingFolder(it.id, nameOf(it.name)) } }
        val out = ArrayList<BotFolderPlan.ExistingFolder>()
        var misses = 0
        for (id in 2..maxProbe) {
            val f = runCatching { td.send(TdApi.GetChatFolder(id)) }.getOrNull()
            if (f != null) { out += BotFolderPlan.ExistingFolder(id, nameOf(f.name)); misses = 0 } else if (++misses >= 24 && out.isNotEmpty()) break
        }
        out
    }

    private fun nameOf(n: TdApi.ChatFolderName?): String = n?.text?.text.orEmpty()

    private fun folderOf(name: String, chats: LongArray, base: TdApi.ChatFolder? = null): TdApi.ChatFolder =
        (base ?: TdApi.ChatFolder().apply {
            icon = TdApi.ChatFolderIcon("Bots")
            pinnedChatIds = LongArray(0); excludedChatIds = LongArray(0)
        }).apply {
            this.name = TdApi.ChatFolderName(TdApi.FormattedText(name, emptyArray()), false)
            includedChatIds = chats
            if (pinnedChatIds == null) pinnedChatIds = LongArray(0)
            if (excludedChatIds == null) excludedChatIds = LongArray(0)
        }

    private const val FLOOD_MSG = "Telegram asked to slow down. Try again in a few minutes."

    /** v2.9.23: true when Telegram answered "too many requests" (FLOOD_WAIT / 420 / 429). */
    fun isFlood(e: Throwable): Boolean {
        val code = (e as? com.ghostsensei.drive.td.TdException)?.code ?: 0
        return BotPhotoGate.floodWaitSeconds(code, e.message) != null
    }

    /** Plain words for Telegram's folder errors. */
    fun friendly(e: Throwable): String {
        val m = (e.message ?: "").uppercase()
        return when {
            "FILTER_INCLUDE_TOO_MUCH" in m || "CHATLIST_INCLUDE" in m || ("TOO MUCH" in m && "CHAT" in m) ->
                "Telegram allows only a limited number of chats in one folder."
            "DIALOG_FILTERS_TOO_MUCH" in m || "FILTERS_TOO_MUCH" in m || "TOO_MUCH" in m || "TOO MANY" in m ->
                "Telegram's folder limit is reached (10 folders, more with Premium). Delete a folder in Telegram or merge."
            "USERNAME_NOT_OCCUPIED" in m || "USERNAME_INVALID" in m || "NOT FOUND" in m -> "This bot no longer exists on Telegram."
            "FLOOD" in m || "TOO MANY REQUESTS" in m -> FLOOD_MSG
            else -> e.message?.take(120) ?: "Telegram error"
        }
    }

    /** Runs the plan: look up each bot once, then create or update each folder in order. */
    suspend fun apply(td: TdClient, plan: BotFolderPlan.Plan, onProgress: (String) -> Unit = {}): Result = withContext(Dispatchers.IO) {
        val ids = HashMap<String, Long>()
        val failures = ArrayList<BotFailure>()
        val all = plan.folders.flatMap { it.usernames }.distinctBy { it.lowercase() }
        // v2.9.23: Telegram limits username look-ups per ACCOUNT. At the first FLOOD_WAIT stop looking up the rest
        // (each further look-up only makes the account's pause longer, and while it lasts the Telegram app on this
        // same account cannot open bot links either). The skipped bots are reported, nothing else changes.
        var floodAt = -1
        for ((i, u) in all.withIndex()) {
            if (floodAt >= 0) { failures += BotFailure(u, FLOOD_MSG); continue }
            onProgress("@$u (${i + 1}/${all.size})")
            runCatching { td.send(TdApi.SearchPublicChat(u)) }
                .onSuccess { chat ->
                    val isBot = (chat.type as? TdApi.ChatTypePrivate)?.let { p ->
                        runCatching { td.send(TdApi.GetUser(p.userId)).type is TdApi.UserTypeBot }.getOrDefault(true)
                    } ?: false
                    if (isBot) ids[u.lowercase()] = chat.id else failures += BotFailure(u, "This username is not a bot any more.")
                }
                .onFailure { failures += BotFailure(u, friendly(it)); if (isFlood(it)) floodAt = i }
        }
        val results = ArrayList<FolderResult>()
        var limitNote: String? = null
        for (f in plan.folders) {
            onProgress(f.name)
            val chats = f.usernames.mapNotNull { ids[it.lowercase()] }
            if (chats.isEmpty()) { results += FolderResult(f.name, f.existingId == null, false, 0, "None of these bots could be found.", f.dropped); continue }
            val r = runCatching {
                if (f.existingId != null) {
                    val cur = td.send(TdApi.GetChatFolder(f.existingId))
                    val merged = (cur.includedChatIds.orEmptyLongs().toList() + chats).distinct()
                    val room = (BotFolderCap.cap - cur.pinnedChatIds.orEmptyLongs().size - cur.excludedChatIds.orEmptyLongs().size).coerceAtLeast(1)
                    td.send(TdApi.EditChatFolder(f.existingId, folderOf(f.name, merged.take(room).toLongArray(), cur)))
                    FolderResult(f.name, false, true, chats.size, null, f.dropped)
                } else {
                    td.send(TdApi.CreateChatFolder(folderOf(f.name, chats.toLongArray())))
                    FolderResult(f.name, true, true, chats.size, null, f.dropped)
                }
            }.getOrElse { e ->
                val msg = friendly(e)
                if (limitNote == null && "limit" in msg.lowercase()) limitNote = msg
                FolderResult(f.name, f.existingId == null, false, 0, msg, f.dropped)
            }
            results += r
        }
        Result(results, failures, plan.skippedCategories, limitNote)
    }

    private fun LongArray?.orEmptyLongs(): LongArray = this ?: LongArray(0)
}

/** The per-folder chat cap used when merging into an existing folder (set from [BotFolders.limits] before apply). */
object BotFolderCap { @Volatile var cap: Int = 100 }
