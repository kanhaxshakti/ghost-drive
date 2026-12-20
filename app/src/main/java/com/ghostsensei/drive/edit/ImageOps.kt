package com.ghostsensei.drive.edit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.exifinterface.media.ExifInterface
import com.ghostsensei.drive.Graph
import java.io.File
import kotlin.math.max

/** Classic (non-generative) photo edits: all on the phone, instant. */
object ImageOps {
    data class Adjust(val brightness: Float = 0f, val contrast: Float = 1f, val saturation: Float = 1f, val warmth: Float = 0f)

    enum class Filter(val label: String) { NONE("Original"), VIVID("Vivid"), WARM("Warm"), COOL("Cool"), MONO("B&W"), SEPIA("Sepia"), FADE("Fade"), DRAMA("Drama") }

    /** Loads an image file, respecting EXIF rotation, at most [maxSide] px on the long side. */
    fun load(file: File, maxSide: Int = 4096): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, o)
        if (o.outWidth <= 0) return null
        var sample = 1
        while (max(o.outWidth, o.outHeight) / sample > maxSide) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val deg = runCatching {
            when (ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90; ExifInterface.ORIENTATION_ROTATE_180 -> 180; ExifInterface.ORIENTATION_ROTATE_270 -> 270; else -> 0
            }
        }.getOrDefault(0)
        return if (deg != 0) rotate(bmp, deg) else bmp
    }

    fun rotate(b: Bitmap, deg: Int): Bitmap = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg.toFloat()) }, true)
    fun flip(b: Bitmap): Bitmap = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postScale(-1f, 1f) }, true)

    /** [r] in 0..1 of the image. */
    fun crop(b: Bitmap, r: RectF): Bitmap {
        val x = (r.left * b.width).toInt().coerceIn(0, b.width - 1)
        val y = (r.top * b.height).toInt().coerceIn(0, b.height - 1)
        val w = ((r.right - r.left) * b.width).toInt().coerceIn(1, b.width - x)
        val h = ((r.bottom - r.top) * b.height).toInt().coerceIn(1, b.height - y)
        return Bitmap.createBitmap(b, x, y, w, h)
    }

    fun matrixFor(f: Filter): ColorMatrix = when (f) {
        Filter.NONE -> ColorMatrix()
        Filter.VIVID -> ColorMatrix().apply { setSaturation(1.45f); postConcat(contrast(1.1f)) }
        Filter.WARM -> ColorMatrix(floatArrayOf(1.08f, 0f, 0f, 0f, 12f, 0f, 1.02f, 0f, 0f, 4f, 0f, 0f, 0.9f, 0f, -8f, 0f, 0f, 0f, 1f, 0f))
        Filter.COOL -> ColorMatrix(floatArrayOf(0.92f, 0f, 0f, 0f, -6f, 0f, 1.0f, 0f, 0f, 2f, 0f, 0f, 1.1f, 0f, 14f, 0f, 0f, 0f, 1f, 0f))
        Filter.MONO -> ColorMatrix().apply { setSaturation(0f); postConcat(contrast(1.08f)) }
        Filter.SEPIA -> ColorMatrix(floatArrayOf(0.393f, 0.769f, 0.189f, 0f, 0f, 0.349f, 0.686f, 0.168f, 0f, 0f, 0.272f, 0.534f, 0.131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
        Filter.FADE -> ColorMatrix().apply { setSaturation(0.75f); postConcat(ColorMatrix(floatArrayOf(0.85f, 0f, 0f, 0f, 30f, 0f, 0.85f, 0f, 0f, 30f, 0f, 0f, 0.85f, 0f, 34f, 0f, 0f, 0f, 1f, 0f))) }
        Filter.DRAMA -> ColorMatrix().apply { setSaturation(0.85f); postConcat(contrast(1.35f)) }
    }

    fun contrast(c: Float): ColorMatrix { val t = (1f - c) * 128f; return ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f)) }

    fun matrixFor(a: Adjust): ColorMatrix {
        val m = ColorMatrix().apply { setSaturation(a.saturation) }
        m.postConcat(contrast(a.contrast))
        val b = a.brightness * 100f
        val w = a.warmth * 30f
        m.postConcat(ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, b + w, 0f, 1f, 0f, 0f, b, 0f, 0f, 1f, 0f, b - w, 0f, 0f, 0f, 1f, 0f)))
        return m
    }

    fun apply(b: Bitmap, m: ColorMatrix): Bitmap {
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(b, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(m) })
        return out
    }

    /** Auto-enhance: stretch the 0.5 %…99.5 % luminance range to full, small saturation lift. */
    fun autoEnhance(b: Bitmap): Bitmap {
        val small = Bitmap.createScaledBitmap(b, (b.width / 8).coerceAtLeast(1), (b.height / 8).coerceAtLeast(1), true)
        val px = IntArray(small.width * small.height); small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
        val hist = IntArray(256)
        for (c in px) { val l = ((c shr 16 and 255) * 299 + (c shr 8 and 255) * 587 + (c and 255) * 114) / 1000; hist[l]++ }
        val (scale, offset) = EditMath.levels(EditMath.percentile(hist, 0.005f), EditMath.percentile(hist, 0.995f))
        val m = ColorMatrix(floatArrayOf(scale, 0f, 0f, 0f, offset, 0f, scale, 0f, 0f, offset, 0f, 0f, scale, 0f, offset, 0f, 0f, 0f, 1f, 0f))
        m.postConcat(ColorMatrix().apply { setSaturation(1.12f) })
        return apply(b, m)
    }

    fun jpegQualityFor(pref: String? = runCatching { Graph.prefs.plainString("edit_export_quality", "high") }.getOrNull()): Int = when (pref?.lowercase()) {
        "original", "max", "100" -> 100
        "medium", "balanced" -> 86
        "low", "small" -> 76
        else -> 95
    }

    fun save(b: Bitmap, out: File, png: Boolean, quality: Int = jpegQualityFor()) {
        out.outputStream().use { b.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, quality.coerceIn(60, 100), it) }
    }

    fun outName(original: String, suffix: String, ext: String): String {
        val base = original.substringBeforeLast('.').ifBlank { "photo" }
        return "$base ($suffix).$ext"
    }

    fun cacheDir(ctx: Context): File = File(ctx.cacheDir, "edit").apply { mkdirs() }
}
