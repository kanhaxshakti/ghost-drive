package com.ghostsensei.drive.core

import kotlinx.serialization.Serializable

/**
 * A low-quality copy of a video made by v2.3 ("rendition"). v2.4 removed the feature: copies are hidden from lists,
 * deleted once from Saved Messages, and this type stays only so older/newer indexes keep decoding.
 */
@Serializable
data class Rendition(
    val height: Int,
    val messageId: Long,
    val size: Long = 0L,
    val bitrate: Long = 0L,
    val width: Int = 0,
)

/** The caption that marks a rendition message, so it stays hidden even if the index is lost. */
object RenditionTag {
    const val TAG = "#gd-rendition"
    private val re = Regex("""#gd-rendition\s+of:(-?\d+)\s+h:(\d+)""")

    fun caption(originalMessageId: Long, height: Int): String =
        "$TAG of:$originalMessageId h:$height\nGhost Drive low-quality copy (${height}p). Delete mat karna."

    fun isRendition(caption: String?): Boolean = caption != null && caption.contains(TAG)

    /** (original message id, height) from a rendition caption, or null. */
    fun parse(caption: String?): Pair<Long, Int>? {
        val m = re.find(caption ?: return null) ?: return null
        val id = m.groupValues[1].toLongOrNull() ?: return null
        val h = m.groupValues[2].toIntOrNull() ?: return null
        return id to h
    }
}


/** Hides rendition documents from every list (drive, search, photos, recent, starred). */
object RenditionFilter {
    /** Message ids that are a rendition of something, according to the index. */
    fun linkedIds(items: Map<String, ItemMeta>): Set<Long> =
        items.values.flatMapTo(HashSet()) { m -> m.renditions.map { it.messageId } }

    fun isHidden(messageId: Long, caption: String?, linked: Set<Long>): Boolean =
        messageId in linked || RenditionTag.isRendition(caption)

    fun <T> visible(list: List<T>, linked: Set<Long>, id: (T) -> Long, caption: (T) -> String?): List<T> =
        list.filterNot { isHidden(id(it), caption(it), linked) }
}




/** v2.4 cleanup: which of v2.3's copy messages may be deleted. Never a drive item, never the original itself. */
object RenditionPurge {
    /** What looking a message up returned. */
    sealed interface Lookup {
        /** The message exists; [caption] is its document caption ("" for anything that is not a document). */
        data class Found(val caption: String) : Lookup
        /** Telegram says the message no longer exists (404). */
        data object Gone : Lookup
        /** Network/other error: we don't know what it is, so it is never deleted. */
        data object Unknown : Lookup
    }

    /** [delete]: confirmed tagged copies to delete; [dropRows]: rows whose message is already gone; [retryLater]: some lookups failed. */
    data class Plan(val delete: List<Long>, val dropRows: List<Long>, val retryLater: Boolean)

    fun plan(rows: List<Pair<Long, Long>>, driveItemIds: Set<Long>, lookup: (Long) -> Lookup): Plan {
        val del = ArrayList<Long>(); val drop = ArrayList<Long>(); var retry = false
        for ((msgId, originalId) in rows) {
            if (msgId in driveItemIds || msgId == originalId) continue
            when (val l = lookup(msgId)) {
                is Lookup.Found -> if (RenditionTag.parse(l.caption) != null) del += msgId
                Lookup.Gone -> drop += msgId
                Lookup.Unknown -> retry = true
            }
        }
        return Plan(del, drop, retry)
    }
}
