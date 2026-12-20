package com.ghostsensei.drive.ui.v3

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Animated backgrounds, all drawn with Canvas (no bitmaps). [t] is seconds; the same t always gives the same
 * frame, so "Reduce motion" simply freezes t and previews/screenshots are deterministic.
 * [density] 1 = full, 0.6 = calm (fewer particles). Cost: ≤ ~600 primitives per frame at 30 fps.
 */
object BackdropMath {
    /** Stable pseudo-random 0..1 for (i, salt). */
    fun h(i: Int, s: Int): Float {
        var x = i * 374761393 + s * 668265263
        x = (x xor (x ushr 13)) * 1274126177
        x = x xor (x ushr 16)
        return (x and 0xFFFFFF) / 16777216f
    }
    fun frac(v: Float): Float = v - floor(v)
    fun mix(a: Color, b: Color, t: Float): Color = Color(
        red = a.red + (b.red - a.red) * t, green = a.green + (b.green - a.green) * t,
        blue = a.blue + (b.blue - a.blue) * t, alpha = a.alpha + (b.alpha - a.alpha) * t,
    )
    /** Wraps v into [0, m). */
    fun wrap(v: Float, m: Float): Float = ((v % m) + m) % m
}

private val H = BackdropMath::h
private fun fr(v: Float) = BackdropMath.frac(v)
private fun wrap(v: Float, m: Float) = BackdropMath.wrap(v, m)
private fun mix(a: Color, b: Color, t: Float) = BackdropMath.mix(a, b, t)

private class Pal(t: ThemeV3) {
    val p = Color(t.primary)
    val s = Color(t.secondary)
    val o = Color(t.onBg)
    val b1 = Color(t.bg)
    val b2 = Color(t.bg2)
    val sf = Color(t.surface)
    val dark = t.dark
    val ex: List<Color> = t.extra.map { Color(it) }.ifEmpty { listOf(p, s, mix(p, s, 0.5f)) }
    val glowA = if (dark) 1f else 0.7f
}

fun DrawScope.drawBackdrop(theme: ThemeV3, t: Float, density: Float = 1f, paintBase: Boolean = true) {
    val pal = Pal(theme)
    if (paintBase) {
        if (theme.bg == theme.bg2) drawRect(pal.b1)
        else drawRect(Brush.verticalGradient(listOf(pal.b1, pal.b2)))
    }
    val u = size.width / 360f
    val k = density.coerceIn(0.2f, 1f)
    when (theme.backdrop) {
        Backdrop.NONE -> Unit
        Backdrop.AURORA -> aurora(pal, t, u)
        Backdrop.STARS -> stars(pal, t, u, k, shooting = theme.family != ThemeFamily.AMOLED, faint = theme.family == ThemeFamily.AMOLED)
        Backdrop.GHOSTS -> ghosts(pal, t, u, k, outline = theme.card == CardStyle.OUTLINE)
        Backdrop.RAIN -> if (theme.face == TypeFace.MONO) codeRain(pal, t, u, k) else rain(pal, t, u, k)
        Backdrop.WAVES -> waves(pal, t, u, ink = theme.card == CardStyle.INK)
        Backdrop.NEON_GRID -> neonGrid(pal, t, u)
        Backdrop.FIREFLIES -> fireflies(pal, t, u, k, rising = theme.family == ThemeFamily.AMOLED || theme.family == ThemeFamily.RETRO_PIXEL, square = theme.card == CardStyle.PIXEL)
        Backdrop.PETALS -> petals(pal, t, u, k)
        Backdrop.SNOW -> snow(pal, t, u, k)
        Backdrop.BUBBLES -> bubbles(pal, t, u, k)
        Backdrop.PIXEL_SKY -> pixelSky(pal, t, u)
        Backdrop.INK -> ink(pal, t, u)
        Backdrop.DIYA -> diya(pal, t, u, k)
        Backdrop.FIREWORKS -> fireworks(pal, t, u)
        Backdrop.HOLI -> holi(pal, t, u, k)
        Backdrop.RANGOLI -> rangoli(pal, t, u)
        Backdrop.MESH -> mesh(pal, t)
        Backdrop.DOTS -> dots(pal, t, u, k, halftone = theme.card == CardStyle.OUTLINE)
        Backdrop.CONSTELLATION -> constellation(pal, t, u, k)
        Backdrop.LAVA -> lava(pal, t, u)
        Backdrop.SCANLINES -> scanlines(pal, t, u)
        Backdrop.LEAVES -> leaves(pal, t, u, k)
        Backdrop.PLANETS -> planets(pal, t, u, k)
        Backdrop.KITES -> kites(pal, t, u)
        Backdrop.SOLAR -> solarScene(theme, t, k)
        Backdrop.BEACH -> beachScene(theme, t, k)
        Backdrop.NIGHT_SKY -> nightStarsScene(theme, t, k)
        Backdrop.GALAXY -> galaxyScene(theme, t, k)
        Backdrop.GLOBE -> globeScene(theme, t, k)
        Backdrop.TUNNEL -> tunnelScene(theme, t, k)
        Backdrop.PEAKS -> peaksScene(theme, t, k)
        Backdrop.RELIEF -> reliefScene(theme, t)
    }
}

// ───────────────────────────────────────────────── effects

private fun DrawScope.aurora(c: Pal, t: Float, u: Float) {
    val w = size.width; val h = size.height
    val cols = listOf(c.p, c.s, mix(c.p, c.s, 0.5f))
    for (k in 0..2) {
        val base = h * (0.16f + k * 0.11f)
        val amp = 26f * u + k * 8f * u
        val band = h * (0.20f + 0.05f * k)
        val path = Path()
        val steps = 28
        for (i in 0..steps) {
            val x = w * i / steps
            val y = base + amp * sin(x / w * 2f * PI.toFloat() * (1.1f + k * 0.35f) + t * (0.35f + 0.12f * k) + k * 1.7f) +
                10f * u * sin(x / w * 9f + t * 0.8f + k)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        for (i in steps downTo 0) {
            val x = w * i / steps
            val y = base + band + amp * 0.6f * sin(x / w * 5f + t * 0.25f + k * 2.3f)
            path.lineTo(x, y)
        }
        path.close()
        val col = cols[k]
        drawPath(path, Brush.verticalGradient(listOf(col.copy(alpha = 0.50f * c.glowA), col.copy(alpha = 0.16f), Color.Transparent), startY = base - amp, endY = base + band))
    }
    // a few stars above the lights
    for (i in 0 until 40) {
        val tw = 0.3f + 0.7f * (0.5f + 0.5f * sin(t * (0.6f + 2f * H(i, 5)) + i))
        drawCircle(c.o, (0.6f + 1.1f * H(i, 4)) * u, Offset(H(i, 1) * w, H(i, 2) * h), alpha = 0.55f * tw * c.glowA)
    }
}

private fun DrawScope.stars(c: Pal, t: Float, u: Float, k: Float, shooting: Boolean, faint: Boolean) {
    val w = size.width; val h = size.height
    val n = ((if (faint) 45 else 110) * k).toInt()
    for (i in 0 until n) {
        val sp = (2f + 6f * H(i, 3)) * u
        val y = wrap(H(i, 2) * h + t * sp, h)
        val x = H(i, 1) * w
        val tw = 0.5f + 0.5f * sin(t * (0.7f + 2.4f * H(i, 5)) + i * 1.3f)
        val col = if (H(i, 6) > 0.8f) c.s else if (H(i, 6) > 0.65f) c.p else c.o
        val r = (0.5f + 1.5f * H(i, 4) * H(i, 4)) * u
        drawCircle(col, r, Offset(x, y), alpha = (if (faint) 0.45f else 0.85f) * (0.25f + 0.75f * tw))
        if (r > 1.6f * u && tw > 0.85f) {
            drawLine(col, Offset(x - r * 3, y), Offset(x + r * 3, y), 0.6f * u, alpha = 0.5f * tw)
            drawLine(col, Offset(x, y - r * 3), Offset(x, y + r * 3), 0.6f * u, alpha = 0.5f * tw)
        }
    }
    if (shooting) {
        val period = 6.5f
        val cyc = floor(t / period).toInt()
        val p = fr(t / period)
        if (p < 0.16f) {
            val q = p / 0.16f
            val sx = w * (0.25f + 0.6f * H(cyc, 7)); val sy = h * (0.05f + 0.25f * H(cyc, 8))
            val len = 180f * u
            val hx = sx - len * q; val hy = sy + len * 0.45f * q
            drawLine(
                Brush.linearGradient(listOf(Color.Transparent, c.o.copy(alpha = 0.9f)), Offset(hx + 70f * u, hy - 32f * u), Offset(hx, hy)),
                Offset(hx + 70f * u, hy - 32f * u), Offset(hx, hy), 1.8f * u, StrokeCap.Round,
            )
            drawCircle(c.o, 2f * u, Offset(hx, hy), alpha = 1f - q * 0.5f)
        }
    }
}

private fun DrawScope.ghosts(c: Pal, t: Float, u: Float, k: Float, outline: Boolean) {
    val w = size.width; val h = size.height
    val n = (9 * k).toInt().coerceAtLeast(4)
    for (i in 0 until n) {
        val sz = (22f + 26f * H(i, 1)) * u
        val sp = (10f + 14f * H(i, 2)) * u
        val y = h + sz - wrap(t * sp + H(i, 3) * (h + 2 * sz), h + 2 * sz)
        val x = w * (0.06f + 0.88f * H(i, 4)) + sin(t * (0.5f + 0.5f * H(i, 5)) + i) * 22f * u
        val a = 0.16f + 0.18f * H(i, 6)
        val col = if (i % 3 == 0) c.s else if (i % 3 == 1) c.p else c.o
        drawGhost(
            center = Offset(x, y), height = sz, t = t + i * 0.7f, body = col.copy(alpha = a), ink = c.b1.copy(alpha = min(1f, a * 2.6f)),
            accent = col, look = if (outline) MascotLook.NEON else MascotLook.CLASSIC, seed = i, simple = true, alpha = 1f,
        )
    }
}

private fun DrawScope.rain(c: Pal, t: Float, u: Float, k: Float) {
    val w = size.width; val h = size.height
    val n = (80 * k).toInt()
    for (i in 0 until n) {
        val sp = (520f + 380f * H(i, 2)) * u
        val len = (10f + 20f * H(i, 3)) * u
        val y = wrap(H(i, 1) * h + t * sp, h + len) - len
        val x = wrap(H(i, 4) * w * 1.2f - y * 0.16f, w)
        val col = if (i % 4 == 0) c.s else c.p
        drawLine(col, Offset(x, y), Offset(x - len * 0.16f, y + len), (0.8f + 0.8f * H(i, 5)) * u, StrokeCap.Round, alpha = 0.22f + 0.35f * H(i, 6))
    }
    // ripples on the ground
    for (i in 0 until (7 * k).toInt().coerceAtLeast(3)) {
        val period = 1.4f + H(i, 9)
        val cyc = floor((t + i * 0.37f) / period).toInt()
        val q = fr((t + i * 0.37f) / period)
        val cx = w * H(cyc * 7 + i, 10); val cy = h * (0.90f + 0.08f * H(cyc * 7 + i, 11))
        val r = 4f * u + 26f * u * q
        drawOval(c.p, Offset(cx - r, cy - r * 0.3f), Size(2 * r, 0.6f * r), alpha = 0.45f * (1 - q), style = Stroke(1.2f * u))
    }
}

private fun DrawScope.codeRain(c: Pal, t: Float, u: Float, k: Float) {
    val w = size.width; val h = size.height
    val cell = 13f * u
    val cols = (w / cell).toInt()
    for (col in 0 until cols) {
        if (H(col, 1) > 0.55f + (1 - k) * 0.3f) continue
        val sp = (60f + 120f * H(col, 2)) * u
        val trail = 8 + (14 * H(col, 3)).toInt()
        val head = wrap(H(col, 4) * h + t * sp, h + trail * cell)
        val x = col * cell + cell * 0.2f
        for (j in 0 until trail) {
            val y = head - j * cell
            if (y < -cell || y > h) continue
            val a = (1f - j / trail.toFloat())
            val g = floor((t * 8f + j + col * 3) % 5f).toInt()
            val wFrac = 0.35f + 0.45f * H(col * 31 + j + g, 5)
            val colr = if (j == 0) c.o else c.p
            drawRect(colr, Offset(x, y), Size(cell * wFrac, cell * 0.55f), alpha = (if (j == 0) 0.9f else 0.55f) * a)
        }
    }
}

private fun DrawScope.waves(c: Pal, t: Float, u: Float, ink: Boolean) {
    val w = size.width; val h = size.height
    for (k in 0..3) {
        val base = h * (0.70f + 0.075f * k)
        val amp = (14f - k * 2f) * u
        val path = Path().apply {
            moveTo(0f, h)
            val steps = 30
            for (i in 0..steps) {
                val x = w * i / steps
                val y = base + amp * sin(x / w * 2f * PI.toFloat() * (1.2f + 0.3f * k) + t * (0.55f + 0.2f * k) * (if (k % 2 == 0) 1 else -1) + k) +
                    4f * u * sin(x / w * 13f + t * 1.3f + k)
                lineTo(x, y)
            }
            lineTo(w, h); close()
        }
        val col = mix(c.p, c.s, k / 3f)
        drawPath(path, col.copy(alpha = (if (c.dark) 0.10f else 0.12f) + 0.06f * k))
        if (ink) drawPath(path, c.o.copy(alpha = 0.18f), style = Stroke(1.4f * u))
    }
    if (ink) for (i in 0 until 4) { // koi-pond ripples
        val q = fr(t / 3.2f + i * 0.25f)
        val cx = w * (0.2f + 0.6f * H(i, 2)); val cy = h * (0.25f + 0.35f * H(i, 3))
        val r = 6f * u + 60f * u * q
        drawCircle(c.o, r, Offset(cx, cy), alpha = 0.22f * (1 - q), style = Stroke(1.2f * u))
    }
    // sparkles on the water
    for (i in 0 until 14) {
        val tw = 0.5f + 0.5f * sin(t * 2.2f + i * 1.7f)
        drawCircle(c.o, 1.4f * u, Offset(H(i, 7) * w, h * (0.72f + 0.25f * H(i, 8))), alpha = 0.5f * tw * tw)
    }
}

private fun DrawScope.neonGrid(c: Pal, t: Float, u: Float) {
    val w = size.width; val h = size.height
    val horizon = h * 0.56f
    // sun with sliding stripes
    val r = w * 0.27f
    val sc = Offset(w / 2f, horizon - r * 0.55f)
    drawCircle(Brush.radialGradient(listOf(c.p.copy(alpha = 0.35f), Color.Transparent), sc, r * 1.9f), r * 1.9f, sc)
    val sun = Path().apply { addOval(Rect(sc, r)) }
    clipPath(sun) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFFFFE66D), c.p), startY = sc.y - r, endY = sc.y + r), Offset(sc.x - r, sc.y - r), Size(2 * r, 2 * r))
        for (i in 0..6) {
            val y = sc.y + r * 0.05f + i * r * 0.16f + (t * 6f * u) % (r * 0.16f)
            drawRect(c.b2, Offset(sc.x - r, y), Size(2 * r, (1.5f + i * 1.3f) * u))
        }
    }
    // ground
    drawRect(Brush.verticalGradient(listOf(c.b1, Color.Black.copy(alpha = 0.6f)), startY = horizon, endY = h), Offset(0f, horizon), Size(w, h - horizon))
    // mountains
    val m = Path().apply {
        moveTo(0f, horizon)
        val pts = listOf(0.1f to 0.08f, 0.22f to 0.03f, 0.35f to 0.1f, 0.5f to 0.02f, 0.68f to 0.12f, 0.82f to 0.04f, 0.95f to 0.09f, 1f to 0.05f)
        for ((x, y) in pts) lineTo(w * x, horizon - h * y)
        lineTo(w, horizon); close()
    }
    drawPath(m, c.b1)
    drawPath(m, c.s.copy(alpha = 0.7f), style = Stroke(1.4f * u))
    // perspective grid
    val gc = c.p
    val ground = h - horizon
    for (i in 0..16) {
        val z = (i + fr(t * 0.9f)) / 16f
        val y = horizon + ground * z.pow(2.2f)
        drawLine(gc, Offset(0f, y), Offset(w, y), (0.8f + 1.6f * z) * u, alpha = 0.25f + 0.6f * z)
    }
    for (j in -14..14) {
        val x2 = w / 2f + j * w * 0.16f
        drawLine(gc, Offset(w / 2f + j * w * 0.012f, horizon), Offset(x2, h), 1.2f * u, alpha = 0.55f)
    }
    drawLine(c.s, Offset(0f, horizon), Offset(w, horizon), 2f * u, alpha = 0.9f)
}

private fun DrawScope.fireflies(c: Pal, t: Float, u: Float, k: Float, rising: Boolean, square: Boolean) {
    val w = size.width; val h = size.height
    val n = (42 * k).toInt()
    for (i in 0 until n) {
        val x = H(i, 1) * w + sin(t * 0.35f * (0.5f + H(i, 2)) + i) * 36f * u
        val y = if (rising) h - wrap(t * (14f + 26f * H(i, 7)) * u + H(i, 3) * h, h + 20f * u) + 10f * u
        else H(i, 3) * h + cos(t * 0.28f * (0.5f + H(i, 4)) + i * 2f) * 36f * u
        val pulse = 0.5f + 0.5f * sin(t * (1.2f + 2.2f * H(i, 5)) + i)
        val col = if (H(i, 6) > 0.7f) c.s else c.p
        val gr = (8f + 10f * H(i, 8)) * u
        if (square) {
            val s = (2f + 2f * H(i, 8)) * u
            drawRect(col, Offset(x - s, y - s), Size(2 * s, 2 * s), alpha = 0.35f + 0.6f * pulse)
            drawRect(col, Offset(x - s * 2.5f, y - s * 2.5f), Size(5 * s, 5 * s), alpha = 0.10f * pulse)
        } else {
            drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.45f * pulse * c.glowA), Color.Transparent), Offset(x, y), gr), gr, Offset(x, y))
            drawCircle(mix(col, Color.White, 0.5f), 1.6f * u, Offset(x, y), alpha = 0.4f + 0.6f * pulse)
        }
    }
}

private fun DrawScope.petals(c: Pal, t: Float, u: Float, k: Float) {
    val w = size.width; val h = size.height
    // ink branch in the corner
    val br = Path().apply {
        moveTo(w * 1.02f, h * 0.10f)
        cubicTo(w * 0.85f, h * 0.12f, w * 0.78f, h * 0.06f, w * 0.60f, h * 0.13f)
        moveTo(w * 0.82f, h * 0.11f)
        quadraticTo(w * 0.76f, h * 0.17f, w * 0.70f, h * 0.20f)
    }
    drawPath(br, c.s.copy(alpha = 0.75f), style = Stroke(3.2f * u, cap = StrokeCap.Round))
    for (i in 0 until 9) {
        val bx = w * (0.62f + 0.38f * H(i, 30)); val by = h * (0.08f + 0.10f * H(i, 31))
        drawCircle(c.p, (4f + 3f * H(i, 32)) * u, Offset(bx, by), alpha = 0.55f)
        drawCircle(Color.White, 1.5f * u, Offset(bx, by), alpha = 0.7f)
    }
    val n = (30 * k).toInt()
    for (i in 0 until n) {
        val sp = (26f + 30f * H(i, 2)) * u
        val y = wrap(H(i, 1) * h + t * sp, h + 40f * u) - 20f * u
        val x = wrap(H(i, 3) * w + y * 0.35f + sin(t * 1.1f + i) * 16f * u, w)
        val rot = t * 70f * (H(i, 4) - 0.5f) * 2f + i * 37f
        val col = if (i % 3 == 0) mix(c.p, Color.White, 0.45f) else c.p
        rotate(rot, Offset(x, y)) {
            val sx = (5f + 3f * H(i, 5)) * u
            drawOval(col, Offset(x - sx, y - sx * 0.55f), Size(sx * 2, sx * 1.1f), alpha = 0.55f + 0.3f * H(i, 6))
        }
    }
}

private fun DrawScope.snow(c: Pal, t: Float, u: Float, k: Float) {
    val w = size.width; val h = size.height
    // mountains
    val far = Path().apply {
        moveTo(0f, h); lineTo(0f, h * 0.80f); lineTo(w * 0.22f, h * 0.66f); lineTo(w * 0.40f, h * 0.78f)
        lineTo(w * 0.63f, h * 0.60f); lineTo(w * 0.85f, h * 0.76f); lineTo(w, h * 0.70f); lineTo(w, h); close()
    }
    drawPath(far, c.p.copy(alpha = if (c.dark) 0.25f else 0.16f))
    val cap = Path().apply { moveTo(w * 0.63f, h * 0.60f); lineTo(w * 0.56f, h * 0.65f); lineTo(w * 0.60f, h * 0.645f); lineTo(w * 0.63f, h * 0.66f); lineTo(w * 0.67f, h * 0.643f); lineTo(w * 0.70f, h * 0.65f); close() }
    drawPath(cap, Color.White.copy(alpha = 0.9f))
    val near = Path().apply { moveTo(0f, h); lineTo(0f, h * 0.88f); lineTo(w * 0.3f, h * 0.80f); lineTo(w * 0.55f, h * 0.9f); lineTo(w * 0.8f, h * 0.83f); lineTo(w, h * 0.88f); lineTo(w, h); close() }
    drawPath(near, c.s.copy(alpha = if (c.dark) 0.3f else 0.22f))
    val n = (90 * k).toInt()
    val flake = if (c.dark) Color.White else mix(c.p, Color.White, 0.35f)
    for (i in 0 until n) {
        val sp = (16f + 40f * H(i, 2)) * u
        val y = wrap(H(i, 1) * h + t * sp, h + 10f * u) - 5f * u
        val x = wrap(H(i, 3) * w + sin(t * (0.6f + H(i, 4)) + i) * 14f * u, w)
        drawCircle(flake, (0.9f + 2.6f * H(i, 5)) * u, Offset(x, y), alpha = 0.45f + 0.5f * H(i, 6))
    }
}

private fun DrawScope.bubbles(c: Pal, t: Float, u: Float, k: Float) {
    val w = size.width; val h = size.height
    val n = (18 * k).toInt().coerceAtLeast(6)
    for (i in 0 until n) {
        val r = (6f + 22f * H(i, 1)) * u
        val sp = (14f + 22f * H(i, 2)) * u
        val y = h + r - wrap(t * sp + H(i, 3) * (h + 2 * r), h + 2 * r)
        val x = w * H(i, 4) + sin(t * 0.8f + i) * 14f * u
        val col = if (i % 2 == 0) c.p else c.s
        drawCircle(Brush.radialGradient(listOf(Color.Transparent, col.copy(alpha = 0.18f)), Offset(x, y), r), r, Offset(x, y))
        drawCircle(col, r, Offset(x, y), alpha = 0.45f, style = Stroke(1.3f * u))
        drawCircle(Color.White, r * 0.22f, Offset(x - r * 0.38f, y - r * 0.4f), alpha = 0.6f)
    }
}

private fun DrawScope.pixelSky(c: Pal, t: Float, u: Float) {
    val w = size.width; val h = size.height
    val px = 6f * u
    // banded sky (quantised gradient)
    val bands = 7
    for (b in 0 until bands) drawRect(mix(c.b1, c.b2, b / (bands - 1f)), Offset(0f, h * b / bands), Size(w, h / bands + 1))
    // pixel sun
    val sr = 7
    val scx = w * 0.74f; val scy = h * 0.22f
    for (gx in -sr..sr) for (gy in -sr..sr) {
        if (gx * gx + gy * gy <= sr * sr) drawRect(c.secondaryOr(), Offset(scx + gx * px, scy + gy * px), Size(px + 0.5f, px + 0.5f))
    }
    // clouds made of blocks
    val cloud = listOf("..XXXX....", ".XXXXXXX..", "XXXXXXXXXX", ".XXXXXXXX.")
    val cc = if (c.dark) mix(c.s, Color.White, 0.5f) else Color.White
    for (k in 0 until 5) {
        val sp = (8f + 7f * k) * u
        val cw = cloud[0].length * px * (1 + k % 2)
        val x = wrap(H(k, 1) * w + t * sp, w + cw * 2) - cw
        val y = h * (0.08f + 0.13f * k)
        val s = px * (1 + k % 2)
        cloud.forEachIndexed { row, line -> line.forEachIndexed { col, ch -> if (ch == 'X') drawRect(cc, Offset(x + col * s, y + row * s), Size(s + 0.5f, s + 0.5f), alpha = 0.92f) } }
    }
    // stepped hills
    val hill = c.p.copy(alpha = if (c.dark) 0.5f else 0.35f)
    var x = 0f; var i = 0
    while (x < w) {
        val hh = (6 + (6 * (0.5f + 0.5f * sin(i * 0.55f)))).toInt() * px
        drawRect(hill, Offset(x, h - hh), Size(px * 2 + 0.5f, hh))
        x += px * 2; i++
    }
}

private fun Pal.secondaryOr(): Color = mix(s, Color(0xFFFFE66D), 0.4f)

private fun DrawScope.ink(c: Pal, t: Float, u: Float) {
    val w = size.width; val h = size.height
    val inkCol = if (c.dark) c.p else c.o
    // soft washes
    for (i in 0 until 3) {
        val cx = w * (0.2f + 0.6f * H(i, 1)) + sin(t * 0.07f + i) * 40f * u
        val cy = h * (0.25f + 0.5f * H(i, 2)) + cos(t * 0.05f + i) * 40f * u
        val r = w * (0.45f + 0.2f * H(i, 3))
        drawCircle(Brush.radialGradient(listOf(inkCol.copy(alpha = 0.08f), Color.Transparent), Offset(cx, cy), r), r, Offset(cx, cy))
    }
    if (c.dark) {
        val mc = Offset(w * 0.74f, h * 0.17f); val mr = w * 0.17f
        drawCircle(Brush.radialGradient(listOf(c.p.copy(alpha = 0.25f), Color.Transparent), mc, mr * 2.4f), mr * 2.4f, mc)
        drawCircle(c.p, mr, mc, alpha = 0.92f)
        drawCircle(c.b1, mr * 0.22f, Offset(mc.x - mr * 0.3f, mc.y + mr * 0.15f), alpha = 0.08f)
        drawCircle(c.b1, mr * 0.14f, Offset(mc.x + mr * 0.35f, mc.y - mr * 0.25f), alpha = 0.08f)
        // drifting cloud strokes
        for (i in 0 until 3) {
            val y = h * (0.15f + 0.07f * i); val x = wrap(t * (6f + 4f * i) * u + i * w * 0.4f, w + 160f * u) - 80f * u
            drawLine(c.o, Offset(x, y), Offset(x + 120f * u, y), 5f * u, StrokeCap.Round, alpha = 0.18f)
        }
    } else {
        // ensō: a brush circle that draws itself, holds, fades
        val p = fr(t / 8f)
        val sweep = (min(p / 0.55f, 1f)) * 330f
        val a = if (p < 0.8f) 0.55f else 0.55f * (1f - (p - 0.8f) / 0.2f)
        val r = w * 0.2f
        val center = Offset(w * 0.68f, h * 0.2f)
        drawArc(inkCol, -70f, sweep, false, Offset(center.x - r, center.y - r), Size(2 * r, 2 * r), alpha = a, style = Stroke(7f * u, cap = StrokeCap.Round))
        drawArc(inkCol, -70f, sweep * 0.97f, false, Offset(center.x - r + 3f * u, center.y - r + 2f * u), Size(2 * r - 6f * u, 2 * r - 4f * u), alpha = a * 0.4f, style = Stroke(2.2f * u, cap = StrokeCap.Round))
        drawCircle(c.s, 6f * u, Offset(w * 0.86f, h * 0.31f), alpha = 0.8f) // red seal dot
    }
    // ink mountains
    for (layer in 0..1) {
        val base = h * (0.80f + 0.08f * layer)
        val path = Path().apply {
            moveTo(0f, h)
            val steps = 24
            for (i in 0..steps) {
                val x = w * i / steps
                val ridge = abs(sin(x / w * (3.2f + layer) + layer * 2f)) * h * (0.09f - 0.03f * layer) + sin(x / w * 23f + layer) * 3f * u
                lineTo(x, base - ridge)
            }
            lineTo(w, h); close()
        }
        drawPath(path, inkCol.copy(alpha = 0.10f + 0.08f * layer))
    }
}

private fun DrawScope.diya(c: Pal, t: Float, u: Float, k: Float) {
    val w = size.width; val h = size.height
    val marigold = listOf(Color(0xFFFF9F1C), Color(0xFFFFC93C), Color(0xFFFF7A00))
    // toran (marigold string with mango leaves), gently swaying
    val sway = sin(t * 1.1f) * 3f * u
    val n = (w / (14f * u)).toInt()
    for (i in 0..n) {
        val x = w * i / n
        val q = (x / w - 0.5f) * 2f
        val y = h * 0.004f + h * 0.03f * (1 - q * q) + sway * (1 - q * q)
        if (i % 4 == 2) rotate(10f * sin(t * 1.4f + i), Offset(x, y)) {
            drawOval(Color(0xFF2E9E4A), Offset(x - 4f * u, y + 2f * u), Size(8f * u, 20f * u), alpha = 0.9f)
        }
        drawCircle(marigold[i % 3], 5.2f * u, Offset(x, y))
        drawCircle(mix(marigold[i % 3], Color.White, 0.3f), 2.2f * u, Offset(x - 1.5f * u, y - 1.5f * u), alpha = 0.7f)
    }
    // rising sparks
    for (i in 0 until (26 * k).toInt()) {
        val sp = (18f + 30f * H(i, 2)) * u
        val y = h - wrap(t * sp + H(i, 1) * h * 0.7f, h * 0.7f) - h * 0.06f
        val x = w * H(i, 3) + sin(t * 2f + i) * 8f * u
        drawCircle(c.p, (1f + 1.4f * H(i, 4)) * u, Offset(x, y), alpha = 0.25f + 0.5f * (y / h))
    }
    // diyas
    val count = 5
    for (i in 0 until count) {
        val cx = w * (i + 0.5f) / count
        val by = h * 0.86f
        val bw = 46f * u
        val glowR = 70f * u
        val fl = 1f + 0.12f * sin(t * 13f + i * 2.1f) + 0.06f * sin(t * 23f + i)
        drawCircle(Brush.radialGradient(listOf(c.p.copy(alpha = 0.40f), Color.Transparent), Offset(cx, by - 22f * u), glowR), glowR, Offset(cx, by - 22f * u))
        // bowl
        drawArc(Color(0xFFB5541F), 0f, 180f, true, Offset(cx - bw / 2, by - bw * 0.35f), Size(bw, bw * 0.7f))
        drawArc(Color(0xFFE07A3F), 0f, 180f, true, Offset(cx - bw / 2 + 3f * u, by - bw * 0.35f + 2f * u), Size(bw - 6f * u, bw * 0.28f))
        drawLine(Color(0xFFFFD166), Offset(cx - bw / 2, by), Offset(cx + bw / 2, by), 2.2f * u, StrokeCap.Round)
        // flame
        val fh = 26f * u * fl
        val lean = sin(t * 3f + i) * 2.5f * u
        val flame = Path().apply {
            moveTo(cx, by - 2f * u)
            cubicTo(cx - 9f * u, by - fh * 0.35f, cx - 3f * u + lean, by - fh * 0.75f, cx + lean, by - fh)
            cubicTo(cx + 3f * u + lean, by - fh * 0.75f, cx + 9f * u, by - fh * 0.35f, cx, by - 2f * u)
            close()
        }
        drawPath(flame, Brush.verticalGradient(listOf(Color(0xFFFFF3B0), Color(0xFFFFB627), Color(0xFFFF5E1A)), startY = by - fh, endY = by))
    }
}

private fun DrawScope.fireworks(c: Pal, t: Float, u: Float) {
    val w = size.width; val h = size.height
    val period = 2.8f
    for (b in 0 until 4) {
        val tt = t + b * 0.7f
        val cyc = floor(tt / period).toInt()
        val p = fr(tt / period)
        val cx = w * (0.15f + 0.7f * H(cyc, b + 1)); val cy = h * (0.12f + 0.32f * H(cyc, b + 11))
        val col = c.ex[(cyc + b) % c.ex.size]
        if (p < 0.22f) {
            val q = p / 0.22f
            val y = h - (h - cy) * (1 - (1 - q) * (1 - q))
            drawLine(col, Offset(cx, y + 18f * u), Offset(cx, y), 2f * u, StrokeCap.Round, alpha = 0.7f)
        } else {
            val q = (p - 0.22f) / 0.78f
            val ease = 1 - (1 - q) * (1 - q)
            val rr = (70f + 40f * H(cyc, b + 21)) * u * ease
            val a = (1 - q).pow(1.4f)
            val parts = 26
            for (i in 0 until parts) {
                val ang = i * 2f * PI.toFloat() / parts + H(cyc, b) * 3f
                val px = cx + cos(ang) * rr; val py = cy + sin(ang) * rr + 34f * u * q * q
                val tx = cx + cos(ang) * rr * 0.78f; val ty = cy + sin(ang) * rr * 0.78f + 30f * u * q * q
                drawLine(col, Offset(tx, ty), Offset(px, py), 1.6f * u, StrokeCap.Round, alpha = a * 0.7f)
                drawCircle(mix(col, Color.White, 0.4f), 1.8f * u, Offset(px, py), alpha = a)
            }
            if (q < 0.25f) drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.35f * (1 - q / 0.25f)), Color.Transparent), Offset(cx, cy), 90f * u), 90f * u, Offset(cx, cy))
        }
    }
}

private fun DrawScope.holi(c: Pal, t: Float, u: Float, k: Float) {
    val w = size.width; val h = size.height
    for (i in 0 until 6) {
        val col = c.ex[i % c.ex.size]
        val cx = w * (0.5f + 0.42f * sin(t * 0.11f * (1 + 0.3f * i) + i * 1.9f))
        val cy = h * (0.5f + 0.42f * cos(t * 0.09f * (1 + 0.2f * i) + i * 2.7f))
        val r = w * (0.32f + 0.08f * sin(t * 0.5f + i))
        drawCircle(Brush.radialGradient(listOf(col.copy(alpha = if (c.dark) 0.30f else 0.26f), Color.Transparent), Offset(cx, cy), r), r, Offset(cx, cy))
    }
    // powder puffs bursting
    for (b in 0 until 2) {
        val tt = t + b * 1.6f
        val cyc = floor(tt / 3.2f).toInt(); val q = fr(tt / 3.2f)
        val col = c.ex[(cyc + b * 3) % c.ex.size]
        val cx = w * (0.15f + 0.7f * H(cyc, 40 + b)); val cy = h * (0.2f + 0.6f * H(cyc, 50 + b))
        for (i in 0 until 14) {
            val ang = i * 0.449f + H(cyc, i) * 0.6f
            val d = (20f + 70f * H(i, cyc)) * u * (1 - (1 - q) * (1 - q))
            drawCircle(col, (3f + 5f * H(i, 60)) * u * (1 - q * 0.5f), Offset(cx + cos(ang) * d, cy + sin(ang) * d), alpha = 0.55f * (1 - q))
        }
    }
    for (i in 0 until (50 * k).toInt()) {
        val col = c.ex[i % c.ex.size]
        val x = wrap(H(i, 1) * w + t * (6f + 10f * H(i, 2)) * u, w)
        val y = wrap(H(i, 3) * h - t * (5f + 8f * H(i, 4)) * u, h)
        drawCircle(col, (1.2f + 2f * H(i, 5)) * u, Offset(x, y), alpha = 0.6f)
    }
}

private fun DrawScope.rangoli(c: Pal, t: Float, u: Float) {
    val w = size.width; val h = size.height
    val ctr = Offset(w * 0.5f, h * 0.68f)
    val R = w * 0.40f
    val breathe = 1f + 0.02f * sin(t * 0.8f)
    val ex = c.ex
    drawCircle(Brush.radialGradient(listOf(ex[0].copy(alpha = 0.18f), Color.Transparent), ctr, R * 1.3f), R * 1.3f, ctr)
    // ring 1: 8 big petals
    rotate(t * 5f, ctr) {
        for (i in 0 until 8) rotate(i * 45f, ctr) {
            drawOval(ex[0], Offset(ctr.x - R * 0.11f, ctr.y - R * 0.92f * breathe), Size(R * 0.22f, R * 0.5f), alpha = 0.38f)
            drawOval(ex[1 % ex.size], Offset(ctr.x - R * 0.05f, ctr.y - R * 0.84f * breathe), Size(R * 0.10f, R * 0.30f), alpha = 0.5f)
        }
    }
    // ring 2: 12 petals turning the other way
    rotate(-t * 8f, ctr) {
        for (i in 0 until 12) rotate(i * 30f, ctr) {
            drawOval(ex[2 % ex.size], Offset(ctr.x - R * 0.06f, ctr.y - R * 0.48f), Size(R * 0.12f, R * 0.24f), alpha = 0.42f)
        }
    }
    // dot rings
    rotate(t * 12f, ctr) {
        for (i in 0 until 24) {
            val a = i * 2f * PI.toFloat() / 24
            drawCircle(ex[3 % ex.size], 3.2f * u, Offset(ctr.x + cos(a) * R * 1.02f, ctr.y + sin(a) * R * 1.02f), alpha = 0.75f)
        }
        for (i in 0 until 16) {
            val a = i * 2f * PI.toFloat() / 16
            drawCircle(ex[4 % ex.size], 2.6f * u, Offset(ctr.x + cos(a) * R * 0.62f, ctr.y + sin(a) * R * 0.62f), alpha = 0.8f)
        }
    }
    drawCircle(ex[1 % ex.size], R * 0.18f, ctr, alpha = 0.7f)
    drawCircle(ex[0], R * 0.09f, ctr, alpha = 0.9f)
    drawCircle(Color.White, R * 0.03f, ctr, alpha = 0.8f)
}

private fun DrawScope.mesh(c: Pal, t: Float) {
    val w = size.width; val h = size.height
    val cols = listOf(c.p, c.s, mix(c.p, c.s, 0.5f), mix(c.p, c.o, 0.3f))
    for (i in 0 until 4) {
        val cx = w * (0.5f + 0.45f * sin(t * 0.07f * (1 + i * 0.4f) + i * 1.6f))
        val cy = h * (0.5f + 0.45f * cos(t * 0.06f * (1 + i * 0.3f) + i * 2.4f))
        val r = max(w, h) * 0.55f
        drawCircle(Brush.radialGradient(listOf(cols[i].copy(alpha = if (c.dark) 0.22f else 0.16f), Color.Transparent), Offset(cx, cy), r), r, Offset(cx, cy))
    }
}

private fun DrawScope.dots(c: Pal, t: Float, u: Float, k: Float, halftone: Boolean) {
    val w = size.width; val h = size.height
    val gap = (if (halftone) 14f else 20f) * u / sqrt(k)
    val cx = w * (0.5f + 0.45f * sin(t * 0.21f)); val cy = h * (0.5f + 0.45f * cos(t * 0.17f))
    var y = gap / 2
    val col = c.o
    while (y < h) {
        var x = gap / 2
        while (x < w) {
            val d = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy))
            val wave = max(0f, cos(d / (55f * u) - t * 1.6f)) * exp(-d / (w * 0.7f))
            val base = if (halftone) (1f - y / h) * 2.6f * u + 0.4f * u else 1.1f * u
            drawCircle(if (wave > 0.6f) c.p else col, base + wave * 1.8f * u, Offset(x, y), alpha = if (halftone) 0.16f + 0.2f * wave else 0.14f + 0.3f * wave)
            x += gap
        }
        y += gap
    }
}

private fun DrawScope.constellation(c: Pal, t: Float, u: Float, k: Float) {
    val w = size.width; val h = size.height
    val n = (28 * k).toInt().coerceAtLeast(10)
    val pts = Array(n) { i ->
        Offset(
            w * H(i, 1) + sin(t * 0.25f * (0.5f + H(i, 2)) + i) * 30f * u,
            h * H(i, 3) + cos(t * 0.22f * (0.5f + H(i, 4)) + i * 1.3f) * 30f * u,
        )
    }
    val maxD = 110f * u
    for (i in 0 until n) for (j in i + 1 until n) {
        val dx = pts[i].x - pts[j].x; val dy = pts[i].y - pts[j].y
        val d = sqrt(dx * dx + dy * dy)
        if (d < maxD) drawLine(c.p, pts[i], pts[j], 1f * u, alpha = 0.45f * (1 - d / maxD))
    }
    for (i in 0 until n) {
        val tw = 0.6f + 0.4f * sin(t * 1.7f + i)
        drawCircle(if (i % 5 == 0) c.s else c.p, (1.6f + 1.4f * H(i, 6)) * u, pts[i], alpha = tw)
        if (i % 5 == 0) drawCircle(Brush.radialGradient(listOf(c.s.copy(alpha = 0.35f * tw), Color.Transparent), pts[i], 12f * u), 12f * u, pts[i])
    }
}

private fun DrawScope.lava(c: Pal, t: Float, u: Float) {
    val w = size.width; val h = size.height
    for (i in 0 until 7) {
        val cy = h * (0.5f + 0.46f * sin(t * 0.13f * (0.6f + H(i, 1)) + i * 1.7f))
        val cx = w * (0.15f + 0.7f * H(i, 2)) + sin(t * 0.3f + i) * 26f * u
        val r = w * (0.16f + 0.16f * H(i, 3)) * (1f + 0.08f * sin(t * 0.9f + i))
        val col = if (i % 2 == 0) c.p else c.s
        drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.50f * c.glowA), col.copy(alpha = 0.18f), Color.Transparent), Offset(cx, cy), r), r, Offset(cx, cy))
    }
}

private fun DrawScope.scanlines(c: Pal, t: Float, u: Float) {
    val w = size.width; val h = size.height
    // marching pixel ghosts
    val px = 2.6f * u
    for (i in 0 until 5) {
        val x = wrap(t * 22f * u + i * 78f * u, w + 60f * u) - 40f * u
        val bob = if (fr(t * 2.2f + i * 0.5f) < 0.5f) 0f else px
        drawPixelGhost(Offset(x, h * 0.86f + bob), px, if (i % 2 == 0) c.p else c.s, c.b1, blink = fr(t / 3f + i * 0.21f) < 0.05f)
    }
    for (i in 0 until 24) { // floating pixel dust
        val y = wrap(H(i, 2) * h - t * 6f * u, h)
        drawRect(c.p, Offset(H(i, 1) * w, y), Size(px, px), alpha = 0.35f)
    }
    // CRT lines + rolling bright band + vignette
    var y = 0f
    while (y < h) { drawRect(Color.Black, Offset(0f, y), Size(w, 1.1f * u), alpha = if (c.dark) 0.22f else 0.06f); y += 3.2f * u }
    val band = wrap(t * 70f * u, h + 120f * u) - 60f * u
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, c.p.copy(alpha = 0.09f), Color.Transparent), startY = band, endY = band + 90f * u), Offset(0f, band), Size(w, 90f * u))
    drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = if (c.dark) 0.45f else 0.12f)), Offset(w / 2, h / 2), max(w, h) * 0.75f))
}

private fun DrawScope.leaves(c: Pal, t: Float, u: Float, k: Float) {
    val w = size.width; val h = size.height
    val cols = listOf(c.p, c.s, Color(0xFFFF9F43), mix(c.p, c.s, 0.5f))
    val n = (20 * k).toInt().coerceAtLeast(8)
    for (i in 0 until n) {
        val sp = (22f + 26f * H(i, 2)) * u
        val y = wrap(H(i, 1) * h + t * sp, h + 40f * u) - 20f * u
        val x = wrap(H(i, 3) * w + sin(t * 0.9f + i) * 40f * u + t * 12f * u, w + 20f * u) - 10f * u
        val rot = sin(t * (1f + H(i, 4)) + i) * 70f + i * 25f
        val L = (8f + 7f * H(i, 5)) * u
        val col = cols[i % cols.size]
        rotate(rot, Offset(x, y)) {
            val leaf = Path().apply {
                moveTo(x, y - L)
                quadraticTo(x + L * 0.75f, y, x, y + L)
                quadraticTo(x - L * 0.75f, y, x, y - L)
                close()
            }
            drawPath(leaf, col.copy(alpha = 0.75f))
            drawLine(c.b1, Offset(x, y - L * 0.8f), Offset(x, y + L * 1.25f), 0.9f * u, alpha = 0.5f)
        }
    }
}

private fun DrawScope.planets(c: Pal, t: Float, u: Float, k: Float) {
    val w = size.width; val h = size.height
    for (i in 0 until (60 * k).toInt()) {
        val tw = 0.5f + 0.5f * sin(t * (0.6f + 1.8f * H(i, 5)) + i)
        drawCircle(c.o, (0.5f + 1.2f * H(i, 4)) * u, Offset(H(i, 1) * w, H(i, 2) * h), alpha = 0.3f + 0.5f * tw)
    }
    val pc = Offset(w * 0.74f, h * 0.74f)
    val r = w * 0.2f
    val tilt = -18f
    fun ring(start: Float) = rotate(tilt, pc) {
        drawArc(c.s, start, 180f, false, Offset(pc.x - r * 1.75f, pc.y - r * 0.42f), Size(r * 3.5f, r * 0.84f), alpha = 0.75f, style = Stroke(5f * u))
        drawArc(c.s, start, 180f, false, Offset(pc.x - r * 1.5f, pc.y - r * 0.33f), Size(r * 3f, r * 0.66f), alpha = 0.35f, style = Stroke(2.5f * u))
    }
    // moons behind
    val m1 = t * 0.35f; val m2 = t * 0.22f + 2f
    fun moonPos(a: Float, rx: Float, ry: Float) = Offset(pc.x + cos(a) * rx, pc.y + sin(a) * ry)
    if (sin(m1) < 0) drawCircle(c.o, 6f * u, moonPos(m1, r * 2.3f, r * 0.7f), alpha = 0.85f)
    if (sin(m2) < 0) drawCircle(c.p, 4f * u, moonPos(m2, r * 3f, r * 1f), alpha = 0.85f)
    ring(180f)
    drawCircle(Brush.radialGradient(listOf(mix(c.p, Color.White, 0.35f), c.p, mix(c.p, Color.Black, 0.55f)), Offset(pc.x - r * 0.35f, pc.y - r * 0.35f), r * 1.5f), r, pc)
    clipPath(Path().apply { addOval(Rect(pc, r)) }) {
        for (b in 0 until 4) {
            val y = pc.y - r + r * (0.35f + 0.45f * b) + sin(t * 0.3f + b) * 2f * u
            drawRect(mix(c.p, c.b1, 0.35f), Offset(pc.x - r, y), Size(2 * r, r * 0.12f), alpha = 0.45f)
        }
    }
    ring(0f)
    if (sin(m1) >= 0) drawCircle(c.o, 6f * u, moonPos(m1, r * 2.3f, r * 0.7f), alpha = 0.95f)
    if (sin(m2) >= 0) drawCircle(c.p, 4f * u, moonPos(m2, r * 3f, r * 1f), alpha = 0.95f)
}

private fun DrawScope.kites(c: Pal, t: Float, u: Float) {
    val w = size.width; val h = size.height
    // soft clouds
    for (i in 0 until 4) {
        val x = wrap(H(i, 1) * w + t * (5f + 3f * i) * u, w + 140f * u) - 70f * u
        val y = h * (0.10f + 0.18f * i)
        for (j in 0..2) drawOval(Color.White, Offset(x + j * 22f * u, y - (if (j == 1) 10f else 0f) * u), Size(46f * u, 26f * u), alpha = 0.75f)
    }
    val anchors = listOf(0.18f to 0.18f, 0.55f to 0.12f, 0.82f to 0.27f, 0.33f to 0.38f, 0.7f to 0.48f, 0.12f to 0.56f)
    anchors.forEachIndexed { i, (ax, ay) ->
        val x = w * ax + sin(t * 0.7f + i) * 18f * u
        val y = h * ay + cos(t * 0.9f + i * 1.3f) * 12f * u
        val col = c.ex[i % c.ex.size]
        val kw = (18f + 6f * H(i, 3)) * u; val kh = kw * 1.25f
        // string to the ground
        drawLine(c.o, Offset(x, y + kh), Offset(if (i % 2 == 0) w * 0.05f else w * 0.95f, h), 0.7f * u, alpha = 0.18f)
        rotate(sin(t * 1.3f + i) * 9f, Offset(x, y)) {
            val kite = Path().apply { moveTo(x, y - kh); lineTo(x + kw, y); lineTo(x, y + kh); lineTo(x - kw, y); close() }
            drawPath(kite, col)
            drawPath(Path().apply { moveTo(x, y - kh); lineTo(x + kw, y); lineTo(x, y); close() }, Color.White.copy(alpha = 0.25f))
            drawLine(c.o, Offset(x, y - kh), Offset(x, y + kh), 0.9f * u, alpha = 0.4f)
            drawLine(c.o, Offset(x - kw, y), Offset(x + kw, y), 0.9f * u, alpha = 0.4f)
            // tail
            for (j in 1..4) {
                val tx = x + sin(t * 3f + j + i) * 5f * u; val ty = y + kh + j * 8f * u
                drawPath(Path().apply { moveTo(tx, ty); lineTo(tx - 4f * u, ty - 3f * u); lineTo(tx - 4f * u, ty + 3f * u); close() }, col)
            }
        }
    }
}


/** Original matte relief: broad curved slabs with side faces and shallow edge lighting.
 * Six paths only; no particles, bitmaps, or heavy per-frame projection. */
private fun DrawScope.reliefScene(theme: ThemeV3, t: Float) {
    val w = size.width
    val h = size.height
    val drift = sin(t * 0.12f) * w * 0.018f + Tilt3D.x.floatValue * w * 0.014f
    val base = Color(theme.bg)
    val edge = Color(theme.primary)
    for (i in 0..5) {
        val x = w * (-0.60f + i * 0.28f) + drift * (i + 1f) / 6f
        val y = h * (0.38f + i * 0.075f)
        val path = Path().apply {
            moveTo(x, h * 1.1f)
            cubicTo(x + w * 0.03f, y + h * 0.23f, x + w * 0.21f, y, x + w * 0.54f, y)
            lineTo(w * 1.3f, y)
            lineTo(w * 1.3f, h * 1.1f)
            close()
        }
        translate(left = w * 0.012f, top = h * 0.009f) { drawPath(path, Color.Black.copy(alpha = 0.24f)) }
        val shade = mix(base, edge, 0.065f + i * 0.018f)
        drawPath(path, Brush.linearGradient(listOf(mix(shade, edge, 0.08f), shade, mix(shade, Color.Black, 0.20f)),
            start = Offset(x, y), end = Offset(w, h)))
        drawPath(path, edge.copy(alpha = 0.07f), style = Stroke(width = w * 0.002f))
    }
}
