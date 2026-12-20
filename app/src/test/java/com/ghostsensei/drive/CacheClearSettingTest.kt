package com.ghostsensei.drive

import com.ghostsensei.drive.core.CacheClearSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.9.46 (Shakti: custom seconds/minutes cache-clear time, default 1 minute): the typed custom value is
 * validated here - junk, zero, negative and out-of-range entries can never reach the release timer.
 */
class CacheClearSettingTest {

    @Test fun defaultIsSixtySecondsAndAPreset() {
        assertEquals(60, CacheClearSetting.DEFAULT_SEC)
        assertTrue(CacheClearSetting.DEFAULT_SEC in CacheClearSetting.PRESETS_SEC)
    }

    @Test fun customSecondsAreAccepted() {
        assertEquals(90, CacheClearSetting.parseCustom("90", minutes = false))
        assertEquals(10, CacheClearSetting.parseCustom("10", minutes = false))
        assertEquals(86400, CacheClearSetting.parseCustom("86400", minutes = false))
    }

    @Test fun customMinutesAreAccepted() {
        assertEquals(600, CacheClearSetting.parseCustom("10", minutes = true))   // "10 minute" = 600 s
        assertEquals(120, CacheClearSetting.parseCustom("2", minutes = true))
    }

    @Test fun junkZeroAndNegativeAreRejected() {
        assertNull(CacheClearSetting.parseCustom("", minutes = false))
        assertNull(CacheClearSetting.parseCustom("abc", minutes = false))
        assertNull(CacheClearSetting.parseCustom("1.5", minutes = false))
        assertNull(CacheClearSetting.parseCustom("0", minutes = false))
        assertNull(CacheClearSetting.parseCustom("-30", minutes = true))
        assertNull(CacheClearSetting.parseCustom("  ", minutes = true))
    }

    @Test fun outOfRangeIsRejectedNotClamped() {
        assertNull(CacheClearSetting.parseCustom("9", minutes = false))        // under the 10 s floor
        assertNull(CacheClearSetting.parseCustom("86401", minutes = false))    // over 24 h
        assertNull(CacheClearSetting.parseCustom("1441", minutes = true))      // over 24 h in minutes
        assertNull(CacheClearSetting.parseCustom("99999", minutes = true))     // overflow-safe reject
    }

    @Test fun setterClampKeepsStoredValuesInsideRange() {
        assertEquals(10, CacheClearSetting.clamp(1))
        assertEquals(86400, CacheClearSetting.clamp(999_999))
        assertEquals(60, CacheClearSetting.clamp(60))
    }

    @Test fun labelsMatchThePresetStyle() {
        assertEquals("30 sec", CacheClearSetting.label(30))
        assertEquals("1 min", CacheClearSetting.label(60))
        assertEquals("10 min", CacheClearSetting.label(600))
        assertEquals("1 min 30 sec", CacheClearSetting.label(90))
    }
}
