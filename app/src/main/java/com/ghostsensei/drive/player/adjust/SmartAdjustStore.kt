package com.ghostsensei.drive.player.adjust

import android.content.Context

/**
 * Global default look + optional per-video look (keyed by the Telegram message id), JSON in SharedPreferences.
 * Nothing is written to the video; nothing is re-encoded.
 */
class SmartAdjustStore(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The look for this video and whether it came from "remember for this video". */
    fun load(itemId: Long): Pair<AdjustState, Boolean> {
        AdjustJson.decode(sp.getString(itemKey(itemId), null))?.let { return it to true }
        return (AdjustJson.decode(sp.getString(KEY_GLOBAL, null)) ?: AdjustState.NEUTRAL) to false
    }

    /** Saves to the video (remember on) or as the global default (remember off — the video's own entry is dropped). */
    fun save(itemId: Long, state: AdjustState, rememberForVideo: Boolean) {
        val e = sp.edit()
        if (rememberForVideo && itemId != 0L) {
            e.putString(itemKey(itemId), AdjustJson.encode(state))
        } else {
            e.remove(itemKey(itemId))
            if (state.isNeutral) e.remove(KEY_GLOBAL) else e.putString(KEY_GLOBAL, AdjustJson.encode(state))
        }
        trimItems(e)
        e.apply()
    }

    /** Keeps at most [MAX_ITEMS] per-video entries (oldest ids dropped) so prefs stay tiny. */
    private fun trimItems(e: android.content.SharedPreferences.Editor) {
        val keys = sp.all.keys.filter { it.startsWith(ITEM_PREFIX) }
        if (keys.size <= MAX_ITEMS) return
        keys.sortedBy { it.removePrefix(ITEM_PREFIX).toLongOrNull() ?: 0L }.take(keys.size - MAX_ITEMS).forEach { e.remove(it) }
    }

    private fun itemKey(id: Long) = ITEM_PREFIX + id

    /** v2.9.10 Filter Manage: saved order (unknown names dropped, new categories appended) + hidden set. */
    fun categoryOrder(): List<String> = CategoryPrefs.order(sp.getString(KEY_CAT_ORDER, null))
    fun hiddenCategories(): Set<String> = CategoryPrefs.hidden(sp.getString(KEY_CAT_HIDDEN, null))
    fun saveCategories(order: List<String>, hidden: Set<String>) {
        sp.edit().putString(KEY_CAT_ORDER, order.joinToString(",")).putString(KEY_CAT_HIDDEN, hidden.joinToString(",")).apply()
    }

    companion object {
        const val PREFS = "smart_adjust"
        const val KEY_GLOBAL = "global"
        const val ITEM_PREFIX = "item_"
        const val MAX_ITEMS = 300
        const val KEY_CAT_ORDER = "cat_order"
        const val KEY_CAT_HIDDEN = "cat_hidden"
    }
}

/** Pure parsing for the Filter Manage prefs (unit-tested). */
object CategoryPrefs {
    fun order(saved: String?): List<String> {
        val known = Presets.CATEGORIES
        val l = saved?.split(',')?.map { it.trim() }?.filter { it in known }?.distinct().orEmpty()
        return l + known.filter { it !in l }
    }
    fun hidden(saved: String?): Set<String> {
        val h = saved?.split(',')?.map { it.trim() }?.filter { it in Presets.CATEGORIES }?.toSet().orEmpty()
        return if (h.size >= Presets.CATEGORIES.size) emptySet() else h
    }
}
