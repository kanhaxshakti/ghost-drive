package com.ghostsensei.drive.ui

import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.core.FolderVideoBatch as B
import com.ghostsensei.drive.data.AccountsStore
import com.ghostsensei.drive.data.DriveRepository
import com.ghostsensei.drive.td.TdClient
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import org.drinkless.tdlib.TdApi

/** Captured account/client. Constructing or preparing never sends a message. */
class FolderBatchSession(private val repo: DriveRepository) {
    private val td: TdClient = repo.td()
    val account = B.Account(AccountsStore.currentActiveId(), repo.me.value?.id ?: 0, repo.savedChatId)
    fun active(): B.Account? = if (Graph.repo === repo && !td.closed) B.Account(
        AccountsStore.currentActiveId(), repo.me.value?.id ?: 0, repo.savedChatId) else null
    suspend fun chats() = ShareInTelegram.loadChats(repo)
    suspend fun videos(folderId: String, includeSubfolders: Boolean): List<B.Video> = withContext(Dispatchers.IO) {
        check(active() == account) { "Account changed. Reopen sharing." }
        val folders = repo.dao.allFolders()
        val ids = linkedSetOf(folderId)
        if (includeSubfolders) {
            var changed = true
            while (changed) { changed = false; folders.forEach { if (it.parentId in ids && ids.add(it.id)) changed = true } }
        }
        val files = ids.flatMap { repo.dao.itemsInNow(it) }.filter { it.kind == "VIDEO" || it.kind == "IMAGE" }.distinctBy { it.messageId }
            .sortedWith(compareBy({ it.name.lowercase() }, { it.messageId }))
        files.map { f ->
            val parts = repo.splitParts(f.messageId)
            check(parts.isEmpty() || repo.isSplitComplete(parts)) { "File parts missing: ${f.name}" }
            B.Video(f.messageId, f.name, if (parts.isEmpty()) listOf(f.messageId) else parts.sortedBy { it.idx }.map { it.messageId })
        }
    }
    suspend fun revalidate(plan: B.Plan) = withContext(Dispatchers.IO) {
        check(active() == account && plan.account == account) { "Account changed" }
        for (v in plan.videos) {
            val f = repo.dao.item(v.id) ?: error("Video removed: ${v.name}")
            check((f.kind == "VIDEO" || f.kind == "IMAGE") && f.name == v.name) { "Video changed. Review again." }
            val parts = repo.splitParts(v.id)
            check(parts.isEmpty() || repo.isSplitComplete(parts)) { "File parts missing" }
            val ids = if (parts.isEmpty()) listOf(v.id) else parts.sortedBy { it.idx }.map { it.messageId }
            check(ids == v.messageIds) { "File parts changed. Review again." }
            for (id in ids) {
                val message = td.send(TdApi.GetMessage(account.savedChatId, id))
                check(message.sendingState == null) { "Video not uploaded" }
                val properties=td.send(TdApi.GetMessageProperties(account.savedChatId,id))
                check(properties.canBeForwarded) { "This video cannot be forwarded: ${v.name}" }
            }
        }
        for (t in plan.targets) {
            val chat = td.send(TdApi.GetChat(t.id))
            check(chat.title == t.label) { "Recipient changed. Review again." }
            // Do not assume chat-list membership proves write/forward permission.
            check(chat.permissions?.canSendDocuments == true && chat.permissions?.canSendVideos == true && chat.permissions?.canSendPhotos == true) { "Cannot send files to ${t.label}" }
        }
    }
    suspend fun send(step: B.Step): B.Ack = withContext(Dispatchers.IO) {
        if (active() != account) return@withContext B.Ack.FAILED
        settledForward(td, account.savedChatId, step.target.id, step.messageId)
    }
}

/** Listen before submit so a fast send result cannot race the subscription. Never deletes or retries. */
internal suspend fun settledForward(td: TdClient, saved: Long, target: Long, sourceId: Long): B.Ack = settledForwardFromEvents(td.updates, target) {
    td.send(TdApi.SendMessage(target, null, null, null, null, TdApi.InputMessageForwarded(saved, sourceId, false, false, 0, null)))
}

internal suspend fun settledForwardFromEvents(updates: kotlinx.coroutines.flow.Flow<TdApi.Object>, target: Long, timeoutMs: Long = 45_000, submit: suspend () -> TdApi.Message): B.Ack = coroutineScope {
    val events = Channel<TdApi.Object>(Channel.UNLIMITED)
    val collector = launch(start = CoroutineStart.UNDISPATCHED) {
        updates.collect { e ->
            if (e is TdApi.UpdateMessageSendSucceeded || e is TdApi.UpdateMessageSendFailed) events.send(e)
        }
    }
    try {
        withTimeoutOrNull(timeoutMs) {
            val message = submit()
            if (message.sendingState == null) return@withTimeoutOrNull B.Ack.CONFIRMED
            if (message.sendingState is TdApi.MessageSendingStateFailed) return@withTimeoutOrNull B.Ack.FAILED
            while (true) {
                when (val event = events.receive()) {
                    is TdApi.UpdateMessageSendSucceeded -> if (event.oldMessageId == message.id && event.message.chatId == target) return@withTimeoutOrNull B.Ack.CONFIRMED
                    is TdApi.UpdateMessageSendFailed -> if (event.oldMessageId == message.id && event.message.chatId == target) return@withTimeoutOrNull B.Ack.FAILED
                }
            }
            @Suppress("UNREACHABLE_CODE") B.Ack.UNKNOWN
        } ?: B.Ack.UNKNOWN
    } catch (_: Exception) { B.Ack.UNKNOWN } finally { collector.cancel(); events.close() }
}
