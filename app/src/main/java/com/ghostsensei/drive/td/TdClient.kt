package com.ghostsensei.drive.td

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class TdException(val code: Int, override val message: String) : Exception(message)

/** What the login screen should show. */
sealed interface AuthUi {
    data object Starting : AuthUi
    data object WaitPhone : AuthUi
    data class WaitCode(
        val phone: String, val viaApp: Boolean, val length: Int,
        val channel: CodeChannel = if (viaApp) CodeChannel.TELEGRAM_APP else CodeChannel.SMS,
        val nextChannel: CodeChannel? = null,
        val timeoutSec: Int = 0,
        val fragmentUrl: String = "",
        /** v2.9.8: false when TDLib gave no code length (then [length] is only a hint and any 3–12 digits are taken). */
        val lengthKnown: Boolean = true,
        /** v2.9.8: bumped by AuthController on every WaitCode update from TDLib (new code sent → timer restarts). */
        val epoch: Long = 0,
    ) : AuthUi
    data object WaitEmail : AuthUi
    data class WaitEmailCode(val pattern: String, val length: Int = 6) : AuthUi
    data class WaitPassword(val hint: String, val hasRecovery: Boolean = false, val recoveryPattern: String = "") : AuthUi
    data object WaitRegistration : AuthUi
    data class WaitOtherDevice(val link: String) : AuthUi
    data object Ready : AuthUi
    data object LoggingOut : AuthUi
    data object Closed : AuthUi
}

/**
 * One TDLib client for the whole app (a real Telegram account login over MTProto).
 * Created only after the person has entered his own api_id / api_hash.
 */
class TdClient(
    private val context: Context,
    private val apiId: Int,
    private val apiHash: String,
    /** v2.9.46 multi-login: which account's folders this client works on (one active account at a time). */
    private val accountId: String = com.ghostsensei.drive.data.AccountsStore.DEFAULT_ID,
) {
    val fullDownloads = FullDownloadOwners()

    /** v2.9.8: every auth query goes through this (one in flight, errors per step, 400 "another query" handled). */
    val login = AuthController({ fn, cb -> client.send(fn) { r -> cb(r) } })
    val auth: StateFlow<AuthUi> get() = login.auth

    private val _updates = MutableSharedFlow<TdApi.Object>(
        extraBufferCapacity = 4096,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val updates: SharedFlow<TdApi.Object> = _updates.asSharedFlow()

    /** Last error from an auth step (wrong code, bad api_hash...), shown on the login screen. */
    val authError: StateFlow<String?> get() = login.error

    @Volatile var closed = false
        private set

    @Volatile private var clientRef: Client? = null
    private val created = java.util.concurrent.CountDownLatch(1)

    /** TDLib may deliver its first update before Client.create() has returned; wait for the reference. */
    private val client: Client
        get() {
            clientRef?.let { return it }
            created.await(10, java.util.concurrent.TimeUnit.SECONDS)
            return clientRef ?: throw IllegalStateException("TDLib client not created")
        }

    init {
        runCatching { Client.execute(TdApi.SetLogVerbosityLevel(1)) }
        clientRef = Client.create({ obj -> onUpdate(obj) }, { e -> Log.e(TAG, "update handler", e) }, { e -> Log.e(TAG, "tdlib", e) })
        created.countDown()
    }

    private fun onUpdate(obj: TdApi.Object) {
        if (obj is TdApi.UpdateAuthorizationState) onAuth(obj.authorizationState)
        _updates.tryEmit(obj)
    }

    private fun onAuth(state: TdApi.AuthorizationState) {
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                val dbDir = com.ghostsensei.drive.data.Accounts.tdlibDir(context, accountId).apply { mkdirs() }
                val filesDir = com.ghostsensei.drive.data.Accounts.telegramFilesDir(context, accountId).apply { mkdirs() }
                val p = TdApi.SetTdlibParameters().apply {
                    useTestDc = false
                    databaseDirectory = dbDir.absolutePath
                    this.filesDirectory = filesDir.absolutePath
                    databaseEncryptionKey = ByteArray(0)
                    useFileDatabase = true
                    useChatInfoDatabase = true
                    useMessageDatabase = true
                    useSecretChats = false
                    apiId = this@TdClient.apiId
                    apiHash = this@TdClient.apiHash
                    systemLanguageCode = Locale.getDefault().language.ifBlank { "en" }
                    deviceModel = (Build.MANUFACTURER + " " + Build.MODEL).trim().ifBlank { "Android" }
                    systemVersion = "Android " + Build.VERSION.RELEASE
                    applicationVersion = "${com.ghostsensei.drive.BuildConfig.APP_LABEL} ${com.ghostsensei.drive.BuildConfig.VERSION_NAME}"
                }
                client.send(p) { r -> if (r is TdApi.Error) login.showError(friendly(r)) }
            }
            is TdApi.AuthorizationStateClosed -> {
                closed = true
                login.onState(AuthUi.Closed)
            }
            else -> LoginAuth.map(state)?.let { login.onState(it) }
        }
    }

    suspend fun <T : TdApi.Object> send(fn: TdApi.Function<T>): T = suspendCancellableCoroutine { cont ->
        client.send(fn) { r ->
            if (!cont.isActive) return@send
            if (r is TdApi.Error) cont.resumeWithException(TdException(r.code, r.message))
            else {
                @Suppress("UNCHECKED_CAST")
                cont.resume(r as T)
            }
        }
    }

    fun clearError() = login.clearError()

    /** Shows a local error (e.g. a field check) in the same place as TDLib errors. */
    fun showError(text: String?) = login.showError(text)

    companion object {
        private const val TAG = "GhostDrive"

        fun friendly(e: TdApi.Error): String = friendlyMessage(e.code, e.message)

        fun friendlyMessage(code: Int, msg: String): String = LoginAuth.errorMessage(code, msg)
    }
}
