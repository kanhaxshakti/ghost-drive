package com.ghostsensei.drive.work

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.net.Uri
import java.io.File

/** Makes a small JPEG preview (max 320 px) for photos and videos before upload. */
object Thumbs {
    data class Thumb(val file: File, val width: Int, val height: Int)

    fun make(context: Context, source: File, mime: String, out: File): Thumb? = runCatching {
        val bmp: Bitmap? = when {
            mime.startsWith("image/") -> decodeSampled(source.absolutePath, 320)
            mime.startsWith("video/") -> {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(context, Uri.fromFile(source))
                    r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } finally {
                    runCatching { r.release() }
                }
            }
            else -> null
        }
        bmp ?: return null
        val scale = 320f / maxOf(bmp.width, bmp.height)
        val w = maxOf(1, (bmp.width * minOf(1f, scale)).toInt())
        val h = maxOf(1, (bmp.height * minOf(1f, scale)).toInt())
        val small = ThumbnailUtils.extractThumbnail(bmp, w, h)
        out.parentFile?.mkdirs()
        out.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        Thumb(out, w, h)
    }.getOrNull()

    /** v2.9: a video preview straight from the source (split files are never copied whole). Videos only. */
    fun makeFromUri(context: Context, source: Uri, mime: String, out: File): Thumb? = runCatching {
        if (!mime.startsWith("video/")) return null
        val r = MediaMetadataRetriever()
        val bmp = try {
            r.setDataSource(context, source)
            r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally {
            runCatching { r.release() }
        } ?: return null
        val scale = 320f / maxOf(bmp.width, bmp.height)
        val w = maxOf(1, (bmp.width * minOf(1f, scale)).toInt())
        val h = maxOf(1, (bmp.height * minOf(1f, scale)).toInt())
        val small = ThumbnailUtils.extractThumbnail(bmp, w, h)
        out.parentFile?.mkdirs()
        out.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        Thumb(out, w, h)
    }.getOrNull()

    fun decodeSampled(path: String, maxSide: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
