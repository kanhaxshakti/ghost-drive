package com.ghostsensei.drive.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import java.util.TreeSet
import java.util.concurrent.ConcurrentHashMap

/**
 * v2.9.43 (Kanha: "video khula ho toh jitna bhi maine dekha vah already download hona chahie; peeche jaaun toh
 * dobara download nahi; back ke 30 second baad temporary delete - galti se back ho gaya toh 30s ke andar wapas ja sake"):
 * every cached span of the video the PLAYER has open is pinned against LRU eviction - not only the head/tail index
 * ranges - so rewinding to anything already watched never re-downloads, even when the 150 MB cache cap is passed.
 * When the player session ends (PlayerScreen.releaseStreams: player close or video switch) the pins do NOT drop at
 * once: they stay for [GRACE_MS] (30 s), so reopening the same video inside the grace window reuses everything.
 * After the grace the spans are ordinary LRU entries again and the old cleanup rules apply exactly as before.
 *
 * While a video is open its pinned bytes are bounded only by what was actually watched (spans exist only for
 * downloaded ranges); the cache may grow past its cap for the open video during that session, and the cap applies
 * again once the session + grace end.
 */
object SessionCachePins {
    /** How long a closed video's spans stay pinned after the player session ends. */
    const val GRACE_MS = 30_000L
    /** Configured grace (Settings); defaults to [GRACE_MS]. */
    @Volatile var graceMs: Long = GRACE_MS
    /** True = every span of an open video is pinned (Full video). False = only head and tail edges. */
    @Volatile var pinAllWhileOpen: Boolean = true

    /** Registered while a stream is open: cache key (the tg:// URI string) to the file's size. */
    private val open = ConcurrentHashMap<String, Long>()

    /** Cache keys whose session ended, stamped with the release time; pinned until [GRACE_MS] passes. */
    private val releasedAt = ConcurrentHashMap<String, Long>()

    /** Test hook: clock. Production uses the wall clock. */
    @Volatile var clockMs: () -> Long = { System.currentTimeMillis() }

    fun register(cacheKey: String, fileSize: Long) {
        if (fileSize > 0L) {
            open[cacheKey] = fileSize
            releasedAt.remove(cacheKey)   // reopen inside the grace window: the pin simply continues
        }
    }

    /** End of the player session (PlayerScreen.releaseStreams): pins hold for [GRACE_MS], then lapse. */
    fun releaseSession() {
        val now = clockMs()
        for (key in open.keys) releasedAt[key] = now
        open.clear()
    }

    /** Test hook: number of pinned cache keys right now (open sessions only). */
    fun pinnedCount(): Int = open.size

    /** Test hook: forget everything. */
    fun reset() {
        open.clear()
        releasedAt.clear()
        clockMs = { System.currentTimeMillis() }
    }

    /**
     * True when [position, position+length) of [cacheKey] may not be evicted: every span of a currently open video,
     * and every span of one closed within the last [GRACE_MS].
     */
    fun isPinned(cacheKey: String, position: Long, length: Long): Boolean {
        val openSize = open[cacheKey]
        if (openSize != null) {
            if (pinAllWhileOpen) return true
            val edge = com.ghostsensei.drive.core.VideoCacheSetting.PIN_EDGE_BYTES
            return position < edge || position + length > openSize - edge
        }
        val released = releasedAt[cacheKey] ?: return false
        if (clockMs() - released < graceMs) return true
        releasedAt.remove(cacheKey)
        return false
    }

    /** Which victim an over-cap eviction should remove: the least-recently-used unpinned span, or null. */
    fun evictVictim(spans: Iterable<CacheSpan>): CacheSpan? {
        for (s in spans) {
            if (!isPinned(s.key, s.position, s.length)) return s
        }
        return null
    }
}

/**
 * A least-recently-used [CacheEvictor] with the same maxBytes rule as Media3's LeastRecentlyUsedCacheEvictor,
 * except spans pinned by [SessionCachePins] (an open or just-closed video) are skipped when choosing a victim.
 * If every span is pinned, nothing is evicted (bounded by what the open video actually downloaded).
 */
@OptIn(UnstableApi::class)
class SessionPinningEvictor(private val maxBytes: Long) : CacheEvictor {

    private val lruSpans = TreeSet<CacheSpan> { left, right ->
        val byTouch = left.lastTouchTimestamp.compareTo(right.lastTouchTimestamp)
        if (byTouch != 0) byTouch else left.compareTo(right)
    }
    @Volatile private var cache: Cache? = null

    override fun requiresCacheSpanTouches(): Boolean = true

    override fun onCacheInitialized() {
        evictIfNeeded()
    }

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        this.cache = cache
        // Same headroom rule as LeastRecentlyUsedCacheEvictor: keep maxBytes - length free for the new file,
        // and only when the write length is known (C.LENGTH_UNSET reserves nothing, like Media3's own evictor).
        if (length < 0L) return
        val target = (maxBytes - length).coerceAtLeast(0L)
        while (cache.cacheSpace > target) {
            val victim = SessionCachePins.evictVictim(lruSpans) ?: return
            cache.removeSpan(victim)
        }
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        this.cache = cache
        lruSpans.remove(span)
        lruSpans.add(span)
        evictIfNeeded()
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        lruSpans.remove(span)
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        lruSpans.remove(oldSpan)
        lruSpans.add(newSpan)
        evictIfNeeded()
    }

    private fun evictIfNeeded() {
        val c = cache ?: return
        while (c.cacheSpace > maxBytes) {
            val victim = SessionCachePins.evictVictim(lruSpans) ?: return
            c.removeSpan(victim)
        }
    }
}
