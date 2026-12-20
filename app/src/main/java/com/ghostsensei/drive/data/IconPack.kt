package com.ghostsensei.drive.data

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * v2.9.9 (Kanha: "Prime UI" as a theme, not the default): a theme pack may carry its own icon set as vector paths
 * (icons.json, downloaded with the theme into filesDir/themes/<id>/) plus shape/type tokens. Nothing changes unless
 * the user applies such a pack; the default look stays as it is.
 */
@Serializable
data class IconPackFile(val version: Int = 1, val viewport: Float = 960f, val minY: Float = -960f, val icons: Map<String, String> = emptyMap())

@Serializable
data class ThemeTokens(
    val cornerScale: Float = 1f,     // rounder cards / sheets (1 = default)
    val weightBoost: Int = 0,        // +100 / +200 font weight on titles
    val glow: Boolean = false,       // soft accent glow on the FAB and selected chips
    val glass: Boolean = false,      // translucent "glass" cards
    val accent2: String = "",        // second colour for the accent gradient
)

object IconPack {
    /** Keys the app asks for; a pack may define any subset (missing ones fall back to the default icon). */
    val KEYS = listOf(
        "nav_home", "nav_starred", "nav_photos", "nav_files", "fab_add",
        "file_image", "file_video", "file_audio", "file_pdf", "file_doc", "file_sheet", "file_slides", "file_archive",
        "file_apk", "file_text", "file_code", "file_other", "folder",
        "player_play", "player_pause", "player_next", "player_prev", "player_rotate", "player_lock", "settings", "ai",
    )
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var icons: Map<String, ImageVector> = emptyMap()
    @Volatile var tokens: ThemeTokens = ThemeTokens(); private set
    @Volatile private var loadedFor: String? = "\u0000"

    private val PATH_OK = Regex("^[MmLlHhVvCcSsQqTtAaZz0-9.,\\-\\s]{1,8000}$")
    fun validPath(d: String): Boolean = PATH_OK.matches(d)

    fun parse(text: String): IconPackFile? = runCatching { json.decodeFromString(IconPackFile.serializer(), text) }.getOrNull()
        ?.let { f -> f.copy(icons = f.icons.filter { (k, v) -> k in KEYS && validPath(v) }) }

    /** Loads (or clears) the pack of the applied theme; cheap to call repeatedly. */
    fun load(ctx: Context, theme: StoreTheme?) {
        val id = theme?.id
        if (id == loadedFor) return
        loadedFor = id
        tokens = theme?.tokens ?: ThemeTokens()
        icons = emptyMap()
        if (theme == null || theme.icons.isBlank()) return
        val f = File(File(ThemeStore.dir(ctx), theme.id), "icons.json")
        val pack = runCatching { parse(f.readText()) }.getOrNull() ?: return
        icons = pack.icons.mapNotNull { (k, d) -> runCatching { k to build(k, d, pack.viewport, pack.minY) }.getOrNull() }.toMap()
    }

    private fun build(name: String, d: String, vp: Float, minY: Float): ImageVector =
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = vp, viewportHeight = vp)
            .addGroup(translationY = -minY)
            .addPath(pathData = PathParser().parsePathString(d).toNodes(), fill = SolidColor(Color.Black))
            .clearGroup()
            .build()

    /** The pack's icon for [key], or [fallback]. */
    fun icon(key: String, fallback: ImageVector): ImageVector = icons[key] ?: fallback
    val active: Boolean get() = icons.isNotEmpty()
}
