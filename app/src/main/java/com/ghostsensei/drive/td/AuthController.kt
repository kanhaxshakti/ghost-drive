package com.ghostsensei.drive.td

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.drinkless.tdlib.TdApi

/**
 * v2.9.8 login fix. One place that sends every TDLib authorization query, pure Kotlin (no Android), unit-tested
 * in AuthControllerTest with a fake TDLib that follows TDLib's own rules.
 *
 * The v2.9.7 bug: the login buttons stayed tappable while a query was still on its way to Telegram (no spinner,
 * no in-flight check). On a slow network a second tap on "Send code" sent setAuthenticationPhoneNumber twice:
 * the first moved TDLib to authorizationStateWaitCode, the second came back as 400 "Another authorization query
 * has started", and because errors were never cleared when the step changed, that red error sat under the OTP
 * screen. The same could happen with Verify / Resend / Back.
 *
 * Rules here:
 *  - the screen follows TDLib's updateAuthorizationState only ([onState]); nothing re-sends a step on its own;
 *  - at most one auth query in flight ([pending]); a second tap is dropped, not sent;
 *  - the phone number is never sent again while TDLib already waits for the code, unless the person chose
 *    "Number badlo" and typed a number;
 *  - resend only when TDLib offers a next method, the timer has run out and nothing is in flight;
 *  - a 400 "Another authorization query has started" is not an error for the person: we ask TDLib for the
 *    current state and carry on from there;
 *  - an error belongs to the step it happened on and is cleared when the step changes.
 */
enum class AuthAction { PHONE, CODE, RESEND, PASSWORD, EMAIL, EMAIL_CODE, RECOVERY_REQUEST, RECOVERY, LOGOUT }

class AuthController(
    /** Sends one TDLib function; the callback gets TDLib's answer (an object or TdApi.Error). */
    private val send: (TdApi.Function<*>, (TdApi.Object) -> Unit) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _auth = MutableStateFlow<AuthUi>(AuthUi.Starting)
    val auth: StateFlow<AuthUi> = _auth.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _pending = MutableStateFlow<AuthAction?>(null)
    /** The auth query on its way to Telegram (buttons are disabled while this is not null). */
    val pending: StateFlow<AuthAction?> = _pending.asStateFlow()

    /** true while the person is typing a new number on top of a code / password / email step ("Number badlo"). */
    private val _changingNumber = MutableStateFlow(false)
    val changingNumber: StateFlow<Boolean> = _changingNumber.asStateFlow()

    private val lock = Any()
    private var pendingSince = 0L
    private var codeEpoch = 0L

    /** How many queries were dropped because one was already in flight (for tests / logs). */
    @Volatile var droppedDuplicates = 0
        private set

    /** TDLib's updateAuthorizationState (already mapped). The only thing that moves the screen. */
    fun onState(ui: AuthUi) {
        val old = _auth.value
        val next = if (ui is AuthUi.WaitCode) ui.copy(epoch = ++codeEpoch) else ui
        val stepChanged = LoginAuth.step(old) != LoginAuth.step(next)
        if (stepChanged || next is AuthUi.WaitCode) _error.value = null   // an old error belongs to the old step
        if (stepChanged) _changingNumber.value = false
        if (next == AuthUi.Closed || next == AuthUi.LoggingOut) synchronized(lock) { _pending.value = null }
        _auth.value = next
    }

    private fun begin(action: AuthAction): Boolean = synchronized(lock) {
        val cur = _pending.value
        if (cur != null && clock() - pendingSince < STALE_MS) { droppedDuplicates++; return false }
        _pending.value = action
        pendingSince = clock()
        true
    }

    private fun end(action: AuthAction) = synchronized(lock) { if (_pending.value == action) _pending.value = null }

    /** Sends one auth query if nothing else is in flight. Returns false when it was dropped. */
    fun step(action: AuthAction, fn: TdApi.Function<*>, onOk: () -> Unit = {}): Boolean {
        if (!begin(action)) return false
        _error.value = null
        send(fn) { r ->
            end(action)
            if (r is TdApi.Error) onError(r) else onOk()
        }
        return true
    }

    private fun onError(e: TdApi.Error) {
        if (isAnotherQuery(e.code, e.message)) { refresh(); return }
        _error.value = LoginAuth.errorMessage(e.code, e.message)
    }

    /** Asks TDLib where the login really is (after "Another authorization query has started"). */
    fun refresh() {
        send(TdApi.GetAuthorizationState()) { r ->
            if (r is TdApi.AuthorizationState && r !is TdApi.AuthorizationStateClosed) {
                val ui = LoginAuth.map(r) ?: return@send
                val cur = _auth.value
                val same = if (cur is AuthUi.WaitCode && ui is AuthUi.WaitCode) cur.copy(epoch = 0) == ui else cur == ui
                if (!same) onState(ui)
            }
        }
    }

    // ---- the actions the login screen can take ----

    /** Phone step "Send code". Only on the phone screen, or after "Number badlo"; never on its own. */
    fun submitPhone(phone: String): Boolean {
        val a = _auth.value
        val allowed = a == AuthUi.WaitPhone || (_changingNumber.value && canChangeNumber(a))
        if (!allowed) return false
        val digits = phone.filter { it.isDigit() }
        if (digits.length < 8) return false
        return step(AuthAction.PHONE, TdApi.SetAuthenticationPhoneNumber(phone, null)) { _changingNumber.value = false }
    }

    fun submitCode(code: String): Boolean {
        val a = _auth.value as? AuthUi.WaitCode ?: return false
        val c = code.filter { it.isDigit() }
        if (!LoginAuth.codeComplete(c, a)) return false
        return step(AuthAction.CODE, TdApi.CheckAuthenticationCode(c))
    }

    /** "Dobara bhejo": only when Telegram offers a next method, the timer is over and nothing is in flight. */
    fun resend(secondsLeft: Int): Boolean {
        val a = _auth.value as? AuthUi.WaitCode ?: return false
        if (!LoginAuth.canResend(a, secondsLeft, _pending.value != null)) return false
        return step(AuthAction.RESEND, TdApi.ResendAuthenticationCode(TdApi.ResendCodeReasonUserRequest()))
    }

    fun submitPassword(pw: String): Boolean {
        if (_auth.value !is AuthUi.WaitPassword || pw.isEmpty()) return false
        return step(AuthAction.PASSWORD, TdApi.CheckAuthenticationPassword(pw))
    }

    fun submitEmail(email: String): Boolean {
        if (_auth.value != AuthUi.WaitEmail) return false
        if (!email.contains('@') || !email.contains('.')) { _error.value = LoginAuth.errorMessage(400, "EMAIL_INVALID"); return false }
        return step(AuthAction.EMAIL, TdApi.SetAuthenticationEmailAddress(email))
    }

    fun submitEmailCode(code: String): Boolean {
        if (_auth.value !is AuthUi.WaitEmailCode || code.isBlank()) return false
        return step(AuthAction.EMAIL_CODE, TdApi.CheckAuthenticationEmailCode(TdApi.EmailAddressAuthenticationCode(code)))
    }

    fun requestPasswordRecovery(onSent: () -> Unit): Boolean {
        if (_auth.value !is AuthUi.WaitPassword) return false
        return step(AuthAction.RECOVERY_REQUEST, TdApi.RequestAuthenticationPasswordRecovery(), onSent)
    }

    /** Checks the recovery code first (clear error early), then recovers. Both queries count as one in-flight action. */
    fun recoverPassword(code: String, newPassword: String = "", newHint: String = ""): Boolean {
        if (_auth.value !is AuthUi.WaitPassword || code.isBlank()) return false
        if (!begin(AuthAction.RECOVERY)) return false
        _error.value = null
        send(TdApi.CheckAuthenticationPasswordRecoveryCode(code)) { r ->
            if (r is TdApi.Error) { end(AuthAction.RECOVERY); onError(r); return@send }
            send(TdApi.RecoverAuthenticationPassword(code, newPassword, newHint)) { r2 ->
                end(AuthAction.RECOVERY)
                if (r2 is TdApi.Error) onError(r2)
            }
        }
        return true
    }

    /** "Number badlo": show the phone field on top of the current step. Nothing is sent to Telegram yet. */
    fun startChangeNumber(): Boolean {
        val a = _auth.value
        if (!canChangeNumber(a)) {
            // States where TDLib does not take a new number (e.g. other-device confirmation): start over.
            return logOut()
        }
        _error.value = null
        _changingNumber.value = true
        return true
    }

    fun cancelChangeNumber() { _changingNumber.value = false; _error.value = null }

    /** Full reset: TDLib logs out, closes, and Graph starts a fresh client on the phone step. */
    fun logOut(): Boolean {
        _changingNumber.value = false
        return step(AuthAction.LOGOUT, TdApi.LogOut())
    }

    fun clearError() { _error.value = null }
    fun showError(text: String?) { _error.value = text }

    companion object {
        /** A query that never answered (should not happen) frees the buttons after this long. */
        const val STALE_MS = 45_000L

        fun isAnotherQuery(code: Int, msg: String): Boolean =
            code == 400 && msg.contains("Another authorization query has started", ignoreCase = true)

        /** TDLib takes setAuthenticationPhoneNumber in these states (when no other auth query is pending). */
        fun canChangeNumber(a: AuthUi): Boolean = a == AuthUi.WaitPhone || a is AuthUi.WaitCode || a is AuthUi.WaitPassword ||
            a == AuthUi.WaitEmail || a is AuthUi.WaitEmailCode || a == AuthUi.WaitRegistration
    }
}
