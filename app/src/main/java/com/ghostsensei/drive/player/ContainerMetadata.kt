package com.ghostsensei.drive.player

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SeekableByteChannel

/** Header/table metadata only. Skips encoded sample payloads; never decodes or copies media. */
object ContainerMetadata {
    fun inspect(channel: SeekableByteChannel): String {
        val size = channel.size()
        val deadline = System.nanoTime() + 2_000_000_000L
        val lines = ArrayList<String>()
        var boxes = 0
        var fragmented = false
        var sidx = false
        var moov = false
        var sampleTable = false
        val containers = setOf("moov", "trak", "mdia", "minf", "stbl", "mvex")
        fun read(at: Long, count: Int): ByteArray {
            check(System.nanoTime() <= deadline) { "Header scan time limit reached" }
            val bytes = ByteArray(count)
            channel.position(at)
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) {
                check(System.nanoTime() <= deadline) { "Header scan time limit reached" }
                if (channel.read(buffer) <= 0) error("Truncated container header")
            }
            return bytes
        }
        fun u32(bytes: ByteArray, offset: Int) = ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xffffffffL
        fun walk(start: Long, end: Long, depth: Int) {
            var at = start
            while (at <= end - 8 && boxes < 4096) {
                boxes++
                val h = read(at, 8)
                val type = String(h, 4, 4, Charsets.ISO_8859_1)
                if (!type.all { it.code in 32..126 }) { lines += "Unrecognized box header at $at"; return }
                val base = u32(h, 0)
                val header = if (base == 1L) 16 else 8
                val length = when (base) {
                    0L -> end - at
                    1L -> if (at <= end - 16) ByteBuffer.wrap(read(at + 8, 8)).long else -1L
                    else -> base
                }
                if (length < header || length > end - at) { lines += "Invalid/truncated $type box at $at"; return }
                if (depth == 0) {
                    if (lines.size < 40) lines += "$type: offset=$at bytes=$length"
                    if (type == "moov") moov = true
                    if (type == "moof") fragmented = true
                    if (type == "sidx") sidx = true
                }
                if (type in setOf("stts", "stsz", "stco", "co64", "stss") && length >= header + 8) {
                    val fieldOffset = if (type == "stsz") 8 else 4
                    if (length < header + fieldOffset + 4) { lines += "Truncated $type table"; return }
                    val count = u32(read(at + header, fieldOffset + 4), fieldOffset)
                    if (lines.size < 80) lines += "$type entries=$count"
                    if (type == "stts" && count > 0) sampleTable = true
                }
                if (type in containers && depth < 6) walk(at + header, at + length, depth + 1)
                at += length
            }
        }
        if (size >= 8) walk(0, size, 0)
        return buildString {
            appendLine("Local technical report v1")
            appendLine("bytes=$size; boxes_scanned=$boxes; scan_limit=4096")
            lines.forEach { appendLine(it) }
            if (boxes >= 4096) appendLine("Box scan limit reached. Unlisted metadata may exist.")
            if (!moov && !fragmented) appendLine("No MP4 movie/fragment structure established. This report does not inspect other container formats.")
            appendLine("moov=$moov; fragments=$fragmented; sidx=$sidx; nonempty_sample_timing=$sampleTable")
            if (fragmented && !sidx) appendLine("Fragmented container without a top-level sidx index. This player may report no seeking; this is not a playback test.")
            appendLine("Header scan only. No video/audio decoded. No file modified or uploaded.")
            append("Absence of a listed box does not by itself prove corruption or explain every seek failure.")
        }
    }
}
