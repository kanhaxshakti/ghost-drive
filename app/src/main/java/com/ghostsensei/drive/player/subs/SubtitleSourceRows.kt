package com.ghostsensei.drive.player.subs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostsensei.drive.ui.theme.Brand

/** Full-width names. Purple describes selection; green describes timestamps, never dialogue sync. */
@Composable
fun SubtitleSourceRow(source: SubSource, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    val green = Color(0xFF74DC91)
    Column(
        modifier.fillMaxWidth().clip(shape)
            .background(when {
                source.best -> Color(0xFF123C29)
                source.selected -> Brand.Violet.copy(alpha = 0.26f)
                else -> Color.White.copy(alpha = 0.035f)
            })
            .border(if (source.selected) 2.dp else 1.dp,
                if (source.selected) Brand.Violet else Color.White.copy(alpha = 0.13f), shape)
            .semantics { selected = source.selected }
            .clickable(enabled = source.enabled, role = Role.RadioButton, onClick = source.onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(source.label, color = if (source.enabled) Color.White else Color.White.copy(alpha = 0.6f),
            fontSize = 13.sp, fontWeight = if (source.selected) FontWeight.SemiBold else FontWeight.Normal)
        if (source.best || source.selected) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (source.best) Text("Timing match", color = green, fontSize = 12.sp,
                modifier = Modifier.testTag("subtitle_timing_match"))
            if (source.selected) Text("Selected", color = Color(0xFFCAB2FF), fontSize = 12.sp,
                modifier = Modifier.testTag("subtitle_selected"))
        }
        source.timingLabel?.let { Text(it, color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp) }
    }
}

@Composable
fun SubtitleSourceList(sources: List<SubSource>) {
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp).testTag("subtitle_source_list"),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(sources) { source -> SubtitleSourceRow(source) }
    }
}
