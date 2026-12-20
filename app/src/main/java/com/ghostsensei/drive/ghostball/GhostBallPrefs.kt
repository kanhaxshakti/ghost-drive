package com.ghostsensei.drive.ghostball

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.ghostsensei.drive.player.adjust.AdjustJson
import com.ghostsensei.drive.player.adjust.AdjustState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** v2.9.19 Ghost Ball settings, in their own SharedPreferences ("ghost_ball"). Default: OFF. No screen content is ever stored. */
class GhostBallPrefs(context: Context) {
    private val sp: SharedPreferences = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(): GbSettings {
        val d = GbSettings()
        return GbSettings(
            enabled = sp.getBoolean(K_ENABLED, d.enabled),
            side = runCatching { GbSide.valueOf(sp.getString(K_SIDE, d.side.name) ?: d.side.name) }.getOrDefault(d.side),
            yFraction = GhostBallLogic.clampY(sp.getFloat(K_Y, d.yFraction)),
            effect = AdjustJson.decode(sp.getString(K_EFFECT, null)) ?: AdjustState.NEUTRAL,
        )
    }

    fun save(s: GbSettings) = sp.edit {
        putBoolean(K_ENABLED, s.enabled); putString(K_SIDE, s.side.name); putFloat(K_Y, s.yFraction)
        putString(K_EFFECT, AdjustJson.encode(s.effect))
    }

    var enabled: Boolean
        get() = sp.getBoolean(K_ENABLED, false)
        set(v) { sp.edit { putBoolean(K_ENABLED, v) } }

    /** Battery-optimisation / autostart hint shown once. */
    var keepAliveAsked: Boolean
        get() = sp.getBoolean(K_KEEPALIVE_ASKED, false)
        set(v) { sp.edit { putBoolean(K_KEEPALIVE_ASKED, v) } }

    /** v2.9.21: the "Ye phone thoda slow hai" message was shown (once per phone). */
    var slowWarned: Boolean
        get() = sp.getBoolean(K_SLOW_WARNED, false)
        set(v) { sp.edit { putBoolean(K_SLOW_WARNED, v) } }

    companion object {
        const val FILE = "ghost_ball"
        private const val K_ENABLED = "enabled"
        private const val K_SIDE = "side"
        private const val K_Y = "y"
        private const val K_EFFECT = "effect"
        private const val K_KEEPALIVE_ASKED = "keepalive_asked"
        private const val K_SLOW_WARNED = "slow_warned"
    }
}

/** Process-wide state, so the Settings switch and the wheel show the truth. */
object GhostBallState {
    enum class Layer { NONE, COLOUR, COPY }
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()
    private val _layer = MutableStateFlow(Layer.NONE)
    val layer: StateFlow<Layer> = _layer.asStateFlow()
    internal fun setRunning(v: Boolean) { _running.value = v; if (!v) _layer.value = Layer.NONE }
    internal fun setLayer(l: Layer) { _layer.value = l }
}
