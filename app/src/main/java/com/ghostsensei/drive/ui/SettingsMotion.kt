package com.ghostsensei.drive.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith

/** Hierarchical navigation, separate from equal-rank tab transitions. */
internal fun settingsPageDepth(pageName: String?, licences: Boolean): Int =
    if (licences) 2 else if (pageName != null) 1 else 0

internal fun settingsPageTransition(forward: Boolean, cfg: MotionCfg): ContentTransform {
    if (cfg.off) return EnterTransition.None togetherWith ExitTransition.None
    val fadeIn = fadeIn(tween(cfg.ms(220)))
    val fadeOut = fadeOut(tween(cfg.ms(160)))
    return when (cfg.style) {
        AnimStyle.FADE -> fadeIn togetherWith fadeOut
        AnimStyle.ZOOM -> (fadeIn + scaleIn(tween(cfg.ms(280), easing = Motion.emphasized), initialScale = if (forward) .92f else 1.04f)) togetherWith
            (fadeOut + scaleOut(tween(cfg.ms(240), easing = Motion.emphasized), targetScale = if (forward) 1.04f else .92f))
        else -> {
            val direction = if (forward) 1 else -1
            val spec: androidx.compose.animation.core.FiniteAnimationSpec<androidx.compose.ui.unit.IntOffset> =
                if (cfg.style == AnimStyle.BOUNCY) spring(dampingRatio = .8f, stiffness = (350f / (cfg.speed.mult * cfg.speed.mult)))
                else tween(cfg.ms(280), easing = Motion.emphasized)
            val divisor = if (cfg.style == AnimStyle.SLIDE) 3 else 6
            (slideInHorizontally(spec) { direction * it / divisor } + fadeIn) togetherWith
                (slideOutHorizontally(tween(cfg.ms(240), easing = Motion.emphasized)) { -direction * it / divisor } + fadeOut)
        }
    }
}
