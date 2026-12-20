/**
 * True page geometry for the continuous PDF reader, resolved BEFORE rendering so every page
 * container reserves its real height up front (no fabricated placeholder ratio).
 *
 * Source of truth: [PdfBoxParser] reads the PDF's own page tree over byte ranges. It supports
 * classic xref tables, PDF 1.5 xref streams and object streams (FlateDecode), and applies
 * /CropBox (intersected with /MediaBox) and /Rotate to compute the DISPLAYED size PdfRenderer
 * will produce. It refuses encrypted or structurally unsupported files (null) rather than
 * guessing; the caller then uses renderer metadata (local files) or marked-pending slots
 * (remote), never an invented ratio.
 *
 * Defensive by construction: bounded reads, object/section/depth caps, page-tree cycle
 * detection, and a cancellation check between pages. Pure Kotlin, JVM-testable (PdfGeometryTest).
 */
package com.ghostsensei.drive.viewer

/** One page's displayed dimensions in PDF points. [ratio] is height / width, matching layout aspect math. */
data class PdfPageDims(val widthPts: Float, val heightPts: Float) {
    init { require(widthPts > 0f && heightPts > 0f) { "bad page box" } }
    val ratio: Float get() = heightPts / widthPts
}

object PdfBoxParser {
    private const val TAIL_BYTES = 64 * 1024
    private const val OBJECT_WINDOW = 64 * 1024
    private const val XREF_SECTION_MAX = 4L * 1024 * 1024
    private const val STREAM_MAX_BYTES = 16 * 1024 * 1024
    private const val INFLATE_MAX_BYTES = 24 * 1024 * 1024
    private const val MAX_OBJECTS = 200_000
    private const val MAX_XREF_SECTIONS = 64
    private const val MAX_TREE_DEPTH = 32
    private const val MAX_OBJSTM_ENTRIES = 10_000

    /**
     * [read] returns up to len bytes at offset (fewer only at EOF). [isActive] is checked between
     * sections and pages; when it turns false the parse aborts (null) instead of holding the range window.
     */
    fun parse(read: (Long, Int) -> ByteArray, fileSize: Long, expectedPages: Int, isActive: () -> Boolean = { true }): List<PdfPageDims>? {
        if (fileSize <= 0 || expectedPages <= 0 || expectedPages > MAX_OBJECTS) return null
        return runCatching { Parser(read, fileSize, isActive).run(expectedPages) }.getOrNull()
    }

    private class Parser(val read: (Long, Int) -> ByteArray, val size: Long, val isActive: () -> Boolean) {
        private sealed interface Loc {
            class At(val off: Long) : Loc
            class InStm(val stm: Int, val idx: Int) : Loc
        }
        private val locs = HashMap<Int, Loc>()
        private var rootRef = -1
        private var sawEncrypt = false
        private val objCache = HashMap<Int, String>()
        private val stmCache = object : LinkedHashMap<Int, Map<Int, String>>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Map<Int, String>>?): Boolean = size > 8
        }

        fun run(expectedPages: Int): List<PdfPageDims>? {
            if (!loadXrefSections()) return null
            if (sawEncrypt || rootRef < 0) return null
            val root = obj(rootRef) ?: return null
            val pagesRef = refAfter(root, "/Pages") ?: return null
            val out = ArrayList<PdfPageDims>(expectedPages)
            if (!walkPages(pagesRef, null, null, 0, out, expectedPages, HashSet(), 0)) return null
            return out.takeIf { it.size == expectedPages }
        }

        // ---------------- xref sections (classic tables + PDF 1.5 streams, /Prev chains) ----------------

        private fun loadXrefSections(): Boolean {
            val tailStart = (size - TAIL_BYTES).coerceAtLeast(0)
            val tail = String(read(tailStart, (size - tailStart).toInt()), Charsets.ISO_8859_1)
            val sx = tail.lastIndexOf("startxref")
            if (sx < 0) return false
            var next = Regex("""startxref\s+(\d+)""").find(tail, sx)?.groupValues?.get(1)?.toLongOrNull() ?: return false
            val seen = HashSet<Long>()
            var sections = 0
            while (next >= 0) {
                if (!isActive() || ++sections > MAX_XREF_SECTIONS || !seen.add(next) || next >= size) return false
                val chunk = String(read(next, minOf(size - next, XREF_SECTION_MAX).toInt()), Charsets.ISO_8859_1)
                next = if (chunk.trimStart().startsWith("xref")) parseClassicSection(chunk) ?: return false
                else parseStreamSection(next, chunk) ?: return false
            }
            return true
        }

        private fun parseClassicSection(chunk: String): Long? {
            val lines = chunk.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            var i = lines.indexOf("xref")
            if (i < 0) return null
            i++
            while (i < lines.size) {
                val l = lines[i]
                if (l.startsWith("trailer")) break
                val m = Regex("""^(\d+)\s+(\d+)$""").find(l) ?: return null
                var objNum = m.groupValues[1].toInt()
                val count = m.groupValues[2].toInt()
                if (count > MAX_OBJECTS || objNum > MAX_OBJECTS) return null
                for (k in 0 until count) {
                    i++
                    if (i >= lines.size) return null
                    val e = Regex("""^(\d{10})\s+(\d{5})\s+([nf])""").find(lines[i]) ?: return null
                    if (e.groupValues[3] == "n") locs.putIfAbsent(objNum, Loc.At(e.groupValues[1].toLong()))
                    objNum++
                }
                i++
            }
            val trailer = lines.dropWhile { !it.startsWith("trailer") }.drop(1).joinToString(" ")
            if (trailer.isEmpty()) return null
            if (trailer.contains("/Encrypt")) sawEncrypt = true
            if (rootRef < 0) rootRef = refAfter(trailer, "/Root") ?: -1
            intAfter(trailer, "/XRefStm")?.let { parseStreamSectionAt(it.toLong()) ?: return null }
            return intAfter(trailer, "/Prev")?.toLong() ?: -1L
        }

        private fun parseStreamSectionAt(off: Long): Long? {
            if (off < 0 || off >= size) return null
            val chunk = String(read(off, minOf(size - off, XREF_SECTION_MAX).toInt()), Charsets.ISO_8859_1)
            return parseStreamSection(off, chunk)
        }

        /** Returns the /Prev offset (or -1), null on any structural failure. */
        private fun parseStreamSection(sectionOff: Long, chunk: String): Long? {
            // The xref offset addresses the object exactly; no leading-trim offset games.
            val hm = Regex("""^(\d+)\s+(\d+)\s+obj""").find(chunk) ?: return null
            val dictStart = chunk.indexOf("<<", hm.range.last + 1)
            if (dictStart < 0) return null
            val streamKw = chunk.indexOf("stream", dictStart)
            if (streamKw < 0) return null
            val dict = chunk.substring(dictStart, streamKw)
            if (!dict.contains("/XRef")) return null
            if (dict.contains("/Encrypt")) sawEncrypt = true
            val wm = Regex("""/W\s*\[\s*(\d+)\s+(\d+)\s+(\d+)\s*\]""").find(dict) ?: return null
            val w = IntArray(3) { wm.groupValues[it + 1].toIntOrNull() ?: return null }
            if (w.any { it < 0 || it > 8 }) return null
            val entryLen = w[0] + w[1] + w[2]
            if (entryLen <= 0) return null
            val sizeN = intAfter(dict, "/Size") ?: return null
            if (sizeN > MAX_OBJECTS) return null
            val indexPairs: List<Int> = Regex("""/Index\s*\[([\d\s]+)\]""").find(dict)?.let { im ->
                im.groupValues[1].trim().split(Regex("""\s+""")).map { it.toIntOrNull() ?: return null }
            } ?: listOf(0, sizeN)
            if (indexPairs.size % 2 != 0) return null
            val length = refAfter(dict, "/Length")?.let { obj(it)?.trim()?.let { b -> Regex("""^(\d+)""").find(b)?.groupValues?.get(1)?.toIntOrNull() } }
                ?: intAfter(dict, "/Length") ?: return null
            if (length <= 0 || length > STREAM_MAX_BYTES) return null
            var dataIdx = streamKw + 6
            if (dataIdx < chunk.length && chunk[dataIdx] == '\r') dataIdx++
            if (dataIdx < chunk.length && chunk[dataIdx] == '\n') dataIdx++
            val dataAbs = sectionOff + dataIdx
            var data: ByteArray = if (dataIdx + length <= chunk.length)
                chunk.substring(dataIdx, dataIdx + length).toByteArray(Charsets.ISO_8859_1)
            else read(dataAbs, length)
            if (data.size < length) return null
            if (dict.contains("/FlateDecode")) data = inflate(data) ?: return null
            var pos = 0
            var ip = 0
            while (ip < indexPairs.size) {
                var num = indexPairs[ip]
                val cnt = indexPairs[ip + 1]
                if (num < 0 || cnt < 0 || cnt > MAX_OBJECTS) return null
                for (k in 0 until cnt) {
                    if (pos + entryLen > data.size) return null
                    val type = if (w[0] == 0) 1 else field(data, pos, w[0]).toInt()
                    val f1 = field(data, pos + w[0], w[1])
                    val f2 = field(data, pos + w[0] + w[1], w[2]).toInt()
                    pos += entryLen
                    when (type) {
                        1 -> locs.putIfAbsent(num, Loc.At(f1))
                        2 -> locs.putIfAbsent(num, Loc.InStm(f1.toInt(), f2))
                    }
                    num++
                }
                ip += 2
            }
            if (rootRef < 0) rootRef = refAfter(dict, "/Root") ?: -1
            return intAfter(dict, "/Prev")?.toLong() ?: -1L
        }

        private fun field(data: ByteArray, off: Int, len: Int): Long {
            var v = 0L
            for (i in 0 until len) v = (v shl 8) or (data[off + i].toLong() and 0xFF)
            return v
        }

        private fun inflate(data: ByteArray): ByteArray? {
            val inf = java.util.zip.Inflater()
            try {
                inf.setInput(data)
                val out = java.io.ByteArrayOutputStream(minOf(data.size * 3, INFLATE_MAX_BYTES))
                val buf = ByteArray(64 * 1024)
                var total = 0
                while (!inf.finished()) {
                    val n = inf.inflate(buf)
                    if (n == 0) return null
                    total += n
                    if (total > INFLATE_MAX_BYTES) return null
                    out.write(buf, 0, n)
                }
                return out.toByteArray()
            } catch (_: Exception) {
                return null
            } finally {
                inf.end()
            }
        }

        // ---------------- indirect objects (direct + object-stream members) ----------------

        private fun obj(num: Int): String? {
            objCache[num]?.let { return it }
            if (objCache.size > MAX_OBJECTS) return null
            val body = when (val l = locs[num]) {
                is Loc.At -> readDirect(num, l.off)
                is Loc.InStm -> stmObjects(l.stm)?.get(num)
                null -> null
            }
            if (body != null) objCache[num] = body
            return body
        }

        private fun readDirect(num: Int, off: Long): String? {
            if (off < 0 || off >= size) return null
            val raw = String(read(off, minOf(OBJECT_WINDOW.toLong(), size - off).toInt()), Charsets.ISO_8859_1)
            val m = Regex("""^$num\s+\d+\s+obj\s*""").find(raw) ?: return null
            var body = raw.substring(m.range.last + 1)
            val streamAt = body.indexOf("stream")
            if (streamAt >= 0) body = body.substring(0, streamAt)
            val endAt = body.indexOf("endobj")
            if (endAt >= 0) body = body.substring(0, endAt)
            return body
        }

        private fun stmObjects(stm: Int): Map<Int, String>? {
            stmCache[stm]?.let { return it }
            val loc = locs[stm] as? Loc.At ?: return emptyMap()   // object streams are never themselves compressed
            val raw = String(read(loc.off, minOf(OBJECT_WINDOW.toLong(), size - loc.off).toInt()), Charsets.ISO_8859_1)
            val hm = Regex("""^$stm\s+\d+\s+obj\s*""").find(raw) ?: return emptyMap()
            val dictStart = raw.indexOf("<<", hm.range.last + 1)
            if (dictStart < 0) return emptyMap()
            val streamKw = raw.indexOf("stream", dictStart)
            if (streamKw < 0) return emptyMap()
            val dict = raw.substring(dictStart, streamKw)
            if (!dict.contains("/ObjStm")) return emptyMap()
            val n = intAfter(dict, "/N") ?: return emptyMap()
            val first = intAfter(dict, "/First") ?: return emptyMap()
            if (n <= 0 || n > MAX_OBJSTM_ENTRIES || first <= 0) return emptyMap()
            val length = refAfter(dict, "/Length")?.let { obj(it)?.trim()?.let { b -> Regex("""^(\d+)""").find(b)?.groupValues?.get(1)?.toIntOrNull() } }
                ?: intAfter(dict, "/Length") ?: return emptyMap()
            if (length <= 0 || length > STREAM_MAX_BYTES) return emptyMap()
            var dataIdx = streamKw + 6
            if (dataIdx < raw.length && raw[dataIdx] == '\r') dataIdx++
            if (dataIdx < raw.length && raw[dataIdx] == '\n') dataIdx++
            val dataAbs = loc.off + dataIdx
            var data: ByteArray = if (dataIdx + length <= raw.length)
                raw.substring(dataIdx, dataIdx + length).toByteArray(Charsets.ISO_8859_1)
            else read(dataAbs, length)
            if (data.size < length) return emptyMap()
            if (dict.contains("/FlateDecode")) data = inflate(data) ?: return emptyMap()
            if (first >= data.size) return emptyMap()
            val header = String(data, 0, first, Charsets.ISO_8859_1)
            val pairs = Regex("""(\d+)\s+(\d+)""").findAll(header).map { it.groupValues[1].toInt() to it.groupValues[2].toInt() }.take(n + 1).toList()
            if (pairs.size < n) return emptyMap()
            val map = HashMap<Int, String>(n * 2)
            for (i in 0 until n) {
                val (objNum, rel) = pairs[i]
                val end = if (i + 1 < n) pairs[i + 1].second else data.size - first
                if (rel < 0 || end < rel || first + end > data.size) return emptyMap()
                map[objNum] = String(data, first + rel, end - rel, Charsets.ISO_8859_1)
            }
            stmCache[stm] = map
            return map
        }

        // ---------------- page tree ----------------

        private fun walkPages(
            nodeRef: Int, inhMedia: FloatArray?, inhCrop: FloatArray?, inhRotate: Int,
            out: ArrayList<PdfPageDims>, expected: Int, visited: HashSet<Int>, depth: Int,
        ): Boolean {
            if (out.size >= expected) return true
            if (!isActive() || depth > MAX_TREE_DEPTH || !visited.add(nodeRef)) return false
            val body = obj(nodeRef) ?: return false
            val media = boxOf(body, "/MediaBox") ?: inhMedia
            val crop = boxOf(body, "/CropBox") ?: inhCrop
            val rotate = intAfter(body, "/Rotate") ?: inhRotate
            val kidsMatch = Regex("""/Kids\s*\[([^\]]*)\]""", RegexOption.DOT_MATCHES_ALL).find(body)
            if (kidsMatch != null) {
                val kids = Regex("""(\d+)\s+\d+\s+R""").findAll(kidsMatch.groupValues[1]).map { it.groupValues[1].toInt() }.toList()
                if (kids.isEmpty()) return false
                for (k in kids) if (!walkPages(k, media, crop, rotate, out, expected, visited, depth + 1)) return false
                return true
            }
            if (!Regex("""/Type\s*/Page(?!s)""").containsMatchIn(body)) return false
            val mb = media ?: return false
            // Displayed box: /CropBox intersected with /MediaBox (CropBox defaults to MediaBox), then /Rotate.
            val eff = if (crop != null) floatArrayOf(
                maxOf(crop[0], mb[0]), maxOf(crop[1], mb[1]), minOf(crop[2], mb[2]), minOf(crop[3], mb[3]),
            ) else mb
            var w = eff[2] - eff[0]
            var h = eff[3] - eff[1]
            if (w <= 0 || h <= 0) return false
            if (((rotate % 360) + 360) % 360 % 180 != 0) { val tmp = w; w = h; h = tmp }
            out.add(PdfPageDims(w, h))
            return true
        }

        private fun boxOf(body: String, key: String): FloatArray? {
            val m = Regex("""\Q$key\E\s*\[\s*(-?[\d.]+)\s+(-?[\d.]+)\s+(-?[\d.]+)\s+(-?[\d.]+)\s*\]""").find(body) ?: return null
            val v = FloatArray(4) { m.groupValues[it + 1].toFloatOrNull() ?: return null }
            return if (v[2] > v[0] && v[3] > v[1]) v else null
        }

        private fun refAfter(body: String, key: String): Int? =
            Regex("""\Q$key\E\s+(\d+)\s+\d+\s+R""").find(body)?.groupValues?.get(1)?.toIntOrNull()

        private fun intAfter(body: String, key: String): Int? =
            Regex("""\Q$key\E\s+(-?\d+)(?!\s*\d+\s+R)""").find(body)?.groupValues?.get(1)?.toIntOrNull()
    }
}

/** Tracks measured/known page ratios and computes scroll-anchor compensation when one corrects. */
class PdfPageGeometry(count: Int) {
    private val ratios = arrayOfNulls<Float>(count)

    val count: Int get() = ratios.size

    @Synchronized fun ratio(index: Int): Float? = ratios.getOrNull(index)

    /** Nearest known ratio to [index], or null when nothing is measured yet. */
    @Synchronized fun nearestRatio(index: Int): Float? {
        if (index in ratios.indices) ratios[index]?.let { return it }
        for (d in 1..ratios.size) {
            if (index + d in ratios.indices) ratios[index + d]?.let { return it }
            if (index - d in ratios.indices) ratios[index - d]?.let { return it }
        }
        return null
    }

    /**
     * Record the true ratio for [index]. Returns the pixel delta the list ABOVE the viewport
     * gained when this page sits above it (caller adds it to the scroll offset so the visible
     * page stays stationary), or 0 when nothing changed.
     */
    @Synchronized fun recordAndDelta(index: Int, ratio: Float, widthPx: Float, aboveViewport: Boolean): Float {
        if (index !in ratios.indices || ratio <= 0f) return 0f
        val old = ratios[index]
        ratios[index] = ratio
        if (!aboveViewport || old == null) return 0f
        return (ratio - old) * widthPx
    }

    @Synchronized fun seedAll(dims: List<PdfPageDims>) {
        for (i in dims.indices) if (i in ratios.indices) ratios[i] = dims[i].ratio
    }
}

/** Per-page load state for the continuous reader: bounded retries, no whole-document failure. */
class PdfPageStates {
    enum class Phase { QUEUED, LOADING, READY, FAILED }
    data class Entry(val phase: Phase, val failures: Int)

    private val map = HashMap<Int, Entry>()

    companion object {
        /** Automatic retry cycles while a page stays visible; after that it waits for a manual retry. */
        const val MAX_AUTO_FAILURES = 3
        /** Backoff between automatic attempts, indexed by failure count (clamped). */
        val BACKOFF_MS = longArrayOf(400L, 1_200L, 3_600L)
        fun backoffFor(failures: Int): Long = BACKOFF_MS[(failures - 1).coerceIn(0, BACKOFF_MS.lastIndex)]
    }

    @Synchronized fun phaseOf(index: Int): Entry = map[index] ?: Entry(Phase.QUEUED, 0)

    /** Mark loading. Returns false when a duplicate request would start (already loading/ready). */
    @Synchronized fun beginLoad(index: Int): Boolean {
        val e = phaseOf(index)
        if (e.phase == Phase.LOADING || e.phase == Phase.READY) return false
        map[index] = Entry(Phase.LOADING, e.failures)
        return true
    }

    /** Cancelled scrolling/zoom work is not a failed page and must not stay LOADING forever. */
    @Synchronized fun cancelLoad(index: Int): Boolean {
        val e = phaseOf(index)
        if (e.phase != Phase.LOADING) return false
        map[index] = Entry(Phase.QUEUED, e.failures)
        return true
    }

    /** READY is only useful while a bitmap still exists; evicted pages need another attempt. */
    @Synchronized fun shouldRender(index: Int, bitmapCached: Boolean): Boolean = when (phaseOf(index).phase) {
        Phase.LOADING -> false
        Phase.READY -> !bitmapCached
        else -> autoRetryAllowed(index)
    }

    @Synchronized fun markReady(index: Int) { map[index] = Entry(Phase.READY, 0) }

    /** One failed attempt. Never exceeds [MAX_AUTO_FAILURES] automatic cycles. */
    @Synchronized fun markFailed(index: Int): Entry {
        val e = phaseOf(index)
        val next = Entry(Phase.FAILED, (e.failures + 1).coerceAtMost(MAX_AUTO_FAILURES))
        map[index] = next
        return next
    }

    /** True when the page may be (re)requested automatically while visible. */
    @Synchronized fun autoRetryAllowed(index: Int): Boolean {
        val e = phaseOf(index)
        return e.phase != Phase.READY && e.failures < MAX_AUTO_FAILURES
    }

    /** Manual retry from the in-place error affordance: resets the failure budget. */
    @Synchronized fun manualRetry(index: Int) { map[index] = Entry(Phase.QUEUED, 0) }
}

/** Always release an unfinished page, including coroutine cancellation during an IO render. */
internal suspend fun <T> PdfPageStates.withLoadCleanup(index: Int, onAbandoned: () -> Unit = {}, block: suspend () -> T): T =
    try { block() } finally { if (cancelLoad(index)) onAbandoned() }
