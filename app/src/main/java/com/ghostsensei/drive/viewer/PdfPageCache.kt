package com.ghostsensei.drive.viewer

/**
 * Byte-budget LRU cache + sliding-window page pre-fetcher for rendered PDF / Manga pages.
 * Pure Kotlin (no Android classes) so it remains 100% JVM-testable in `V2931Test` and `PdfRenderPriorityTest`.
 *
 * - Pre-fetches **+5 pages ahead (`AHEAD_RADIUS = 5`; v2.9.45: Kanha's exact ask, was 10)** and keeps
 *   **-5 pages behind (`BEHIND_RADIUS = 5`)** in memory/disk cache for seamless manga-style scrolling.
 */
class PdfPageCache<K, V : Any>(private val budgetBytes: Long, private val sizeOf: (V) -> Long) {
    private val map = LinkedHashMap<K, Pair<V, Long>>(16, 0.75f, true)
    private var used = 0L

    @Synchronized fun get(key: K): V? = map[key]?.first

    @Synchronized fun contains(key: K): Boolean = map.containsKey(key)

    @Synchronized fun put(key: K, value: V) {
        val size = sizeOf(value)
        map.remove(key)?.let { used -= it.second }
        if (size > budgetBytes) return
        map[key] = value to size
        used += size
        val it = map.entries.iterator()
        while (used > budgetBytes && it.hasNext()) {
            used -= it.next().value.second
            it.remove()
        }
    }

    /**
     * Retains pages inside the active sliding window (e.g. `[-5, +10]` around the current viewport)
     * when memory pressure exceeds 75% of budget, while keeping LRU order intact.
     */
    @Synchronized fun trimOutsideWindow(keepKey: (K) -> Boolean) {
        if (used <= budgetBytes * 3 / 4) return
        val it = map.entries.iterator()
        while (used > budgetBytes / 2 && it.hasNext()) {
            val entry = it.next()
            if (!keepKey(entry.key)) {
                used -= entry.value.second
                it.remove()
            }
        }
    }

    @Synchronized fun clear() { map.clear(); used = 0L }
    @Synchronized fun count(): Int = map.size
    @Synchronized fun bytes(): Long = used
}

/** Sliding-window PDF / Manga page pre-fetch planner. Pure, JVM-tested in V2931Test & PdfRenderPriorityTest. */
object PdfPrefetch {
    /** Symmetric radius constant (10 pages) preserved for backward compatibility with unit tests. */
    const val RADIUS = 10

    /** Asymmetric manga/PDF sliding-window bounds: exactly +5 pages ahead (Kanha, 2026-11-12) and -5 pages behind. */
    const val MIN_AHEAD_RADIUS = 5
    const val AHEAD_RADIUS = 5
    const val BEHIND_RADIUS = 5

    /** Budget for rendered page bitmaps in memory (120 MB) alongside disk page cache. */
    const val CACHE_BYTES = 120L * 1024 * 1024

    /** Pages within [radius] of [current] (zero-based), nearest first, current first; clamped to [0, count). */
    fun window(current: Int, count: Int, radius: Int = RADIUS): List<Int> {
        if (count <= 0) return emptyList()
        val c = current.coerceIn(0, count - 1)
        val out = ArrayList<Int>(2 * radius + 1)
        out.add(c)
        for (d in 1..radius) {
            if (c + d < count) out.add(c + d)
            if (c - d >= 0) out.add(c - d)
        }
        return out
    }

    /**
     * Asymmetric sliding window for seamless manga/PDF scrolling:
     * Pre-fetches up to [ahead] (+5, v2.9.45) pages ahead and keeps [behind] (-5) pages behind [current].
     */
    fun slidingWindow(
        current: Int,
        count: Int,
        ahead: Int = AHEAD_RADIUS,
        behind: Int = BEHIND_RADIUS,
    ): List<Int> {
        if (count <= 0) return emptyList()
        val c = current.coerceIn(0, count - 1)
        val maxD = maxOf(ahead, behind)
        val out = ArrayList<Int>(ahead + behind + 1)
        out.add(c)
        for (d in 1..maxD) {
            if (d <= ahead && c + d < count) out.add(c + d)
            if (d <= behind && c - d >= 0) out.add(c - d)
        }
        return out
    }

    /** The actual viewport wins over old neighbours, including jumps with two pages visible. */
    fun prioritized(visible: List<Int>, count: Int, radius: Int = RADIUS): List<Int> {
        if (count <= 0) return emptyList()
        val front = visible.filter { it in 0 until count }.distinct().ifEmpty { listOf(0) }
        return (front + window(front.first(), count, radius)).distinct()
    }

    /**
     * Sliding-window prioritized render order used by the live PDF/Manga reader:
     * Renders all visible pages first, then pre-fetches +5 pages ahead ([aheadRadius]) and keeps -5 pages behind ([behindRadius]).
     */
    fun prioritizedSlidingWindow(
        visible: List<Int>,
        count: Int,
        aheadRadius: Int = AHEAD_RADIUS,
        behindRadius: Int = BEHIND_RADIUS,
    ): List<Int> {
        if (count <= 0) return emptyList()
        val front = visible.filter { it in 0 until count }.distinct().ifEmpty { listOf(0) }
        val anchor = front.first()
        return (front + slidingWindow(anchor, count, aheadRadius, behindRadius)).distinct()
    }

    /** Returns true if [pageIndex] lies within `[-behindRadius, +aheadRadius]` of the visible pages. */
    fun inSlidingWindow(
        pageIndex: Int,
        visible: List<Int>,
        aheadRadius: Int = AHEAD_RADIUS,
        behindRadius: Int = BEHIND_RADIUS,
    ): Boolean {
        val minVis = visible.minOrNull() ?: 0
        val maxVis = visible.maxOrNull() ?: minVis
        return pageIndex in (minVis - behindRadius)..(maxVis + aheadRadius)
    }

    /** At 1x zoom pre-fetch 10 ahead; when zoomed in deeply, only immediate neighbours. */
    fun radiusFor(bucket: Int): Int = if (bucket <= 1) RADIUS else 1

    /** Ahead/behind pair `(ahead, behind)` for zoom [bucket]: `(5, 5)` at normal zoom (v2.9.45), `(2, 1)` when zoomed. */
    fun slidingRadiiFor(bucket: Int): Pair<Int, Int> =
        if (bucket <= 1) AHEAD_RADIUS to BEHIND_RADIUS else 2 to 1
}
