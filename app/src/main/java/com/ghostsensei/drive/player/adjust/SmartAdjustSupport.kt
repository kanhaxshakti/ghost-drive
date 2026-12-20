package com.ghostsensei.drive.player.adjust

/**
 * v2.9.28: does this PHONE support Smart Adjust? Decided from the device, never from a past failure of the effect.
 * Kanha's 8 GB / 128 GB phone must pass. A phone that does not pass is offered no Smart Adjust button at all.
 */
object SmartAdjustSupport {
    /** Android 8.0: the lowest version this app installs on. */
    const val MIN_SDK = 26
    /** OpenGL ES 2.0 (0x20000). Phones that report nothing (0) are not rejected on that alone. */
    const val MIN_GLES = 0x20000

    fun deviceCanRun(sdkInt: Int, glEsVersion: Int, lowRamDevice: Boolean): Boolean =
        sdkInt >= MIN_SDK && !lowRamDevice && (glEsVersion == 0 || glEsVersion >= MIN_GLES)
}
