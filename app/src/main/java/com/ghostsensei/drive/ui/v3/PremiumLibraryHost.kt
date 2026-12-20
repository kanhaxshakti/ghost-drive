package com.ghostsensei.drive.ui.v3
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
/** Keep the originating list alive while one stable full/floating player changes presentation. */
@Composable
internal fun PremiumLibraryHost(
    viewerPresent: Boolean,
    playerPresent: Boolean,
    otherViewer: @Composable () -> Unit,
    playerOverlay: @Composable () -> Unit,
    library: @Composable () -> Unit,
) {
    if (viewerPresent && !playerPresent) otherViewer()
    else Box(Modifier.fillMaxSize()) {
        library()
        playerOverlay()
    }
}

