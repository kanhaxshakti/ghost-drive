package com.ghostsensei.drive.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable

/** The route at the instant the user starts a file/media pick, never a later navigation value. */
internal class UploadDestination(initialFolder: String? = null) {
    var folderId: String? by mutableStateOf(initialFolder)
        private set
    fun capture(folder: String?) { folderId = folder }
    companion object {
        val saver = Saver<UploadDestination, List<String>>(
            save = { it.folderId?.let(::listOf) ?: emptyList() },
            restore = { UploadDestination(it.firstOrNull()) },
        )
    }
}

@Composable
internal fun rememberUploadDestination(): UploadDestination = rememberSaveable(saver = UploadDestination.saver) { UploadDestination() }
