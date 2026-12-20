package com.ghostsensei.drive.ui.drawer

/**
 * v2.9.22 (Kanha 8:12 AM Nov 5): restoring 40 videos one after another queued 40 "Restored" messages (~4 s each, so
 * they kept coming for ~2 minutes after the files were already back). Now:
 *  - a whole selection leaves the Bin in ONE write / ONE state update (every list shows all of it at once),
 *  - taps that come close together are merged into ONE message ("40 restored"),
 *  - a new message replaces the one on screen instead of waiting behind it (DriveScreen).
 * Pure parts here, JVM-tested in BinBatchV2922Test.
 */
object BinBatch {
    /** Taps inside this window are counted into one message. */
    const val TOAST_MERGE_MS = 700L

    /** The Bin after restoring [keys]: one new map (one state update), whatever the count. */
    fun afterRestore(entries: Map<String, Long>, keys: Collection<String>): Map<String, Long> {
        if (keys.isEmpty()) return entries
        val drop = keys.toHashSet()
        return entries.filterKeys { it !in drop }
    }

    fun restoredText(n: Int): String = if (n <= 1) com.ghostsensei.drive.ai.tr("Restored", "Wapas aa gaya ✓", "वापस आ गया ✓")
    else com.ghostsensei.drive.ai.tr("$n items restored", "$n files wapas aa gayi ✓", "$n फ़ाइलें वापस आ गईं ✓")

    /** Selection toggling for the Bin page (long-press starts it). */
    fun toggle(sel: Set<String>, key: String): Set<String> = if (key in sel) sel - key else sel + key
}
