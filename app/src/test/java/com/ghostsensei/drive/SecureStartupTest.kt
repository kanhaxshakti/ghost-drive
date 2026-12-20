package com.ghostsensei.drive

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.Prefs
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v2.9.45 startup hardening: a failing secure store must surface as a RECOVERABLE error state
 * (secureLoadFailed) - never as a silent "no credentials" success, and a later retry can recover.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SecureStartupTest {

    @After fun resetHook() { Prefs.secureFactoryForTest = null }

    @Test fun storeFailureSetsErrorStateNotSuccess() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Prefs.secureFactoryForTest = { throw IllegalStateException("keystore gone") }
        val prefs = Prefs(context)
        prefs.loadSecureStateBlocking()
        assertFalse("failure must never be reported as loaded", prefs.secureLoaded.value)
        assertTrue(prefs.secureLoadFailed.value)
        assertNull("credentials stay unread, not reset", prefs.api.value)
    }

    @Test fun retryRecoversAfterFailure() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Prefs.secureFactoryForTest = { throw IllegalStateException("keystore gone") }
        val prefs = Prefs(context)
        prefs.loadSecureStateBlocking()
        assertTrue(prefs.secureLoadFailed.value)
        Prefs.secureFactoryForTest = null   // "keystore back"
        prefs.retrySecureLoad()
        assertTrue(prefs.secureLoaded.value)
        assertFalse(prefs.secureLoadFailed.value)
    }

    @Test fun successfulLoadIsIdempotent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = Prefs(context)
        prefs.loadSecureStateBlocking()
        assertTrue(prefs.secureLoaded.value)
        assertFalse(prefs.secureLoadFailed.value)
        prefs.loadSecureStateBlocking()   // no-op, no state churn
        assertTrue(prefs.secureLoaded.value)
    }
}
