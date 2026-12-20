package com.ghostsensei.drive.ai.voice

import androidx.annotation.Keep

/**
 * sherpa-onnx JNI looks up invoke(float[]) returning java.lang.Integer on the concrete
 * callback class, not only Function1.invoke(Object). An invokedynamic/synthetic lambda
 * may expose only the erased method. Keep a named, explicitly typed implementation and
 * preserve its typed method through release shrinking.
 *
 * The Boolean supplier is evaluated on every callback so cancellation still stops native
 * generation; this callback retains no generated audio and exports nothing.
 */
@Keep
internal class NativeSpeechCallback(private val shouldContinue: () -> Boolean) : (FloatArray) -> Int {
    @Keep
    override fun invoke(samples: FloatArray): Int = if (shouldContinue()) 1 else 0
}
