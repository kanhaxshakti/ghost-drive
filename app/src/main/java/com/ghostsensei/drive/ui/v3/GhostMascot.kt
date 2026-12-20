package com.ghostsensei.drive.ui.v3

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * "Boo" — Ghost Drive's own little ghost (original character). Drawn with paths, so it is a few KB of code,
 * scales to any size and animates: floats, sways, blinks, waves its tail; each outfit adds its own touch.
 */
@Composable
fun GhostBuddy(theme: ThemeV3, time: State<Float>, modifier: Modifier = Modifier, look: MascotLook = theme.mascot) {
    if (look == MascotLook.NONE) return
    val body = mascotBody(theme)
    val ink = mascotInk(theme)
    Canvas(modifier) {
        val t = time.value
        drawGhost(Offset(size.width / 2, size.height * 0.46f), size.height * 0.78f, t, body, ink, Color(theme.primary), look, seed = 3)
    }
}

fun mascotBody(theme: ThemeV3): Color = when {
    theme.mascotTint != 0L -> Color(theme.mascotTint)
    theme.dark -> Color(0xFFF4F1FF)
    else -> Color(0xFFFFFFFF)
}

fun mascotInk(theme: ThemeV3): Color = if (theme.dark && theme.mascotTint == 0L) Color(0xFF1B1530) else Color(0xFF231C33)

private fun fr(v: Float) = v - floor(v)

/**
 * Draws the ghost. [center] is the middle of the head+body, [height] its full height.
 * [simple] skips the face details (used for the small floating ghosts of the backdrop).
 */
fun DrawScope.drawGhost(
    center: Offset, height: Float, t: Float, body: Color, ink: Color, accent: Color, look: MascotLook,
    seed: Int = 0, simple: Boolean = false, alpha: Float = 1f,
) {
    if (look == MascotLook.NONE) return
    if (look == MascotLook.PIXEL) {
        val px = height / 12f
        val bob = if (fr(t * 1.2f) < 0.5f) 0f else px
        drawPixelGhost(Offset(center.x - px * 6, center.y - px * 6 + bob), px, body, ink, blink = !simple && blinking(t, seed))
        return
    }
    val bob = sin(t * 1.7f + seed) * height * 0.05f
    val tilt = sin(t * 0.9f + seed) * (if (look == MascotLook.SLEEPY) 9f else 4f)
    val w = height * 0.80f
    val top = center.y - height / 2 + bob
    val left = center.x - w / 2
    val right = center.x + w / 2
    val bottom = top + height * 0.88f
    val headCy = top + w / 2

    if (!simple) { // shadow
        val sw = w * (0.62f - 0.08f * sin(t * 1.7f + seed))
        drawOval(Color.Black, Offset(center.x - sw / 2, center.y + height * 0.52f), Size(sw, height * 0.07f), alpha = 0.16f * alpha)
    }

    rotate(tilt, Offset(center.x, headCy)) {
        val path = Path().apply {
            moveTo(left, headCy)
            arcTo(Rect(left, top, right, top + w), 180f, 180f, false)
            lineTo(right, bottom)
            val scallops = 3
            val sw = w / scallops
            for (k in 0 until scallops) {
                val x0 = right - k * sw
                val amp = height * 0.075f * (if (k % 2 == 0) 1f else -1f) * (0.7f + 0.3f * cos(t * 3.2f + k + seed))
                quadraticTo(x0 - sw / 2, bottom + amp + height * 0.04f, x0 - sw, bottom)
            }
            close()
        }
        // little arms
        val wave = sin(t * 2.4f + seed) * 18f
        if (!simple) {
            rotate(-30f + wave, Offset(left + w * 0.04f, headCy + w * 0.32f)) {
                drawOval(body, Offset(left - w * 0.16f, headCy + w * 0.25f), Size(w * 0.24f, w * 0.15f), alpha = alpha)
            }
            rotate(30f - wave * 0.5f, Offset(right - w * 0.04f, headCy + w * 0.32f)) {
                drawOval(body, Offset(right - w * 0.08f, headCy + w * 0.25f), Size(w * 0.24f, w * 0.15f), alpha = alpha)
            }
        }
        when (look) {
            MascotLook.NEON -> {
                for (g in 3 downTo 1) drawPath(path, accent.copy(alpha = 0.10f * alpha), style = Stroke(height * 0.03f * g * 2, join = StrokeJoin.Round))
                drawPath(path, accent.copy(alpha = 0.12f * alpha))
                drawPath(path, accent.copy(alpha = alpha), style = Stroke(height * 0.035f, join = StrokeJoin.Round))
            }
            MascotLook.INK -> {
                drawPath(path, body.copy(alpha = alpha))
                drawPath(path, ink.copy(alpha = alpha), style = Stroke(height * 0.045f, join = StrokeJoin.Round, cap = StrokeCap.Round))
            }
            else -> {
                drawPath(path, body, alpha = alpha)
                if (!simple) drawPath(path, Brush.verticalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.18f)), startY = top, endY = bottom + height * 0.1f), alpha = alpha)
            }
        }
        if (simple) {
            val ey = headCy + w * 0.06f
            drawOval(ink, Offset(center.x - w * 0.24f, ey - w * 0.09f), Size(w * 0.13f, w * 0.18f))
            drawOval(ink, Offset(center.x + w * 0.11f, ey - w * 0.09f), Size(w * 0.13f, w * 0.18f))
            return@rotate
        }

        // face
        val eyeY = headCy + w * 0.05f
        val ex = w * 0.19f
        val eyeInk = if (look == MascotLook.NEON) accent else ink
        when {
            look == MascotLook.SHADES -> {
                val gw = w * 0.30f; val gh = w * 0.19f
                drawRoundRectCompat(Color(0xFF111111), Offset(center.x - ex - gw / 2, eyeY - gh / 2), Size(gw, gh), gh * 0.35f, alpha)
                drawRoundRectCompat(Color(0xFF111111), Offset(center.x + ex - gw / 2, eyeY - gh / 2), Size(gw, gh), gh * 0.35f, alpha)
                drawLine(Color(0xFF111111), Offset(center.x - ex + gw / 2, eyeY - gh * 0.2f), Offset(center.x + ex - gw / 2, eyeY - gh * 0.2f), w * 0.04f, alpha = alpha)
                val shine = fr(t / 3.5f)
                if (shine < 0.3f) {
                    val sx = center.x - ex - gw / 2 + gw * 2.6f * (shine / 0.3f)
                    drawLine(Color.White, Offset(sx, eyeY + gh * 0.4f), Offset(sx + gw * 0.25f, eyeY - gh * 0.4f), w * 0.03f, alpha = 0.6f * alpha)
                }
            }
            look == MascotLook.SLEEPY -> {
                drawArc(ink, 10f, 160f, false, Offset(center.x - ex - w * 0.08f, eyeY - w * 0.06f), Size(w * 0.16f, w * 0.1f), alpha = alpha, style = Stroke(w * 0.035f, cap = StrokeCap.Round))
                drawArc(ink, 10f, 160f, false, Offset(center.x + ex - w * 0.08f, eyeY - w * 0.06f), Size(w * 0.16f, w * 0.1f), alpha = alpha, style = Stroke(w * 0.035f, cap = StrokeCap.Round))
                for (z in 0..1) { // floating z's
                    val q = fr(t / 2.6f + z * 0.5f)
                    val zx = right + w * 0.05f + q * w * 0.3f; val zy = top - q * height * 0.4f
                    val s = w * (0.08f + 0.06f * q)
                    val zp = Path().apply { moveTo(zx, zy); lineTo(zx + s, zy); lineTo(zx, zy + s); lineTo(zx + s, zy + s) }
                    drawPath(zp, accent.copy(alpha = (1 - q) * alpha), style = Stroke(w * 0.03f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            else -> {
                val open = if (blinking(t, seed)) 0.12f else 1f
                val ew = w * 0.13f; val eh = w * 0.19f * open
                drawOval(eyeInk, Offset(center.x - ex - ew / 2, eyeY - eh / 2), Size(ew, eh), alpha = alpha)
                drawOval(eyeInk, Offset(center.x + ex - ew / 2, eyeY - eh / 2), Size(ew, eh), alpha = alpha)
                if (open > 0.5f) {
                    drawCircle(Color.White, w * 0.03f, Offset(center.x - ex + ew * 0.18f, eyeY - eh * 0.22f), alpha = alpha)
                    drawCircle(Color.White, w * 0.03f, Offset(center.x + ex + ew * 0.18f, eyeY - eh * 0.22f), alpha = alpha)
                }
            }
        }
        // cheeks + smile
        drawOval(Color(0xFFFF8FB1), Offset(center.x - w * 0.38f, eyeY + w * 0.1f), Size(w * 0.14f, w * 0.07f), alpha = 0.55f * alpha)
        drawOval(Color(0xFFFF8FB1), Offset(center.x + w * 0.24f, eyeY + w * 0.1f), Size(w * 0.14f, w * 0.07f), alpha = 0.55f * alpha)
        if (look == MascotLook.SLEEPY) drawOval(ink, Offset(center.x - w * 0.035f, eyeY + w * 0.13f), Size(w * 0.07f, w * 0.06f), alpha = alpha)
        else drawArc(eyeInk, 20f, 140f, false, Offset(center.x - w * 0.07f, eyeY + w * 0.06f), Size(w * 0.14f, w * 0.11f), alpha = alpha, style = Stroke(w * 0.03f, cap = StrokeCap.Round))

        // outfits
        when (look) {
            MascotLook.CROWN -> {
                val cw = w * 0.42f; val ch = w * 0.24f; val cx = center.x; val cy = top + w * 0.02f
                val crown = Path().apply {
                    moveTo(cx - cw / 2, cy); lineTo(cx - cw / 2, cy - ch); lineTo(cx - cw / 4, cy - ch * 0.5f); lineTo(cx, cy - ch * 1.15f)
                    lineTo(cx + cw / 4, cy - ch * 0.5f); lineTo(cx + cw / 2, cy - ch); lineTo(cx + cw / 2, cy); close()
                }
                drawPath(crown, Color(0xFFF2C94C), alpha = alpha)
                drawPath(crown, Color(0xFFB8860B), alpha = alpha, style = Stroke(w * 0.02f, join = StrokeJoin.Round))
                val sp = 0.5f + 0.5f * sin(t * 3f)
                drawCircle(Color(0xFFE84393), w * 0.035f, Offset(cx, cy - ch * 0.45f), alpha = alpha)
                drawCircle(Color.White, w * 0.05f * sp, Offset(cx + cw * 0.42f, cy - ch * 1.05f), alpha = sp * alpha)
            }
            MascotLook.ASTRO -> {
                val hr = w * 0.62f
                drawCircle(Color.White, hr, Offset(center.x, headCy + w * 0.05f), alpha = 0.10f * alpha)
                drawCircle(accent, hr, Offset(center.x, headCy + w * 0.05f), alpha = 0.85f * alpha, style = Stroke(w * 0.035f))
                drawArc(Color.White, 200f, 50f, false, Offset(center.x - hr * 0.8f, headCy + w * 0.05f - hr * 0.8f), Size(hr * 1.6f, hr * 1.6f), alpha = 0.7f * alpha, style = Stroke(w * 0.04f, cap = StrokeCap.Round))
                drawLine(accent, Offset(center.x + hr * 0.35f, headCy - hr * 0.85f), Offset(center.x + hr * 0.55f, headCy - hr * 1.25f), w * 0.03f, alpha = alpha)
                val blink = 0.4f + 0.6f * (0.5f + 0.5f * sin(t * 5f))
                drawCircle(Color(0xFFFF5D73), w * 0.05f, Offset(center.x + hr * 0.55f, headCy - hr * 1.25f), alpha = blink * alpha)
            }
            MascotLook.LEAF -> {
                val sx = center.x; val sy = top + w * 0.02f
                val sway = sin(t * 2f) * 10f
                rotate(sway, Offset(sx, sy)) {
                    drawLine(Color(0xFF3E8E41), Offset(sx, sy), Offset(sx, sy - w * 0.22f), w * 0.035f, StrokeCap.Round, alpha = alpha)
                    rotate(-35f, Offset(sx, sy - w * 0.2f)) { drawOval(Color(0xFF6BCB77), Offset(sx - w * 0.2f, sy - w * 0.26f), Size(w * 0.2f, w * 0.11f), alpha = alpha) }
                    rotate(35f, Offset(sx, sy - w * 0.2f)) { drawOval(Color(0xFF6BCB77), Offset(sx, sy - w * 0.26f), Size(w * 0.2f, w * 0.11f), alpha = alpha) }
                }
            }
            MascotLook.FESTIVE -> {
                val gy = headCy + w * 0.42f
                val cols = listOf(Color(0xFFFF9F1C), Color(0xFFFFC93C), Color(0xFFFF7A00))
                for (i in 0..8) {
                    val q = i / 8f
                    val x = left + w * 0.08f + q * w * 0.84f
                    val y = gy + w * 0.12f * (1 - (2 * q - 1) * (2 * q - 1))
                    drawCircle(cols[i % 3], w * 0.055f, Offset(x, y), alpha = alpha)
                }
                val sp = fr(t / 1.8f)
                drawCircle(Color(0xFFFFE66D), w * 0.04f * (1 - sp), Offset(right + w * 0.05f, top + w * 0.1f - sp * w * 0.2f), alpha = (1 - sp) * alpha)
            }
            MascotLook.SCARF -> {
                val sy = headCy + w * 0.36f
                drawRoundRectCompat(Color(0xFFE63946), Offset(left + w * 0.02f, sy), Size(w * 0.96f, w * 0.13f), w * 0.06f, alpha)
                val tail = Path().apply {
                    moveTo(right - w * 0.2f, sy + w * 0.1f)
                    val flap = sin(t * 4f) * w * 0.06f
                    quadraticTo(right + w * 0.05f, sy + w * 0.2f + flap, right + w * 0.18f, sy + w * 0.12f + flap)
                    lineTo(right + w * 0.14f, sy + w * 0.3f + flap)
                    quadraticTo(right - w * 0.02f, sy + w * 0.32f, right - w * 0.32f, sy + w * 0.12f)
                    close()
                }
                drawPath(tail, Color(0xFFC1121F), alpha = alpha)
            }
            MascotLook.HEADPHONES -> {
                drawArc(Color(0xFF2B2B33), 190f, 160f, false, Offset(left - w * 0.06f, top - w * 0.06f), Size(w * 1.12f, w * 1.0f), alpha = alpha, style = Stroke(w * 0.07f, cap = StrokeCap.Round))
                drawRoundRectCompat(accent, Offset(left - w * 0.12f, headCy - w * 0.06f), Size(w * 0.17f, w * 0.3f), w * 0.07f, alpha)
                drawRoundRectCompat(accent, Offset(right - w * 0.05f, headCy - w * 0.06f), Size(w * 0.17f, w * 0.3f), w * 0.07f, alpha)
                val q = fr(t / 1.6f)
                val nx = right + w * 0.15f + q * w * 0.15f; val ny = top + w * 0.2f - q * w * 0.4f
                drawCircle(accent, w * 0.05f, Offset(nx, ny), alpha = (1 - q) * alpha)
                drawLine(accent, Offset(nx + w * 0.045f, ny), Offset(nx + w * 0.045f, ny - w * 0.16f), w * 0.02f, alpha = (1 - q) * alpha)
            }
            MascotLook.GLASSES_3D -> { // red / cyan "3D glasses": white frame, see-through lenses
                val gw = w * 0.30f; val gh = w * 0.21f
                val l = Offset(center.x - ex - gw / 2, eyeY - gh / 2); val r = Offset(center.x + ex - gw / 2, eyeY - gh / 2)
                drawRoundRectCompat(Color(0xFFFF3B5C), l, Size(gw, gh), gh * 0.25f, 0.55f * alpha)
                drawRoundRectCompat(Color(0xFF2EE6FF), r, Size(gw, gh), gh * 0.25f, 0.55f * alpha)
                drawRoundRect(Color.White, l, Size(gw, gh), androidx.compose.ui.geometry.CornerRadius(gh * 0.25f), alpha = alpha, style = Stroke(w * 0.035f))
                drawRoundRect(Color.White, r, Size(gw, gh), androidx.compose.ui.geometry.CornerRadius(gh * 0.25f), alpha = alpha, style = Stroke(w * 0.035f))
                drawLine(Color.White, Offset(l.x + gw, eyeY - gh * 0.15f), Offset(r.x, eyeY - gh * 0.15f), w * 0.035f, alpha = alpha)
                drawLine(Color.White, Offset(l.x, eyeY - gh * 0.3f), Offset(left - w * 0.02f, eyeY - gh * 0.45f), w * 0.03f, alpha = alpha)
                drawLine(Color.White, Offset(r.x + gw, eyeY - gh * 0.3f), Offset(right + w * 0.02f, eyeY - gh * 0.45f), w * 0.03f, alpha = alpha)
            }
            MascotLook.SUNHAT -> { // straw sun hat with a ribbon, brim sways a little
                val bw = w * 1.05f; val by = top + w * 0.16f
                val sway = sin(t * 1.6f + seed) * 3f
                rotate(sway - 6f, Offset(center.x, by)) {
                    drawOval(Color(0xFFF2D27A), Offset(center.x - bw / 2, by - w * 0.07f), Size(bw, w * 0.16f), alpha = alpha)
                    drawArc(Color(0xFFE9C060), 180f, 180f, true, Offset(center.x - w * 0.27f, by - w * 0.3f), Size(w * 0.54f, w * 0.5f), alpha = alpha)
                    drawRect(Color(0xFFFF6F61), Offset(center.x - w * 0.27f, by - w * 0.09f), Size(w * 0.54f, w * 0.06f), alpha = alpha)
                    for (s in 0..4) drawLine(Color(0xFFC99A3A), Offset(center.x - bw * 0.45f + s * bw * 0.22f, by - w * 0.02f), Offset(center.x - bw * 0.40f + s * bw * 0.22f, by + w * 0.05f), w * 0.012f, alpha = 0.7f * alpha)
                    drawCircle(Color(0xFFFFC0CB), w * 0.055f, Offset(center.x + w * 0.2f, by - w * 0.08f), alpha = alpha)
                    drawCircle(Color(0xFFFFE066), w * 0.022f, Offset(center.x + w * 0.2f, by - w * 0.08f), alpha = alpha)
                }
            }
            else -> Unit
        }
    }
}

internal fun blinking(t: Float, seed: Int): Boolean {
    val period = 3.6f + (seed % 5) * 0.37f
    return fr((t + seed * 0.9f) / period) * period < 0.13f
}

private fun DrawScope.drawRoundRectCompat(color: Color, topLeft: Offset, size: Size, r: Float, alpha: Float) =
    drawRoundRect(color, topLeft, size, androidx.compose.ui.geometry.CornerRadius(r, r), alpha = alpha)

/** 12×12 pixel-art ghost. [origin] = top-left. */
fun DrawScope.drawPixelGhost(origin: Offset, px: Float, body: Color, ink: Color, blink: Boolean = false) {
    val rows = PIXEL_GHOST
    for (y in rows.indices) {
        val line = rows[y]
        for (x in line.indices) {
            val ch = line[x]
            val col = when (ch) {
                'X' -> body
                'E' -> if (blink && y != 5) body else ink
                'C' -> Color(0xFFFF8FB1)
                else -> null
            } ?: continue
            drawRect(col, Offset(origin.x + x * px, origin.y + y * px), Size(px + 0.5f, px + 0.5f))
        }
    }
}

private val PIXEL_GHOST = listOf(
    "....XXXX....",
    "..XXXXXXXX..",
    ".XXXXXXXXXX.",
    ".XXEXXXXEXX.",
    "XXXEXXXXEXXX",
    "XXXEXXXXEXXX",
    "XCXXXXXXXXCX",
    "XXXXXEEXXXXX",
    "XXXXXXXXXXXX",
    "XXXXXXXXXXXX",
    "XX.XXX.XXX.X",
    "X...X...X...",
)
