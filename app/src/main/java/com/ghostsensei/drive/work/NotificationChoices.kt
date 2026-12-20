package com.ghostsensei.drive.work

import android.content.Context

/** App-level optional notices only. Never changes Android channel importance or foreground obligations. */
object NotificationChoices {
    const val AI = "ai"
    const val DONE = "done"
    private fun prefs(context: Context) = context.getSharedPreferences("notification_choices", Context.MODE_PRIVATE)
    fun enabled(context: Context, channel: String): Boolean = prefs(context).getBoolean("all_optional", true) && prefs(context).getBoolean(channel, true)
    fun allEnabled(context: Context): Boolean = prefs(context).getBoolean("all_optional", true)
    fun setAll(context: Context, enabled: Boolean) { prefs(context).edit().putBoolean("all_optional", enabled).apply() }
    fun set(context: Context, channel: String, enabled: Boolean) { require(channel == AI || channel == DONE); prefs(context).edit().putBoolean(channel, enabled).apply() }
    fun effective(appEnabled: Boolean, localEnabled: Boolean, channelEnabled: Boolean): Boolean = appEnabled && localEnabled && channelEnabled
}
