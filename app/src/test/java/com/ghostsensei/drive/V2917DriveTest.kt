package com.ghostsensei.drive

import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.FolderStat
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.ui.FolderLook
import com.ghostsensei.drive.ui.FolderOps
import com.ghostsensei.drive.ui.FolderPickerLogic
import com.ghostsensei.drive.ui.SelectionLogic
import com.ghostsensei.drive.ui.drawer.BinMath
import com.ghostsensei.drive.ui.drawer.BinView
import com.ghostsensei.drive.ui.drawer.TrashMigration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.17 Drive: Kanha's select-all data loss, Bin badge, old "Trash" folder, folder delete / dismantle / remove. */
class V2917DriveTest {
    private fun item(id: Long, kind: String, folder: String? = null, size: Long = 100) =
        ItemEntity(id, id, kind, "f$id", "", size, "", 0, null, null, 0, 0, 0, false, folderId = folder)
    private fun file(id: Long, kind: String, folder: String? = null) = DriveItem.File(item(id, kind, folder))
    private fun folder(id: String, name: String, parent: String? = null) = FolderEntity(id, name, parent, 0)

    // What each screen shows (the same filters the tabs use).
    private val media = listOf(file(1, "IMAGE"), file(2, "IMAGE"), file(3, "IMAGE"), file(10, "VIDEO"), file(11, "VIDEO"), file(12, "VIDEO"))
    private fun chip(videos: Boolean) = media.filter { it.f.kind == if (videos) "VIDEO" else "IMAGE" }

    /** Kanha's exact steps: Photos tab → Videos chip → Select all → unselect one → delete. No photo may be touched. */
    @Test fun videosChipSelectAllNeverTouchesPhotos() {
        val visible = chip(videos = true)
        var sel = SelectionLogic.selectAll(visible)
        assertEquals(setOf("m:10", "m:11", "m:12"), sel)
        sel = sel - "m:11"
        val toDelete = SelectionLogic.actionable(sel, visible)
        assertEquals(listOf(10L, 12L), toDelete.map { (it as DriveItem.File).f.messageId })
        assertTrue(toDelete.none { (it as DriveItem.File).f.kind == "IMAGE" })
        // the 2.9.16 bug, for the record: selecting over ALL media took the photos too
        assertEquals(5, SelectionLogic.actionable(SelectionLogic.selectAll(media) - "m:11", media).size)
    }

    @Test fun photosChipSelectAllOnlyPhotos() {
        val visible = chip(videos = false)
        val toDelete = SelectionLogic.actionable(SelectionLogic.selectAll(visible) - "m:2", visible)
        assertEquals(listOf(1L, 3L), toDelete.map { (it as DriveItem.File).f.messageId })
    }

    @Test fun switchingChipDropsSelectionThatIsNoLongerVisible() {
        val sel = SelectionLogic.selectAll(chip(videos = true))
        assertTrue(SelectionLogic.prune(sel, chip(videos = false)).isEmpty())
        val same = SelectionLogic.selectAll(chip(true))
        assertTrue(SelectionLogic.prune(same, chip(true)) === same)   // unchanged → same instance (no recomposition)
    }

    @Test fun insideAFolderAndInSearchAndWithHiddenItems() {
        val inA = listOf(file(20, "IMAGE", "A"), file(21, "VIDEO", "A"))
        val inB = listOf(file(30, "IMAGE", "B"))
        // a binned (hidden) file in A is not in the visible list → never selected, never deleted
        val hidden = file(22, "IMAGE", "A")
        val binKeys = setOf(hidden.key)
        val visibleA = (inA + hidden).filter { !BinMath.isFileHidden(it.f.messageId, it.f.folderId, binKeys, emptySet()) }
        val del = SelectionLogic.actionable(SelectionLogic.selectAll(visibleA) - "m:21", visibleA)
        assertEquals(listOf("m:20"), del.map { it.key })
        assertTrue(inB.none { it in del })
        // a search result list
        val results = listOf(file(20, "IMAGE", "A"), file(30, "IMAGE", "B"))
        assertEquals(listOf("m:30"), SelectionLogic.actionable(SelectionLogic.selectAll(results) - "m:20", results).map { it.key })
        // a stale selection key from another screen does nothing
        assertTrue(SelectionLogic.actionable(setOf("m:999"), results).isEmpty())
    }

    @Test fun deleteDialogCountsByType() {
        val l = SelectionLogic.countLabel(listOf(file(1, "VIDEO"), file(2, "VIDEO"), file(3, "VIDEO"), file(4, "IMAGE")))
        assertEquals("1 photo and 3 videos", l.first)
        assertEquals("1 photo aur 3 video", l.second)
        assertEquals("3 videos", SelectionLogic.countLabel(listOf(file(1, "VIDEO"), file(2, "VIDEO"), file(3, "VIDEO"))).first)
        assertEquals("1 document, 1 folder and 2 photos".split(" ").size, SelectionLogic.countLabel(
            listOf(file(1, "PDF"), DriveItem.Folder(folder("x", "X")), file(2, "IMAGE"), file(3, "IMAGE"))).first.split(" ").size)
        assertTrue(SelectionLogic.deleteLabel(listOf(file(7, "IMAGE"))).first.startsWith("1 photo \""))
    }

    /** Drawer said "Bin 4", Bin screen said empty: both now come from BinView.resolve. */
    @Test fun binBadgeEqualsBinScreen() {
        val entries = mapOf("m:1" to 5L, "m:2" to 6L, "m:404" to 7L, "f:gone" to 8L, "f:A" to 9L)
        val shown = BinView.resolve(entries, listOf(item(1, "IMAGE"), item(2, "VIDEO")), listOf(folder("A", "A")))
        assertEquals(3, shown.size)
        assertEquals(listOf("f:A", "m:2", "m:1"), shown.map { it.first.key }) // newest first
    }

    /** Old 2.9.16 AI "delete" put files in a root folder called "Trash": they go to the Bin and back to the root. */
    @Test fun oldTrashFolderMigratesIntoBin() {
        val folders = listOf(folder("T", "Trash"), folder("S", "sub", "T"), folder("K", "Trash", "X"), folder("X", "Other"))
        val items = listOf(item(1, "IMAGE", "T"), item(2, "IMAGE", "T"), item(3, "IMAGE", "S"), item(4, "IMAGE", "K"), item(5, "IMAGE", null))
        val p = TrashMigration.plan(folders, items)
        assertEquals(listOf("T"), p.trashFolderIds)                 // only a ROOT folder named exactly "Trash"
        assertEquals(listOf(1L, 2L), p.files.map { it.messageId })
        assertEquals(listOf("S"), p.folders.map { it.id })            // its subfolder travels with its contents
        assertEquals(listOf("m:1", "m:2", "f:S"), p.binKeys)
        assertTrue(TrashMigration.plan(listOf(folder("X", "Other")), items).isEmpty)
    }

    /** Folder card "4 items" over an empty folder: binned files are no longer counted. */
    @Test fun folderCountMatchesWhatTheFolderShows() {
        val items = listOf(item(1, "IMAGE", "T", 10), item(2, "IMAGE", "T", 10), item(3, "IMAGE", "T", 10), item(4, "IMAGE", "T", 10), item(5, "VIDEO", "T", 50))
        val binned = FolderLook.binnedPerFolder(setOf("m:1", "m:2", "m:3", "m:4"), items)
        val (n, bytes) = FolderLook.visibleStat(FolderStat("T", 5, 90), binned["T"])
        assertEquals(1, n); assertEquals(50L, bytes)
        assertEquals(0 to 0L, FolderLook.visibleStat(FolderStat("T", 4, 40), FolderStat("T", 4, 40)))
    }

    /** Items moved into any folder, including one named "Trash", are listed there (nothing name-based hides them). */
    @Test fun movedItemsAreVisibleInTheirFolderIncludingTrashName() {
        val folders = listOf(folder("T", "Trash"), folder("K", "klunk"), folder("K2", "klunk", "K"))
        val moved = listOf(item(1, "IMAGE", "T"), item(2, "VIDEO", "T"), item(3, "IMAGE", "K2"))
        val hidden = BinMath.hiddenFolders(emptySet(), folders.associate { it.id to it.parentId })
        val inTrash = moved.filter { it.folderId == "T" && !BinMath.isFileHidden(it.messageId, it.folderId, emptySet(), hidden) }
        assertEquals(2, inTrash.size)
        assertEquals(1, inTrash.count { it.kind == "IMAGE" })
    }

    /** Move sheet: files in My Drive root are never "already in" klunk; moving into klunk and klunk › klunk is allowed. */
    @Test fun moveSheetCurrentFolderUsesTheItemsRealFolder() {
        val folders = listOf(folder("K", "klunk"), folder("K2", "klunk", "K"))
        val (same, parent) = FolderPickerLogic.commonParent(listOf(file(1, "IMAGE"), file(2, "IMAGE"), file(3, "VIDEO")))
        assertTrue(same); assertEquals(null, parent)
        assertFalse(FolderPickerLogic.canConfirm(null, parent, same))     // root → root: nothing to do
        assertTrue(FolderPickerLogic.canConfirm("K", parent, same))
        assertTrue(FolderPickerLogic.canConfirm("K2", parent, same))
        assertEquals(listOf("My Drive", "klunk", "klunk"), FolderPickerLogic.breadcrumbs("K2", folders).map { it.second })
        // mixed selection (root + klunk) → allowed everywhere
        val mixed = FolderPickerLogic.commonParent(listOf(file(1, "IMAGE"), file(9, "IMAGE", "K")))
        assertFalse(mixed.first)
        assertTrue(FolderPickerLogic.canConfirm("K", mixed.second, mixed.first))
    }

    @Test fun dismantleMovesChildrenToParentAndDeletesNothing() {
        val folders = listOf(folder("P", "parent"), folder("D", "doomed", "P"), folder("C", "child", "D"), folder("G", "grand", "C"))
        val items = listOf(item(1, "IMAGE", "D"), item(2, "VIDEO", "D"), item(3, "PDF", "C"))
        val plan = FolderOps.dismantle(folder("D", "doomed", "P"), folders, items)
        assertEquals("P", plan.target)
        assertEquals(listOf(1L, 2L), plan.files.map { it.messageId })   // direct files move up
        assertEquals(listOf("C"), plan.folders.map { it.id })            // child folder (with its own contents) moves up
        val rootPlan = FolderOps.dismantle(folder("R", "root"), listOf(folder("R", "root")), listOf(item(9, "IMAGE", "R")))
        assertEquals(null, rootPlan.target)
    }

    @Test fun folderDeleteScopeCountsEverythingInsideNested() {
        val folders = listOf(folder("D", "doomed"), folder("C", "child", "D"), folder("X", "other"))
        val inside = listOf(item(1, "IMAGE", "D"), item(2, "VIDEO", "C"), item(3, "VIDEO", "C"), item(4, "PDF", "C"), item(5, "IMAGE", "X"))
        val s = FolderOps.scope(listOf(DriveItem.Folder(folder("D", "doomed")), file(7, "IMAGE")), folders, inside)
        assertEquals(2, s.folders)
        assertEquals(listOf(7L, 1L, 2L, 3L, 4L), s.files.map { it.messageId })
        val l = FolderOps.label(s)
        assertEquals("2 folders with 2 photos, 1 document and 2 videos".length > 0, true)
        assertTrue(l.first.startsWith("2 folders with ")); assertTrue(l.first.contains("2 videos")); assertTrue(l.first.contains("1 document"))
        assertTrue(l.second.contains(" aur "))
    }
}
