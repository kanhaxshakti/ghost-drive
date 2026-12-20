package com.ghostsensei.drive.bots

/**
 * v2.9.9 "Create Telegram folders" plan (pure, JVM-tested in BotsFolderPlanTest).
 * Default: one folder per category ("Ghost AI", "Ghost Tools", ...). Telegram folder names are 1–12 characters,
 * so each category has a short Ghost name. Second option: everything in one "Ghost Bots" folder.
 * Folders we made before (same name) are updated, never duplicated. When the folder cap is hit, categories that
 * don't fit can be merged into one "Ghost More" folder. A folder holds at most [Limits.chatsPerFolder] chats.
 */
object BotFolderPlan {
    const val SINGLE_NAME = "Ghost Bots"
    const val MORE_NAME = "Ghost More"
    const val MAX_NAME = 12

    private val SHORT = mapOf(
        "official" to "TG", "ai" to "AI", "image_edit" to "Image", "video_edit" to "Video", "downloaders" to "Saver",
        "files_pdf" to "Files", "speech" to "Voice", "translate" to "Lang", "utility" to "Tools", "stickers" to "GIFs",
        "music" to "Music", "productivity" to "Tasks", "groups" to "Groups", "adult" to "18+",
    )

    /** "Ghost <Short>", always <= 12 characters. */
    fun folderName(categoryId: String, categoryName: String): String {
        val short = SHORT[categoryId] ?: categoryName.split(' ', '&', ',', '/').firstOrNull { it.isNotBlank() }.orEmpty()
        return ("Ghost " + short.trim()).take(MAX_NAME).trim().ifBlank { MORE_NAME }
    }

    /** Every name this feature can create — only folders with one of these names are ever edited. */
    fun ownNames(cats: List<BotCategory>): Set<String> = cats.map { folderName(it.id, it.name) }.toSet() + SINGLE_NAME + MORE_NAME

    enum class Mode { PER_CATEGORY, SINGLE }

    data class Limits(val maxFolders: Int, val chatsPerFolder: Int)

    data class ExistingFolder(val id: Int, val name: String)

    data class Planned(
        val name: String,
        val existingId: Int?,            // null = create, else edit (merge into) this folder
        val categoryIds: List<String>,
        val usernames: List<String>,
        val dropped: List<String> = emptyList(),   // didn't fit the per-folder chat limit
    )

    data class Plan(
        val folders: List<Planned>,
        val skippedCategories: List<String>,       // no room and not merged
        val freeSlots: Int,                        // new folders still possible before this plan
        val newFolders: Int,                       // how many this plan creates
    )

    /** New folders the user can still add (folders we'd only update don't count). */
    fun freeSlots(existing: List<ExistingFolder>, limits: Limits): Int = (limits.maxFolders - existing.size).coerceAtLeast(0)

    fun plan(
        chosen: List<BotCategory>,
        mode: Mode,
        mergeLeftovers: Boolean,
        existing: List<ExistingFolder>,
        limits: Limits,
        allCats: List<BotCategory> = chosen,
    ): Plan {
        val byName = existing.associateBy { it.name }
        val slots = freeSlots(existing, limits)
        val cap = limits.chatsPerFolder.coerceAtLeast(1)
        fun planned(name: String, cats: List<BotCategory>): Planned {
            val users = cats.flatMap { c -> c.bots.map { it.username } }.distinctBy { it.lowercase() }
            return Planned(name, byName[name]?.id, cats.map { it.id }, users.take(cap), users.drop(cap))
        }
        if (chosen.isEmpty()) return Plan(emptyList(), emptyList(), slots, 0)
        if (mode == Mode.SINGLE) {
            val p = planned(SINGLE_NAME, chosen)
            return if (p.existingId == null && slots == 0) Plan(emptyList(), chosen.map { it.id }, 0, 0) else Plan(listOf(p), emptyList(), slots, if (p.existingId == null) 1 else 0)
        }
        var free = slots
        val out = ArrayList<Planned>()
        val left = ArrayList<BotCategory>()
        val moreExists = byName[MORE_NAME] != null
        val needNew = chosen.count { byName[folderName(it.id, it.name)] == null }
        // how many categories get a new folder of their own; with merging, one slot is kept for "Ghost More"
        var ownBudget = when {
            needNew <= free -> needNew
            mergeLeftovers && !moreExists -> (free - 1).coerceAtLeast(0)
            else -> free
        }
        chosen.forEach { c ->
            val name = folderName(c.id, c.name)
            when {
                byName[name] != null -> out += planned(name, listOf(c))
                ownBudget > 0 -> { out += planned(name, listOf(c)); ownBudget--; free-- }
                else -> left += c
            }
        }
        var skipped = left.map { it.id }
        if (left.isNotEmpty() && mergeLeftovers && (moreExists || free > 0)) {
            out += planned(MORE_NAME, left)
            if (!moreExists) free--
            skipped = emptyList()
        }
        return Plan(out, skipped, slots, slots - free)
    }
}
