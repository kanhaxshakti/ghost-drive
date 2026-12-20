package com.ghostsensei.drive.player

import android.content.Context

/** v2.6: Ghost Player settings that survive closing the player (MX keeps them too). Local only. */
class PlayerPrefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("ghost_player", Context.MODE_PRIVATE)

    var subSizeSp: Float
        get() = sp.getFloat("sub_size", 20f).coerceIn(12f, 42f)
        set(v) = sp.edit().putFloat("sub_size", v).apply()
    var subColor: Int
        get() = sp.getInt("sub_color", 0xFFFFFFFF.toInt())
        set(v) = sp.edit().putInt("sub_color", v).apply()
    var subBg: String
        get() = sp.getString("sub_bg", SubBgStyle.OUTLINE.name) ?: SubBgStyle.OUTLINE.name
        set(v) = sp.edit().putString("sub_bg", v).apply()
    var subBottomPadDp: Float
        get() = sp.getFloat("sub_pad", 36f).coerceIn(8f, 160f)
        set(v) = sp.edit().putFloat("sub_pad", v).apply()
    var backgroundPlay: Boolean
        get() = sp.getBoolean("bg_play", false)
        set(v) = sp.edit().putBoolean("bg_play", v).apply()
    var autoPip: Boolean
        get() = sp.getBoolean("auto_pip", true)
        set(v) = sp.edit().putBoolean("auto_pip", v).apply()
    var controlsTimeoutSec: Int
        get() = sp.getInt("controls_timeout", 4).coerceIn(2, 8)
        set(v) = sp.edit().putInt("controls_timeout", v).apply()
}
