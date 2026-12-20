package com.ghostsensei.drive.viewer

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostsensei.drive.ui.reducedMotion
import kotlin.math.sin

/** Visual loading cue only. No claim that AI is processing the document. */
@Composable
internal fun PdfLoading(modifier: Modifier = Modifier) {
    val phase = if (reducedMotion()) 0f else {
        val transition = rememberInfiniteTransition(label = "pdfGlow")
        transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "pdfGlowPhase").value
    }
    PdfLoadingFrame(phase, modifier)
}

@Composable
internal fun PdfLoadingFrame(phase: Float, modifier: Modifier = Modifier) {
    Column(modifier.testTag("pdf_loading_glow"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(72.dp, 30.dp)) {
            val colors = listOf(Color(0xFF8B70E8), Color(0xFF7863DE), Color(0xFF55A6DE))
            for (i in 0..2) {
                val pulse = (0.5f + 0.5f * sin((phase * 2f * Math.PI - i * 0.8f).toFloat()))
                val radius = (4f + pulse * 2.2f).dp.toPx()
                val center = Offset(size.width * (i + 1) / 4f, size.height / 2f)
                drawCircle(colors[i].copy(alpha = 0.13f), radius * 1.8f, center)
                drawCircle(colors[i].copy(alpha = 0.7f + pulse * 0.3f), radius, center)
            }
        }
        Text("Preparing page", color = Color(0xFF655C79), fontSize = 12.sp, style = MaterialTheme.typography.bodySmall)
    }
}
