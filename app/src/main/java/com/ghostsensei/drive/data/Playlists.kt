package com.ghostsensei.drive.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * v2.9.33 (Kanha: "playlist ka option Ghost Drive mein bana do"): playlists of videos inside Ghost Drive.
 * A playlist is a name and the Saved-Messages message ids of its videos, kept on this phone only (SharedPreferences).
 * Nothing is written to Telegram; removing a video from a playlist never touches the file.
 */
object PlaylistMath {
    /** Name as typed: trimmed, at most 60 characters; empty = not allowed. */
    fun cleanName(name: String): String? = name.trim().take(60).takeIf { it.isNotEmpty() }

    /** Adds [messageId] once, at the end. */
    fun add(ids: List<Long>, messageId: Long): List<Long> = if (messageId in ids) ids else ids + messageId

    /** Removes every occurrence of [messageId]. */
    fun remove(ids: List<Long>, messageId: Long): List<Long> = ids.filterNot { it == messageId }
}

data class Playlist(val id: String, val name: String, val messageIds: List<Long>)

object Playlists {
    private const val PREFS = "ghost_playlists"
    private const val KEY = "lists"

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(ctx: Context): List<Playlist> = parse(prefs(ctx).getString(KEY, null))

    fun create(ctx: Context, name: String): Playlist? {
        val n = PlaylistMath.cleanName(name) ?: return null
        val p = Playlist(java.util.UUID.randomUUID().toString(), n, emptyList())
        save(ctx, all(ctx) + p)
        return p
    }

    fun delete(ctx: Context, id: String) = save(ctx, all(ctx).filterNot { it.id == id })

    /** Adds the video to the playlist; false when the playlist is gone. */
    fun add(ctx: Context, id: String, messageId: Long): Boolean = update(ctx, id) { it.copy(messageIds = PlaylistMath.add(it.messageIds, messageId)) }

    fun remove(ctx: Context, id: String, messageId: Long): Boolean = update(ctx, id) { it.copy(messageIds = PlaylistMath.remove(it.messageIds, messageId)) }

    private fun update(ctx: Context, id: String, f: (Playlist) -> Playlist): Boolean {
        val list = all(ctx)
        if (list.none { it.id == id }) return false
        save(ctx, list.map { if (it.id == id) f(it) else it })
        return true
    }

    private fun save(ctx: Context, list: List<Playlist>) {
        prefs(ctx).edit().putString(KEY, encode(list)).apply()
    }

    internal fun encode(list: List<Playlist>): String {
        val a = JSONArray()
        list.forEach { p ->
            val ids = JSONArray()
            p.messageIds.forEach { ids.put(it) }
            a.put(JSONObject().put("id", p.id).put("name", p.name).put("ids", ids))
        }
        return a.toString()
    }

    internal fun parse(s: String?): List<Playlist> {
        if (s.isNullOrBlank()) return emptyList()
        return runCatching {
            val a = JSONArray(s)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                val ids = o.getJSONArray("ids")
                Playlist(o.getString("id"), o.getString("name"), (0 until ids.length()).map { ids.getLong(it) })
            }
        }.getOrDefault(emptyList())
    }
}
