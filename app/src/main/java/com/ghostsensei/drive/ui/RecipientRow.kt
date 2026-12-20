package com.ghostsensei.drive.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.data.DriveRepository

/** Exact TDLib row identity, no synthetic verified/presence badges. Photo failure keeps initials. */
@Composable
internal fun RecipientRow(chat: TgChat, repo: DriveRepository? = null, selected: Boolean? = null, onClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = RoundedCornerShape(16.dp),
        color = if (selected == true) colors.secondaryContainer else colors.surfaceContainerHigh,
        border = if (selected == true) BorderStroke(1.dp, colors.primary) else null,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().testTag("recipient_${chat.id}").then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (repo != null) RecipientAvatar(repo, chat, Modifier.size(42.dp)) else Avatar(chat.title.take(1).ifBlank { "?" }, Modifier.size(42.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(chat.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOf(chat.kind, chat.extra).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (selected != null) Checkbox(checked = selected, onCheckedChange = null)
        }
    }
}
