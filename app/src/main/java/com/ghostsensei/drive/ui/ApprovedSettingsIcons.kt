package com.ghostsensei.drive.ui

import androidx.compose.runtime.Composable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.R
import com.ghostsensei.drive.data.ThemeMode

internal fun settingsIconFamily(mode: ThemeMode): String = when(mode) {
    ThemeMode.SYSTEM, ThemeMode.LIGHT -> "aa"
    ThemeMode.DARK -> "z"
    ThemeMode.AMOLED -> "y"
}

internal fun approvedSettingsIconRes(category: String, mode: ThemeMode): Int = when(settingsIconFamily(mode)) {
    "aa" -> when(category) {
        "appearance" -> R.drawable.ic_settings_appearance_aa
        "language" -> R.drawable.ic_settings_language_aa
        "ghost_ai" -> R.drawable.ic_settings_ghost_ai_aa
        "ghost_player" -> R.drawable.ic_settings_ghost_player_aa
        "uploads" -> R.drawable.ic_settings_uploads_aa
        "streaming_cache" -> R.drawable.ic_settings_streaming_cache_aa
        "notifications" -> R.drawable.ic_settings_notifications_aa
        "privacy" -> R.drawable.ic_settings_privacy_aa
        "about" -> R.drawable.ic_settings_about_aa
        "reading_voices" -> R.drawable.ic_settings_reading_voices_aa
        else -> error("Unknown Settings icon category")
    }
    "z" -> when(category) {
        "appearance" -> R.drawable.ic_settings_appearance_z
        "language" -> R.drawable.ic_settings_language_z
        "ghost_ai" -> R.drawable.ic_settings_ghost_ai_z
        "ghost_player" -> R.drawable.ic_settings_ghost_player_z
        "uploads" -> R.drawable.ic_settings_uploads_z
        "streaming_cache" -> R.drawable.ic_settings_streaming_cache_z
        "notifications" -> R.drawable.ic_settings_notifications_z
        "privacy" -> R.drawable.ic_settings_privacy_z
        "about" -> R.drawable.ic_settings_about_z
        "reading_voices" -> R.drawable.ic_settings_reading_voices_z
        else -> error("Unknown Settings icon category")
    }
    "y" -> when(category) {
        "appearance" -> R.drawable.ic_settings_appearance_y
        "language" -> R.drawable.ic_settings_language_y
        "ghost_ai" -> R.drawable.ic_settings_ghost_ai_y
        "ghost_player" -> R.drawable.ic_settings_ghost_player_y
        "uploads" -> R.drawable.ic_settings_uploads_y
        "streaming_cache" -> R.drawable.ic_settings_streaming_cache_y
        "notifications" -> R.drawable.ic_settings_notifications_y
        "privacy" -> R.drawable.ic_settings_privacy_y
        "about" -> R.drawable.ic_settings_about_y
        "reading_voices" -> R.drawable.ic_settings_reading_voices_y
        else -> error("Unknown Settings icon category")
    }
    else -> error("Unknown Settings icon family")
}

@Composable
internal fun ApprovedSettingsIcon(category: String, mode: ThemeMode) {
    val id=approvedSettingsIconRes(category,mode)
    val resources=androidx.compose.ui.platform.LocalContext.current.resources
    val value=android.util.TypedValue()
    resources.getValue(id,value,true)
    val scale=when(value.density){120->32f/28f;160->32f/28f;240->45f/41f;320->60f/54f;480->86f/82f;640->114f/108f;else->32f/28f}
    Image(painterResource(id), contentDescription = null, modifier = Modifier.size(36.dp).graphicsLayer {scaleX=scale;scaleY=scale})
}
