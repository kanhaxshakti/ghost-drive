package com.ghostsensei.drive.edit

import android.content.Context
import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import org.tensorflow.lite.Interpreter
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * On-device background removal (`AI Cutout`):
 * 1. Modular U-2-Net / MobileSAM TFLite segmentation hook (`models/u2net_mobilesam.tflite`, 320×320 float input → alpha mask) when present on device.
 * 2. ML Kit Subject Segmentation fallback (people, pets, objects; delivered via Google Play services).
 * Must run off the main thread.
 */
object BackgroundRemover {
    class Unavailable(msg: String) : Exception(msg)

    fun u2netMobileSamFile(ctx: Context): File = File(ctx.filesDir, "models/u2net_mobilesam.tflite")

    fun remove(src: Bitmap, ctx: Context? = null, onWaiting: (Int) -> Unit = {}): Bitmap {
        if (ctx != null) {
            val localModel = u2netMobileSamFile(ctx)
            if (com.ghostsensei.drive.ai.models.CategorySelection.selected(ctx,"cutout") == "photo:u2net_mobilesam") {
                check(localModel.exists() && localModel.length()>500_000L){"Selected cutout model is not installed"}
                return removeWithU2NetMobileSam(src, localModel)
            }
        }
        val seg = SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundBitmap().build())
        try {
            val maxSide = 2048
            val scale = minOf(1f, maxSide.toFloat() / maxOf(src.width, src.height))
            val input = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true) else src
            var lastErr: Exception? = null
            repeat(12) { attempt ->
                try {
                    val r = Tasks.await(seg.process(InputImage.fromBitmap(input, 0)), 90, TimeUnit.SECONDS)
                    val fg = r.foregroundBitmap ?: throw Unavailable("no subject found")
                    return if (scale < 1f) Bitmap.createScaledBitmap(fg, src.width, src.height, true) else fg
                } catch (e: java.util.concurrent.ExecutionException) {
                    val c = e.cause
                    if (c is MlKitException && c.errorCode == MlKitException.UNAVAILABLE) {
                        lastErr = c; onWaiting(attempt); Thread.sleep(10_000)
                    } else throw (c as? Exception ?: e)
                }
            }
            throw Unavailable("Background-removal model not ready (Google Play services). ${lastErr?.message ?: ""}")
        } finally {
            runCatching { seg.close() }
        }
    }

    /** U-2-Net / MobileSAM on-device 320x320 salient object segmentation pipeline. */
    fun removeWithU2NetMobileSam(src: Bitmap, modelFile: File): Bitmap {
        val S = 320
        val small = Bitmap.createScaledBitmap(src, S, S, true)
        val px = IntArray(S * S); small.getPixels(px, 0, S, 0, 0, S, S)
        val inBuf = ByteBuffer.allocateDirect(S * S * 3 * 4).order(ByteOrder.nativeOrder())
        val outBuf = ByteBuffer.allocateDirect(S * S * 4).order(ByteOrder.nativeOrder())
        for (c in px) {
            inBuf.putFloat(((c shr 16 and 255) / 255f - 0.485f) / 0.229f)
            inBuf.putFloat(((c shr 8 and 255) / 255f - 0.456f) / 0.224f)
            inBuf.putFloat(((c and 255) / 255f - 0.406f) / 0.225f)
        }
        inBuf.rewind()
        Interpreter(modelFile, Interpreter.Options().setNumThreads(4)).use { tfl ->
            tfl.run(inBuf, outBuf)
        }
        outBuf.rewind()
        val maskPx = IntArray(S * S)
        for (i in maskPx.indices) {
            val a = (outBuf.float.coerceIn(0f, 1f) * 255f).roundToInt()
            maskPx[i] = (a shl 24) or 0xFFFFFF
        }
        val maskSmall = Bitmap.createBitmap(maskPx, S, S, Bitmap.Config.ARGB_8888)
        val maskFull = Bitmap.createScaledBitmap(maskSmall, src.width, src.height, true)
        maskSmall.recycle(); if (small !== src) small.recycle()
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val srcPx = IntArray(src.width * src.height); src.getPixels(srcPx, 0, src.width, 0, 0, src.width, src.height)
        val mFullPx = IntArray(src.width * src.height); maskFull.getPixels(mFullPx, 0, src.width, 0, 0, src.width, src.height)
        maskFull.recycle()
        for (i in srcPx.indices) {
            val a = ((srcPx[i] ushr 24) * (mFullPx[i] ushr 24)) / 255
            srcPx[i] = (a shl 24) or (srcPx[i] and 0x00FFFFFF)
        }
        out.setPixels(srcPx, 0, src.width, 0, 0, src.width, src.height)
        return out
    }
}
