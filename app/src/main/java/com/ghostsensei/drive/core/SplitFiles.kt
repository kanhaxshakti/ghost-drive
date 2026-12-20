package com.ghostsensei.drive.core

/**
 * v2.9 auto-split ("2 GB ke upar ka kuch kar, jaise Google Drive mein hota hai").
 *
 * A file bigger than Telegram's per-file limit (2000 MiB, 4000 MiB with Premium) is uploaded as N documents
 * ("Movie.mkv.001", ".002", …, the usual split-file naming, so they can also be joined by any split/join tool).
 * Every part's caption carries one machine line + one human line:
 *
 *   #gd-split g:1a2b3c4d5e6f i:2/3 t:5368709120 m:video/x-matroska n:Movie.mkv
 *   Part 2/3 · Movie.mkv · 5.0 GB — Ghost Drive mein ek file ki tarah khulegi
 *
 * Part 1 is the drive item (shown with the original name and the total size); parts 2..N are hidden like the old
 * renditions. The caption tag is the source of truth (works even if the index is lost); the index also lists the
 * part message ids ([ItemMeta.parts]).
 */
object SplitTag {
    const val TAG = "#gd-split"
    private val RE = Regex("""#gd-split\s+g:([0-9a-f]{6,32})\s+i:(\d{1,4})/(\d{1,4})\s+t:(\d{1,15})(?:\s+h:([0-9a-f]{64}))?(?:\s+m:(\S+))?\s+n:(.+)""")

    data class Info(
        val group: String,
        val index: Int,       // 1-based
        val count: Int,
        val total: Long,
        val mime: String,
        val name: String,
        val sha256: String = "",
    ) {
        val isHead get() = index == 1
    }

    fun line(i: Info): String {
        val sb = StringBuilder(TAG).append(" g:").append(i.group).append(" i:").append(i.index).append('/').append(i.count)
            .append(" t:").append(i.total)
        if (i.sha256.isNotEmpty()) sb.append(" h:").append(i.sha256)
        if (i.mime.isNotBlank() && i.mime.none { it.isWhitespace() }) sb.append(" m:").append(i.mime)
        sb.append(" n:").append(cleanName(i.name))
        return sb.toString()
    }

    fun humanLine(i: Info): String =
        "Part ${i.index}/${i.count} · ${cleanName(i.name)} · ${formatBytes(i.total)} — Ghost Drive mein ek file ki tarah khulegi"

    /** Both lines, for UploadCaption.build(metadata = …). */
    fun metadata(i: Info): String = line(i) + "\n" + humanLine(i)

    fun cleanName(n: String): String = sanitizeFileName(n.replace('\n', ' ').replace('\r', ' ')).take(180)

    fun parse(caption: String?): Info? {
        if (caption == null || !caption.contains(TAG)) return null
        for (raw in caption.split('\n')) {
            val m = RE.find(raw.trim()) ?: continue
            val idx = m.groupValues[2].toIntOrNull() ?: return null
            val cnt = m.groupValues[3].toIntOrNull() ?: return null
            val total = m.groupValues[4].toLongOrNull() ?: return null
            if (cnt < 2 || idx < 1 || idx > cnt || total <= 0) return null
            val name = m.groupValues[7].trim()
            if (name.isEmpty()) return null
            return Info(m.groupValues[1], idx, cnt, total, m.groupValues[6].ifBlank { "application/octet-stream" }, name, m.groupValues[5])
        }
        return null
    }

    fun isSplitLine(line: String): Boolean {
        val t = line.trim()
        return t.startsWith(TAG) || (t.startsWith("Part ") && t.endsWith("Ghost Drive mein ek file ki tarah khulegi"))
    }

    /** The caption without the split lines (what the app shows as the file's caption). */
    fun strip(caption: String): String =
        if (!caption.contains(TAG)) caption else caption.split('\n').filterNot { isSplitLine(it) }.joinToString("\n").trim()

    /** "Movie.mkv" part 2 of 12 -> "Movie.mkv.002" (3 digits, more when needed). */
    fun partFileName(name: String, index: Int, count: Int): String {
        val w = maxOf(3, count.toString().length)
        return cleanName(name).take(170) + "." + index.toString().padStart(w, '0')
    }

    fun newGroupId(rnd: java.util.Random = java.security.SecureRandom()): String {
        val b = ByteArray(6); rnd.nextBytes(b); return b.toHex()
    }
}

/** How to cut a file into parts. */
object SplitPlan {
    const val MIB = 1024L * 1024
    /** Default part: 1.9 GiB — under Telegram's 2000 MiB, and the most temp space one part ever needs. */
    const val PART_BYTES = 1945L * MIB
    /** Smallest part we accept when the phone is short on space. */
    const val MIN_PART_BYTES = 256L * MIB
    /** Kept free on the phone while a part is staged. */
    const val RESERVE_BYTES = 300L * MIB
    const val MAX_PARTS = 64

    fun needsSplit(size: Long, limit: Long): Boolean = size > limit

    /** Part size to use: [PART_BYTES] (never above [limit]), smaller when free space is short; null = not enough space. */
    fun partSize(limit: Long, freeBytes: Long, preferred: Long = PART_BYTES): Long? {
        val want = minOf(preferred, limit - 32 * MIB)
        val room = freeBytes - RESERVE_BYTES
        if (room >= want) return want
        if (room < MIN_PART_BYTES) return null
        return (room / MIB) * MIB
    }

    /** Byte ranges [start, endExclusive) of each part. */
    fun ranges(size: Long, part: Long): List<LongRange> {
        require(part > 0)
        if (size <= 0) return emptyList()
        val out = ArrayList<LongRange>()
        var s = 0L
        while (s < size) {
            val e = minOf(size, s + part)
            out += s until e
            s = e
        }
        return out
    }

    fun count(size: Long, part: Long): Int = ranges(size, part).size
}

/** Maps a byte offset of the whole (joined) file onto (part index, offset inside that part). */
class PartMap(sizes: List<Long>) {
    val sizes: LongArray = sizes.toLongArray()
    val starts: LongArray = LongArray(sizes.size)
    val total: Long

    init {
        require(sizes.isNotEmpty() && sizes.all { it > 0 }) { "parts must be non-empty" }
        var acc = 0L
        for (i in sizes.indices) { starts[i] = acc; acc += sizes[i] }
        total = acc
    }

    val count get() = sizes.size

    /** Part holding [offset]; (count, 0) at or past the end. */
    fun locate(offset: Long): Pair<Int, Long> {
        require(offset >= 0)
        if (offset >= total) return count to 0L
        var lo = 0; var hi = sizes.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (starts[mid] <= offset) lo = mid else hi = mid - 1
        }
        return lo to (offset - starts[lo])
    }

    /** Bytes that can be read from part [index] at [inPart] without crossing into the next part. */
    fun leftInPart(index: Int, inPart: Long): Long = if (index !in sizes.indices) 0L else (sizes[index] - inPart).coerceAtLeast(0L)

    /** Bytes of the whole file already done when parts 0 until [partsDone] are complete. */
    fun doneBefore(partsDone: Int): Long = if (partsDone <= 0) 0L else if (partsDone >= count) total else starts[partsDone]
}

/** Groups part messages (from captions) into one drive item per split file. */
object SplitGroups {
    /** Part message ids (2..N) listed in the index, which must never show as drive items. */
    fun indexHidden(items: Map<String, ItemMeta>): Set<Long> =
        items.values.flatMapTo(HashSet()) { m -> m.parts.drop(1) }

    data class Part(val messageId: Long, val info: SplitTag.Info, val bytes: Long)
    data class Group(val group: String, val count: Int, val total: Long, val parts: List<Part>) {
        val head: Part? get() = parts.firstOrNull { it.info.index == 1 }
        val complete: Boolean get() = parts.size == count && parts.map { it.info.index } == (1..count).toList()
        val hiddenIds: List<Long> get() = parts.filter { it.info.index != 1 }.map { it.messageId }
    }

    /** Duplicate copies of a part (same group + index) keep the newest message id. */
    fun group(parts: List<Part>): Map<String, Group> =
        parts.groupBy { it.info.group }.mapValues { (g, list) ->
            val byIdx = list.groupBy { it.info.index }.mapValues { (_, l) -> l.maxBy { it.messageId } }
            val sorted = byIdx.values.sortedBy { it.info.index }
            val head = sorted.firstOrNull { it.info.index == 1 } ?: sorted.first()
            Group(g, head.info.count, head.info.total, sorted)
        }

    /** Message ids that must not show as drive items (parts 2..N). */
    fun hidden(parts: List<Part>): Set<Long> = parts.filter { !it.info.isHead }.mapTo(HashSet()) { it.messageId }

    fun label(count: Int, lang: Int = 1): String = when (lang) {
        0 -> "$count parts"
        2 -> "$count हिस्से"
        else -> "$count parts"
    }
}
