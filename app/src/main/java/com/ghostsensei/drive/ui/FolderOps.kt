package com.ghostsensei.drive.ui

import com.ghostsensei.drive.core.MetaCodec
import com.ghostsensei.drive.core.MetaFolder
import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity

/** v2.9.17 folder delete design (Kanha 10:22): pure plans, tested in V2917DriveTest. */
object FolderOps {
    /** Dismantle: direct children (files + subfolders) move to the folder's parent (null = My Drive). */
    data class Dismantle(val target: String?, val files: List<ItemEntity>, val folders: List<FolderEntity>)

    fun dismantle(folder: FolderEntity, allFolders: List<FolderEntity>, itemsInFolder: List<ItemEntity>): Dismantle =
        Dismantle(
            target = folder.parentId,
            files = itemsInFolder.filter { it.folderId == folder.id },
            folders = allFolders.filter { it.parentId == folder.id },
        )

    /**
     * What a delete of [selected] really touches: the selected files, the selected folders, and every file / subfolder
     * inside them (any depth). [itemsInside] = the items whose folderId is one of those folders.
     */
    data class Scope(val folders: Int, val files: List<ItemEntity>) {
        val fileCount: Int get() = files.size
        val total: Int get() = folders + files.size
    }

    fun scope(selected: List<DriveItem>, allFolders: List<FolderEntity>, itemsInside: List<ItemEntity>): Scope {
        val meta = allFolders.map { MetaFolder(it.id, it.name, it.parentId) }
        val folderIds = selected.filterIsInstance<DriveItem.Folder>().flatMap { MetaCodec.descendants(it.f.id, meta) }.toSet()
        val direct = selected.filterIsInstance<DriveItem.File>().map { it.f }
        val inside = itemsInside.filter { it.folderId != null && it.folderId in folderIds }
        val files = (direct + inside).distinctBy { it.messageId }
        return Scope(folders = folderIds.size, files = files)
    }

    /** "1 folder, 3 videos and 1 PDF" style label (en, Hinglish, Hindi). */
    fun label(scope: Scope): Triple<String, String, String> {
        val c = SelectionLogic.countLabel(scope.files.map { DriveItem.File(it) })
        fun f(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"
        val fe = if (scope.folders > 0) f(scope.folders, "folder", "folders") else ""
        val fh = if (scope.folders > 0) "${scope.folders} folder" else ""
        val fhi = if (scope.folders > 0) "${scope.folders} फ़ोल्डर" else ""
        fun join(a: String, b: String, and: String) = when { a.isEmpty() -> b; b.isEmpty() -> a; else -> "$a $and $b" }
        val e = join(fe, c.first, "with").ifEmpty { "0 files" }
        val h = join(fh, c.second, "aur").ifEmpty { "0 file" }
        val hi = join(fhi, c.third, "और").ifEmpty { "0 फ़ाइल" }
        return Triple(e, h, hi)
    }
}
