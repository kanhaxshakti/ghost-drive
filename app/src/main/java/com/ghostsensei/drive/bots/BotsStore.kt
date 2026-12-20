package com.ghostsensei.drive.bots

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Tiny key-value seam so the store is testable without Android. */
interface BotsKv {
    fun getString(key: String): String?
    fun putString(key: String, value: String?)
}

private class SpKv(context: Context) : BotsKv {
    private val sp = context.getSharedPreferences(BotsStore.PREFS_FILE, Context.MODE_PRIVATE)
    override fun getString(key: String): String? = sp.getString(key, null)
    override fun putString(key: String, value: String?) { sp.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply() }
}

/**
 * v2.9.9: starred bots + the 18+ answer. Prefs file "ghost_bots":
 *  - "starred"  : usernames, newline separated (lowercase)
 *  - "adult_ok" : "yes" | "no" (missing = not asked yet)
 */
class BotsStore(private val kv: BotsKv) {
    companion object {
        const val PREFS_FILE = "ghost_bots"
        const val KEY_STARRED = "starred"
        const val KEY_ADULT = "adult_ok"
        @Volatile private var inst: BotsStore? = null
        fun get(context: Context): BotsStore = inst ?: synchronized(this) { inst ?: BotsStore(SpKv(context.applicationContext)).also { inst = it } }
    }

    private val _starred = MutableStateFlow(readStarred())
    /** Starred bot usernames (lowercase). The Starred tab's "Bots" section reads this. */
    val starred: StateFlow<Set<String>> = _starred.asStateFlow()

    private val _adult = MutableStateFlow(readAdult())
    /** null = not asked yet, true = 18+, false = under 18 / no. */
    val adultAnswer: StateFlow<Boolean?> = _adult.asStateFlow()

    val adultAllowed: Boolean get() = _adult.value == true

    private fun readStarred(): Set<String> =
        kv.getString(KEY_STARRED).orEmpty().split('\n').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

    private fun readAdult(): Boolean? = when (kv.getString(KEY_ADULT)) { "yes" -> true; "no" -> false; else -> null }

    fun isStarred(username: String) = username.lowercase() in _starred.value

    @Synchronized fun toggleStar(username: String): Boolean {
        val u = username.trim().removePrefix("@").lowercase()
        if (u.isEmpty()) return false
        val now = _starred.value.toMutableSet()
        val on = if (u in now) { now.remove(u); false } else { now.add(u); true }
        kv.putString(KEY_STARRED, now.sorted().joinToString("\n").ifEmpty { null })
        _starred.value = now
        return on
    }

    /** Settings → "18+ bots": set true/false, or null to ask again next time. */
    @Synchronized fun setAdult(answer: Boolean?) {
        kv.putString(KEY_ADULT, when (answer) { true -> "yes"; false -> "no"; null -> null })
        _adult.value = answer
    }

    /** Ask only when the directory actually has 18+ content and the user hasn't answered. */
    fun shouldAskAdult(dir: BotDirectory?): Boolean = dir?.hasAdult == true && _adult.value == null
}
