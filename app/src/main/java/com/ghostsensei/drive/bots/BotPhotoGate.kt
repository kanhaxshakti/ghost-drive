package com.ghostsensei.drive.bots

/**
 * v2.9.20 Bot profile photos — the pure decision part (JVM-tested in BotPhotoV2920Test).
 *
 * Who may fetch a bot's real Telegram photo, and when:
 * - only while the person is logged in and the row is on screen ([decide] gets both),
 * - at most [maxConcurrent] fetches at the same time (others wait their turn),
 * - each username at most once per app run (a found photo, "no photo" and errors are remembered),
 * - a FLOOD_WAIT (Telegram "too many requests") is never retried: that bot keeps its letter circle
 *   and no new fetch starts until Telegram's wait time is over,
 * - other errors (offline, timeout) keep the letter circle and may try again after [errorCooldownMs].
 * The letter circle is always the placeholder; a photo only replaces it once it is on disk.
 */
class BotPhotoGate(
    val maxConcurrent: Int = 3,
    private val errorCooldownMs: Long = 120_000L,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    sealed interface State {
        data object Unknown : State
        data object Loading : State
        data class Ready(val path: String) : State
        data object NoPhoto : State
        /** [until] = 0 means never again in this app run (FLOOD_WAIT). */
        data class Failed(val until: Long) : State
    }

    enum class Decision { START, WAIT, SKIP }

    private val states = HashMap<String, State>()
    private var running = 0
    private var floodUntil = 0L

    @Synchronized fun running(): Int = running
    @Synchronized fun floodPausedUntil(): Long = floodUntil

    @Synchronized fun state(username: String): State {
        val k = key(username)
        val s = states[k] ?: return State.Unknown
        if (s is State.Failed && s.until in 1..now()) { states.remove(k); return State.Unknown }
        return s
    }

    /** Path of a photo that is already known, else null (letter circle). */
    @Synchronized fun readyPath(username: String): String? = (states[key(username)] as? State.Ready)?.path

    /**
     * START = a slot was taken, the caller fetches now and must end with exactly one of
     * [onReady] / [onNoPhoto] / [onError] / [onCancelled]. WAIT = try again a bit later.
     * SKIP = nothing to fetch (not logged in, off screen, already known, failed, FLOOD_WAIT pause).
     */
    @Synchronized fun decide(username: String, loggedIn: Boolean, visible: Boolean): Decision {
        if (key(username).isEmpty() || !loggedIn || !visible) return Decision.SKIP
        return when (state(username)) {
            State.Unknown -> when {
                now() < floodUntil -> Decision.SKIP
                running >= maxConcurrent -> Decision.WAIT
                else -> { running++; states[key(username)] = State.Loading; Decision.START }
            }
            State.Loading -> Decision.WAIT
            else -> Decision.SKIP
        }
    }

    /** A photo found earlier (e.g. saved path still on disk) — no network needed. */
    @Synchronized fun remember(username: String, path: String) {
        val k = key(username)
        if (k.isNotEmpty() && path.isNotBlank() && states[k] !is State.Loading) states[k] = State.Ready(path)
    }

    @Synchronized fun onReady(username: String, path: String) = finish(username, if (path.isBlank()) State.NoPhoto else State.Ready(path))
    @Synchronized fun onNoPhoto(username: String) = finish(username, State.NoPhoto)

    @Synchronized fun onError(username: String, code: Int, message: String?) {
        val wait = floodWaitSeconds(code, message)
        if (wait != null) {
            floodUntil = maxOf(floodUntil, now() + wait * 1000L)
            finish(username, State.Failed(0L))
        } else if (code == 400) {
            finish(username, State.NoPhoto)          // USERNAME_NOT_OCCUPIED / USERNAME_INVALID: no such bot
        } else {
            finish(username, State.Failed(now() + errorCooldownMs))
        }
    }

    /** The row left the screen mid-fetch: free the slot, nothing remembered. */
    @Synchronized fun onCancelled(username: String) {
        val k = key(username)
        if (states[k] == State.Loading) { states.remove(k); if (running > 0) running-- }
    }

    private fun finish(username: String, s: State) {
        val k = key(username)
        if (states[k] == State.Loading && running > 0) running--
        states[k] = s
    }

    companion object {
        fun key(username: String): String = username.trim().removePrefix("@").lowercase()

        /** Seconds Telegram asks to wait, or null when this is not a FLOOD_WAIT. */
        fun floodWaitSeconds(code: Int, message: String?): Long? {
            val m = message.orEmpty()
            val flood = code == 429 || code == 420 || m.contains("FLOOD_WAIT", ignoreCase = true) || m.contains("Too Many Requests", ignoreCase = true)
            if (!flood) return null
            val n = Regex("(?i)(?:retry after|FLOOD_WAIT_)\\s*(\\d+)").find(m)?.groupValues?.get(1)?.toLongOrNull()
            return (n ?: 600L).coerceIn(1L, 86_400L)
        }
    }
}
