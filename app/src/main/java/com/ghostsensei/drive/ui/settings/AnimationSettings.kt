package com.ghostsensei.drive.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Animation
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.ui.AnimSpeed
import com.ghostsensei.drive.ui.AnimStyle
import com.ghostsensei.drive.ui.Motion
import com.ghostsensei.drive.ui.MotionSettings
import com.ghostsensei.drive.ui.motionCfg
import kotlinx.coroutines.delay

/** v2.9.9: Settings → Appearance → Animation (speed × style, live preview, applies at once). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnimationGroup() {
    val ctx = LocalContext.current
    val cfg = motionCfg()
    SettingsGroup(null) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically){ SettingsIcon(androidx.compose.material.icons.Icons.Filled.Speed);Spacer(Modifier.width(12.dp));Text(tr("Speed", "Speed", "गति"), style = MaterialTheme.typography.bodyMedium) }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimSpeed.entries.forEach { s ->
                    FilterChip(modifier = Modifier.testTag("anim_speed_${s.name}"), selected = cfg.speed == s, onClick = { MotionSettings.set(ctx, speed = s) }, label = { Text(speedLabel(s)) })
                }
            }
            Row(verticalAlignment=Alignment.CenterVertically){ SettingsIcon(androidx.compose.material.icons.Icons.Filled.Animation);Spacer(Modifier.width(12.dp));Text(tr("Style", "Style", "शैली"), style = MaterialTheme.typography.bodyMedium) }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimStyle.entries.forEach { s ->
                    FilterChip(modifier = Modifier.testTag("anim_style_${s.name}"), selected = cfg.style == s, enabled = !cfg.off, onClick = { MotionSettings.set(ctx, style = s) }, label = { Text(styleLabel(s)) })
                }
            }
            AnimPreview()

        }
    }
}

/** A small looping preview: a card pops in, a dot slides across. */
@Composable
private fun AnimPreview() {
    val cfg = motionCfg()
    var on by remember { mutableStateOf(true) }
    LaunchedEffect(cfg) { while (true) { delay(1300); on = !on } }
    val x by animateFloatAsState(if (on) 1f else 0f, Motion.spec(420), label = "pv")
    BoxWithConstraints(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(12.dp)) {
        val travel=with(androidx.compose.ui.platform.LocalDensity.current){(maxWidth-124.dp).coerceAtLeast(0.dp).toPx()}
        Box(Modifier.size(40.dp).graphicsLayer {
            translationX = if (cfg.style == AnimStyle.FADE || cfg.style == AnimStyle.ZOOM) 0f else x * travel
            alpha = if (cfg.style == AnimStyle.FADE) 0.25f + 0.75f * x else 1f
            val z=if(cfg.style==AnimStyle.ZOOM)0.65f+0.35f*x else 1f
            scaleX=z;scaleY=z
        }.clip(CircleShape).background(MaterialTheme.colorScheme.primary))
        AnimatedVisibility(on, Modifier.align(Alignment.CenterEnd), enter = Motion.enter(), exit = Motion.exit()) {
            Box(Modifier.size(width = 72.dp, height = 36.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                Text(tr("Hello", "Hello", "नमस्ते"), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    Spacer(Modifier.height(2.dp))
}

private fun speedLabel(s: AnimSpeed): String = when (s) {
    AnimSpeed.OFF -> tr("Off", "Off", "बंद")
    AnimSpeed.SLOW -> tr("Slow", "Dheere", "धीमी")
    AnimSpeed.SMOOTH -> tr("Smooth", "Smooth", "स्मूद")
    AnimSpeed.FAST -> tr("Fast", "Tez", "तेज़")
}

private fun styleLabel(s: AnimStyle): String = when (s) {
    AnimStyle.SMOOTH -> tr("Smooth", "Smooth", "स्मूद")
    AnimStyle.BOUNCY -> tr("Bouncy", "Bouncy", "उछलती")
    AnimStyle.SLIDE -> "Slide"
    AnimStyle.ZOOM -> "Zoom"
    AnimStyle.FADE -> tr("Fade (minimal)", "Fade (simple)", "फ़ेड (सरल)")
}
