package com.ghostsensei.drive

import com.ghostsensei.drive.bots.BotCategory
import com.ghostsensei.drive.bots.BotEntry
import com.ghostsensei.drive.bots.BotFolderPlan
import com.ghostsensei.drive.bots.BotFolderPlan.ExistingFolder
import com.ghostsensei.drive.bots.BotFolderPlan.Limits
import com.ghostsensei.drive.bots.BotFolderPlan.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.9 Telegram folder plan: one folder per category, Telegram's folder/chat caps, "Ghost More", re-runs update. */
class BotsFolderPlanTest {
    private val ids = listOf("official", "ai", "image_edit", "video_edit", "downloaders", "files_pdf", "speech", "translate", "utility", "stickers", "music", "productivity", "groups")
    private val cats = ids.mapIndexed { i, id -> BotCategory(id, "Category $id", bots = (1..(i % 4 + 2)).map { BotEntry("${id}_b$it", "B$it", "d") }) }

    @Test fun namesFitTelegramsTwelveCharacters() {
        cats.forEach { assertTrue(BotFolderPlan.folderName(it.id, it.name).length <= 12) }
        assertEquals("Ghost AI", BotFolderPlan.folderName("ai", "AI assistants & images"))
        assertEquals("Ghost Tools", BotFolderPlan.folderName("utility", "QR & everyday tools"))
        assertTrue(BotFolderPlan.folderName("new_cat", "Supercalifragilistic stuff").length <= 12)
        assertEquals(13, cats.map { BotFolderPlan.folderName(it.id, it.name) }.toSet().size)   // all distinct
    }

    @Test fun perCategoryWhenThereIsRoom() {
        val p = BotFolderPlan.plan(cats.take(5), Mode.PER_CATEGORY, mergeLeftovers = true, existing = emptyList(), limits = Limits(30, 100))
        assertEquals(5, p.folders.size); assertEquals(5, p.newFolders); assertEquals(30, p.freeSlots)
        assertEquals(listOf("official"), p.folders[0].categoryIds)
        assertTrue(p.folders.all { it.existingId == null })
    }

    @Test fun capHitMergesLeftoversIntoGhostMore() {
        val existing = (2..5).map { ExistingFolder(it, "Mine $it") }        // 4 of the user's own folders, cap 10 -> 6 free
        val p = BotFolderPlan.plan(cats, Mode.PER_CATEGORY, true, existing, Limits(10, 100))
        assertEquals(6, p.freeSlots)
        assertEquals(6, p.folders.size); assertEquals(6, p.newFolders)
        assertEquals(BotFolderPlan.MORE_NAME, p.folders.last().name)
        assertEquals(ids.drop(5), p.folders.last().categoryIds)            // 5 own folders + "Ghost More" with the other 8
        assertTrue(p.skippedCategories.isEmpty())
    }

    @Test fun capHitWithoutMergeSkips() {
        val existing = (2..5).map { ExistingFolder(it, "Mine $it") }
        val p = BotFolderPlan.plan(cats, Mode.PER_CATEGORY, false, existing, Limits(10, 100))
        assertEquals(6, p.folders.size)
        assertEquals(ids.drop(6), p.skippedCategories)
    }

    @Test fun noRoomAtAll() {
        val existing = (2..11).map { ExistingFolder(it, "Mine $it") }
        val p = BotFolderPlan.plan(cats, Mode.PER_CATEGORY, true, existing, Limits(10, 100))
        assertEquals(0, p.freeSlots); assertTrue(p.folders.isEmpty()); assertEquals(ids, p.skippedCategories)
        val single = BotFolderPlan.plan(cats, Mode.SINGLE, true, existing, Limits(10, 100))
        assertTrue(single.folders.isEmpty()); assertEquals(ids, single.skippedCategories)
    }

    @Test fun rerunUpdatesExistingGhostFoldersInsteadOfDuplicating() {
        val existing = listOf(ExistingFolder(7, "Ghost AI"), ExistingFolder(8, "Ghost TG"), ExistingFolder(9, "Work"))
        val p = BotFolderPlan.plan(cats.take(3), Mode.PER_CATEGORY, true, existing, Limits(10, 100))
        assertEquals(listOf(8, 7, null), p.folders.map { it.existingId })
        assertEquals(1, p.newFolders)
        // even with zero free slots, our own folders can still be updated
        val full = (10..16).map { ExistingFolder(it, "Mine $it") } + existing
        val q = BotFolderPlan.plan(cats.take(3), Mode.PER_CATEGORY, false, full, Limits(10, 100))
        assertEquals(listOf("Ghost TG", "Ghost AI"), q.folders.map { it.name }); assertEquals(listOf("image_edit"), q.skippedCategories)
    }

    @Test fun singleFolderOptionAndChatCap() {
        val p = BotFolderPlan.plan(cats, Mode.SINGLE, true, emptyList(), Limits(10, 20))
        assertEquals(1, p.folders.size); assertEquals(BotFolderPlan.SINGLE_NAME, p.folders[0].name)
        val total = cats.sumOf { it.bots.size }
        assertEquals(20, p.folders[0].usernames.size); assertEquals(total - 20, p.folders[0].dropped.size)
        val again = BotFolderPlan.plan(cats, Mode.SINGLE, true, listOf(ExistingFolder(4, "Ghost Bots")), Limits(10, 100))
        assertEquals(4, again.folders[0].existingId); assertEquals(0, again.newFolders)
    }

    @Test fun ownNamesNeverIncludeUsersFolders() {
        val own = BotFolderPlan.ownNames(cats)
        assertTrue("Ghost Bots" in own && "Ghost More" in own && "Ghost AI" in own)
        assertTrue("Work" !in own)
    }
}
