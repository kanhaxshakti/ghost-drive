package com.ghostsensei.drive.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandIn
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt

/**
 * v2.9.9 (Kanha: "Google Drive jaisa"): the "+ New" FAB grows into the sheet (container-transform feel: the sheet
 * expands out of the FAB's bottom-right corner, ~280 ms emphasized), the scrim fades in, the option circles
 * scale+fade in with a 40 ms stagger; back / scrim tap / swipe-down play it in reverse. Follows Settings → Animation.
 */
@Composable
fun MorphSheet(visible: Boolean, onDismiss: () -> Unit, title: String, content: @Composable (stagger: @Composable (Int) -> Modifier) -> Unit) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = visible
    if (!state.currentState && !state.targetState && state.isIdle) return
    val cfg = MotionSettings.now
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val scrim by animateFloatAsState(if (visible) 0.45f else 0f, Motion.spec(240), label = "scrim")
        var dragY by remember { mutableFloatStateOf(0f) }
        val density = LocalDensity.current
        BackHandler(enabled = visible) { onDismiss() }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = scrim))
            .clickable(remember { MutableInteractionSource() }, null) { onDismiss() }) {
            AnimatedVisibility(
                visibleState = state,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = if (cfg.off) androidx.compose.animation.EnterTransition.None
                    else if (cfg.style == AnimStyle.FADE) fadeIn(tween(cfg.ms(200)))
                    else expandIn(Motion.spec<IntSize>(280), expandFrom = Alignment.BottomEnd) { IntSize(with(density) { 120.dp.roundToPx() }, with(density) { 56.dp.roundToPx() }) } + fadeIn(tween(cfg.ms(120))),
                exit = if (cfg.off) androidx.compose.animation.ExitTransition.None
                    else if (cfg.style == AnimStyle.FADE) fadeOut(tween(cfg.ms(160)))
                    else shrinkOut(tween(cfg.ms(220), easing = Motion.emphasized), shrinkTowards = Alignment.BottomEnd) { IntSize(with(density) { 120.dp.roundToPx() }, with(density) { 56.dp.roundToPx() }) } + fadeOut(tween(cfg.ms(180), delayMillis = cfg.ms(60))),
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                        .offset { IntOffset(0, dragY.roundToInt().coerceAtLeast(0)) }
                        .clickable(remember { MutableInteractionSource() }, null) { /* swallow taps */ }
                        .draggable(rememberDraggableState { d -> dragY = (dragY + d).coerceAtLeast(0f) }, Orientation.Vertical,
                            onDragStopped = { v -> if (dragY > with(density) { 90.dp.toPx() } || v > 1800f) onDismiss() else dragY = 0f }),
                ) {
                    Column(Modifier.navigationBarsPadding().padding(top = 10.dp, bottom = 16.dp)) {
                        Box(Modifier.align(Alignment.CenterHorizontally).size(width = 36.dp, height = 4.dp).clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)))
                        Spacer(Modifier.height(14.dp))
                        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp))
                        content { i -> Modifier.staggerIn(i, visible) }
                    }
                }
            }
        }
        LaunchedEffect(visible) { if (visible) dragY = 0f }
    }
}

/** Each option scales + fades in, 40 ms after the previous one (reverse is the sheet's own exit). */
@Composable
private fun Modifier.staggerIn(index: Int, visible: Boolean): Modifier {
    val cfg = MotionSettings.now
    val a = remember { Animatable(if (cfg.off) 1f else 0f) }
    LaunchedEffect(visible) {
        if (visible && !cfg.off) {
            a.snapTo(0f)
            kotlinx.coroutines.delay(cfg.ms(90 + index * 40).toLong())
            a.animateTo(1f, Motion.spec(240))
        }
    }
    return this.graphicsLayer {
        val v = a.value
        alpha = v.coerceIn(0f, 1f)
        val s = if (cfg.style == AnimStyle.FADE) 1f else 0.6f + 0.4f * v
        scaleX = s; scaleY = s
    }
}

/** One round option in a MorphSheet (64 dp circle, ripple on tap, label under). */
@Composable
fun MorphOption(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier.width(100.dp)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.size(64.dp).clip(CircleShape).clickable(remember { MutableInteractionSource() }, ripple(), onClick = onClick)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(28.dp)) }
        }
        Spacer(Modifier.height(8.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
fun MorphOptionsRow(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalArrangement = Arrangement.SpaceEvenly) { content() }
}
