package com.ghostsensei.drive

import com.ghostsensei.drive.td.AuthUi
import com.ghostsensei.drive.td.CodeChannel
import com.ghostsensei.drive.td.LoginAuth
import com.ghostsensei.drive.td.LoginStep
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.7 login: TDLib auth state → screen, incl. 2-Step Verification, registration, email, other device. */
class LoginAuthStateTest {
    private fun code(type: TdApi.AuthenticationCodeType?, next: TdApi.AuthenticationCodeType? = null, timeout: Int = 0) =
        TdApi.AuthorizationStateWaitCode(TdApi.AuthenticationCodeInfo("919800000000", type, next, timeout))

    @Test fun phoneState() {
        assertEquals(AuthUi.WaitPhone, LoginAuth.map(TdApi.AuthorizationStateWaitPhoneNumber()))
        assertEquals(LoginStep.PHONE, LoginAuth.step(AuthUi.WaitPhone))
    }

    @Test fun codeViaTelegramApp() {
        val a = LoginAuth.map(code(TdApi.AuthenticationCodeTypeTelegramMessage(5), TdApi.AuthenticationCodeTypeSms(5), 60)) as AuthUi.WaitCode
        assertTrue(a.viaApp)
        assertEquals(CodeChannel.TELEGRAM_APP, a.channel)
        assertEquals(CodeChannel.SMS, a.nextChannel)
        assertEquals(60, a.timeoutSec)
        assertEquals(5, a.length)
        assertEquals("919800000000", a.phone)
        assertEquals(LoginStep.CODE, LoginAuth.step(a))
    }

    @Test fun codeViaSmsNoNext() {
        val a = LoginAuth.map(code(TdApi.AuthenticationCodeTypeSms(6))) as AuthUi.WaitCode
        assertFalse(a.viaApp)
        assertEquals(CodeChannel.SMS, a.channel)
        assertNull(a.nextChannel)
        assertEquals(6, a.length)
        assertEquals(0, a.timeoutSec)
    }

    @Test fun fragmentKeepsUrl() {
        val a = LoginAuth.map(code(TdApi.AuthenticationCodeTypeFragment("https://fragment.com/", 5))) as AuthUi.WaitCode
        assertEquals(CodeChannel.FRAGMENT, a.channel)
        assertEquals("https://fragment.com/", a.fragmentUrl)
    }

    @Test fun nullCodeInfoDoesNotCrash() {
        val a = LoginAuth.map(TdApi.AuthorizationStateWaitCode(null)) as AuthUi.WaitCode
        assertEquals(CodeChannel.UNKNOWN, a.channel)
        assertEquals(5, a.length)
        assertEquals("", a.phone)
    }

    @Test fun passwordWithRecovery() {
        val a = LoginAuth.map(TdApi.AuthorizationStateWaitPassword("my dog", true, false, "s*****@example.com")) as AuthUi.WaitPassword
        assertEquals("my dog", a.hint)
        assertTrue(a.hasRecovery)
        assertEquals("s•••••@example.com", a.recoveryPattern)
        assertEquals(LoginStep.PASSWORD, LoginAuth.step(a))
    }

    @Test fun passwordWithoutRecoveryOrHint() {
        val a = LoginAuth.map(TdApi.AuthorizationStateWaitPassword(null, false, false, null)) as AuthUi.WaitPassword
        assertEquals("", a.hint)
        assertFalse(a.hasRecovery)
        assertEquals("", a.recoveryPattern)
    }

    @Test fun registrationEmailOtherDevice() {
        assertEquals(AuthUi.WaitRegistration, LoginAuth.map(TdApi.AuthorizationStateWaitRegistration()))
        assertEquals(LoginStep.REGISTRATION, LoginAuth.step(AuthUi.WaitRegistration))
        assertEquals(AuthUi.WaitEmail, LoginAuth.map(TdApi.AuthorizationStateWaitEmailAddress(false, false)))
        assertEquals(LoginStep.EMAIL, LoginAuth.step(AuthUi.WaitEmail))
        val ec = LoginAuth.map(TdApi.AuthorizationStateWaitEmailCode(false, false, TdApi.EmailAddressAuthenticationCodeInfo("sa***@example.com", 6), null)) as AuthUi.WaitEmailCode
        assertEquals("sa•••••@example.com", ec.pattern)
        assertEquals(6, ec.length)
        assertEquals(LoginStep.EMAIL_CODE, LoginAuth.step(ec))
        val od = LoginAuth.map(TdApi.AuthorizationStateWaitOtherDeviceConfirmation("tg://login?token=abc")) as AuthUi.WaitOtherDevice
        assertEquals("tg://login?token=abc", od.link)
        assertEquals(LoginStep.OTHER_DEVICE, LoginAuth.step(od))
    }

    @Test fun readyLoggingOutClosed() {
        assertEquals(AuthUi.Ready, LoginAuth.map(TdApi.AuthorizationStateReady()))
        assertEquals(AuthUi.LoggingOut, LoginAuth.map(TdApi.AuthorizationStateLoggingOut()))
        assertEquals(AuthUi.LoggingOut, LoginAuth.map(TdApi.AuthorizationStateClosing()))
        assertEquals(AuthUi.Closed, LoginAuth.map(TdApi.AuthorizationStateClosed()))
        assertNull(LoginAuth.map(TdApi.AuthorizationStateWaitTdlibParameters()))
        assertNull(LoginAuth.map(null))
        assertEquals(LoginStep.LOADING, LoginAuth.step(AuthUi.Ready))
        assertEquals(LoginStep.LOGGING_OUT, LoginAuth.step(AuthUi.LoggingOut))
    }

    @Test fun oldWaitCodeConstructorStillWorks() {
        val a = AuthUi.WaitCode("91", true, 5)
        assertEquals(CodeChannel.TELEGRAM_APP, a.channel)
        assertEquals(CodeChannel.SMS, AuthUi.WaitCode("91", false, 5).channel)
    }
}
