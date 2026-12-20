package com.ghostsensei.drive.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.security.MessageDigest

/** Local Ghost covers. Never modifies video bytes or the device gallery's thumbnail. */
object ItemCovers {
    const val MAX_INPUT_BYTES = 16L * 1024 * 1024
    private val changes = MutableStateFlow(0L)
    val revision: StateFlow<Long> = changes.asStateFlow()

    internal fun accountKey(accountId: String): String {
        require(accountId.isNotBlank()) { "Missing account" }
        return MessageDigest.getInstance("SHA-256").digest(accountId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun path(context: Context, accountId: String, messageId: Long): File {
        require(messageId > 0) { "Missing video identity" }
        return File(File(context.filesDir, "item_covers_v1/${accountKey(accountId)}"), "$messageId.jpg")
    }

    @Synchronized fun get(context: Context, accountId: String, messageId: Long): File? {
        val file = path(context, accountId, messageId)
        // AtomicFile restores a last-good backup after an interrupted write.
        val atomic = AtomicFile(file)
        if (!file.exists() && !File(file.path + ".bak").exists()) return null
        return runCatching { atomic.openRead().use { }; file.takeIf { it.length() > 0 } }.getOrNull()
    }

    /** Must run off the UI thread. Invalid/oversized input leaves the old cover intact. */
    @Synchronized fun put(context: Context, accountId: String, messageId: Long, sourceFile: File) {
        require(sourceFile.isFile && sourceFile.length() in 1..MAX_INPUT_BYTES) { "Image must be smaller than 16 MB" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0 &&
            bounds.outWidth.toLong() * bounds.outHeight <= 100_000_000L) { "Unsupported image dimensions" }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
        val bitmap = BitmapFactory.decodeFile(sourceFile.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("Cannot read this image")
        try {
            val scale = minOf(1f, 1024f / maxOf(bitmap.width, bitmap.height))
            val small = Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1), true)
            try {
                val target = path(context, accountId, messageId)
                check(target.parentFile!!.isDirectory || target.parentFile!!.mkdirs()) { "Cover storage unavailable" }
                val atomic = AtomicFile(target)
                val stream = atomic.startWrite()
                try {
                    check(small.compress(Bitmap.CompressFormat.JPEG, 88, stream)) { "Cannot save image" }
                    atomic.finishWrite(stream)
                } catch (e: Throwable) { atomic.failWrite(stream); throw e }
                changes.value += 1
            } finally { if (small !== bitmap) small.recycle() }
        } finally { bitmap.recycle() }
    }

    @Synchronized fun clear(context: Context, accountId: String, messageId: Long) {
        AtomicFile(path(context, accountId, messageId)).delete()
        changes.value += 1
    }
}
