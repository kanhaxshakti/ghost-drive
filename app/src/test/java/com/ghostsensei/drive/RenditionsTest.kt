package com.ghostsensei.drive

import com.ghostsensei.drive.core.ItemMeta
import com.ghostsensei.drive.core.MetaCodec
import com.ghostsensei.drive.core.MetaIndex
import com.ghostsensei.drive.core.Mp4Faststart
import com.ghostsensei.drive.core.Rendition
import com.ghostsensei.drive.core.RenditionFilter
import com.ghostsensei.drive.core.RenditionTag
import com.ghostsensei.drive.core.RenditionPurge
import com.ghostsensei.drive.core.RenditionPurge.Lookup
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.GZIPOutputStream

class RenditionsTest {
    // ---------------------------------------------------------------- index codec + backward compatibility

    @Test fun renditionsRoundTripInTheIndex() {
        val m = MetaIndex(
            updatedAt = 5,
            items = mapOf(
                "100" to ItemMeta(renditions = listOf(Rendition(720, 201, 50_000_000, 2_100_000, 1280), Rendition(360, 202, 12_000_000, 700_000, 640))),
                "101" to ItemMeta(star = true),
            ),
        )
        val back = MetaCodec.decode(MetaCodec.encode(m))
        assertEquals(m.items["100"]!!.renditions, back.items["100"]!!.renditions)
        assertTrue(back.items["101"]!!.star)
        assertEquals(setOf(201L, 202L), RenditionFilter.linkedIds(back.items))
    }

    @Test fun itemWithOnlyRenditionsIsKept() {
        val m = MetaIndex(items = mapOf("7" to ItemMeta(renditions = listOf(Rendition(360, 8)))))
        assertFalse(m.items["7"]!!.isEmpty)
        assertEquals(1, MetaCodec.decode(MetaCodec.encode(m)).items["7"]!!.renditions.size)
    }

    @Test fun oldV22IndexWithoutRenditionsStillDecodes() {
        // exactly what v2.2 wrote: version 2, no "renditions" key anywhere
        val old = """{"format":"ghostdrive-meta","version":2,"updatedAt":9,"folders":[{"id":"f1","name":"Anime"}],
            "items":{"55":{"folder":"f1","star":true,"bookmarks":[{"timeMs":1000,"label":"x"}],"resumeMs":4000}},
            "order":{"root":["m:55"]}}""".trimIndent()
        val gz = ByteArrayOutputStream().also { b -> GZIPOutputStream(b).use { it.write(old.toByteArray()) } }.toByteArray()
        val m = MetaCodec.decode(gz)
        assertEquals("f1", m.items["55"]!!.folder)
        assertTrue(m.items["55"]!!.renditions.isEmpty())
        assertEquals(4000L, m.items["55"]!!.resumeMs)
    }

    @Test fun newIndexIsReadableByAnOldReaderThatIgnoresUnknownKeys() {
        // v2.2 decodes with ignoreUnknownKeys: the extra "renditions" field must not break it
        val m = MetaIndex(items = mapOf("1" to ItemMeta(star = true, renditions = listOf(Rendition(480, 2)))))
        val text = java.util.zip.GZIPInputStream(MetaCodec.encode(m).inputStream()).readBytes().toString(Charsets.UTF_8)
        assertTrue(text.contains("\"renditions\""))
        val oldJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val asOld = oldJson.parseToJsonElement(text)
        assertNotNull(asOld)
    }

    @Test fun repairDropsBrokenRenditionEntries() {
        val m = MetaIndex(items = mapOf("1" to ItemMeta(renditions = listOf(Rendition(0, 5), Rendition(360, 0), Rendition(360, 9), Rendition(360, 10), Rendition(720, 11)))))
        val r = MetaCodec.repair(m).items["1"]!!.renditions
        assertEquals(listOf(720, 360), r.map { it.height })
    }

    // ---------------------------------------------------------------- hidden from the drive

    @Test fun captionTagRoundTrip() {
        val c = RenditionTag.caption(123456789L, 360)
        assertEquals(123456789L to 360, RenditionTag.parse(c))
        assertTrue(RenditionTag.isRendition(c))
        assertNull(RenditionTag.parse("my holiday video #gd"))
        assertFalse(RenditionTag.isRendition(""))
    }

    @Test fun renditionsAreHiddenFromLists() {
        data class Row(val id: Long, val caption: String)
        val rows = listOf(Row(1, ""), Row(2, RenditionTag.caption(1, 360)), Row(3, "nice"), Row(4, ""))
        val visible = RenditionFilter.visible(rows, linked = setOf(4L), id = { it.id }, caption = { it.caption })
        assertEquals(listOf(1L, 3L), visible.map { it.id })   // 2 by caption tag, 4 by index link
    }

    // ---------------------------------------------------------------- what to make


    // ---------------------------------------------------------------- fast-start MP4 (moov before mdat)

    private fun boxes(b: ByteArray): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>(); var p = 0
        while (p + 8 <= b.size) { val s = ByteBuffer.wrap(b, p, 4).int; out += String(b, p + 4, 4) to p; p += s }
        return out
    }

    private fun stco(b: ByteArray): List<Long> {
        val i = String(b, Charsets.ISO_8859_1).indexOf("stco")
        val n = ByteBuffer.wrap(b, i + 8, 4).int
        return (0 until n).map { ByteBuffer.wrap(b, i + 12 + it * 4, 4).int.toLong() and 0xffffffffL }
    }

    @Test fun faststartMovesMoovAndFixesOffsets() {
        val src = File(javaClass.classLoader!!.getResource("moov_at_end.mp4")!!.toURI())
        val inB = src.readBytes()
        assertFalse(Mp4Faststart.isFaststart(src))
        val out = File(System.getProperty("java.io.tmpdir"), "gd-faststart-out.mp4")
        assertTrue(Mp4Faststart.process(src, out))
        val outB = out.readBytes()
        assertEquals(inB.size, outB.size)
        val order = boxes(outB).map { it.first }
        assertTrue(order.toString(), order.indexOf("moov") < order.indexOf("mdat"))
        assertTrue(Mp4Faststart.isFaststart(out))
        val a = stco(inB); val b = stco(outB)
        assertEquals(a.size, b.size)
        for (k in a.indices) {   // every chunk offset still points at the same sample bytes
            assertArrayEquals(inB.copyOfRange(a[k].toInt(), a[k].toInt() + 16), outB.copyOfRange(b[k].toInt(), b[k].toInt() + 16))
        }
        assertFalse("already fast-start: nothing to do", Mp4Faststart.process(out, File(out.path + ".2")))
    }

    @Test fun v24PurgeDeletesOnlyTaggedCopiesNeverDriveItems() {
        val rows = listOf(101L to 1L, 102L to 1L, 103L to 2L, 5L to 3L, 104L to 4L, 106L to 6L)
        val looks = mapOf<Long, Lookup>(
            101L to Lookup.Found(RenditionTag.caption(1, 360)),   // tagged copy → delete
            102L to Lookup.Found("my holiday notes"),             // caption without the tag → keep
            103L to Lookup.Gone,                                  // message already gone → only drop the row
            104L to Lookup.Found(""),                             // not a document → keep
            5L to Lookup.Found(RenditionTag.caption(3, 360)),     // a drive item, even if tagged → never
        )
        val plan = RenditionPurge.plan(rows, driveItemIds = setOf(5L)) { looks[it] ?: Lookup.Unknown }
        assertEquals(listOf(101L), plan.delete)
        assertEquals(listOf(103L), plan.dropRows)
        assertTrue(plan.retryLater)                          // 106 couldn't be looked up → not deleted, retry later
        assertFalse(106L in plan.delete)
        // a row pointing at itself (corrupt) is never deleted
        val self = RenditionPurge.plan(listOf(7L to 7L), emptySet()) { Lookup.Found(RenditionTag.caption(7, 360)) }
        assertEquals(emptyList<Long>(), self.delete)
        assertFalse(self.retryLater)
        // a drive item is never even looked at
        var asked = false
        RenditionPurge.plan(listOf(9L to 1L), setOf(9L)) { asked = true; Lookup.Found(RenditionTag.caption(1, 360)) }
        assertFalse(asked)
    }
}
