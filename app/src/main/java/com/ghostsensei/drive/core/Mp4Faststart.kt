package com.ghostsensei.drive.core

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure Kotlin/JVM MP4 "faststart" relocator (`qt-faststart` algorithm) + Smart Moov Atom Detector:
 *
 * 1. **Smart Moov Atom Detection (If-Else Fallback):**
 *    - Inspects the first 2 MB (`HEAD_CHECK_BYTES`) of an MP4/MOV stream first.
 *    - If the `moov` atom is at the start (`MoovStatus.AT_START`), playback begins immediately from the head (0 tail reads).
 *    - ONLY if the `moov` index is missing from the first 2 MB (`mdat` appears before `moov`), returns
 *      `MoovStatus.AT_TAIL_NEEDED` and provides the byte-range offset for the last 5 MB (`TAIL_READ_BYTES`) to parse the index.
 *
 * 2. **Faststart Relocation (for Uploads):**
 *    - Phone cameras write `ftyp | mdat | moov` (the sample table is at the very end because recording length isn't known upfront).
 *    - Moving `moov` right after `ftyp` and adding `moov.size` to every `stco` (32-bit) and `co64` (64-bit) chunk offset
 *      makes the uploaded MP4 start playing on the very first chunk.
 */
object Mp4Faststart {
    const val HEAD_CHECK_BYTES: Long = 2L * 1024 * 1024
    const val TAIL_READ_BYTES: Long = 5L * 1024 * 1024

    enum class MoovStatus {
        /** `moov` atom was found within the first 2 MB (web-optimized file) -> play immediately from head. */
        AT_START,
        /** `moov` atom is missing at the start (`mdat` seen before `moov`) -> fetch last 5 MB byte-range to parse index. */
        AT_TAIL_NEEDED,
        /** Not an MP4/MOV container or not enough bytes yet. */
        UNKNOWN,
    }

    data class Atom(val type: String, val offset: Long, val size: Long, val headerSize: Int)

    /**
     * Smart If-Else Moov Atom Detection on the initial head bytes (up to 2 MB):
     * - If `moov` is found in the head buffer, returns [MoovStatus.AT_START].
     * - Else if `mdat` is encountered without `moov` (or 2 MB scanned without `moov` after `ftyp`),
     *   returns [MoovStatus.AT_TAIL_NEEDED] so the caller can issue a 5 MB tail range read.
     */
    fun detectMoovInHead(head: ByteArray, totalFileSize: Long = head.size.toLong()): MoovStatus {
        if (head.size < 16) return MoovStatus.UNKNOWN
        val limit = minOf(head.size.toLong(), HEAD_CHECK_BYTES)
        var pos = 0L
        var sawFtyp = false
        var sawMdat = false
        while (pos + 8 <= limit) {
            val u32 = readU32Be(head, pos.toInt())
            val type = String(head, pos.toInt() + 4, 4, Charsets.ISO_8859_1)
            val headerSize: Int
            val atomSize: Long = when (u32) {
                1L -> {
                    if (pos + 16 > limit) break
                    headerSize = 16
                    readI64Be(head, pos.toInt() + 8)
                }
                0L -> {
                    headerSize = 8
                    if (totalFileSize > pos) totalFileSize - pos else limit - pos
                }
                else -> {
                    headerSize = 8
                    u32
                }
            }
            if (atomSize < headerSize) return MoovStatus.UNKNOWN
            when (type) {
                "ftyp", "wide", "free", "skip", "uuid" -> sawFtyp = true
                "moov" -> return MoovStatus.AT_START
                "mdat" -> {
                    sawMdat = true
                    // If mdat ends within the first 2 MB head buffer, keep scanning in case moov follows right after in the head
                    if (pos + atomSize > limit) {
                        return MoovStatus.AT_TAIL_NEEDED
                    }
                }
            }
            val next = pos + atomSize
            if (next <= pos) break
            pos = next
        }
        return if (sawMdat || (sawFtyp && head.size >= minOf(totalFileSize, HEAD_CHECK_BYTES))) {
            MoovStatus.AT_TAIL_NEEDED
        } else {
            MoovStatus.UNKNOWN
        }
    }

    /** Computes the starting byte offset for the 5 MB tail range request when `moov` is missing at the start. */
    fun tailRangeOffset(fileSize: Long, tailBytes: Long = TAIL_READ_BYTES): Long {
        if (fileSize <= 0L) return 0L
        return (fileSize - tailBytes).coerceAtLeast(0L)
    }

    /** Computes the byte length for the 5 MB tail range request. */
    fun tailRangeLength(fileSize: Long, tailBytes: Long = TAIL_READ_BYTES): Long {
        if (fileSize <= 0L) return tailBytes
        val start = tailRangeOffset(fileSize, tailBytes)
        return (fileSize - start).coerceAtLeast(0L)
    }

    private fun readU32Be(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFF) shl 24) or
            ((b[off + 1].toLong() and 0xFF) shl 16) or
            ((b[off + 2].toLong() and 0xFF) shl 8) or
            (b[off + 3].toLong() and 0xFF)

    private fun readI64Be(b: ByteArray, off: Int): Long =
        (readU32Be(b, off) shl 32) or (readU32Be(b, off + 4) and 0xFFFFFFFFL)

    /** True if `moov` is already before `mdat` (or the file isn't a valid MP4). */
    fun isFaststart(file: File): Boolean = runCatching {
        val atoms = topLevelAtoms(file)
        val moov = atoms.firstOrNull { it.type == "moov" } ?: return true
        val mdat = atoms.firstOrNull { it.type == "mdat" } ?: return true
        moov.offset < mdat.offset
    }.getOrDefault(true)

    fun topLevelAtoms(file: File): List<Atom> {
        val out = ArrayList<Atom>()
        val len = file.length()
        RandomAccessFile(file, "r").use { raf ->
            var pos = 0L
            val hdr = ByteArray(16)
            while (pos + 8 <= len) {
                raf.seek(pos)
                 raf.readFully(hdr, 0, 8)
                val bb = ByteBuffer.wrap(hdr).order(ByteOrder.BIG_ENDIAN)
                val size32 = bb.int.toLong() and 0xFFFFFFFFL
                val type = String(hdr, 4, 4, Charsets.ISO_8859_1)
                val (size, hSize) = when (size32) {
                    1L -> {
                        if (pos + 16 > len) break
                        raf.readFully(hdr, 8, 8)
                        val s64 = ByteBuffer.wrap(hdr, 8, 8).order(ByteOrder.BIG_ENDIAN).long
                        s64 to 16
                    }
                    0L -> (len - pos) to 8
                    else -> size32 to 8
                }
                if (size < hSize || pos + size > len) break
                out += Atom(type, pos, size, hSize)
                pos += size
            }
        }
        return out
    }

    /**
     * If [src] has `moov` after `mdat` and `moov` fits in RAM (< 64 MB), writes a faststart copy to [dst]
     * and returns [dst]; otherwise returns [src] untouched. Never throws.
     */
    fun makeFaststartOrOriginal(src: File, dst: File): File = runCatching {
        val atoms = topLevelAtoms(src)
        val ftyp = atoms.firstOrNull { it.type == "ftyp" } ?: return src
        val moov = atoms.firstOrNull { it.type == "moov" } ?: return src
        val mdat = atoms.firstOrNull { it.type == "mdat" } ?: return src
        if (moov.offset < mdat.offset) return src
        if (moov.size > 64L * 1024 * 1024 || moov.size < 8) return src
        if (atoms.any { it.type == "moof" }) return src // fragmented MP4 already streams

        val moovBytes = ByteArray(moov.size.toInt())
        RandomAccessFile(src, "r").use { raf ->
            raf.seek(moov.offset)
            raf.readFully(moovBytes)
        }
        patchChunkOffsets(moovBytes, moov.headerSize, moovBytes.size, delta = moov.size)

        RandomAccessFile(src, "r").use { inp ->
            dst.outputStream().buffered(256 * 1024).use { out ->
                // 1) Everything up to the end of ftyp
                val beforeEnd = ftyp.offset + ftyp.size
                copyRange(inp, out, 0L, beforeEnd)
                // 2) Relocated moov
                out.write(moovBytes)
                // 3) All remaining atoms in original order, skipping the old moov
                for (a in atoms) {
                    if (a.offset + a.size <= beforeEnd) continue
                    if (a.type == "moov" && a.offset == moov.offset) continue
                    copyRange(inp, out, a.offset, a.size)
                }
            }
        }
        if (dst.length() == src.length()) dst else { dst.delete(); src }
    }.getOrElse { dst.delete(); src }

    private val CONTAINER_ATOMS = setOf("moov", "trak", "mdia", "minf", "stbl", "edts", "udta", "meta", "dinf")

    /** Walks the `moov` box tree in-place and adds [delta] to every `stco` / `co64` entry. */
    internal fun patchChunkOffsets(buf: ByteArray, start: Int, end: Int, delta: Long) {
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.BIG_ENDIAN)
        var pos = start
        while (pos + 8 <= end) {
            val size32 = bb.getInt(pos).toLong() and 0xFFFFFFFFL
            val type = String(buf, pos + 4, 4, Charsets.ISO_8859_1)
            val (size, hdr) = when (size32) {
                1L -> {
                    if (pos + 16 > end) return
                    bb.getLong(pos + 8).toInt() to 16
                }
                0L -> (end - pos) to 8
                else -> size32.toInt() to 8
            }
            if (size < hdr || pos + size > end) return
            val body = pos + hdr
            val atomEnd = pos + size
            when {
                type == "stco" && body + 8 <= atomEnd -> {
                    val count = bb.getInt(body + 4)
                    var p = body + 8
                    for (i in 0 until count) {
                        if (p + 4 > atomEnd) break
                        val old = bb.getInt(p).toLong() and 0xFFFFFFFFL
                        bb.putInt(p, (old + delta).toInt())
                        p += 4
                    }
                }
                type == "co64" && body + 8 <= atomEnd -> {
                    val count = bb.getInt(body + 4)
                    var p = body + 8
                    for (i in 0 until count) {
                        if (p + 8 > atomEnd) break
                        bb.putLong(p, bb.getLong(p) + delta)
                        p += 8
                    }
                }
                type == "meta" && body + 4 <= atomEnd -> patchChunkOffsets(buf, body + 4, atomEnd, delta)
                type in CONTAINER_ATOMS -> patchChunkOffsets(buf, body, atomEnd, delta)
            }
            pos = atomEnd
        }
    }

    private fun copyRange(inp: RandomAccessFile, out: java.io.OutputStream, offset: Long, length: Long) {
        inp.seek(offset)
        val buf = ByteArray(256 * 1024)
        var left = length
        while (left > 0) {
            val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n <= 0) throw java.io.EOFException()
            out.write(buf, 0, n)
            left -= n
        }
    }
    // Preserve the existing export/upload entry point and overflow rejection.
    private class Box(val type: String, val start: Long, val size: Long)
    private val CONTAINERS = setOf("moov", "trak", "mdia", "minf", "stbl")
    fun process(src: File, dst: File): Boolean {
        RandomAccessFile(src, "r").use { raf ->
            val boxes = topLevel(raf) ?: return false
            val moovIdx = boxes.indexOfFirst { it.type == "moov" }
            val mdatIdx = boxes.indexOfFirst { it.type == "mdat" }
            if (moovIdx < 0 || mdatIdx < 0 || moovIdx < mdatIdx) return false
            val moovBox = boxes[moovIdx]
            if (moovBox.size > 64L * 1024 * 1024) return false
            val moov = ByteArray(moovBox.size.toInt())
            raf.seek(moovBox.start); raf.readFully(moov)
            if (!patchOffsets(ByteBuffer.wrap(moov), 0, moov.size, moovBox.size)) return false
            dst.outputStream().buffered(1 shl 16).use { out ->
                val buf = ByteArray(1 shl 16)
                fun copy(b: Box) {
                    raf.seek(b.start)
                    var left = b.size
                    while (left > 0) {
                        val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                        if (n < 0) throw java.io.EOFException()
                        out.write(buf, 0, n); left -= n
                    }
                }
                // Everything before mdat (ftyp, free...), then moov, then the rest in order.
                for (i in 0 until mdatIdx) copy(boxes[i])
                out.write(moov)
                for (i in mdatIdx until boxes.size) if (i != moovIdx) copy(boxes[i])
            }
        }
        return true
    }

    private fun topLevel(raf: RandomAccessFile): List<Box>? {
        val out = ArrayList<Box>()
        val len = raf.length()
        var pos = 0L
        val hdr = ByteArray(16)
        while (pos + 8 <= len) {
            raf.seek(pos); raf.readFully(hdr, 0, 8)
            var size = ByteBuffer.wrap(hdr, 0, 4).int.toLong() and 0xffffffffL
            val type = String(hdr, 4, 4, Charsets.ISO_8859_1)
            if (size == 1L) { raf.readFully(hdr, 8, 8); size = ByteBuffer.wrap(hdr, 8, 8).long }
            else if (size == 0L) size = len - pos
            if (size < 8 || pos + size > len) return null
            out += Box(type, pos, size)
            pos += size
        }
        return out
    }

    /** Walks boxes in [buf] between [from] and [to], adding [shift] to every stco/co64 entry. */
    private fun patchOffsets(buf: ByteBuffer, from: Int, to: Int, shift: Long): Boolean {
        var pos = from
        while (pos + 8 <= to) {
            var size = buf.getInt(pos).toLong() and 0xffffffffL
            val type = String(ByteArray(4) { buf.get(pos + 4 + it) }, Charsets.ISO_8859_1)
            var header = 8
            if (size == 1L) { size = buf.getLong(pos + 8); header = 16 }
            else if (size == 0L) size = (to - pos).toLong()
            if (size < header || pos + size > to) return false
            val end = (pos + size).toInt()
            when (type) {
                in CONTAINERS -> if (!patchOffsets(buf, pos + header, end, shift)) return false
                "stco" -> {
                    val n = buf.getInt(pos + header + 4)
                    var p = pos + header + 8
                    repeat(n) {
                        val v = (buf.getInt(p).toLong() and 0xffffffffL) + shift
                        if (v > 0xffffffffL) return false   // would need co64; leave the file as it is
                        buf.putInt(p, v.toInt()); p += 4
                    }
                }
                "co64" -> {
                    val n = buf.getInt(pos + header + 4)
                    var p = pos + header + 8
                    repeat(n) { buf.putLong(p, buf.getLong(p) + shift); p += 8 }
                }
            }
            pos = end
        }
        return true
    }
}
