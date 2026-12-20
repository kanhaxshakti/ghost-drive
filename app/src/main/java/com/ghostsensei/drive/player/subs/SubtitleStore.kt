package com.ghostsensei.drive.player.subs

import android.content.Context
import com.ghostsensei.drive.player.PlayerPrefs

/** Minimal key-value surface so the store is testable on the JVM (SharedPreferences in the app). */
interface SubKv {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}

/** v2.9.10: what is remembered for ONE video (keyed by its Telegram message id). */
data class VideoSubState(
    val offsetMs: Long = 0L,
    val speed: Float = 1f,
    val enabled: Boolean = true,
) {
    /** v2.9.15: AI subtitles are gone — an old ";a=" (auto subtitle file) entry is ignored when read and dropped on save. */
    fun encode(): String = "o=$offsetMs;s=$speed;e=${if (enabled) 1 else 0}"

    val isDefault: Boolean get() = offsetMs == 0L && SubTiming.sameSpeed(speed, 1f) && enabled

    companion object {
        fun decode(s: String?): VideoSubState? {
            if (s.isNullOrBlank()) return null
            val m = s.split(';').mapNotNull { p -> p.indexOf('=').takeIf { it > 0 }?.let { p.substring(0, it) to p.substring(it + 1) } }.toMap()
            return VideoSubState(
                offsetMs = (m["o"]?.toLongOrNull() ?: 0L).coerceIn(-600_000L, 600_000L),
                speed = SubTiming.clampSpeed(m["s"]?.toFloatOrNull() ?: 1f),
                enabled = m["e"] != "0",
            )
        }
    }
}

/**
 * v2.9.10: subtitle look = one global default (every video), sync / speed / on-off = per video.
 * At most [MAX_VIDEOS] videos are remembered (oldest dropped).
 */
class SubtitleStore(private val kv: SubKv, private val legacy: (() -> SubStyle)? = null) {

    var defaultStyle: SubStyle
        get() = SubStyle.decode(kv.get(KEY_STYLE)) ?: legacy?.invoke() ?: SubStyle()
        set(v) = kv.put(KEY_STYLE, v.clamped().encode())

    fun video(messageId: Long): VideoSubState = VideoSubState.decode(kv.get(KEY_VIDEO + messageId)) ?: VideoSubState()

    fun saveVideo(messageId: Long, state: VideoSubState) {
        val order = kv.get(KEY_ORDER).orEmpty().split(',').filter { it.isNotBlank() && it != messageId.toString() }.toMutableList()
        if (state.isDefault) {
            kv.put(KEY_VIDEO + messageId, null)
        } else {
            kv.put(KEY_VIDEO + messageId, state.encode())
            order += messageId.toString()
        }
        while (order.size > MAX_VIDEOS) kv.put(KEY_VIDEO + order.removeAt(0), null)
        kv.put(KEY_ORDER, order.joinToString(","))
    }

    companion object {
        const val MAX_VIDEOS = 500
        private const val KEY_STYLE = "style_default"
        private const val KEY_VIDEO = "v."
        private const val KEY_ORDER = "order"

        /** The app's store: prefs "ghost_subs"; the first run carries over the 2.9.9 look from PlayerPrefs. */
        fun of(context: Context): SubtitleStore {
            val sp = context.applicationContext.getSharedPreferences("ghost_subs", Context.MODE_PRIVATE)
            val kv = object : SubKv {
                override fun get(key: String): String? = sp.getString(key, null)
                override fun put(key: String, value: String?) {
                    sp.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
                }
            }
            val pp = PlayerPrefs(context)
            return SubtitleStore(kv) { SubStyle.fromLegacy(pp.subSizeSp, pp.subColor, pp.subBg, pp.subBottomPadDp) }
        }
    }
}
