package com.ghostsensei.drive.ui

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith

/** Sibling tabs replace their body immediately. Folder-axis navigation keeps its own animation. */
internal fun tabSwitchTransition(): ContentTransform = EnterTransition.None togetherWith ExitTransition.None

/** Incoming-only route motion preserves the sibling-tab disposal boundary. */
@androidx.compose.runtime.Composable
internal fun IncomingRouteMotion(route: Int, content: @androidx.compose.runtime.Composable () -> Unit) {
    val cfg=motionCfg()
    val progress=androidx.compose.runtime.remember(route) {androidx.compose.animation.core.Animatable(if(cfg.off)1f else 0f)}
    androidx.compose.runtime.LaunchedEffect(route,cfg) {
        if(cfg.off)progress.snapTo(1f) else progress.animateTo(1f,Motion.spec(240))
    }
    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.graphicsLayer {
        alpha=progress.value.coerceIn(0f,1f)
        translationY=if(cfg.off || cfg.style==AnimStyle.FADE || cfg.style==AnimStyle.SLIDE || cfg.style==AnimStyle.ZOOM)0f else (1f-progress.value)*12.dp.toPx()
        translationX=if(!cfg.off && cfg.style==AnimStyle.SLIDE)(1f-progress.value)*24.dp.toPx() else 0f
        val z=if(!cfg.off && cfg.style==AnimStyle.ZOOM)0.94f+0.06f*progress.value else 1f
        scaleX=z;scaleY=z
    }){content()}
}
