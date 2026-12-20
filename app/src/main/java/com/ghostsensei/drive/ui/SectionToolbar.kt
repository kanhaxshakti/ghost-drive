package com.ghostsensei.drive.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.ai.tr

/** A chip in a section's filter row; [count] shows as "Label · 12". */
data class SectionChip(val label: String, val count: Int? = null)

/**
 * v2.9.9 (Kanha liked the Files tab layout): ONE shared toolbar for every section — the filter chip row, then the
 * sort toggle on the left and grid/list on the right, with exactly the Files tab's spacing. Home, Starred, Photos and
 * Bin use it; Files keeps its own richer sort menu inside the same frame ([sortSlot]).
 */
@Composable
fun SectionToolbar(
    chips: List<SectionChip> = emptyList(),
    selected: Int = 0,
    onSelect: (Int) -> Unit = {},
    newestFirst: Boolean? = null,
    onToggleSort: () -> Unit = {},
    grid: Boolean? = null,
    onToggleGrid: () -> Unit = {},
    sortSlot: (@Composable () -> Unit)? = null,
    /** v2.9.49 (Shakti, Nov 20): section-only search toggle (Photos tab). */
    onSearch: (() -> Unit)? = null,
    searchActive: Boolean = false,
    /** v2.9.52 (Shakti, Nov 20): Photos tab 2-state layout toggle (0 grid, 1 list); overrides the plain grid/list icon when set. */
    photosLayout: Int? = null,
) {
    Column(Modifier.fillMaxWidth()) {
        if (chips.isNotEmpty()) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            chips.forEachIndexed { i, c ->
                FilterChip(selected = selected == i, onClick = { onSelect(i) },
                    label = { Text(if (c.count != null) "${c.label} · ${c.count}" else c.label, maxLines = 1) })
            }
        }
        if (newestFirst != null || grid != null || photosLayout != null || sortSlot != null || onSearch != null) Row(Modifier.padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                sortSlot != null -> sortSlot()
                newestFirst != null -> TextButton(onClick = onToggleSort) {
                    Text(if (newestFirst) tr("Newest first", "Naya pehle", "नया पहले") else tr("Oldest first", "Purana pehle", "पुराना पहले"))
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Filled.SwapVert, null, Modifier.size(16.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            if (onSearch != null) IconButton(onClick = onSearch) {
                Icon(if (searchActive) Icons.Filled.SearchOff else Icons.Filled.Search,
                    if (searchActive) tr("Close search", "Search band karo", "खोज बंद करें") else tr("Search this section", "Isi section mein dhundo", "इसी सेक्शन में खोजें"),
                    tint = if (searchActive) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Unspecified)
            }
            if (photosLayout != null) IconButton(onClick = onToggleGrid) {
                Icon(when (photosLayout) {
                    0 -> Icons.AutoMirrored.Filled.ViewList
                    else -> Icons.Filled.GridView
                }, tr("View", "View", "दृश्य"))
            } else if (grid != null) IconButton(onClick = onToggleGrid) { Icon(if (grid) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView, tr("View", "View", "दृश्य")) }
        }
    }
}

/** Kind chips used by Home (same set and order as the Files tab). */
fun kindChipLabels(): List<String> = KindFilter.entries.map { k ->
    when (k) {
        KindFilter.ALL -> tr("All", "Sab", "सभी")
        KindFilter.PHOTOS -> tr("Photos", "Photos", "फ़ोटो")
        KindFilter.VIDEOS -> tr("Videos", "Videos", "वीडियो")
        KindFilter.DOCS -> tr("Documents", "Documents", "दस्तावेज़")
        KindFilter.AUDIO -> tr("Audio", "Audio", "ऑडियो")
        KindFilter.APPS -> tr("APKs", "APKs", "APK")
        KindFilter.OTHER -> tr("Other", "Other", "अन्य")
    }
}

