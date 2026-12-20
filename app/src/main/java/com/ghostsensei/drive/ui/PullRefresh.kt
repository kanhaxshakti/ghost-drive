package com.ghostsensei.drive.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The pull indicator belongs to the person's refresh, not to background index updates. */
class PullRefresh {
    private val running = MutableStateFlow(false)
    val active: StateFlow<Boolean> = running.asStateFlow()

    suspend fun run(refresh: suspend () -> Unit) {
        if (!running.compareAndSet(false, true)) return
        try { refresh() } finally { running.value = false }
    }
}
