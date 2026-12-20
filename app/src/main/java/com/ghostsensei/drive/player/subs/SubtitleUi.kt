package com.ghostsensei.drive.player.subs

import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

fun SubFont.family(): FontFamily = when (this) {
    SubFont.DEFAULT -> FontFamily.Default
    SubFont.SANS -> FontFamily.SansSerif
    SubFont.SERIF -> FontFamily.Serif
    SubFont.MONO -> FontFamily.Monospace
    SubFont.CONDENSED -> FontFamily(Typeface.create("sans-serif-condensed", Typeface.NORMAL))
    SubFont.MEDIUM -> FontFamily(Typeface.create("sans-serif-medium", Typeface.NORMAL))
    SubFont.CASUAL -> FontFamily(Typeface.create("casual", Typeface.NORMAL))
    SubFont.CURSIVE -> FontFamily.Cursive
}

/**
 * v2.9.10: THE subtitle renderer — the real lines on the video and the sample line both come from here, so every
 * setting (font, size × scale, colour, opacity, bold, spacing, background, border, shadow, alignment) is live.
 */
@Composable
fun SubtitleLine(text: String, style: SubStyle, pip: Boolean, modifier: Modifier = Modifier) {
    val density = LocalDensity.current.density
    val fs = style.effectiveSizeSp(pip)
    val family = remember(style.font) { style.font.family() }
    val ta = when (style.align) { SubAlign.LEFT -> TextAlign.Left; SubAlign.CENTER -> TextAlign.Center; SubAlign.RIGHT -> TextAlign.Right }
    val base = TextStyle(
        fontSize = fs.sp,
        fontFamily = family,
        fontWeight = if (style.bold) FontWeight.Bold else FontWeight.Medium,
        letterSpacing = style.letterSpacing.em,
        lineHeight = (fs * style.lineSpacing).sp,
        textAlign = ta,
    )
    val k = if (pip) 0.55f else 1f
    fun Color.op() = copy(alpha = alpha * style.opacity)
    Box(
        modifier.then(
            if (style.bgOn) Modifier.background(Color(style.bgColor), RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp)
            else Modifier
        )
    ) {
        if (style.borderOn) {
            Text(
                text,
                modifier = Modifier.clearAndSetSemantics { }, // the outline copy is not read out twice
                style = base.copy(
                    color = Color(style.borderColor).op(),
                    drawStyle = Stroke(width = style.borderWidth * density * 2f * k, join = StrokeJoin.Round),
                ),
            )
        }
        Text(
            text,
            style = base.copy(
                color = Color(style.color).op(),
                shadow = if (style.shadowOn) Shadow(Color(style.shadowColor).op(), Offset(3f * density * k, 3f * density * k), 6f * density * k) else null,
            ),
        )
    }
}

/**
 * v2.9.10: places the subtitle line over the video: inside the picture (above the black bar) when "Fit subtitles
 * into video" is on, else from the screen bottom; [bottomInset] lifts it above an open panel. When [draggable],
 * a vertical drag on the line moves the REAL position (bottom margin).
 */
@Composable
fun SubtitleOverlay(
    text: String,
    style: SubStyle,
    pip: Boolean,
    bottomInset: Dp,
    pictureRatio: Float?,
    pictureScale: Float,
    draggable: Boolean,
    onMarginChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    pictureTopAligned: Boolean = false,
) {
    if (text.isBlank()) return
    val styleNow by rememberUpdatedState(style)
    val onMargin by rememberUpdatedState(onMarginChange)
    BoxWithConstraints(modifier.fillMaxSize().padding(bottom = bottomInset)) {
        val d = LocalDensity.current
        val areaW = constraints.maxWidth.toFloat()
        val areaH = constraints.maxHeight.toFloat()
        val fit = style.fitToVideo && pictureRatio != null && !pip
        val gapB = if (fit) SubLayout.pictureBottomGapPx(areaW, areaH, pictureRatio!!, pictureScale, pictureTopAligned) else 0f
        val gapS = if (fit) SubLayout.pictureSideGapPx(areaW, areaH, pictureRatio!!, pictureScale) else 0f
        val align = when (style.align) { SubAlign.LEFT -> Alignment.BottomStart; SubAlign.CENTER -> Alignment.BottomCenter; SubAlign.RIGHT -> Alignment.BottomEnd }
        val side = with(d) { gapS.toDp() } + if (pip) 4.dp else 16.dp
        val bottom = if (pip) 4.dp else with(d) { gapB.toDp() } + style.bottomMarginDp.dp
        Box(
            Modifier
                .align(align)
                .padding(start = side, end = side, bottom = bottom)
                .widthIn(max = with(d) { areaW.toDp() })
                .then(
                    if (draggable) Modifier.pointerInput(Unit) {
                        detectVerticalDragGestures { change, dy ->
                            change.consume()
                            onMargin(SubLayout.dragMargin(styleNow.bottomMarginDp, dy, density))
                        }
                    } else Modifier
                ),
        ) {
            SubtitleLine(text, style, pip)
        }
    }
}
