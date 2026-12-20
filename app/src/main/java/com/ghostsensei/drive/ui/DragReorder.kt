package com.ghostsensei.drive.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.composed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.ghostsensei.drive.ai.tr
import kotlin.math.roundToInt

/** Pure maths for drag-to-reorder (unit tested). */
object ReorderMath {
    /** Index the dragged item lands on, from the drag offset, the slot size and the column count. */
    fun target(from: Int, dx: Float, dy: Float, w: Float, h: Float, cols: Int, n: Int): Int {
        if (n <= 0 || w <= 0f || h <= 0f) return from
        val c = cols.coerceAtLeast(1)
        val rows = (dy / h).roundToInt()
        val colSteps = if (c == 1) 0 else (dx / w).roundToInt()
        val fromCol = from % c
        val newCol = (fromCol + colSteps).coerceIn(0, c - 1)
        return (from + rows * c + (newCol - fromCol)).coerceIn(0, n - 1)
    }
    /** How many slots item [i] moves while [from] is hovering over [to]: -1, 0 or +1. */
    fun shift(i: Int, from: Int, to: Int): Int = when {
        from < 0 || i == from -> 0
        from < to && i in (from + 1)..to -> -1
        to < from && i in to until from -> 1
        else -> 0
    }
    /** Pixel offset of moving one slot from index [i] by [s] slots (grid aware). */
    fun slotOffset(i: Int, s: Int, w: Float, h: Float, cols: Int): Offset {
        if (s == 0) return Offset.Zero
        val c = cols.coerceAtLeast(1)
        val j = i + s
        return Offset(((j % c) - (i % c)) * w, ((j / c) - (i / c)) * h)
    }
    fun move(keys: List<String>, from: Int, to: Int): List<String> {
        if (from !in keys.indices || to !in keys.indices || from == to) return keys
        val m = keys.toMutableList(); val k = m.removeAt(from); m.add(to, k); return m
    }
}

/** Reorder coordinates and provisional target. The list changes only on drop. */
@Stable
class ReorderState {
    var draggingKey by mutableStateOf<String?>(null); private set
    var from by mutableIntStateOf(-1); private set
    var dx by mutableFloatStateOf(0f); private set
    var dy by mutableFloatStateOf(0f); private set
    var w by mutableFloatStateOf(0f)
    var h by mutableFloatStateOf(0f)
    var cols by mutableIntStateOf(1)
    var count by mutableIntStateOf(0)
    var scrollDelta by mutableFloatStateOf(0f)
    var pointerY by mutableFloatStateOf(0f)
    var viewportHeight by mutableFloatStateOf(0f)
    var overCancel by mutableStateOf(false); private set
    var cancelRect: Rect = Rect.Zero
    var startWindow: Offset = Offset.Zero; private set
    private var fingerInItem: Offset = Offset.Zero
    /** Called on finger up with (from, to) or null (cancelled/unchanged). */
    var onDrop: ((Pair<Int, Int>?) -> Unit)? = null
    val active: Boolean get() = draggingKey != null
    val target: Int get() = if (from < 0) -1 else ReorderMath.target(from, dx, dy, w, h, cols, count)

    fun start(key: String, index: Int, itemWindowTopLeft: Offset, finger: Offset) {
        draggingKey = key; from = index; dx = 0f; dy = 0f; overCancel = false
        startWindow = itemWindowTopLeft; fingerInItem = finger; scrollDelta = 0f; pointerY = itemWindowTopLeft.y + finger.y
    }
    fun drag(d: Offset) {
        dx += d.x; dy += d.y
        val p = startWindow + fingerInItem + Offset(dx, dy)
        overCancel = cancelRect != Rect.Zero && cancelRect.inflate(24f).contains(p)
    }
    /** Returns (from, to) to commit, or null when cancelled / unchanged. */
    fun drop(): Pair<Int, Int>? {
        val r = if (!overCancel && from >= 0 && target != from) from to target else null
        reset(); return r
    }
    fun reset() { scrollDelta = 0f; draggingKey = null; from = -1; dx = 0f; dy = 0f; overCancel = false }
}

/** Where the dragged item and its neighbours are drawn (lift + live shifting). */
fun Modifier.reorderVisual(state: ReorderState, key: String, index: Int): Modifier {
    return this.composed {
    val shifted = if (state.active) ReorderMath.slotOffset(index, ReorderMath.shift(index, state.from, state.target), state.w, state.h, state.cols) else Offset.Zero
    val shiftX by animateFloatAsState(shifted.x, Motion.spec(160), label = "reorderNeighborX")
    val shiftY by animateFloatAsState(shifted.y, Motion.spec(160), label = "reorderNeighborY")
    if (state.draggingKey == key) {
        this.zIndex(10f).graphicsLayer {
            translationX = state.dx; translationY = state.dy - state.scrollDelta
            scaleX = 1.06f; scaleY = 1.06f
            alpha = if (state.overCancel) 0.55f else 1f
            shadowElevation = 18f
        }
    } else this.graphicsLayer { translationX = shiftX; translationY = shiftY }
    }
}

/** Drag detection belongs to the viewport, so recycling a row cannot end a held gesture. */
@Composable
fun gridReorderInput(state: ReorderState?, grid: LazyGridState, keys: List<String>): Modifier {
    val currentKeys by rememberUpdatedState(keys)
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    LaunchedEffect(state?.active) {
        if (state == null || !state.active) return@LaunchedEffect
        var previous = 0L
        while (state.active) {
            var dt = 1f / 60f
            withFrameNanos { now ->
                if (previous != 0L) dt = ((now - previous) / 1_000_000_000f).coerceIn(0f, 0.05f)
                previous = now
                // Frame clock drives continuous scrolling even with a stationary finger.
                state.viewportHeight = grid.layoutInfo.viewportSize.height.toFloat()
            }
            val edge = 72f * density
            val velocity = when {
                state.pointerY < edge -> -600f * density * ((edge - state.pointerY) / edge).coerceIn(0f, 1f)
                state.pointerY > state.viewportHeight - edge -> 600f * density * ((state.pointerY - state.viewportHeight + edge) / edge).coerceIn(0f, 1f)
                else -> 0f
            }
            val consumed = grid.scrollBy(velocity * dt)
            state.scrollDelta += consumed
            state.drag(Offset(0f, consumed))
        }
    }
    if (state == null) return Modifier
    return Modifier.pointerInput(state, grid) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val point = down.position
            val hit = grid.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                info.key in currentKeys && point.x >= info.offset.x && point.x < info.offset.x + 52f * density &&
                    point.y >= info.offset.y && point.y < info.offset.y + minOf(info.size.height.toFloat(), if (state.cols > 1) 48f * density else info.size.height.toFloat())
            }
            // Outside the left two-line handle, leave the gesture to normal list scrolling.
            if (hit == null) return@awaitEachGesture
            val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            val index = currentKeys.indexOf(hit.key)
            if (index < 0) return@awaitEachGesture
            state.w = hit.size.width.toFloat(); state.h = hit.size.height.toFloat()
            state.start(currentKeys[index], index, Offset(hit.offset.x.toFloat(), hit.offset.y.toFloat()), held.position - Offset(hit.offset.x.toFloat(), hit.offset.y.toFloat()))
            state.pointerY = held.position.y
            val released = drag(held.id) { change ->
                val delta = change.positionChange(); change.consume(); state.pointerY = change.position.y; state.drag(delta)
            }
            if (released && state.active) state.onDrop?.invoke(state.drop()) else state.reset()
        }
    }
}

/** The floating "✕ Cancel" pill shown in the middle while dragging; back press cancels too. */
@Composable
fun ReorderCancelPill(state: ReorderState, modifier: Modifier = Modifier) {
    BackHandler(enabled = state.active) { state.reset() }
    AnimatedVisibility(state.active, modifier = modifier, enter = Motion.enter(), exit = Motion.exit()) {
        val scale by animateFloatAsState(if (state.overCancel) 1.15f else 1f, Motion.spec(160), label = "cancelPill")
        Row(
            Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
                .onGloballyPositioned { state.cancelRect = it.boundsInWindow() }
                .shadow(8.dp, RoundedCornerShape(50))
                .clip(RoundedCornerShape(50))
                .background(if (state.overCancel) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.inverseSurface)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val fg = if (state.overCancel) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.inverseOnSurface
            Icon(Icons.Filled.Close, null, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(tr("Cancel", "Cancel", "रद्द करें"), color = fg, style = MaterialTheme.typography.labelLarge)
        }
    }
}
