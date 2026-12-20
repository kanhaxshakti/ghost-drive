package com.ghostsensei.drive.jobs

import com.ghostsensei.drive.core.formatBytes
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

/**
 * Offline saves are real downloads with live byte progress (`bytesDownloaded`, `totalBytes`, percentage),
 * pending/downloading spinner state (`Downloading... X% (MB/MB)`), and per-item cancellation handles.
 */
object OfflineProgress {
    private val rows = MutableStateFlow<List<WorkSnap>>(emptyList())
    val snaps: StateFlow<List<WorkSnap>> = rows.asStateFlow()
    private val handles = ConcurrentHashMap<String, Job>()

    fun begin(messageId: Long, name: String, total: Long, job: Job? = null): String {
        val id = "offline:$messageId:${java.util.UUID.randomUUID()}"
        job?.let { handles[id] = it }
        rows.update { old -> old.filterNot { it.id == id } + WorkSnap(
            id, setOf("offline"), "RUNNING", name = name,
            phase = "Saving offline", total = total.coerceAtLeast(0L),
        ) }
        return id
    }

    /** Extracts the Telegram `messageId` from an `offline:<messageId>:<uuid>` job id. */
    fun messageIdOf(id: String): Long? =
        if (id.startsWith("offline:")) id.removePrefix("offline:").substringBefore(':').toLongOrNull() else null

    /** Returns the active (`RUNNING`) offline download snapshot for [messageId], or null if not currently downloading. */
    fun activeForMessage(messageId: Long): WorkSnap? =
        rows.value.firstOrNull { it.state == "RUNNING" && messageIdOf(it.id) == messageId }

    /** Formats `"Downloading... X% (MB/MB)"` for pending/active offline downloads. */
    fun formatDownloadingLine(done: Long, total: Long): String {
        val d = done.coerceAtLeast(0L)
        val t = total.coerceAtLeast(0L)
        return if (t > 0L) {
            val pct = ((d.toDouble() / t.toDouble()) * 100.0).toInt().coerceIn(0, 100)
            "Downloading... $pct% (${formatBytes(d)}/${formatBytes(t)})"
        } else {
            "Downloading... (${formatBytes(d)})"
        }
    }

    /** Updates live `done` and `total` bytes for the active download row. */
    fun progress(id: String, done: Long, total: Long) {
        rows.update { old -> old.map { row ->
            if (row.id != id || row.state != "RUNNING") row else {
                val d = done.coerceAtLeast(0L)
                val t = total.coerceAtLeast(0L)
                val clampedDone = if (t > 0) d.coerceAtMost(t) else d
                if (t == row.total && clampedDone == row.done) row
                else row.copy(done = clampedDone, total = t)
            }
        } }
    }

    fun stage(id: String, phase: String) {
        rows.update { old -> old.map { row -> if (row.id == id && row.state == "RUNNING") row.copy(phase = phase) else row } }
    }

    fun finish(id: String, error: String? = null, cancelled: Boolean = false) {
        handles.remove(id)
        rows.update { old -> old.map { row -> if (row.id != id) row else row.copy(
            state = when { cancelled -> "CANCELLED"; error != null -> "FAILED"; else -> "SUCCEEDED" },
            done = if (!cancelled && error == null && row.total > 0) row.total else row.done,
            error = error,
        ) } }
    }

    fun cancel(id: String) {
        handles[id]?.cancel()
    }

    /** Cancels any active offline download for [messageId] and returns true if an active job was found. */
    fun cancelForMessage(messageId: Long): Boolean {
        val matching = rows.value.filter { it.state == "RUNNING" && messageIdOf(it.id) == messageId }
        if (matching.isEmpty()) return false
        matching.forEach { snap ->
            handles.remove(snap.id)?.cancel()
            finish(snap.id, cancelled = true)
        }
        return true
    }

    fun clearFinished() { rows.update { old -> old.filter { it.state == "RUNNING" } } }
}
