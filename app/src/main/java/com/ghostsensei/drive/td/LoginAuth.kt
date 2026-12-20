package com.ghostsensei.drive.td

import com.ghostsensei.drive.data.ApiCredentials
import org.drinkless.tdlib.TdApi

/** Where Telegram sent the login code (shown as "code kahan gaya" on the OTP screen). */
enum class CodeChannel { TELEGRAM_APP, SMS, CALL, FLASH_CALL, MISSED_CALL, FRAGMENT, FIREBASE, EMAIL, UNKNOWN }

/** Which login screen to show for an [AuthUi] state. */
enum class LoginStep { LOADING, LOGGING_OUT, PHONE, CODE, PASSWORD, EMAIL, EMAIL_CODE, REGISTRATION, OTHER_DEVICE }

/**
 * v2.7 login logic, pure (no Android, no TDLib client): auth state → screen, code channel, masking of the
 * number / email Telegram used, TDLib error → friendly text, and which api_id/api_hash to use.
 * Unit-tested in LoginAuthTest.
 */
object LoginAuth {
    /** Fixed-width mask, so the real length is hidden too. */
    const val DOTS = "•••••"

    fun step(a: AuthUi): LoginStep = when (a) {
        AuthUi.Starting, AuthUi.Closed, AuthUi.Ready -> LoginStep.LOADING
        AuthUi.LoggingOut -> LoginStep.LOGGING_OUT
        AuthUi.WaitPhone -> LoginStep.PHONE
        is AuthUi.WaitCode -> LoginStep.CODE
        is AuthUi.WaitPassword -> LoginStep.PASSWORD
        AuthUi.WaitEmail -> LoginStep.EMAIL
        is AuthUi.WaitEmailCode -> LoginStep.EMAIL_CODE
        AuthUi.WaitRegistration -> LoginStep.REGISTRATION
        is AuthUi.WaitOtherDevice -> LoginStep.OTHER_DEVICE
    }

    /** Maps a TDLib authorization state to the UI state (null = no UI change, e.g. WaitTdlibParameters). */
    fun map(state: TdApi.AuthorizationState?): AuthUi? = when (state) {
        is TdApi.AuthorizationStateWaitPhoneNumber -> AuthUi.WaitPhone
        is TdApi.AuthorizationStateWaitCode -> codeState(state.codeInfo)
        is TdApi.AuthorizationStateWaitEmailAddress -> AuthUi.WaitEmail
        is TdApi.AuthorizationStateWaitEmailCode -> AuthUi.WaitEmailCode(
            maskEmail(state.codeInfo?.emailAddressPattern.orEmpty()), state.codeInfo?.length?.takeIf { it > 0 } ?: 6,
        )
        is TdApi.AuthorizationStateWaitPassword -> AuthUi.WaitPassword(
            hint = state.passwordHint.orEmpty(),
            hasRecovery = state.hasRecoveryEmailAddress,
            recoveryPattern = maskEmail(state.recoveryEmailAddressPattern.orEmpty()),
        )
        is TdApi.AuthorizationStateWaitRegistration -> AuthUi.WaitRegistration
        is TdApi.AuthorizationStateWaitOtherDeviceConfirmation -> AuthUi.WaitOtherDevice(state.link.orEmpty())
        is TdApi.AuthorizationStateReady -> AuthUi.Ready
        is TdApi.AuthorizationStateLoggingOut, is TdApi.AuthorizationStateClosing -> AuthUi.LoggingOut
        is TdApi.AuthorizationStateClosed -> AuthUi.Closed
        else -> null
    }

    fun codeState(info: TdApi.AuthenticationCodeInfo?): AuthUi.WaitCode {
        val t = info?.type
        val ch = channel(t)
        return AuthUi.WaitCode(
            phone = info?.phoneNumber.orEmpty(),
            viaApp = ch == CodeChannel.TELEGRAM_APP,
            length = codeLength(t),
            channel = ch,
            nextChannel = info?.nextType?.let { channel(it) },
            timeoutSec = (info?.timeout ?: 0).coerceAtLeast(0),
            fragmentUrl = (t as? TdApi.AuthenticationCodeTypeFragment)?.url.orEmpty(),
            lengthKnown = rawCodeLength(t) in 3..12,
        )
    }

    /** v2.9.8: is this code ready to send? Exactly TDLib's length when known, else 3–12 digits. */
    fun codeComplete(code: String, a: AuthUi.WaitCode): Boolean {
        if (code.isEmpty() || !code.all { it.isDigit() }) return false
        return if (a.lengthKnown) code.length == a.length else code.length in 3..12
    }

    /** v2.9.8: max digits the OTP field takes. */
    fun codeMax(a: AuthUi.WaitCode): Int = if (a.lengthKnown) a.length else 12

    /**
     * v2.9.8: "Dobara bhejo" is allowed only when TDLib offers a next method (resendAuthenticationCode fails
     * otherwise), the server timeout has run out and no other auth query is in flight.
     */
    fun canResend(a: AuthUi.WaitCode, secondsLeft: Int, busy: Boolean): Boolean =
        !busy && secondsLeft <= 0 && a.nextChannel != null && a.nextChannel != CodeChannel.UNKNOWN

    fun channel(t: TdApi.AuthenticationCodeType?): CodeChannel = when (t) {
        is TdApi.AuthenticationCodeTypeTelegramMessage -> CodeChannel.TELEGRAM_APP
        is TdApi.AuthenticationCodeTypeSms, is TdApi.AuthenticationCodeTypeSmsWord, is TdApi.AuthenticationCodeTypeSmsPhrase -> CodeChannel.SMS
        is TdApi.AuthenticationCodeTypeCall -> CodeChannel.CALL
        is TdApi.AuthenticationCodeTypeFlashCall -> CodeChannel.FLASH_CALL
        is TdApi.AuthenticationCodeTypeMissedCall -> CodeChannel.MISSED_CALL
        is TdApi.AuthenticationCodeTypeFragment -> CodeChannel.FRAGMENT
        is TdApi.AuthenticationCodeTypeFirebaseAndroid, is TdApi.AuthenticationCodeTypeFirebaseIos -> CodeChannel.FIREBASE
        else -> CodeChannel.UNKNOWN
    }

    fun codeLength(t: TdApi.AuthenticationCodeType?): Int = rawCodeLength(t).takeIf { it in 3..12 } ?: 5

    /** Length TDLib reported for this code type (0 = not given). */
    fun rawCodeLength(t: TdApi.AuthenticationCodeType?): Int = when (t) {
        is TdApi.AuthenticationCodeTypeTelegramMessage -> t.length
        is TdApi.AuthenticationCodeTypeSms -> t.length
        is TdApi.AuthenticationCodeTypeCall -> t.length
        is TdApi.AuthenticationCodeTypeMissedCall -> t.length
        is TdApi.AuthenticationCodeTypeFragment -> t.length
        is TdApi.AuthenticationCodeTypeFirebaseAndroid -> t.length
        is TdApi.AuthenticationCodeTypeFirebaseIos -> t.length
        else -> 0
    }

    /** "+919800000000" → "+91 98•••••000". Short / odd input is masked without crashing. */
    fun maskPhone(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        if (digits.length < 7) return if (digits.isEmpty()) "" else "+" + "•".repeat(digits.length)
        val cc = when {
            digits.startsWith("91") && digits.length == 12 -> 2
            digits.length > 10 -> digits.length - 10
            else -> 0
        }.coerceIn(0, 3)
        val local = digits.substring(cc)
        val head = local.take(2)
        val tail = local.takeLast(3)
        val prefix = if (cc > 0) "+" + digits.take(cc) + " " else "+"
        return prefix + head + DOTS + tail
    }

    /**
     * "sample.user@example.com" → "sa•••••@example.com". TDLib's own patterns ("k***@gmail.com") keep their
     * visible letters and get the same dots. Never shows more than the first 2 letters of the name part.
     */
    fun maskEmail(raw: String): String {
        val s = raw.trim()
        val at = s.lastIndexOf('@')
        if (at <= 0) return s.replace('*', '•')
        val name = s.substring(0, at)
        val domain = s.substring(at)
        val visible = name.takeWhile { it != '*' && it != '•' }.take(2).let { if (name.length <= 2 && !name.contains('*')) it.take(1) else it }
        return visible + DOTS + domain
    }

    /** "code kahan gaya" line for the OTP screen (Hinglish + English, the login screen's style). */
    fun whereSent(ch: CodeChannel, maskedPhone: String): String = when (ch) {
        CodeChannel.TELEGRAM_APP -> "Code tumhare Telegram app mein aaya hai (\"Telegram\" chat dekho), SMS mein nahi. (Sent to your Telegram app)"
        CodeChannel.SMS -> "Code SMS se $maskedPhone pe aaya hai. (Sent by SMS)"
        CodeChannel.CALL -> "Telegram $maskedPhone pe call karke code bolega. (Code by phone call)"
        CodeChannel.FLASH_CALL, CodeChannel.MISSED_CALL -> "$maskedPhone pe ek missed call aayegi; uske number ke aakhri digits hi code hain. (Missed call: the last digits are the code)"
        CodeChannel.FRAGMENT -> "Code fragment.com pe aaya hai (anonymous number). (Sent via Fragment)"
        CodeChannel.FIREBASE -> "Code SMS se $maskedPhone pe aayega. (Sent by SMS)"
        CodeChannel.EMAIL -> "Code tumhari email pe aaya hai. (Sent to your email)"
        CodeChannel.UNKNOWN -> "Telegram ne $maskedPhone ke liye code bheja hai. (Code sent)"
    }

    /** "agli baar SMS aayega" line from codeInfo.nextType, or null when Telegram offers no other method. */
    fun nextLine(next: CodeChannel?): String? = when (next) {
        null, CodeChannel.UNKNOWN -> null
        CodeChannel.TELEGRAM_APP -> "Dobara bhejne pe code Telegram app mein aayega (Next: Telegram app)"
        CodeChannel.SMS, CodeChannel.FIREBASE -> "Dobara bhejne pe agli baar SMS aayega (Next: SMS)"
        CodeChannel.CALL -> "Dobara bhejne pe Telegram call karega (Next: phone call)"
        CodeChannel.FLASH_CALL, CodeChannel.MISSED_CALL -> "Dobara bhejne pe missed call aayegi (Next: missed call)"
        CodeChannel.FRAGMENT -> "Dobara bhejne pe Fragment pe aayega (Next: Fragment)"
        CodeChannel.EMAIL -> "Dobara bhejne pe email pe aayega (Next: email)"
    }

    /** Label of the resend button for Telegram's next delivery method. */
    fun resendLabel(next: CodeChannel?): String = when (next) {
        CodeChannel.SMS, CodeChannel.FIREBASE -> "SMS se bhejo (Send by SMS)"
        CodeChannel.CALL -> "Call karke batao (Call me)"
        CodeChannel.FLASH_CALL, CodeChannel.MISSED_CALL -> "Missed call se bhejo (Missed call)"
        CodeChannel.FRAGMENT -> "Fragment pe bhejo"
        else -> "Dobara bhejo (Resend)"
    }

    /** Seconds → "0:45" for the resend timer. */
    fun timerText(sec: Int): String { val s = sec.coerceAtLeast(0); return "${s / 60}:${(s % 60).toString().padStart(2, '0')}" }

    private val FLOOD = Regex("FLOOD_WAIT_(\\d+)")

    /** Seconds Telegram asks us to wait (FLOOD_WAIT_x / "retry after x"), or null. */
    fun floodSeconds(msg: String): Int? =
        FLOOD.find(msg)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("[Rr]etry after (\\d+)").find(msg)?.groupValues?.get(1)?.toIntOrNull()

    private fun waitText(sec: Int): String = when {
        sec < 120 -> "$sec sec"
        sec < 7200 -> "${(sec + 59) / 60} min"
        else -> "${(sec + 3599) / 3600} ghante"
    }

    /** TDLib error → short friendly text. */
    fun errorMessage(code: Int, msg: String): String {
        floodSeconds(msg)?.let { return "Bahut try ho gaye. ${waitText(it)} baad try karo (Too many attempts, wait ${waitText(it)})" }
        return when {
            msg.contains("PHONE_NUMBER_INVALID") -> "Phone number galat hai. Country code ke saath likho, jaise +91 98xxxxxxx (Invalid phone number)"
            msg.contains("PHONE_NUMBER_FLOOD") -> "Is number pe bahut login try hue. Kal try karo (Too many attempts on this number)"
            msg.contains("PHONE_CODE_INVALID") || msg.contains("CODE_INVALID") && !msg.contains("EMAIL") && !msg.contains("RECOVERY") -> "Code galat hai, dobara check karo (Wrong code)"
            msg.contains("PHONE_CODE_EXPIRED") -> "Code expire ho gaya. \"Dobara bhejo\" dabao ya number phir se daalo (Code expired)"
            msg.contains("PHONE_CODE_EMPTY") -> "Code daalo (Enter the code)"
            msg.contains("PASSWORD_HASH_INVALID") -> "Galat password. Telegram ka 2-Step Verification password daalo (Wrong password)"
            msg.contains("PASSWORD_RECOVERY_NA") -> "Is account pe recovery email nahi hai, password reset nahi ho sakta (No recovery email)"
            msg.contains("PASSWORD_RECOVERY_EXPIRED") -> "Recovery code expire ho gaya, phir se maango (Recovery code expired)"
            msg.contains("CODE_INVALID") && msg.contains("RECOVERY") || msg.contains("RECOVERY_CODE_INVALID") -> "Recovery code galat hai (Wrong recovery code)"
            msg.contains("EMAIL_CODE_INVALID") -> "Email code galat hai (Wrong email code)"
            msg.contains("EMAIL_INVALID") || msg.contains("EMAIL_ADDRESS_INVALID") -> "Email galat hai (Invalid email)"
            msg.contains("EMAIL_NOT_ALLOWED") -> "Ye email Telegram nahi le raha, doosra email daalo (Email not allowed)"
            msg.contains("API_ID_INVALID") || msg.contains("API_ID_PUBLISHED_FLOOD") || msg.contains("api_id") -> "API ID / API Hash galat hai. Settings > Advanced mein check karo (Invalid api_id/api_hash)"
            msg.contains("PHONE_NUMBER_BANNED") -> "Ye number Telegram par banned hai (Number banned)"
            msg.contains("PHONE_NUMBER_UNOCCUPIED") -> "Is number pe Telegram account nahi hai. Pehle Telegram app mein account banao, phir yahan login karo (No Telegram account)"
            msg.contains("SESSION_PASSWORD_NEEDED") -> "Is account pe 2-Step Verification password laga hai, woh daalo (Password needed)"
            msg.contains("UPDATE_APP_TO_LOGIN") -> "Telegram is version se login nahi karne de raha (Update required)"
            code == 429 -> "Bahut try ho gaye. Thodi der baad try karo (Too many attempts)"
            msg.isBlank() -> "Kuch gadbad hui, dobara try karo (code $code)"
            else -> "$msg (code $code)"
        }
    }

    /**
     * v2.9.24: the built-in api_id is the one Telegram refused (invalid, or published-and-flooded). [friendly] is the
     * text [errorMessage] gave for the step, so the login screen can offer "use your own API ID" as the backup.
     */
    fun apiBroken(friendly: String?): Boolean = friendly?.startsWith("API ID / API Hash galat hai") == true

    /** True when built-in credentials are usable (BuildConfig.GD_API_ID / GD_API_HASH). */
    fun builtInUsable(id: Int, hash: String?): Boolean = id > 0 && !hash.isNullOrBlank() && hash.length >= 16

    /** Effective credentials = the user's own override if set, else the built-in ones, else null (ask on login, v2.6 flow). */
    fun effective(override: ApiCredentials?, builtInId: Int, builtInHash: String?): ApiCredentials? =
        override?.takeIf { it.apiId > 0 && it.apiHash.isNotBlank() }
            ?: if (builtInUsable(builtInId, builtInHash)) ApiCredentials(builtInId, builtInHash!!) else null

    /** The login screen asks for api_id/api_hash only when nothing is available (or the user taps "change keys" with no built-in). */
    fun showApiFields(effective: ApiCredentials?, hasBuiltIn: Boolean, editRequested: Boolean): Boolean =
        effective == null || (editRequested && !hasBuiltIn)
}
