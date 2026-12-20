package com.ghostsensei.drive.edit.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Draws a [PhotoEditState] with android.graphics. The same functions draw the live preview (on a ~1600 px copy,
 * through Compose's native canvas) and the final full-resolution file, so what you see is what you save.
 *
 * Pipeline: background (remove / replace) → geometry (turn, mirror, straighten, crop) → pixel stage (highlights /
 * shadows, sharpen, blur, blur/pixelate regions, vignette) → composite (colour matrix = filter + adjust, drawing,
 * text, stickers, frame).
 */
object PhotoRenderer {
    private val filterPaint get() = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    // ───────────── loading ─────────────

    fun scaleToMax(b: Bitmap, maxSide: Int): Bitmap {
        val long = max(b.width, b.height)
        if (long <= maxSide) return b
        val k = maxSide.toFloat() / long
        return Bitmap.createScaledBitmap(b, (b.width * k).roundToInt().coerceAtLeast(1), (b.height * k).roundToInt().coerceAtLeast(1), true)
    }

    /** A phone image (content:// uri) at most [maxSide] long, EXIF orientation applied; null if unreadable. */
    fun loadUri(ctx: Context, uri: Uri, maxSide: Int): Bitmap? = runCatching {
        val cr = ctx.contentResolver
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        if (o.outWidth <= 0) return@runCatching null
        var sample = 1
        while (max(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return@runCatching null
        val deg = runCatching {
            cr.openInputStream(uri)?.use { s ->
                when (ExifInterface(s).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90; ExifInterface.ORIENTATION_ROTATE_180 -> 180; ExifInterface.ORIENTATION_ROTATE_270 -> 270; else -> 0
                }
            } ?: 0
        }.getOrDefault(0)
        val rotated = if (deg != 0) Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg.toFloat()) }, true).also { if (it !== bmp) bmp.recycle() } else bmp
        scaleToMax(rotated, maxSide).also { if (it !== rotated) rotated.recycle() }
    }.getOrNull()

    /** A local image file at most [maxSide] long (decoded with inSampleSize, then scaled), EXIF orientation applied. */
    fun loadFile(file: java.io.File, maxSide: Int): Bitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, o)
        if (o.outWidth <= 0) return@runCatching null
        var sample = 1
        while (max(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return@runCatching null
        val deg = runCatching {
            when (ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90; ExifInterface.ORIENTATION_ROTATE_180 -> 180; ExifInterface.ORIENTATION_ROTATE_270 -> 270; else -> 0
            }
        }.getOrDefault(0)
        val rotated = if (deg != 0) Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg.toFloat()) }, true).also { if (it !== bmp) bmp.recycle() } else bmp
        scaleToMax(rotated, maxSide).also { if (it !== rotated) rotated.recycle() }
    }.getOrNull()

    /** Pixel size of an image file without decoding it (0,0 when unreadable). */
    fun fileSize(file: java.io.File): Pair<Int, Int> {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeFile(file.absolutePath, o) }
        return o.outWidth.coerceAtLeast(0) to o.outHeight.coerceAtLeast(0)
    }

    fun uriSize(ctx: Context, uri: Uri): Pair<Int, Int> {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) } }
        return o.outWidth.coerceAtLeast(0) to o.outHeight.coerceAtLeast(0)
    }

    /** The full-size photo cut out with a (smaller) subject cut-out's alpha: full resolution subject, soft mask edge. */
    fun maskWith(full: Bitmap, cutout: Bitmap): Bitmap {
        val out = full.copy(Bitmap.Config.ARGB_8888, true)
        Canvas(out).drawBitmap(cutout, null, Rect(0, 0, out.width, out.height),
            Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        return out
    }

    /** Luminance histogram of a (small copy of a) bitmap, for auto-enhance. */
    fun histogram(b: Bitmap): IntArray {
        val small = scaleToMax(b, 256)
        val px = IntArray(small.width * small.height); small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
        val hist = IntArray(256)
        for (c in px) hist[((c shr 16 and 255) * 299 + (c shr 8 and 255) * 587 + (c and 255) * 114) / 1000]++
        return hist
    }

    // ───────────── stage 1: background ─────────────

    /** [cutout] = the subject on transparent (any size, stretched to [src]). Returns [src] itself when nothing to do. */
    fun background(src: Bitmap, cutout: Bitmap?, bg: BgMode, picture: Bitmap?): Bitmap {
        if (bg == BgMode.Keep) return src
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val full = Rect(0, 0, src.width, src.height)
        when (bg) {
            is BgMode.Solid -> c.drawColor(bg.color)
            is BgMode.Blur -> {
                val f = (6 + bg.strength * 18).roundToInt().coerceAtLeast(2)
                val tiny = Bitmap.createScaledBitmap(src, (src.width / f).coerceAtLeast(1), (src.height / f).coerceAtLeast(1), true)
                val px = IntArray(tiny.width * tiny.height); tiny.getPixels(px, 0, tiny.width, 0, 0, tiny.width, tiny.height)
                val bl = Kernels.boxBlur(px, tiny.width, tiny.height, 2, passes = 2)
                val tb = Bitmap.createBitmap(bl, tiny.width, tiny.height, Bitmap.Config.ARGB_8888)
                c.drawBitmap(tb, null, full, filterPaint)
                if (tiny !== src) tiny.recycle(); tb.recycle()
            }
            is BgMode.Picture -> if (picture != null) {
                // centre-crop the picture to the photo's shape
                val k = max(src.width.toFloat() / picture.width, src.height.toFloat() / picture.height)
                val sw = src.width / k; val sh = src.height / k
                val sx = (picture.width - sw) / 2; val sy = (picture.height - sh) / 2
                c.drawBitmap(picture, Rect(sx.roundToInt(), sy.roundToInt(), (sx + sw).roundToInt(), (sy + sh).roundToInt()), full, filterPaint)
            } else c.drawColor(Color.BLACK)
            else -> Unit   // Transparent
        }
        c.drawBitmap(cutout ?: src, null, full, filterPaint)
        return out
    }

    // ───────────── stage 2: geometry ─────────────

    fun geometry(src: Bitmap, st: PhotoEditState, applyCrop: Boolean): Bitmap {
        var b = src
        if (st.rotation != 0 || st.flipH || st.flipV) {
            val m = Matrix().apply { postRotate(st.rotation.toFloat()); postScale(if (st.flipH) -1f else 1f, if (st.flipV) -1f else 1f) }
            b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
        }
        if (kotlin.math.abs(st.straighten) > 0.05f) {
            val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            val k = StraightenMath.coverScale(b.width, b.height, st.straighten)
            c.translate(b.width / 2f, b.height / 2f); c.rotate(st.straighten); c.scale(k, k); c.translate(-b.width / 2f, -b.height / 2f)
            c.drawBitmap(b, 0f, 0f, filterPaint)
            if (b !== src) b.recycle()
            b = out
        }
        if (applyCrop && !st.crop.isFull()) {
            val p = CropMath.pixels(st.crop, b.width, b.height)
            val cropped = Bitmap.createBitmap(b, p[0], p[1], p[2], p[3])
            if (b !== src && cropped !== b) b.recycle()
            b = cropped
        }
        return b
    }

    // ───────────── stage 3: pixels ─────────────

    /** Tone curve, sharpen, blur, blur/pixelate regions, vignette. Returns a new mutable bitmap (or [src] when nothing to do). */
    fun pixels(src: Bitmap, st: PhotoEditState, regions: List<RegionLayer> = st.layers.filterIsInstance<RegionLayer>()): Bitmap {
        val a = st.adjust
        val needPx = a.needsToneCurve || a.sharpen > 0.01f || a.blur > 0.01f
        if (!needPx && regions.isEmpty() && a.vignette < 0.01f) return src
        val w = src.width; val h = src.height
        val out: Bitmap
        if (needPx) {
            var px = IntArray(w * h); src.getPixels(px, 0, w, 0, 0, w, h)
            if (a.needsToneCurve) ToneCurve.apply(px, ToneCurve.lut(a.highlights, a.shadows))
            val ref = max(w, h) / 1600f
            if (a.blur > 0.01f) px = Kernels.boxBlur(px, w, h, (a.blur * 18f * ref).roundToInt().coerceAtLeast(1), passes = 2)
            if (a.sharpen > 0.01f) px = Kernels.sharpen(px, w, h, a.sharpen * 1.6f, radius = ref.roundToInt().coerceAtLeast(1))
            out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); out.setPixels(px, 0, w, 0, 0, w, h)
        } else out = src.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out)
        if (regions.isNotEmpty()) drawRegions(c, out, regions)
        if (a.vignette > 0.01f) drawVignette(c, w, h, a.vignette)
        return out
    }

    private fun effectCopy(src: Bitmap, pixelate: Boolean, strength: Float): Bitmap {
        val long = max(src.width, src.height)
        return if (pixelate) {
            val block = (long * (0.012f + strength * 0.045f)).roundToInt().coerceAtLeast(4)
            val tiny = Bitmap.createScaledBitmap(src, (src.width / block).coerceAtLeast(1), (src.height / block).coerceAtLeast(1), false)
            Bitmap.createScaledBitmap(tiny, src.width, src.height, false).also { if (tiny !== src) tiny.recycle() }
        } else {
            val f = (8 + strength * 24).roundToInt()
            val tiny = Bitmap.createScaledBitmap(src, (src.width / f).coerceAtLeast(1), (src.height / f).coerceAtLeast(1), true)
            val px = IntArray(tiny.width * tiny.height); tiny.getPixels(px, 0, tiny.width, 0, 0, tiny.width, tiny.height)
            val bl = Kernels.boxBlur(px, tiny.width, tiny.height, 1, passes = 2)
            val tb = Bitmap.createBitmap(bl, tiny.width, tiny.height, Bitmap.Config.ARGB_8888)
            Bitmap.createScaledBitmap(tb, src.width, src.height, true).also { tiny.recycle(); if (tb !== it) tb.recycle() }
        }
    }

    private fun drawRegions(c: Canvas, img: Bitmap, regions: List<RegionLayer>) {
        val w = img.width.toFloat(); val h = img.height.toFloat(); val m = min(w, h)
        // effect copies made once from the image as it is before any region (so regions don't compound)
        val cache = HashMap<Pair<Boolean, Int>, Bitmap>()
        val base = img.copy(Bitmap.Config.ARGB_8888, false)
        for (r in regions) {
            val key = r.pixelate to (r.strength * 10).roundToInt()
            val fx = cache.getOrPut(key) { effectCopy(base, r.pixelate, r.strength) }
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(fx, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            if (r.rect != null) {
                c.drawRect(r.rect.l * w, r.rect.t * h, r.rect.r * w, r.rect.b * h, p)
            } else if (r.points.size >= 2) {
                p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.strokeWidth = r.width * m
                c.drawPath(path(r.points, w, h), p)
            }
        }
        cache.values.forEach { it.recycle() }
        base.recycle()
    }

    private fun drawVignette(c: Canvas, w: Int, h: Int, strength: Float) {
        val rad = kotlin.math.hypot(w / 2f, h / 2f)
        val a = (strength.coerceIn(0f, 1f) * 0.85f * 255).roundToInt()
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(w / 2f, h / 2f, rad, intArrayOf(0, 0, Color.argb(a / 3, 0, 0, 0), Color.argb(a, 0, 0, 0)),
                floatArrayOf(0f, 0.45f, 0.75f, 1f), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    }

    // ───────────── stage 4: composite ─────────────

    /**
     * Draws the photo (stage-3 bitmap) with its colour matrix, layers and frame onto [c], whose origin is the frame's
     * top-left; the caller scales the canvas for the preview. [extra] = a layer being drawn right now.
     */
    fun drawComposite(
        c: Canvas, photo: Bitmap, st: PhotoEditState, matrix: FloatArray, showLayers: Boolean = true, showFrame: Boolean = true,
        extra: Layer? = null, fonts: FontCache = FontCache,
    ) {
        val w = photo.width; val h = photo.height
        val lay = if (showFrame) FrameMath.layout(st.frame, w, h) else FrameMath.layout(FrameStyle.NONE, w, h)
        if (showFrame && st.frame != FrameStyle.NONE) drawFrame(c, lay, st.frame, st.frameColor, w, h)
        c.save()
        c.translate(lay.left.toFloat(), lay.top.toFloat())
        if (lay.corner > 0f) c.clipPath(Path().apply { addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), lay.corner, lay.corner, Path.Direction.CW) })
        val p = filterPaint
        if (!ColorMath.isIdentity(matrix)) p.colorFilter = ColorMatrixColorFilter(ColorMatrix(matrix))
        c.drawBitmap(photo, 0f, 0f, p)
        if (showLayers) drawLayers(c, w.toFloat(), h.toFloat(), st.layers, extra, fonts)
        c.restore()
        if (showFrame && FrameArt.handles(st.frame)) runCatching { FrameArt.overlay(c, lay, st.frame, w, h) }
    }

    private fun drawFrame(c: Canvas, lay: FrameLayout, style: FrameStyle, color: Int, w: Int, h: Int) {
        if (FrameArt.handles(style)) { runCatching { FrameArt.background(c, lay, style, color, w, h) }; return }
        val bg = if (style == FrameStyle.FILM) Color.rgb(14, 14, 16) else color
        c.drawRect(0f, 0f, lay.outW.toFloat(), lay.outH.toFloat(), Paint().apply { this.color = bg })
        if (style == FrameStyle.FILM) {
            val band = lay.top.toFloat()
            val hole = band * 0.42f; val gap = hole * 0.9f
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.rgb(235, 235, 228) }
            var x = gap / 2
            while (x + hole < lay.outW) {
                val y1 = (band - hole) / 2; val y2 = lay.outH - band + (band - hole) / 2
                c.drawRoundRect(x, y1, x + hole, y1 + hole, hole * 0.2f, hole * 0.2f, p)
                c.drawRoundRect(x, y2, x + hole, y2 + hole, hole * 0.2f, hole * 0.2f, p)
                x += hole + gap
            }
        }
        if (style == FrameStyle.ROUNDED) {
            // soft shadow under the rounded photo
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.argb(60, 0, 0, 0) }
            val o = min(w, h) * 0.006f
            c.drawRoundRect(lay.left + o, lay.top + 2 * o, lay.left + w + o, lay.top + h + 2 * o, lay.corner, lay.corner, p)
        }
    }

    fun path(points: List<Float>, w: Float, h: Float): Path {
        val p = Path()
        if (points.size < 2) return p
        p.moveTo(points[0] * w, points[1] * h)
        if (points.size == 2) { p.lineTo(points[0] * w + 0.1f, points[1] * h); return p }
        var i = 2
        while (i + 1 < points.size) {
            // quadratic smoothing through mid-points
            val px = points[i - 2] * w; val py = points[i - 1] * h
            val x = points[i] * w; val y = points[i + 1] * h
            p.quadTo(px, py, (px + x) / 2, (py + y) / 2)
            i += 2
        }
        p.lineTo(points[points.size - 2] * w, points[points.size - 1] * h)
        return p
    }

    fun drawLayers(c: Canvas, w: Float, h: Float, layers: List<Layer>, extra: Layer? = null, fonts: FontCache = FontCache) {
        val all = if (extra != null) layers + extra else layers
        val strokes = all.filterIsInstance<StrokeLayer>()
        if (strokes.isNotEmpty()) {
            // strokes live on their own layer so the eraser only removes drawing, never the photo
            val save = c.saveLayer(0f, 0f, w, h, null)
            val m = min(w, h)
            for (s in strokes) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = s.width * m
                    if (s.eraser) xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                    else { color = s.color; alpha = (s.opacity.coerceIn(0.05f, 1f) * 255).roundToInt() }
                }
                c.drawPath(path(s.points, w, h), p)
            }
            c.restoreToCount(save)
        }
        // a region being drawn is previewed as a translucent mark (it is applied to pixels when finished)
        (extra as? RegionLayer)?.let { r ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(110, 255, 255, 255) }
            if (r.rect != null) c.drawRect(r.rect.l * w, r.rect.t * h, r.rect.r * w, r.rect.b * h, p)
            else if (r.points.size >= 2) { p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.strokeWidth = r.width * min(w, h); c.drawPath(path(r.points, w, h), p) }
        }
        for (t in all.filterIsInstance<TextLayer>()) drawText(c, w, h, t, fonts)
    }

    class TextMeasure(val boxW: Float, val boxH: Float, val lines: List<String>, val widths: List<Float>, val lineH: Float, val ascent: Float, val paint: Paint)

    fun measure(t: TextLayer, w: Float, h: Float, fonts: FontCache = FontCache): TextMeasure {
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = if (t.sticker) Typeface.DEFAULT else fonts.get(t.font, t.bold, t.italic)
            textSize = (t.t.size * min(w, h)).coerceAtLeast(4f)
            if (!t.sticker && t.bold && typeface?.isBold != true) isFakeBoldText = true
            if (!t.sticker && t.italic && typeface?.isItalic != true) textSkewX = -0.22f
        }
        if (t.shape != null) {
            val side = p.textSize * 1.3f
            return TextMeasure(side, side, listOf(""), listOf(side), side, 0f, p)
        }
        if (t.effect == TextEffect.MEME && !t.sticker) {
            p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); p.isFakeBoldText = false; p.textSkewX = 0f
            p.letterSpacing = -0.02f
        }
        val lines = t.text.ifEmpty { " " }.split('\n')
        val widths = lines.map { p.measureText(it) }
        val fm = p.fontMetrics
        val lineH = (fm.descent - fm.ascent)
        val (bw, bh) = TextBoxMath.box(widths, lineH)
        return TextMeasure(bw, bh, lines, widths, lineH, -fm.ascent, p)
    }

    fun drawText(c: Canvas, w: Float, h: Float, t: TextLayer, fonts: FontCache = FontCache) {
        val m = measure(t, w, h, fonts)
        val p = m.paint
        val faded = t.alpha < 0.999f
        val save = if (faded) c.saveLayerAlpha(null, (t.alpha.coerceIn(0.05f, 1f) * 255).roundToInt()) else c.save()
        c.translate(t.t.cx * w, t.t.cy * h)
        c.rotate(t.t.rotation)
        val shape = t.shape
        if (shape != null) {
            TextArt.drawShape(c, shape, m.boxW / 1.3f * 1.15f, t.color, t.stroke, t.strokeColor)
            c.restoreToCount(save)
            return
        }
        c.translate(-m.boxW / 2, -m.boxH / 2)
        val fx = if (t.sticker) TextEffect.NONE else t.effect
        val boxColor = if (fx == TextEffect.BOX || fx == TextEffect.PILL) t.color2 else Color.argb(150, 0, 0, 0)
        if ((t.background && !t.sticker) || fx == TextEffect.BOX || fx == TextEffect.PILL) {
            val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = boxColor }
            val rr = if (fx == TextEffect.PILL) m.boxH / 2 else m.lineH * 0.25f
            c.drawRoundRect(0f, 0f, m.boxW, m.boxH, rr, rr, bp)
        }
        m.lines.forEachIndexed { i, line ->
            val x = (m.boxW - m.widths[i]) / 2
            val y = TextBoxMath.baseline(i, m.lineH, m.ascent)
            val ts = p.textSize
            when (fx) {
                TextEffect.NEON, TextEffect.GLOW -> {
                    val glowC = if (fx == TextEffect.NEON) t.color else Color.WHITE
                    for (k in listOf(0.5f, 0.28f, 0.12f)) {
                        c.drawText(line, x, y, Paint(p).apply { style = Paint.Style.FILL; color = glowC; alpha = 150
                            maskFilter = android.graphics.BlurMaskFilter(ts * k, android.graphics.BlurMaskFilter.Blur.NORMAL) })
                    }
                    c.drawText(line, x, y, Paint(p).apply { style = Paint.Style.FILL; color = if (fx == TextEffect.NEON) blendWhite(t.color) else t.color })
                    return@forEachIndexed
                }
                TextEffect.MEME, TextEffect.OUTLINE -> {
                    val sw = if (fx == TextEffect.MEME) ts * 0.16f else ts * 0.2f
                    c.drawText(line, x, y, Paint(p).apply { style = Paint.Style.STROKE; strokeWidth = sw; strokeJoin = Paint.Join.ROUND; color = if (fx == TextEffect.MEME) Color.BLACK else t.strokeColor })
                    c.drawText(line, x, y, Paint(p).apply { style = Paint.Style.FILL; color = if (fx == TextEffect.MEME) Color.WHITE else t.color })
                    return@forEachIndexed
                }
                TextEffect.HARD_SHADOW -> c.drawText(line, x + ts * 0.07f, y + ts * 0.07f, Paint(p).apply { style = Paint.Style.FILL; color = t.strokeColor })
                TextEffect.LONG_SHADOW -> {
                    val sp = Paint(p).apply { style = Paint.Style.FILL; color = Color.argb(110, Color.red(t.strokeColor), Color.green(t.strokeColor), Color.blue(t.strokeColor)) }
                    val n = 10
                    for (k in n downTo 1) c.drawText(line, x + ts * 0.012f * k, y + ts * 0.012f * k, sp)
                }
                else -> Unit
            }
            if (t.stroke && !t.sticker) {
                val sp = Paint(p).apply { style = Paint.Style.STROKE; strokeWidth = p.textSize * 0.12f; strokeJoin = Paint.Join.ROUND; color = t.strokeColor; clearShadowLayer() }
                c.drawText(line, x, y, sp)
            }
            val fp = Paint(p).apply {
                style = Paint.Style.FILL; color = if (t.sticker) Color.BLACK else t.color
                if (fx == TextEffect.GRADIENT) shader = android.graphics.LinearGradient(x, y - m.ascent, x + m.widths[i], y, t.color, t.color2, android.graphics.Shader.TileMode.CLAMP)
                if (t.shadow && fx != TextEffect.HARD_SHADOW && fx != TextEffect.LONG_SHADOW) setShadowLayer(p.textSize * 0.08f, 0f, p.textSize * 0.04f, Color.argb(150, 0, 0, 0))
            }
            c.drawText(line, x, y, fp)
        }
        c.restoreToCount(save)
    }

    private fun blendWhite(c: Int): Int = Color.rgb((Color.red(c) + 255 * 2) / 3, (Color.green(c) + 255 * 2) / 3, (Color.blue(c) + 255 * 2) / 3)

    // ───────────── full pipeline ─────────────

    /** Whole edit on [src]; [cutout]/[picture] as for [background]. Intermediate bitmaps are recycled as it goes. */
    fun renderFinal(src: Bitmap, cutout: Bitmap?, picture: Bitmap?, st: PhotoEditState, enhance: FloatArray?, onPhase: (Int) -> Unit = {}): Bitmap {
        onPhase(0)
        val bgd = background(src, cutout, st.bg, picture)
        onPhase(1)
        val geo = geometry(bgd, st, applyCrop = true)
        if (bgd !== src && bgd !== geo) bgd.recycle()
        onPhase(2)
        val px = pixels(geo, st)
        if (px !== geo && geo !== src) geo.recycle()
        onPhase(3)
        val lay = FrameMath.layout(st.frame, px.width, px.height)
        val out = Bitmap.createBitmap(lay.outW, lay.outH, Bitmap.Config.ARGB_8888)
        drawComposite(Canvas(out), px, st, st.colorMatrix(enhance))
        if (px !== src) px.recycle()
        return out
    }
}

/** Typefaces are created once per (font, bold, italic). */
object FontCache {
    private val map = HashMap<Triple<FontKind, Boolean, Boolean>, Typeface>()
    @Synchronized fun get(f: FontKind, bold: Boolean, italic: Boolean): Typeface = map.getOrPut(Triple(f, bold, italic)) {
        val style = when { bold && italic -> Typeface.BOLD_ITALIC; bold -> Typeface.BOLD; italic -> Typeface.ITALIC; else -> Typeface.NORMAL }
        runCatching { Typeface.create(Typeface.create(f.family, Typeface.NORMAL), style) }.getOrDefault(Typeface.DEFAULT)
    }
}
