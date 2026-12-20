package com.ghostsensei.drive.ui

/**
 * Explicit sort selection wins over a folder's saved manual-order default on every later visit.
 * Preserves per-folder sort choices (`Largest first`, `Newest first`, `My order`, `Name`) across navigation.
 */
class FolderSortMemory<T> {
    private val choices = HashMap<String?, T>()

    fun leave(folder: String?, selected: T) {
        choices[folder] = selected
    }

    fun enter(folder: String?, default: () -> T): T =
        choices.getOrPut(folder, default)

    fun peek(folder: String?): T? = choices[folder]

    fun snapshot(): Map<String?, T> = HashMap(choices)

    fun restore(saved: Map<String?, T>) {
        choices.putAll(saved)
    }
}
