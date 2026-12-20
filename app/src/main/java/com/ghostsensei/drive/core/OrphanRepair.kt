package com.ghostsensei.drive.core

/** v2.9.17: items / folders that point at a folder that no longer exists (pure, unit-tested). */
object OrphanRepair {
    /** Message ids whose folderId is set but is not an existing folder. */
    fun orphanItems(items: List<Pair<Long, String?>>, folderIds: Set<String>): List<Long> =
        items.filter { (_, f) -> f != null && f !in folderIds }.map { it.first }

    /** Folder ids whose parent is set but missing (a folder can't be its own parent either). */
    fun orphanFolders(folders: List<Pair<String, String?>>, folderIds: Set<String>): List<String> =
        folders.filter { (id, p) -> p != null && (p !in folderIds || p == id) }.map { it.first }
}

/** v2.9.17: "klunk › op" for a folder id (root-first, cycle-safe); null when the folder is missing. */
object FolderPathText {
    fun of(folderId: String, folders: Map<String, Pair<String, String?>>): String? {
        val names = ArrayList<String>()
        var cur: String? = folderId
        val seen = HashSet<String>()
        while (cur != null && seen.add(cur) && names.size < 12) {
            val (name, parent) = folders[cur] ?: break
            names.add(name); cur = parent
        }
        if (names.isEmpty()) return null
        return names.asReversed().joinToString(" › ")
    }
}
