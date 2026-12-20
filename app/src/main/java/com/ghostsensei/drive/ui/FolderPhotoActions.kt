package com.ghostsensei.drive.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.ai.tr

internal fun folderActionInk(accent: Color): Color =
    if ((accent.luminance() + .05f) / .05f >= 1.05f / (accent.luminance() + .05f)) Color.Black else Color.White

/** Uses the chosen app accent, not the unsaved folder colour-wheel value. */
@Composable
internal fun FolderPhotoActions(accent: Color, busy: Boolean, onGallery: () -> Unit, onRemove: () -> Unit) {
    val ink = folderActionInk(accent)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = onGallery, enabled = !busy,
            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = ink),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("folder_gallery_photo")) {
            Text(tr("Gallery photo", "Gallery photo", "गैलरी फ़ोटो"))
        }
        OutlinedButton(onClick = onRemove, enabled = !busy,
            border = BorderStroke(1.5.dp, if (busy) MaterialTheme.colorScheme.outline.copy(alpha=.4f) else accent),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = accent.copy(alpha=.12f),
                contentColor = MaterialTheme.colorScheme.onSurface),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("folder_remove_photo")) {
            Text(tr("Remove photo", "Photo hatao", "फ़ोटो हटाएँ"))
        }
    }
}
