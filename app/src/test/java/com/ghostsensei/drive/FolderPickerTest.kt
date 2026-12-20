package com.ghostsensei.drive

import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.ui.FolderPickerLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.4: the folder picker used by Move and by "Kahan save karein?" (upload). */
class FolderPickerTest {
    private fun f(id: String, name: String, parent: String? = null) = FolderEntity(id, name, parent, 0L)
    private fun file(id: Long, folder: String?) =
        DriveItem.File(ItemEntity(id, 1000, "VIDEO", "a$id.mp4", "video/mp4", 99, "", 1, null, null, 0, 0, 0, false, folderId = folder))

    private val tree = listOf(
        f("a", "Videos"), f("b", "Untitled folder"), f("c", "2026", "a"), f("d", "Reels", "c"), f("e", "apps"),
    )

    @Test fun defaultNameIsNewFolder() {
        assertEquals("New folder", FolderPickerLogic.DEFAULT_NEW_FOLDER)
    }

    @Test fun placeholderNamesGetRenameHint() {
        assertTrue(FolderPickerLogic.isPlaceholderName("Untitled folder"))
        assertTrue(FolderPickerLogic.isPlaceholderName("Untitled folder (2)"))
        assertTrue(FolderPickerLogic.isPlaceholderName("New folder"))
        assertTrue(FolderPickerLogic.isPlaceholderName("New folder (12)"))
        assertFalse(FolderPickerLogic.isPlaceholderName("Videos"))
        assertFalse(FolderPickerLogic.isPlaceholderName("New folder for reels"))
    }

    @Test fun childrenOfRootSortedCaseInsensitive() {
        val names = FolderPickerLogic.children(tree, null, emptySet(), emptySet()).map { it.name }
        assertEquals(listOf("apps", "Untitled folder", "Videos"), names)
    }

    @Test fun childrenSkipMovingAndBinned() {
        val names = FolderPickerLogic.children(tree, null, exclude = setOf("a"), hidden = setOf("e")).map { it.name }
        assertEquals(listOf("Untitled folder"), names)
        assertEquals(listOf("2026"), FolderPickerLogic.children(tree, "a", emptySet(), emptySet()).map { it.name })
    }

    @Test fun breadcrumbsRootFirst() {
        val c = FolderPickerLogic.breadcrumbs("d", tree)
        assertEquals(listOf("My Drive", "Videos", "2026", "Reels"), c.map { it.second })
        assertEquals(listOf(null, "a", "c", "d"), c.map { it.first })
        assertEquals(listOf("My Drive"), FolderPickerLogic.breadcrumbs(null, tree).map { it.second })
    }

    @Test fun breadcrumbsSurviveCycles() {
        val loop = listOf(f("x", "X", "y"), f("y", "Y", "x"))
        val c = FolderPickerLogic.breadcrumbs("x", loop)
        assertEquals("My Drive", c.first().second)
        assertTrue(c.size <= 3)
    }

    @Test fun backGoesOneLevelUp() {
        assertEquals("c", FolderPickerLogic.parentOf("d", tree))
        assertNull(FolderPickerLogic.parentOf("a", tree))
        assertNull(FolderPickerLogic.parentOf(null, tree))
    }

    @Test fun resolveAtFallsBackFromBadFolders() {
        assertEquals("d", FolderPickerLogic.resolveAt("d", tree, emptySet(), emptySet()))
        assertNull(FolderPickerLogic.resolveAt("gone", tree, emptySet(), emptySet()))
        // inside a folder that's being moved: back up to above it
        assertNull(FolderPickerLogic.resolveAt("d", tree, exclude = setOf("a"), hidden = emptySet()))
        assertEquals("a", FolderPickerLogic.resolveAt("d", tree, exclude = setOf("c"), hidden = emptySet()))
        // binned
        assertEquals("c", FolderPickerLogic.resolveAt("d", tree, emptySet(), hidden = setOf("d")))
    }

    @Test fun moveHereOffOnlyWhereItemsAlreadyAre() {
        assertFalse(FolderPickerLogic.canConfirm("a", "a", hasAlreadyIn = true))
        assertTrue(FolderPickerLogic.canConfirm("b", "a", hasAlreadyIn = true))
        assertFalse(FolderPickerLogic.canConfirm(null, null, hasAlreadyIn = true))
        // upload / mixed selection: anywhere, including My Drive
        assertTrue(FolderPickerLogic.canConfirm(null, null, hasAlreadyIn = false))
    }

    @Test fun commonParentOfSelection() {
        assertEquals(true to "a", FolderPickerLogic.commonParent(listOf(file(1, "a"), file(2, "a"), DriveItem.Folder(f("c", "2026", "a")))))
        assertEquals(true to null, FolderPickerLogic.commonParent(listOf(file(1, null), DriveItem.Folder(f("b", "Untitled folder")))))
        assertEquals(false to null, FolderPickerLogic.commonParent(listOf(file(1, "a"), file(2, null))))
        assertEquals(false to null, FolderPickerLogic.commonParent(emptyList()))
    }

    @Test fun movingFoldersExcluded() {
        assertEquals(setOf("c"), FolderPickerLogic.movingFolderIds(listOf(file(1, "a"), DriveItem.Folder(f("c", "2026", "a")))))
    }
}
