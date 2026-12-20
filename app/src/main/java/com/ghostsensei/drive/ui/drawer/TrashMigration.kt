package com.ghostsensei.drive.ui.drawer

import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity

/**
 * v2.9.17 one-time migration: up to 2.9.16 Ghost AI's "delete" (and the photo viewer's Delete) moved files into a
 * root folder named exactly "Trash" instead of the real Bin, so they never showed in drawer › Bin. On upgrade every
 * file / folder directly inside such a folder goes into the Bin (restorable, normal 30-day rule) and back to My Drive's
 * root, and the empty "Trash" folder is removed.
 */
object TrashMigration {
    const val NAME = "Trash"
    const val PREF_DONE = "ai_trash_to_bin_v2917"

    data class Plan(
        val trashFolderIds: List<String>,
        /** Files directly inside a Trash folder. */
        val files: List<ItemEntity>,
        /** Folders directly inside a Trash folder (their contents travel with them). */
        val folders: List<FolderEntity>,
    ) {
        val binKeys: List<String> get() = files.map { "m:" + it.messageId } + folders.map { "f:" + it.id }
        val isEmpty: Boolean get() = trashFolderIds.isEmpty()
    }

    fun plan(allFolders: List<FolderEntity>, allItems: List<ItemEntity>): Plan {
        val trash = allFolders.filter { it.parentId == null && it.name == NAME }.map { it.id }
        if (trash.isEmpty()) return Plan(emptyList(), emptyList(), emptyList())
        val ids = trash.toSet()
        return Plan(
            trashFolderIds = trash,
            files = allItems.filter { it.folderId != null && it.folderId in ids },
            folders = allFolders.filter { it.parentId != null && it.parentId in ids },
        )
    }

}

/**
 * v2.9.17 (Kanha: drawer said "Bin 4", Bin screen said "Bin is empty"): the badge counted raw keys, the screen showed
 * only keys that still resolve to a file/folder. Both now use [resolve].
 */
object BinView {
    fun resolve(entries: Map<String, Long>, items: List<ItemEntity>, folders: List<FolderEntity>): List<Pair<com.ghostsensei.drive.data.DriveItem, Long>> {
        if (entries.isEmpty()) return emptyList()
        val byId = items.associateBy { it.messageId }
        val fById = folders.associateBy { it.id }
        return entries.entries.mapNotNull { (k, at) ->
            val item: com.ghostsensei.drive.data.DriveItem? = when {
                k.startsWith("m:") -> k.removePrefix("m:").toLongOrNull()?.let { byId[it] }?.let { com.ghostsensei.drive.data.DriveItem.File(it) }
                k.startsWith("f:") -> fById[k.removePrefix("f:")]?.let { com.ghostsensei.drive.data.DriveItem.Folder(it) }
                else -> null
            }
            item?.let { it to at }
        }.sortedByDescending { it.second }
    }
}
