package com.ghostsensei.drive.ui.v3

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

/*
 * "3D" family (Kanha, 3 Nov 2026 9:32 PM: "solar system rotate, sea beach, night stars — 3D wale, khud se hi banao").
 *
 * Every scene is drawn by our own code: perspective projection of 3D points, painter's-algorithm z-sorting,
 * shaded spheres (base colour → surface detail → light/terminator overlay → rim), depth fog and parallax.
 * No bitmaps, no textures, nothing downloaded. Heavy point clouds (stars, galaxy, globe land) are precomputed once
 * and drawn with one native drawPoints call per colour bucket from reused float buffers, so a frame allocates
 * almost nothing. [k] (0.2..1) scales particle counts (Calm / Premium / low-end); t is seconds, so the same t
 * always gives the same frame (Still mode = one frozen frame).
 */

// ───────────────────────────────────────────────── tilt (sensor, or drag on the picker preview)

/** Gentle parallax input, -1..1 on both axes. Written by the tilt sensor (Full motion only) or by dragging a 3D preview. */
object Tilt3D {
    const val KEY = "tilt3d"
    val x = mutableFloatStateOf(0f)
    val y = mutableFloatStateOf(0f)
    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled

    fun load(ctx: Context) {
        _enabled.value = ctx.getSharedPreferences(ThemeV3Prefs.FILE, Context.MODE_PRIVATE).getBoolean(KEY, true)
    }
    fun setEnabled(ctx: Context, on: Boolean) {
        _enabled.value = on
        ctx.getSharedPreferences(ThemeV3Prefs.FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
        if (!on) reset()
    }
    fun reset() { x.floatValue = 0f; y.floatValue = 0f }
    /** Drag on a preview: [dx]/[dy] are fractions of the card size. */
    fun drag(dx: Float, dy: Float) {
        x.floatValue = (x.floatValue + dx * 2.2f).coerceIn(-1f, 1f)
        y.floatValue = (y.floatValue + dy * 2.2f).coerceIn(-1f, 1f)
    }
    /** One easing step back to the middle (after a drag ends). */
    fun relax(f: Float = 0.08f) {
        if (abs(x.floatValue) > 0.002f) x.floatValue *= (1f - f) else if (x.floatValue != 0f) x.floatValue = 0f
        if (abs(y.floatValue) > 0.002f) y.floatValue *= (1f - f) else if (y.floatValue != 0f) y.floatValue = 0f
    }
}

/**
 * v2.9.15 tilt filter (Kanha 2:41 AM: "3D isse bhi theek karo"): pure and JVM-tested.
 * Gravity in m/s² → a gentle -1..1 parallax relative to how the phone is held: the "rest" baseline follows the hand
 * slowly (so holding the phone at any angle is centre), a dead-zone swallows hand tremor and sensor noise, and a
 * low-pass eases every move (no jitter). The sensor runs at game rate (~50 Hz) so the motion is fluid, not stepped.
 */
class TiltFilter(
    private val baselineFollow: Float = 0.006f,
    private val gain: Float = 2.4f,
    private val smooth: Float = 0.12f,
    private val deadZone: Float = 0.012f,
) {
    private var bx = Float.NaN
    private var by = Float.NaN
    var x = 0f; private set
    var y = 0f; private set

    /** One sensor reading (m/s²); returns the new (x, y). */
    fun step(ax: Float, ay: Float): Pair<Float, Float> {
        val gx = ax / 9.81f; val gy = ay / 9.81f
        if (bx.isNaN()) { bx = gx; by = gy }
        bx += (gx - bx) * baselineFollow; by += (gy - by) * baselineFollow
        val tx = dz((bx - gx) * gain).coerceIn(-1f, 1f)
        val ty = dz((gy - by) * gain).coerceIn(-1f, 1f)
        x += (tx - x) * smooth; y += (ty - y) * smooth
        if (abs(x) < 0.0005f) x = 0f
        if (abs(y) < 0.0005f) y = 0f
        return x to y
    }

    private fun dz(v: Float): Float = when {
        v > deadZone -> v - deadZone
        v < -deadZone -> v + deadZone
        else -> 0f
    }

    fun reset() { bx = Float.NaN; by = Float.NaN; x = 0f; y = 0f }
}

/**
 * Listens to gravity while [active] (3D theme + Full motion + tilt on + scene visible + app in front).
 * While a list scrolls the sensor keeps running but stops writing (the scene holds still, no redraws), so tilt never
 * snaps back to the middle every time scrolling starts. Unregistered the moment it is not needed (background, other
 * screen, battery saver, tilt off).
 */
@Composable
fun TiltSensorEffect(active: Boolean) {
    val ctx = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val lstate by lifecycle.currentStateFlow.collectAsState()
    val on = active && lstate.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    DisposableEffect(on) {
        val sm = if (on) ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager else null
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sm == null || sensor == null) {
            onDispose { }
        } else {
            val filter = TiltFilter()
            val l = object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) {
                    val (x, y) = filter.step(e.values[0], e.values[1])
                    if (BackdropGate.scrolling.value) return
                    if (abs(Tilt3D.x.floatValue - x) > 0.0008f) Tilt3D.x.floatValue = x
                    if (abs(Tilt3D.y.floatValue - y) > 0.0008f) Tilt3D.y.floatValue = y
                }
                override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
            }
            sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_GAME)
            onDispose { sm.unregisterListener(l); Tilt3D.reset() }
        }
    }
}

// ───────────────────────────────────────────────── shared 3D helpers

private fun hh(i: Int, s: Int) = BackdropMath.h(i, s)
private fun frc(v: Float) = v - floor(v)
private fun mx(a: Color, b: Color, t: Float) = BackdropMath.mix(a, b, t.coerceIn(0f, 1f))
private fun sstep(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
private fun gauss(i: Int, s: Int) = (hh(i, s) + hh(i, s + 101) + hh(i, s + 202) + hh(i, s + 303) - 2f) / 2f // bell-shaped, -1..1
private const val TAU = (2 * PI).toFloat()

/** 3D value noise (used for precompute and terrain). */
internal fun vnoise3(x: Float, y: Float, z: Float, s: Int): Float {
    val ix = floor(x).toInt(); val iy = floor(y).toInt(); val iz = floor(z).toInt()
    val fx = x - ix; val fy = y - iy; val fz = z - iz
    val ux = fx * fx * (3 - 2 * fx); val uy = fy * fy * (3 - 2 * fy); val uz = fz * fz * (3 - 2 * fz)
    val c000 = lat(ix, iy, iz, s); val c100 = lat(ix + 1, iy, iz, s); val c010 = lat(ix, iy + 1, iz, s); val c110 = lat(ix + 1, iy + 1, iz, s)
    val c001 = lat(ix, iy, iz + 1, s); val c101 = lat(ix + 1, iy, iz + 1, s); val c011 = lat(ix, iy + 1, iz + 1, s); val c111 = lat(ix + 1, iy + 1, iz + 1, s)
    val x00 = c000 + (c100 - c000) * ux; val x10 = c010 + (c110 - c010) * ux
    val x01 = c001 + (c101 - c001) * ux; val x11 = c011 + (c111 - c011) * ux
    val y0 = x00 + (x10 - x00) * uy; val y1 = x01 + (x11 - x01) * uy
    return y0 + (y1 - y0) * uz
}
private fun lat(x: Int, y: Int, z: Int, s: Int) = hh((x * 73856093) xor (y * 19349663) xor (z * 83492791), s)
internal fun fbm3(x: Float, y: Float, z: Float, s: Int): Float =
    vnoise3(x, y, z, s) * 0.55f + vnoise3(x * 2.1f, y * 2.1f, z * 2.1f, s + 7) * 0.30f + vnoise3(x * 4.3f, y * 4.3f, z * 4.3f, s + 13) * 0.15f

/** Perspective camera: orbit by yaw (around Y), pitch (looking down), pushed back by dist. y is up. No allocation. */
internal class Cam3 {
    var sinY = 0f; var cosY = 1f; var sinP = 0f; var cosP = 1f
    var dist = 10f; var f = 500f; var ox = 0f; var oy = 0f
    var sx = 0f; var sy = 0f; var depth = 0f; var scale = 0f
    /** Camera-space position of the last projected point (z away from the eye, relative to the target). */
    var cx = 0f; var cy = 0f; var cz = 0f
    fun set(yaw: Float, pitch: Float, dist: Float, f: Float, ox: Float, oy: Float) {
        sinY = sin(yaw); cosY = cos(yaw); sinP = sin(pitch); cosP = cos(pitch)
        this.dist = dist; this.f = f; this.ox = ox; this.oy = oy
    }
    fun p(x: Float, y: Float, z: Float): Boolean {
        val x1 = x * cosY - z * sinY
        val z1 = x * sinY + z * cosY
        val y2 = y * cosP + z1 * sinP
        val z2 = -y * sinP + z1 * cosP
        cx = x1; cy = y2; cz = z2
        depth = z2 + dist
        if (depth < 0.05f) return false
        scale = f / depth
        sx = ox + x1 * scale
        sy = oy - y2 * scale
        return true
    }
}

/** Reused point buffer → one native drawPoints call. */
internal class PointBatch(cap: Int) {
    val buf = FloatArray(cap * 2)
    var n = 0
    fun clear() { n = 0 }
    fun add(x: Float, y: Float) { if (n + 2 <= buf.size) { buf[n] = x; buf[n + 1] = y; n += 2 } }
}

private object Native3D {
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = android.graphics.Paint.Cap.ROUND
        style = android.graphics.Paint.Style.STROKE
    }
    val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.FILL_AND_STROKE; strokeWidth = 1.2f; strokeJoin = android.graphics.Paint.Join.ROUND
    }
    val path = android.graphics.Path()
    val batches = Array(10) { PointBatch(1800) }
    val cam = Cam3()
    val path2 = Path()
    val order = IntArray(32)
    val depth = FloatArray(32)
}

private fun DrawScope.flush(b: PointBatch, color: Color, sizePx: Float, alpha: Float = 1f) {
    if (b.n == 0 || alpha <= 0.01f) { b.clear(); return }
    drawIntoCanvas { c ->
        val p = Native3D.paint
        p.color = color.copy(alpha = (color.alpha * alpha).coerceIn(0f, 1f)).toArgb()
        p.strokeWidth = max(0.6f, sizePx)
        c.nativeCanvas.drawPoints(b.buf, 0, b.n, p)
    }
    b.clear()
}

/** Flat polygon (low-poly faces) through the reused native path — fill + 1 px edge so faces have no seams. */
private fun DrawScope.face(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, color: Color) {
    drawIntoCanvas { c ->
        val p = Native3D.path
        p.rewind(); p.moveTo(x0, y0); p.lineTo(x1, y1); p.lineTo(x2, y2); p.lineTo(x3, y3); p.close()
        Native3D.fill.color = color.toArgb()
        c.nativeCanvas.drawPath(p, Native3D.fill)
    }
}

private fun DrawScope.tri3(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, color: Color) {
    drawIntoCanvas { c ->
        val p = Native3D.path
        p.rewind(); p.moveTo(x0, y0); p.lineTo(x1, y1); p.lineTo(x2, y2); p.close()
        Native3D.fill.color = color.toArgb()
        c.nativeCanvas.drawPath(p, Native3D.fill)
    }
}

/** Sort n indices by Native3D.depth, far first (insertion sort, n ≤ 32, no allocation). */
private fun sortFarFirst(n: Int) {
    val o = Native3D.order; val d = Native3D.depth
    for (i in 0 until n) o[i] = i
    for (i in 1 until n) {
        val v = o[i]; var j = i - 1
        while (j >= 0 && d[o[j]] < d[v]) { o[j + 1] = o[j]; j-- }
        o[j + 1] = v
    }
}

/**
 * Light on a sphere already painted by the caller (base + surface detail): soft terminator from the light direction
 * (lx, ly in screen space; lz > 0 = light from behind → crescent), a specular glint and an optional atmosphere rim.
 */
private fun DrawScope.sphereLight(c: Offset, r: Float, lx: Float, ly: Float, lz: Float, atmo: Color = Color.Transparent, night: Color = Color.Black, spec: Float = 0.35f) {
    val lit = ((1f - lz) * 0.5f).coerceIn(0f, 1f)
    val hc = Offset(c.x + lx * r * 0.9f, c.y + ly * r * 0.9f)
    val rad = r * (0.75f + 1.35f * lit)
    drawCircle(
        Brush.radialGradient(
            0f to Color.Transparent, 0.45f to night.copy(alpha = 0.12f), 0.78f to night.copy(alpha = 0.62f), 1f to night.copy(alpha = 0.94f),
            center = hc, radius = rad,
        ),
        r, c,
    )
    if (spec > 0f && lit > 0.25f) {
        val sc = Offset(c.x + lx * r * 0.42f, c.y + ly * r * 0.42f)
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = spec * lit), Color.Transparent), center = sc, radius = r * 0.5f), r * 0.5f, sc)
    }
    if (atmo.alpha > 0f) {
        drawCircle(atmo.copy(alpha = 0.45f * atmo.alpha), r, c, style = Stroke(max(1f, r * 0.06f)))
        drawCircle(Brush.radialGradient(0.80f to Color.Transparent, 0.9f to atmo.copy(alpha = 0.30f * atmo.alpha), 1f to Color.Transparent, center = c, radius = r * 1.22f), r * 1.22f, c)
    }
}

/** Far background stars with twinkle and a little parallax (shared by the space scenes). */
private fun DrawScope.starDust(t: Float, k: Float, seed: Int, col: Color, n0: Int, px: Float, py: Float) {
    val w = size.width; val h = size.height; val u = w / 360f
    val n = (n0 * k).toInt()
    val b0 = Native3D.batches[0]; val b1 = Native3D.batches[1]; val b2 = Native3D.batches[2]
    for (i in 0 until n) {
        val dl = 0.3f + 0.7f * hh(i, seed + 3)
        val x = BackdropMath.wrap(hh(i, seed) * w - px * 14f * u * dl, w)
        val y = BackdropMath.wrap(hh(i, seed + 1) * h - py * 14f * u * dl, h)
        val tw = 0.5f + 0.5f * sin(t * (0.7f + 2.3f * hh(i, seed + 4)) + i * 1.7f)
        val sz = hh(i, seed + 2)
        val b = when { sz > 0.93f -> b2; sz > 0.65f -> b1; else -> b0 }
        if (tw > 0.18f || sz > 0.93f) b.add(x, y)
    }
    flush(b0, col, 1.0f * u, 0.55f)
    flush(b1, col, 1.6f * u, 0.75f)
    flush(b2, mx(col, Color(0xFFFFE9C4), 0.3f), 2.4f * u, 0.95f)
}

/** Four-point star glint. */
private fun DrawScope.sparkle(c: Offset, len: Float, col: Color, a: Float) {
    if (a <= 0.02f || len <= 0.5f) return
    drawLine(col.copy(alpha = a), Offset(c.x - len, c.y), Offset(c.x + len, c.y), max(1f, len * 0.08f), StrokeCap.Round)
    drawLine(col.copy(alpha = a), Offset(c.x, c.y - len), Offset(c.x, c.y + len), max(1f, len * 0.08f), StrokeCap.Round)
    drawCircle(Brush.radialGradient(listOf(col.copy(alpha = a), Color.Transparent), center = c, radius = len * 0.45f), len * 0.45f, c)
}

private fun ThemeV3.ex(i: Int, fallback: Long): Color = Color(extra.getOrElse(i) { fallback })

// ───────────────────────────────────────────────── code-painted textures (made once at runtime, never shipped)

/**
 * Small textures painted by our own noise code the first time a 3D theme is shown (a background thread, ~0.1–0.3 s
 * once; nothing is shipped in the APK): an equirectangular globe map + cloud map, a face-on spiral galaxy, a Milky Way
 * band, a nebula cloud and a film-grain tile. Until they are ready the scenes draw their vector fallback.
 * Memory: ≈ 1.1 MB for the textures + ≈ 0.6 MB for the globe's per-pixel tables (only once a 3D theme is used).
 */
internal object Tex3D {
    const val EW = 384; const val EH = 192
    @Volatile var earth: IntArray? = null      // ARGB colour map
    @Volatile var earthCity: ByteArray? = null // city-light intensity 0..255 (night side)
    @Volatile var earthOcean: ByteArray? = null // 1 = ocean (gets the sun's glint)
    @Volatile var cloud: ByteArray? = null      // cloud alpha 0..255
    @Volatile var galaxy: android.graphics.Bitmap? = null
    @Volatile var milky: android.graphics.Bitmap? = null
    @Volatile var nebula: android.graphics.Bitmap? = null
    @Volatile var grain: android.graphics.Bitmap? = null
    @Volatile private var started = false
    val ready: Boolean get() = grain != null

    fun prepareAsync() {
        if (started) return
        started = true
        Thread({ runCatching { build() } }, "ghost-tex3d").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }
    /** Blocking (tests / screenshots). */
    @Synchronized fun prepareNow() { if (!ready) { started = true; build() } }

    private fun argb(a: Int, r: Int, g: Int, b: Int) = (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    private fun lerpI(a: Int, b: Int, t: Float) = (a + (b - a) * t.coerceIn(0f, 1f)).toInt()
    private fun mixRgb(c1: Int, c2: Int, t: Float) = argb(255, lerpI((c1 shr 16) and 255, (c2 shr 16) and 255, t), lerpI((c1 shr 8) and 255, (c2 shr 8) and 255, t), lerpI(c1 and 255, c2 and 255, t))

    @Synchronized private fun build() {
        if (grain != null) return
        // globe: colour, ocean mask, cities, clouds
        val e = IntArray(EW * EH); val city = ByteArray(EW * EH); val oc = ByteArray(EW * EH); val cl = ByteArray(EW * EH)
        for (v in 0 until EH) {
            val lat = (0.5f - (v + 0.5f) / EH) * PI.toFloat()
            val cl0 = cos(lat); val sl = sin(lat)
            for (u in 0 until EW) {
                val lon = ((u + 0.5f) / EW) * TAU - PI.toFloat()
                val x = cl0 * sin(lon); val y = sl; val z = cl0 * cos(lon)
                val n = fbm3(x * 1.9f + 3f, y * 1.9f, z * 1.9f, 701)
                val fine = vnoise3(x * 9f, y * 9f, z * 9f, 705)
                val i = v * EW + u
                val alat = abs(lat) / (PI.toFloat() / 2)
                if (n < 0.53f && alat < 0.9f) {
                    val shallow = sstep(0.45f, 0.53f, n)
                    var c = mixRgb(0xFF06306B.toInt(), 0xFF0E5FA8.toInt(), 0.4f + 0.5f * fine)
                    c = mixRgb(c, 0xFF2FB3C9.toInt(), shallow * 0.85f)
                    e[i] = c; oc[i] = 1
                } else {
                    val elev = sstep(0.53f, 0.78f, n)
                    val moist = vnoise3(x * 3f + 7f, y * 3f, z * 3f, 702)
                    var c = when {
                        alat > 0.86f -> mixRgb(0xFFDDE8F2.toInt(), 0xFFFFFFFF.toInt(), fine)
                        alat < 0.42f && moist > 0.58f -> mixRgb(0xFFD8B26A.toInt(), 0xFFE9CF94.toInt(), fine)
                        alat > 0.65f -> mixRgb(0xFF5E7A55.toInt(), 0xFF8C9A7A.toInt(), fine)
                        else -> mixRgb(0xFF2F7D3A.toInt(), 0xFF5FA34E.toInt(), fine * 0.8f + moist * 0.3f)
                    }
                    if (alat <= 0.86f) {
                        c = mixRgb(c, 0xFF7A6448.toInt(), sstep(0.35f, 0.75f, elev))
                        c = mixRgb(c, 0xFFF4F6FA.toInt(), sstep(0.78f, 0.95f, elev + fine * 0.15f))
                    }
                    e[i] = c
                    if (alat < 0.8f && !(alat < 0.42f && moist > 0.58f)) {
                        val cn = vnoise3(x * 22f, y * 22f, z * 22f, 706)
                        if (cn > 0.68f) city[i] = (((cn - 0.68f) / 0.32f) * 255).toInt().coerceIn(0, 255).toByte()
                    }
                }
                val cn = fbm3(x * 2.4f + 11f, y * 5.0f, z * 2.4f, 703) + 0.18f * vnoise3(x * 8f, y * 14f, z * 8f, 704)
                cl[i] = (sstep(0.52f, 0.78f, cn) * 235).toInt().toByte()
            }
        }
        earth = e; earthCity = city; earthOcean = oc; cloud = cl

        // face-on spiral galaxy, 256 × 256
        val G = 256
        val gp = IntArray(G * G)
        for (j in 0 until G) for (i in 0 until G) {
            val x = (i + 0.5f) / G * 2f - 1f; val y = (j + 0.5f) / G * 2f - 1f
            val r = sqrt(x * x + y * y)
            if (r > 1f) continue
            val th = kotlin.math.atan2(y, x)
            val ph = th - kotlin.math.ln(r + 0.05f) * 2.6f
            val arm = (0.5f + 0.5f * cos(2f * ph)).pow(3f)
            val dust = (0.5f + 0.5f * cos(2f * ph + 0.55f)).pow(6f)
            val nz = vnoise3(x * 6f, y * 6f, 0.3f, 610) * 0.6f + vnoise3(x * 16f, y * 16f, 0.7f, 611) * 0.4f
            var dens = exp(-r * 3.4f) * 1.3f + arm * exp(-r * 1.7f) * (0.45f + 0.9f * nz)
            dens *= (1f - 0.75f * dust * sstep(0.12f, 0.3f, r) * nz)
            dens *= (1f - sstep(0.82f, 1f, r))
            val core = exp(-r * r * 70f)
            var c = mixRgb(0xFFFFE2AA.toInt(), 0xFF9FB8FF.toInt(), sstep(0.06f, 0.55f, r))
            if (arm > 0.8f && vnoise3(x * 30f, y * 30f, 0.1f, 612) > 0.8f && r > 0.2f && r < 0.75f) c = mixRgb(c, 0xFFFF7AC8.toInt(), 0.55f)
            c = mixRgb(c, 0xFFFFFFFF.toInt(), core)
            val a = ((dens * 1.25f + core) * 255).toInt()
            gp[j * G + i] = (a.coerceIn(0, 255) shl 24) or (c and 0xFFFFFF)
        }
        galaxy = android.graphics.Bitmap.createBitmap(gp, G, G, android.graphics.Bitmap.Config.ARGB_8888)

        // Milky Way band, 384 × 96
        val MW = 384; val MH = 96
        val mp = IntArray(MW * MH)
        for (j in 0 until MH) for (i in 0 until MW) {
            val yy = (j + 0.5f) / MH * 2f - 1f
            val xx = i / MW.toFloat()
            val lane = yy - 0.12f * sin(xx * 9f) - 0.05f
            val n = vnoise3(xx * 14f, yy * 3f, 0.2f, 620) * 0.6f + vnoise3(xx * 40f, yy * 9f, 0.5f, 621) * 0.4f
            var d = exp(-yy * yy * 3.2f) * (0.35f + 0.9f * n)
            d *= 1f - 0.45f * exp(-lane * lane * 25f) * (0.4f + 0.6f * sstep(0.3f, 0.75f, vnoise3(xx * 20f, yy * 4f, 0.9f, 622)))
            d *= sstep(0f, 0.12f, xx) * sstep(1f, 0.88f, xx)
            val c = mixRgb(0xFFBFC8FF.toInt(), 0xFFFFD9B8.toInt(), vnoise3(xx * 6f, yy * 2f, 0.4f, 623))
            mp[j * MW + i] = ((d * 200).toInt().coerceIn(0, 255) shl 24) or (c and 0xFFFFFF)
            if (hh(j * MW + i, 624) > 0.992f) mp[j * MW + i] = argb((150 + 100 * d).toInt(), 255, 250, 240)
        }
        milky = android.graphics.Bitmap.createBitmap(mp, MW, MH, android.graphics.Bitmap.Config.ARGB_8888)

        // nebula, 128 × 128 (two-tone gas)
        val NB = 128
        val np = IntArray(NB * NB)
        for (j in 0 until NB) for (i in 0 until NB) {
            val x = (i + 0.5f) / NB * 2f - 1f; val y = (j + 0.5f) / NB * 2f - 1f
            val r = sqrt(x * x + y * y)
            val n = fbm3(x * 2.2f, y * 2.2f, 0.5f, 630)
            val a = sstep(0.42f, 0.8f, n) * (1f - sstep(0.55f, 1f, r))
            val c = mixRgb(0xFF7B4DFF.toInt(), 0xFF35D0E8.toInt(), vnoise3(x * 2f, y * 2f, 1.5f, 631))
            np[j * NB + i] = ((a * 255).toInt() shl 24) or (c and 0xFFFFFF)
        }
        nebula = android.graphics.Bitmap.createBitmap(np, NB, NB, android.graphics.Bitmap.Config.ARGB_8888)

        // film grain tile, 128 × 128
        val gr = IntArray(128 * 128) { i -> val v = hh(i, 640); if (v > 0.5f) argb(((v - 0.5f) * 2f * 255).toInt(), 255, 255, 255) else argb(((0.5f - v) * 2f * 255).toInt(), 0, 0, 0) }
        grain = android.graphics.Bitmap.createBitmap(gr, 128, 128, android.graphics.Bitmap.Config.ARGB_8888)
    }
}

private object TexDraw {
    val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG)
    val dst = android.graphics.RectF()
    val grainPaint = android.graphics.Paint()
    var grainShader: android.graphics.BitmapShader? = null
    val m = android.graphics.Matrix()
}

/** Draws [bmp] into the rect (l, t, r, b) after the canvas transform set up in [block]. */
private inline fun DrawScope.texDraw(bmp: android.graphics.Bitmap, alpha: Float, crossinline block: (android.graphics.Canvas) -> Unit, l: Float, t: Float, r: Float, b: Float) {
    drawIntoCanvas { c ->
        val nc = c.nativeCanvas
        nc.save()
        block(nc)
        TexDraw.paint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
        TexDraw.dst.set(l, t, r, b)
        nc.drawBitmap(bmp, null, TexDraw.dst, TexDraw.paint)
        nc.restore()
    }
}

/** Anime-wallpaper finish for every 3D scene: soft vignette + subtle moving film grain. */
private fun DrawScope.finish3D(t: Float, strength: Float = 1f) {
    val w = size.width; val h = size.height
    drawRect(Brush.radialGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.34f * strength), center = Offset(w * 0.5f, h * 0.42f), radius = h * 0.75f))
    val g = Tex3D.grain ?: return
    drawIntoCanvas { c ->
        val sh = TexDraw.grainShader ?: android.graphics.BitmapShader(g, android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.REPEAT).also { TexDraw.grainShader = it; TexDraw.grainPaint.shader = it }
        val fr = floor(t * 24f).toInt()
        TexDraw.m.setTranslate(hh(fr, 650) * 128f, hh(fr, 651) * 128f)
        sh.setLocalMatrix(TexDraw.m)
        TexDraw.grainPaint.alpha = (0.06f * strength * 255).toInt()
        c.nativeCanvas.drawRect(0f, 0f, w, h, TexDraw.grainPaint)
    }
}

/** A gentle lens flare along the line from a bright light through the screen centre. */
private fun DrawScope.lensFlare(src: Offset, col: Color, a: Float) {
    val c = Offset(size.width / 2, size.height * 0.45f)
    val dx = c.x - src.x; val dy = c.y - src.y
    val u = size.width / 360f
    val steps = floatArrayOf(0.45f, 0.8f, 1.25f, 1.6f)
    val rads = floatArrayOf(10f, 22f, 7f, 34f)
    for (i in steps.indices) {
        val p = Offset(src.x + dx * steps[i] * 2f, src.y + dy * steps[i] * 2f)
        val r = rads[i] * u
        drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.10f * a), col.copy(alpha = 0.04f * a), Color.Transparent), center = p, radius = r), r, p)
    }
    drawCircle(col.copy(alpha = 0.10f * a), 16f * u, Offset(src.x + dx * 1.1f, src.y + dy * 1.1f), style = Stroke(1.2f * u))
}

/** Light dust motes / pollen floating in the light. */
private fun DrawScope.motes(t: Float, k: Float, col: Color, top: Float, bottom: Float, n0: Int = 26) {
    val w = size.width; val u = w / 360f
    for (i in 0 until (n0 * k).toInt().coerceAtLeast(8)) {
        val x = BackdropMath.wrap(hh(i, 660) * w + t * (3f + 5f * hh(i, 661)) * u + sin(t * 0.6f + i) * 8f * u, w)
        val y = top + (bottom - top) * BackdropMath.wrap(hh(i, 662) - t * 0.008f * (1f + hh(i, 663)), 1f)
        val a = 0.35f + 0.35f * sin(t * 1.3f + i * 2f)
        val r = (1.2f + 2.6f * hh(i, 664)) * u
        drawCircle(Brush.radialGradient(listOf(col.copy(alpha = a), Color.Transparent), center = Offset(x, y), radius = r * 2.2f), r * 2.2f, Offset(x, y))
    }
}

// ───────────────────────────────────────────────── 1. Solar system

private class Body(val orbit: Float, val r: Float, val speed: Float, val phase: Float, val incl: Float, val col: Long, val col2: Long, val kind: Int)

private val SOLAR_BODIES = arrayOf(
    Body(1.75f, 0.085f, 0.95f, 0.3f, 0.04f, 0xFF9E978E, 0xFFC9C2B8, 0),   // small rocky world, craters
    Body(2.35f, 0.15f, 0.70f, 2.1f, -0.02f, 0xFFE8C98A, 0xFFF8EACB, 1),  // hazy cream world
    Body(3.05f, 0.16f, 0.55f, 4.0f, 0.0f, 0xFF2B6CB0, 0xFF6FB6F0, 2),    // blue world: land, clouds, moon
    Body(3.75f, 0.12f, 0.44f, 5.4f, 0.03f, 0xFFC1502E, 0xFFEC9A6A, 3),   // red world, polar cap
    Body(5.15f, 0.42f, 0.24f, 1.2f, -0.015f, 0xFFD9A066, 0xFFF6E7CE, 4), // banded giant + storm
    Body(6.55f, 0.35f, 0.17f, 3.1f, 0.025f, 0xFFE3C98B, 0xFFFAF0D2, 5),  // ringed giant
    Body(7.75f, 0.24f, 0.12f, 5.0f, -0.01f, 0xFF8FE3E8, 0xFFD6FAFB, 6),  // ice giant, faint upright ring
    Body(8.75f, 0.23f, 0.10f, 0.6f, 0.02f, 0xFF3D63E0, 0xFF8FB0FF, 7),   // deep blue, dark spot
)

private fun bodyPos(b: Body, t: Float, out: FloatArray) {
    val a = b.phase + t * b.speed * 0.55f
    out[0] = b.orbit * cos(a); out[2] = b.orbit * 0.96f * sin(a); out[1] = b.orbit * b.incl * sin(a + 1f)
}
private val POS = FloatArray(3)

internal fun DrawScope.solarScene(theme: ThemeV3, t: Float, k: Float) {
    val w = size.width; val h = size.height; val u = w / 360f
    val tx = Tilt3D.x.floatValue; val ty = Tilt3D.y.floatValue
    // nebula haze + stars
    val n1 = Offset(w * 0.85f, h * 0.12f); val n2 = Offset(w * 0.08f, h * 0.72f)
    drawCircle(Brush.radialGradient(listOf(Color(theme.secondary).copy(alpha = 0.13f), Color.Transparent), center = n1, radius = w * 0.75f), w * 0.75f, n1)
    drawCircle(Brush.radialGradient(listOf(Color(0xFFB05BFF).copy(alpha = 0.10f), Color.Transparent), center = n2, radius = w * 0.85f), w * 0.85f, n2)
    Tex3D.prepareAsync()
    Tex3D.nebula?.let { nb -> texDraw(nb, 0.55f, { }, w * 0.25f, -h * 0.05f, w * 1.35f, h * 0.45f); texDraw(nb, 0.35f, { }, -w * 0.45f, h * 0.48f, w * 0.65f, h * 0.98f) }
    starDust(t, k, 51, Color(0xFFE9EEFF), 260, tx, ty)

    val cam = Native3D.cam
    val yaw = t * 0.045f + tx * 0.35f
    val pitch = 0.42f + 0.06f * sin(t * 0.05f) + ty * 0.14f
    val dist = 13.5f
    cam.set(yaw, pitch, dist, w * 0.66f * dist / 9.0f, w * 0.5f, h * 0.56f)

    drawOrbits(theme, cam, near = false, u = u)
    // asteroid belt between the 4th and 5th worlds
    val belt = Native3D.batches[3]; val beltB = Native3D.batches[4]
    val nb = (200 * k).toInt()
    for (i in 0 until nb) {
        val rr = 4.35f + 0.38f * gauss(i, 61)
        val a = hh(i, 62) * TAU + t * 0.66f / rr
        val y = 0.07f * gauss(i, 63)
        if (cam.p(rr * cos(a), y, rr * sin(a))) { if (hh(i, 64) > 0.8f) beltB.add(cam.sx, cam.sy) else belt.add(cam.sx, cam.sy) }
    }
    flush(belt, Color(0xFFB9A88F), 1.3f * u, 0.6f)
    flush(beltB, Color(0xFFE6D6BC), 2.1f * u, 0.8f)

    // bodies, z-sorted far → near (index n = the sun)
    val n = SOLAR_BODIES.size
    for (i in 0 until n) { bodyPos(SOLAR_BODIES[i], t, POS); cam.p(POS[0], POS[1], POS[2]); Native3D.depth[i] = cam.depth }
    cam.p(0f, 0f, 0f); Native3D.depth[n] = cam.depth
    sortFarFirst(n + 1)
    for (o in 0..n) {
        val i = Native3D.order[o]
        if (i == n) { drawSun(theme, cam, 1.05f, t, u, k); continue }
        val b = SOLAR_BODIES[i]
        bodyPos(b, t, POS)
        val x = POS[0]; val y = POS[1]; val z = POS[2]
        if (!cam.p(x, y, z)) continue
        val c = Offset(cam.sx, cam.sy); val r = b.r * 1.9f * cam.scale
        // light: from the planet towards the sun (the sun sits at the camera-space origin)
        var lx = -cam.cx; var ly = -cam.cy; var lz = -cam.cz
        val ll = sqrt(lx * lx + ly * ly + lz * lz).coerceAtLeast(1e-3f); lx /= ll; ly /= ll; lz /= ll
        // its moon (blue world): behind or in front of the planet, correctly ordered
        var mcx = 0f; var mcy = 0f; var mr = 0f; var moonFront = false
        if (b.kind == 2) {
            val ma = t * 1.9f
            val pd = cam.depth
            if (cam.p(x + 0.52f * cos(ma), y + 0.08f * sin(ma), z + 0.52f * sin(ma))) {
                mcx = cam.sx; mcy = cam.sy; mr = 0.08f * cam.scale; moonFront = cam.depth < pd
                if (!moonFront) { drawCircle(Color(0xFFCFCBC4), mr, Offset(mcx, mcy)); sphereLight(Offset(mcx, mcy), mr, lx, -ly, lz, spec = 0.1f) }
            }
        }
        drawPlanet(b, c, r, lx, -ly, lz, t, i)
        if (mr > 0f && moonFront) { drawCircle(Color(0xFFCFCBC4), mr, Offset(mcx, mcy)); sphereLight(Offset(mcx, mcy), mr, lx, -ly, lz, spec = 0.1f) }
    }
    drawOrbits(theme, cam, near = true, u = u)
    // a comet on a long ellipse; its tail always points away from the sun
    val ca = t * 0.09f + 2.0f
    val ce = 0.8f
    val rr = 6.8f * (1 - ce * ce) / (1 + ce * cos(ca))
    if (cam.p(rr * cos(ca) - 1.0f, 0.9f * sin(ca * 0.5f), rr * sin(ca) * 0.85f)) {
        val hx = cam.sx; val hy = cam.sy; val sc = cam.scale
        val len = (0.8f + 2.6f / (rr + 0.4f)) * sc * 0.55f
        val dx = cam.cx; val dy = -cam.cy; val dl = sqrt(dx * dx + dy * dy).coerceAtLeast(1e-3f)
        val ex = hx + dx / dl * len; val ey = hy + dy / dl * len
        drawLine(Brush.linearGradient(listOf(Color(0xFFBFEFFF).copy(alpha = 0.8f), Color.Transparent), start = Offset(hx, hy), end = Offset(ex, ey)), Offset(hx, hy), Offset(ex, ey), 3.4f * u, StrokeCap.Round)
        val e2x = ex - dy / dl * len * 0.18f; val e2y = ey + dx / dl * len * 0.18f
        drawLine(Brush.linearGradient(listOf(Color(0xFFFFF3C4).copy(alpha = 0.5f), Color.Transparent), start = Offset(hx, hy), end = Offset(e2x, e2y)), Offset(hx, hy), Offset(e2x, e2y), 1.6f * u, StrokeCap.Round)
        drawCircle(Brush.radialGradient(listOf(Color.White, Color(0x00BFEFFF)), center = Offset(hx, hy), radius = 4.5f * u), 4.5f * u, Offset(hx, hy))
    }
    finish3D(t)
}

private fun DrawScope.drawOrbits(theme: ThemeV3, cam: Cam3, near: Boolean, u: Float) {
    val col = Color(theme.onBg).copy(alpha = if (near) 0.17f else 0.10f)
    val seg = 72
    for (b in SOLAR_BODIES) {
        var px = 0f; var py = 0f; var pv = false
        for (s in 0..seg) {
            val a = s * TAU / seg
            val ok = cam.p(b.orbit * cos(a), b.orbit * b.incl * sin(a + 1f), b.orbit * 0.96f * sin(a))
            if (ok && pv && (cam.cz < 0f) == near) drawLine(col, Offset(px, py), Offset(cam.sx, cam.sy), 0.9f * u)
            px = cam.sx; py = cam.sy; pv = ok
        }
    }
}

private fun DrawScope.drawSun(theme: ThemeV3, cam: Cam3, R: Float, t: Float, u: Float, k: Float) {
    cam.p(0f, 0f, 0f)
    val c = Offset(cam.sx, cam.sy); val r = R * cam.scale
    val gold = Color(theme.primary)
    val pulse = 1f + 0.03f * sin(t * 1.3f)
    drawCircle(Brush.radialGradient(listOf(gold.copy(alpha = 0.32f), gold.copy(alpha = 0.10f), Color.Transparent), center = c, radius = r * 4.2f * pulse), r * 4.2f * pulse, c)
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF4D6).copy(alpha = 0.55f), Color(0xFFFFB347).copy(alpha = 0.25f), Color.Transparent), center = c, radius = r * 1.9f), r * 1.9f, c)
    for (i in 0 until 14) { // soft rays
        val a = i * TAU / 14 + t * 0.05f + 0.3f * hh(i, 71)
        val l = r * (1.6f + 0.9f * (0.5f + 0.5f * sin(t * (0.8f + hh(i, 72)) + i)))
        val e = Offset(c.x + cos(a) * l, c.y + sin(a) * l)
        drawLine(Brush.linearGradient(listOf(Color(0xFFFFE7A8).copy(alpha = 0.35f), Color.Transparent), start = c, end = e), Offset(c.x + cos(a) * r * 0.9f, c.y + sin(a) * r * 0.9f), e, r * 0.07f, StrokeCap.Round)
    }
    drawCircle(Brush.radialGradient(0f to Color(0xFFFFFFF2), 0.45f to Color(0xFFFFE27A), 0.85f to Color(0xFFFFA233), 1f to Color(0xFFF2711C), center = c, radius = r), r, c)
    // granulation + sunspots turning with the sphere
    val bg = Native3D.batches[5]; val bd = Native3D.batches[6]
    val ng = (110 * k).toInt().coerceAtLeast(40)
    for (i in 0 until ng) {
        val la = (hh(i, 81) * 2f - 1f) * 1.3f
        val lo = hh(i, 82) * TAU + t * 0.12f
        val nx = cos(la) * sin(lo); val nz = cos(la) * cos(lo); val ny = sin(la)
        if (nz > 0.15f) { val sx = c.x + nx * r * 0.97f; val sy = c.y - ny * r * 0.97f; if (hh(i, 83) > 0.9f) bd.add(sx, sy) else bg.add(sx, sy) }
    }
    flush(bg, Color(0xFFFFF6C8), r * 0.07f, 0.45f)
    flush(bd, Color(0xFFB4561A), r * 0.09f, 0.55f)
    for (i in 0..2) { // prominences on the rim
        val a = i * 2.1f + t * 0.07f
        val q = 0.5f + 0.5f * sin(t * 0.6f + i * 2f)
        val pc = Offset(c.x + cos(a) * r, c.y + sin(a) * r)
        drawArc(Color(0xFFFF6A3D).copy(alpha = 0.55f * q), a * 57.3f + 90f, 180f, false, Offset(pc.x - r * 0.18f, pc.y - r * 0.18f), Size(r * 0.36f, r * 0.36f), style = Stroke(r * 0.035f, cap = StrokeCap.Round))
    }
    drawCircle(Color(0xFFFFE9B0).copy(alpha = 0.6f), r, c, style = Stroke(max(1f, r * 0.03f)))
}

private fun DrawScope.chord(c: Offset, r: Float, fy: Float, col: Color, thick: Float) {
    val yy = c.y + fy * r
    val hw = sqrt((r * r - (yy - c.y) * (yy - c.y)).coerceAtLeast(0f))
    if (hw > 0.5f) drawLine(col, Offset(c.x - hw, yy), Offset(c.x + hw, yy), thick)
}

private fun DrawScope.drawPlanet(b: Body, c: Offset, r: Float, lx: Float, ly: Float, lz: Float, t: Float, idx: Int) {
    if (r < 0.6f) return
    val base = Color(b.col); val c2 = Color(b.col2)
    val ringed = b.kind == 5 || b.kind == 6
    val ringTilt = if (b.kind == 6) 78f else -16f
    if (ringed) ring(b, c, r, ringTilt, 0.33f, back = true)
    drawCircle(Brush.radialGradient(listOf(c2, base), center = Offset(c.x + lx * r * 0.4f, c.y + ly * r * 0.4f), radius = r * 1.3f), r, c)
    when (b.kind) {
        0 -> for (i in 0 until 7) { // craters with lit rims
            val a = hh(i, 90 + idx) * TAU + t * 0.2f; val d = hh(i, 91 + idx) * 0.7f
            val cc = Offset(c.x + cos(a) * r * d, c.y + sin(a) * r * d * 0.8f)
            val cr = r * (0.10f + 0.12f * hh(i, 92))
            drawCircle(Color(0xFF5E5850).copy(alpha = 0.6f), cr, cc)
            drawCircle(Color(0xFFE6E0D6).copy(alpha = 0.45f), cr, cc, style = Stroke(max(0.6f, cr * 0.25f)))
        }
        1 -> for (i in 0..3) chord(c, r, (i - 1.5f) * 0.45f + sin(t * 0.3f + i) * 0.05f, Color(0xFFFFF3D9).copy(alpha = 0.35f), r * 0.18f)
        2 -> { // land masses + clouds on a spinning sphere
            for (i in 0 until 26) {
                val la = (hh(i, 94) * 2 - 1) * 1.1f; val lo = hh(i, 95) * TAU + t * 0.8f
                val nz = cos(la) * cos(lo); if (nz < 0.1f) continue
                val cc = Offset(c.x + cos(la) * sin(lo) * r * 0.95f, c.y - sin(la) * r * 0.95f)
                drawCircle(Color(if (i % 5 == 0) 0xFFD9C27A else 0xFF4FA35A).copy(alpha = 0.9f), r * (0.12f + 0.12f * hh(i, 96)) * (0.5f + 0.5f * nz), cc)
            }
            for (i in 0 until 14) {
                val la = (hh(i, 97) * 2 - 1) * 1.2f; val lo = hh(i, 98) * TAU + t * 1.05f
                val nz = cos(la) * cos(lo); if (nz < 0.1f) continue
                val cc = Offset(c.x + cos(la) * sin(lo) * r * 0.95f, c.y - sin(la) * r * 0.95f)
                drawOval(Color.White.copy(alpha = 0.7f), Offset(cc.x - r * 0.22f * nz, cc.y - r * 0.05f), Size(r * 0.44f * nz, r * 0.10f))
            }
            drawArc(Color.White.copy(alpha = 0.85f), 200f, 140f, true, Offset(c.x - r * 0.6f, c.y - r * 1.02f), Size(r * 1.2f, r * 0.5f))
        }
        3 -> {
            drawArc(Color(0xFFF7F1EA), 200f, 140f, true, Offset(c.x - r * 0.55f, c.y - r * 1.0f), Size(r * 1.1f, r * 0.42f))
            for (i in 0 until 5) {
                val a = hh(i, 99) * TAU + t * 0.5f; val d = hh(i, 100) * 0.6f
                drawCircle(Color(0xFF8E3A22).copy(alpha = 0.5f), r * 0.16f, Offset(c.x + cos(a) * r * d, c.y + sin(a) * r * d * 0.6f))
            }
        }
        4, 5 -> rotate(if (b.kind == 4) -6f else -16f, c) { // cloud bands + storm
            val bands = if (b.kind == 4) 9 else 7
            for (i in 0 until bands) {
                val fy = -0.9f + 1.8f * (i + 0.5f) / bands + 0.03f * sin(t * 0.4f + i)
                val bc = if (i % 2 == 0) Color(if (b.kind == 4) 0xFFA8643A else 0xFFC9A464) else Color(if (b.kind == 4) 0xFFF6E3C6 else 0xFFFFF4D8)
                chord(c, r, fy, bc.copy(alpha = 0.55f), r * 1.8f / bands * 0.75f)
            }
            if (b.kind == 4) {
                val ph = t * 0.25f + 1f
                if (cos(ph) > -0.2f) {
                    val sx = c.x + r * 0.55f * sin(ph); val sy = c.y + r * 0.32f
                    drawOval(Color(0xFFC0442C).copy(alpha = 0.85f), Offset(sx - r * 0.2f, sy - r * 0.09f), Size(r * 0.4f, r * 0.18f))
                    drawOval(Color(0xFFF3B08A).copy(alpha = 0.7f), Offset(sx - r * 0.2f, sy - r * 0.09f), Size(r * 0.4f, r * 0.18f), style = Stroke(max(0.6f, r * 0.03f)))
                }
            }
        }
        6 -> drawCircle(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.18f), Color.Transparent), startY = c.y - r, endY = c.y + r), r, c)
        else -> {
            for (i in 0..2) chord(c, r, (i - 1) * 0.5f, Color(0xFF9DB8FF).copy(alpha = 0.3f), r * 0.12f)
            val sx = c.x + r * 0.4f * sin(t * 0.3f)
            drawOval(Color(0xFF1C2E8C).copy(alpha = 0.8f), Offset(sx - r * 0.18f, c.y + r * 0.1f), Size(r * 0.36f, r * 0.16f))
        }
    }
    val atmo = when (b.kind) { 1 -> Color(0xFFFFE9B5); 2 -> Color(0xFF8FD3FF); 6 -> Color(0xFFBFF7FF); 7 -> Color(0xFF8FAEFF); else -> Color.Transparent }
    sphereLight(c, r, lx, ly, lz, atmo, spec = if (b.kind == 2) 0.45f else 0.25f)
    if (ringed) ring(b, c, r, ringTilt, 0.33f, back = false)
}

private val RING_SAT = floatArrayOf(1.35f, 1.55f, 1.78f, 1.95f, 2.2f)
private val RING_SAT_A = floatArrayOf(0.55f, 0.75f, 0.0f, 0.6f, 0.35f)
private val RING_ICE = floatArrayOf(1.5f, 1.7f)
private val RING_ICE_A = floatArrayOf(0.35f, 0.25f)

/** Ring halves: the far half before the planet, the near half after it (so the planet sits inside the ring). */
private fun DrawScope.ring(b: Body, c: Offset, r: Float, tiltDeg: Float, flat: Float, back: Boolean) {
    val sat = b.kind == 5
    val bands = if (sat) RING_SAT else RING_ICE
    val alphas = if (sat) RING_SAT_A else RING_ICE_A
    rotate(tiltDeg, c) {
        for (i in bands.indices) {
            if (alphas[i] <= 0f) continue
            val rr = r * bands[i]; val hh2 = rr * flat
            val col = if (sat) Color(if (i % 2 == 0) 0xFFE9D3A2 else 0xFFCDB27A) else Color(0xFFCFF6FF)
            drawArc(col.copy(alpha = alphas[i]), if (back) 180f else 0f, 180f, false, Offset(c.x - rr, c.y - hh2), Size(rr * 2, hh2 * 2),
                style = Stroke(r * (if (sat) 0.16f else 0.06f)))
        }
    }
}

// ───────────────────────────────────────────────── 2. Sea beach (day / sunset)

private class Puff(val dx: Float, val dy: Float, val r: Float)
private val CLOUD_PUFFS: Array<Array<Puff>> = Array(5) { ci ->
    val n = 7 + (hh(ci, 300) * 4).toInt()
    Array(n) { i ->
        val f = i / (n - 1f)
        val dx = (f - 0.5f) * 2f
        val top = 1f - dx * dx
        Puff(dx, -top * (0.35f + 0.35f * hh(i + ci * 20, 301)), 0.28f + 0.30f * top + 0.1f * hh(i + ci * 20, 302))
    }
}

/** Anime-style cumulus: shadowed base, sun-lit tops, a bright rim on each puff. */
private fun DrawScope.animeCloud(ci: Int, cx: Float, cy: Float, s: Float, lit: Color, shade: Color, rim: Color, alpha: Float) {
    val puffs = CLOUD_PUFFS[ci % CLOUD_PUFFS.size]
    for (p in puffs) drawCircle(shade.copy(alpha = alpha), p.r * s, Offset(cx + p.dx * s * 1.3f, cy + p.dy * s + p.r * s * 0.18f))
    for (p in puffs) drawCircle(lit.copy(alpha = alpha), p.r * s * 0.86f, Offset(cx + p.dx * s * 1.3f - p.r * s * 0.08f, cy + p.dy * s - p.r * s * 0.12f))
    for (p in puffs) drawArc(rim.copy(alpha = 0.8f * alpha), 200f, 110f, false,
        Offset(cx + p.dx * s * 1.3f - p.r * s * 0.94f, cy + p.dy * s - p.r * s * 0.98f), Size(p.r * s * 1.72f, p.r * s * 1.72f), style = Stroke(p.r * s * 0.07f, cap = StrokeCap.Round))
}

internal fun DrawScope.beachScene(theme: ThemeV3, t: Float, k: Float) {
    val w = size.width; val h = size.height; val u = w / 360f
    val sunset = theme.dark
    val tx = Tilt3D.x.floatValue; val ty = Tilt3D.y.floatValue
    val skyTop = theme.ex(0, 0xFF3D8FE0); val skyLow = theme.ex(1, 0xFFBFE6FF); val sunC = theme.ex(2, 0xFFFFF3C2)
    val seaFar = theme.ex(3, 0xFF7CC4E8); val seaNear = theme.ex(4, 0xFF0E5C8C); val sand = theme.ex(5, 0xFFF1D9A7)
    val horizon = h * (0.40f + ty * 0.015f)
    val shoreY = h * 0.79f
    val p = Native3D.path2
    // sky
    drawRect(Brush.verticalGradient(listOf(skyTop, mx(skyTop, skyLow, 0.55f), skyLow), startY = 0f, endY = horizon), size = Size(w, horizon + 1f))
    val sunX = w * (0.64f - tx * 0.03f); val sunY = horizon - (if (sunset) h * 0.04f else h * 0.25f)
    val sunR = (if (sunset) 34f else 22f) * u
    // god rays (one radial-gradient brush per ray, slow breathing)
    val rayCol = if (sunset) Color(0xFFFFC27A) else Color.White
    for (i in 0 until 9) {
        val a = (-PI / 2 + (i - 4) * 0.36 + 0.05 * sin(t * 0.2 + i)).toFloat()
        val a2 = a + 0.08f + 0.05f * hh(i, 400)
        val len = h * 0.95f
        p.reset(); p.moveTo(sunX, sunY)
        p.lineTo(sunX + cos(a) * len, sunY + sin(a) * len); p.lineTo(sunX + cos(a2) * len, sunY + sin(a2) * len); p.close()
        val q = 0.5f + 0.5f * sin(t * 0.35f + i * 1.3f)
        drawPath(p, Brush.radialGradient(listOf(rayCol.copy(alpha = 0.17f * q), Color.Transparent), center = Offset(sunX, sunY), radius = len * 0.7f))
    }
    drawCircle(Brush.radialGradient(listOf(sunC.copy(alpha = 0.8f), sunC.copy(alpha = 0.18f), Color.Transparent), center = Offset(sunX, sunY), radius = sunR * 5f), sunR * 5f, Offset(sunX, sunY))
    drawCircle(sunC, sunR, Offset(sunX, sunY))
    drawCircle(Color.White.copy(alpha = 0.8f), sunR * 0.72f, Offset(sunX, sunY))
    // painted clouds, drifting with depth parallax
    val lit = if (sunset) Color(0xFFFFB98A) else Color.White
    val shade = if (sunset) Color(0xFF8A5A9E) else Color(0xFFB9D3EE)
    val rim = if (sunset) Color(0xFFFFE3B0) else Color(0xFFFFFFFF)
    for (ci in 0 until 5) {
        val dc = 0.5f + 0.5f * hh(ci, 410)
        val sx = BackdropMath.wrap(hh(ci, 411) * w * 1.6f + t * (4f + 7f * dc) * u - tx * 18f * u * dc, w * 1.6f) - w * 0.3f
        val sy = horizon * (0.16f + 0.55f * hh(ci, 412))
        animeCloud(ci, sx, sy, (24f + 34f * dc) * u, lit, shade, rim, 0.93f)
    }
    // far island with a lighthouse (blinking) and a small sailboat on the horizon
    p.reset(); p.moveTo(w * 0.0f, horizon + 1f); p.quadraticBezierTo(w * 0.12f, horizon - 26f * u, w * 0.22f, horizon - 11f * u)
    p.quadraticBezierTo(w * 0.29f, horizon - 17f * u, w * 0.37f, horizon + 1f); p.close()
    drawPath(p, mx(seaFar, Color(0xFF2E4A5E), 0.55f))
    drawRect(Color(0xFFF4F1EA), Offset(w * 0.203f, horizon - 31f * u), Size(3.2f * u, 21f * u))
    drawRect(Color(0xFFD9534F), Offset(w * 0.203f, horizon - 24f * u), Size(3.2f * u, 3f * u))
    val blink = if (frc(t / 3f) < 0.2f) 1f else 0.15f
    val lc = Offset(w * 0.2075f, horizon - 32f * u)
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF2A8).copy(alpha = blink), Color.Transparent), center = lc, radius = 10f * u), 10f * u, lc)
    val bx = BackdropMath.wrap(w * 0.78f + t * 2.2f * u, w * 1.2f) - w * 0.1f
    val by = horizon + 5f * u + sin(t * 1.3f) * 0.8f * u
    drawLine(Color(0xFF263544), Offset(bx, by), Offset(bx, by - 14f * u), 1.2f * u)
    p.reset(); p.moveTo(bx + 0.6f * u, by - 14f * u); p.lineTo(bx + 8f * u, by - 2f * u); p.lineTo(bx + 0.6f * u, by - 2f * u); p.close()
    drawPath(p, Color.White.copy(alpha = 0.92f))
    drawLine(Color(0xFF263544), Offset(bx - 5f * u, by), Offset(bx + 7f * u, by), 2.2f * u, StrokeCap.Round)

    // ── ocean: a perspective height-field. Rows far → near; every row fills down to the shore, so nearer waves
    // hide the ones behind them (painter's algorithm = real occlusion). Row spacing follows 1/z like a real plane.
    val camH = 1.6f
    val f = h * 0.55f
    val rows = (28 * (0.55f + 0.45f * k)).toInt()
    val cols = 26
    val zNear = 1.15f; val zFar = 70f
    drawRect(seaFar, Offset(0f, horizon), Size(w, shoreY - horizon + 2f))
    val crestC = if (sunset) Color(0xFFFFD2A0) else Color.White
    for (ri in 0 until rows) {
        val q = ri / (rows - 1f)
        val z = zFar * (zNear / zFar).pow(q)
        val fog = sstep(6f, zFar * 0.8f, z)
        p.reset()
        for (ci in 0..cols) {
            val x = (ci / cols.toFloat() - 0.5f) * 2.6f * z * w / f
            val wx = x + tx * 0.8f
            val hgt = 0.12f * sin(wx * 0.55f + z * 0.9f - t * 1.25f) + 0.06f * sin(wx * 1.3f - z * 0.6f - t * 1.9f + 1.3f) + 0.035f * sin(wx * 2.9f + z * 1.7f - t * 2.7f)
            val sy = horizon + (camH - hgt) * f / z
            val sx = w * 0.5f + x * f / z
            if (ci == 0) p.moveTo(sx - 4f, sy) else p.lineTo(sx, sy)
        }
        p.lineTo(w + 4f, shoreY + 4f); p.lineTo(-4f, shoreY + 4f); p.close()
        val body = mx(seaNear, seaFar, fog)
        val top = horizon + camH * f / z
        drawPath(p, Brush.verticalGradient(listOf(mx(body, skyLow, 0.22f * (1 - fog)), body), startY = top - 8f, endY = top + 26f))
        if (z < 32f) drawPath(p, crestC.copy(alpha = (1f - fog) * 0.20f), style = Stroke(max(0.8f, 10f / z * u)))
    }
    // the sun's light column on the water, then glitter (both widen towards the viewer)
    val colP = Native3D.path2
    colP.reset(); colP.moveTo(sunX - 4f * u, horizon); colP.lineTo(sunX + 4f * u, horizon); colP.lineTo(sunX + w * 0.22f, shoreY); colP.lineTo(sunX - w * 0.22f, shoreY); colP.close()
    drawPath(colP, Brush.verticalGradient(listOf(sunC.copy(alpha = if (sunset) 0.55f else 0.35f), sunC.copy(alpha = 0.06f)), startY = horizon, endY = shoreY))
    // the sun's path of glitter on the water (widens towards the viewer)
    val gb = Native3D.batches[7]
    for (i in 0 until (80 * k).toInt()) {
        val yy = horizon + 3f * u + (shoreY - horizon - 18f * u) * hh(i, 420).pow(1.6f)
        val spread = (yy - horizon) / (shoreY - horizon)
        val xx = sunX + (hh(i, 421) - 0.5f) * (12f * u + spread * w * 0.55f)
        val on = sin(t * (3f + 4f * hh(i, 422)) + i * 2.3f)
        if (on > 0.2f) {
            val len = (3f + 14f * spread) * u * on
            drawLine(sunC.copy(alpha = 0.85f * on), Offset(xx - len, yy), Offset(xx + len, yy), (0.8f + 1.6f * spread) * u, StrokeCap.Round)
            if (on > 0.95f) gb.add(xx, yy)
        }
    }
    flush(gb, Color.White, 3.5f * u, 0.9f)
    // foam lines rolling in
    for (j in 0..2) {
        val q = frc(t * 0.16f + j / 3f)
        val y = horizon + (shoreY - horizon) * (0.55f + 0.45f * q * q)
        val a = sin(q * PI.toFloat()) * 0.6f
        p.reset()
        for (i in 0..30) {
            val x = w * i / 30f
            val yy = y + sin(x / w * 9f + j * 2f + t * 0.6f) * 3f * u
            if (i == 0) p.moveTo(x, yy) else p.lineTo(x, yy)
        }
        drawPath(p, Color.White.copy(alpha = a), style = Stroke((1f + 2.2f * q) * u, cap = StrokeCap.Round))
    }

    // ── beach: wet sand, a swash that runs up and back with lacy foam, dry sand with grain, shells, a starfish
    val swash = 0.5f + 0.5f * sin(t * 0.55f)
    val edgeY = shoreY + swash * h * 0.045f
    drawRect(Brush.verticalGradient(listOf(mx(sand, Color(0xFF6E5A3C), 0.35f), sand, mx(sand, Color.White, 0.15f)), startY = shoreY, endY = h), Offset(0f, shoreY), Size(w, h - shoreY))
    // wet sand mirrors the sky and the sun
    val wetEnd = shoreY + h * 0.075f
    drawRect(Brush.verticalGradient(listOf(mx(skyLow, sand, 0.35f).copy(alpha = 0.75f), Color.Transparent), startY = shoreY, endY = wetEnd), Offset(0f, shoreY), Size(w, wetEnd - shoreY))
    drawOval(Brush.radialGradient(listOf(sunC.copy(alpha = 0.55f), Color.Transparent), center = Offset(sunX, shoreY + (wetEnd - shoreY) * 0.45f), radius = 40f * u), Offset(sunX - 10f * u, shoreY), Size(20f * u, wetEnd - shoreY))
    p.reset(); p.moveTo(0f, shoreY - 2f)
    for (i in 0..30) {
        val x = w * i / 30f
        p.lineTo(x, edgeY + (sin(x / w * 13f + t * 0.9f) * 4f + sin(x / w * 31f - t * 1.4f) * 2f) * u)
    }
    p.lineTo(w, shoreY - 2f); p.close()
    drawPath(p, Brush.verticalGradient(listOf(mx(seaNear, skyLow, 0.45f).copy(alpha = 0.85f), mx(seaFar, Color.White, 0.3f).copy(alpha = 0.5f)), startY = shoreY, endY = edgeY + 6f * u))
    drawPath(p, Color.White.copy(alpha = 0.9f), style = Stroke(2.2f * u))
    val fb = Native3D.batches[8]
    for (i in 0 until (100 * k).toInt()) {
        val x = hh(i, 430) * w
        fb.add(x, edgeY + (sin(x / w * 13f + t * 0.9f) * 4f + sin(x / w * 31f - t * 1.4f) * 2f) * u - hh(i, 431) * 10f * u)
    }
    flush(fb, Color.White, 2.2f * u, 0.75f)
    val sg = Native3D.batches[9]
    for (i in 0 until (180 * k).toInt()) sg.add(hh(i, 440) * w, shoreY + 12f * u + (h - shoreY) * hh(i, 441))
    flush(sg, mx(sand, Color(0xFF7A5C34), 0.5f), 1.3f * u, 0.55f)
    for (i in 0..3) {
        val sx = w * (0.18f + 0.21f * i + 0.05f * hh(i, 442)); val sy = shoreY + (h - shoreY) * (0.5f + 0.38f * hh(i, 443))
        if (i == 2) {
            for (a in 0 until 5) {
                val ang = a * TAU / 5 - PI.toFloat() / 2
                drawLine(Color(0xFFE9765B), Offset(sx, sy), Offset(sx + cos(ang) * 6.5f * u, sy + sin(ang) * 6.5f * u), 2.8f * u, StrokeCap.Round)
            }
            drawCircle(Color(0xFFFFB199), 1.4f * u, Offset(sx, sy))
        } else {
            drawArc(Color(0xFFFFF1E6), 180f, 180f, true, Offset(sx - 5f * u, sy - 4f * u), Size(10f * u, 8f * u))
            for (r in 0..3) drawLine(Color(0xFFD8B9A0), Offset(sx, sy), Offset(sx - 4f * u + r * 2.7f * u, sy - 3f * u), 0.7f * u)
        }
    }
    // palms (swaying fronds with leaflets), seagulls
    val palmCol = if (sunset) Color(0xFF241330) else Color(0xFF1F4A2E)
    palm(-w * 0.02f - tx * 6f * u, h * 0.97f, h * 0.40f, 20f, t, palmCol, u, 0)
    palm(w * 1.01f - tx * 8f * u, h * 1.0f, h * 0.31f, -17f, t, palmCol, u, 1)
    val gc = (if (sunset) Color(0xFF2A1A33) else Color(0xFF34495E)).copy(alpha = 0.85f)
    for (i in 0..3) {
        val gx = BackdropMath.wrap(hh(i, 450) * w + t * (14f + 6f * i) * u, w * 1.3f) - w * 0.15f
        val gy = horizon * (0.25f + 0.35f * hh(i, 451)) + sin(t * 0.7f + i) * 6f * u
        val fl = sin(t * 7f + i * 1.7f) * 4f * u
        val gs = (5f + 3f * hh(i, 452)) * u
        drawLine(gc, Offset(gx - gs, gy - fl), Offset(gx, gy), 1.4f * u, StrokeCap.Round)
        drawLine(gc, Offset(gx, gy), Offset(gx + gs, gy - fl), 1.4f * u, StrokeCap.Round)
    }
    motes(t, k, sunC, h * 0.05f, horizon + h * 0.2f)
    lensFlare(Offset(sunX, sunY), sunC, if (sunset) 1f else 0.7f)
    finish3D(t, 0.7f)
}

private fun DrawScope.palm(bx: Float, by: Float, hgt: Float, lean: Float, t: Float, col: Color, u: Float, seed: Int) {
    val leanR = lean / 57.3f
    val sway = sin(t * 0.7f + seed) * 3f * u
    val topX = bx + sin(leanR) * hgt + sway
    val topY = by - cos(leanR) * hgt
    val light = mx(col, Color.White, 0.18f)
    var lx = bx; var ly = by
    for (i in 1..14) { // curved trunk, thick → thin, with ring marks and a lit edge
        val q = i / 14f
        val x = bx + (topX - bx) * q + sin(q * PI.toFloat()) * lean * 0.9f * u
        val y = by + (topY - by) * q
        val tw = (15f - 8f * q) * u
        drawLine(col, Offset(lx, ly), Offset(x, y), tw, StrokeCap.Round)
        drawLine(light.copy(alpha = 0.5f), Offset(lx + tw * 0.3f, ly), Offset(x + tw * 0.3f, y), tw * 0.18f)
        drawLine(Color.Black.copy(alpha = 0.22f), Offset(x - tw * 0.5f, y), Offset(x + tw * 0.5f, y + 1.8f * u), 1.1f * u)
        lx = x; ly = y
    }
    val p = Native3D.path2
    // fronds: filled, serrated, drooping leaves with a light midrib
    for (fI in 0 until 9) {
        val base = -PI.toFloat() / 2 + (fI - 4f) * 0.40f + sin(t * 1.1f + fI * 0.7f + seed) * 0.05f
        val len = hgt * (0.36f + 0.10f * hh(fI, 460 + seed))
        val side = if (cos(base) >= 0f) 1f else -1f
        val droop = (0.9f + 0.4f * hh(fI, 461 + seed)) * (0.5f + 0.5f * abs(cos(base)))
        val segs = 12
        // spine points
        p.reset()
        for (pass in 0..1) {
            val sgn = if (pass == 0) 1f else -1f
            val range = if (pass == 0) 0..segs else segs downTo 0
            for (s in range) {
                val q = s / segs.toFloat()
                val ang = base + side * q * q * droop * 1.3f
                val sx = topX + cos(ang) * len * q
                val sy = topY + sin(ang) * len * q + q * q * len * 0.30f
                val nx = -sin(ang); val ny = cos(ang)
                val wd = len * 0.13f * sin(q * PI.toFloat()).coerceAtLeast(0f).pow(0.7f) * (if (s % 2 == 0) 1f else 0.45f) // serrated edge
                val ex = sx + nx * wd * sgn + cos(ang) * len * 0.03f * (if (s % 2 == 0) 1f else 0f)
                val ey = sy + ny * wd * sgn + wd * 0.35f
                if (pass == 0 && s == 0) p.moveTo(ex, ey) else p.lineTo(ex, ey)
            }
        }
        p.close()
        drawPath(p, col)
        // midrib
        var mx0 = topX; var my0 = topY
        for (s in 1..segs) {
            val q = s / segs.toFloat()
            val ang = base + side * q * q * droop * 1.3f
            val sx = topX + cos(ang) * len * q
            val sy = topY + sin(ang) * len * q + q * q * len * 0.30f
            drawLine(light.copy(alpha = 0.45f), Offset(mx0, my0), Offset(sx, sy), (1.6f - q) * u, StrokeCap.Round)
            mx0 = sx; my0 = sy
        }
    }
    // coconuts
    drawCircle(mx(col, Color(0xFF6B4A2B), 0.4f), 5f * u, Offset(topX - 4f * u, topY + 6f * u))
    drawCircle(mx(col, Color(0xFF6B4A2B), 0.3f), 5f * u, Offset(topX + 4f * u, topY + 7f * u))
    drawCircle(mx(col, Color(0xFF6B4A2B), 0.5f), 4.5f * u, Offset(topX, topY + 11f * u))
}

// ───────────────────────────────────────────────── 3. Night stars (flying starfield, Milky Way, constellations)

/** Original star-pictures (our own shapes): a little ghost, a kite with a tail, a paper boat. Polyline x,y pairs 0..1. */
private val CONSTELLATIONS: Array<FloatArray> = arrayOf(
    floatArrayOf(0f, 0.6f, 0.15f, 0.1f, 0.5f, 0f, 0.85f, 0.1f, 1f, 0.6f, 0.95f, 1f, 0.72f, 0.85f, 0.5f, 1f, 0.28f, 0.85f, 0.05f, 1f, 0f, 0.6f),
    floatArrayOf(0.5f, 0f, 0.9f, 0.4f, 0.5f, 0.9f, 0.1f, 0.4f, 0.5f, 0f, 0.5f, 0.9f, 0.62f, 1.05f, 0.5f, 1.2f, 0.66f, 1.38f),
    floatArrayOf(0f, 0.55f, 0.25f, 0.85f, 0.75f, 0.85f, 1f, 0.55f, 0f, 0.55f, 0.5f, 0f, 1f, 0.55f),
)
private val CONST_POS = floatArrayOf(0.08f, 0.09f, 0.22f, 0.62f, 0.05f, 0.16f, 0.40f, 0.27f, 0.20f)

internal fun DrawScope.nightStarsScene(theme: ThemeV3, t: Float, k: Float) {
    val w = size.width; val h = size.height; val u = w / 360f
    val tx = Tilt3D.x.floatValue; val ty = Tilt3D.y.floatValue
    val p1 = Color(theme.primary); val p2 = Color(theme.secondary)
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, p2.copy(alpha = 0.16f), p1.copy(alpha = 0.24f)), startY = h * 0.45f, endY = h * 0.86f), Offset(0f, h * 0.45f), Size(w, h * 0.41f))
    // Milky Way: the code-painted band (gas, dust lane, faint stars) + a few hundred loose stars; turns very slowly
    Tex3D.prepareAsync()
    rotate(-32f + 3f * sin(t * 0.02f) + tx * 3f, Offset(w * 0.5f, h * 0.36f)) {
        val bandY = h * 0.36f; val L = h * 1.3f
        val mt = Tex3D.milky
        if (mt != null) texDraw(mt, 0.95f, { }, w * 0.5f - L / 2, bandY - 70f * u, w * 0.5f + L / 2, bandY + 70f * u)
        else drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0xFFBFC8FF).copy(alpha = 0.12f), Color.Transparent), startY = bandY - 60f * u, endY = bandY + 60f * u), Offset(w * 0.5f - L / 2, bandY - 60f * u), Size(L, 120f * u))
        val b0 = Native3D.batches[0]; val b1 = Native3D.batches[1]; val b2 = Native3D.batches[2]
        val n = (500 * k).toInt()
        for (i in 0 until n) {
            val x = w * 0.5f + (hh(i, 510) - 0.5f) * L
            val y = bandY + gauss(i, 511) * 40f * u
            val c = hh(i, 512)
            when { c < 0.6f -> b0.add(x, y); c < 0.85f -> b1.add(x, y); else -> b2.add(x, y) }
        }
        flush(b0, Color(0xFFEDEBFF), 0.9f * u, 0.5f)
        flush(b1, Color(0xFFFFE2C2), 1.1f * u, 0.55f)
        flush(b2, Color(0xFFBFD4FF), 1.5f * u, 0.6f)
    }
    // 3D stars drifting towards the viewer (size + brightness from depth)
    val n = (320 * k).toInt()
    val f = w * 0.42f
    val bA = Native3D.batches[3]; val bB = Native3D.batches[4]; val bC = Native3D.batches[5]
    for (i in 0 until n) {
        val z = 0.15f + BackdropMath.wrap(hh(i, 520) * 4f - t * 0.07f, 4f)
        val x = (hh(i, 521) - 0.5f) * 5f - tx * 0.08f / z
        val y = (hh(i, 522) - 0.5f) * 7f - ty * 0.06f / z
        val sx = w * 0.5f + x * f / z; val sy = h * 0.42f + y * f / z
        if (sx < -5 || sx > w + 5 || sy < -5 || sy > h * 0.86f) continue
        val tw = 0.55f + 0.45f * sin(t * (1f + 3f * hh(i, 523)) + i)
        if (tw < 0.25f) continue
        when { z < 0.9f -> bC.add(sx, sy); z < 2f -> bB.add(sx, sy); else -> bA.add(sx, sy) }
    }
    flush(bA, Color(0xFFDDE6FF), 1.1f * u, 0.7f)
    flush(bB, Color(0xFFFFF4E0), 1.8f * u, 0.85f)
    flush(bC, Color.White, 2.7f * u, 1f)
    for (i in 0 until 7) { // bright stars with soft spikes
        val sx = hh(i, 530) * w; val sy = hh(i, 531) * h * 0.6f
        val tw = 0.6f + 0.4f * sin(t * (1.3f + hh(i, 532)) + i)
        sparkle(Offset(sx - tx * 6f * u, sy - ty * 6f * u), (5f + 5f * hh(i, 533)) * u * tw, if (i % 2 == 0) Color(0xFFFFF1D6) else Color(0xFFCFE0FF), 0.85f * tw)
    }
    // constellations: stars appear, lines draw themselves, then fade (each on its own 15 s cycle)
    for (ci in CONSTELLATIONS.indices) {
        val pts = CONSTELLATIONS[ci]
        val ph = frc((t + ci * 5f) / 15f)
        val ox = CONST_POS[ci * 3] * w; val oy = CONST_POS[ci * 3 + 1] * h; val sc = CONST_POS[ci * 3 + 2] * w * 0.9f
        val fadeOut = 1f - sstep(0.75f, 0.95f, ph)
        val segN = pts.size / 2 - 1
        val upTo = (ph / 0.55f).coerceIn(0f, 1f) * segN
        for (s in 0 until segN) {
            val a = (upTo - s).coerceIn(0f, 1f)
            if (a <= 0f) break
            val x0 = ox + pts[s * 2] * sc; val y0 = oy + pts[s * 2 + 1] * sc
            val x1 = ox + pts[s * 2 + 2] * sc; val y1 = oy + pts[s * 2 + 3] * sc
            drawLine(p1.copy(alpha = 0.5f * fadeOut), Offset(x0, y0), Offset(x0 + (x1 - x0) * a, y0 + (y1 - y0) * a), 1.1f * u, StrokeCap.Round)
        }
        for (s in 0..segN) drawCircle(Color.White.copy(alpha = 0.35f + 0.55f * fadeOut), 1.8f * u, Offset(ox + pts[s * 2] * sc, oy + pts[s * 2 + 1] * sc))
    }
    // shooting star every 6.5 s
    val per = 6.5f
    val sidx = floor(t / per).toInt()
    val sq = frc(t / per)
    if (sq < 0.16f) {
        val qq = sq / 0.16f
        val x0 = (0.3f + 0.65f * hh(sidx, 540)) * w; val y0 = (0.05f + 0.3f * hh(sidx, 541)) * h
        val dx = -w * 0.45f; val dy = h * 0.16f
        val hx = x0 + dx * qq; val hy = y0 + dy * qq
        val sx = x0 + dx * (qq - 0.35f).coerceAtLeast(0f); val sy = y0 + dy * (qq - 0.35f).coerceAtLeast(0f)
        val a = sin(qq * PI.toFloat())
        drawLine(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.9f * a)), start = Offset(sx, sy), end = Offset(hx, hy)), Offset(sx, sy), Offset(hx, hy), 2f * u, StrokeCap.Round)
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = a), Color.Transparent), center = Offset(hx, hy), radius = 6f * u), 6f * u, Offset(hx, hy))
    }
    // ground: two hill layers with parallax, a lone tree, a tent with a warm lantern, fireflies
    val gp = Native3D.path2
    val hill2 = mx(Color(theme.bg2), Color.Black, 0.35f)
    gp.reset(); gp.moveTo(0f, h)
    for (i in 0..24) gp.lineTo(w * i / 24f, h * 0.80f + sin(i * 0.7f + 1f) * 14f * u + sin(i * 1.9f) * 5f * u - tx * 5f * u)
    gp.lineTo(w, h); gp.close(); drawPath(gp, hill2)
    val hill1 = mx(Color(theme.bg2), Color.Black, 0.72f)
    fun g1(i: Float) = h * 0.88f - sin(i * 0.33f) * 22f * u + sin(i * 1.4f) * 4f * u - tx * 10f * u
    gp.reset(); gp.moveTo(0f, h)
    for (i in 0..24) gp.lineTo(w * i / 24f, g1(i.toFloat()))
    gp.lineTo(w, h); gp.close(); drawPath(gp, hill1)
    val trX = w * 0.82f; val trY = g1(0.82f * 24f)
    drawLine(hill1, Offset(trX, trY + 4f * u), Offset(trX, trY - 30f * u), 3f * u)
    for (i in 0..4) drawCircle(hill1, (10f - i * 1.4f) * u, Offset(trX + (if (i % 2 == 0) -4f else 4f) * u, trY - 30f * u - i * 7f * u))
    val tX = w * 0.62f; val tY = g1(0.62f * 24f) + 3f * u
    gp.reset(); gp.moveTo(tX - 16f * u, tY); gp.lineTo(tX, tY - 18f * u); gp.lineTo(tX + 16f * u, tY); gp.close()
    drawPath(gp, Color(0xFF0E0A14))
    val fl = 0.75f + 0.25f * sin(t * 9f) * sin(t * 5.3f)
    gp.reset(); gp.moveTo(tX - 5f * u, tY); gp.lineTo(tX, tY - 10f * u); gp.lineTo(tX + 5f * u, tY); gp.close()
    drawPath(gp, Color(0xFFFFB347).copy(alpha = 0.85f * fl))
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFB347).copy(alpha = 0.35f * fl), Color.Transparent), center = Offset(tX, tY - 4f * u), radius = 40f * u), 40f * u, Offset(tX, tY - 4f * u))
    for (i in 0 until (16 * k).toInt().coerceAtLeast(6)) {
        val fx = hh(i, 550) * w + sin(t * 0.5f + i) * 12f * u
        val fy = h * (0.80f + 0.12f * hh(i, 551)) + cos(t * 0.7f + i * 2f) * 8f * u
        val a = (0.5f + 0.5f * sin(t * 2.2f + i * 1.9f)).pow(2)
        drawCircle(Brush.radialGradient(listOf(Color(0xFFE6FF8A).copy(alpha = 0.85f * a), Color.Transparent), center = Offset(fx, fy), radius = 5f * u), 5f * u, Offset(fx, fy))
    }
    finish3D(t)
}

// ───────────────────────────────────────────────── 4. Galaxy (a spiral of gas + stars, tilted and turning in 3D)

private object GalaxyData {
    const val N = 1400
    val x = FloatArray(N); val y = FloatArray(N); val kind = IntArray(N)
    init { // stars that follow the same log-spiral arms as the painted gas texture
        for (i in 0 until N) {
            val r = hh(i, 600).pow(1.15f) * 0.92f + 0.03f
            val arm = if (i % 2 == 0) 0f else PI.toFloat()
            val th = arm + kotlin.math.ln(r + 0.05f) * 2.6f + gauss(i, 601) * (0.25f + 0.2f * r)
            // texture space: angle measured with y down (bitmap rows) → same handedness as the texture
            x[i] = r * cos(th); y[i] = r * sin(th)
            kind[i] = when { r < 0.14f -> 0; hh(i, 603) < 0.03f && r > 0.25f -> 3; hh(i, 605) < 0.35f -> 2; else -> 1 }
        }
    }
}

internal fun DrawScope.galaxyScene(theme: ThemeV3, t: Float, k: Float) {
    val w = size.width; val h = size.height; val u = w / 360f
    val tx = Tilt3D.x.floatValue; val ty = Tilt3D.y.floatValue
    Tex3D.prepareAsync()
    Tex3D.nebula?.let { nb -> texDraw(nb, 0.35f, { }, w * 0.3f, h * 0.55f, w * 1.3f, h * 1.05f) }
    starDust(t, k, 61, Color(0xFFE6ECFF), 230, tx, ty)
    for (i in 0..3) { // tiny far galaxies
        val c = Offset(hh(i, 610) * w, hh(i, 611) * h * 0.9f)
        rotate(hh(i, 612) * 180f, c) {
            drawOval(Brush.radialGradient(listOf(Color(0xFFFFF1D6).copy(alpha = 0.6f), Color.Transparent), center = c, radius = 7f * u), Offset(c.x - 9f * u, c.y - 3f * u), Size(18f * u, 6f * u))
        }
    }
    val cx = w * 0.5f; val cy = h * 0.58f
    val R = w * 0.66f
    val incl = 1.0f + 0.10f * sin(t * 0.04f) + ty * 0.2f        // tilt of the disc (0 = face-on)
    val squash = cos(incl).coerceIn(0.18f, 1f)
    val spinDeg = t * 4.0f
    val rollDeg = -22f + tx * 9f
    drawCircle(Brush.radialGradient(listOf(Color(theme.secondary).copy(alpha = 0.18f), Color.Transparent), center = Offset(cx, cy), radius = R * 1.05f), R * 1.05f, Offset(cx, cy))
    val gt = Tex3D.galaxy
    drawIntoCanvas { cv ->
        val nc = cv.nativeCanvas
        nc.save()
        nc.translate(cx, cy); nc.rotate(rollDeg); nc.scale(1f, squash); nc.rotate(spinDeg)
        if (gt != null) {
            TexDraw.paint.alpha = 255; TexDraw.dst.set(-R, -R, R, R); nc.drawBitmap(gt, null, TexDraw.dst, TexDraw.paint)
        }
        // stars in the disc plane (they share the texture's transform, so they turn and tilt with it)
        val bt = Native3D.batches
        val n = (GalaxyData.N * (0.45f + 0.55f * k)).toInt()
        for (i in 0 until n) bt[GalaxyData.kind[i]].add(GalaxyData.x[i] * R, GalaxyData.y[i] * R)
        val cols = intArrayOf(0xFFFFE2A8.toInt(), 0xFFFFFFFF.toInt(), mx(Color(theme.secondary), Color.White, 0.35f).toArgb(), mx(Color(theme.primary), Color.White, 0.3f).toArgb())
        val sizes = floatArrayOf(2.0f, 1.3f, 1.5f, 2.2f)
        val alphas = floatArrayOf(0.8f, 0.8f, 0.75f, 0.6f)
        for (b in 0..3) {
            val p = Native3D.paint
            p.color = cols[b]; p.alpha = (alphas[b] * 255).toInt(); p.strokeWidth = sizes[b] * u
            if (bt[b].n > 0) nc.drawPoints(bt[b].buf, 0, bt[b].n, p)
            bt[b].clear()
        }
        nc.restore()
    }
    // bulge: a glowing ball that keeps its round shape (it is a sphere, not part of the flat disc)
    val bc = Offset(cx, cy)
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF4DC).copy(alpha = 0.85f), Color(0xFFFFC98A).copy(alpha = 0.30f), Color.Transparent), center = bc, radius = R * 0.24f), R * 0.24f, bc)
    drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFFFE6B0).copy(alpha = 0.5f), Color.Transparent), center = bc, radius = R * 0.09f), R * 0.09f, bc)
    sparkle(bc, R * 0.18f * (0.9f + 0.1f * sin(t * 1.5f)), Color.White, 0.5f)
    finish3D(t)
}

// ───────────────────────────────────────────────── 5. Blue planet (a real rotating textured globe, our own continents)

/**
 * The globe is ray-cast once per frame into a small bitmap (≤ 200 px, ~31 k pixels): per-pixel latitude/longitude
 * and light are precomputed for the disc, so a frame is one texture lookup + shading per pixel (spin = longitude
 * offset) and one bitmap upload. No allocation after the first frame.
 */
private object GlobeRaster {
    var n = 0
    var bmp: android.graphics.Bitmap? = null
    var px = IntArray(0); var tv = IntArray(0); var tu = FloatArray(0); var lam = FloatArray(0); var spec = FloatArray(0); var rim = FloatArray(0); var inside = BooleanArray(0)
    fun ensure(size: Int, lX: Float, lY: Float, lZ: Float, axT: Float) {
        if (n == size) return
        n = size
        bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        px = IntArray(size * size); tv = IntArray(size * size); tu = FloatArray(size * size); lam = FloatArray(size * size)
        spec = FloatArray(size * size); rim = FloatArray(size * size); inside = BooleanArray(size * size)
        val ca = cos(axT); val sa = sin(axT)
        var hx = lX; var hy = lY; var hz = lZ + 1f
        val hl = sqrt(hx * hx + hy * hy + hz * hz); hx /= hl; hy /= hl; hz /= hl
        for (j in 0 until size) for (i in 0 until size) {
            val k = j * size + i
            val x = (i + 0.5f) / size * 2f - 1f; val y = 1f - (j + 0.5f) / size * 2f
            val r2 = x * x + y * y
            if (r2 >= 1f) continue
            inside[k] = true
            val z = sqrt(1f - r2)
            // undo the axial tilt (rotation around the view axis) → body coordinates
            val bx = x * ca + y * sa; val by = -x * sa + y * ca
            val lat = kotlin.math.asin(by.coerceIn(-1f, 1f))
            val lon = kotlin.math.atan2(bx, z)
            tv[k] = ((0.5f - lat / PI.toFloat()) * Tex3D.EH).toInt().coerceIn(0, Tex3D.EH - 1)
            tu[k] = (lon / TAU + 0.5f) * Tex3D.EW
            lam[k] = x * lX + y * lY + z * lZ
            spec[k] = max(0f, x * hx + y * hy + z * hz).pow(40f)
            rim[k] = (1f - z).pow(2.5f)
        }
    }
    fun render(spin: Float, cspin: Float): android.graphics.Bitmap? {
        val e = Tex3D.earth ?: return null; val cl = Tex3D.cloud ?: return null
        val city = Tex3D.earthCity ?: return null; val oc = Tex3D.earthOcean ?: return null
        val b = bmp ?: return null
        val W = Tex3D.EW
        val su = spin / TAU * W; val cu = cspin / TAU * W
        for (k in px.indices) {
            if (!inside[k]) { px[k] = 0; continue }
            val row = tv[k] * W
            var u = (tu[k] + su).toInt() % W; if (u < 0) u += W
            var uc = (tu[k] + cu).toInt() % W; if (uc < 0) uc += W
            val c = e[row + u]
            val l = lam[k]
            val day = ((l + 0.12f) / 0.4f).coerceIn(0f, 1f)          // soft terminator
            val lit = 0.05f + 0.95f * day * (0.35f + 0.65f * max(0f, l))
            var r = ((c shr 16) and 255) * lit; var g = ((c shr 8) and 255) * lit; var bl = (c and 255) * lit
            val ca = (cl[row + uc].toInt() and 255) / 255f
            if (ca > 0f) { val cw = 255f * (0.06f + 0.94f * day * (0.45f + 0.55f * max(0f, l))); r += (cw - r) * ca; g += (cw - g) * ca; bl += (cw - bl) * ca }
            if (oc[row + u].toInt() == 1 && ca < 0.4f) { val s = spec[k] * 255f * day; r += s; g += s; bl += s * 0.9f }
            if (day < 0.6f && ca < 0.5f) { val ci = (city[row + u].toInt() and 255) / 255f * (1f - day / 0.6f); r += 255f * ci; g += 200f * ci; bl += 110f * ci }
            val rm = rim[k] * (0.25f + 0.75f * day)
            r += (120f - r) * rm * 0.8f; g += (200f - g) * rm * 0.8f; bl += (255f - bl) * rm * 0.9f
            px[k] = (255 shl 24) or (r.toInt().coerceIn(0, 255) shl 16) or (g.toInt().coerceIn(0, 255) shl 8) or bl.toInt().coerceIn(0, 255)
        }
        b.setPixels(px, 0, n, 0, 0, n, n)
        return b
    }
}

internal fun DrawScope.globeScene(theme: ThemeV3, t: Float, k: Float) {
    val w = size.width; val h = size.height; val u = w / 360f
    val tx = Tilt3D.x.floatValue; val ty = Tilt3D.y.floatValue
    Tex3D.prepareAsync()
    Tex3D.nebula?.let { nb -> texDraw(nb, 0.45f, { }, -w * 0.3f, h * 0.45f, w * 0.9f, h * 1.0f) }
    starDust(t, k, 71, Color(0xFFE6ECFF), 230, tx, ty)
    val c = Offset(w * 0.5f - tx * 8f * u, h * 0.60f - ty * 8f * u)
    val R = w * 0.37f
    var lX = -0.55f; var lY = 0.45f; var lZ = 0.70f // light: upper left, from the front
    val ll = sqrt(lX * lX + lY * lY + lZ * lZ); lX /= ll; lY /= ll; lZ /= ll
    val sunG = Offset(w * 0.02f, h * 0.05f)
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF4D6).copy(alpha = 0.32f), Color(0xFFFFE2B0).copy(alpha = 0.08f), Color.Transparent), center = sunG, radius = w * 0.85f), w * 0.85f, sunG)
    val ma = t * 0.22f
    val mwx = cos(ma) * 1.75f; val mwz = sin(ma) * 1.75f; val mwy = 0.35f * sin(ma)
    if (mwz > 0f) moon(c, R, mwx, mwy, mwz, lX, lY, lZ)
    // atmosphere halo
    drawCircle(Brush.radialGradient(0.78f to Color(0xFF7FD3FF).copy(alpha = 0.55f), 0.88f to Color(0xFF5BA8FF).copy(alpha = 0.20f), 1f to Color.Transparent, center = c, radius = R * 1.28f), R * 1.28f, c)
    val spin = t * 0.16f + tx * 0.5f
    val n = if (k >= 0.9f) 200 else 150
    GlobeRaster.ensure(n, lX, lY, lZ, 0.40f)
    val bmp = if (Tex3D.ready) GlobeRaster.render(spin, spin * 1.25f + 0.3f) else null
    if (bmp != null) {
        texDraw(bmp, 1f, { }, c.x - R, c.y - R, c.x + R, c.y + R)
    } else {
        drawCircle(Brush.radialGradient(listOf(Color(0xFF3FA3E8), Color(0xFF0B4F94), Color(0xFF062B5C)), center = Offset(c.x + lX * R * 0.4f, c.y - lY * R * 0.4f), radius = R * 1.4f), R, c)
    }
    drawCircle(Color(0xFFBFEFFF).copy(alpha = 0.35f), R, c, style = Stroke(1.5f * u))
    drawArc(Color(0xFFDFF7FF).copy(alpha = 0.6f), 150f, 110f, false, Offset(c.x - R, c.y - R), Size(R * 2, R * 2), style = Stroke(2.2f * u, cap = StrokeCap.Round))
    // a tiny satellite with a blinking light
    val sa2 = t * 0.9f
    val swx = cos(sa2) * 1.25f; val swz = sin(sa2) * 1.25f; val swy = 0.6f * sin(sa2)
    if (swz > 0f || abs(swx) > 1.02f) {
        val ss = 1f / (1f - swz * 0.15f)
        val sc = Offset(c.x + swx * R * ss, c.y - swy * R * ss)
        drawRect(Color(0xFFDDE6F0), Offset(sc.x - 1.5f * u, sc.y - 1.5f * u), Size(3f * u, 3f * u))
        drawLine(Color(0xFF5DA9FF), Offset(sc.x - 6f * u, sc.y), Offset(sc.x + 6f * u, sc.y), 2f * u)
        if (frc(t) < 0.15f) drawCircle(Color(0xFFFF5D73), 1.6f * u, Offset(sc.x, sc.y - 2.5f * u))
    }
    if (mwz <= 0f) moon(c, R, mwx, mwy, mwz, lX, lY, lZ)
    lensFlare(sunG, Color(0xFFFFE9C4), 0.8f)
    finish3D(t)
}

private fun DrawScope.moon(c: Offset, R: Float, x: Float, y: Float, z: Float, lX: Float, lY: Float, lZ: Float) {
    val ss = 1f / (1f + z * 0.18f)
    val mc = Offset(c.x + x * R * ss, c.y - y * R * ss); val mr = R * 0.15f * ss
    drawCircle(Brush.radialGradient(listOf(Color(0xFFEAE6DD), Color(0xFFB9B3A8)), center = Offset(mc.x - mr * 0.3f, mc.y - mr * 0.3f), radius = mr * 1.3f), mr, mc)
    for (i in 0..6) {
        val cc = Offset(mc.x + (hh(i, 721) - 0.5f) * mr * 1.2f, mc.y + (hh(i, 722) - 0.5f) * mr * 1.2f); val cr = mr * (0.08f + 0.12f * hh(i, 720))
        drawCircle(Color(0xFF8E897F).copy(alpha = 0.55f), cr, cc)
        drawCircle(Color.White.copy(alpha = 0.35f), cr, cc, style = Stroke(max(0.6f, cr * 0.25f)))
    }
    sphereLight(mc, mr, lX, -lY, -lZ, spec = 0.1f)
}

// ───────────────────────────────────────────────── 6. Neon tunnel (rings rushing past, a bending path)

internal fun DrawScope.tunnelScene(theme: ThemeV3, t: Float, k: Float) {
    val w = size.width; val h = size.height; val u = w / 360f
    val tx = Tilt3D.x.floatValue; val ty = Tilt3D.y.floatValue
    val c1 = Color(theme.primary); val c2 = Color(theme.secondary); val c3 = theme.ex(0, 0xFFFFFFFF)
    val speed = 2.2f
    val camZ = t * speed
    val spacing = 1.0f
    val nR = (22 * (0.6f + 0.4f * k)).toInt()
    val f = w * 0.55f
    val ox = w * 0.5f; val oy = h * 0.56f
    val sides = 8
    // path centre at world depth Z (the tunnel bends), the camera rides it
    fun pathX(zw: Float) = sin(zw * 0.11f) * 1.6f + sin(zw * 0.047f + 1f) * 1.2f
    fun pathY(zw: Float) = cos(zw * 0.09f) * 0.9f
    val camX = pathX(camZ) + tx * 0.5f; val camY = pathY(camZ) - ty * 0.4f
    // far glow
    val far = Offset(ox + (pathX(camZ + nR * spacing) - camX) * f / (nR * spacing), oy - (pathY(camZ + nR * spacing) - camY) * f / (nR * spacing))
    drawCircle(Brush.radialGradient(listOf(c3.copy(alpha = 0.45f), c1.copy(alpha = 0.18f), Color.Transparent), center = far, radius = w * 0.5f), w * 0.5f, far)
    val first = floor(camZ / spacing).toInt() + 1
    val p = Native3D.path2
    for (j in nR - 1 downTo 0) {
        val idx = first + j
        val zw = idx * spacing
        val z = zw - camZ
        if (z < 0.45f) continue
        val fog = (1f - z / (nR * spacing)).coerceIn(0f, 1f) * sstep(0.45f, 1.6f, z)
        val col = when (idx % 3) { 0 -> c1; 1 -> c2; else -> mx(c1, c2, 0.5f) }
        val rot = zw * 0.12f
        val rad = 2.2f
        val cxw = pathX(zw) - camX; val cyw = pathY(zw) - camY
        p.reset()
        for (s in 0..sides) {
            val a = rot + s * TAU / sides
            val sx = ox + (cxw + cos(a) * rad) * f / z
            val sy = oy - (cyw + sin(a) * rad) * f / z
            if (s == 0) p.moveTo(sx, sy) else p.lineTo(sx, sy)
        }
        val lw = max(1f, 6f / z) * u
        val pulse = 0.75f + 0.25f * sin(t * 4f - idx * 0.7f)
        drawPath(p, col.copy(alpha = 0.10f * fog * pulse), style = Stroke(lw * 5f))
        drawPath(p, col.copy(alpha = 0.22f * fog * pulse), style = Stroke(lw * 2.4f))
        drawPath(p, mx(col, Color.White, 0.45f).copy(alpha = 0.95f * fog * fog), style = Stroke(lw))
        // longitudinal rails to the next ring + vertex lights
        val zn = z + spacing
        if (j < nR - 1 && z > 1.5f) {
            val cxn = pathX(zw + spacing) - camX; val cyn = pathY(zw + spacing) - camY
            for (s in 0 until sides step 2) {
                val a = rot + s * TAU / sides; val an = rot + spacing * 0.12f + s * TAU / sides
                drawLine(c3.copy(alpha = 0.18f * fog), Offset(ox + (cxw + cos(a) * rad) * f / z, oy - (cyw + sin(a) * rad) * f / z),
                    Offset(ox + (cxn + cos(an) * rad) * f / zn, oy - (cyn + sin(an) * rad) * f / zn), max(0.7f, 1.5f / z) * u)
            }
        }
        if (idx % 2 == 0) for (s in 0 until sides) {
            val a = rot + s * TAU / sides
            drawCircle(c3.copy(alpha = 0.9f * fog), max(0.8f, 3.2f / z) * u, Offset(ox + (cxw + cos(a) * rad) * f / z, oy - (cyw + sin(a) * rad) * f / z))
        }
    }
    // light streaks flying past
    val ns = (60 * k).toInt()
    for (i in 0 until ns) {
        val zl = nR * spacing
        val z = 0.3f + BackdropMath.wrap(hh(i, 800) * zl - t * speed * 1.6f, zl)
        val a = hh(i, 801) * TAU; val rr = 0.4f + 1.5f * hh(i, 802)
        val zw = camZ + z
        val wx = pathX(zw) - camX + cos(a) * rr; val wy = pathY(zw) - camY + sin(a) * rr
        if (z < 0.6f) continue
        val z2 = z + 0.6f
        val fog = (1f - z / zl).coerceIn(0f, 1f) * sstep(0.6f, 1.5f, z)
        drawLine((if (i % 2 == 0) c1 else c2).copy(alpha = 0.8f * fog), Offset(ox + wx * f / z, oy - wy * f / z), Offset(ox + wx * f / z2, oy - wy * f / z2), max(0.8f, 2.4f / z) * u, StrokeCap.Round)
    }
    finish3D(t)
}

// ───────────────────────────────────────────────── 7. Misty peaks (low-poly mountains, fog, flying forward)

private const val PK_COLS = 26
private const val PK_DX = 0.62f
private const val PK_DZ = 0.75f
private fun terrainH(i: Int, j: Int): Float {
    val x = (i - PK_COLS / 2) * PK_DX
    val z = j * PK_DZ
    val valley = sstep(0.5f, 3.4f, abs(x + sin(z * 0.15f) * 2.0f))
    val n = vnoise3(x * 0.42f, z * 0.36f, 0.5f, 901) * 0.6f + vnoise3(x * 0.95f, z * 0.9f, 1.5f, 902) * 0.28f + vnoise3(x * 2.3f, z * 2.2f, 2.5f, 903) * 0.12f
    return (0.12f + valley * (0.5f + 6.0f * n * n)).coerceAtLeast(0f)
}

internal fun DrawScope.peaksScene(theme: ThemeV3, t: Float, k: Float) {
    val w = size.width; val h = size.height; val u = w / 360f
    val tx = Tilt3D.x.floatValue; val ty = Tilt3D.y.floatValue
    val sky = theme.ex(0, 0xFFFFC9A8); val skyLow = theme.ex(1, 0xFFFFE9D6); val fogC = theme.ex(2, 0xFFE9D8E8)
    val grass = theme.ex(3, 0xFF5E8C6A); val rock = theme.ex(4, 0xFF6E6A7A); val water = theme.ex(5, 0xFF8FB8D8)
    val horizon = h * (0.47f + ty * 0.02f)
    drawRect(Brush.verticalGradient(listOf(sky, skyLow), startY = 0f, endY = horizon), size = Size(w, horizon + 2f))
    // sun + rays
    val sun = Offset(w * 0.32f - tx * 6f * u, horizon - h * 0.1f)
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.9f), Color(theme.primary).copy(alpha = 0.3f), Color.Transparent), center = sun, radius = w * 0.45f), w * 0.45f, sun)
    drawCircle(Color.White.copy(alpha = 0.95f), 18f * u, sun)
    val p = Native3D.path2
    for (i in 0 until 7) {
        val a = (-PI / 2 + (i - 3) * 0.45 + 0.04 * sin(t * 0.2 + i)).toFloat()
        val a2 = a + 0.1f
        p.reset(); p.moveTo(sun.x, sun.y); p.lineTo(sun.x + cos(a) * h, sun.y + sin(a) * h); p.lineTo(sun.x + cos(a2) * h, sun.y + sin(a2) * h); p.close()
        drawPath(p, Brush.radialGradient(listOf(Color.White.copy(alpha = 0.12f * (0.6f + 0.4f * sin(t * 0.3f + i))), Color.Transparent), center = sun, radius = h * 0.6f))
    }
    // far ridges (2D layers, parallax)
    for (layer in 0..2) {
        val shift = t * (2f + layer * 3f) * u + tx * (6f + layer * 8f) * u
        val col = mx(rock, fogC, 0.82f - layer * 0.18f)
        p.reset(); p.moveTo(0f, horizon + 2f)
        for (i in 0..36) {
            val x = w * i / 36f
            val xx = (x + shift) / (60f * u)
            p.lineTo(x, horizon - (26f + 30f * layer) * u * (0.4f + vnoise3(xx * (1.2f - layer * 0.25f), layer * 3.3f, 0.2f, 910))- 6f * u * vnoise3(xx * 4f, layer.toFloat(), 0.7f, 911))
        }
        p.lineTo(w, horizon + 2f); p.close(); drawPath(p, col)
    }
    // birds
    for (i in 0..4) {
        val bx = BackdropMath.wrap(hh(i, 920) * w + t * (10f + 4f * i) * u, w * 1.2f) - w * 0.1f
        val by = horizon * (0.3f + 0.3f * hh(i, 921)) + sin(t * 0.6f + i) * 5f * u
        val fl = sin(t * 6f + i * 1.3f) * 3f * u; val gs = 4.5f * u
        drawLine(Color(0xFF3A3346).copy(alpha = 0.7f), Offset(bx - gs, by - fl), Offset(bx, by), 1.2f * u, StrokeCap.Round)
        drawLine(Color(0xFF3A3346).copy(alpha = 0.7f), Offset(bx, by), Offset(bx + gs, by - fl), 1.2f * u, StrokeCap.Round)
    }
    // the 3D terrain: rows far → near, flat-shaded quads, height colours, depth fog
    val speed = 0.9f
    val dz = PK_DZ
    val camZ = t * speed
    val camX = -sin((camZ + 4f) * 0.15f) * 2.0f + tx * 0.6f // the camera flies along the winding valley
    val camH = 2.4f
    val f = w * 0.95f
    val cols = PK_COLS
    val rows = (30 * (0.6f + 0.4f * k)).toInt()
    val j0 = floor(camZ / dz).toInt() + 1
    var lX = -0.5f; var lY = 0.75f; var lZ = 0.45f
    val ll = sqrt(lX * lX + lY * lY + lZ * lZ); lX /= ll; lY /= ll; lZ /= ll
    val waterLevel = 0f
    for (r in rows - 1 downTo 0) {
        val ja = j0 + r; val jb = ja + 1 // jb is farther
        val za = ja * dz - camZ; val zb = jb * dz - camZ
        if (za < 0.25f) continue
        val fog = sstep(2f, rows * dz, za)
        for (i in 0 until cols) {
            val xa = (i - PK_COLS / 2) * PK_DX - camX; val xb = xa + PK_DX
            // slopes close to the camera are eased down a little so they never fill the screen
            val nA = 0.45f + 0.55f * sstep(0.6f, 3.5f, za); val nB = 0.45f + 0.55f * sstep(0.6f, 3.5f, zb)
            val h00 = max(terrainH(i, ja) * nA, waterLevel); val h10 = max(terrainH(i + 1, ja) * nA, waterLevel)
            val h01 = max(terrainH(i, jb) * nB, waterLevel); val h11 = max(terrainH(i + 1, jb) * nB, waterLevel)
            // face normal from the quad's diagonals
            val ax = PK_DX; val ay = h11 - h00; val az = dz
            val bx = -PK_DX; val by = h01 - h10; val bz = dz
            var nx = ay * bz - az * by; var ny = az * bx - ax * bz; var nz = ax * by - ay * bx
            if (ny < 0f) { nx = -nx; ny = -ny; nz = -nz }
            val nl = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-4f)
            val lam = ((nx * lX + ny * lY - nz * lZ) / nl).coerceIn(0f, 1f)
            val avgH = (h00 + h10 + h01 + h11) * 0.25f
            val isWater = h00 <= waterLevel && h10 <= waterLevel && h01 <= waterLevel && h11 <= waterLevel
            val base = when {
                isWater -> mx(water, Color.White, 0.25f * (0.5f + 0.5f * sin(t * 2f + i + ja)))
                avgH > 2.6f -> Color(0xFFF7F7FB)
                avgH > 1.5f -> mx(rock, Color(0xFFF2F2F7), sstep(2.0f, 2.6f, avgH))
                else -> mx(grass, rock, sstep(0.7f, 1.5f, avgH))
            }
            val shaded = if (isWater) base else mx(Color(0xFF2A2236), base, 0.35f + 0.75f * lam)
            val col = mx(shaded, fogC, fog * 0.92f)
            val s00x = w * 0.5f + xa * f / za; val s00y = horizon + (camH - h00) * f / za
            val s10x = w * 0.5f + xb * f / za; val s10y = horizon + (camH - h10) * f / za
            val s01x = w * 0.5f + xa * f / zb; val s01y = horizon + (camH - h01) * f / zb
            val s11x = w * 0.5f + xb * f / zb; val s11y = horizon + (camH - h11) * f / zb
            if (max(s00x, s01x) < -w * 0.2f || min(s10x, s11x) > w * 1.2f) continue
            if (min(min(s00y, s10y), min(s01y, s11y)) > h) continue
            face(s01x, s01y, s11x, s11y, s10x, s10y, s00x, s00y, col)
            // little pine trees on the green slopes (micro detail; grow with nearness)
            if (!isWater && avgH in 0.3f..1.4f && hh(i * 977 + ja, 940) > 0.72f && za < 14f) {
                val tx0 = (s00x + s11x) * 0.5f; val ty0 = (s00y + s11y) * 0.5f
                val th = 0.5f * f / ((za + zb) * 0.5f)
                val tcol = mx(Color(0xFF1F4D33), fogC, fog * 0.85f)
                tri3(tx0, ty0 - th, tx0 - th * 0.28f, ty0, tx0 + th * 0.28f, ty0, tcol)
                tri3(tx0, ty0 - th * 1.25f, tx0 - th * 0.2f, ty0 - th * 0.45f, tx0 + th * 0.2f, ty0 - th * 0.45f, tcol)
            }
        }
        // the river: a smooth ribbon on the valley floor, drawn row by row so nearer hills still hide it
        val wza = ja * dz; val wzb = jb * dz
        val rca = -sin(wza * 0.15f) * 2.0f - camX; val rcb = -sin(wzb * 0.15f) * 2.0f - camX
        val rw = 0.24f; val rh = 0.13f
        val shim = 0.5f + 0.5f * sin(t * 1.7f + ja * 0.9f)
        val rcol = mx(mx(mx(water, Color(0xFF3F7FC0), 0.5f), skyLow, 0.08f + 0.15f * shim), fogC, fog * 0.85f)
        face(w * 0.5f + (rcb - rw) * f / zb, horizon + (camH - rh) * f / zb, w * 0.5f + (rcb + rw) * f / zb, horizon + (camH - rh) * f / zb,
            w * 0.5f + (rca + rw) * f / za, horizon + (camH - rh) * f / za, w * 0.5f + (rca - rw) * f / za, horizon + (camH - rh) * f / za, rcol)
        if (za < 9f && hh(ja, 930) > 0.4f) {
            val gx = w * 0.5f + (rca + (hh(ja, 931) - 0.5f) * rw) * f / za; val gy = horizon + (camH - rh) * f / za
            drawLine(Color.White.copy(alpha = 0.6f * shim * (1f - fog)), Offset(gx - 6f * u, gy), Offset(gx + 6f * u, gy), 1.4f * u, StrokeCap.Round)
        }
    }
    // drifting mist bands over the valley
    for (m in 0..2) {
        val y = horizon + h * (0.04f + 0.09f * m) + sin(t * 0.2f + m) * 6f * u
        val xo = BackdropMath.wrap(t * (6f + 4f * m) * u, w)
        for (rep in -1..1) {
            val cx = xo + rep * w
            drawOval(Brush.radialGradient(listOf(fogC.copy(alpha = 0.40f - m * 0.08f), Color.Transparent), center = Offset(cx, y), radius = w * 0.45f), Offset(cx - w * 0.6f, y - 22f * u), Size(w * 1.2f, 44f * u))
        }
    }
    motes(t, k, Color.White, h * 0.1f, h * 0.75f, 22)
    lensFlare(sun, Color(0xFFFFE6CC), 0.8f)
    finish3D(t, 0.8f)
}
