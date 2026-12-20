package com.ghostsensei.drive.edit

import androidx.compose.runtime.Composable
import com.ghostsensei.drive.data.ItemEntity

/**
 * Photo editor entry point: delegates to [com.ghostsensei.drive.edit.photo.PhotoEditorScreen].
 * Video Editor entry removed per UI & performance cleanup specification.
 */
@Composable
fun ImageEditorScreen(item: ItemEntity, onClose: () -> Unit, toast: (String) -> Unit, initialTool: String? = null) =
    com.ghostsensei.drive.edit.photo.PhotoEditorScreen(item, onClose, toast, initialTool)
