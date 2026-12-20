package com.ghostsensei.drive.ui.drawer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.Badge
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.ui.Avatar
import com.ghostsensei.drive.ui.theme.Brand

/** Pages opened from the side drawer (Playlists UI row completely removed). */
enum class DrawerPage { RECENT, OFFLINE, BIN, STORAGE, HELP, ABOUT, ADDITIONAL }

fun storageColor(c: StorageCategory): Color = when (c) {
    StorageCategory.VIDEOS -> Color(0xFF7C5CFF)
    StorageCategory.PHOTOS -> Color(0xFF2F8CFF)
    StorageCategory.DOCUMENTS -> Color(0xFFFFB020)
    StorageCategory.AUDIO -> Color(0xFF2ECC71)
    StorageCategory.OTHER -> Color(0xFF9AA0A6)
}

fun storageLabel(c: StorageCategory): String = when (c) {
    StorageCategory.VIDEOS -> tr("Videos", "Videos", "वीडियो")
    StorageCategory.PHOTOS -> tr("Photos", "Photos", "फ़ोटो")
    StorageCategory.DOCUMENTS -> tr("Documents & PDF", "Documents & PDF", "दस्तावेज़ और PDF")
    StorageCategory.AUDIO -> tr("Audio", "Audio", "ऑडियो")
    StorageCategory.OTHER -> tr("Other (apps, zip…)", "Baaki (apps, zip…)", "अन्य (ऐप, zip…)")
}

@Composable
fun StorageStackBar(b: StorageBreakdown, modifier: Modifier = Modifier, height: Int = 6) {
    Row(
        modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        if (b.totalBytes > 0) {
            b.slices.filter { it.fraction > 0f }.forEach { s ->
                Box(Modifier.weight(s.fraction.coerceAtLeast(0.004f)).fillMaxHeight().background(storageColor(s.category)))
            }
        }
    }
}

@Composable
fun GhostDrawerContent(
    name: String,
    phone: String?,
    usedBytes: Long,
    breakdown: StorageBreakdown,
    binCount: Int,
    offlineCount: Int,
    transfersRunning: Int,
    cameraBackupOn: Boolean,
    current: DrawerPage?,
    onPage: (DrawerPage) -> Unit,
    onUploads: () -> Unit,
    onStarred: () -> Unit,
    onBots: () -> Unit = {},
    onWeb: () -> Unit = {},
    onSettings: () -> Unit,
    onCameraBackup: (Boolean) -> Unit,
) {
    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxHeight()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Row(Modifier.padding(start = 20.dp, end = 16.dp, top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(com.ghostsensei.drive.R.drawable.ic_ghost_big), null, Modifier.size(34.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Ghost Drive", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(name.ifBlank { "G" })
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name.ifBlank { "Ghost Drive" }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!phone.isNullOrBlank()) Text(phone, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                DrawerItem(Icons.Filled.Language, tr("Web", "Web", "वेब"), false, onClick = onWeb)
                DrawerItem(Icons.Filled.Description, "Additional", current == DrawerPage.ADDITIONAL) { onPage(DrawerPage.ADDITIONAL) }
                DrawerItem(Icons.Filled.History, tr("Recent", "Recent", "हाल की"), current == DrawerPage.RECENT) { onPage(DrawerPage.RECENT) }
                DrawerItem(Icons.Filled.CloudUpload, tr("Uploads", "Uploads", "अपलोड"), false, badge = transfersRunning.takeIf { it > 0 }?.toString(), onClick = onUploads)
                DrawerItem(Icons.Filled.OfflinePin, tr("Offline", "Offline", "ऑफ़लाइन"), current == DrawerPage.OFFLINE, badge = offlineCount.takeIf { it > 0 }?.toString()) { onPage(DrawerPage.OFFLINE) }
                DrawerItem(Icons.Filled.Star, tr("Starred", "Starred", "स्टार वाली"), false, onClick = onStarred)
                DrawerItem(Icons.Filled.SmartToy, tr("Bots", "Bots", "बॉट्स"), false, onClick = onBots)
                DrawerItem(Icons.Filled.Delete, tr("Bin", "Bin", "बिन"), current == DrawerPage.BIN, badge = binCount.takeIf { it > 0 }?.toString()) { onPage(DrawerPage.BIN) }
                NavigationDrawerItem(
                    icon = { Icon(Icons.Filled.PhotoCamera, null) },
                    label = { Text(tr("Camera backup", "Camera backup", "कैमरा बैकअप")) },
                    selected = false,
                    onClick = { onCameraBackup(!cameraBackupOn) },
                    badge = { Switch(checked = cameraBackupOn, onCheckedChange = { onCameraBackup(it) }) },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                )
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                DrawerItem(Icons.Filled.Settings, tr("Settings", "Settings", "सेटिंग्स"), false, onClick = onSettings)
                DrawerItem(Icons.AutoMirrored.Filled.HelpOutline, tr("Help & feedback", "Help & feedback", "मदद और सुझाव"), current == DrawerPage.HELP) { onPage(DrawerPage.HELP) }
                DrawerItem(Icons.Filled.Info, tr("About", "About", "परिचय"), current == DrawerPage.ABOUT) { onPage(DrawerPage.ABOUT) }
                Spacer(Modifier.height(8.dp))
            }
            HorizontalDivider()
            Column(
                Modifier.fillMaxWidth().clickable { onPage(DrawerPage.STORAGE) }.padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Cloud, null, tint = Brand.Violet, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(tr("Storage", "Storage", "स्टोरेज"), fontWeight = FontWeight.SemiBold)
                }
                StorageStackBar(breakdown)
                Text(
                    tr("${formatBytes(usedBytes)} used · Almost unlimited*", "${formatBytes(usedBytes)} use hua · Lagbhag unlimited*", "${formatBytes(usedBytes)} इस्तेमाल · लगभग असीमित*"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DrawerItem(icon: ImageVector, label: String, selected: Boolean, badge: String? = null, onClick: () -> Unit) {
    NavigationDrawerItem(
        icon = { Icon(icon, null) },
        label = { Text(label) },
        selected = selected,
        onClick = onClick,
        badge = if (badge != null) { { Badge { Text(badge) } } } else null,
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
    )
}
