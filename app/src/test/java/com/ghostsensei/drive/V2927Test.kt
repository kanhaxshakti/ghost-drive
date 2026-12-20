package com.ghostsensei.drive

import com.ghostsensei.drive.player.adjust.SmartAdjustEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * v2.9.27 (Kanha's screenshot: "Smart Adjust isn't supported on this phone" stuck on every build).
 * The GPU-failure flag is now tied to the installed versionCode, so a new build tries the GPU path again.
 */
class V2927Test {
    @Test fun newBuildGetsNewFailureMark() {
        // a flag written by 2.9.26 (versionCode 41) must not match the 2.9.27 build (versionCode 42)
        assertNotEquals(SmartAdjustEngine.failedMarkFor(41, 3), SmartAdjustEngine.failedMarkFor(42, 3))
    }

    @Test fun sameBuildKeepsItsOwnMark() {
        assertEquals(SmartAdjustEngine.failedMarkFor(42, 3), SmartAdjustEngine.failedMarkFor(42, 3))
    }

    @Test fun shaderChangeAlsoResetsMark() {
        assertNotEquals(SmartAdjustEngine.failedMarkFor(42, 3), SmartAdjustEngine.failedMarkFor(42, 4))
    }
}
