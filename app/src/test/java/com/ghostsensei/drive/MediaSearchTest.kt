package com.ghostsensei.drive

import com.ghostsensei.drive.core.MediaSearch
import com.ghostsensei.drive.data.ItemEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** v2.9.49: Photos/Videos section search — every word must match name, custom name or caption. */
class MediaSearchTest {

    private fun item(id: Long, tg: String, caption: String = "", custom: String? = null) = ItemEntity(
        messageId = id, date = 0, kind = "VIDEO", tgName = tg, mime = "video/mp4", size = 1, caption = caption,
        fileId = 0, thumbFileId = null, mini = null, width = 0, height = 0, duration = 0, isForward = false, customName = custom,
    )

    private val vids = listOf(
        item(1, "1080p(@Anilot_Asia).mkv"),
        item(2, "output_6800f22d.mkv", caption = "wedding clip"),
        item(3, "IMG_1010.mp4", custom = "Mitsuri fight"),
    )

    @Test
    fun blankReturnsAll() {
        assertEquals(3, MediaSearch.filter(vids, "").size)
        assertEquals(3, MediaSearch.filter(vids, "  ").size)
    }

    @Test
    fun nameMatchIsCaseInsensitive() {
        assertEquals(listOf(1L), MediaSearch.filter(vids, "anilot").map { it.messageId })
    }

    @Test
    fun captionKeywordMatches() {
        assertEquals(listOf(2L), MediaSearch.filter(vids, "wedding").map { it.messageId })
    }

    @Test
    fun customNameMatches() {
        assertEquals(listOf(3L), MediaSearch.filter(vids, "mitsuri").map { it.messageId })
    }

    @Test
    fun everyWordMustMatch() {
        assertEquals(0, MediaSearch.filter(vids, "anilot wedding").size)
        assertEquals(listOf(2L), MediaSearch.filter(vids, "wedding clip").map { it.messageId })
    }

    @Test
    fun similarNamesViaSubstring() {
        assertEquals(listOf(1L), MediaSearch.filter(vids, "asia").map { it.messageId })
    }
}
