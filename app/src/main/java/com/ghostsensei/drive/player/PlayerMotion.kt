package com.ghostsensei.drive.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostsensei.drive.ui.reducedMotion
import com.ghostsensei.drive.ui.theme.Brand


/**
 * YouTube-style double-tap seek: an expanding arc on that side, three chevrons rippling, and a counter
 * that adds up ("+10s", "+20s"...) on repeated taps.
 */
@Composable
fun SeekRippleOverlay(burst: SeekBurst?, videoFrame: Size = Size.Zero, pan: Offset = Offset.Zero) {
    if (burst == null) return
    // v2.7: drawn only over the picture itself — the letterbox bars stay pure black during the effect
    val density = androidx.compose.ui.platform.LocalDensity.current
    val area = if (videoFrame.width > 1f && videoFrame.height > 1f) with(density) {
        Modifier.offset { IntOffset(pan.x.toInt(), pan.y.toInt()) }.size(videoFrame.width.toDp(), videoFrame.height.toDp()).clipToBounds()
    } else Modifier.fillMaxSize()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Box(area) { SeekRippleContent(burst) } }
}

@Composable
private fun SeekRippleContent(burst: SeekBurst) {
    val reduced = reducedMotion()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val forward = burst.side > 0
        val ripple = remember(burst.tapId) { Animatable(0f) }
        LaunchedEffect(burst.tapId) { if (reduced) ripple.snapTo(1f) else ripple.animateTo(1f, tween(450, easing = FastOutSlowInEasing)) }
        // v2.9.30: read in the draw phase (graphicsLayer), not in composition: reading it here recomposed the ripple every frame
        val chevPos = if (reduced) null else rememberInfiniteTransition(label = "chev")
            .animateFloat(0f, 3f, infiniteRepeatable(tween(750), RepeatMode.Restart), label = "c")
        Box(
            Modifier
                .align(if (forward) Alignment.CenterEnd else Alignment.CenterStart)
                .fillMaxHeight()
                .width(w * 0.42f),
        ) {
            // the arc: a huge circle clipped by the screen edge
            Canvas(Modifier.fillMaxSize()) {
                val r = size.height * 0.9f
                val cx = if (forward) size.width + r * 0.35f else -r * 0.35f
                drawCircle(Color.White.copy(alpha = 0.10f + 0.06f * (1f - ripple.value)), radius = r, center = Offset(cx, size.height / 2f))
                // tap ripple
                drawCircle(
                    Color.White.copy(alpha = 0.22f * (1f - ripple.value)),
                    radius = size.width * 0.15f + size.width * 0.6f * ripple.value,
                    center = Offset(size.width / 2f, size.height / 2f),
                )
            }
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
                    for (i in 0 until 3) {
                        val idx = if (forward) i else 2 - i
                        Icon(
                            Icons.Filled.PlayArrow, null, tint = Color.White,
                            modifier = Modifier.size(28.dp).graphicsLayer {
                                alpha = if (chevPos == null) 1f else (1f - ((chevPos.value - idx + 3f) % 3f) / 3f).coerceIn(0.25f, 1f)
                                if (!forward) rotationZ = 180f
                            },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                AnimatedContent(
                    targetState = burst.seconds,
                    transitionSpec = { (scaleIn(spring(0.5f, Spring.StiffnessMedium), 0.7f) + fadeIn()) togetherWith (fadeOut(tween(90))) },
                    label = "secs",
                ) { s ->
                    Text((if (forward) "+" else "-") + "${s}s", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        }
    }
}

/** Brightness / volume as a rounded pill that fills smoothly (volume above 100% glows gold = boost). */
@Composable
fun LevelPill(kind: Int, fraction: Float, label: String, modifier: Modifier = Modifier) {
    val fill by animateFloatAsState(fraction.coerceIn(0f, 1f), spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium), label = "lvl")
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(Color(0x99000000)).padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(if (kind == 1) Icons.Filled.BrightnessMedium else Icons.AutoMirrored.Filled.VolumeUp, null, tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(5.dp))
        Box(Modifier.width(5.dp).height(42.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.22f))) {
            val boost = kind == 2 && fraction > 0.5f
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(fill)
                    .background(if (boost) androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Brand.Gold, Brand.Violet)) else Brand.accent)
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Play ⇄ pause with a quick scale/rotate morph. */
@Composable
fun MorphPlayPause(playing: Boolean, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = playing,
        transitionSpec = {
            (scaleIn(spring(0.55f, Spring.StiffnessMediumLow), 0.5f) + fadeIn(tween(120))) togetherWith
                (scaleOut(tween(120), 0.5f) + fadeOut(tween(120)))
        },
        label = "pp",
    ) { p ->
        Icon(if (p) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play/Pause", tint = Color.White, modifier = modifier)
    }
}

/** Seekbar thumb that grows while dragging, with the time in a bubble above it. */
@Composable
fun SeekThumb(dragging: Boolean, timeText: String) {
    val reduced = reducedMotion()
    val s by animateFloatAsState(if (dragging) 1.7f else 1f, if (reduced) tween(0) else spring(0.5f, Spring.StiffnessMedium), label = "thumb")
    Box(contentAlignment = Alignment.Center) {
        if (dragging) {
            Box(
                Modifier.offset { IntOffset(0, (-34).dp.roundToPx()) }
                    .clip(RoundedCornerShape(10.dp)).background(Color(0xE6101018))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) { Text(timeText, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
        }
        Box(
            Modifier.size(12.dp).graphicsLayer { scaleX = s; scaleY = s }
                .clip(CircleShape).background(Color.White)
        )
    }
}

/** Letterbox math: the largest size with the video's ratio that fits inside the box (touches two edges). */
object VideoFit {
    fun fit(boxW: Float, boxH: Float, ratio: Float): Pair<Float, Float> {
        val r = if (ratio.isFinite() && ratio > 0f) ratio else 16f / 9f
        return if (boxW / boxH > r) (boxH * r) to boxH else boxW to (boxW / r)
    }
}
