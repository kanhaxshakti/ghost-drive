package com.ghostsensei.drive.work

/** All calls are serialized by the caller. Reservations live only for admitted work. */
class TransferAdmissionState {
    private val waiting = ArrayDeque<Any>()
    private val active = mutableMapOf<Any, Long>()
    val activeCount: Int get() = active.size
    fun enqueue(token: Any) { if (!waiting.contains(token) && !active.containsKey(token)) waiting.addLast(token) }
    fun remove(token: Any) { waiting.remove(token); active.remove(token) }
    fun admit(token: Any, request: Long, snapshot: TransferCapacity.Snapshot): Boolean {
        val reserved = active.values.fold(0L) { a, b -> if (a > Long.MAX_VALUE-b) Long.MAX_VALUE else a+b }
        if (waiting.firstOrNull() !== token || active.size >= TransferCapacity.slots(snapshot) ||
            !TransferCapacity.fits(snapshot, reserved, request)) return false
        waiting.removeFirst(); active[token] = request
        return true
    }
}
