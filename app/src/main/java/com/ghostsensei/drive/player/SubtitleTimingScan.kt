package com.ghostsensei.drive.player

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Incremental, retryable scan. Closing the panel or changing video cancels without publishing stale results. */
object SubtitleTimingScan {
    suspend fun <T, K> run(
        candidates: List<T>,
        cached: Map<K, SubtitleTimingMatch.Evidence>,
        keyOf: (T) -> K,
        nameOf: (T) -> String,
        sizeOf: (T) -> Long,
        download: suspend (T) -> File,
        onEvidence: (K, SubtitleTimingMatch.Evidence) -> Unit,
    ) {
        for (candidate in candidates) {
            coroutineContext.ensureActive()
            val key = keyOf(candidate)
            val previous = cached[key]
            if (previous != null && previous.status != SubtitleTimingMatch.Status.FAILED) continue
            val evidence = when {
                sizeOf(candidate) > SubtitleTimingMatch.MAX_FILE_BYTES -> SubtitleTimingMatch.Evidence(SubtitleTimingMatch.Status.TOO_LARGE)
                sizeOf(candidate) <= 0L -> SubtitleTimingMatch.Evidence(SubtitleTimingMatch.Status.UNKNOWN_SIZE)
                else -> try {
                    withContext(Dispatchers.IO) {
                        val file = download(candidate)
                        coroutineContext.ensureActive()
                        SubtitleTimingMatch.inspect(file, nameOf(candidate))
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    SubtitleTimingMatch.Evidence(SubtitleTimingMatch.Status.FAILED)
                }
            }
            coroutineContext.ensureActive()
            onEvidence(key, evidence)
        }
    }
}
