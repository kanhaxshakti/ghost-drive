package com.ghostsensei.drive.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag

internal data class MoreAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

internal fun playerMoreActions(save: MoreAction?, remaining: List<MoreAction>): List<MoreAction> = if (save == null) remaining else listOf(save) + remaining

@Composable
internal fun PlayerMoreGrid(actions: List<MoreAction>) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 96.dp),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.heightIn(max = 480.dp).testTag("player_more_grid"), // v2.9.27: max, not fixed (short phones)
            ) {
                items(actions) { act ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { act.onClick() }.padding(6.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(act.icon, act.label, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(act.label, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, maxLines = 3)
                    }
                }
            }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerMoreSheet(actions: List<MoreAction>, onDismiss: () -> Unit, onDiagnostics: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        TextButton(onClick = onDiagnostics) { Text("Stream diagnostics (local only)") }
        Text("Ghost Player",style = MaterialTheme.typography.titleMedium,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        PlayerMoreGrid(actions)
        Spacer(Modifier.height(16.dp))
    }
}
