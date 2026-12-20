package com.ghostsensei.drive.player

/**
 * v2.9.5 (Kanha: "ek file bus ghum raha hai aur ek skip karne se start se shuru ho raha hai").
 * Pure, JVM-testable rules behind the player's seek + slow-load fixes. PlayerScreen calls these. Tests: StreamHelpTest.
 */
object SeekRules {
    /**
     * Target of a +/- skip (button, double tap). [durationMs] <= 0 means "length not known yet" (a video sent as a
     * file has no Telegram duration, and the player only learns it from the container): then the target is NOT
     * clamped to 0 — v2.9.4 clamped to the unknown length, so every skip went back to the start.
     */
    fun skipTarget(positionMs: Long, deltaMs: Long, durationMs: Long): Long {
        val t = (positionMs.coerceAtLeast(0L) + deltaMs).coerceAtLeast(0L)
        return if (durationMs > 0) t.coerceAtMost(durationMs) else t
    }

    /** Seek bar: a fraction maps to a time only when the length is known; null = can't map yet (no jump to 0). */
    fun barTarget(fraction: Float, durationMs: Long): Long? =
        if (durationMs <= 0) null else (fraction.coerceIn(0f, 1f) * durationMs).toLong()

    /** Best known length: the player's own (when known) beats Telegram's metadata. */
    fun bestDuration(playerDurationMs: Long, telegramDurationMs: Long): Long = when {
        playerDurationMs > 0 -> playerDurationMs
        telegramDurationMs > 0 -> telegramDurationMs
        else -> 0L
    }

    /**
     * What a seek does. The player (Media3) treats every seek in a container it can't seek in (MKV without an index,
     * fragmented MP4 without sidx, FLV...) as a seek to 0 — so the app refuses it with a message instead.
     * Before the file is prepared the seek is kept (Media3 holds it and applies it once the index is read).
     */
    enum class Action { SEEK, UNSEEKABLE }

    fun action(prepared: Boolean, seekable: Boolean): Action =
        if (prepared && !seekable) Action.UNSEEKABLE else Action.SEEK
}

/**
 * MIME handed to the player. Telegram's "application/octet-stream" (a file named just "file"), an empty or a non-media
 * type says nothing about the container: the player then sniffs the bytes (all extractors) instead of being biased.
 */
object PlayerMime {
    fun forPlayer(mime: String?): String? {
        val m = mime?.trim()?.lowercase().orEmpty()
        if (m.isEmpty()) return null
        return if (m.startsWith("video/") || m.startsWith("audio/")) m else null
    }
}

/** Slow-load help: after [HELP_AFTER_MS] of loading the player shows MB / speed and the "Download karke chalao" choice. */
object LoadHelp {
    const val HELP_AFTER_MS = 20_000L

    fun showHelp(bufferingSinceMs: Long, nowMs: Long, buffering: Boolean, hasError: Boolean): Boolean =
        buffering && !hasError && bufferingSinceMs > 0 && nowMs - bufferingSinceMs >= HELP_AFTER_MS

    /** Bytes per second from two samples of the downloaded total; never negative. */
    fun speed(prevBytes: Long, nowBytes: Long, elapsedMs: Long): Long =
        if (elapsedMs <= 0 || nowBytes <= prevBytes) 0L else (nowBytes - prevBytes) * 1000L / elapsedMs

    /** Smoothed speed (simple exponential average) so the number doesn't jump around. */
    fun smooth(prev: Long, sample: Long): Long = if (prev <= 0) sample else (prev * 2 + sample) / 3

    fun mb(bytes: Long): String {
        val v = bytes.coerceAtLeast(0) / (1024.0 * 1024.0)
        return if (v >= 100) "%.0f MB".format(v) else "%.1f MB".format(v)
    }

    fun speedText(bytesPerSec: Long): String {
        val b = bytesPerSec.coerceAtLeast(0)
        return if (b >= 1024L * 1024L) "%.1f MB/s".format(b / (1024.0 * 1024.0)) else "${b / 1024} KB/s"
    }

    /** v2.9.40: small bottom-right live download-rate chip ("↓ 1.2 MB/s"); empty unless bytes moved in the last sample. */
    fun liveSpeedChip(bytesPerSec: Long, activeNow: Boolean): String =
        if (!activeNow || bytesPerSec <= 0) "" else "\u2193 " + speedText(bytesPerSec)

    /** v2.9.40: small bottom-left buffering-rate chip shown only while the player waits for data. */
    fun bufferingChip(lang: Int, bytesPerSec: Long): String {
        if (bytesPerSec <= 0) return ""
        val t = speedText(bytesPerSec)
        return when (lang) { 0 -> "Buffering \u00b7 $t"; 2 -> "\u092c\u092b\u0930\u093f\u0902\u0917 \u00b7 $t"; else -> "Buffering \u00b7 $t" }
    }

    /** Percent of a full download, 0..100 (unknown size = 0). */
    fun percent(downloaded: Long, total: Long): Int =
        if (total <= 0) 0 else ((downloaded.coerceIn(0, total) * 100) / total).toInt()

    /** True when the net is clearly slower than the video needs (both known): the hint suggests a full download. */
    fun tooSlow(bytesPerSec: Long, fileSize: Long, durationSec: Long): Boolean {
        if (bytesPerSec <= 0 || fileSize <= 0 || durationSec <= 0) return false
        return bytesPerSec < fileSize / durationSec
    }

    /** Minutes:seconds left for a full download at [bytesPerSec], or null when unknown. */
    fun etaSec(downloaded: Long, total: Long, bytesPerSec: Long): Long? =
        if (bytesPerSec <= 0 || total <= 0) null else ((total - downloaded).coerceAtLeast(0)) / bytesPerSec

    fun loadingLine(lang: Int, downloaded: Long, bytesPerSec: Long): String {
        val tail = "${mb(downloaded)} · ${speedText(bytesPerSec)}"
        return when (lang) { 0 -> "Loading slowly… $tail"; 2 -> "धीरे लोड हो रहा है… $tail"; else -> "Dheere load ho raha hai… $tail" }
    }

    fun slowHint(lang: Int): String = when (lang) {
        0 -> "Your internet is slower than this video needs. Download it fully, then it plays smoothly."
        2 -> "इंटरनेट इस वीडियो के लिए धीमा है। पूरा डाउनलोड करके चलाएँ, फिर बिना रुके चलेगा।"
        else -> "Internet is video ke liye slow hai. Poori download karke chalao, phir bina ruke chalegi."
    }

    fun downloadPlayText(lang: Int): String = when (lang) { 0 -> "Download, then play"; 2 -> "डाउनलोड करके चलाएँ"; else -> "Download karke chalao" }

    fun externalText(lang: Int): String = when (lang) { 0 -> "Open in another player"; 2 -> "दूसरे प्लेयर में खोलें"; else -> "External player mein kholo" }

    fun keepWaitingText(lang: Int): String = when (lang) { 0 -> "Keep waiting"; 2 -> "इंतज़ार करें"; else -> "Wait karo" }

    fun cancelText(lang: Int): String = when (lang) { 0 -> "Cancel"; 2 -> "रद्द करें"; else -> "Cancel" }

    fun downloadingLine(lang: Int, downloaded: Long, total: Long, bytesPerSec: Long): String {
        val p = percent(downloaded, total)
        val eta = etaSec(downloaded, total, bytesPerSec)
        val etaTxt = eta?.let { " · ~${it / 60}:${"%02d".format(it % 60)}" } ?: ""
        // v2.9.8: no MB / speed numbers on the player, only the percent (+ time left)
        val tail = "$p%$etaTxt"
        return when (lang) { 0 -> "Downloading… $tail"; 2 -> "डाउनलोड हो रहा है… $tail"; else -> "Download ho raha hai… $tail" }
    }

    fun unseekableText(lang: Int): String = when (lang) {
        0 -> "This video's format doesn't support skipping here. Open it in another player to skip."
        2 -> "इस वीडियो फ़ॉर्मेट में यहाँ आगे-पीछे नहीं होता। स्किप के लिए दूसरे प्लेयर में खोलें।"
        else -> "Is video format mein yahan aage-peeche skip nahi hota. Skip ke liye External player mein kholo."
    }

    fun lengthUnknownText(lang: Int): String = when (lang) {
        0 -> "Still reading the video's length… try again in a moment"
        2 -> "वीडियो की लंबाई पढ़ी जा रही है… थोड़ी देर में फिर कोशिश करें"
        else -> "Video ki length abhi padh raha hai… thodi der mein try karo"
    }
}

/**
 * v2.9.5: the stream-cache cleanup must never pull a file out from under TDLib while it streams.
 * v2.9.4 deleted TDLib's files by length() once the newest ones passed the cap — a streamed file is sparse
 * (bytes at the moov box at the end make it as long as the whole video), so a 1.5 GB video counted as 1.5 GB
 * and was deleted mid-play.
 */
object StreamCachePolicy {
    /** A file touched this recently is treated as in use (a stream, a download TDLib is writing). */
    const val RECENT_MS = 30L * 60 * 1000

    /** TDLib's own OptimizeStorage immunity (seconds): new files are never collected right away. */
    const val TD_IMMUNITY_SEC = 30 * 60

    /** Whether a local cleanup pass may run its TDLib OptimizeStorage now (never while a player streams). */
    fun mayOptimizeTdlib(playersOpen: Int): Boolean = playersOpen <= 0

    /**
     * May the local pass delete this file? Never TDLib's temp (partial downloads), never a recently written file,
     * never a pinned or currently streamed path, never anything while a player is open; otherwise only once the
     * running total of REAL disk use passed the cap.
     */
    fun mayDelete(
        inTempDir: Boolean,
        lastModifiedMs: Long,
        nowMs: Long,
        pinnedOrStreaming: Boolean,
        playersOpen: Int,
        runningTotalBytes: Long,
        capBytes: Long,
    ): Boolean {
        if (playersOpen > 0) return false
        if (inTempDir) return false
        if (pinnedOrStreaming) return false
        if (nowMs - lastModifiedMs < RECENT_MS) return false
        return runningTotalBytes > capBytes
    }

    /** Real bytes on disk: allocated blocks when known (sparse files), else the length. */
    fun diskBytes(length: Long, blocks512: Long?): Long =
        if (blocks512 != null && blocks512 >= 0) minOf(length, blocks512 * 512L) else length
}
