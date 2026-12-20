package com.ghostsensei.drive.ui

import android.graphics.Rect
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * v2.9.8 (Kanha: "keyboard khulte hi Ask Ghost AI bar chhup jaata hai"). Inside full-screen dialogs some phones never
 * deliver the keyboard insets to Compose, so imePadding() stays 0 and the input sits behind the keyboard. This reads
 * the keyboard height two ways — Compose's WindowInsets.ime and the window's visible frame (works on every phone) —
 * and returns the larger one, already including the navigation bar. Use it as the bottom padding instead of
 * navigationBarsPadding().imePadding().
 */
@Composable
fun rememberKeyboardSafeBottom(): Dp {
    val view = LocalView.current
    val density = LocalDensity.current
    var framePx by remember { mutableIntStateOf(0) }
    DisposableEffect(view) {
        val root: View = view.rootView
        val r = Rect()
        val l = ViewTreeObserver.OnGlobalLayoutListener {
            root.getWindowVisibleDisplayFrame(r)
            val hidden = (root.height - r.bottom).coerceAtLeast(0)
            // ignore small gaps (navigation bar); a keyboard is at least ~15 % of the screen
            framePx = if (hidden > root.height * 0.15f) hidden else 0
        }
        root.viewTreeObserver.addOnGlobalLayoutListener(l)
        onDispose { runCatching { root.viewTreeObserver.removeOnGlobalLayoutListener(l) } }
    }
    val imePx = WindowInsets.ime.getBottom(density)
    val navPx = WindowInsets.navigationBars.getBottom(density)
    val px = maxOf(imePx, framePx, navPx)
    return with(density) { px.toDp() }.coerceAtLeast(0.dp)
}

/**
 * v2.9.9 sweep: extra bottom padding ONLY when the phone did not deliver keyboard insets to Compose (seen inside
 * dialogs/sheets on some phones). When insets arrive, sheets/dialogs already move above the keyboard, so this is 0.
 */
@Composable
fun rememberImeFallbackBottom(): Dp {
    val view = LocalView.current
    val density = LocalDensity.current
    var framePx by remember { mutableIntStateOf(0) }
    DisposableEffect(view) {
        val root: View = view.rootView
        val r = Rect()
        val l = ViewTreeObserver.OnGlobalLayoutListener {
            root.getWindowVisibleDisplayFrame(r)
            val hidden = (root.height - r.bottom).coerceAtLeast(0)
            framePx = if (hidden > root.height * 0.15f) hidden else 0
        }
        root.viewTreeObserver.addOnGlobalLayoutListener(l)
        onDispose { runCatching { root.viewTreeObserver.removeOnGlobalLayoutListener(l) } }
    }
    val imePx = WindowInsets.ime.getBottom(density)
    return if (imePx > 0 || framePx == 0) 0.dp else with(density) { framePx.toDp() }
}

/**
 * Follow the platform's IME animation once this window has delivered an IME inset.
 * The visible-frame fallback is only for windows that never deliver those insets.
 * Mixing a stale frame height into the final closing-animation frame makes the chat jump back up.
 */
@Composable
fun rememberChatImeBottom(): Dp {
    val density = LocalDensity.current
    val imePx = WindowInsets.ime.getBottom(density)
    val navPx = WindowInsets.navigationBars.getBottom(density)
    val view = LocalView.current
    var framePx by remember(view) { mutableIntStateOf(0) }
    var receivedImeInset by remember(view) { mutableStateOf(false) }
    SideEffect { if (imePx > 0) receivedImeInset = true }
    DisposableEffect(view) {
        val root: View = view.rootView
        val r = Rect()
        fun read() {
            root.getWindowVisibleDisplayFrame(r)
            framePx = ChatImeMath.frameKeyboardPx(root.height, r.bottom)
        }
        val listener = ViewTreeObserver.OnGlobalLayoutListener { read() }
        root.viewTreeObserver.addOnGlobalLayoutListener(listener)
        read()
        // Do not replace the window's inset listener. Compose owns inset dispatch and animation.
        onDispose { runCatching { root.viewTreeObserver.removeOnGlobalLayoutListener(listener) } }
    }
    val px = ChatImeMath.bottomPx(
        imePx = imePx, navPx = navPx, frameKeyboardPx = framePx,
        receivedImeInset = receivedImeInset || imePx > 0,
    )
    return with(density) { px.toDp() }.coerceAtLeast(0.dp)
}
