package com.ghostsensei.drive.player.adjust

import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference

/** One original (not already graded) picture. RGBA rows have OpenGL's bottom-left origin. */
internal data class PausedFrame(val width: Int, val height: Int, val rgba: ByteBuffer, val timeUs: Long)

/** A one-shot capture, not a readback for every slider event. Generation rejects stale decode callbacks. */
internal class PausedFrameCapture {
    internal data class Request(val generation: Long, val publish: (PausedFrame) -> Unit)
    private val request = AtomicReference<Request?>(null)
    @Volatile private var generation = 0L
    @Synchronized fun request(publish: (PausedFrame) -> Unit) {
        request.set(Request(generation, publish))
    }
    @Synchronized fun invalidate() { generation++; request.set(null) }
    fun wanted(): Boolean = request.get() != null
    fun begin(): Request? = request.get()
    fun publish(r: Request, frame: PausedFrame) {
        synchronized(this) {
            if (r.generation == generation && request.compareAndSet(r, null)) r.publish(frame)
        }
    }
}
