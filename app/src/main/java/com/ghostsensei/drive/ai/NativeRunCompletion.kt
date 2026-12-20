package com.ghostsensei.drive.ai
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred

/** Local display cancellation never means that the native engine finished. */
internal class NativeRunCompletion {
 private val acknowledged=CompletableDeferred<Unit>()
 private val started=AtomicBoolean(false)
 val displayCancelled=AtomicBoolean(false)
 val busy:Boolean get()=started.get() && !acknowledged.isCompleted
 fun start(){check(started.compareAndSet(false,true))}
 fun cancelDisplay(){displayCancelled.set(true)}
 fun nativeFinished(){acknowledged.complete(Unit)}
 suspend fun await(){acknowledged.await()}
}
