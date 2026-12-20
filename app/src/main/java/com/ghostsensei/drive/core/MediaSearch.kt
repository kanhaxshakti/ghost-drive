package com.ghostsensei.drive.core

import com.ghostsensei.drive.data.ItemEntity

/**
 * v2.9.49 (Shakti, Nov 20): search inside the Photos tab's sections (Photos / Videos). Every query word must appear
 * in the name, the custom name or the caption ("milte-julte naam bhi aa jaenge"). Pure — unit-tested on the JVM.
 */
object MediaSearch {

    fun filter(items: List<ItemEntity>, query: String): List<ItemEntity> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return items
        return items.filter { item ->
            val hay = (item.name + "\n" + item.tgName + "\n" + item.caption).lowercase()
            words.all { w -> hay.contains(w) }
        }
    }
}
