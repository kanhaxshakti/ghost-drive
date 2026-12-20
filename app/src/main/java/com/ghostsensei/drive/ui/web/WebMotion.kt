package com.ghostsensei.drive.ui.web

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.ui.AnimStyle
import com.ghostsensei.drive.ui.Motion
import com.ghostsensei.drive.ui.MotionSettings
import com.ghostsensei.drive.ui.reducedMotion

/** Browser pages (tabs, bookmarks, history, settings) slide and fade in once; closing is instant. Follows Settings > Animation. */
@Composable
fun PageEnter(content: @Composable () -> Unit) {
    val reduced = reducedMotion()
    val a = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(reduced) { if (reduced) a.snapTo(1f) else a.animateTo(1f, Motion.spec(240)) }
    val style = MotionSettings.now.style
    Box(Modifier.graphicsLayer {
        alpha = a.value.coerceIn(0f, 1f)
        if (style != AnimStyle.FADE) translationX = (1f - a.value) * 28.dp.toPx()
    }) { content() }
}

/** Popups and dialog bodies grow from the point they belong to (origin awareness), short and interruptible. */
@Composable
fun PopIn(originY: Float = 0f, content: @Composable () -> Unit) {
    val reduced = reducedMotion()
    val a = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(reduced) { if (reduced) a.snapTo(1f) else a.animateTo(1f, Motion.spec(220)) }
    Box(Modifier.graphicsLayer {
        alpha = a.value.coerceIn(0f, 1f)
        val s = 0.92f + 0.08f * a.value
        scaleX = s; scaleY = s
        transformOrigin = TransformOrigin(0.5f, originY)
    }) { content() }
}

/** Page load bar: progress eases instead of jumping, and fades out when the page is done. */
@Composable
fun LoadBar(progress: Int, visible: Boolean) {
    val p by animateFloatAsState(progress / 100f, Motion.spec(200), label = "load")
    AnimatedVisibility(visible, exit = fadeOut(tween(160))) {
        LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().height(2.dp))
    }
}
