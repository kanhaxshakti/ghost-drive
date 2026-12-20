package com.ghostsensei.drive

import com.ghostsensei.drive.work.UploadLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadLimitsTest {
    private val gb = 1024L * 1024 * 1024
    @Test fun freeAndPremiumLimits() {
        assertEquals(2000L * 1024 * 1024, UploadLimits.maxBytes(false))
        assertEquals(4000L * 1024 * 1024, UploadLimits.maxBytes(true))
        assertNull(UploadLimits.tooBig(1 * gb, false))
        assertNull(UploadLimits.tooBig(UploadLimits.FREE_MAX, false))
        assertNotNull(UploadLimits.tooBig(UploadLimits.FREE_MAX + 1, false))
        assertNull(UploadLimits.tooBig(3 * gb, true))
        assertNotNull(UploadLimits.tooBig(5 * gb, true))
        assertNull(UploadLimits.tooBig(-1, false))   // unknown size → let Telegram decide
    }
    @Test fun messagesNameTheCap() {
        assertTrue(UploadLimits.tooBig(3 * gb, false, 1)!!.contains("max 2 GB"))
        assertTrue(UploadLimits.tooBig(3 * gb, false, 0)!!.contains("4 GB on Telegram's Premium accounts"))
        assertTrue(UploadLimits.tooBig(5 * gb, true, 2)!!.contains("4 GB"))
    }
}
