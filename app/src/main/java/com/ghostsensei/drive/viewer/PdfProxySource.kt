package com.ghostsensei.drive.viewer

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.system.ErrnoException
import android.system.OsConstants
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Seekable descriptor for PdfRenderer backed by verified remote byte ranges.
 * Create the renderer on a worker thread, never on this callback thread or the UI thread.
 * The renderer owns the descriptor after construction. Closing this source also interrupts waiting reads.
 */
class PdfProxySource private constructor(
    val descriptor: ParcelFileDescriptor,
    private val reader: PdfRangeReader,
    private val thread: HandlerThread,
    private val integrity: PdfReadIntegrity,
) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    fun interruptPending() { reader.interruptPending() }
    fun readIsHealthy() = integrity.isHealthy()
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        reader.close()
        try { descriptor.close() } finally { thread.quitSafely() }
    }

    companion object {
        fun open(context: Context, reader: PdfRangeReader): PdfProxySource {
            val thread = HandlerThread("ghost-pdf-ranges").apply { start() }
            try {
                val storage = context.getSystemService(StorageManager::class.java)
                    ?: throw IOException("Storage service unavailable")
                val integrity = PdfReadIntegrity()
                val fd = storage.openProxyFileDescriptor(
                    ParcelFileDescriptor.MODE_READ_ONLY,
                    object : ProxyFileDescriptorCallback() {
                        override fun onGetSize() = reader.size
                        override fun onRead(offset: Long, size: Int, data: ByteArray): Int = try {
                            reader.read(offset, size, data)
                        } catch (e: InterruptedIOException) {
                            // v2.9.43: a viewport/render restart aborts in-flight reads ON PURPOSE (the visible page
                            // set changed). That is not an IO failure: fail this read fast so the renderer lets go,
                            // but do NOT poison the source - one aborted read used to fail every later read of the
                            // session and ended it with "Live PDF could not open".
                            throw ErrnoException("PDF range read interrupted", OsConstants.EIO, e)
                        } catch (e: IOException) {
                            integrity.failedRead()
                            throw ErrnoException("PDF range read", OsConstants.EIO, e)
                        } catch (e: IllegalArgumentException) {
                            integrity.failedRead()
                            throw ErrnoException("PDF range read", OsConstants.EINVAL, e)
                        }
                        override fun onRelease() { reader.close(); thread.quitSafely() }
                    },
                    Handler(thread.looper),
                )
                return PdfProxySource(fd, reader, thread, integrity)
            } catch (e: Exception) {
                reader.close()
                thread.quitSafely()
                throw e
            }
        }
    }
}
