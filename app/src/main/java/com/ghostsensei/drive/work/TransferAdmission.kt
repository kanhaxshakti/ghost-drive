package com.ghostsensei.drive.work

import android.app.ActivityManager
import android.content.Context

/** Shared upload/download admission. Rechecks resources before starting more work. */
object TransferAdmission {
    private val pool = TransferPermitPool()
    private fun snapshot(ctx: Context): TransferCapacity.Snapshot {
        val info = ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        val rt = Runtime.getRuntime()
        return TransferCapacity.Snapshot(info.totalMem, info.availMem, info.lowMemory,
            rt.maxMemory() - (rt.totalMemory() - rt.freeMemory()),
            minOf(ctx.cacheDir.usableSpace, android.os.Environment.getExternalStorageDirectory().usableSpace))
    }
    suspend fun <T> run(ctx: Context, bytes: Long, valid: () -> Boolean, exactReservation: Long? = null, block: suspend () -> T): T =
        pool.run(bytes, { snapshot(ctx) }, valid, exactReservation, block)
}
