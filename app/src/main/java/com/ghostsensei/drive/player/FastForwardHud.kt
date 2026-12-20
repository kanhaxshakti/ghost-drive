package com.ghostsensei.drive.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * v2.9.16 (Kanha, Nov 4 4:11 AM: "2x animation ki premium animation karo, isme kahin bhi premium paid se nahi"):
 * the polished fast-forward effect shown to EVERYONE while the video is held at 2x. No Premium check.
 *
 * - Near the top: a readable "2x" label + three ▶ chevrons that light up one after another (a smooth sweep), each
 *   chevron with its own accent glow. v2.9.17: no pill / box / border behind them (Kanha), just a soft shadow.
 * - A light edge glow + a few speed lines streaming across the right edge (direction of travel).
 * - ~200 ms scale + fade in/out. Fixed sizes (no layout jumps); everything animates in the draw phase only
 *   (graphicsLayer / Canvas), so it costs no recomposition per frame and stays light on CPU.
 * Draw it inside a full-screen Box; it places itself.
 */
/** v2.9.17: the only thing behind "2x" now — a soft text shadow, no box. */
internal val FF_SHADOW = Shadow(color = Color.Black.copy(alpha = 0.6f), offset = Offset(0f, 2f), blurRadius = 8f)

@Composable
fun FastForwardHud(visible: Boolean, modifier: Modifier = Modifier, previewPhase: Float? = null, compact: Boolean = false) {
    if (compact) {
        AnimatedVisibility(visible=visible, modifier=modifier.fillMaxSize(), enter=fadeIn(tween(120)), exit=fadeOut(tween(120))) {
            Box(Modifier.fillMaxSize()) {
                Text("2x  »", color=Color.White, fontSize=13.sp, fontWeight=FontWeight.Bold,
                    modifier=Modifier.align(Alignment.TopCenter).padding(top=42.dp)
                        .background(Color(0xAA000000), RoundedCornerShape(12.dp)).padding(horizontal=12.dp,vertical=7.dp))
            }
        }
        return
    }
    val accent = MaterialTheme.colorScheme.primary
    AnimatedVisibility(
        visible = visible,
        modifier = modifier.fillMaxSize(),
        enter = fadeIn(tween(200)) + scaleIn(tween(200, easing = FastOutSlowInEasing), initialScale = 0.85f),
        exit = fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.9f),
    ) {
        FastForwardEffect(accent, Modifier.fillMaxSize(), previewPhase)
    }
}

@Composable
private fun FastForwardEffect(accent: Color, modifier: Modifier, previewPhase: Float? = null) {
    val bright = lerp(accent, Color.White, 0.55f)
    val t = rememberInfiniteTransition(label = "ff2x")
    val sweepA = t.animateFloat(0f, 1f, infiniteRepeatable(tween(750, easing = LinearEasing)), label = "sweep")
    val pulseA = t.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "pulse")
    val flowA = t.animateFloat(0f, 1f, infiniteRepeatable(tween(600, easing = LinearEasing)), label = "flow")
    // previewPhase (0..1): a fixed frame for previews / screenshots; null = the live animation
    val sweep: State<Float> = previewPhase?.let { p -> remember(p) { mutableFloatStateOf(p % 1f) } } ?: sweepA
    val pulse: State<Float> = previewPhase?.let { p -> remember(p) { mutableFloatStateOf(kotlin.math.abs(((p * 1.6f) % 2f) - 1f)) } } ?: pulseA
    val flow: State<Float> = previewPhase?.let { p -> remember(p) { mutableFloatStateOf((p * 1.25f) % 1f) } } ?: flowA

    Box(modifier.testTag("ff_hud")) {
        // right edge: soft accent glow + speed lines moving right
        Box(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(120.dp)
                .graphicsLayer { alpha = 0.55f + 0.35f * pulse.value }
                .background(Brush.horizontalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.28f))))
        )
        Canvas(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(150.dp)) {
            val w = size.width; val h = size.height
            val lanes = 9
            val f = flow.value
            for (i in 0 until lanes) {
                val y = h * (0.18f + 0.64f * i / (lanes - 1))
                val phase = (f + i * 0.29f) % 1f
                val len = w * (0.22f + 0.12f * (i % 3))
                val x = (w + len) * phase - len
                val a = 0.55f * (1f - kotlin.math.abs(phase - 0.5f) * 2f)
                drawLine(
                    brush = Brush.horizontalGradient(listOf(Color.Transparent, bright.copy(alpha = a)), startX = x, endX = x + len),
                    start = Offset(x, y), end = Offset(x + len, y), strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round,
                )
            }
        }
        // the pill (fixed size; the box around it leaves room for the glow)
        Box(Modifier.align(Alignment.TopCenter).padding(top = 56.dp).size(196.dp, 76.dp), contentAlignment = Alignment.Center) {
            // v2.9.17 (Kanha: "box ka hata hi do, animation mein koi chhedkhani mat karna"): the dark pill, its border and the
            // pill-shaped halo behind it are gone — only "2x" + the same animated chevrons (with their own glow) float over
            // the video. Same sizes and positions as before; a soft shadow keeps them readable on bright video.
            Row(
                Modifier.size(150.dp, 46.dp)
                    .testTag("ff_content") // v2.9.17: no background / border on this row (no box)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("2x", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp,
                    style = TextStyle(shadow = FF_SHADOW),
                    modifier = Modifier.padding(end = 12.dp).testTag("ff_label"))
                Canvas(Modifier.size(width = 66.dp, height = 22.dp)) {
                    val cw = size.width / 3f
                    val s = sweep.value * 3f
                    for (i in 0 until 3) {
                        val d = (s - i).let { if (it < 0f) it + 3f else it }
                        val g = (1f - d / 1.3f).coerceIn(0f, 1f) // 1 = just lit
                        val x0 = i * cw + cw * 0.22f + g * cw * 0.08f
                        val col = lerp(accent.copy(alpha = 0.45f), Color.White, g)
                        val path = Path().apply {
                            moveTo(x0, size.height * 0.12f)
                            lineTo(x0 + cw * 0.48f, size.height * 0.5f)
                            lineTo(x0, size.height * 0.88f)
                        }
                        // soft shadow under each chevron (readability on bright video; not part of the animation)
                        translate(0f, 1.5.dp.toPx()) {
                            drawPath(path, Color.Black.copy(alpha = 0.35f), style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                        if (g > 0.05f) drawPath(path, accent.copy(alpha = 0.45f * g), style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        drawPath(path, col, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
        }
    }
}
