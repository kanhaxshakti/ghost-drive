package com.ghostsensei.drive.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.widget.Toast
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.data.DriveRepository
import com.ghostsensei.drive.data.ItemEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi

/**
 * v2.9.49 (Shakti, Nov 20): "Share in Telegram" on a file's action sheet — forward the ACTUAL file (every part of a
 * split file, in order) to a chat the user picks. The recipient is chosen and confirmed by the user every time;
 * nothing is ever sent on its own. Same forward mechanism PrivateLinks already uses (InputMessageForwarded).
 */

/** One pickable chat: title plus what makes the recipient unambiguous (kind + @username for people). */
data class TgChat(val id: Long, val title: String, val kind: String, val extra: String, val photoFileId: Int? = null, val photoPath: String? = null, val photoAccountId: String? = null)

object ShareInTelegram {

    /** Chats from the main list the user can forward to. Saved Messages is excluded — that IS the Drive. */
    suspend fun loadChats(repo: DriveRepository, limit: Int = 80): List<TgChat> = withContext(Dispatchers.IO) {
        val td = repo.td()
        val photoAccountId = com.ghostsensei.drive.data.AccountsStore.currentActiveId()
        fun active() = Graph.repo === repo && !td.closed && com.ghostsensei.drive.data.AccountsStore.currentActiveId() == photoAccountId
        check(active()) { "Account changed. Reopen sharing." }
        runCatching { td.send(TdApi.LoadChats(TdApi.ChatListMain(), limit)) }
        val ids = runCatching { td.send(TdApi.GetChats(TdApi.ChatListMain(), limit)) }.getOrNull()?.chatIds
            ?: throw IllegalStateException("chat list unavailable")
        val chats = ArrayList<TdApi.Chat>()
        for (id in ids) {
            val c = runCatching { td.send(TdApi.GetChat(id)) }.getOrNull()
            if (c != null && c.id != repo.savedChatId && c.title.isNotBlank()) chats.add(c)
        }
        val out = ArrayList<TgChat>()
        for (c in chats) {
            when (val t = c.type) {
                is TdApi.ChatTypePrivate -> {
                    val u = runCatching { td.send(TdApi.GetUser(t.userId)) }.getOrNull()
                    val un = u?.usernames?.activeUsernames?.firstOrNull()
                    val kind = if (u?.type is TdApi.UserTypeBot) "Bot" else "Person"
                    out.add(TgChat(c.id, c.title, kind, un?.let { "@$it" } ?: "", c.photo?.small?.id, c.photo?.small?.local?.takeIf { it.isDownloadingCompleted }?.path, photoAccountId))
                }
                is TdApi.ChatTypeBasicGroup -> out.add(TgChat(c.id, c.title, "Group", "", c.photo?.small?.id, c.photo?.small?.local?.takeIf { it.isDownloadingCompleted }?.path, photoAccountId))
                is TdApi.ChatTypeSupergroup -> out.add(TgChat(c.id, c.title, if (t.isChannel) "Channel" else "Group", "", c.photo?.small?.id, c.photo?.small?.local?.takeIf { it.isDownloadingCompleted }?.path, photoAccountId))
                else -> {}
            }
        }
        check(active()) { "Account changed. Reopen sharing." }
        out
    }

    /** Search filter for the picker — matches the title or the @username, case-insensitive (pure, unit-tested). */
    fun filter(chats: List<TgChat>, query: String): List<TgChat> {
        val q = query.trim()
        if (q.isEmpty()) return chats
        return chats.filter { it.title.contains(q, ignoreCase = true) || it.extra.contains(q, ignoreCase = true) }
    }

    /**
     * Forward the real file message(s) to [chatId]. A split file goes as every part, in order; an incomplete split
     * fails BEFORE anything is sent. Returns how many messages were forwarded; a mid-way failure says so honestly.
     */
    /**
     * v2.9.53 (Shakti, Nov 20 17:09 "sidha telegram hi open kar dena... temporary"): launches the REAL
     * Telegram app via its tg:// handler - nothing Telegram stays embedded in Ghost Drive; backing out of
     * Telegram returns here. Returns false when no Telegram app is installed.
     */
    fun openTelegramApp(ctx: android.content.Context): Boolean {
        val i = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("tg://"))
        i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { ctx.startActivity(i); true }.getOrDefault(false)
    }

    suspend fun forward(repo: DriveRepository, item: ItemEntity, chatId: Long): Int = withContext(Dispatchers.IO) {
        val saved = repo.savedChatId.takeIf { it != 0L } ?: throw IllegalStateException("Telegram not connected")
        val td = repo.td()
        val parts = repo.splitParts(item.messageId)
        val ids = if (parts.isNotEmpty()) {
            if (!repo.isSplitComplete(parts)) throw IllegalStateException("file parts missing")
            parts.map { it.messageId }
        } else listOf(item.messageId)
        var sent = 0
        for (id in ids) {
            td.send(TdApi.SendMessage(chatId, null, null, null, null, TdApi.InputMessageForwarded(saved, id, false, false, 0, null)))
            sent++
        }
        sent
    }
}

/** Pick a chat → confirm → the file is forwarded. Nothing sends without the user's tap on "Forward". */
@Composable
fun ShareInTelegramDialog(item: ItemEntity, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { Graph.repo }
    val accountId = remember { com.ghostsensei.drive.data.AccountsStore.currentActiveId() }
    fun accountActive() = Graph.repo === repo && com.ghostsensei.drive.data.AccountsStore.currentActiveId() == accountId
    var chats by remember { mutableStateOf<List<TgChat>?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<TgChat?>(null) }
    var sending by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val r = try { Result.success(ShareInTelegram.loadChats(repo)) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { Result.failure(error) }
        chats = r.getOrNull()
        loadFailed = r.isFailure
    }

    val target = confirm
    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        title = { Text(tr("Share in Telegram", "Telegram mein bhejo", "टेलीग्राम में भेजें")) },
        text = {
            when {
                target != null -> Text(tr(
                    "Forward \"${item.name}\" to ${target.title}?",
                    "\"${item.name}\" ko ${target.title} ko bhejein?",
                    "\"${item.name}\" को ${target.title} को भेजें?"))
                loadFailed -> Text(tr(
                    "Couldn't load your chats. Check the connection and try again.",
                    "Chats load nahi ho payi. Connection dekh kar dobara try karo.",
                    "चैट लोड नहीं हो पाईं। कनेक्शन देखकर फिर कोशिश करें।"))
                chats == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(tr("Loading chats…", "Chats aa rahi hain…", "चैट आ रही हैं…"))
                }
                else -> Column {
                    // v2.9.53 (Shakti, Nov 20 17:09): small toggle to jump straight into the real Telegram app
                    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            if (!ShareInTelegram.openTelegramApp(ctx)) {
                                Toast.makeText(ctx, tr("No Telegram app found on this phone", "Telegram app nahi mila", "टेलीग्राम ऐप नहीं मिला"), Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Open in the Telegram app", "Telegram app mein kholo", "टेलीग्राम ऐप में खोलें"))
                        }
                    }
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        label = { Text(tr("Search chats", "Chat dhundo", "चैट खोजें")) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    val shown = ShareInTelegram.filter(chats.orEmpty(), query)
                    if (shown.isEmpty()) {
                        Text(tr("No chat matches.", "Koi chat nahi mili.", "कोई चैट नहीं मिली।"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(shown, key = { it.id }) { c ->
                            RecipientRow(chat = c, repo = repo, onClick = { if (accountActive()) confirm = c })
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (target != null) {
                TextButton(enabled = !sending, onClick = {
                    sending = true
                    scope.launch {
                        val ok = runCatching { check(accountActive()) { "Account changed. Reopen sharing." }; ShareInTelegram.forward(repo, item, target.id) }
                        if (ok.isSuccess) {
                            Toast.makeText(ctx, tr("Sent to ${target.title}", "${target.title} ko bhej diya", "${target.title} को भेज दिया"), Toast.LENGTH_LONG).show()
                            onDismiss()
                        } else {
                            Toast.makeText(ctx, tr(
                                "Couldn't send: ${ok.exceptionOrNull()?.message ?: ""}",
                                "Bheja nahi gaya: ${ok.exceptionOrNull()?.message ?: ""}",
                                "नहीं भेजा जा सका: ${ok.exceptionOrNull()?.message ?: ""}"), Toast.LENGTH_LONG).show()
                            sending = false
                        }
                    }
                }) { Text(tr("Forward", "Bhejo", "भेजें")) }
            }
        },
        dismissButton = {
            if (!sending) TextButton(onClick = { if (target != null) confirm = null else onDismiss() }) {
                Text(if (target != null) tr("Back", "Wapas", "वापस") else tr("Cancel", "Cancel", "रद्द करें"))
            }
        },
    )
}

