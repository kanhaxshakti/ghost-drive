package com.ghostsensei.drive.jobs

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostsensei.drive.data.ItemEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * v2.9.15 "Minimize everywhere" (Kanha Nov 4 2:51 AM: "sab jagah minimize ka system lao").
 * A long job that was minimized keeps running; this small floating pill shows it on every screen
 * (icon + %, or the number of jobs), can be dragged, and opens the Activity list on tap.
 * When jobs finish it turns into "✓ Ready" (tap opens the result, or the list when there are several).
 * Screens that show their own big progress card hide the pill meanwhile ([JobsPill.Hide]).
 */
object JobsPill {
    /** > 0 while a screen shows its own full progress card. */
    val suppress = MutableStateFlow(0)
    /** Finished jobs the user has already seen (tapped "Ready" or opened the list). */
    val seen = MutableStateFlow<Set<String>>(emptySet())

    @Composable
    fun Hide(active: Boolean = true) {
        if (!active) return
        DisposableEffect(Unit) { suppress.update { it + 1 }; onDispose { suppress.update { (it - 1).coerceAtLeast(0) } } }
    }

    enum class Mode { HIDDEN, RUNNING, READY, FAILED }
    data class State(val mode: Mode, val active: Int, val fraction: Float?, val kind: JobKind?, val ready: List<JobRow>, val failed: List<JobRow>)

    /** Jobs seen running in this app session (only those can turn into "Ready", so old finished jobs stay quiet). */
    val sawActive = MutableStateFlow<Set<String>>(emptySet())

    /**
     * Pure (tested): what the pill shows for these rows. Any running job shows; "✓ Ready" is only for results
     * (AI, exports, downloads) that ran in this session — finished uploads/auto-backup don't nag.
     */
    fun state(rows: List<JobRow>, seen: Set<String>, suppressed: Boolean, sawActive: Set<String> = rows.map { it.id }.toSet()): State {
        val active = rows.filter { it.status.active }
        fun result(r: JobRow) = r.kind != JobKind.UPLOAD && r.id in sawActive && r.id !in seen
        val ready = rows.filter { it.status == JobStatus.DONE && result(it) }
        val failed = rows.filter { it.status == JobStatus.FAILED && result(it) }
        val mode = when {
            suppressed -> Mode.HIDDEN
            active.isNotEmpty() -> Mode.RUNNING
            ready.isNotEmpty() -> Mode.READY
            failed.isNotEmpty() -> Mode.FAILED
            else -> Mode.HIDDEN
        }
        return State(mode, active.size, ActivityLogic.overallFraction(active), active.firstOrNull()?.kind, ready, failed)
    }

    fun icon(kind: JobKind?): String = when (kind) {
        JobKind.UPLOAD -> "⬆"; JobKind.DOWNLOAD -> "⬇"; JobKind.AI -> "✨"; JobKind.EXPORT -> "🎬"; JobKind.MODEL -> "🧠"; null -> "⇅"
    }

    /** Pure (tested): the pill's words. */
    fun label(s: State): String = when (s.mode) {
        Mode.RUNNING -> if (s.active > 1) "${s.active}" + (s.fraction?.let { " · ${(it * 100).toInt()}%" } ?: "") else s.fraction?.let { "${(it * 100).toInt()}%" } ?: "…"
        Mode.READY -> if (s.ready.size > 1) "✓ ${s.ready.size} " + tr("ready", "ready", "तैयार") else "✓ " + tr("Ready", "Ready", "तैयार")
        Mode.FAILED -> "⚠ " + tr("Failed", "Fail hua", "विफल")
        Mode.HIDDEN -> ""
    }

    /** Pure (tested): where a dragged pill rests — inside the screen, snapped to the nearer side. */
    fun snap(x: Float, y: Float, w: Float, h: Float, pillW: Float, pillH: Float, margin: Float): Pair<Float, Float> {
        val nx = if (x + pillW / 2 < w / 2) margin else w - pillW - margin
        return nx to y.coerceIn(margin, (h - pillH - margin).coerceAtLeast(margin))
    }
}

/** The pill + the app-wide Activity list. [onOpenItem] opens a finished Drive item (photo, video…). */
@Composable
fun JobsPillHost(onOpenItem: (ItemEntity) -> Unit) {
    val ctx = LocalContext.current
    val rows by remember(ctx) { ActivityJobs.rows(ctx) }.collectAsState(initial = emptyList())
    val suppressed by JobsPill.suppress.collectAsState()
    val seen by JobsPill.seen.collectAsState()
    val saw by JobsPill.sawActive.collectAsState()
    LaunchedEffect(rows) { val a = rows.filter { it.status.active }.map { it.id }; if (a.any { it !in saw }) JobsPill.sawActive.update { it + a } }
    val st = JobsPill.state(rows, seen, suppressed > 0, saw)
    var sheet by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // READY / FAILED fades away by itself after a while (the notification and the list keep it)
    LaunchedEffect(st.mode, st.ready.size, st.failed.size) {
        if (st.mode == JobsPill.Mode.READY || st.mode == JobsPill.Mode.FAILED) {
            delay(12_000)
            JobsPill.seen.update { it + st.ready.map { r -> r.id } + st.failed.map { r -> r.id } }
        }
    }
    fun open(r: JobRow) {
        scope.launch {
            val item = ActivityJobs.findResult(r)
            when {
                item != null -> { sheet = false; onOpenItem(item) }
                ActivityJobs.openLocal(ctx, r) -> sheet = false
                else -> android.widget.Toast.makeText(ctx, tr("Still uploading — try again in a moment", "Abhi upload ho rahi hai — thodi der mein kholo", "अभी अपलोड हो रही है"), android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val d = LocalDensity.current
        val w = with(d) { maxWidth.toPx() }; val h = with(d) { maxHeight.toPx() }
        val pillW = with(d) { 104.dp.toPx() }; val pillH = with(d) { 44.dp.toPx() }; val m = with(d) { 12.dp.toPx() }
        var px by remember { mutableFloatStateOf(Float.NaN) }
        var py by remember { mutableFloatStateOf(Float.NaN) }
        if (px.isNaN()) { px = w - pillW - m; py = h * 0.68f }
        AnimatedVisibility(st.mode != JobsPill.Mode.HIDDEN, enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut(),
            modifier = Modifier.offset { IntOffset(px.roundToInt(), py.roundToInt()) }) {
            val ready = st.mode == JobsPill.Mode.READY
            val bg = when (st.mode) { JobsPill.Mode.READY -> Color(0xFF1F8F5A); JobsPill.Mode.FAILED -> Color(0xFFB3261E); else -> Color(0xF0202230) }
            Row(
                Modifier.clip(RoundedCornerShape(22.dp)).background(bg).border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(22.dp))
                    .pointerInput(w, h) {
                        detectDragGestures(onDragEnd = { val (x, y) = JobsPill.snap(px, py, w, h, pillW, pillH, m); px = x; py = y }) { c, drag ->
                            c.consume(); px = (px + drag.x).coerceIn(0f, w - pillW); py = (py + drag.y).coerceIn(0f, h - pillH)
                        }
                    }
                    .clickable {
                        if (ready && st.ready.size == 1) { JobsPill.seen.update { it + st.ready[0].id }; open(st.ready[0]) }
                        else { sheet = true; JobsPill.seen.update { it + st.ready.map { r -> r.id } + st.failed.map { r -> r.id } } }
                    }
                    .padding(horizontal = 12.dp, vertical = 9.dp).testTag("jobs_pill"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (st.mode == JobsPill.Mode.RUNNING) Box(contentAlignment = Alignment.Center) {
                    val f = st.fraction
                    if (f != null) CircularProgressIndicator(progress = { f }, modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp, color = Color(0xFFB9A8FF), trackColor = Color.White.copy(alpha = 0.15f))
                    else CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp, color = Color(0xFFB9A8FF))
                    Text(JobsPill.icon(st.kind), fontSize = 10.sp, color = Color.White)
                }
                if (st.mode == JobsPill.Mode.RUNNING) Spacer(Modifier.width(8.dp))
                Text(JobsPill.label(st), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
            }
        }
    }
    if (sheet) ActivitySheet(
        rows = rows,
        onDismiss = { sheet = false },
        onCancel = { r -> ActivityJobs.cancel(ctx, r) },
        onClear = { ActivityJobs.clearFinished(ctx) },
        onOpen = { r -> open(r) },
    )
}

/** tr() that also works before the app is set up (tests, a worker started cold). */
private fun tr(en: String, hing: String, hi: String): String = runCatching { com.ghostsensei.drive.ai.tr(en, hing, hi) }.getOrDefault(hing)
