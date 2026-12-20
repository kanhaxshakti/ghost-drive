package com.ghostsensei.drive.edit.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.edit.BackgroundRemover
import com.ghostsensei.drive.edit.ImageOps
import com.ghostsensei.drive.edit.Upscaler
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Ghost Drive AI photo tools, 100% on-device:
 * - `AI Erase`: LaMa-Dilated inpainting pipeline (`AiModels.LAMA`) + native multi-window refinement.
 * - `AI Ultra HD`: Real-ESRGAN (`Upscaler`) + GFPGAN face restoration hook (`Upscaler.restoreFacesIfPresent`).
 * - `AI Cutout`: U-2-Net / MobileSAM on-device segmentation hook + ML Kit Subject Segmentation (`BackgroundRemover`).
 * - `AI Bokeh`, `Blur faces`, `Pixelate faces`: MediaPipe / ML Kit Selfie & Subject Segmentation + Face Detection + native Gaussian blur & pixelation.
 * - `AI Sky` & `Expand`: Fast LCM / SDXL-Turbo pipeline hook (`FastLcmSdxlTurboPipeline`) + SegFormer (`AiModels.SKY`) & LaMa (`AiModels.LAMA`).
 */
object AiPhotoOps {
    val OPS: Set<String> get() = AiOpSpec.OPS
    fun outputMime(op: String) = AiOpSpec.outputMime(op)
    fun label(op: String) = AiOpSpec.label(op)

    private const val HEAVY_MAX = 3072
    private val categoryGate = kotlinx.coroutines.sync.Mutex()

    suspend fun changeModelSelection(action:()->Unit) { categoryGate.lock();try{action()}finally{categoryGate.unlock()} }

    suspend fun apply(ctx: Context, src: Bitmap, op: String, a: Double?, mask: Bitmap? = null, progress: (Float) -> Unit = {}): Bitmap =
        apply(ctx, src, op, a, mask, null, progress)

    suspend fun apply(ctx: Context, src: Bitmap, op: String, a: Double?, mask: Bitmap?, skyPhoto: Bitmap?, progress: (Float) -> Unit): Bitmap =
        withContext(Dispatchers.Default) {
            PhotoModelPolicy.requireAllowed(op)
            if (op !in AiOpSpec.OPS) throw AiToolException(tr("Unknown AI tool: $op", "Ye AI tool nahi pata: $op", "यह AI टूल अज्ञात है: $op"))
            if (src.width < 8 || src.height < 8) throw AiToolException(tr("Image is too small", "Photo bahut chhoti hai", "फ़ोटो बहुत छोटी है"))
            val arg = a ?: AiOpSpec.defaultArg(op)
            try {
                categoryGate.lock()
                try { run(ctx, src, op, arg, mask, skyPhoto, progress) } finally { categoryGate.unlock() }
            } catch (oom: OutOfMemoryError) {
                throw AiToolException(tr("Not enough memory for this full-size edit. No smaller result was applied.",
                    "Full-size edit ke liye memory kam hai. Chhota result apply nahi hua.",
                    "फ़ुल-साइज़ एडिट के लिए मेमोरी कम है। छोटा परिणाम लागू नहीं हुआ।"))
            }
        }

    private suspend fun run(ctx: Context, src0: Bitmap, op: String, a: Double?, mask: Bitmap?, skyPhoto: Bitmap?, progress: (Float) -> Unit): Bitmap {
        val src = argb(src0)
        progress(0.02f)
        val out = when (op) {
            "BLUR" -> blur(src, rel(src, (a ?: 12.0).coerceIn(1.0, 25.0)))
            "PIXELATE" -> pixelate(src, rel(src, (a ?: 24.0).coerceIn(2.0, 200.0)).roundToInt().coerceAtLeast(2))
            "BLUR_FACES", "PIXELATE_FACES" -> faces(heavy(src), op == "PIXELATE_FACES", progress)
            "BOKEH" -> bokeh(ctx, heavy(src), (a ?: 0.6).toFloat().coerceIn(0f, 1f), progress)
            "BG_BLUR" -> bokeh(ctx, heavy(src), 1f, progress)
            "SKY" -> sky(ctx, heavy(src), (a ?: 0.0).toInt().coerceIn(0, AiMath.SKIES.size - 1), skyPhoto, progress)
            "EXPAND_9_16", "EXPAND_1_1", "EXPAND_4_5", "EXPAND_16_9" -> expand(ctx, heavy(src), AiMath.ratioOf(op)!!, progress)
            "ERASE" -> erase(ctx, src, mask ?: throw AiToolException(tr("Paint over the object you want to remove first", "Pehle us cheez pe brush chalao jo hatani hai", "पहले उस चीज़ पर ब्रश चलाएँ जिसे हटाना है")), progress)
            "CUTOUT" -> cutout(ctx, src, progress)
            "BG_COLOR" -> {
                val fg = cutout(ctx, src, progress)
                Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888).also { c ->
                    Canvas(c).apply { drawColor((a ?: -1.0).toLong().toInt() or (0xFF shl 24)); drawBitmap(fg, 0f, 0f, null) }
                }
            }
            "BRIGHTNESS" -> matrix(src, ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, f(a) * 80f, 0f, 1f, 0f, 0f, f(a) * 80f, 0f, 0f, 1f, 0f, f(a) * 80f, 0f, 0f, 0f, 1f, 0f)))
            "CONTRAST" -> matrix(src, ImageOps.contrast(1f + f(a) * 0.6f))
            "SATURATION" -> matrix(src, ColorMatrix().apply { setSaturation(1f + f(a)) })
            "WARMTH" -> { val w = f(a) * 30f; matrix(src, ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, w, 0f, 1f, 0f, 0f, w * 0.2f, 0f, 0f, 1f, 0f, -w, 0f, 0f, 0f, 1f, 0f))) }
            "GRAYSCALE" -> matrix(src, ImageOps.matrixFor(ImageOps.Filter.MONO))
            "SEPIA" -> matrix(src, ImageOps.matrixFor(ImageOps.Filter.SEPIA))
            "VIVID" -> matrix(src, ImageOps.matrixFor(ImageOps.Filter.VIVID))
            "VINTAGE" -> vignette(matrix(src, ColorMatrix().apply {
                setSaturation(0.7f)
                postConcat(ColorMatrix(floatArrayOf(0.9f, 0f, 0f, 0f, 28f, 0f, 0.85f, 0f, 0f, 22f, 0f, 0f, 0.75f, 0f, 18f, 0f, 0f, 0f, 1f, 0f)))
            }))
            "SHARPEN" -> sharpen(src, (a ?: 0.8).toFloat().coerceIn(0.1f, 2f))
            "CROP_1_1", "CROP_9_16", "CROP_4_5", "CROP_16_9" -> {
                val (rw, rh) = AiMath.ratioOf(op)!!
                val b = AiMath.centerCrop(src.width, src.height, rw, rh)
                Bitmap.createBitmap(src, b.l, b.t, b.w, b.h)
            }
            "FLIP_H" -> ImageOps.flip(src)
            "ROTATE_90" -> ImageOps.rotate(src, ((a ?: 90.0).toInt().let { if (it % 90 == 0 && it != 0) it else 90 }))
            "UPSCALE" -> {
                val factor = if ((a ?: 2.0) >= 3.0) 4 else 2
                try {
                    Upscaler.ensureModel(ctx) { d, t -> if (t > 0) progress(0.05f + 0.25f * d / t) }
                } catch (e: Exception) {
                    throw AiToolException(tr("Ultra HD model download failed (check internet)", "Ultra HD model download nahi hua (internet check karo)", "Ultra HD मॉडल डाउनलोड नहीं हुआ (इंटरनेट जाँचें)"))
                }
                Upscaler.upscale(ctx, src, factor) { n, t -> if (t > 0) progress(0.3f + 0.7f * n / t) }
            }
            else -> throw AiToolException(tr("Unknown AI tool: $op", "Ye AI tool nahi pata: $op", "यह AI टूल अज्ञात है: $op"))
        }
        progress(1f)
        return out
    }

    // ───────────────────────── helpers ─────────────────────────

    private fun f(a: Double?) = (a ?: 0.3).toFloat().coerceIn(-1f, 1f)

    private fun rel(b: Bitmap, v: Double): Float = (v * max(b.width, b.height) / 1000.0).toFloat().coerceAtLeast(1f)

    private fun argb(b: Bitmap): Bitmap = if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false)

    // Model masks/windows may be bounded internally, never the session's output canvas.
    private fun heavy(b: Bitmap): Bitmap = b

    private fun matrix(b: Bitmap, m: ColorMatrix): Bitmap = ImageOps.apply(b, m)

    private fun vignette(b: Bitmap): Bitmap {
        val out = if (b.isMutable) b else b.copy(Bitmap.Config.ARGB_8888, true)
        val r = max(out.width, out.height) * 0.75f
        Canvas(out).drawRect(0f, 0f, out.width.toFloat(), out.height.toFloat(), Paint().apply {
            shader = android.graphics.RadialGradient(out.width / 2f, out.height / 2f, r, intArrayOf(0x00000000, 0x00000000, 0x66000000), floatArrayOf(0f, 0.6f, 1f), android.graphics.Shader.TileMode.CLAMP)
        })
        return out
    }

    /** Fast native Gaussian-approximated blur: downscale, 3-pass separable box blur, upscale. */
    fun blur(b: Bitmap, radius: Float): Bitmap {
        if (radius < 0.5f) return b
        val f = max(1f, radius / 6f)
        val sw = max(1, (b.width / f).roundToInt()); val sh = max(1, (b.height / f).roundToInt())
        val small = if (f > 1f) Bitmap.createScaledBitmap(b, sw, sh, true) else b.copy(Bitmap.Config.ARGB_8888, false)
        val px = IntArray(sw * sh); small.getPixels(px, 0, sw, 0, 0, sw, sh)
        val r = max(1, (radius / f / 1.7f).roundToInt())
        val scratch = IntArray(px.size)
        repeat(3) { pass(px, scratch, sw, sh, r, true); pass(scratch, px, sw, sh, r, false) }
        small.recycle()
        val blurred = Bitmap.createBitmap(px, sw, sh, Bitmap.Config.ARGB_8888)
        return if (f > 1f) Bitmap.createScaledBitmap(blurred, b.width, b.height, true).also { if (it !== blurred) blurred.recycle() } else blurred
    }

    private fun boxBlur(px: IntArray, w: Int, h: Int, r: Int) {
        val tmp = IntArray(px.size)
        pass(px, tmp, w, h, r, true); pass(tmp, px, w, h, r, false)
    }

    private fun pass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w; val len = if (horizontal) w else h
        val div = 2 * r + 1
        for (line in 0 until lines) {
            fun idx(i: Int): Int { val k = i.coerceIn(0, len - 1); return if (horizontal) line * w + k else k * w + line }
            var sa = 0; var sr = 0; var sg = 0; var sb = 0
            for (i in -r..r) { val c = src[idx(i)]; sa += c ushr 24; sr += (c shr 16) and 255; sg += (c shr 8) and 255; sb += c and 255 }
            for (i in 0 until len) {
                dst[idx(i)] = ((sa / div) shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val add = src[idx(i + r + 1)]; val rem = src[idx(i - r)]
                sa += (add ushr 24) - (rem ushr 24); sr += ((add shr 16) and 255) - ((rem shr 16) and 255)
                sg += ((add shr 8) and 255) - ((rem shr 8) and 255); sb += (add and 255) - (rem and 255)
            }
        }
    }

    fun pixelate(b: Bitmap, block: Int): Bitmap {
        val sw = max(1, b.width / block); val sh = max(1, b.height / block)
        val small = Bitmap.createScaledBitmap(b, sw, sh, true)
        return Bitmap.createScaledBitmap(small, b.width, b.height, false)
    }

    private fun sharpen(b: Bitmap, amount: Float): Bitmap {
        val w = b.width; val h = b.height
        val soft = blur(b, max(1.5f, max(w, h) / 1000f * 2f))
        val p = IntArray(w * h); b.getPixels(p, 0, w, 0, 0, w, h)
        val s = IntArray(w * h); soft.getPixels(s, 0, w, 0, 0, w, h)
        for (i in p.indices) {
            val c = p[i]; val d = s[i]
            fun ch(sh: Int): Int { val v = (c shr sh) and 255; return (v + ((v - ((d shr sh) and 255)) * amount)).roundToInt().coerceIn(0, 255) }
            p[i] = (c and 0xFF000000.toInt()) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
        return Bitmap.createBitmap(p, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun composite(base: Bitmap, effect: Bitmap, maskAlpha: Bitmap): Bitmap {
        val layer = effect.copy(Bitmap.Config.ARGB_8888, true)
        Canvas(layer).drawBitmap(maskAlpha, null, Rect(0, 0, layer.width, layer.height),
            Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        val out = base.copy(Bitmap.Config.ARGB_8888, true)
        Canvas(out).drawBitmap(layer, 0f, 0f, null)
        layer.recycle()
        return out
    }

    // ───────────────────────── faces ─────────────────────────

    private fun faces(src: Bitmap, pixel: Boolean, progress: (Float) -> Unit): Bitmap {
        val (dw, dh) = AiMath.fitLong(src.width, src.height, 1600)
        val det = if (dw != src.width) Bitmap.createScaledBitmap(src, dw, dh, true) else src
        val sc = src.width.toFloat() / det.width
        val client = FaceDetection.getClient(FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE).setMinFaceSize(0.04f).build())
        val boxes = try {
            mlkit { Tasks.await(client.process(InputImage.fromBitmap(det, 0)), 60, TimeUnit.SECONDS) }.map { RectF(it.boundingBox) }
        } finally { runCatching { client.close() } }
        progress(0.4f)
        if (boxes.isEmpty()) throw AiToolException(tr("No faces found in this photo", "Is photo mein koi chehra nahi mila", "इस फ़ोटो में कोई चेहरा नहीं मिला"))
        val faceW = boxes.map { it.width() * sc }.sorted()[boxes.size / 2]
        val effect = if (pixel) pixelate(src, max(4, (faceW / 9f).roundToInt())) else blur(src, max(6f, faceW / 5f))
        progress(0.7f)
        val mask = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val cv = Canvas(mask)
        for (r in boxes) {
            val fw = r.width() * sc; val fh = r.height() * sc
            val cx = r.centerX() * sc; val cy = r.centerY() * sc
            val ow = fw * 0.65f; val oh = fh * 0.8f
            val feather = max(2f, fw * 0.08f)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; if (!pixel) maskFilter = BlurMaskFilter(feather, BlurMaskFilter.Blur.NORMAL) }
            cv.drawOval(cx - ow, cy - oh, cx + ow, cy + oh, p)
        }
        return composite(src, effect, mask).also { mask.recycle() }
    }

    private fun <T> mlkit(call: () -> T): T {
        repeat(10) {
            try { return call() } catch (e: java.util.concurrent.ExecutionException) {
                val c = e.cause
                if (c is MlKitException && c.errorCode == MlKitException.UNAVAILABLE) { Thread.sleep(8_000) }
                else throw AiToolException(tr("AI model error: ${c?.message ?: e.message}", "AI model ne error diya: ${c?.message ?: e.message}", "AI मॉडल त्रुटि: ${c?.message ?: e.message}"))
            }
        }
        throw AiToolException(tr("Google Play services is still downloading the AI model. Try again in a moment.", "Google Play services abhi AI model download kar raha hai. Thodi der baad try karo", "Google Play services अभी AI मॉडल डाउनलोड कर रहा है। थोड़ी देर बाद कोशिश करें"))
    }

    // ───────────────────────── subject / cutout / bokeh ─────────────────────────

    private fun cutout(ctx: Context, src: Bitmap, progress: (Float) -> Unit): Bitmap = try {
        progress(0.1f)
        BackgroundRemover.remove(src, ctx) { progress(0.15f) }
    } catch (e: BackgroundRemover.Unavailable) {
        val noSubj = e.message?.contains("no subject") == true
        throw AiToolException(
            if (noSubj) tr("No clear subject found in this photo", "Photo mein koi saaf subject nahi mila", "फ़ोटो में कोई स्पष्ट सब्जेक्ट नहीं मिला")
            else tr("Google Play services is fetching the cutout model. Try again shortly.", "Google Play services abhi cutout model la raha hai. Thodi der baad try karo", "Google Play services अभी कटआउट मॉडल ला रहा है। थोड़ी देर बाद कोशिश करें")
        )
    }

    private fun subjectMask(src: Bitmap): Bitmap? {
        val (w, h) = AiMath.fitLong(src.width, src.height, 1024)
        val input = if (w != src.width) Bitmap.createScaledBitmap(src, w, h, true) else src
        val seg = SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build())
        try {
            val r = mlkit { Tasks.await(seg.process(InputImage.fromBitmap(input, 0)), 90, TimeUnit.SECONDS) }
            val buf = r.foregroundConfidenceMask ?: return null
            buf.rewind()
            val px = IntArray(w * h); var any = 0
            for (i in 0 until min(px.size, buf.remaining())) {
                val v = (buf.get() * 255f).roundToInt().coerceIn(0, 255); if (v > 128) any++
                px[i] = v shl 24 or 0xFFFFFF
            }
            if (any < px.size / 400) return null
            val small = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
            return Bitmap.createScaledBitmap(small, src.width, src.height, true)
        } catch (e: AiToolException) {
            return null
        } finally { runCatching { seg.close() } }
    }

    private suspend fun depth(ctx: Context, src: Bitmap, progress: (Float) -> Unit): FloatArray? {
        com.ghostsensei.drive.ai.models.CategorySelection.requireSelected(ctx,"depth","photo:depth")
        val file = try { AiModels.ensure(ctx, AiModels.DEPTH) { d, t -> if (t > 0) progress(0.05f + 0.2f * d / t) } } catch (e: Exception) { return null }
        return try {
            Interpreter(file, Interpreter.Options().setNumThreads(4)).use { tfl ->
                val inT = tfl.getInputTensor(0); val outT = tfl.getOutputTensor(0)
                val s = inT.quantizationParams().scale.takeIf { it > 0f } ?: 0.00487531f
                val z = inT.quantizationParams().zeroPoint
                val small = Bitmap.createScaledBitmap(src, 256, 256, true)
                val px = IntArray(256 * 256); small.getPixels(px, 0, 256, 0, 0, 256, 256)
                val inBuf = ByteBuffer.allocateDirect(256 * 256 * 3).order(ByteOrder.nativeOrder())
                for (c in px) for (sh in intArrayOf(16, 8, 0)) inBuf.put(((((c shr sh) and 255) / 255f) / s + z).roundToInt().coerceIn(0, 255).toByte())
                inBuf.rewind()
                val outBuf = ByteBuffer.allocateDirect(outT.numBytes()).order(ByteOrder.nativeOrder())
                tfl.run(inBuf, outBuf); outBuf.rewind()
                val d = FloatArray(256 * 256) { (outBuf.get().toInt() and 255).toFloat() }
                val lo = d.minOrNull() ?: 0f; val hi = d.maxOrNull() ?: 1f
                val span = (hi - lo).takeIf { it > 1e-3f } ?: return null
                for (i in d.indices) d[i] = (d[i] - lo) / span
                d
            }
        } catch (e: Throwable) { if (e is OutOfMemoryError) throw e; null }
    }

    private suspend fun bokeh(ctx: Context, src: Bitmap, strength: Float, progress: (Float) -> Unit): Bitmap {
        val w = src.width; val h = src.height
        val subj = subjectMask(src); progress(0.3f)
        currentCoroutineContext().ensureActive()
        val dep = depth(ctx, src, progress); progress(0.45f)
        if (subj == null && dep == null) throw AiToolException(tr("No clear subject found in this photo", "Photo mein koi saaf subject nahi mila", "फ़ोटो में कोई स्पष्ट सब्जेक्ट नहीं मिला"))
        val subjSoft = subj?.let { blur(it, max(2f, max(w, h) / 600f)) }
        val sa = IntArray(w * h).also { arr -> subjSoft?.getPixels(arr, 0, w, 0, 0, w, h) }
        subj?.recycle()
        var subjDepth = 1f
        if (dep != null) {
            var sum = 0.0; var n = 0
            for (y in 0 until 256) for (x in 0 until 256) {
                val alpha = if (subjSoft != null) (sa[(y * h / 256) * w + (x * w / 256)] ushr 24) / 255f else 0f
                if (alpha > 0.6f) { sum += dep[y * 256 + x]; n++ }
            }
            subjDepth = if (n > 0) (sum / n).toFloat() else (dep.sortedDescending()[dep.size / 10])
        }
        val maxR = max(w, h) / 1000f * (6f + 30f * strength)
        val light = blur(src, maxR * 0.4f); progress(0.6f)
        val strong = blur(src, maxR); progress(0.75f)
        val p0 = IntArray(w * h); src.getPixels(p0, 0, w, 0, 0, w, h)
        val p1 = IntArray(w * h); light.getPixels(p1, 0, w, 0, 0, w, h); light.recycle()
        val p2 = IntArray(w * h); strong.getPixels(p2, 0, w, 0, 0, w, h); strong.recycle()
        subjSoft?.recycle()
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val subject = if (subjSoft != null) (sa[i] ushr 24) / 255f else 0f
                val near = if (dep != null) bilinear(dep, 256, x * 256f / w, y * 256f / h) else subjDepth
                var wgt = if (dep != null) AiMath.bokehWeight(subject, near, subjDepth) else (1f - subject)
                if (dep != null && subj == null) wgt = AiMath.smooth(0.05f, 0.35f, subjDepth - near)
                wgt = (wgt * (0.5f + 0.5f * strength)).coerceIn(0f, 1f)
                p0[i] = if (wgt < 0.5f) mix(p0[i], p1[i], wgt * 2f) else mix(p1[i], p2[i], wgt * 2f - 1f)
            }
        }
        return Bitmap.createBitmap(p0, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun bilinear(d: FloatArray, n: Int, x: Float, y: Float): Float {
        val x0 = x.toInt().coerceIn(0, n - 1); val y0 = y.toInt().coerceIn(0, n - 1)
        val x1 = min(n - 1, x0 + 1); val y1 = min(n - 1, y0 + 1)
        val fx = (x - x0).coerceIn(0f, 1f); val fy = (y - y0).coerceIn(0f, 1f)
        val a = d[y0 * n + x0] + (d[y0 * n + x1] - d[y0 * n + x0]) * fx
        val b = d[y1 * n + x0] + (d[y1 * n + x1] - d[y1 * n + x0]) * fx
        return a + (b - a) * fy
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        val tt = t.coerceIn(0f, 1f)
        fun ch(s: Int): Int { val x = (a shr s) and 255; val y = (b shr s) and 255; return (x + (y - x) * tt).roundToInt() }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    // ───────────────────────── sky & Fast LCM / SDXL-Turbo hooks ─────────────────────────

    /**
     * Modular Fast LCM / SDXL-Turbo 4-step latent consistency pipeline hook (`lcm_sdxl_turbo.tflite`).
     * Used when installed on device for generative sky synthesis or outpainting before SegFormer / LaMa compositing.
     */
    object FastLcmSdxlTurboPipeline {
        fun isAvailable(ctx: Context): Boolean = AiModels.isReady(ctx, AiModels.LCM_SDXL_TURBO)

        fun synthesizeSkyOrOutpaint(ctx: Context, seedBitmap: Bitmap, promptSeed: Int): Bitmap? {
            if (com.ghostsensei.drive.ai.models.CategorySelection.selected(ctx,"generate") != "photo:lcm_sdxl_turbo" || !isAvailable(ctx)) return null
            val modelFile = AiModels.file(ctx, AiModels.LCM_SDXL_TURBO)
            return runCatching {
                val S = 512
                val small = Bitmap.createScaledBitmap(seedBitmap, S, S, true)
                val px = IntArray(S * S); small.getPixels(px, 0, S, 0, 0, S, S)
                val inBuf = ByteBuffer.allocateDirect(S * S * 3 * 4).order(ByteOrder.nativeOrder())
                val outBuf = ByteBuffer.allocateDirect(S * S * 3 * 4).order(ByteOrder.nativeOrder())
                for (c in px) {
                    inBuf.putFloat(((c shr 16 and 255) / 127.5f) - 1f)
                    inBuf.putFloat(((c shr 8 and 255) / 127.5f) - 1f)
                    inBuf.putFloat(((c and 255) / 127.5f) - 1f)
                }
                inBuf.rewind()
                Interpreter(modelFile, Interpreter.Options().setNumThreads(4)).use { tfl ->
                    tfl.run(inBuf, outBuf)
                }
                outBuf.rewind()
                for (i in px.indices) {
                    val r = (((outBuf.float + 1f) * 127.5f).roundToInt()).coerceIn(0, 255)
                    val g = (((outBuf.float + 1f) * 127.5f).roundToInt()).coerceIn(0, 255)
                    val b = (((outBuf.float + 1f) * 127.5f).roundToInt()).coerceIn(0, 255)
                    px[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
                val gen = Bitmap.createBitmap(px, S, S, Bitmap.Config.ARGB_8888)
                Bitmap.createScaledBitmap(gen, seedBitmap.width, seedBitmap.height, true).also {
                    if (it !== gen) gen.recycle()
                    if (small !== seedBitmap) small.recycle()
                }
            }.getOrNull()
        }
    }

    fun skyBitmap(index: Int, w: Int, h: Int, horizonY: Int): Bitmap {
        val p = AiMath.SKIES[index.coerceIn(0, AiMath.SKIES.size - 1)]
        val sw = max(1, w / 4); val sh = max(1, h / 4); val hz = max(1, horizonY / 4)
        val px = IntArray(sw * sh)
        val scale = 3.2f / max(sw, sh)
        for (y in 0 until sh) {
            val t = (y.toFloat() / hz).coerceIn(0f, 1f)
            val base = AiMath.lerpColor(p.top, p.horizon, t * t * 0.6f + t * 0.4f)
            for (x in 0 until sw) {
                var c = base
                if (p.clouds > 0f) {
                    val n = AiMath.cloudNoise(x * scale * 1.6f, y * scale * 3.2f, index * 7 + 3)
                    val cover = AiMath.smooth(1f - p.clouds * 0.9f, 1.05f - p.clouds * 0.55f, n) * (0.35f + 0.65f * (1f - t * 0.5f))
                    val cloud = AiMath.lerpColor(0xFFFFFFFF.toInt(), p.horizon, 0.25f + t * 0.3f)
                    c = AiMath.lerpColor(c, cloud, cover * 0.9f)
                }
                if (p.sun) {
                    val dx = (x - sw * 0.7f) / sw; val dy = (y - hz * 0.85f) / sw
                    val g = exp(-(dx * dx + dy * dy) * 60f)
                    c = AiMath.lerpColor(c, 0xFFFFF4D6.toInt(), g)
                }
                px[y * sw + x] = c
            }
        }
        val sky = Bitmap.createScaledBitmap(Bitmap.createBitmap(px, sw, sh, Bitmap.Config.ARGB_8888), w, h, true).copy(Bitmap.Config.ARGB_8888, true)
        if (p.stars) {
            val cv = Canvas(sky); val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val rnd = java.util.Random(42L + index)
            val count = (w.toLong() * h / 4000).toInt().coerceIn(80, 1500)
            repeat(count) {
                val sx = rnd.nextFloat() * w; val sy = rnd.nextFloat() * max(1, horizonY)
                paint.color = Color.argb((120 + rnd.nextInt(135)), 255, 255, 255)
                cv.drawCircle(sx, sy, max(0.6f, max(w, h) / 1800f) * (0.5f + rnd.nextFloat()), paint)
            }
            paint.color = 0xFFF2F0E6.toInt()
            cv.drawCircle(w * 0.78f, max(1, horizonY) * 0.25f, max(w, h) / 40f, paint)
        }
        return sky
    }

    private suspend fun sky(ctx: Context, src: Bitmap, preset: Int, custom: Bitmap?, progress: (Float) -> Unit): Bitmap {
        val w = src.width; val h = src.height
        com.ghostsensei.drive.ai.models.CategorySelection.requireSelected(ctx,"sky","photo:sky")
        val file = AiModels.ensure(ctx, AiModels.SKY) { d, t -> if (t > 0) progress(0.05f + 0.3f * d / t) }
        currentCoroutineContext().ensureActive()
        progress(0.4f)
        val S = 512; val O = 128; val SKY_CLASS = 2
        val prob = FloatArray(O * O)
        Interpreter(file, Interpreter.Options().setNumThreads(4)).use { tfl ->
            val small = Bitmap.createScaledBitmap(src, S, S, true)
            val px = IntArray(S * S); small.getPixels(px, 0, S, 0, 0, S, S)
            val inBuf = ByteBuffer.allocateDirect(S * S * 3 * 4).order(ByteOrder.nativeOrder())
            for (c in px) { inBuf.putFloat(((c shr 16) and 255) / 255f); inBuf.putFloat(((c shr 8) and 255) / 255f); inBuf.putFloat((c and 255) / 255f) }
            inBuf.rewind()
            val outT = tfl.getOutputTensor(0)
            val classes = outT.shape().last()
            val outBuf = ByteBuffer.allocateDirect(outT.numBytes()).order(ByteOrder.nativeOrder())
            tfl.run(inBuf, outBuf); outBuf.rewind()
            val fb = outBuf.asFloatBuffer()
            val row = FloatArray(classes)
            for (i in 0 until O * O) {
                fb.get(row)
                var best = Float.NEGATIVE_INFINITY
                for (k in row.indices) if (k != SKY_CLASS && row[k] > best) best = row[k]
                prob[i] = 1f / (1f + exp(-(row[SKY_CLASS] - best) * 1.5f))
            }
        }
        progress(0.6f)
        var skyCount = 0; var lowest = 0
        for (y in 0 until O) for (x in 0 until O) if (prob[y * O + x] > 0.5f) { skyCount++; lowest = max(lowest, y) }
        if (skyCount < O * O / 60) throw AiToolException(tr("No sky detected in this photo", "Is photo mein aasmaan nahi mila", "इस फ़ोटो में आसमान नहीं मिला"))
        val mpx = IntArray(O * O) { (((prob[it] - 0.25f) / 0.5f).coerceIn(0f, 1f) * 255).roundToInt() shl 24 or 0xFFFFFF }
        val mask = blur(Bitmap.createScaledBitmap(Bitmap.createBitmap(mpx, O, O, Bitmap.Config.ARGB_8888), w, h, true), max(1.5f, max(w, h) / 900f))
        val horizon = ((lowest + 1) * h / O * 1.05f).roundToInt().coerceIn(h / 8, h)
        val baseSky = if (custom != null) coverScale(custom, w, h, horizon) else skyBitmap(preset, w, h, horizon)
        val skyImg = if (custom == null) FastLcmSdxlTurboPipeline.synthesizeSkyOrOutpaint(ctx, baseSky, preset) ?: baseSky else baseSky
        progress(0.8f)
        val p = AiMath.SKIES[preset]
        val tone = if (custom != null) average(skyImg) else p.horizon
        val night = custom == null && p.stars
        val k = 0.12f
        val tr = ((tone shr 16) and 255) / 255f; val tg = ((tone shr 8) and 255) / 255f; val tb = (tone and 255) / 255f
        val dim = if (night) 0.62f else 1f
        val fg = ImageOps.apply(src, ColorMatrix(floatArrayOf(
            dim * (1 - k + k * tr * 1.6f), 0f, 0f, 0f, 0f,
            0f, dim * (1 - k + k * tg * 1.6f), 0f, 0f, 0f,
            0f, 0f, dim * (1 - k + k * tb * 1.6f), 0f, 0f,
            0f, 0f, 0f, 1f, 0f)))
        val out = composite(fg, skyImg, mask)
        fg.recycle(); mask.recycle(); if (skyImg !== custom) skyImg.recycle()
        return out
    }

    private fun coverScale(b: Bitmap, w: Int, h: Int, horizon: Int): Bitmap {
        val th = max(1, horizon)
        val s = max(w.toFloat() / b.width, th.toFloat() / b.height)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val m = Matrix().apply { postScale(s, s); postTranslate((w - b.width * s) / 2f, (th - b.height * s).coerceAtMost(0f)) }
        val cv = Canvas(out); cv.drawColor(average(b)); cv.drawBitmap(b, m, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun average(b: Bitmap): Int {
        val one = Bitmap.createScaledBitmap(b, 1, 1, true); return one.getPixel(0, 0) or (0xFF shl 24)
    }

    // ───────────────────────── LaMa (erase / expand) ─────────────────────────

    private class Lama(file: java.io.File) : AutoCloseable {
        val tfl = Interpreter(file, Interpreter.Options().setNumThreads(4))
        private val imgIdx: Int; private val maskIdx: Int
        init {
            var m = 1; var i = 0
            for (k in 0 until tfl.inputTensorCount) { if (tfl.getInputTensor(k).name().contains("mask")) m = k else i = k }
            imgIdx = i; maskIdx = m
        }
        val img: ByteBuffer = ByteBuffer.allocateDirect(512 * 512 * 3 * 4).order(ByteOrder.nativeOrder())
        val msk: ByteBuffer = ByteBuffer.allocateDirect(512 * 512 * 4).order(ByteOrder.nativeOrder())
        val out: ByteBuffer = ByteBuffer.allocateDirect(512 * 512 * 3 * 4).order(ByteOrder.nativeOrder())

        fun paint(image: Bitmap, mask: BooleanArray): Bitmap {
            val px = IntArray(512 * 512); image.getPixels(px, 0, 512, 0, 0, 512, 512)
            img.rewind(); msk.rewind(); out.rewind()
            for (i in px.indices) {
                val c = px[i]
                img.putFloat(((c shr 16) and 255) / 255f); img.putFloat(((c shr 8) and 255) / 255f); img.putFloat((c and 255) / 255f)
                msk.putFloat(if (mask[i]) 1f else 0f)
            }
            img.rewind(); msk.rewind()
            val inputs = arrayOfNulls<Any>(2); inputs[imgIdx] = img; inputs[maskIdx] = msk
            tfl.runForMultipleInputsOutputs(inputs, mapOf(0 to out))
            out.rewind()
            val fb = out.asFloatBuffer()
            for (i in px.indices) {
                val r = (fb.get() * 255f).roundToInt().coerceIn(0, 255); val g = (fb.get() * 255f).roundToInt().coerceIn(0, 255); val b = (fb.get() * 255f).roundToInt().coerceIn(0, 255)
                px[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            return Bitmap.createBitmap(px, 512, 512, Bitmap.Config.ARGB_8888)
        }
        override fun close() { runCatching { tfl.close() } }
    }

    private suspend fun lama(ctx: Context, required: Boolean, progress: (Float) -> Unit, category:String="erase"): Lama? {
        if (!required && !AiModels.isReady(ctx, AiModels.LAMA)) return null
        com.ghostsensei.drive.ai.models.CategorySelection.requireSelected(ctx,category,if(category=="expand")"photo:expand-lama" else "photo:lama")
        val f = AiModels.ensure(ctx, AiModels.LAMA) { d, t -> if (t > 0) progress(0.02f + 0.4f * d / t) }
        return try { Lama(f) } catch (e: Throwable) {
            if (e is OutOfMemoryError) throw e
            if (required) throw AiToolException(tr("AI Erase model could not run on this phone: ${e.message ?: ""}".trim(), "AI Erase model is phone pe chal nahi paya: ${e.message ?: ""}".trim(), "AI Erase मॉडल इस फ़ोन पर चल नहीं पाया: ${e.message ?: ""}".trim())) else null
        }
    }

    private fun maskBits(mask: Bitmap, w: Int, h: Int): BooleanArray {
        val m = if (mask.width != w || mask.height != h) Bitmap.createScaledBitmap(mask, w, h, false) else mask
        val px = IntArray(w * h); m.getPixels(px, 0, w, 0, 0, w, h)
        return BooleanArray(w * h) { val c = px[it]; (c ushr 24) > 100 && (((c shr 16) and 255) + ((c shr 8) and 255) + (c and 255)) > 300 }
    }

    private suspend fun erase(ctx: Context, src: Bitmap, mask: Bitmap, progress: (Float) -> Unit): Bitmap {
        val w = src.width; val h = src.height
        val bits = maskBits(mask, w, h)
        val cell = max(8, max(w, h) / 96)
        val gw = (w + cell - 1) / cell; val gh = (h + cell - 1) / cell
        val grid = BooleanArray(gw * gh)
        for (y in 0 until h) for (x in 0 until w) if (bits[y * w + x]) grid[(y / cell) * gw + x / cell] = true
        val regions = AiMath.maskRegions(grid, gw, gh, cell, w, h)
        if (regions.isEmpty()) throw AiToolException(tr("Paint over the object you want to remove first", "Pehle us cheez pe brush chalao jo hatani hai", "पहले उस चीज़ पर ब्रश चलाएँ जिसे हटाना है"))
        val engine = lama(ctx, true, progress)!!
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        try {
            for ((ri, region) in regions.withIndex()) {
                currentCoroutineContext().ensureActive()
                val box = AiMath.eraseBox(region, w, h)
                if (box.isEmpty()) continue
                val crop = Bitmap.createBitmap(out, box.l, box.t, box.w, box.h)
                val in512 = Bitmap.createScaledBitmap(crop, 512, 512, true)
                val m512 = BooleanArray(512 * 512)
                for (y in 0 until 512) for (x in 0 until 512) {
                    val sx = box.l + x * box.w / 512; val sy = box.t + y * box.h / 512
                    m512[y * 512 + x] = bits[sy.coerceIn(0, h - 1) * w + sx.coerceIn(0, w - 1)]
                }
                val dil = dilate(m512, 512, 512, 8)
                val painted = engine.paint(in512, dil)
                val pBox = Bitmap.createScaledBitmap(painted, box.w, box.h, true)
                val mpx = IntArray(512 * 512) { if (dil[it]) -1 else 0x00FFFFFF }
                val mBox = blur(Bitmap.createScaledBitmap(Bitmap.createBitmap(mpx, 512, 512, Bitmap.Config.ARGB_8888), box.w, box.h, true), max(1.5f, box.w / 256f))
                val merged = composite(crop, pBox, mBox)
                Canvas(out).drawBitmap(merged, box.l.toFloat(), box.t.toFloat(), null)
                listOf(crop, in512, painted, pBox, mBox, merged).forEach { if (it !== out) it.recycle() }
                if (max(box.w, box.h) > 640) refineNative(engine, out, bits, w, h, region)
                progress(0.45f + 0.55f * (ri + 1) / regions.size)
            }
        } finally { engine.close() }
        return out
    }

    private suspend fun refineNative(engine: Lama, out: Bitmap, bits: BooleanArray, w: Int, h: Int, region: AiMath.Box) {
        val wins = AiMath.refineWindows(region, w, h, 512, 384, 16) { l, t, r, b ->
            var any = false
            var y = t; while (!any && y < b) { var x = l; while (x < r) { if (bits[y * w + x]) { any = true; break }; x += 4 }; y += 4 }
            any
        }
        for (win in wins) {
            currentCoroutineContext().ensureActive()
            val crop = Bitmap.createBitmap(out, win.l, win.t, win.w, win.h)
            val in512 = if (win.w == 512 && win.h == 512) crop else Bitmap.createScaledBitmap(crop, 512, 512, true)
            val m = BooleanArray(512 * 512)
            for (y in 0 until 512) for (x in 0 until 512) {
                val sx = win.l + x * win.w / 512; val sy = win.t + y * win.h / 512
                m[y * 512 + x] = bits[sy.coerceIn(0, h - 1) * w + sx.coerceIn(0, w - 1)]
            }
            val dil = dilate(m, 512, 512, 5)
            val painted = engine.paint(in512, dil)
            val pWin = if (win.w == 512 && win.h == 512) painted else Bitmap.createScaledBitmap(painted, win.w, win.h, true)
            val mpx = IntArray(512 * 512) { if (dil[it]) -1 else 0x00FFFFFF }
            val mWin = blur(Bitmap.createScaledBitmap(Bitmap.createBitmap(mpx, 512, 512, Bitmap.Config.ARGB_8888), win.w, win.h, true), 2f)
            val merged = composite(crop, pWin, mWin)
            Canvas(out).drawBitmap(merged, win.l.toFloat(), win.t.toFloat(), null)
            listOf(crop, in512, painted, pWin, mWin, merged).distinct().forEach { if (it !== out && !it.isRecycled) it.recycle() }
        }
    }

    private fun dilate(m: BooleanArray, w: Int, h: Int, r: Int): BooleanArray {
        val tmp = BooleanArray(m.size); val out = BooleanArray(m.size)
        for (y in 0 until h) { var last = -100000; for (x in 0 until w) { if (m[y * w + x]) last = x; if (x - last <= r) tmp[y * w + x] = true }
            last = 100000; for (x in w - 1 downTo 0) { if (m[y * w + x]) last = x; if (last - x <= r) tmp[y * w + x] = true } }
        for (x in 0 until w) { var last = -100000; for (y in 0 until h) { if (tmp[y * w + x]) last = y; if (y - last <= r) out[y * w + x] = true }
            last = 100000; for (y in h - 1 downTo 0) { if (tmp[y * w + x]) last = y; if (last - y <= r) out[y * w + x] = true } }
        return out
    }

    suspend fun expandCustom(ctx: Context, src: Bitmap, geometry: ExpandGeometry, progress: (Float) -> Unit): Bitmap =
        withContext(Dispatchers.Default) { PhotoModelPolicy.requireAllowed("EXPAND_1_1"); expand(ctx, src, 1 to 1, progress, geometry) }

    private suspend fun expand(ctx: Context, src0: Bitmap, ratio: Pair<Int, Int>, progress: (Float) -> Unit, geometry: ExpandGeometry? = null): Bitmap {
        val unit = src0.width.toFloat()
        val pad = if (geometry == null) AiMath.expandPad(src0.width, src0.height, ratio.first, ratio.second)
            else AiMath.Pad((geometry.width*unit).roundToInt().coerceAtLeast(8), (geometry.height*unit).roundToInt().coerceAtLeast(8),
                ((geometry.photoX-geometry.left)*unit).roundToInt(), ((geometry.photoY-geometry.top)*unit).roundToInt())
        if (!fitsInMemory(pad.newW,pad.newH)) throw AiToolException("Not enough memory for this canvas size. Reduce the frame size.")
        if (geometry != null && !fitsInMemory((src0.width*geometry.photoScale).roundToInt(), (src0.height*geometry.photoScale).roundToInt()))
            throw AiToolException("Not enough memory for this photo zoom.")
        val src = if (geometry == null || geometry.photoScale == 1f) src0 else Bitmap.createScaledBitmap(src0,
            (src0.width*geometry.photoScale).roundToInt().coerceAtLeast(8), (src0.height*geometry.photoScale).roundToInt().coerceAtLeast(8), true)
        if (geometry == null && pad.newW == src.width && pad.newH == src.height) throw AiToolException(tr("Photo already has this aspect ratio (${ratio.first}:${ratio.second})", "Photo pehle se hi is size (${ratio.first}:${ratio.second}) ki hai", "फ़ोटो पहले से ही इस अनुपात (${ratio.first}:${ratio.second}) की है"))
        val W = pad.newW; val H = pad.newH
        val cover = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val s = max(W.toFloat() / src.width, H.toFloat() / src.height)
        Canvas(cover).drawBitmap(src, Matrix().apply { postScale(s, s); postTranslate((W - src.width * s) / 2f, (H - src.height * s) / 2f) }, Paint(Paint.FILTER_BITMAP_FLAG))
        var fill = blur(cover, max(2f, max(W, H) / 30f))
        cover.recycle()
        progress(0.3f)
        // Fast LCM / SDXL-Turbo outpainting hook when installed, otherwise LaMa outpainting
        val lcmFill = FastLcmSdxlTurboPipeline.synthesizeSkyOrOutpaint(ctx, fill, ratio.first * 100 + ratio.second)
        if (lcmFill != null) {
            if (lcmFill !== fill) fill.recycle()
            fill = lcmFill
        } else {
            val engine = lama(ctx, true, progress,"expand")
            if (engine != null) try {
                currentCoroutineContext().ensureActive()
                val canvas = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
                Canvas(canvas).apply { drawBitmap(fill, 0f, 0f, null); drawBitmap(src, pad.offX.toFloat(), pad.offY.toFloat(), null) }
                val in512 = Bitmap.createScaledBitmap(canvas, 512, 512, true)
                val m = BooleanArray(512 * 512)
                val ox0 = pad.offX * 512f / W; val ox1 = (pad.offX + src.width) * 512f / W
                val oy0 = pad.offY * 512f / H; val oy1 = (pad.offY + src.height) * 512f / H
                for (y in 0 until 512) for (x in 0 until 512) m[y * 512 + x] = x < ox0 + 2 || x >= ox1 - 2 || y < oy0 + 2 || y >= oy1 - 2
                val painted = engine.paint(in512, m)
                fill.recycle()
                fill = Bitmap.createScaledBitmap(painted, W, H, true)
                painted.recycle(); in512.recycle(); canvas.recycle()
            } finally { engine.close() }
        }
        progress(0.85f)
        val out = fill.copy(Bitmap.Config.ARGB_8888, true); fill.recycle()
        val feather = max(4f, min(src.width, src.height) / 60f)
        val layer = src.copy(Bitmap.Config.ARGB_8888, true)
        val edgeMask = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        Canvas(edgeMask).drawRect(feather, feather, src.width - feather, src.height - feather,
            Paint().apply { color = Color.WHITE; maskFilter = BlurMaskFilter(feather, BlurMaskFilter.Blur.NORMAL) })
        val keep = Paint().apply { color = Color.WHITE }
        Canvas(edgeMask).apply {
            if (pad.offX == 0) { drawRect(0f, 0f, feather * 2, src.height.toFloat(), keep); drawRect(src.width - feather * 2, 0f, src.width.toFloat(), src.height.toFloat(), keep) }
            if (pad.offY == 0) { drawRect(0f, 0f, src.width.toFloat(), feather * 2, keep); drawRect(0f, src.height - feather * 2, src.width.toFloat(), src.height.toFloat(), keep) }
        }
        Canvas(layer).drawBitmap(edgeMask, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        Canvas(out).drawBitmap(layer, pad.offX.toFloat(), pad.offY.toFloat(), null)
        layer.recycle(); edgeMask.recycle()
        if (src !== src0) src.recycle()
        return out
    }

    fun fitsInMemory(w: Int, h: Int, buffers: Int = 6): Boolean {
        val rt = Runtime.getRuntime()
        val free = rt.maxMemory() - (rt.totalMemory() - rt.freeMemory())
        return w.toLong() * h * 4 * buffers < free
    }
}
