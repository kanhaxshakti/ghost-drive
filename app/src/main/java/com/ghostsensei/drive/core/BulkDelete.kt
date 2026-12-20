package com.ghostsensei.drive.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Counts user files, never transport messages or bytes. A dispatched but unacknowledged batch is uncertain. */
data class DeleteProgress(
    val total: Int = 0,
    val completed: Int = 0,
    val uncertain: Int = 0,
    val pending: Int = 0,
    val running: Boolean = true,
    val phase: String = "Preparing deletion",
    val completedIds: Set<Long> = emptySet(),
    val cleanupWarnings: Int = 0,
    val acceptedMessageIds: Set<Long> = emptySet(),
    val uncertainMessageIds: Set<Long> = emptySet(),
) {
    val fraction: Float get() = if (total == 0) 0f else completed.toFloat() / total
}

object BulkDelete {
    suspend fun run(
        files: Map<Long, Set<Long>>,
        valid: () -> Boolean,
        send: suspend (List<Long>) -> Unit,
        acknowledged: suspend (Set<Long>) -> Unit = {},
        progress: (DeleteProgress) -> Unit,
    ): DeleteProgress {
        require(files.all { (head, ids) -> head != 0L && head in ids && ids.all { it != 0L } })
        val accepted = linkedSetOf<Long>()
        val complete = linkedSetOf<Long>()
        var inflight = emptySet<Long>()
        fun state(running: Boolean, phase: String): DeleteProgress {
            val uncertain = files.count { (id, messages) -> id !in complete && messages.any { it in inflight || it in accepted } }
            return DeleteProgress(files.size, complete.size, uncertain, files.size - complete.size - uncertain,
                running, phase, complete.toSet(), acceptedMessageIds = accepted.toSet(), uncertainMessageIds = inflight.toSet())
        }
        progress(state(true, "Deleting from Telegram"))
        try {
            for (chunk in files.values.flatten().distinct().chunked(100)) {
                currentCoroutineContext().ensureActive()
                if (!valid()) return state(false, "Stopped: account changed").also(progress)
                inflight = chunk.toSet()
                progress(state(true, "Waiting for Telegram acknowledgement"))
                send(chunk)
                accepted += chunk
                inflight = emptySet()
                val newly = files.filter { (id, messages) -> id !in complete && accepted.containsAll(messages) }.keys
                complete += newly
                progress(state(true, "Deleting from Telegram"))
                acknowledged(newly)
            }
            return state(false, "Deletion requests acknowledged").also(progress)
        } catch (e: CancellationException) {
            progress(state(false, "Interrupted: check Telegram before trying again"))
            throw e
        } catch (_: Exception) {
            return state(false, if (inflight.isNotEmpty()) "Stopped: some deletion results are unconfirmed" else "Stopped: local update needs checking").also(progress)
        }
    }
}
