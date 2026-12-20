package com.ghostsensei.drive.v2924

import com.ghostsensei.drive.core.MetaCodec
import com.ghostsensei.drive.core.MetaIndex
import com.ghostsensei.drive.td.LoginAuth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.24: Bin state in the Saved Messages index, and the own-API backup trigger. */
class V2924Test {
    @Test
    fun binFieldsSurviveAnIndexRoundTrip() {
        val m = MetaIndex(updatedAt = 5, bin = mapOf("f:12" to 1000L), removed = mapOf("m:9" to 7L), binAutoEmpty = false)
        val back = MetaCodec.decode(MetaCodec.encode(m))
        assertEquals(mapOf("f:12" to 1000L), back.bin)
        assertEquals(mapOf("m:9" to 7L), back.removed)
        assertEquals(false, back.binAutoEmpty)
    }

    @Test
    fun anOlderIndexWithoutBinStillReads() {
        val old = """{"format":"ghostdrive-meta","version":3,"updatedAt":5}""".toByteArray()
        val back = MetaCodec.decode(old)
        assertTrue(back.bin.isEmpty())
        assertTrue(back.removed.isEmpty())
        assertNull(back.binAutoEmpty)
    }

    @Test
    fun onlyTheDefaultApiRefusalOpensTheOwnApiBackup() {
        assertTrue(LoginAuth.apiBroken(LoginAuth.errorMessage(400, "API_ID_INVALID")))
        assertTrue(LoginAuth.apiBroken(LoginAuth.errorMessage(400, "API_ID_PUBLISHED_FLOOD")))
        assertFalse(LoginAuth.apiBroken(LoginAuth.errorMessage(400, "PHONE_CODE_INVALID")))
        assertFalse(LoginAuth.apiBroken(null))
    }
}
