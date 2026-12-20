package com.ghostsensei.drive

import android.content.Context
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.ui.v3.DeviceMotion
import com.ghostsensei.drive.ui.v3.MotionV3
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** v2.9.19: a live theme keeps moving (calm level) on battery saver instead of freezing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveThemeV2919Test {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test fun batterySaverSlowsButDoesNotStop() {
        shadowOf(ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).setIsPowerSaveMode(true)
        assertEquals(MotionV3.CALM, DeviceMotion.effective(ctx, MotionV3.FULL, appAnimOff = false))
        assertEquals(MotionV3.CALM, DeviceMotion.effective(ctx, MotionV3.CALM, appAnimOff = false))
        // the user's own "Still" / Animation Off still stop it
        assertEquals(MotionV3.OFF, DeviceMotion.effective(ctx, MotionV3.OFF, appAnimOff = false))
        assertEquals(MotionV3.OFF, DeviceMotion.effective(ctx, MotionV3.FULL, appAnimOff = true))
    }

    @Test fun normalBatteryKeepsTheChoice() {
        shadowOf(ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).setIsPowerSaveMode(false)
        assertEquals(MotionV3.FULL, DeviceMotion.effective(ctx, MotionV3.FULL, appAnimOff = false))
    }
}
