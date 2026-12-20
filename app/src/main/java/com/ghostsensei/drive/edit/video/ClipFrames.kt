package com.ghostsensei.drive.edit.video

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/** Small frames for the timeline's thumbnail strips (MediaMetadataRetriever on the clip's local file), cached. */
object ClipFrames {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val gate = Semaphore(2)

    /** Source time of tile [k] of [tiles], rounded so nearby requests (while trimming) hit the cache. */
    fun tileTimeMs(startMs: Long, endMs: Long, tiles: Int, k: Int): Long {
        val len = (endMs - startMs).coerceAtLeast(1)
        val t = startMs + len * (2 * k + 1) / (2L * tiles.coerceAtLeast(1))
        val q = when { len > 600_000 -> 10_000L; len > 60_000 -> 2_000L; else -> 500L }
        return (t / q) * q
    }

    fun cached(path: String, ms: Long): Bitmap? = cache.get("$path@$ms")

    suspend fun frames(path: String, times: List<Long>): List<Bitmap?> = gate.withPermit {
        withContext(Dispatchers.IO) {
            if (times.all { cache.get("$path@$it") != null }) return@withContext times.map { cache.get("$path@$it") }
            if (!File(path).exists()) return@withContext times.map { null }
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(path)
                times.map { ms ->
                    cache.get("$path@$ms") ?: runCatching {
                        val us = ms * 1000
                        val b = if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 160)
                        else r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { scale(it) }
                        b?.also { cache.put("$path@$ms", it) }
                    }.getOrNull()
                }
            } catch (e: Exception) {
                times.map { null }
            } finally { runCatching { r.release() } }
        }
    }

    private fun scale(b: Bitmap): Bitmap {
        val m = maxOf(b.width, b.height)
        if (m <= 160) return b
        val f = 160f / m
        return Bitmap.createScaledBitmap(b, (b.width * f).toInt().coerceAtLeast(1), (b.height * f).toInt().coerceAtLeast(1), true).also { if (it !== b) b.recycle() }
    }
}
