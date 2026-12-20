package com.ghostsensei.drive

import com.ghostsensei.drive.data.ApiCredentials
import com.ghostsensei.drive.td.CodeChannel
import com.ghostsensei.drive.td.LoginAuth
import com.ghostsensei.drive.td.TdClient
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.7 login text: masking, "code kahan gaya", resend, errors, effective API credentials. */
class LoginAuthTextTest {
    @Test fun maskIndianPhone() {
        assertEquals("+91 98•••••000", LoginAuth.maskPhone("919800000000"))
        assertEquals("+91 98•••••000", LoginAuth.maskPhone("+91 98000 00000"))
    }

    @Test fun maskOtherPhones() {
        assertEquals("+1 20•••••123", LoginAuth.maskPhone("+12025550123"))
        assertEquals("+98•••••000", LoginAuth.maskPhone("9800000000"))
        assertEquals("", LoginAuth.maskPhone(""))
        assertEquals("+•••", LoginAuth.maskPhone("123"))
        assertFalse(LoginAuth.maskPhone("919800000000").contains("98765"))
    }

    @Test fun maskEmail() {
        assertEquals("sa•••••@example.com", LoginAuth.maskEmail("sample.user@example.com"))
        assertEquals("sa•••••@example.com", LoginAuth.maskEmail("sa***@example.com"))
        assertEquals("s•••••@example.com", LoginAuth.maskEmail("s*****@example.com"))
        assertEquals("a•••••@x.in", LoginAuth.maskEmail("ab@x.in"))
        assertEquals("", LoginAuth.maskEmail(""))
        assertFalse(LoginAuth.maskEmail("sample.user@example.com").contains("sample.user"))
    }

    @Test fun codeTypeToChannel() {
        assertEquals(CodeChannel.TELEGRAM_APP, LoginAuth.channel(TdApi.AuthenticationCodeTypeTelegramMessage(5)))
        assertEquals(CodeChannel.SMS, LoginAuth.channel(TdApi.AuthenticationCodeTypeSms(5)))
        assertEquals(CodeChannel.SMS, LoginAuth.channel(TdApi.AuthenticationCodeTypeSmsWord("a")))
        assertEquals(CodeChannel.SMS, LoginAuth.channel(TdApi.AuthenticationCodeTypeSmsPhrase("a")))
        assertEquals(CodeChannel.CALL, LoginAuth.channel(TdApi.AuthenticationCodeTypeCall(5)))
        assertEquals(CodeChannel.FLASH_CALL, LoginAuth.channel(TdApi.AuthenticationCodeTypeFlashCall("x")))
        assertEquals(CodeChannel.MISSED_CALL, LoginAuth.channel(TdApi.AuthenticationCodeTypeMissedCall("91", 4)))
        assertEquals(CodeChannel.FIREBASE, LoginAuth.channel(TdApi.AuthenticationCodeTypeFirebaseAndroid()))
        assertEquals(CodeChannel.UNKNOWN, LoginAuth.channel(null))
    }

    @Test fun whereSentNamesTheChannel() {
        val m = LoginAuth.maskPhone("919800000000")
        assertTrue(LoginAuth.whereSent(CodeChannel.TELEGRAM_APP, m).contains("Telegram app"))
        assertTrue(LoginAuth.whereSent(CodeChannel.SMS, m).contains("SMS") && LoginAuth.whereSent(CodeChannel.SMS, m).contains(m))
        assertTrue(LoginAuth.whereSent(CodeChannel.CALL, m).contains("call"))
        assertTrue(LoginAuth.whereSent(CodeChannel.MISSED_CALL, m).contains("missed call"))
        assertTrue(LoginAuth.whereSent(CodeChannel.EMAIL, m).contains("email"))
        for (c in CodeChannel.values()) assertTrue(LoginAuth.whereSent(c, m).isNotBlank())
    }

    @Test fun nextAndResend() {
        assertTrue(LoginAuth.nextLine(CodeChannel.SMS)!!.contains("agli baar SMS"))
        assertNull(LoginAuth.nextLine(null))
        assertNull(LoginAuth.nextLine(CodeChannel.UNKNOWN))
        assertTrue(LoginAuth.resendLabel(null).contains("Dobara bhejo"))
        assertTrue(LoginAuth.resendLabel(CodeChannel.SMS).contains("SMS"))
        assertEquals("0:45", LoginAuth.timerText(45))
        assertEquals("2:05", LoginAuth.timerText(125))
        assertEquals("0:00", LoginAuth.timerText(-3))
    }

    @Test fun errorMessages() {
        assertTrue(LoginAuth.errorMessage(400, "PHONE_NUMBER_INVALID").contains("Phone number galat"))
        assertTrue(LoginAuth.errorMessage(400, "PHONE_CODE_INVALID").contains("Code galat"))
        assertTrue(LoginAuth.errorMessage(400, "PASSWORD_HASH_INVALID").startsWith("Galat password"))
        assertTrue(LoginAuth.errorMessage(400, "EMAIL_CODE_INVALID").contains("Email code galat"))
        assertTrue(LoginAuth.errorMessage(400, "PHONE_NUMBER_UNOCCUPIED").contains("Pehle Telegram app mein account banao"))
        assertTrue(LoginAuth.errorMessage(429, "Too Many Requests: retry after 35").contains("35 sec baad try karo"))
        assertTrue(LoginAuth.errorMessage(420, "FLOOD_WAIT_45").contains("45 sec baad try karo"))
        assertTrue(LoginAuth.errorMessage(420, "FLOOD_WAIT_600").contains("10 min baad try karo"))
        assertEquals(45, LoginAuth.floodSeconds("FLOOD_WAIT_45"))
        assertNull(LoginAuth.floodSeconds("PHONE_CODE_INVALID"))
        assertEquals("WEIRD (code 500)", LoginAuth.errorMessage(500, "WEIRD"))
        // TdClient keeps its public helper (UploadWorker uses it) and delegates here.
        assertEquals(LoginAuth.errorMessage(400, "PHONE_CODE_INVALID"), TdClient.friendlyMessage(400, "PHONE_CODE_INVALID"))
    }

    @Test fun effectiveCredentials() {
        val own = ApiCredentials(777, "ffffffffffffffffffffffffffffffff")
        val hash = "0123456789abcdef0123456789abcdef"
        assertEquals(own, LoginAuth.effective(own, 12345, hash))
        assertEquals(ApiCredentials(12345, hash), LoginAuth.effective(null, 12345, hash))
        assertNull(LoginAuth.effective(null, 0, ""))
        assertNull(LoginAuth.effective(null, 12345, "short"))
        assertEquals(ApiCredentials(12345, hash), LoginAuth.effective(ApiCredentials(0, ""), 12345, hash))
    }

    @Test fun apiFieldsOnlyWithoutBuiltIn() {
        val c = ApiCredentials(12345, "0123456789abcdef0123456789abcdef")
        assertFalse(LoginAuth.showApiFields(c, hasBuiltIn = true, editRequested = false))
        assertFalse(LoginAuth.showApiFields(c, hasBuiltIn = true, editRequested = true))
        assertTrue(LoginAuth.showApiFields(null, hasBuiltIn = false, editRequested = false))
        assertTrue(LoginAuth.showApiFields(c, hasBuiltIn = false, editRequested = true))
        assertFalse(LoginAuth.showApiFields(c, hasBuiltIn = false, editRequested = false))
    }

    @Test fun buildConfigCarriesTheFakeTestKeys() {
        // The test copy has a fake keystore/telegram_api.properties (12345 / 0123…cdef); without it both are empty.
        val id = BuildConfig.GD_API_ID
        val h = BuildConfig.GD_API_HASH
        assertTrue((id == 0 && h.isEmpty()) || (id > 0 && h.length >= 16))
    }
}
