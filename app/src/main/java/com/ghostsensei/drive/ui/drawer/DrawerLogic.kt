package com.ghostsensei.drive.ui.drawer

import com.ghostsensei.drive.core.FileKind

/** v2.7 drawer: pure maths (no Android) for the Bin, the Storage breakdown and Recent. Unit-tested. */

const val DAY_MS = 24L * 60 * 60 * 1000

object BinMath {
    const val AUTO_EMPTY_DAYS = 30

    /** Keys ("m:<id>" / "f:<id>") whose bin time is [days] or more days before [now]. */
    fun expired(entries: Map<String, Long>, now: Long, days: Int = AUTO_EMPTY_DAYS): List<String> =
        entries.filter { (_, at) -> at > 0 && now - at >= days * DAY_MS }.keys.toList()

    /** Whole days left before auto-delete (0 = goes on the next app start). */
    fun daysLeft(deletedAt: Long, now: Long, days: Int = AUTO_EMPTY_DAYS): Int {
        val left = deletedAt + days * DAY_MS - now
        if (left <= 0) return 0
        return ((left + DAY_MS - 1) / DAY_MS).toInt().coerceIn(0, days)
    }

    /** Ids of binned folders plus every folder inside them. [parentOf] = folderId -> parentId. */
    fun hiddenFolders(binKeys: Set<String>, parentOf: Map<String, String?>): Set<String> {
        val binned = binKeys.filter { it.startsWith("f:") }.map { it.removePrefix("f:") }.toSet()
        if (binned.isEmpty()) return emptySet()
        val out = HashSet<String>()
        for (id in parentOf.keys) {
            var cur: String? = id
            var guard = 0
            while (cur != null && guard++ < 64) {
                if (cur in binned) { out += id; break }
                cur = parentOf[cur]
            }
        }
        out += binned
        return out
    }

    fun isFileHidden(messageId: Long, folderId: String?, binKeys: Set<String>, hiddenFolders: Set<String>): Boolean =
        "m:$messageId" in binKeys || (folderId != null && folderId in hiddenFolders)

    /** Compact storage: "key=time" joined by ';' (keys never contain ';' or '='). Bad parts are skipped. */
    fun encode(entries: Map<String, Long>): String = entries.entries.joinToString(";") { "${it.key}=${it.value}" }

    fun decode(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, Long>()
        for (part in raw.split(';')) {
            val i = part.lastIndexOf('=')
            if (i <= 0) continue
            val k = part.substring(0, i).trim()
            val v = part.substring(i + 1).trim().toLongOrNull() ?: continue
            if ((k.startsWith("m:") || k.startsWith("f:")) && k.length > 2) out[k] = v
        }
        return out
    }
}

enum class StorageCategory { VIDEOS, PHOTOS, DOCUMENTS, AUDIO, OTHER }

data class StorageSlice(val category: StorageCategory, val bytes: Long, val count: Int, val fraction: Float)

data class StorageBreakdown(val totalBytes: Long, val totalCount: Int, val slices: List<StorageSlice>)

object StorageMath {
    fun categoryOf(kind: String): StorageCategory =
        when (runCatching { FileKind.valueOf(kind) }.getOrDefault(FileKind.OTHER)) {
            FileKind.VIDEO -> StorageCategory.VIDEOS
            FileKind.IMAGE -> StorageCategory.PHOTOS
            FileKind.PDF, FileKind.DOC, FileKind.SHEET, FileKind.SLIDES, FileKind.TEXT, FileKind.CODE -> StorageCategory.DOCUMENTS
            FileKind.AUDIO -> StorageCategory.AUDIO
            else -> StorageCategory.OTHER
        }

    /** [items] = (kind, size). Every category is present (count 0 when empty), in a fixed order; fractions sum to 1 (or all 0). */
    fun breakdown(items: List<Pair<String, Long>>): StorageBreakdown {
        val bytes = LongArray(StorageCategory.entries.size)
        val counts = IntArray(StorageCategory.entries.size)
        for ((kind, size) in items) {
            val c = categoryOf(kind).ordinal
            bytes[c] += size.coerceAtLeast(0)
            counts[c]++
        }
        val total = bytes.sum()
        val slices = StorageCategory.entries.map { c ->
            StorageSlice(c, bytes[c.ordinal], counts[c.ordinal], if (total > 0) bytes[c.ordinal].toFloat() / total else 0f)
        }
        return StorageBreakdown(total, items.size, slices)
    }
}

object RecentMath {
    /** When the file was last touched: opened by the user, else added. */
    fun touchedAt(lastOpenedAt: Long, date: Long): Long = maxOf(lastOpenedAt, date)

    /** Newest first; ties broken by the newer message id. [items] = (messageId, lastOpenedAt, date). Returns ids. */
    fun order(items: List<Triple<Long, Long, Long>>, limit: Int = 100): List<Long> =
        items.sortedWith(compareByDescending<Triple<Long, Long, Long>> { touchedAt(it.second, it.third) }.thenByDescending { it.first })
            .take(limit).map { it.first }

    /** Groups for the Recent screen: today, this week, earlier (by touchedAt vs [now]). */
    fun bucket(touched: Long, now: Long): Int = when {
        now - touched < DAY_MS -> 0
        now - touched < 7 * DAY_MS -> 1
        else -> 2
    }
}
