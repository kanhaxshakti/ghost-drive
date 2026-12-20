package com.ghostsensei.drive.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** No viewer-added gutter, corner crop, or page separator. The source page stays unchanged. */
@Composable
internal fun PdfContinuousPages(
    pageCount: Int,
    state: LazyListState,
    modifier: Modifier = Modifier,
    content: @Composable (Int) -> Unit,
) {
    LazyColumn(state = state, contentPadding = PaddingValues(0.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp), modifier = modifier) {
        items(pageCount) { index ->
            Box(Modifier.fillMaxWidth().background(Color.White)) { content(index) }
        }
    }
}
