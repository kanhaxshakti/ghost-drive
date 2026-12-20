package com.ghostsensei.drive

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.player.adjust.GpuUniforms
import com.ghostsensei.drive.player.adjust.PausedAdjustPreview
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PausedPreviewLifecycleTest {
    @Test fun viewCreationAndDisposalDoNotRequireANativeEglDisplay() {
        var failures = 0
        val view = PausedAdjustPreview(ApplicationProvider.getApplicationContext(), AtomicReference(GpuUniforms.NEUTRAL), {}, { failures++ })
        assertEquals(0f, view.alpha)
        view.hideFrame()
        view.requestRender()
        view.dispose()
        view.dispose()
        assertEquals(0, failures)
    }
}
