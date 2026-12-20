package com.ghostsensei.drive.ui.v3

import android.app.ActivityManager
import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive

enum class UiModeV3 { CLASSIC, PREMIUM }

/** FULL = 30 fps, every particle. CALM = 20 fps, fewer particles, softer. OFF = a still frame (zero battery). */
enum class MotionV3 { FULL, CALM, OFF }

/**
 * Settings → Appearance (own small prefs file, like MotionSettings, so it works before Graph is ready).
 * Keys in "ghost_themes_v3": theme_v3 (id or ""), ui_mode (CLASSIC|PREMIUM), motion (FULL|CALM|OFF), buddy (bool).
 */
object ThemeV3Prefs {
    const val FILE = "ghost_themes_v3"
    const val KEY_THEME = "theme_v3"
    const val KEY_UI = "ui_mode"
    const val KEY_MOTION = "motion"
    const val KEY_BUDDY = "buddy"

    private val _theme = MutableStateFlow<String?>(null)
    val themeId: StateFlow<String?> = _theme
    private val _ui = MutableStateFlow(UiModeV3.CLASSIC)
    val uiMode: StateFlow<UiModeV3> = _ui
    private val _motion = MutableStateFlow(MotionV3.FULL)
    val motion: StateFlow<MotionV3> = _motion
    private val _buddy = MutableStateFlow(true)
    val buddy: StateFlow<Boolean> = _buddy
    /** v2.9.15: the Motion a phone gets without Premium (the old first-run default: Still on a weak phone, else Full). */
    @Volatile var defaultMotion: MotionV3 = MotionV3.FULL
        private set
    @Volatile private var loaded = false

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val p = sp(ctx)
        _theme.value = p.getString(KEY_THEME, null)?.takeIf { ThemeCatalogV3.BY_ID.containsKey(it) }
        // v2.9.13: one UI for everyone (Classic screens + the full theme look); an old "Premium" choice is migrated silently
        if (p.contains(KEY_UI)) p.edit().remove(KEY_UI).apply()
        _ui.value = UiModeV3.CLASSIC
        // first run on a weak / battery-saver phone → calm by default (user can still pick Full)
        defaultMotion = if (DeviceMotion.lowEnd(ctx)) MotionV3.OFF else MotionV3.FULL
        _motion.value = p.getString(KEY_MOTION, null)?.let { s -> MotionV3.entries.firstOrNull { it.name == s } } ?: defaultMotion
        _buddy.value = p.getBoolean(KEY_BUDDY, true)
    }

    fun setTheme(ctx: Context, id: String?) {
        val v = id?.takeIf { ThemeCatalogV3.BY_ID.containsKey(it) }
        sp(ctx).edit().putString(KEY_THEME, v ?: "").apply(); _theme.value = v
    }
    /** v2.9.13: kept for old callers; the app has one UI now, so this always stays CLASSIC. */
    @Suppress("UNUSED_PARAMETER") fun setUiMode(ctx: Context, m: UiModeV3) { _ui.value = UiModeV3.CLASSIC }
    fun setMotion(ctx: Context, m: MotionV3) { sp(ctx).edit().putString(KEY_MOTION, m.name).apply(); _motion.value = m }
    fun setBuddy(ctx: Context, on: Boolean) { sp(ctx).edit().putBoolean(KEY_BUDDY, on).apply(); _buddy.value = on }

    /** Test hook: forget the loaded state. */
    fun resetForTest() { loaded = false; defaultMotion = MotionV3.FULL; _theme.value = null; _ui.value = UiModeV3.CLASSIC; _motion.value = MotionV3.FULL; _buddy.value = true }
}

/** Phone facts that turn animation down on their own. */
object DeviceMotion {
    fun lowEnd(ctx: Context): Boolean = runCatching {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        am.isLowRamDevice || am.memoryClass < 128
    }.getOrDefault(false)

    fun powerSave(ctx: Context): Boolean = runCatching { (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isPowerSaveMode }.getOrDefault(false)

    fun systemAnimOff(ctx: Context): Boolean =
        runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)

    /** The effective level: the user's choice, lowered by battery saver / "remove animations" / the app's Animation Off. */
    fun effective(ctx: Context, chosen: MotionV3, appAnimOff: Boolean): MotionV3 = when {
        chosen == MotionV3.OFF || appAnimOff || systemAnimOff(ctx) -> MotionV3.OFF
        // v2.9.19 (Kanha: live theme lagaya par ghoom nahi raha): battery saver no longer freezes a live theme —
        // it keeps moving at the calm level (20 fps, fewer particles) instead of stopping.
        powerSave(ctx) -> MotionV3.CALM
        else -> chosen
    }
}

/** While something covers the whole screen (player, gallery, PDF), the backdrop stops drawing. */
object BackdropGate {
    val covered = MutableStateFlow(0)
    /** v2.9.13 lag fix: true while a main list is being scrolled/flung — the scene holds still meanwhile. */
    val scrolling = MutableStateFlow(false)

    @Composable
    fun Scrolling(state: androidx.compose.foundation.gestures.ScrollableState) {
        androidx.compose.runtime.LaunchedEffect(state) {
            try { androidx.compose.runtime.snapshotFlow { state.isScrollInProgress }.collect { scrolling.value = it } }
            finally { scrolling.value = false }
        }
    }

    /** Call from any full-screen composable: the backdrop pauses while it is on screen. */
    @Composable
    fun Cover(active: Boolean = true) {
        DisposableEffect(active) {
            if (active) covered.value = covered.value + 1
            onDispose { if (active) covered.value = (covered.value - 1).coerceAtLeast(0) }
        }
    }
}

/** A still frame that looks good for every backdrop (used for Motion Off and screenshots). */
const val STILL_T = 7.3f

/**
 * Seconds since start, advancing only while [running] and the screen is RESUMED (app in front).
 * Throttled to [fps]; the draw lambdas read it, so only the draw phase reruns — no recomposition per frame.
 */
@Composable
fun rememberThemeClock(running: Boolean, fps: Int = 30, speedMultiplier: Float = 1f): State<Float> {
    val time = remember { mutableFloatStateOf(STILL_T) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lstate by lifecycle.currentStateFlow.collectAsState()
    val go = running && lstate.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(go, fps, speedMultiplier) {
        if (!go) return@LaunchedEffect
        val frameNs = 1_000_000_000L / fps.coerceIn(5, 60)
        var last = 0L
        var next = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (last == 0L) { last = now; next = now + frameNs }
                if (now >= next) {
                    val dt = now - last
                    time.floatValue = (time.floatValue + dt.coerceAtMost(100_000_000L) / 1e9f * speedMultiplier.coerceIn(.25f, 2f)) % 3600f
                    last = now
                    // Keep the display-aligned deadline, not now+period. Small vsync jitter
                    // must not turn a nominal 30fps theme into alternating 20/30fps frames.
                    next += ((now - next) / frameNs + 1L) * frameNs
                }
            }
        }
    }
    return time
}

/** Current v3 theme (null = the original Ghost look) and the clock, for any screen that wants them. */
val LocalThemeV3 = staticCompositionLocalOf<ThemeV3?> { null }
val LocalThemeClock = staticCompositionLocalOf<State<Float>> { mutableFloatStateOf(STILL_T) }
val LocalUiModeV3 = staticCompositionLocalOf { UiModeV3.CLASSIC }
val LocalMotionV3 = staticCompositionLocalOf { MotionV3.FULL }

object ThemeV3Engine {
    private fun mix(a: Color, b: Color, t: Float) = BackdropMath.mix(a, b, t)
    private fun lum(c: Color) = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue

    /** Material colours from a v3 theme. With an animated backdrop the background is see-through (the layer paints it). */
    fun scheme(t: ThemeV3, backdropBehind: Boolean): ColorScheme {
        val p = Color(t.primary); val s = Color(t.secondary); val bg = Color(t.bg); val sf = Color(t.surface); val on = Color(t.onBg)
        val toward = if (t.dark) Color.White else Color.Black
        val onP = if (lum(p) > 0.55f) Color(0xFF111116) else Color.White
        val onS = if (lum(s) > 0.55f) Color(0xFF111116) else Color.White
        val base = if (t.dark) darkColorScheme() else lightColorScheme()
        return base.copy(
            primary = p, onPrimary = onP,
            primaryContainer = mix(p, sf, if (t.dark) 0.72f else 0.80f), onPrimaryContainer = mix(p, on, 0.45f),
            secondary = s, onSecondary = onS,
            secondaryContainer = mix(s, sf, if (t.dark) 0.75f else 0.82f), onSecondaryContainer = mix(s, on, 0.5f),
            tertiary = s, onTertiary = onS, tertiaryContainer = mix(s, sf, 0.75f), onTertiaryContainer = mix(s, on, 0.5f),
            background = if (backdropBehind) bg.copy(alpha = 0.30f) else bg, onBackground = on,
            surface = sf, onSurface = on,
            surfaceVariant = mix(sf, toward, 0.06f), onSurfaceVariant = mix(on, sf, 0.32f),
            surfaceContainerLowest = mix(sf, bg, 0.5f), surfaceContainerLow = sf,
            surfaceContainer = mix(sf, toward, 0.04f), surfaceContainerHigh = mix(sf, toward, 0.08f),
            surfaceContainerHighest = mix(sf, toward, 0.12f),
            outline = mix(on, sf, 0.55f), outlineVariant = mix(on, sf, 0.82f),
            inverseSurface = on, inverseOnSurface = sf, inversePrimary = mix(p, toward, 0.3f),
            surfaceTint = p,
        )
    }

    /** Card shapes carry the family's character: pixel = square, neon = cut corners, ink = brush-like uneven corners. */
    fun shapes(t: ThemeV3): Shapes {
        val c = t.corner.toFloat()
        fun r(k: Float): CornerBasedShape = when {
            t.card == CardStyle.PIXEL -> RoundedCornerShape((c * k).coerceAtMost(3f).dp)
            t.family == ThemeFamily.NEON -> CutCornerShape((c * k * 0.9f).coerceAtLeast(3f).dp)
            t.card == CardStyle.INK -> RoundedCornerShape(topStart = (c * k * 1.5f).dp, topEnd = (c * k * 0.45f).dp, bottomEnd = (c * k * 1.5f).dp, bottomStart = (c * k * 0.45f).dp)
            else -> RoundedCornerShape((c * k).dp)
        }
        return Shapes(extraSmall = r(0.5f), small = r(0.75f), medium = r(1f), large = r(1.5f), extraLarge = r(2f))
    }

    fun fontFamily(f: TypeFace): FontFamily = when (f) {
        TypeFace.SANS -> FontFamily.SansSerif
        TypeFace.SERIF -> FontFamily.Serif
        TypeFace.MONO -> FontFamily.Monospace
        TypeFace.CONDENSED -> runCatching { FontFamily(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL)) }.getOrDefault(FontFamily.SansSerif)
    }

    /** Type: the family's face on titles (body stays readable sans unless the theme is mono/pixel). */
    fun typography(t: ThemeV3, base: Typography = Typography()): Typography {
        val title = fontFamily(t.face)
        val body = if (t.face == TypeFace.MONO) FontFamily.Monospace else FontFamily.SansSerif
        val (w, ls) = when (t.family) {
            ThemeFamily.NEON -> FontWeight.SemiBold to 1.2f
            ThemeFamily.GHOST_PRIME -> FontWeight.Medium to 0.4f
            ThemeFamily.MINIMAL_LIGHT -> FontWeight.Light to 0f
            ThemeFamily.RETRO_PIXEL -> FontWeight.Bold to 0.6f
            ThemeFamily.ANIME_INK -> FontWeight.Bold to 0.2f
            ThemeFamily.THREE_D -> FontWeight.Bold to 0.5f
            else -> FontWeight.SemiBold to 0f
        }
        fun ti(s: TextStyle) = s.copy(fontFamily = title, fontWeight = w, letterSpacing = ls.sp)
        fun bo(s: TextStyle) = s.copy(fontFamily = body)
        return base.copy(
            displayLarge = ti(base.displayLarge), displayMedium = ti(base.displayMedium), displaySmall = ti(base.displaySmall),
            headlineLarge = ti(base.headlineLarge), headlineMedium = ti(base.headlineMedium), headlineSmall = ti(base.headlineSmall),
            titleLarge = ti(base.titleLarge), titleMedium = bo(base.titleMedium).copy(fontWeight = FontWeight.Medium), titleSmall = bo(base.titleSmall),
            bodyLarge = bo(base.bodyLarge), bodyMedium = bo(base.bodyMedium), bodySmall = bo(base.bodySmall),
            labelLarge = bo(base.labelLarge), labelMedium = bo(base.labelMedium), labelSmall = bo(base.labelSmall),
        )
    }

    /** v2.9.13: how much of the theme's background colour lies over its scene on the main screens (scene stays visible). */
    fun veilAlpha(t: ThemeV3): Float = if (t.backdrop == Backdrop.NONE) 1f else if (t.dark) 0.22f else 0.30f

    fun particleDensity(m: MotionV3) = if (m == MotionV3.CALM) 0.6f else 1f
    fun fps(m: MotionV3) = if (m == MotionV3.CALM) 20 else 30
}

/**
 * The animated layer + the theme's locals. Put it around app content (GhostTheme does this when a v3 theme
 * is applied). [enabled] false = static still frame (e.g. external player activity).
 */
@Composable
fun ThemeV3Host(theme: ThemeV3, uiMode: UiModeV3, enabled: Boolean = true, content: @Composable BoxScope.() -> Unit) {
    val ctx = LocalContext.current
    remember(ctx) { ThemeV3Prefs.load(ctx.applicationContext ?: ctx); 0 }
    val storedMotion by ThemeV3Prefs.motion.collectAsState()
    val storedBuddy by ThemeV3Prefs.buddy.collectAsState()
    // v2.9.16: Motion / Ghost buddy / 3D tilt are free for everyone (no Premium)
    val chosen = storedMotion
    val buddyOn = storedBuddy
    val covered by BackdropGate.covered.collectAsState()
    val scrolling by BackdropGate.scrolling.collectAsState()
    val appAnim = com.ghostsensei.drive.ui.motionCfg()
    val motion = remember(chosen, appAnim.off) { DeviceMotion.effective(ctx, chosen, appAnim.off) }
    val running = enabled && theme.isAnimated && motion != MotionV3.OFF && covered == 0 && !scrolling
    val clock = rememberThemeClock(running, ThemeV3Engine.fps(motion), if (appAnim.off) 0f else 1f / appAnim.speed.mult)
    // 3D themes: gentle tilt parallax from the gravity sensor, only while animating at Full motion and the switch is on.
    remember(ctx) { Tilt3D.load(ctx.applicationContext ?: ctx); 0 }
    val tiltStored by Tilt3D.enabled.collectAsState()
    val tiltOn = tiltStored
    // v2.9.15 tilt fix: the sensor stays on while a list scrolls (it only stops writing), so the scene never jumps back
    // to the middle each time scrolling starts; it is off when the scene is hidden/paused, on battery saver, or tilt is off.
    TiltSensorEffect(enabled && theme.isAnimated && motion == MotionV3.FULL && covered == 0 && tiltOn && theme.family == ThemeFamily.THREE_D)
    // Premium UI keeps the theme but calmer: fewer particles, buddy lives in the header instead.
    val dens = if (uiMode == UiModeV3.PREMIUM) 0.5f else ThemeV3Engine.particleDensity(motion)
    ThemeV3Frame(theme, uiMode, clock, dens, buddyOn, motion, covered == 0, content)
}

/** The layer itself, with the time given (ThemeV3Host feeds its clock; previews/tests feed a fixed time). */
@Composable
fun ThemeV3Frame(
    theme: ThemeV3, uiMode: UiModeV3, clock: State<Float>, density: Float = 1f, buddyOn: Boolean = true,
    motion: MotionV3 = MotionV3.FULL, visible: Boolean = true, content: @Composable BoxScope.() -> Unit,
) {
    val showBuddy = buddyOn && uiMode == UiModeV3.CLASSIC && theme.mascot != MascotLook.NONE
    val body = mascotBody(theme); val ink = mascotInk(theme)
    androidx.compose.runtime.CompositionLocalProvider(
        LocalThemeV3 provides theme, LocalThemeClock provides clock, LocalUiModeV3 provides uiMode, LocalMotionV3 provides motion,
    ) {
        Box(Modifier.fillMaxSize()) {
            if (visible) Spacer(
                Modifier.fillMaxSize().drawBehind {
                    val t = clock.value
                    drawBackdrop(theme, t, density)
                    if (showBuddy) {
                        val u = size.width / 360f
                        drawGhost(Offset(size.width * 0.12f, size.height * 0.80f), 46f * u, t, body, ink, Color(theme.primary), theme.mascot, seed = 1, alpha = 0.92f)
                    }
                },
            ) else Spacer(Modifier.fillMaxSize().background(Color(theme.bg)))
            content()
        }
    }
}

/** A themed card surface: the family's card style (soft / outline / glow / pixel / ink / flat). */
fun Modifier.themeCard(theme: ThemeV3?, shape: Shape, fallback: Color): Modifier {
    if (theme == null) return this.background(fallback, shape)
    val sf = Color(theme.surface); val p = Color(theme.primary); val on = Color(theme.onBg)
    return when (theme.card) {
        CardStyle.SOFT -> this.background(sf.copy(alpha = if (theme.dark) 0.86f else 0.94f), shape)
        CardStyle.FLAT -> this.background(sf, shape)
        CardStyle.OUTLINE -> this.background(sf.copy(alpha = 0.9f), shape).border(1.dp, p.copy(alpha = 0.55f), shape)
        CardStyle.GLOW -> this.drawBehind {
            for (g in 1..3) drawRoundRect(p.copy(alpha = 0.07f), topLeft = Offset(-g * 2.5f, -g * 2.5f),
                size = androidx.compose.ui.geometry.Size(size.width + g * 5f, size.height + g * 5f),
                cornerRadius = CornerRadius(theme.corner * density + g * 2.5f), style = Stroke(5f))
        }.background(sf.copy(alpha = 0.9f), shape).border(1.dp, p.copy(alpha = 0.75f), shape)
        CardStyle.PIXEL -> this.drawBehind {
            drawRect(p, topLeft = Offset(4.dp.toPx(), 4.dp.toPx()), size = size)
        }.background(sf, RectangleShape).border(2.dp, on.copy(alpha = 0.85f), RectangleShape)
        CardStyle.INK -> this.drawWithContent {
            drawContent()
        }.drawBehind {
            drawRoundRect(on.copy(alpha = 0.85f), topLeft = Offset(3.dp.toPx(), 3.5.dp.toPx()), size = size, cornerRadius = CornerRadius(theme.corner * density))
        }.background(sf, shape).border(1.5.dp, on.copy(alpha = 0.85f), shape)
    }
}
