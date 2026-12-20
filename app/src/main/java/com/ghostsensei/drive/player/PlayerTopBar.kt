package com.ghostsensei.drive.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One icon in Ghost Player's top bar. [id] decides whether it may move into ⋮ More on a narrow screen. */
data class TopBarAction(
    val id: String,
    val icon: ImageVector,
    val label: String,
    val tint: Color = Color.White,
    val onClick: () -> Unit,
)

/**
 * v2.9.10 (Kanha 8:47 PM, player top bar): on a phone in portrait the row of icons (Ghost AI, Smart Adjust, audio,
 * subtitles, PiP, ⋮) left the title almost no width, so the small "Ghost Player" label broke one syllable per line,
 * the title showed only "[…" and the size line sat under it. Now: no label, the title is one line with "…", the
 * second line only when there is real room, and on a narrow bar Audio + PiP move into ⋮ More (both are already in
 * that sheet). Pure numbers here so they can be unit-tested.
 */
object TopBarLayout {
    /** Content width (dp) below which the bar is "compact" (phones in portrait). */
    const val COMPACT_BELOW_DP = 600
    /** These move into ⋮ More on a compact bar. */
    val OVERFLOW_ON_COMPACT = setOf("audio", "pip")
    /** Smallest title width (dp) that still gets the second info line. */
    const val SUBINFO_MIN_TITLE_DP = 96

    fun compact(widthDp: Int): Boolean = widthDp in 1 until COMPACT_BELOW_DP
    fun visibleIds(ids: List<String>, widthDp: Int): List<String> =
        if (compact(widthDp)) ids.filter { it !in OVERFLOW_ON_COMPACT } else ids
    fun buttonDp(widthDp: Int): Int = if (compact(widthDp)) 44 else 48
    /** Width left for the title block after Back + the shown icons (never negative). */
    fun titleWidthDp(widthDp: Int, shownActions: Int): Int =
        (widthDp - buttonDp(widthDp) * (shownActions + 1) - 8).coerceAtLeast(0)
    fun showSubInfo(widthDp: Int, shownActions: Int): Boolean = titleWidthDp(widthDp, shownActions) >= SUBINFO_MIN_TITLE_DP
}

@Composable
fun PlayerTopBar(
    title: String,
    subInfo: String,
    onBack: () -> Unit,
    actions: List<TopBarAction>,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val w = maxWidth.value.toInt()
        val ids = TopBarLayout.visibleIds(actions.map { it.id }, w)
        val shown = actions.filter { it.id in ids }
        val btn = TopBarLayout.buttonDp(w).dp
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BarIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back", Color.White, btn, "player_back", onBack)
            Column(Modifier.weight(1f).padding(horizontal = 4.dp).testTag("player_title_block")) {
                Text(
                    title,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("player_title"),
                )
                if (subInfo.isNotEmpty() && TopBarLayout.showSubInfo(w, shown.size)) {
                    Text(
                        subInfo,
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("player_subinfo"),
                    )
                }
            }
            shown.forEach { a -> BarIcon(a.icon, a.label, a.tint, btn, "player_action_" + a.id, a.onClick) }
        }
    }
}

@Composable
private fun BarIcon(icon: ImageVector, label: String, tint: Color, size: androidx.compose.ui.unit.Dp, tag: String, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).clickable(role = Role.Button, onClickLabel = label, onClick = onClick).testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = tint)
    }
}

/**
 * v2.9.10 (Kanha 8:51 PM): the "Resumed from hh:mm:ss · Start over" chip sat right under the status bar, on top of
 * the top-bar icons, and stayed until the video had played 6 s (forever while paused). Now it sits clearly below the
 * bar and goes away after at most 5 s, on Start over, or as soon as the user seeks / opens a panel.
 */
object ResumeChip {
    const val AUTO_HIDE_MS = 5_000L
    /** Distance from the top (under the status bar): below the 60 dp top bar with a safe gap. */
    const val TOP_OFFSET_DP = 88
    fun visible(inPip: Boolean, resumeMs: Long, positionMs: Long): Boolean =
        !inPip && resumeMs > 0L && positionMs < resumeMs + 6_000L
}
