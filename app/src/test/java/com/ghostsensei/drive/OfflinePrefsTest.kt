package com.ghostsensei.drive

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.OfflineCopies
import com.ghostsensei.drive.data.Prefs
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class OfflinePrefsTest {
    @Test fun pendingIsNotReadyAndColdPrefsReadDiskWithoutTelegram() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = Prefs(context)
        prefs.clearSession()
        prefs.markPermanentDownload(41, 7)
        assertFalse(prefs.isOffline(41))
        assertNull(prefs.localOfflineFile(41))
        val source = File(context.cacheDir, "offline-test-source").apply { writeText("ready") }
        val copies = OfflineCopies(File(context.filesDir, prefs.offlineSessionDirName()))
        copies.persist(41, source, 5)
        prefs.markOfflineReady(41, 5)
        source.delete()
        val cold = Prefs(context)
        assertTrue(cold.isOffline(41))
        assertEquals("ready", cold.localOfflineFile(41)!!.readText())
        copies.file(41).writeText("bad")
        cold.refreshOfflineReady()
        assertFalse(cold.isOffline(41))
        assertFalse(Prefs(context).isOffline(41))
    }

    @Test fun logoutPreventsStaleCompletionAndAnotherAccountsSameMessageId() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = Prefs(context)
        prefs.clearSession()
        val oldGeneration = prefs.offlineGeneration()
        val source = File(context.cacheDir, "offline-old-source").apply { writeText("old") }
        val oldCopies = OfflineCopies(File(context.filesDir, prefs.offlineSessionDirName(oldGeneration)))
        oldCopies.persist(42, source, 3)
        prefs.markPermanentDownload(42, 8)
        prefs.markOfflineReady(42, 3, oldGeneration)
        prefs.clearSession()
        prefs.markPermanentDownload(42, 9)
        assertNull(prefs.localOfflineFile(42))
        try { prefs.markOfflineReady(42, 3, oldGeneration); fail("stale completion accepted") }
        catch (_: IllegalStateException) { }
        assertFalse(prefs.isOffline(42))
        assertEquals("old", oldCopies.file(42).readText())
    }
}
