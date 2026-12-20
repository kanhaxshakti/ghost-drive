package com.ghostsensei.drive.ui

import android.provider.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

/** v2.9.9 (Kanha): Settings → Animation. Speed (Off | Slow | Smooth | Fast) × style (Smooth | Bouncy | Fade). */
enum class AnimSpeed(val mult: Float) { OFF(0f), SLOW(1.5f), SMOOTH(1f), FAST(0.6f) }
enum class AnimStyle { SMOOTH, BOUNCY, FADE, SLIDE, ZOOM }
data class MotionCfg(val speed: AnimSpeed = AnimSpeed.SMOOTH, val style: AnimStyle = AnimStyle.SMOOTH) {
    val off: Boolean get() = speed == AnimSpeed.OFF
    fun ms(base: Int): Int = if (off) 0 else (base * speed.mult).toInt().coerceAtLeast(1)
}

object MotionSettings {
    private const val FILE = "ghost_ui"
    private val _cfg = kotlinx.coroutines.flow.MutableStateFlow(MotionCfg())
    val cfg: kotlinx.coroutines.flow.StateFlow<MotionCfg> = _cfg
    val now: MotionCfg get() = if (systemMotionDisabled()) _cfg.value.copy(speed = AnimSpeed.OFF) else _cfg.value
    private var application: android.content.Context? = null
    private fun systemMotionDisabled(): Boolean = application?.let { ctx ->
        runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    } ?: false
    @Volatile private var loaded = false

    /** Reads the saved choice; with nothing saved, the phone's "Remove animations" (animator scale 0) means Off. */
    fun load(ctx: android.content.Context) {
        application = ctx.applicationContext ?: ctx
        if (loaded) return
        loaded = true
        val sp = ctx.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE)
        val sp1 = sp.getString("anim_speed", null)?.let { s -> AnimSpeed.entries.firstOrNull { it.name == s } } ?: AnimSpeed.SMOOTH
        val st = sp.getString("anim_style", null)?.let { s -> AnimStyle.entries.firstOrNull { it.name == s } } ?: AnimStyle.SMOOTH
        _cfg.value = MotionCfg(sp1, st)
    }
    fun set(ctx: android.content.Context, speed: AnimSpeed = now.speed, style: AnimStyle = now.style) {
        // Only an explicit global choice unifies legacy decorative motion. Loading never widens it.
        com.ghostsensei.drive.ui.v3.ThemeV3Prefs.load(ctx)
        ctx.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).edit()
            .putString("anim_speed", speed.name).putString("anim_style", style.name).apply()
        com.ghostsensei.drive.ui.v3.ThemeV3Prefs.setMotion(ctx,
            if (speed == AnimSpeed.OFF) com.ghostsensei.drive.ui.v3.MotionV3.OFF
            else com.ghostsensei.drive.ui.v3.MotionV3.FULL)
        _cfg.value = MotionCfg(speed, style)
    }
}

/** Current motion choice, including live Android accessibility animation changes. */
@Composable
fun motionCfg(): MotionCfg {
    val ctx = LocalContext.current
    remember(ctx) { MotionSettings.load(ctx.applicationContext ?: ctx); 0 }
    val c by MotionSettings.cfg.collectAsState()
    fun readSystemOff() = runCatching {
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)
    var systemOff by remember(ctx) { mutableStateOf(readSystemOff()) }
    DisposableEffect(ctx) {
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { systemOff = readSystemOff() }
        }
        val resolver = ctx.contentResolver
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return if (systemOff) c.copy(speed = AnimSpeed.OFF) else c
}

