package com.ghostsensei.drive.work

/** Resource admission, not a bandwidth or Telegram throttle override. */
object TransferCapacity {
    const val MIB = 1024L * 1024
    data class Snapshot(
        val totalRam: Long, val availableRam: Long, val lowMemory: Boolean,
        val heapHeadroom: Long, val diskFree: Long,
    )
    fun slots(s: Snapshot): Int {
        if (s.lowMemory) return 1
        val device = (s.totalRam / (2 * 1024 * MIB)).toInt().coerceIn(1, 8)
        val available = ((s.availableRam - 192 * MIB).coerceAtLeast(0) / (96 * MIB)).toInt().coerceIn(1, 8)
        val heap = (s.heapHeadroom / (24 * MIB)).toInt().coerceIn(1, 8)
        return minOf(device, available, heap)
    }
    fun reservation(bytes: Long): Long {
        val known = if (bytes > 0) bytes else 256 * MIB
        return if (known > (Long.MAX_VALUE - 64 * MIB) / 2) Long.MAX_VALUE else known * 2 + 64 * MIB
    }
    /** Split downloads keep one part plus the destination, not two whole joined files. */
    fun downloadReservation(bytes: Long, largestPart: Long?, alreadyLocal: Boolean = false, joinsBeforeCopy: Boolean = false): Long {
        val destination = if (bytes > 0) bytes else 256 * MIB
        val temporary = when {
            alreadyLocal -> 0L
            joinsBeforeCopy && largestPart != null && largestPart > 0 -> if (destination > Long.MAX_VALUE - largestPart) Long.MAX_VALUE else destination + largestPart
            largestPart != null && largestPart > 0 -> largestPart
            else -> destination
        }
        return if (destination > Long.MAX_VALUE - 64 * MIB || temporary > Long.MAX_VALUE - 64 * MIB - destination) Long.MAX_VALUE
            else destination + temporary + 64 * MIB
    }
    fun fits(s: Snapshot, reserved: Long, request: Long): Boolean =
        request > 0 && reserved >= 0 && s.diskFree > 128 * MIB &&
            request <= s.diskFree - 128 * MIB && reserved <= s.diskFree - 128 * MIB - request
}
