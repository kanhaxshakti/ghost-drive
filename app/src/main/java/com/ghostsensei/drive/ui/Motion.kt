package com.ghostsensei.drive.ui

import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.MaterialTheme
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.ui.theme.Brand

/**
 * Ghost Drive motion (v2.3, v2.9.9 speed/style): one place for the timings, so every screen moves the same way.
 */
object Motion {
    const val FAST = 200
    const val MEDIUM = 300
    val ease = FastOutSlowInEasing
    /** Material 3 emphasized easing. */
    val emphasized = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)
    private val c get() = MotionSettings.now

    /** Generic spec for any animate*AsState: tween / spring / snap depending on the user's choice. */
    fun <T> spec(base: Int = MEDIUM): androidx.compose.animation.core.FiniteAnimationSpec<T> {
        val m = c
        return when {
            m.off -> androidx.compose.animation.core.snap()
            m.style == AnimStyle.BOUNCY -> spring(dampingRatio = 0.6f, stiffness = (Spring.StiffnessMediumLow / (m.speed.mult * m.speed.mult)).coerceIn(50f, 3000f))
            m.style == AnimStyle.FADE -> tween(m.ms(base), easing = LinearEasing)
            else -> tween(m.ms(base), easing = emphasized)
        }
    }

    /** Things appearing (checkboxes, sheets content, chips): scale-pop / slide / fade by style. */
    fun enter(): androidx.compose.animation.EnterTransition {
        val m = c
        return when {
            m.off -> androidx.compose.animation.EnterTransition.None
            m.style == AnimStyle.FADE -> fadeIn(tween(m.ms(180)))
            m.style == AnimStyle.SLIDE -> slideInHorizontally(tween(m.ms(220),easing=emphasized)){it/8}+fadeIn(tween(m.ms(160)))
            m.style == AnimStyle.ZOOM -> scaleIn(tween(m.ms(240),easing=emphasized),initialScale=0.88f)+fadeIn(tween(m.ms(160)))
            m.style == AnimStyle.BOUNCY -> scaleIn(spec(260), initialScale = 0.6f) + fadeIn(tween(m.ms(140)))
            else -> scaleIn(tween(m.ms(220), easing = emphasized), initialScale = 0.8f) + fadeIn(tween(m.ms(160)))
        }
    }
    fun exit(): androidx.compose.animation.ExitTransition {
        val m = c
        return when {
            m.off -> androidx.compose.animation.ExitTransition.None
            m.style == AnimStyle.FADE -> fadeOut(tween(m.ms(140)))
            m.style == AnimStyle.SLIDE -> slideOutHorizontally(tween(m.ms(180),easing=emphasized)){-it/8}+fadeOut(tween(m.ms(120)))
            m.style == AnimStyle.ZOOM -> scaleOut(tween(m.ms(180),easing=emphasized),targetScale=0.94f)+fadeOut(tween(m.ms(120)))
            else -> scaleOut(tween(m.ms(160), easing = emphasized), targetScale = 0.85f) + fadeOut(tween(m.ms(120)))
        }
    }
    /** Top bar ↔ selection bar. */
    fun barSwap(): ContentTransform {
        val m = c
        if (m.off) return androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
        if (m.style == AnimStyle.FADE) return fadeIn(tween(m.ms(180))) togetherWith fadeOut(tween(m.ms(120)))
        val inSpec: androidx.compose.animation.core.FiniteAnimationSpec<androidx.compose.ui.unit.IntOffset> =
            if (m.style == AnimStyle.BOUNCY) spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium) else tween(m.ms(240), easing = emphasized)
        return (androidx.compose.animation.slideInVertically(inSpec) { h -> -h / 3 } + fadeIn(tween(m.ms(200)))) togetherWith
            (androidx.compose.animation.slideOutVertically(tween(m.ms(160))) { h -> h / 4 } + fadeOut(tween(m.ms(120))))
    }

    /** Material "fade through" (tabs, screens of equal rank). */
    fun fadeThrough(): ContentTransform {
        val m = c
        if (m.off) return androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
        if (m.style == AnimStyle.SLIDE) return settingsPageTransition(true, m)
        if (m.style == AnimStyle.ZOOM) return settingsPageTransition(true, m)
        if (m.style == AnimStyle.FADE) return fadeIn(tween(m.ms(220), delayMillis = m.ms(60))) togetherWith fadeOut(tween(m.ms(90)))
        val sc: androidx.compose.animation.core.FiniteAnimationSpec<Float> = if (m.style == AnimStyle.BOUNCY) spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow) else tween(m.ms(220), delayMillis = m.ms(70), easing = ease)
        return (fadeIn(tween(m.ms(220), delayMillis = m.ms(70), easing = LinearEasing)) + scaleIn(sc, initialScale = 0.96f)) togetherWith
            fadeOut(tween(m.ms(90), easing = LinearEasing))
    }

    /** Material "shared axis X" (going into / out of a folder). */
    fun sharedAxisX(forward: Boolean): ContentTransform {
        val m = c
        if (m.off) return androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
        if (m.style == AnimStyle.FADE) return fadeIn(tween(m.ms(MEDIUM))) togetherWith fadeOut(tween(m.ms(120)))
        val d = if (forward) 1 else -1
        val sl: androidx.compose.animation.core.FiniteAnimationSpec<androidx.compose.ui.unit.IntOffset> = if (m.style == AnimStyle.BOUNCY) spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow) else tween(m.ms(MEDIUM), easing = ease)
        return (slideInHorizontally(sl) { w -> d * w / 6 } + fadeIn(tween(m.ms(MEDIUM), m.ms(60)))) togetherWith
            (slideOutHorizontally(tween(m.ms(MEDIUM), easing = ease)) { w -> -d * w / 6 } + fadeOut(tween(m.ms(120))))
    }

    /** Viewer / player open: zoom up from slightly smaller + fade. */
    fun zoomIn(): ContentTransform {
        val m = c
        if (m.off) return androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
        if (m.style == AnimStyle.FADE) return fadeIn(tween(m.ms(FAST))) togetherWith fadeOut(tween(m.ms(FAST)))
        val damp = if (m.style == AnimStyle.BOUNCY) 0.6f else 0.85f
        return (scaleIn(spring(dampingRatio = damp, stiffness = Spring.StiffnessMediumLow / m.speed.mult.coerceAtLeast(0.3f)), initialScale = 0.9f) + fadeIn(tween(m.ms(FAST)))) togetherWith
            (scaleOut(tween(m.ms(FAST)), targetScale = 1.04f) + fadeOut(tween(m.ms(FAST))))
    }
}

@Composable
fun reducedMotion(): Boolean = motionCfg().off

/** Press feedback like modern apps: shrinks to 0.96 with a spring, light haptic on click. */
fun Modifier.pressClick(enabled: Boolean = true, onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val reduced = reducedMotion()
    val scale by animateFloatAsState(if (pressed && !reduced) 0.96f else 1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), label = "press")
    val haptic = LocalHapticFeedback.current
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .then(
            if (onLongClick != null) Modifier.combinedClickableCompat(src, enabled, onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick()
            }, onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLongClick() })
            else Modifier.clickable(src, androidx.compose.material3.ripple(), enabled) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick()
            }
        )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(src: MutableInteractionSource, enabled: Boolean, onClick: () -> Unit, onLongClick: () -> Unit): Modifier =
    this.combinedClickable(
        interactionSource = src, indication = androidx.compose.material3.ripple(), enabled = enabled,
        onLongClick = onLongClick, onClick = onClick,
    )

/** List / grid items fade up into place, staggered by index (only the first screenful). */
fun Modifier.fadeUpIn(index: Int): Modifier = composed {
    val reduced = reducedMotion()
    if (reduced || index > 14) return@composed this
    val a = remember { Animatable(0f) }
    val mc = MotionSettings.now
    LaunchedEffect(Unit) { a.animateTo(1f, if (mc.style == AnimStyle.BOUNCY) spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow) else tween(mc.ms(320), delayMillis = mc.ms(index * 28), easing = FastOutSlowInEasing)) }
    this.graphicsLayer {
        alpha = a.value.coerceIn(0f, 1f)
        translationY = if (mc.style == AnimStyle.FADE) 0f else (1f - a.value) * 18.dp.toPx()
    }
}

/** The brand gradient "New" button with a slow, subtle light sweep. */
@Composable
fun GradientFab(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, expanded: Boolean = true) {
    val reduced = reducedMotion()
    // v2.9.9: premium packs (Ghost Prime) paint the button with their own two-colour gradient
    val primary = MaterialTheme.colorScheme.primary
    val premiumBrush = remember(primary, com.ghostsensei.drive.data.IconPack.tokens.accent2) {
        com.ghostsensei.drive.data.ThemeColorsUtil.parseHex(com.ghostsensei.drive.data.IconPack.tokens.accent2)?.let { Brush.linearGradient(listOf(primary, Color(it))) }
    }
    val fabInk = if (premiumBrush != null) Color(0xFF15110A) else Color.White
    // v2.9.13 lag fix: the light sweep is read only while DRAWING (it used to recompose the whole button every frame)
    val sweepState: androidx.compose.runtime.State<Float>? = if (reduced) null else rememberInfiniteTransition(label = "fab").animateFloat(
        -1f, 2f, infiniteRepeatable(tween(3600, delayMillis = 2200, easing = LinearEasing), RepeatMode.Restart), label = "sweep",
    )
    // v2.9.13: with a theme, the button takes the theme's shape (octagon / pixel / pill…) and colours
    val v3 = com.ghostsensei.drive.ui.v3.LocalThemeV3.current
    val fabShape: androidx.compose.ui.graphics.Shape = if (v3 != null) MaterialTheme.shapes.large else RoundedCornerShape(20.dp)
    val v3Brush = remember(v3?.id) { v3?.let { Brush.linearGradient(listOf(Color(it.primary), Color(it.secondary))) } }
    val ink = if (v3 != null) { if (maxOf(Color(v3.primary).luminance(), Color(v3.secondary).luminance()) > 0.40f) Color(0xFF111114) else Color.White } else fabInk
    Row(
        modifier
            // v2.9.9: premium packs (Ghost Prime) add a soft accent glow
            .then(if (com.ghostsensei.drive.data.IconPack.tokens.glow || v3?.card == com.ghostsensei.drive.ui.v3.CardStyle.GLOW) Modifier.shadow(16.dp, fabShape, ambientColor = v3?.let { Color(it.primary) } ?: Brand.Violet, spotColor = v3?.let { Color(it.primary) } ?: Brand.Violet) else Modifier)
            .clip(fabShape)
            .background(v3Brush ?: premiumBrush ?: Brand.accent)
            .drawWithContent {
                drawContent()
                val sweep = sweepState?.value ?: 0f
                if (sweepState != null && sweep in -0.5f..1.5f) {
                    val x = size.width * sweep
                    drawRect(
                        Brush.linearGradient(
                            listOf(Color.Transparent, Color.White.copy(alpha = 0.22f), Color.Transparent),
                            start = Offset(x - size.width * 0.3f, 0f), end = Offset(x + size.width * 0.3f, size.height),
                        )
                    )
                }
            }
            .pressClick(onClick = onClick)
            .padding(horizontal = if (expanded) 20.dp else 16.dp, vertical = 16.dp)
            .animateContentSize(Motion.spec(220)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, text, tint = ink)
        // v2.9.9: shrinks to icon-only while scrolling down, extends again on scroll up
        androidx.compose.animation.AnimatedVisibility(expanded, enter = Motion.enter(), exit = Motion.exit()) {
            Row {
                Spacer(Modifier.width(10.dp))
                Text(text, color = ink, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

/** A thin brand-gradient line (under top bars). */
@Composable
fun AccentLine(modifier: Modifier = Modifier) {
    Box(modifier.background(Brand.accentHorizontal))
}

/** What the Drive screen is showing (for screen transitions). */
data class ScreenKey(val tab: Int, val path: List<String>)

/** Full-screen viewers (player, photos, PDF, text) open with a zoom + fade. */
@Composable
fun ZoomEnter(content: @Composable () -> Unit) {
    val cfg = motionCfg()
    val a = remember { Animatable(if (cfg.off) 1f else 0f) }
    LaunchedEffect(cfg) { if (cfg.off) a.snapTo(1f) else a.animateTo(1f, Motion.spec(280)) }
    Box(
        Modifier.graphicsLayer {
            alpha = a.value.coerceIn(0f, 1f)
            val s = if (cfg.style == AnimStyle.FADE || cfg.style == AnimStyle.SLIDE) 1f else 0.92f + 0.08f * a.value
            scaleX = s; scaleY = s
            translationX = if (cfg.style == AnimStyle.SLIDE) (1f - a.value) * size.width / 6f else 0f
        }
    ) { content() }
}
