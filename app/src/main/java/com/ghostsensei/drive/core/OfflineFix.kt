package com.ghostsensei.drive.core

/**
 * v2.9.6 (Kanha, Nov 2: "maine download bhi nahi kiya aur ye offline me apne aap aa gaya").
 *
 * Up to v2.9.5 a file was shown in Offline when its message id OR its TDLib file id had been marked by Download.
 * TDLib file ids are local numbers: two messages carrying the same Telegram file share one, and when the TDLib
 * database is rebuilt (new api_id/hash wipes it) the numbering starts again, so an old marked number points at a
 * different file — which then appeared in Offline although the user never downloaded it.
 *
 * Message ids only ever entered the set through an explicit Download (checked in every version since v2.0), so they
 * are kept. Everything that was in Offline only through a file-id match is unmarked. Only this phone's flag changes;
 * nothing is sent to Telegram.
 */
object OfflineFix {
    data class Plan(
        /** Message ids that stay offline (the user pressed Download on exactly these). */
        val keepMessages: Set<Long>,
        /** Current file ids of those messages (the keep-guard for the cache cleanup). */
        val keepFiles: Set<Int>,
        /** Messages that v2.9.5 showed in Offline only because of a file-id match: unmarked now. */
        val unmarked: List<Long>,
    )

    /** [items] = (messageId, fileId) of every file in the drive. */
    fun plan(legacyMsgs: Set<String>, legacyFiles: Set<String>, items: List<Pair<Long, Int>>): Plan {
        val keep = legacyMsgs.mapNotNull { it.trim().toLongOrNull() }.filter { it != 0L }.toSet()
        val files = legacyFiles.mapNotNull { it.trim().toIntOrNull() }.toSet()
        val unmarked = ArrayList<Long>()
        val keepFiles = HashSet<Int>()
        for ((msg, fid) in items) {
            if (msg in keep) { if (fid != 0) keepFiles += fid; continue }
            if (fid in files) unmarked += msg      // shown by the old rule, never downloaded
        }
        return Plan(keep, keepFiles, unmarked)
    }

    /** The v2.9.6 rule: a file is offline only when its own message was downloaded. */
    fun isOffline(messageId: Long, offlineIds: Set<Long>): Boolean = messageId != 0L && messageId in offlineIds
}
