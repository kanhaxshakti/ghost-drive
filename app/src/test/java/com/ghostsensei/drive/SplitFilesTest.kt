package com.ghostsensei.drive

import com.ghostsensei.drive.core.FileKind
import com.ghostsensei.drive.core.ItemMeta
import com.ghostsensei.drive.core.MetaCodec
import com.ghostsensei.drive.core.MetaIndex
import com.ghostsensei.drive.core.PartMap
import com.ghostsensei.drive.core.SplitGroups
import com.ghostsensei.drive.core.SplitPlan
import com.ghostsensei.drive.core.SplitTag
import com.ghostsensei.drive.core.UploadCaption
import com.ghostsensei.drive.td.TdMapper
import com.ghostsensei.drive.work.UploadLimits
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9 auto-split: captions, part planning, the byte-offset map, grouping and the index. */
class SplitFilesTest {
    private val MIB = 1024L * 1024
    private val GIB = 1024L * MIB

    // ---------------------------------------------------------------- captions
    @Test fun tagRoundTrip() {
        val i = SplitTag.Info("1a2b3c4d5e6f", 2, 3, 5_368_709_120L, "video/x-matroska", "My Movie (2024).mkv")
        val cap = UploadCaption.build(metadata = SplitTag.metadata(i))
        assertTrue(cap.length <= UploadCaption.MAX)
        assertEquals(i, SplitTag.parse(cap))
        assertTrue(cap.contains("Part 2/3 · My Movie (2024).mkv · 5.0 GB — Ghost Drive mein ek file ki tarah khulegi"))
        assertTrue(UploadCaption.hasWarning(cap))
    }

    @Test fun tagWithShaAndOddNames() {
        val sha = "a".repeat(64)
        val i = SplitTag.Info("abcdef123456", 1, 12, 30 * GIB, "application/zip", "बैकअप फ़ाइल.zip", sha)
        assertEquals(i, SplitTag.parse(SplitTag.metadata(i)))
        // a newline in a name never breaks the tag line
        val j = SplitTag.Info("abcdef", 1, 2, 3 * GIB, "video/mp4", "a\nb.mp4")
        assertEquals("a b.mp4", SplitTag.parse(SplitTag.line(j))!!.name)
    }

    @Test fun badTagsAreIgnored() {
        assertNull(SplitTag.parse(null))
        assertNull(SplitTag.parse("hello"))
        assertNull(SplitTag.parse("#gd-split g:abcdef i:3/2 t:100 n:x"))      // index > count
        assertNull(SplitTag.parse("#gd-split g:abcdef i:1/1 t:100 n:x"))      // one part is not a split
        assertNull(SplitTag.parse("#gd-split g:abcdef i:1/2 t:0 n:x"))        // no size
        assertNull(SplitTag.parse("#gd-split g:XYZ i:1/2 t:10 n:x"))          // bad group id
        assertEquals("application/octet-stream", SplitTag.parse("#gd-split g:abcdef i:1/2 t:10 n:x.bin")!!.mime)
    }

    @Test fun stripKeepsUserText() {
        val i = SplitTag.Info("abcdef", 1, 2, 3 * GIB, "video/mp4", "a.mp4")
        val cap = UploadCaption.build("my notes", SplitTag.metadata(i))
        assertEquals("my notes", SplitTag.strip(UploadCaption.strip(cap)))
        assertEquals("plain", SplitTag.strip("plain"))
    }

    @Test fun partFileNames() {
        assertEquals("Movie.mkv.001", SplitTag.partFileName("Movie.mkv", 1, 3))
        assertEquals("Movie.mkv.012", SplitTag.partFileName("Movie.mkv", 12, 12))
        assertEquals("a.bin.0007", SplitTag.partFileName("a.bin", 7, 1200))
        assertEquals(12, SplitTag.newGroupId().length)
    }

    // ---------------------------------------------------------------- planning
    @Test fun splitOnlyAboveTheAccountLimit() {
        assertFalse(SplitPlan.needsSplit(UploadLimits.FREE_MAX, UploadLimits.FREE_MAX))
        assertTrue(SplitPlan.needsSplit(UploadLimits.FREE_MAX + 1, UploadLimits.FREE_MAX))
        assertFalse(SplitPlan.needsSplit(3 * GIB, UploadLimits.maxBytes(premium = true)))
        assertTrue(SplitPlan.needsSplit(3 * GIB, UploadLimits.maxBytes(premium = false)))
    }

    @Test fun partSizeAndSpace() {
        val p = SplitPlan.partSize(UploadLimits.FREE_MAX, 50 * GIB)!!
        assertEquals(1945 * MIB, p)
        assertTrue(p < UploadLimits.FREE_MAX)
        assertEquals(1945 * MIB, SplitPlan.partSize(UploadLimits.PREMIUM_MAX, 50 * GIB))
        // short on space: a smaller part (whole MiB), never below 256 MiB
        assertEquals(700 * MIB, SplitPlan.partSize(UploadLimits.FREE_MAX, 1000 * MIB))
        assertNull(SplitPlan.partSize(UploadLimits.FREE_MAX, 500 * MIB))
    }

    @Test fun rangesCoverTheFileExactly() {
        val size = 5 * GIB + 123
        val part = 1945 * MIB
        val r = SplitPlan.ranges(size, part)
        assertEquals(3, r.size)
        assertEquals(0L, r.first().first)
        assertEquals(size - 1, r.last().last)
        for (k in 1 until r.size) assertEquals(r[k - 1].last + 1, r[k].first)
        assertEquals(size, r.sumOf { it.last - it.first + 1 })
        assertEquals(1, SplitPlan.count(10, 100))
        assertEquals(emptyList<LongRange>(), SplitPlan.ranges(0, 100))
    }

    // ---------------------------------------------------------------- offset mapping
    @Test fun locateAcrossParts() {
        val m = PartMap(listOf(100L, 100L, 50L))
        assertEquals(250L, m.total)
        assertEquals(0 to 0L, m.locate(0))
        assertEquals(0 to 99L, m.locate(99))
        assertEquals(1 to 0L, m.locate(100))
        assertEquals(1 to 99L, m.locate(199))
        assertEquals(2 to 0L, m.locate(200))
        assertEquals(2 to 49L, m.locate(249))
        assertEquals(3 to 0L, m.locate(250))      // end
        assertEquals(3 to 0L, m.locate(10_000))
        assertEquals(1L, m.leftInPart(0, 99))
        assertEquals(0L, m.leftInPart(5, 0))
        assertEquals(0L, m.doneBefore(0)); assertEquals(100L, m.doneBefore(1)); assertEquals(200L, m.doneBefore(2)); assertEquals(250L, m.doneBefore(3))
    }

    @Test fun locateRealSizesAndEveryOffsetMapsBack() {
        val sizes = listOf(1945 * MIB, 1945 * MIB, 1234567L)
        val m = PartMap(sizes)
        for (off in listOf(0L, 1945 * MIB - 1, 1945 * MIB, 3890 * MIB - 1, 3890 * MIB, m.total - 1)) {
            val (i, inPart) = m.locate(off)
            assertEquals(off, m.starts[i] + inPart)
            assertTrue(inPart < sizes[i])
        }
    }

    /** Reading a whole "joined" stream through the map gives back exactly the original bytes (what the player and download do). */
    @Test fun readingThroughTheMapRebuildsTheFile() {
        val whole = ByteArray(1000) { (it * 31 + 7).toByte() }
        val sizes = listOf(334L, 334L, 332L)
        val parts = SplitPlan.ranges(1000, 334).map { whole.copyOfRange(it.first.toInt(), it.last.toInt() + 1) }
        assertEquals(sizes, parts.map { it.size.toLong() })
        val m = PartMap(sizes)
        for (start in listOf(0L, 1L, 332L, 333L, 500L, 999L)) {
            val out = java.io.ByteArrayOutputStream()
            var pos = start
            while (pos < m.total) {
                val (i, off) = m.locate(pos)
                val n = minOf(m.leftInPart(i, off), 97L).toInt()     // odd chunk size: crosses boundaries
                out.write(parts[i], off.toInt(), n)
                pos += n
            }
            assertTrue(whole.copyOfRange(start.toInt(), 1000).contentEquals(out.toByteArray()))
        }
    }

    @Test(expected = IllegalArgumentException::class) fun emptyPartsRejected() { PartMap(emptyList()) }

    // ---------------------------------------------------------------- grouping + index
    private fun part(id: Long, g: String, i: Int, n: Int) = SplitGroups.Part(id, SplitTag.Info(g, i, n, 999, "video/mp4", "m.mp4"), 333)

    @Test fun groupsShowOneItem() {
        val parts = listOf(part(30, "g1", 3, 3), part(10, "g1", 1, 3), part(20, "g1", 2, 3), part(50, "g2", 2, 2))
        val g = SplitGroups.group(parts)
        assertEquals(2, g.size)
        val g1 = g.getValue("g1")
        assertTrue(g1.complete)
        assertEquals(10L, g1.head!!.messageId)
        assertEquals(listOf(20L, 30L), g1.hiddenIds)
        val g2 = g.getValue("g2")
        assertFalse(g2.complete)       // part 1 missing
        assertNull(g2.head)
        assertEquals(setOf(20L, 30L, 50L), SplitGroups.hidden(parts))
        // a re-uploaded duplicate part keeps the newest copy
        val dup = SplitGroups.group(parts + part(31, "g1", 3, 3)).getValue("g1")
        assertEquals(listOf(10L, 20L, 31L), dup.parts.map { it.messageId })
    }

    @Test fun indexKeepsPartsAndHidesThem() {
        val meta = MetaIndex(items = mapOf("10" to ItemMeta(parts = listOf(10, 20, 30)), "5" to ItemMeta(star = true)))
        val back = MetaCodec.decode(MetaCodec.encode(meta))
        assertEquals(listOf(10L, 20L, 30L), back.items.getValue("10").parts)
        assertEquals(setOf(20L, 30L), SplitGroups.indexHidden(back.items))
        assertFalse(ItemMeta(parts = listOf(1, 2)).isEmpty)
        // older indexes (no "parts") still decode
        val old = MetaCodec.decode("""{"format":"ghostdrive-meta","items":{"7":{"star":true}}}""".toByteArray())
        assertEquals(emptyList<Long>(), old.items.getValue("7").parts)
    }

    // ---------------------------------------------------------------- TDLib messages -> drive items
    private fun file(id: Int, size: Long) = TdApi.File().apply {
        this.id = id; this.size = size; expectedSize = size
        local = TdApi.LocalFile(); remote = TdApi.RemoteFile()
    }
    private fun docMsg(id: Long, name: String, size: Long, caption: String) = TdApi.Message().apply {
        this.id = id; chatId = 42; date = 1_761_955_200
        content = TdApi.MessageDocument().apply {
            document = TdApi.Document().apply { fileName = name; mimeType = "application/octet-stream"; document = file(id.toInt(), size) }
            this.caption = TdApi.FormattedText(caption, emptyArray())
        }
    }

    @Test fun mapperHeadShowsWholeFile() {
        val i = SplitTag.Info("abcdef123456", 1, 3, 5 * GIB, "video/x-matroska", "Movie.mkv")
        val m = TdMapper.map(docMsg(1 shl 20, "Movie.mkv.001", 1945 * MIB, UploadCaption.build("", SplitTag.metadata(i))))!!
        assertEquals("Movie.mkv", m.name)
        assertEquals(5 * GIB, m.size)
        assertEquals(1945 * MIB, m.partBytes)
        assertEquals(FileKind.VIDEO, m.kind)
        assertEquals("video/x-matroska", m.mime)
        assertEquals("", m.caption)
        assertFalse(m.isSplitPart)
        assertEquals(i, m.split)
    }

    @Test fun mapperOtherPartsAreHidden() {
        val i = SplitTag.Info("abcdef123456", 2, 3, 5 * GIB, "video/x-matroska", "Movie.mkv")
        val m = TdMapper.map(docMsg(2 shl 20, "Movie.mkv.002", 1945 * MIB, UploadCaption.build("", SplitTag.metadata(i))))!!
        assertTrue(m.isSplitPart)
        // a normal file is untouched
        val n = TdMapper.map(docMsg(3 shl 20, "a.pdf", 10, "hi"))!!
        assertNull(n.split)
        assertEquals(10L, n.size)
        assertEquals("a.pdf", n.name)
    }
}
