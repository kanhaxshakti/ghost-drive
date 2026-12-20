package com.ghostsensei.drive.ai.voice

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/** One sequential native producer; at most one completed chunk waits ahead of playback. */
internal suspend fun <T> orderedAudioPipeline(chunks: List<String>, generate: suspend (String) -> T, play: suspend (T) -> Unit) = coroutineScope {
    val pending = Channel<T>(capacity = 1)
    val slots = kotlinx.coroutines.sync.Semaphore(2)
    val producer = launch(Dispatchers.Default) {
        try { for (chunk in chunks) { ensureActive(); slots.acquire(); pending.send(generate(chunk)) }; pending.close() }
        catch (e: Throwable) { pending.close(e); throw e }
    }
    try { for (audio in pending) { ensureActive(); try { play(audio) } finally { slots.release() } } }
    finally { producer.cancel(); pending.cancel() }
}

/** Short first phrase reduces first-chunk work without changing words/order. */
internal fun speechChunks(text: String): List<String> {
    val all = text.trim()
    if (all.length <= 120) return listOf(all).filter { it.isNotBlank() }
    val boundary = all.take(121).indexOfLast { it.isWhitespace() || it in ".!?।" }.takeIf { it >= 30 } ?: 120
    return listOf(all.take(boundary).trim()) + com.ghostsensei.drive.ai.ui.VoiceOutput.chunks(all.drop(boundary), 300)
}
