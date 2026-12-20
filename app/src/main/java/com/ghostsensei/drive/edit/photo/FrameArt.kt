package com.ghostsensei.drive.edit.photo

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** v2.7 frames, drawn in code. [background] draws under the photo, [overlay] on top of it. */
object FrameArt {
    private fun aa() = Paint(Paint.ANTI_ALIAS_FLAG)

    fun handles(style: FrameStyle) = style.ordinal >= FrameStyle.DOUBLE.ordinal

    fun background(c: Canvas, lay: FrameLayout, style: FrameStyle, color: Int, w: Int, h: Int) {
        val W = lay.outW.toFloat(); val H = lay.outH.toFloat()
        val L = lay.left.toFloat(); val T = lay.top.toFloat()
        val m = min(w, h).toFloat()
        when (style) {
            FrameStyle.DOUBLE -> {
                c.drawRect(0f, 0f, W, H, aa().apply { this.color = color })
                val line = contrastOf(color)
                val p = aa().apply { this.color = line; this.style = Paint.Style.STROKE; strokeWidth = m * 0.006f }
                val a = L * 0.3f; val b = L * 0.62f
                c.drawRect(a, a, W - a, H - a, p)
                c.drawRect(b, b, W - b, H - b, p)
            }
            FrameStyle.GRADIENT -> {
                c.drawRect(0f, 0f, W, H, aa().apply { shader = LinearGradient(0f, 0f, W, H, intArrayOf(0xFFFF5F6D.toInt(), 0xFFFFC371.toInt(), 0xFF8B7CFF.toInt()), null, Shader.TileMode.CLAMP) })
            }
            FrameStyle.NEON -> {
                c.drawRect(0f, 0f, W, H, aa().apply { this.color = Color.rgb(8, 8, 14) })
                val glow = aa().apply { this.color = color; this.style = Paint.Style.STROKE; strokeWidth = m * 0.02f; maskFilter = BlurMaskFilter(m * 0.03f, BlurMaskFilter.Blur.NORMAL) }
                val core = aa().apply { this.color = Color.WHITE; this.style = Paint.Style.STROKE; strokeWidth = m * 0.006f }
                val r = RectF(L - m * 0.02f, T - m * 0.02f, L + w + m * 0.02f, T + h + m * 0.02f)
                c.drawRoundRect(r, lay.corner + m * 0.02f, lay.corner + m * 0.02f, glow)
                c.drawRoundRect(r, lay.corner + m * 0.02f, lay.corner + m * 0.02f, core)
            }
            FrameStyle.TORN -> {
                c.drawRect(0f, 0f, W, H, aa().apply { this.color = Color.rgb(30, 30, 34) })
                val paper = Path()
                val step = max(4f, m * 0.025f); val amp = L * 0.35f
                var i = 0
                fun j(k: Int) = ((k * 7919) % 13) / 13f * amp
                var x = 0f
                paper.moveTo(L * 0.5f, L * 0.5f)
                while (x < W - L) { paper.lineTo(L * 0.5f + x, L * 0.5f + j(i++)); x += step }
                var y = 0f
                while (y < H - L) { paper.lineTo(W - L * 0.5f - j(i++), L * 0.5f + y); y += step }
                x = 0f
                while (x < W - L) { paper.lineTo(W - L * 0.5f - x, H - L * 0.5f - j(i++)); x += step }
                y = 0f
                while (y < H - L) { paper.lineTo(L * 0.5f + j(i++), H - L * 0.5f - y); y += step }
                paper.close()
                c.drawPath(paper, aa().apply { this.color = color })
            }
            FrameStyle.FILMSTRIP -> {
                c.drawRect(0f, 0f, W, H, aa().apply { this.color = Color.rgb(14, 14, 16) })
                val band = L; val hole = band * 0.42f; val gap = hole * 0.9f
                val p = aa().apply { this.color = Color.rgb(235, 235, 228) }
                var y = gap / 2
                while (y + hole < H) {
                    val x1 = (band - hole) / 2; val x2 = W - band + (band - hole) / 2
                    c.drawRoundRect(x1, y, x1 + hole, y + hole, hole * 0.2f, hole * 0.2f, p)
                    c.drawRoundRect(x2, y, x2 + hole, y + hole, hole * 0.2f, hole * 0.2f, p)
                    y += hole + gap
                }
            }
            FrameStyle.CARD -> {
                c.drawRect(0f, 0f, W, H, aa().apply { this.color = color })
                val o = m * 0.012f
                c.drawRoundRect(L + o * 0.3f, T + o, L + w + o * 0.3f, T + h + o * 1.6f, lay.corner, lay.corner,
                    aa().apply { this.color = Color.argb(90, 0, 0, 0); maskFilter = BlurMaskFilter(m * 0.025f, BlurMaskFilter.Blur.NORMAL) })
            }
            FrameStyle.INSTANT -> {
                c.drawRect(0f, 0f, W, H, aa().apply { this.color = color })
                // a little tape strip on top
                val tw = W * 0.28f; val th = T * 0.9f
                c.save(); c.rotate(-4f, W / 2, T * 0.4f)
                c.drawRect(W / 2 - tw / 2, -th * 0.2f, W / 2 + tw / 2, th * 0.8f, aa().apply { this.color = Color.argb(140, 240, 230, 190) })
                c.restore()
            }
            FrameStyle.STAMP -> {
                c.drawRect(0f, 0f, W, H, aa().apply { this.color = Color.rgb(40, 40, 46) })
                val inset = L * 0.15f
                val r = L * 0.22f
                val body = aa().apply { this.color = color }
                c.drawRect(inset, inset, W - inset, H - inset, body)
                val hole = aa().apply { this.color = Color.rgb(40, 40, 46) }
                var x = inset
                while (x <= W - inset) { c.drawCircle(x, inset, r, hole); c.drawCircle(x, H - inset, r, hole); x += r * 3f }
                var y = inset
                while (y <= H - inset) { c.drawCircle(inset, y, r, hole); c.drawCircle(W - inset, y, r, hole); y += r * 3f }
            }
            FrameStyle.CORNERS -> {
                c.drawRect(0f, 0f, W, H, aa().apply { this.color = color })
                val p = aa().apply { this.color = contrastOf(color); this.style = Paint.Style.STROKE; strokeWidth = m * 0.012f; strokeCap = Paint.Cap.SQUARE }
                val a = L * 0.45f; val len = m * 0.12f
                for ((cx, cy, sx, sy) in listOf(floatArrayOf(a, a, 1f, 1f), floatArrayOf(W - a, a, -1f, 1f), floatArrayOf(a, H - a, 1f, -1f), floatArrayOf(W - a, H - a, -1f, -1f)).map { listOf(it[0], it[1], it[2], it[3]) }) {
                    c.drawLine(cx, cy, cx + sx * len, cy, p); c.drawLine(cx, cy, cx, cy + sy * len, p)
                }
            }
            FrameStyle.GOLD -> {
                c.drawRect(0f, 0f, W, H, aa().apply { shader = LinearGradient(0f, 0f, W, H, intArrayOf(0xFF8A6A1F.toInt(), 0xFFF6E27A.toInt(), 0xFFB8892B.toInt(), 0xFFFFF1A8.toInt(), 0xFF7A5A16.toInt()), null, Shader.TileMode.CLAMP) })
                val p = aa().apply { this.color = Color.argb(150, 70, 50, 10); this.style = Paint.Style.STROKE; strokeWidth = m * 0.005f }
                c.drawRect(L * 0.25f, L * 0.25f, W - L * 0.25f, H - L * 0.25f, p)
                c.drawRect(L * 0.8f, L * 0.8f, W - L * 0.8f, H - L * 0.8f, p)
            }
            FrameStyle.BRUSH -> {
                c.drawRect(0f, 0f, W, H, aa().apply { this.color = Color.WHITE })
                val p = aa().apply { this.color = color; this.style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = L * 1.2f; alpha = 210 }
                val path = Path().apply {
                    moveTo(L * 0.6f, L * 0.6f); quadTo(W / 2, L * 0.2f, W - L * 0.6f, L * 0.7f)
                    quadTo(W - L * 0.2f, H / 2, W - L * 0.7f, H - L * 0.6f); quadTo(W / 2, H - L * 0.2f, L * 0.7f, H - L * 0.7f)
                    quadTo(L * 0.2f, H / 2, L * 0.6f, L * 0.6f)
                }
                c.drawPath(path, p)
            }
            FrameStyle.VIGNETTE -> Unit   // overlay only
            else -> Unit
        }
    }

    /** Drawn after the photo (in canvas coordinates of the whole framed output). */
    fun overlay(c: Canvas, lay: FrameLayout, style: FrameStyle, w: Int, h: Int) {
        when (style) {
            FrameStyle.VIGNETTE -> {
                val cx = lay.left + w / 2f; val cy = lay.top + h / 2f
                val r = max(w, h) * 0.75f
                c.drawRect(lay.left.toFloat(), lay.top.toFloat(), lay.left + w.toFloat(), lay.top + h.toFloat(), aa().apply {
                    shader = RadialGradient(cx, cy, r, intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(215, 0, 0, 0)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
                })
            }
            else -> Unit
        }
    }

    /** Black or white, whichever reads on [c]. */
    fun contrastOf(c: Int): Int {
        val l = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
        return if (l > 150) Color.rgb(30, 30, 30) else Color.WHITE
    }
}

/** Vector shape stickers and v2.7 text effects. */
object TextArt {
    private fun aa() = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Draws [shape] filling a box of size×size centred on 0,0 (the caller has translated/rotated). */
    fun drawShape(c: Canvas, shape: ShapeKind, size: Float, color: Int, stroke: Boolean, strokeColor: Int) {
        val s = size / 2f
        val fill = aa().apply { this.color = color; style = Paint.Style.FILL }
        val line = aa().apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = size * 0.09f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val edge = aa().apply { this.color = strokeColor; style = Paint.Style.STROKE; strokeWidth = size * 0.04f; strokeJoin = Paint.Join.ROUND }
        fun both(p: Path) { c.drawPath(p, fill); if (stroke) c.drawPath(p, edge) }
        when (shape) {
            ShapeKind.ARROW -> {
                val p = Path().apply { moveTo(-s, -s * 0.18f); lineTo(s * 0.3f, -s * 0.18f); lineTo(s * 0.3f, -s * 0.5f); lineTo(s, 0f); lineTo(s * 0.3f, s * 0.5f); lineTo(s * 0.3f, s * 0.18f); lineTo(-s, s * 0.18f); close() }
                both(p)
            }
            ShapeKind.ARROW_CURVE -> {
                val p = Path().apply { moveTo(-s * 0.8f, s * 0.6f); quadTo(-s * 0.7f, -s * 0.6f, s * 0.5f, -s * 0.3f) }
                c.drawPath(p, line)
                val head = Path().apply { moveTo(s * 0.9f, -s * 0.2f); lineTo(s * 0.35f, -s * 0.65f); lineTo(s * 0.3f, s * 0.1f); close() }
                c.drawPath(head, fill)
            }
            ShapeKind.CIRCLE -> { c.drawCircle(0f, 0f, s * 0.9f, fill); if (stroke) c.drawCircle(0f, 0f, s * 0.9f, edge) }
            ShapeKind.RING -> c.drawCircle(0f, 0f, s * 0.85f, line)
            ShapeKind.RECT -> c.drawRoundRect(-s * 0.95f, -s * 0.65f, s * 0.95f, s * 0.65f, s * 0.08f, s * 0.08f, line)
            ShapeKind.LINE -> c.drawLine(-s, 0f, s, 0f, line)
            ShapeKind.STAR, ShapeKind.BURST -> {
                val n = if (shape == ShapeKind.STAR) 5 else 12
                val inner = if (shape == ShapeKind.STAR) 0.42f else 0.7f
                val p = Path()
                for (i in 0 until n * 2) {
                    val r = if (i % 2 == 0) s else s * inner
                    val a = Math.PI * i / n - Math.PI / 2
                    val x = (cos(a) * r).toFloat(); val y = (sin(a) * r).toFloat()
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close(); both(p)
            }
            ShapeKind.HEART -> {
                val p = Path().apply {
                    moveTo(0f, s * 0.85f)
                    cubicTo(-s * 1.2f, 0f, -s * 0.7f, -s * 1.05f, 0f, -s * 0.4f)
                    cubicTo(s * 0.7f, -s * 1.05f, s * 1.2f, 0f, 0f, s * 0.85f)
                    close()
                }
                both(p)
            }
            ShapeKind.SPEECH, ShapeKind.THOUGHT, ShapeKind.LABEL -> {
                val bubble = aa().apply { this.color = Color.WHITE; style = Paint.Style.FILL }
                val rim = aa().apply { this.color = if (stroke) strokeColor else Color.rgb(20, 20, 20); style = Paint.Style.STROKE; strokeWidth = size * 0.035f; strokeJoin = Paint.Join.ROUND }
                val r = RectF(-s, -s * 0.62f, s, s * 0.42f)
                if (shape == ShapeKind.LABEL) {
                    val p = Path().apply { moveTo(-s, -s * 0.4f); lineTo(s * 0.55f, -s * 0.4f); lineTo(s, 0f); lineTo(s * 0.55f, s * 0.4f); lineTo(-s, s * 0.4f); close() }
                    c.drawPath(p, aa().apply { this.color = color }); c.drawPath(p, rim)
                    c.drawCircle(s * 0.55f, 0f, s * 0.08f, aa().apply { this.color = Color.WHITE })
                } else {
                    val p = Path().apply { addRoundRect(r, s * 0.4f, s * 0.4f, Path.Direction.CW) }
                    if (shape == ShapeKind.SPEECH) p.op(Path().apply { moveTo(-s * 0.45f, s * 0.3f); lineTo(-s * 0.7f, s * 0.95f); lineTo(-s * 0.05f, s * 0.38f); close() }, Path.Op.UNION)
                    c.drawPath(p, bubble); c.drawPath(p, rim)
                    if (shape == ShapeKind.THOUGHT) {
                        c.drawCircle(-s * 0.55f, s * 0.62f, s * 0.13f, bubble); c.drawCircle(-s * 0.55f, s * 0.62f, s * 0.13f, rim)
                        c.drawCircle(-s * 0.8f, s * 0.88f, s * 0.07f, bubble); c.drawCircle(-s * 0.8f, s * 0.88f, s * 0.07f, rim)
                    }
                }
            }
            ShapeKind.CHECK -> c.drawPath(Path().apply { moveTo(-s * 0.75f, 0f); lineTo(-s * 0.2f, s * 0.55f); lineTo(s * 0.8f, -s * 0.6f) }, line)
            ShapeKind.CROSS -> { c.drawLine(-s * 0.7f, -s * 0.7f, s * 0.7f, s * 0.7f, line); c.drawLine(s * 0.7f, -s * 0.7f, -s * 0.7f, s * 0.7f, line) }
        }
    }
}
