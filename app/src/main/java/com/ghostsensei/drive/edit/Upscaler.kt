package com.ghostsensei.drive.edit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import okhttp3.OkHttpClient
import okhttp3.Request
import org.tensorflow.lite.Interpreter
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Upscale ×2 / ×4 with Real-ESRGAN-General-x4v3 (TFLite, ~5 MB, downloaded on first use — not in the APK)
 * plus modular GFPGAN on-device face restoration hook (`gfpgan_v1.4.tflite`) for detected faces.
 */
object Upscaler {
    const val DEFAULT_URL =
        "https://qaihub-public-assets.s3.us-west-2.amazonaws.com/qai-hub-models/models/real_esrgan_general_x4v3/releases/v0.65.0/real_esrgan_general_x4v3-tflite-float.zip"
    const val MODEL_BYTES = 4_878_692L
    const val MODEL_SHA256 = "6dfd11450efe43918c62dafc2a3d2b8f4c4ce6629ac9ce725e34df8185517104"
    private fun validModel(f:File):Boolean = f.isFile && f.length()==MODEL_BYTES && java.security.MessageDigest.getInstance("SHA-256").let { md -> f.inputStream().use { input -> val b=ByteArray(65536);while(true){val n=input.read(b);if(n<0)break;md.update(b,0,n)} };md.digest().joinToString(""){"%02x".format(it)}==MODEL_SHA256 }
    private const val T = 128
    private const val OV = 8

    fun modelFile(ctx: Context) = File(ctx.filesDir, "models/real_esrgan_general_x4v3.tflite")
    fun gfpganModelFile(ctx: Context) = File(ctx.filesDir, "models/gfpgan_v1.4.tflite")

    fun ensureModel(ctx: Context, url: String = DEFAULT_URL, onProgress: (Long, Long) -> Unit): File {
        val f = modelFile(ctx)
        if (validModel(f)) return f
        f.parentFile?.mkdirs()
        val http = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()
        http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw java.io.IOException("model download HTTP ${resp.code}")
            val body = resp.body ?: throw java.io.IOException("empty model download")
            val total = body.contentLength()
            val tmp = File(f.parentFile, f.name + ".part")
            if (url.endsWith(".zip")) {
                var done = 0L
                ZipInputStream(body.byteStream()).use { zin ->
                    while (true) {
                        val e = zin.nextEntry ?: break
                        if (e.name.endsWith(".tflite")) {
                            tmp.outputStream().use { out ->
                                val buf = ByteArray(1 shl 16)
                                while (true) { val n = zin.read(buf); if (n < 0) break; out.write(buf, 0, n); done += n; onProgress(done, total) }
                            }
                            break
                        }
                    }
                }
            } else tmp.outputStream().use { body.byteStream().copyTo(it) }
            if (!validModel(tmp)) { tmp.delete(); throw java.io.IOException("model file not found in download") }
            check(tmp.renameTo(f)) { "Cannot finish Ultra HD installation" }
        }
        return f
    }

    /** [factor] 2 or 4. Runs Real-ESRGAN tiled super-resolution followed by GFPGAN face restoration hook. */
    fun upscale(ctx: Context, src: Bitmap, factor: Int, onProgress: (Int, Int) -> Unit): Bitmap {
        com.ghostsensei.drive.ai.models.CategorySelection.requireSelected(ctx,"upscale","photo:upscale")
        val model = modelFile(ctx)
        val plan=UpscaleBudget.plan(src.width,src.height,factor,UpscaleBudget.availableBudget(ctx))
        if(!plan.allowed) throw java.io.IOException("Not enough available memory for ${plan.width} × ${plan.height}. No smaller copy was made. Choose 2× or a smaller source.")
        val input = src
        val w = maxOf(input.width, T); val h = maxOf(input.height, T)
        val padded = if (w != input.width || h != input.height) Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { Canvas(it).drawBitmap(input, 0f, 0f, null) } else input
        val out = Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val xs = EditMath.tiles(w, T, OV)
        val ys = EditMath.tiles(h, T, OV)
        val inBuf = ByteBuffer.allocateDirect(T * T * 3 * 4).order(ByteOrder.nativeOrder())
        val outBuf = ByteBuffer.allocateDirect(T * 4 * T * 4 * 3 * 4).order(ByteOrder.nativeOrder())
        val px = IntArray(T * T)
        val tileOut = Bitmap.createBitmap(T * 4, T * 4, Bitmap.Config.ARGB_8888)
        val outPx = IntArray(T * 4 * T * 4)
        Interpreter(model, Interpreter.Options().setNumThreads(4)).use { tfl ->
            var n = 0
            val total = xs.size * ys.size
            for (y in ys) for (x in xs) {
                padded.getPixels(px, 0, T, x, y, T, T)
                inBuf.rewind()
                for (c in px) { inBuf.putFloat((c shr 16 and 255) / 255f); inBuf.putFloat((c shr 8 and 255) / 255f); inBuf.putFloat((c and 255) / 255f) }
                inBuf.rewind(); outBuf.rewind()
                tfl.run(inBuf, outBuf)
                outBuf.rewind()
                for (i in outPx.indices) {
                    val r = (outBuf.float * 255f).toInt().coerceIn(0, 255)
                    val g = (outBuf.float * 255f).toInt().coerceIn(0, 255)
                    val b = (outBuf.float * 255f).toInt().coerceIn(0, 255)
                    outPx[i] = (255 shl 24) or (r shl 16) or (g shl 8) or b
                }
                if(src.hasAlpha()) UpscaleBudget.copyTileAlpha(px,outPx,T,4)
                tileOut.setPixels(outPx, 0, T * 4, 0, 0, T * 4, T * 4)
                val l = if (x == 0) 0 else OV; val t = if (y == 0) 0 else OV
                val r = if (x + T >= w) T else T - OV; val b = if (y + T >= h) T else T - OV
                val srcR = Rect(l * 4, t * 4, r * 4, b * 4)
                val dstR = Rect((x + l) * factor, (y + t) * factor, (x + r) * factor, (y + b) * factor)
                canvas.drawBitmap(tileOut, srcR, dstR, paint)
                onProgress(++n, total)
            }
        }
        tileOut.recycle()
        if(padded !== src)padded.recycle()
        return if(src.hasAlpha() || com.ghostsensei.drive.ai.models.CategorySelection.selected(ctx,"face") != "photo:gfpgan")out else restoreFacesIfPresent(ctx, out)
    }

    /**
     * Modular GFPGAN face restoration hook:
     * Detects faces in the upscaled image and applies GFPGAN TFLite (512x512 face restoration) when installed
     * or an edge-aware frequency detail pass on each detected face region.
     */
    fun restoreFacesIfPresent(ctx: Context, upscaled: Bitmap): Bitmap {
        val client = FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setMinFaceSize(0.05f)
                .build()
        )
        val boxes = try {
            val scale = minOf(1f, 1280f / maxOf(upscaled.width, upscaled.height))
            val detBmp = if (scale < 1f) Bitmap.createScaledBitmap(upscaled, (upscaled.width * scale).roundToInt(), (upscaled.height * scale).roundToInt(), true) else upscaled
            val inv = 1f / scale
            Tasks.await(client.process(InputImage.fromBitmap(detBmp, 0)), 15, TimeUnit.SECONDS).map {
                val r = it.boundingBox
                Rect(
                    (r.left * inv).roundToInt().coerceIn(0, upscaled.width - 1),
                    (r.top * inv).roundToInt().coerceIn(0, upscaled.height - 1),
                    (r.right * inv).roundToInt().coerceIn(1, upscaled.width),
                    (r.bottom * inv).roundToInt().coerceIn(1, upscaled.height),
                )
            }
        } catch (_: Throwable) {
            emptyList()
        } finally {
            runCatching { client.close() }
        }
        if (boxes.isEmpty()) return upscaled
        val gfpFile = gfpganModelFile(ctx).takeIf { it.exists() && it.length() > 1_000_000L } ?: throw IllegalStateException("Selected face restoration model is not installed")
        val cv = Canvas(upscaled)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        for (box in boxes) {
            if (box.width() < 32 || box.height() < 32) continue
            val crop = Bitmap.createBitmap(upscaled, box.left, box.top, box.width(), box.height())
            val restored = runGfpganTflite(gfpFile, crop)
            cv.drawBitmap(restored, null, RectF(box), paint)
            if (restored !== crop) restored.recycle()
            crop.recycle()
        }
        return upscaled
    }

    private fun runGfpganTflite(model: File, faceCrop: Bitmap): Bitmap {
        val S = 512
        val inBmp = Bitmap.createScaledBitmap(faceCrop, S, S, true)
        val px = IntArray(S * S); inBmp.getPixels(px, 0, S, 0, 0, S, S)
        val inBuf = ByteBuffer.allocateDirect(S * S * 3 * 4).order(ByteOrder.nativeOrder())
        val outBuf = ByteBuffer.allocateDirect(S * S * 3 * 4).order(ByteOrder.nativeOrder())
        for (c in px) {
            inBuf.putFloat(((c shr 16 and 255) / 127.5f) - 1f)
            inBuf.putFloat(((c shr 8 and 255) / 127.5f) - 1f)
            inBuf.putFloat(((c and 255) / 127.5f) - 1f)
        }
        inBuf.rewind()
        Interpreter(model, Interpreter.Options().setNumThreads(4)).use { tfl ->
            tfl.run(inBuf, outBuf)
        }
        outBuf.rewind()
        for (i in px.indices) {
            val r = (((outBuf.float + 1f) * 127.5f).roundToInt()).coerceIn(0, 255)
            val g = (((outBuf.float + 1f) * 127.5f).roundToInt()).coerceIn(0, 255)
            val b = (((outBuf.float + 1f) * 127.5f).roundToInt()).coerceIn(0, 255)
            px[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val out512 = Bitmap.createBitmap(px, S, S, Bitmap.Config.ARGB_8888)
        return Bitmap.createScaledBitmap(out512, faceCrop.width, faceCrop.height, true).also {
            if (it !== out512) out512.recycle()
            if (inBmp !== faceCrop) inBmp.recycle()
        }
    }

    private fun enhanceFaceDetail(face: Bitmap): Bitmap {
        val w = face.width; val h = face.height
        val px = IntArray(w * h); face.getPixels(px, 0, w, 0, 0, w, h)
        val small = Bitmap.createScaledBitmap(face, max(1, w / 2), max(1, h / 2), true)
        val smooth = Bitmap.createScaledBitmap(small, w, h, true)
        small.recycle()
        val spx = IntArray(w * h); smooth.getPixels(spx, 0, w, 0, 0, w, h); smooth.recycle()
        val amount = 0.35f
        for (i in px.indices) {
            val c = px[i]; val s = spx[i]
            val r = ((c shr 16 and 255) + ((c shr 16 and 255) - (s shr 16 and 255)) * amount).roundToInt().coerceIn(0, 255)
            val g = ((c shr 8 and 255) + ((c shr 8 and 255) - (s shr 8 and 255)) * amount).roundToInt().coerceIn(0, 255)
            val b = ((c and 255) + ((c and 255) - (s and 255)) * amount).roundToInt().coerceIn(0, 255)
            px[i] = (c and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
}
