package com.ghostsensei.drive.viewer

/** In-memory only. Fixed labels and numeric range facts, never filenames, paths, IDs or exception messages. */
class PdfDiagnostics(private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    enum class Stage { RESOLVE, PROXY_OPEN, RENDERER_OPEN, PAGE_COUNT, PAGE_RENDER, RANGE_READ, RANGE_REQUEST, RANGE_AVAILABLE, RANGE_TIMEOUT, INTERRUPTED, FAILED, READY, WHOLE_FILE_CHOSEN }
    private val started = clock()
    private val events = java.util.ArrayDeque<String>()
    private var lastAvailable: Triple<Long?, Long?, Long?>? = null
    private var lastTelegram: Pair<String, Int>? = null
    @Synchronized fun record(stage: Stage, offset: Long? = null, count: Long? = null, available: Long? = null) {
        if (stage == Stage.RANGE_AVAILABLE) {
            val facts = Triple(offset, count, available)
            if (facts == lastAvailable) return
            lastAvailable = facts
        }
        append(buildString {
            append((clock() - started).coerceAtLeast(0)).append("ms ").append(stage.name)
            offset?.let { append(" offset=").append(it) }
            count?.let { append(" count=").append(it) }
            available?.let { append(" verified=").append(it) }
        })
    }
    @Synchronized fun failure(stage: Stage, error: Throwable) {
        // Class names/messages can themselves contain external text. Map only known failure types.
        val kind = when (error) {
            is java.io.InterruptedIOException -> "interrupted_io"
            is java.io.IOException -> "io"
            is SecurityException -> "security"
            is IllegalArgumentException -> "invalid_argument"
            is IllegalStateException -> "invalid_state"
            is UnsupportedOperationException -> "unsupported"
            else -> "other"
        }
        append("${(clock() - started).coerceAtLeast(0)}ms ${stage.name} error=$kind")
    }
    @Synchronized fun telegramFailure(operation: String, code: Int) {
        // Callers use these two fixed operation labels, not server-provided text.
        val safe = if (operation == "download") "download" else "prefix"
        if (lastTelegram == safe to code) return
        lastTelegram = safe to code
        append("${(clock() - started).coerceAtLeast(0)}ms TD_$safe code=$code")
    }
    private fun append(value: String) {
        if (events.peekLast()?.substringAfter("ms ") == value.substringAfter("ms ")) return
        while (events.size >= 128) events.removeFirst()
        events.addLast(value)
    }
    @Synchronized fun summary(): String = "PDF diagnostic v1 (local only)\n" + events.joinToString("\n")

    /**
     * v2.9.42: the newest events first, so the error screen shows the terminal lines (FAILED / RANGE_TIMEOUT / TD_*)
     * in its first visible rows without any scrolling. Same fixed labels as [summary]; no new content, just order.
     */
    @Synchronized fun tailSummary(maxLines: Int = 8): String {
        val tail = events.toList().takeLast(maxLines.coerceAtLeast(1)).asReversed()
        return "Latest events (newest first):\n" + tail.joinToString("\n")
    }
}
