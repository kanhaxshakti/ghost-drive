package com.ghostsensei.drive.ui

import android.content.Context

/** v2.9.9: custom order per section (Photos, Videos …) after a drag-reorder; unknown/new items keep their place at the end. */
object SectionOrder {
    private const val FILE = "ghost_section_order"
    fun keys(ctx: Context, section: String): List<String> =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(section, null)?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()
    fun save(ctx: Context, section: String, keys: List<String>) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(section, keys.take(20000).joinToString("\n")).apply()
    }
    fun clear(ctx: Context, section: String) { ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().remove(section).apply() }
    fun <T> apply(saved: List<String>, items: List<T>, key: (T) -> String): List<T> {
        if (saved.isEmpty()) return items
        val pos = HashMap<String, Int>(saved.size * 2).apply { saved.forEachIndexed { i, k -> put(k, i) } }
        val known = items.filter { key(it) in pos }.sortedBy { pos[key(it)] }
        val fresh = items.filter { key(it) !in pos }
        return fresh + known   // brand-new items show first (newest), the arranged ones after in the user's order
    }
}
