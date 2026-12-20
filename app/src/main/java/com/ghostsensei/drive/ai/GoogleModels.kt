package com.ghostsensei.drive.ai

/**
 * v2.9.13 (Kanha, Nov 4 1:08 AM: his new "AQ." key hit "key limit" — v2.9.15: the subtitle list is gone with AI subtitles).
 * Measured with his own key that night: every model 2.9.12 tried was gone or busy for a NEW key —
 * 2.5-flash 404 "no longer available to new users", 2.0-flash 404, 2.5-flash-lite 404, flash-latest 503 "high demand"
 * (after 50 s), flash-lite-latest 400 because 2.9.12 sent thinkingBudget:0. Working: 3.1-flash-lite (1.5 s per 24 s clip),
 * 3.5-flash-lite (1.9 s), flash-lite-latest without the thinking field. The free limit is 15 requests/min PER MODEL, and a
 * 429 says how long to wait ("retryDelay": "51s").
 *
 * So: lite models first, every refusal (404/400/429/5xx/timeout) moves on to the next model at once, and a model that
 * refused rests for a while (a 429 for exactly the time it asked) instead of being asked again and again.
 */
object GoogleModels {
    /** AI chat: same idea, the newest lite model first. */
    val CHAT = listOf(
        "gemini-3.1-flash-lite", "gemini-3.5-flash-lite", "gemini-flash-lite-latest",
        "gemini-3.5-flash", "gemini-flash-latest", "gemini-2.5-flash-lite", "gemini-2.5-flash",
    )

    /** Only the explicit 2.5 models take thinkingBudget:0; "-latest" names now point at models that refuse it (400). */
    fun thinkingOff(model: String): Boolean = model.startsWith("gemini-2.5")

    /** How long a 429 asks us to wait: "retryDelay": "51s" or "Please retry in 51.47s" → ms; null when it doesn't say. */
    fun retryDelayMs(body: String): Long? {
        Regex("\"retryDelay\"\\s*:\\s*\"(\\d+(?:\\.\\d+)?)s\"").find(body)?.let { return (it.groupValues[1].toDouble() * 1000).toLong() }
        Regex("retry in (\\d+(?:\\.\\d+)?)\\s*s", RegexOption.IGNORE_CASE).find(body)?.let { return (it.groupValues[1].toDouble() * 1000).toLong() }
        return null
    }

    /** A per-day limit (not per-minute): that model rests much longer. */
    fun isPerDay(body: String): Boolean = body.contains("PerDay") || body.contains("per day", ignoreCase = true)
}

/**
 * Which model to ask next, and which models are resting. Pure and clock-driven (unit-tested); one per key engine.
 * [perMinute] keeps us under the free per-model limit ourselves, so a 429 is rare in the first place.
 */
class ModelRotation(
    private val models: List<String>,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val perMinute: Int = 12,
) {
    enum class Why { GONE, BAD_REQUEST, QUOTA, BUSY }

    private val restUntil = HashMap<String, Long>()
    private val sent = HashMap<String, ArrayDeque<Long>>()
    @Volatile var preferred: String? = null
        private set

    /** Models to try now, best first (the last one that worked leads). */
    @Synchronized fun order(): List<String> {
        val now = clock()
        return (listOfNotNull(preferred) + models).distinct().filter { (restUntil[it] ?: 0L) <= now && underLimit(it, now) }
    }

    /** Ms until some model can be asked again (0 = now). */
    @Synchronized fun waitMs(): Long {
        val now = clock()
        return models.minOf { m ->
            val rest = (restUntil[m] ?: 0L) - now
            val q = sent[m]
            val win = if (q != null && q.size >= perMinute) q.first() + 60_000 - now else 0L
            maxOf(0L, rest, win)
        }
    }

    @Synchronized fun onSent(model: String) {
        val now = clock()
        val q = sent.getOrPut(model) { ArrayDeque() }
        q.addLast(now); trim(q, now)
    }

    @Synchronized fun onSuccess(model: String) { preferred = model; restUntil.remove(model) }

    /** Records a refusal; the model rests for a time that fits the reason. */
    @Synchronized fun onFailure(model: String, why: Why, retryAfterMs: Long? = null, perDay: Boolean = false) {
        val now = clock()
        val rest = when (why) {
            Why.GONE -> 6 * 3_600_000L            // not available for this key: don't ask again this session
            Why.BAD_REQUEST -> 10 * 60_000L      // this model refuses our request shape
            Why.QUOTA -> if (perDay) 3_600_000L else (retryAfterMs ?: 60_000L).coerceIn(5_000L, 120_000L)
            Why.BUSY -> 20_000L                  // overloaded / too slow: other models first for a bit
        }
        restUntil[model] = now + rest
        if (preferred == model) preferred = null
    }

    private fun underLimit(m: String, now: Long): Boolean {
        val q = sent[m] ?: return true
        trim(q, now)
        return q.size < perMinute
    }

    private fun trim(q: ArrayDeque<Long>, now: Long) { while (q.isNotEmpty() && q.first() <= now - 60_000) q.removeFirst() }

    companion object {
        /** HTTP answer → why a model refused (null = not a model problem: a bad key or region stops everything). */
        fun why(code: Int, reason: String): Why? = when {
            reason == "bad_key" || reason == "region" -> null
            code == 429 || reason == "quota" -> Why.QUOTA
            code == 404 || reason == "model_missing" -> Why.GONE
            code == 400 || reason == "bad_request" -> Why.BAD_REQUEST
            code >= 500 || reason == "busy" -> Why.BUSY
            else -> Why.BUSY
        }
    }
}
