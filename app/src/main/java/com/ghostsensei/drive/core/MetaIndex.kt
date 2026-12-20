package com.ghostsensei.drive.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Ghost Drive's own layer on top of Saved Messages: folders, stars, display names,
 * custom per-folder item order ("My order"), playlists, video bookmarks, and playback resume positions.
 * Stored as a small gzipped JSON file in Saved Messages so it survives reinstall or switching phones.
 */
@Serializable
data class MetaIndex(
    val format: String = FORMAT,
    val version: Int = 3,
    val updatedAt: Long = 0,
    val folders: List<MetaFolder> = emptyList(),
    val items: Map<String, ItemMeta> = emptyMap(),
    val order: Map<String, List<String>> = emptyMap(),
    val playlists: List<MetaPlaylist> = emptyList(),
    /** v2.9.24: the Bin (key -> time it went in), so binned files stay in the Bin after a reinstall or on another phone. */
    val bin: Map<String, Long> = emptyMap(),
    /** v2.9.24: "Delete forever" keys (still in Telegram, hidden from Ghost Drive). */
    val removed: Map<String, Long> = emptyMap(),
    /** v2.9.24: the "Auto-delete after 30 days" toggle; null = not recorded by the phone that wrote it. */
    val binAutoEmpty: Boolean? = null,
) {
    companion object {
        const val FORMAT = "ghostdrive-meta"
        const val FILE_NAME = "ghostdrive-index.json.gz"
        const val CAPTION = "#ghostdrive index (Ghost Drive app ke folders/stars/order/playlists). Delete mat karna."
        const val ROOT_ORDER_KEY = "root"
    }
}

@Serializable
data class MetaFolder(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val createdAt: Long = 0,
    val starred: Boolean = false,
)

@Serializable
data class VideoBookmark(
    val timeMs: Long,
    val label: String = "",
)

@Serializable
data class MetaPlaylist(
    val id: String,
    val name: String,
    val itemIds: List<Long> = emptyList(),
    val createdAt: Long = 0,
)

@Serializable
data class ItemMeta(
    val folder: String? = null,
    val star: Boolean = false,
    val name: String? = null,
    val bookmarks: List<VideoBookmark> = emptyList(),
    val resumeMs: Long = 0L,
    /** v2.3: lower-quality copies of this video (hidden documents in Saved Messages). Older indexes have none. */
    val renditions: List<Rendition> = emptyList(),
    /** v2.9: a split file (> Telegram's per-file limit): every part's message id in order, part 1 (this item) first. */
    val parts: List<Long> = emptyList(),
) {
    val isEmpty: Boolean
        get() = folder == null && !star && name == null && bookmarks.isEmpty() && resumeMs <= 0L && renditions.isEmpty() && parts.isEmpty()
}

object MetaCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    fun encode(m: MetaIndex): ByteArray {
        val cleaned = m.copy(
            items = m.items.filterValues { !it.isEmpty },
            order = m.order.filterValues { it.isNotEmpty() },
        )
        val raw = json.encodeToString(MetaIndex.serializer(), cleaned).toByteArray(Charsets.UTF_8)
        val bos = ByteArrayOutputStream(raw.size / 3 + 64)
        GZIPOutputStream(bos).use { it.write(raw) }
        return bos.toByteArray()
    }

    /** Accepts gzipped or plain JSON. Throws if it isn't a Ghost Drive index. */
    fun decode(bytes: ByteArray): MetaIndex {
        val isGzip = bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()
        val text = if (isGzip) GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }.toString(Charsets.UTF_8)
        else bytes.toString(Charsets.UTF_8)
        val m = json.decodeFromString(MetaIndex.serializer(), text)
        require(m.format == MetaIndex.FORMAT) { "Not a Ghost Drive index" }
        return repair(m)
    }

    fun encodeBookmarks(list: List<VideoBookmark>): String =
        if (list.isEmpty()) "" else json.encodeToString(kotlinx.serialization.builtins.ListSerializer(VideoBookmark.serializer()), list)

    fun decodeBookmarks(raw: String): List<VideoBookmark> =
        if (raw.isBlank()) emptyList()
        else runCatching { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(VideoBookmark.serializer()), raw) }.getOrDefault(emptyList())

    /** Drops folder cycles / dangling parents so a damaged index can never hang the UI. */
    fun repair(m: MetaIndex): MetaIndex {
        val ids = m.folders.map { it.id }.toSet()
        val byId = m.folders.associateBy { it.id }
        val fixed = m.folders.distinctBy { it.id }.map { f ->
            var p = f.parentId
            val seen = mutableSetOf(f.id)
            var ok = true
            while (p != null) {
                if (p !in ids || !seen.add(p)) { ok = false; break }
                p = byId[p]?.parentId
            }
            if (ok) f else f.copy(parentId = null)
        }
        val items = m.items.mapValues { (_, v) ->
            val r = v.renditions.filter { it.height > 0 && it.messageId != 0L }.distinctBy { it.height }.sortedByDescending { it.height }
            val v2 = if (r.size != v.renditions.size || r != v.renditions) v.copy(renditions = r) else v
            if (v2.folder != null && v2.folder !in ids) v2.copy(folder = null) else v2
        }
        val validOrder = m.order.filterKeys { it == MetaIndex.ROOT_ORDER_KEY || it in ids }
            .mapValues { (_, list) -> list.distinct() }
        return m.copy(folders = fixed, items = items, order = validOrder)
    }

    /** Folder id path from root to [folderId] (inclusive). */
    fun pathOf(folderId: String?, folders: Map<String, MetaFolder>): List<MetaFolder> {
        val out = ArrayList<MetaFolder>()
        var cur = folderId
        val seen = HashSet<String>()
        while (cur != null && seen.add(cur)) {
            val f = folders[cur] ?: break
            out.add(0, f)
            cur = f.parentId
        }
        return out
    }

    /** All folder ids inside [rootId], including itself. */
    fun descendants(rootId: String, folders: Collection<MetaFolder>): Set<String> {
        val byParent = folders.groupBy { it.parentId }
        val out = LinkedHashSet<String>()
        val stack = ArrayDeque(listOf(rootId))
        while (stack.isNotEmpty()) {
            val id = stack.removeLast()
            if (out.add(id)) byParent[id]?.forEach { stack.addLast(it.id) }
        }
        return out
    }
}
