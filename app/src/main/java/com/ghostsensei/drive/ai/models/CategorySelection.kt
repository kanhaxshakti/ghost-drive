package com.ghostsensei.drive.ai.models

/** Functional categories are independent, even when their pipelines share a component. */
internal object CategorySelection {
    val defaults = mapOf("erase" to "photo:lama", "sky" to "photo:sky", "depth" to "photo:depth", "upscale" to "photo:upscale", "face" to "none", "cutout" to "builtin:subject", "generate" to "none", "expand" to "photo:expand-lama")
    fun selected(context: android.content.Context, category: String): String = context.getSharedPreferences("ai-category-models", 0).getString(category, defaults[category] ?: "none") ?: "none"
    suspend fun choose(context: android.content.Context, category: String, id: String) {
        require(category in defaults)
        require(id == "none" || id == defaults[category] || ModelCatalog.profiles.any { it.id == id && it.task == category && it.artifactVerified })
        com.ghostsensei.drive.edit.ai.AiPhotoOps.changeModelSelection {
            context.getSharedPreferences("ai-category-models", 0).edit().putString(category, id).apply()
        }
    }
    fun requireSelected(context: android.content.Context, category: String, id: String) {
        check(selected(context, category) == id) { "Choose a $category model in Ghost AI settings before using this tool." }
    }
}
