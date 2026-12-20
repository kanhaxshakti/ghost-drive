package com.ghostsensei.drive.ui

/** All async thumbnail work carries its source identities, never a later global repository. */
internal class ThumbnailScope(
    val account: String,
    val generation: Long,
    private val repository: Any,
    private val preferences: Any,
    private val connection: Any?,
    private val database: Any,
    val ownerId: Long? = null,
) {
    override fun equals(other: Any?): Boolean = other is ThumbnailScope &&
        account == other.account && generation == other.generation && ownerId == other.ownerId &&
        repository === other.repository && preferences === other.preferences &&
        connection === other.connection && database === other.database

    override fun hashCode(): Int {
        var h = (account.hashCode() * 31 + generation.hashCode()) * 31 + (ownerId?.hashCode() ?: 0)
        for (source in arrayOf(repository, preferences, connection, database)) h = h * 31 + System.identityHashCode(source)
        return h
    }
}

internal data class ThumbnailKey(val scope: ThumbnailScope, val messageId: Long)

internal data class ThumbnailValue<T>(val key: ThumbnailKey, val value: T) {
    fun visibleFor(expected: ThumbnailKey?): T? = value.takeIf { key == expected }
}

/** Testable gate used by both actual cache publication and async UI delivery. */
internal inline fun <T> thumbnailIfCurrent(expected: ThumbnailScope, current: () -> ThumbnailScope?, action: () -> T): T? {
    if (current() != expected) return null
    val result = action()
    return result.takeIf { current() == expected }
}

/** Stable across process/repository/client reconstruction, only after a Telegram owner is known. */
internal fun thumbnailDiskNamespace(account: String, generation: Long, verifiedOwnerId: Long?): String? {
    if (verifiedOwnerId == null || verifiedOwnerId <= 0 || account.isBlank()) return null
    val accountHash = java.security.MessageDigest.getInstance("SHA-256").digest(account.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    return "owner-$accountHash-$verifiedOwnerId-$generation"
}
