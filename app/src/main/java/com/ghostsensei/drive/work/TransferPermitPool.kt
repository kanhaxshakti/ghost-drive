package com.ghostsensei.drive.work

import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

class TransferPermitPool {
    private val lock = Any()
    private val state = TransferAdmissionState()
    suspend fun <T> run(bytes: Long, snapshot: () -> TransferCapacity.Snapshot, valid: () -> Boolean, exactReservation: Long? = null, block: suspend () -> T): T {
        val token = Any()
        val reservation = exactReservation ?: TransferCapacity.reservation(bytes)
        synchronized(lock) { state.enqueue(token) }
        try {
            while (true) {
                coroutineContext.ensureActive()
                if (!valid()) throw java.io.IOException("Account changed. Select the files again from the intended account.")
                val s = snapshot()
                val admitted = synchronized(lock) {
                    state.admit(token, reservation, s)
                }
                if (admitted) break
                if (!TransferCapacity.fits(s, 0, reservation) && synchronized(lock) { state.activeCount == 0 })
                    throw java.io.IOException("Not enough temporary storage. Free space and try again.")
                delay(1000)
            }
            if (!valid()) throw java.io.IOException("Account changed. Select the files again from the intended account.")
            return block()
        } finally {
            synchronized(lock) { state.remove(token) }
        }
    }
}
