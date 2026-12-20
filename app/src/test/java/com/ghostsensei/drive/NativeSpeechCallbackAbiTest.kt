package com.ghostsensei.drive

import com.ghostsensei.drive.ai.voice.NativeSpeechCallback
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/** Pins the descriptor sherpa-onnx actually resolves through JNI, not just erased Function1. */
class NativeSpeechCallbackAbiTest {
    @Test fun concreteClassExposesPublicTypedInvokeReturningBoxedInteger() {
        val method = NativeSpeechCallback::class.java.getDeclaredMethod("invoke", FloatArray::class.java)
        assertTrue(Modifier.isPublic(method.modifiers))
        assertFalse(Modifier.isStatic(method.modifiers))
        assertEquals(java.lang.Integer::class.java, method.returnType)
        val active = AtomicBoolean(true)
        val callback = NativeSpeechCallback { active.get() }
        assertEquals(1, method.invoke(callback, floatArrayOf(0f)))
        active.set(false)
        assertEquals(0, method.invoke(callback, floatArrayOf(0f)))
    }

    @Test fun functionInterfaceStillWorksAndRechecksCancellationEachCall() {
        var active = true
        val callback: (FloatArray) -> Int = NativeSpeechCallback { active }
        assertEquals(1, callback(floatArrayOf(0.1f)))
        active = false
        assertEquals(0, callback(floatArrayOf(0.1f)))
    }
}
