package com.ghostsensei.drive

import com.ghostsensei.drive.td.AuthAction
import com.ghostsensei.drive.td.AuthController
import com.ghostsensei.drive.td.AuthUi
import com.ghostsensei.drive.td.LoginAuth
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.9.8 login fix walkthrough with a fake TDLib that follows TDLib's own rule: while one auth query is unanswered,
 * any other auth query is answered 400 "Another authorization query has started".
 */
class AuthControllerTest {
    private class FakeTd {
        var state: TdApi.AuthorizationState = TdApi.AuthorizationStateWaitPhoneNumber()
        val sent = ArrayList<TdApi.Function<*>>()
        /** queries not answered yet (slow network) */
        val waiting = ArrayDeque<Pair<TdApi.Function<*>, (TdApi.Object) -> Unit>>()
        var phoneSends = 0
        lateinit var ctl: AuthController

        fun send(fn: TdApi.Function<*>, cb: (TdApi.Object) -> Unit) {
            sent += fn
            if (fn is TdApi.GetAuthorizationState) { cb(state); return }
            if (waiting.isNotEmpty()) { cb(TdApi.Error(400, "Another authorization query has started")); return }
            waiting.addLast(fn to cb)
        }

        fun codeState(timeout: Int = 60) = TdApi.AuthorizationStateWaitCode(
            TdApi.AuthenticationCodeInfo("919800000000", TdApi.AuthenticationCodeTypeTelegramMessage(5), TdApi.AuthenticationCodeTypeSms(5), timeout))

        /** Telegram answers the oldest query. */
        fun answer() {
            val (fn, cb) = waiting.removeFirst()
            when (fn) {
                is TdApi.SetAuthenticationPhoneNumber -> { phoneSends++; state = codeState(); cb(TdApi.Ok()); ctl.onState(LoginAuth.map(state)!!) }
                is TdApi.ResendAuthenticationCode -> { state = codeState(); cb(TdApi.Ok()); ctl.onState(LoginAuth.map(state)!!) }
                is TdApi.CheckAuthenticationCode -> if (fn.code == "12345") { state = TdApi.AuthorizationStateReady(); cb(TdApi.Ok()); ctl.onState(AuthUi.Ready) }
                    else cb(TdApi.Error(400, "PHONE_CODE_INVALID"))
                is TdApi.LogOut -> { state = TdApi.AuthorizationStateLoggingOut(); cb(TdApi.Ok()); ctl.onState(AuthUi.LoggingOut) }
                else -> cb(TdApi.Ok())
            }
        }
    }

    private fun setup(): Pair<FakeTd, AuthController> {
        val td = FakeTd()
        val c = AuthController({ fn, cb -> td.send(fn, cb) })
        td.ctl = c
        c.onState(AuthUi.WaitPhone)
        return td to c
    }

    @Test fun doubleTapSendCodeSendsThePhoneOnce() {
        val (td, c) = setup()
        assertTrue(c.submitPhone("+91 98000 00000"))
        assertEquals(AuthAction.PHONE, c.pending.value)
        assertFalse(c.submitPhone("+91 98000 00000"))          // the second tap of v2.9.7's bug
        assertEquals(1, c.droppedDuplicates)
        td.answer()
        assertEquals(1, td.phoneSends)
        assertNull(c.pending.value)
        assertTrue(c.auth.value is AuthUi.WaitCode)
        assertNull(c.error.value)                                // no red 400 under the OTP card
    }

    @Test fun phoneIsNeverResentOnTheCodeStep() {
        val (td, c) = setup()
        c.submitPhone("+919800000000"); td.answer()
        assertFalse(c.submitPhone("+919800000000"))              // recomposition / resume can't re-send it
        assertEquals(1, td.sent.count { it is TdApi.SetAuthenticationPhoneNumber })
    }

    @Test fun anotherQueryErrorIsQuietAndRefreshesTheState() {
        val (td, c) = setup()
        // something outside the controller has a query in flight (e.g. a stale one from before a restart)
        td.waiting.addLast(TdApi.SetAuthenticationPhoneNumber("+919800000000", null) to { _ -> })
        td.state = td.codeState()
        assertTrue(c.submitPhone("+919800000000"))
        assertNull(c.error.value)                                // the 400 is not shown
        assertTrue(td.sent.any { it is TdApi.GetAuthorizationState })
        assertTrue(c.auth.value is AuthUi.WaitCode)              // carried on to the real step
        assertNull(c.pending.value)
    }

    @Test fun resendOnlyAfterTheTimerAndWhenIdle() {
        val (td, c) = setup()
        c.submitPhone("+919800000000"); td.answer()
        assertFalse(c.resend(secondsLeft = 30))                  // timer still running
        assertTrue(c.resend(secondsLeft = 0))
        assertFalse(c.resend(secondsLeft = 0))                   // already in flight
        val e1 = (c.auth.value as AuthUi.WaitCode).epoch
        td.answer()
        val e2 = (c.auth.value as AuthUi.WaitCode).epoch
        assertTrue(e2 > e1)                                       // new code → timer restarts
    }

    @Test fun codeLengthFromTelegram() {
        val (td, c) = setup()
        c.submitPhone("+919800000000"); td.answer()
        val a = c.auth.value as AuthUi.WaitCode
        assertEquals(5, a.length)
        assertFalse(c.submitCode("1234"))                        // too short: not sent
        assertTrue(c.submitCode("12345"))
        td.answer()
        assertEquals(AuthUi.Ready, c.auth.value)
    }

    @Test fun wrongCodeShowsErrorThenClearsOnNewCode() {
        val (td, c) = setup()
        c.submitPhone("+919800000000"); td.answer()
        c.submitCode("99999"); td.answer()
        assertTrue(c.error.value != null)
        c.resend(0); td.answer()
        assertNull(c.error.value)
    }

    @Test fun changeNumberSendsNothingUntilTheNewNumberIsTyped() {
        val (td, c) = setup()
        c.submitPhone("+919800000000"); td.answer()
        val before = td.sent.size
        assertTrue(c.startChangeNumber())
        assertEquals(before, td.sent.size)
        assertTrue(c.changingNumber.value)
        assertTrue(c.submitPhone("+919811111111"))
        td.answer()
        assertFalse(c.changingNumber.value)
        assertEquals(2, td.phoneSends)
    }

    @Test fun staleQueryFreesTheButtons() {
        var now = 0L
        val td = FakeTd()
        val c = AuthController({ fn, cb -> td.send(fn, cb) }, clock = { now })
        td.ctl = c; c.onState(AuthUi.WaitPhone)
        assertTrue(c.submitPhone("+919800000000"))
        now += AuthController.STALE_MS + 1
        // TDLib never answered; after the watchdog the person can try again (TDLib then says "another query" → refresh)
        assertTrue(c.submitPhone("+919800000000"))
        assertNull(c.error.value)
    }
}
