package com.ghostsensei.drive.core

/**
 * v2.9.8 storage rule (Kanha, 3 Nov 2026): Ghost Drive keeps NO files on the phone. Videos, music and documents are
 * streamed and the phone's copy is thrown away when nobody uses it any more. Only small picture previews may stay,
 * inside a small budget. A Download goes to the phone's Gallery / Downloads (the user's own copy) and TDLib's copy is
 * deleted right after. Pure logic, unit-tested in CacheTrimTest.
 */
object CacheTrim {
    /** Pictures the grid shows (full image ≤ 6 MB is used as its own preview) may stay up to this much. */
    const val IMAGE_KEEP_BYTES = 100L * 1024 * 1024
    /** A file touched this recently may still be open by TDLib / the player: left alone by the disk sweep. */
    const val TEMP_GRACE_MS = 10L * 60 * 1000
    /** Leftover non-temp files TDLib no longer knows about go after this long. */
    const val LEFTOVER_TTL_MS = 24L * 60 * 60 * 1000
    /** App scratch files (joined / shared / AI frames / camera / cut clips). */
    const val SCRATCH_TTL_MS = 60L * 60 * 1000
    /** Editor work folders. */
    const val EDIT_TTL_MS = 24L * 60 * 60 * 1000
    /** New default streaming-cache limit (was 300 MB). */
    const val DEFAULT_CAP_MB = 150
    val CAP_CHOICES_MB = listOf(50, 100, 150, 200)

    /** v2.9.8 (Kanha 7:03 PM): the whole app on the phone — APK + data + cache — must stay under this. */
    const val APP_BUDGET_MB = 300
    private const val MB = 1024L * 1024L

    /**
     * The streaming-cache cap actually used: the person's choice, but never more than what is left of the 300 MB
     * budget after the APK, the databases and the app's own files (keeps 10 MB headroom; never below 20 MB).
     */
    fun effectiveCapBytes(userCapMb: Int, apkBytes: Long, fixedBytes: Long, budgetMb: Int = APP_BUDGET_MB): Long {
        val left = budgetMb * MB - apkBytes - fixedBytes - 10 * MB
        return minOf(userCapMb * MB, left).coerceAtLeast(20 * MB)
    }

    /** "App size: 182 MB / 300 MB" numbers. */
    fun appTotal(apkBytes: Long, dataBytes: Long, cacheBytes: Long): Long = apkBytes + dataBytes + cacheBytes

    /** v2.9.8 one-time cap migration: anything above the new top choice (or the old 300 MB default) becomes 150 MB. */
    fun migrateCap(stored: Int?): Int = when {
        stored == null -> DEFAULT_CAP_MB
        stored > CAP_CHOICES_MB.last() -> DEFAULT_CAP_MB
        else -> stored.coerceIn(CAP_CHOICES_MB.first(), CAP_CHOICES_MB.last())
    }

    data class LocalCopy(
        val fileId: Int,
        val isImage: Boolean,
        val bytes: Long,
        val lastUsedMs: Long,
        val downloading: Boolean,
        val pinned: Boolean,
        val keep: Boolean,   // legacy "offline" guard (only until the one-time move to Gallery has run)
    )

    /**
     * Which local copies to delete through TDLib (DeleteFile: the phone copy goes, the file stays in Telegram).
     * Never a file being downloaded/streamed, a pinned (editor) file or a kept one. Everything else goes, except the
     * newest pictures inside [imageKeepBytes] (unless [force], "Clear cache").
     */
    fun toDelete(copies: List<LocalCopy>, force: Boolean, imageKeepBytes: Long = IMAGE_KEEP_BYTES): List<Int> {
        val out = ArrayList<Int>()
        var images = 0L
        for (c in copies.sortedByDescending { it.lastUsedMs }) {
            if (c.bytes <= 0L || c.downloading || c.pinned || c.keep) continue
            if (c.isImage && !force) {
                images += c.bytes
                if (images <= imageKeepBytes) continue
            }
            out += c.fileId
        }
        return out
    }

    /** May the disk sweep delete this file in TDLib's files folder? */
    fun sweepTelegramFile(dirName: String, ageMs: Long, kept: Boolean, pinned: Boolean, busy: Boolean, force: Boolean): Boolean {
        if (busy || kept || pinned) return false
        if (dirName == "thumbnails" || dirName == "profile_photos") return false
        val grace = if (dirName == "temp") TEMP_GRACE_MS else if (force) TEMP_GRACE_MS else LEFTOVER_TTL_MS
        return ageMs >= grace
    }

    /** May the sweep delete this file under the app's cache folder? [top] is the first folder under cacheDir ("" = a file right in it). */
    fun sweepScratch(top: String, name: String, ageMs: Long, transfersBusy: Boolean, force: Boolean): Boolean = when (top) {
        "joined", "share", "ai_frames", "camera", "external-save" -> force || ageMs >= SCRATCH_TTL_MS
        "edit", "vedit", "meta" -> ageMs >= (if (force) TEMP_GRACE_MS else EDIT_TTL_MS)
        "up" -> !transfersBusy && ageMs >= EDIT_TTL_MS
        "" -> name.startsWith("cut_") && (force || ageMs >= SCRATCH_TTL_MS)
        else -> false
    }
}
