package com.ghostsensei.drive.ui

import kotlinx.coroutines.sync.Mutex

/** Keeps a sheet mounted through hide and admits one action at a time. Cancellation never runs action. */
internal class SheetActionGate {
    private val mutex = Mutex()
    private var committed = false

    suspend fun run(hide: suspend () -> Unit, action: () -> Unit): Boolean {
        if (!mutex.tryLock()) return false
        return try {
            if (committed) return false
            hide()
            committed = true
            action()
            true
        } finally {
            mutex.unlock()
        }
    }
}
