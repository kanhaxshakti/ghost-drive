package com.ghostsensei.drive.player

/** A completed subtitle read can only change the still-open video and latest selection. */
class SubtitleRequestGate {
    class Token internal constructor(
        internal val generation: Long,
        val videoId: Long,
        val accountId: String,
        internal val repository: Any,
    )
    private var generation = 0L
    fun begin(videoId: Long, accountId: String, repository: Any): Token =
        Token(++generation, videoId, accountId, repository)
    fun cancel() { generation++ }
    fun accepts(token: Token, videoId: Long, accountId: String, repository: Any): Boolean =
        token.generation == generation && token.videoId == videoId &&
            token.accountId == accountId && token.repository === repository
}
