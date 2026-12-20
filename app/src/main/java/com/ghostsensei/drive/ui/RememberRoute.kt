package com.ghostsensei.drive.ui

import android.os.Bundle
import android.os.Parcelable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import java.util.concurrent.ConcurrentHashMap

/** Retains each destination's own scroll/filter state while another destination is on screen. */
@Composable
internal fun RememberRoute(holder: SaveableStateHolder, route: String, content: @Composable () -> Unit) {
    holder.SaveableStateProvider(route, content)
}

/**
 * Global scroll-position & layout manager state keeper (`onSaveInstanceState` / `onRestoreInstanceState`)
 * so pressing Back from any screen (Main lists, Folders, Video Player return, Folder Picker, Folder Upload,
 * and Settings sub-screens) returns to the exact scroll position (`firstVisibleItemIndex`, `firstVisibleItemScrollOffset`,
 * or `Parcelable` layout state) instead of jumping to the top.
 *
 * Also exposes navigation state preservation flags (`saveState = true`, `restoreState = true`, `launchSingleTop = true`).
 */
object ScrollPositionStore {
    const val NAV_SAVE_STATE: Boolean = true
    const val NAV_RESTORE_STATE: Boolean = true
    const val NAV_SINGLE_TOP: Boolean = true

    private fun scoped(key: String) = "${com.ghostsensei.drive.Graph.prefs.offlineGeneration()}:$key"

    private val listPositions = ConcurrentHashMap<String, Pair<Int, Int>>()
    private val pixelOffsets = ConcurrentHashMap<String, Int>()
    private val layoutManagerStates = ConcurrentHashMap<String, Parcelable>()

    fun saveListPosition(routeKey: String, index: Int, offset: Int) {
        listPositions[scoped(routeKey)] = index.coerceAtLeast(0) to offset.coerceAtLeast(0)
    }

    fun getListPosition(routeKey: String): Pair<Int, Int> =
        listPositions[scoped(routeKey)] ?: (0 to 0)

    fun savePixelOffset(routeKey: String, offsetPx: Int) {
        pixelOffsets[scoped(routeKey)] = offsetPx.coerceAtLeast(0)
    }

    fun getPixelOffset(routeKey: String): Int =
        pixelOffsets[scoped(routeKey)] ?: 0

    /** Saves a layout manager `Parcelable` state (`onSaveInstanceState`) keyed by [routeKey]. */
    fun onSaveInstanceState(routeKey: String, state: Parcelable?) {
        if (state != null) layoutManagerStates[scoped(routeKey)] = state
    }

    /** Restores a layout manager `Parcelable` state (`onRestoreInstanceState`) keyed by [routeKey]. */
    fun onRestoreInstanceState(routeKey: String): Parcelable? =
        layoutManagerStates[scoped(routeKey)]

    /** Exports all saved scroll positions into a [Bundle] for `onSaveInstanceState` / `SavedStateHandle`. */
    fun saveToBundle(): Bundle = Bundle().apply {
        for ((k, v) in listPositions) {
            putIntArray("lp:$k", intArrayOf(v.first, v.second))
        }
        for ((k, v) in pixelOffsets) {
            putInt("px:$k", v)
        }
        for ((k, v) in layoutManagerStates) {
            putParcelable("rv:$k", v)
        }
    }

    /** Restores saved scroll positions from a [Bundle] (`onRestoreInstanceState`). */
    @Suppress("DEPRECATION")
    fun restoreFromBundle(bundle: Bundle?) {
        if (bundle == null) return
        for (key in bundle.keySet()) {
            when {
                key.startsWith("lp:") -> {
                    val arr = bundle.getIntArray(key)
                    if (arr != null && arr.size == 2) {
                        listPositions[key.removePrefix("lp:")] = arr[0] to arr[1]
                    }
                }
                key.startsWith("px:") -> {
                    pixelOffsets[key.removePrefix("px:")] = bundle.getInt(key, 0)
                }
                key.startsWith("rv:") -> {
                    bundle.getParcelable<Parcelable>(key)?.let {
                        layoutManagerStates[key.removePrefix("rv:")] = it
                    }
                }
            }
        }
    }
}

/**
 * Remembers a [LazyGridState] for [routeKey] whose exact `(firstVisibleItemIndex, firstVisibleItemScrollOffset)`
 * is preserved across both `rememberSaveable` and [ScrollPositionStore] when navigating to/from viewers, folders, or settings.
 */
@Composable
fun rememberRestorableLazyGridState(routeKey: String): LazyGridState {
    val saved = ScrollPositionStore.getListPosition(routeKey)
    val state = rememberSaveable(routeKey, saver = LazyGridState.Saver) {
        LazyGridState(
            firstVisibleItemIndex = saved.first,
            firstVisibleItemScrollOffset = saved.second,
        )
    }
    DisposableEffect(routeKey, state) {
        onDispose {
            ScrollPositionStore.saveListPosition(
                routeKey,
                state.firstVisibleItemIndex,
                state.firstVisibleItemScrollOffset,
            )
        }
    }
    return state
}

/**
 * Remembers a [LazyListState] for [routeKey] whose exact `(firstVisibleItemIndex, firstVisibleItemScrollOffset)`
 * is preserved across both `rememberSaveable` and [ScrollPositionStore].
 */
@Composable
fun rememberRestorableLazyListState(routeKey: String): LazyListState {
    val saved = ScrollPositionStore.getListPosition(routeKey)
    val state = rememberSaveable(routeKey, saver = LazyListState.Saver) {
        LazyListState(
            firstVisibleItemIndex = saved.first,
            firstVisibleItemScrollOffset = saved.second,
        )
    }
    DisposableEffect(routeKey, state) {
        onDispose {
            ScrollPositionStore.saveListPosition(
                routeKey,
                state.firstVisibleItemIndex,
                state.firstVisibleItemScrollOffset,
            )
        }
    }
    return state
}

/**
 * Remembers a [ScrollState] for [routeKey] whose exact pixel scroll offset is preserved across both
 * `rememberSaveable` and [ScrollPositionStore].
 */
@Composable
fun rememberRestorableScrollState(routeKey: String): ScrollState {
    val saved = ScrollPositionStore.getPixelOffset(routeKey)
    val state = rememberSaveable(routeKey, saver = ScrollState.Saver) {
        ScrollState(initial = saved)
    }
    DisposableEffect(routeKey, state) {
        onDispose {
            ScrollPositionStore.savePixelOffset(routeKey, state.value)
        }
    }
    return state
}
