package com.ghostsensei.drive

import com.ghostsensei.drive.core.ItemMeta
import com.ghostsensei.drive.core.MetaCodec
import com.ghostsensei.drive.core.MetaFolder
import com.ghostsensei.drive.core.MetaIndex
import com.ghostsensei.drive.core.MetaPlaylist
import com.ghostsensei.drive.core.VideoBookmark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetaCodecTest {
    private fun sample() = MetaIndex(
        updatedAt = 1_700_000_000_000,
        folders = listOf(
            MetaFolder("a", "Work", null, 1),
            MetaFolder("b", "Docs", "a", 2, starred = true),
            MetaFolder("c", "Photos 2026 🎉", null, 3),
        ),
        items = mapOf(
            "1048576" to ItemMeta(
                folder = "b",
                star = true,
                name = "Report final.pdf",
                bookmarks = listOf(VideoBookmark(12_000L, "Intro")),
                resumeMs = 45_000L,
            ),
            "2097152" to ItemMeta(folder = "c"),
            "3145728" to ItemMeta(), // empty -> dropped on encode
        ),
        order = mapOf(
            "root" to listOf("f:a", "f:c"),
            "a" to listOf("f:b", "m:1048576"),
        ),
        playlists = listOf(
            MetaPlaylist("pl1", "Favourites", listOf(1048576L), 10L)
        ),
    )

    @Test fun roundTripIsGzippedAndLossless() {
        val bytes = MetaCodec.encode(sample())
        assertEquals(0x1f.toByte(), bytes[0]); assertEquals(0x8b.toByte(), bytes[1])
        val back = MetaCodec.decode(bytes)
        assertEquals(sample().folders, back.folders)
        assertEquals(2, back.items.size)
        assertEquals(
            ItemMeta("b", true, "Report final.pdf", listOf(VideoBookmark(12_000L, "Intro")), 45_000L),
            back.items["1048576"]
        )
        assertNull(back.items["3145728"])
        assertEquals(listOf("f:a", "f:c"), back.order["root"])
        assertEquals(1, back.playlists.size)
        assertEquals("Favourites", back.playlists[0].name)
    }

    @Test fun plainJsonAccepted() {
        val json = """{"format":"ghostdrive-meta","version":1,"updatedAt":5,"folders":[{"id":"x","name":"X"}],"items":{"7":{"folder":"x"}},"future":"ignored"}"""
        val m = MetaCodec.decode(json.toByteArray())
        assertEquals("X", m.folders[0].name)
        assertEquals("x", m.items["7"]!!.folder)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsForeignJson() { MetaCodec.decode("""{"format":"other","updatedAt":1}""".toByteArray()) }

    @Test fun repairBreaksCyclesAndDanglingRefs() {
        val bad = MetaIndex(
            updatedAt = 1,
            folders = listOf(MetaFolder("a", "A", "b"), MetaFolder("b", "B", "a"), MetaFolder("c", "C", "missing")),
            items = mapOf("1" to ItemMeta(folder = "gone"), "2" to ItemMeta(folder = "a")),
            order = mapOf("gone_folder" to listOf("m:1"), "root" to listOf("f:a", "f:a")),
        )
        val fixed = MetaCodec.decode(MetaCodec.encode(bad))
        val byId = fixed.folders.associateBy { it.id }
        for (f in fixed.folders) {
            var p = f.parentId; var steps = 0
            while (p != null) { p = byId[p]?.parentId; steps++; assertTrue(steps < 10) }
        }
        assertNull(fixed.folders.first { it.id == "c" }.parentId)
        assertNull(fixed.items["1"]?.folder)
        assertEquals("a", fixed.items["2"]?.folder)
        assertNull(fixed.order["gone_folder"])
        assertEquals(listOf("f:a"), fixed.order["root"])
    }

    @Test fun pathAndDescendants() {
        val m = sample()
        val map = m.folders.associateBy { it.id }
        assertEquals(listOf("a", "b"), MetaCodec.pathOf("b", map).map { it.id })
        assertEquals(emptyList<String>(), MetaCodec.pathOf(null, map).map { it.id })
        assertEquals(setOf("a", "b"), MetaCodec.descendants("a", m.folders))
        assertEquals(setOf("c"), MetaCodec.descendants("c", m.folders))
    }

    @Test fun bigIndexStaysSmall() {
        val items = (1..20_000).associate { (it.toLong() shl 20).toString() to ItemMeta(folder = "a", star = it % 7 == 0) }
        val bytes = MetaCodec.encode(MetaIndex(updatedAt = 1, folders = listOf(MetaFolder("a", "A")), items = items))
        assertTrue("20k items encode to ${bytes.size} bytes", bytes.size < 300_000)
        assertEquals(20_000, MetaCodec.decode(bytes).items.size)
    }
}
