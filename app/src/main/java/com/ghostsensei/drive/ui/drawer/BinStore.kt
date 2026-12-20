package com.ghostsensei.drive.ui.drawer

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * v2.7 Bin. Kept on this phone in its own prefs file ("ghost_drawer"), so the Room schema does not change.
 * v2.9.6: Ghost Drive never deletes anything in Telegram. "Delete forever", "Empty bin" and the 30-day auto-empty
 * move the key from the Bin to [removed]: the item is hidden from Ghost Drive on this phone for good, and the file
 * itself stays in the user's Telegram Saved Messages.
 * v2.9.24: every change also goes into the index in Saved Messages ([onChanged] asks for an index upload), and an
 * index read from Telegram brings the Bin, the "forever" list and the auto-delete toggle back ([applyRemote]).
 */
class BinStore(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("ghost_drawer", Context.MODE_PRIVATE)

    private val _entries = MutableStateFlow(BinMath.decode(runCatching { sp.getString("bin", "") }.getOrNull()))
    val entries: StateFlow<Map<String, Long>> = _entries.asStateFlow()

    private val _removed = MutableStateFlow(BinMath.decode(runCatching { sp.getString("removed", "") }.getOrNull()))
    /** Keys taken out of Ghost Drive with "Delete forever" (still in Telegram). */
    val removed: StateFlow<Map<String, Long>> = _removed.asStateFlow()

    private val _autoEmpty = MutableStateFlow(sp.getBoolean("bin_auto_empty", true))
    val autoEmpty: StateFlow<Boolean> = _autoEmpty.asStateFlow()

    @Synchronized fun add(keys: Collection<String>, now: Long = System.currentTimeMillis()) {
        if (keys.isEmpty()) return
        val next = LinkedHashMap(_entries.value)
        keys.forEach { next[it] = now }
        save(next)
    }

    @Synchronized fun remove(keys: Collection<String>) {
        if (keys.isEmpty()) return
        save(BinBatch.afterRestore(_entries.value, keys))   // v2.9.22: one write, one update for the whole batch
    }

    /** v2.9.6 "Delete forever": out of the Bin, hidden from Ghost Drive for good. Nothing is sent to Telegram. */
    @Synchronized fun forget(keys: Collection<String>, now: Long = System.currentTimeMillis()) {
        if (keys.isEmpty()) return
        val next = LinkedHashMap(_removed.value)
        keys.forEach { next[it] = now }
        sp.edit().putString("removed", BinMath.encode(next)).apply()
        _removed.value = next
        save(_entries.value - keys.toSet())
    }

    fun setAutoEmpty(on: Boolean) {
        sp.edit().putBoolean("bin_auto_empty", on).apply()
        _autoEmpty.value = on
        onChanged?.invoke()
    }

    /**
     * v2.9.24: takes the Bin state read from the index in Saved Messages. The "forever" list is merged (never shrinks
     * on this phone); the Bin itself and the toggle follow the index, which is the newest copy the phones share.
     */
    @Synchronized fun applyRemote(remoteBin: Map<String, Long>, remoteRemoved: Map<String, Long>, remoteAutoEmpty: Boolean?) {
        val removed = LinkedHashMap(_removed.value)
        removed.putAll(remoteRemoved)
        sp.edit().putString("removed", BinMath.encode(removed)).apply()
        _removed.value = removed
        val bin = LinkedHashMap(remoteBin.filterKeys { it !in removed.keys })
        sp.edit().putString("bin", BinMath.encode(bin)).apply()
        _entries.value = bin
        remoteAutoEmpty?.let {
            sp.edit().putBoolean("bin_auto_empty", it).apply()
            _autoEmpty.value = it
        }
    }

    private fun save(m: Map<String, Long>) {
        sp.edit().putString("bin", BinMath.encode(m)).apply()
        _entries.value = m
        onChanged?.invoke()
    }

    companion object {
        @Volatile private var inst: BinStore? = null
        /** v2.9.24: set by the app container; asks for the Saved Messages index to be uploaded after a Bin change. */
        @Volatile var onChanged: (() -> Unit)? = null
        fun get(context: Context): BinStore = inst ?: synchronized(this) { inst ?: BinStore(context).also { inst = it } }
    }
}
