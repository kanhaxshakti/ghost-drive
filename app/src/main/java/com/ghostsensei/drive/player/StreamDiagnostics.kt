package com.ghostsensei.drive.player

/** Bounded session metrics. No identity, file name, URL, path, source contents or server error text. */
class StreamDiagnostics(private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val started = clock()
    private val tracked = HashMap<Int, Long>() // IDs stay private and are never rendered or exported.
    private var downloadedDelta = 0L
    private var handedToReader = 0L
    private var requests = 0L
    private var forced = 0L
    private var requestAckMs = 0L
    private var prefixWaitMs = 0L
    private var readWaitMs = 0L
    private var requestedOffset = 0L
    private var requestedLimit = 0L
    private var requestAt = -1L
    private var firstVerifiedMs: Long? = null
    private var lastVerified = 0L
    private var fullOwner = false
    private var errorCode: Int? = null
    @Synchronized fun track(id: Int, downloaded: Long) { if (tracked.size < 32) tracked.putIfAbsent(id, downloaded.coerceAtLeast(0)) }
    @Synchronized fun progress(id: Int, downloaded: Long) {
        val previous = tracked[id] ?: return
        downloadedDelta += (downloaded - previous).coerceAtLeast(0)
        tracked[id] = downloaded.coerceAtLeast(0)
    }
    @Synchronized fun request(offset: Long, limit: Long, force: Boolean, full: Boolean) {
        requests++; if (force) forced++
        requestedOffset = offset; requestedLimit = limit; fullOwner = full
        requestAt = clock(); firstVerifiedMs = null
    }
    @Synchronized fun requestReturned(elapsed: Long) { requestAckMs = elapsed.coerceAtLeast(0) }
    @Synchronized fun available(offset: Long, count: Long, elapsed: Long) {
        prefixWaitMs += elapsed.coerceAtLeast(0); lastVerified = count.coerceAtLeast(0)
        if (requestAt >= 0 && firstVerifiedMs == null && count > 0 && offset >= requestedOffset &&
            (requestedLimit == 0L || offset - requestedOffset < requestedLimit)) firstVerifiedMs = (clock() - requestAt).coerceAtLeast(0)
    }
    @Synchronized fun read(bytes: Int, elapsed: Long) { handedToReader += bytes.coerceAtLeast(0); readWaitMs += elapsed.coerceAtLeast(0) }
    @Synchronized fun error(code: Int) { errorCode = code }
    @Synchronized fun summary(): String = buildString {
        append("Stream diagnostic v1 (local session only)\n")
        append("elapsed_ms=").append((clock() - started).coerceAtLeast(0)).append('\n')
        append("TD_downloaded_delta_bytes=").append(downloadedDelta).append(" (not device network speed)\n")
        append("reader_bytes=").append(handedToReader).append(" (includes cached bytes)\n")
        append("requests=").append(requests).append(" forced_requests=").append(forced).append('\n')
        append("last_offset=").append(requestedOffset).append(" last_limit=").append(requestedLimit).append('\n')
        append("last_request_ack_ms=").append(requestAckMs).append('\n')
        append("first_verified_after_request_ms=").append(firstVerifiedMs ?: "pending").append('\n')
        append("last_verified_ahead_bytes=").append(lastVerified).append('\n')
        append("prefix_query_total_ms=").append(prefixWaitMs).append(" reader_total_ms=").append(readWaitMs).append('\n')
        append("full_download_owner=").append(fullOwner).append('\n')
        errorCode?.let { append("last_TD_error_code=").append(it).append('\n') }
        append("Download deltas can include re-downloads. These metrics do not identify the network bottleneck alone.")
    }
}
