package com.ghostsensei.drive.legacyhud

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * TEST-ONLY copy of the v2.9.16 HUD (before shot for the 2.9.17 "no box" change).
 * v2.9.16 (Kanha, Nov 4 4:11 AM: "2x animation ki premium animation karo, isme kahin bhi premium paid se nahi"):
 * the polished fast-forward effect shown to EVERYONE while the video is held at 2x. No Premium check.
 *
 * - Pill near the top: a readable "2x" label + three ▶ chevrons that light up one after another (a smooth sweep),
 *   a soft glow behind the pill that breathes, and a gradient border in the theme's accent colour.
 * - A light edge glow + a few speed lines streaming across the right edge (direction of travel).
 * - ~200 ms scale + fade in/out. Fixed sizes (no layout jumps); everything animates in the draw phase only
 *   (graphicsLayer / Canvas), so it costs no recomposition per frame and stays light on CPU.
 * Draw it inside a full-screen Box; it places itself.
 */
@Composable
fun LegacyFastForwardHud(visible: Boolean, modifier: Modifier = Modifier, previewPhase: Float? = null) {
    val accent = MaterialTheme.colorScheme.primary
    AnimatedVisibility(
        visible = visible,
        modifier = modifier.fillMaxSize(),
        enter = fadeIn(tween(200)) + scaleIn(tween(200, easing = FastOutSlowInEasing), initialScale = 0.85f),
        exit = fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.9f),
    ) {
        LegacyFastForwardEffect(accent, Modifier.fillMaxSize(), previewPhase)
    }
}

@Composable
private fun LegacyFastForwardEffect(accent: Color, modifier: Modifier, previewPhase: Float? = null) {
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
            // breathing glow behind: soft layered halo inside this box (no hard edges, no offscreen layer); draw phase only
            Box(
                Modifier.fillMaxSize().drawBehind {
                    val p = pulse.value
                    val pillW = 150.dp.toPx(); val pillH = 46.dp.toPx()
                    val steps = 8
                    for (k in steps downTo 1) {
                        val g = k * (1.35f + 0.35f * p) * 1.dp.toPx()
                        val w = pillW + 2 * g; val h = pillH + 2 * g
                        drawRoundRect(
                            accent.copy(alpha = (0.045f + 0.05f * p)),
                            topLeft = Offset((size.width - w) / 2f, (size.height - h) / 2f),
                            size = androidx.compose.ui.geometry.Size(w, h),
                            cornerRadius = CornerRadius(h / 2f),
                        )
                    }
                }
            )
            Row(
                Modifier.size(150.dp, 46.dp)
                    .background(Brush.verticalGradient(listOf(Color(0xF0181826), Color(0xF00C0C14))), RoundedCornerShape(50))
                    .border(1.5.dp, Brush.horizontalGradient(listOf(accent, bright, accent)), RoundedCornerShape(50))
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("2x", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp,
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
                        if (g > 0.05f) drawPath(path, accent.copy(alpha = 0.45f * g), style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        drawPath(path, col, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
        }
    }
}
