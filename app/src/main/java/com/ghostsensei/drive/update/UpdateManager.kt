package com.ghostsensei.drive.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.ghostsensei.drive.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

sealed class UpdateState {
    data object Idle : UpdateState()
    data object Checking : UpdateState()
    data class UpToDate(val checkFailed: Boolean = false) : UpdateState()
    data class Available(val info: UpdateInfo) : UpdateState()
}

/**
 * v2.9.9 update notice (Kanha 7:38 + 7:42 PM Nov 3). A cold start reads version.json once (short timeout, off the main
 * thread). A higher versionCode raises the small self-closing popup; Settings → About shows the update with "Website se
 * download" / "Telegram se download". Nothing is downloaded or installed by the app.
 */
object UpdateManager {
    private const val TAG = "GhostUpdate"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** non-null = the start-up popup should be shown now (consumed by [UpdatePopupHost]). */
    private val _popup = MutableStateFlow<UpdateInfo?>(null)
    val popup: StateFlow<UpdateInfo?> = _popup.asStateFlow()

    private val coldStartDone = AtomicBoolean(false)
    @Volatile private var popupShownThisProcess = false

    @Volatile var versionUrl: String = UpdateJson.VERSION_URL
    @Volatile internal var installedVersionCode: Int = BuildConfig.VERSION_CODE
    internal var sdkInt: () -> Int = { Build.VERSION.SDK_INT }

    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).callTimeout(10, TimeUnit.SECONDS).build()
    }

    /** Call from MainActivity.onCreate (any thread). Runs once per process = once per cold start. */
    fun checkOnColdStart() {
        if (!BuildConfig.LEGACY_UPDATE_CHANNEL) return
        if (Build.FINGERPRINT == "robolectric") return   // JVM tests: no network call
        if (!coldStartDone.compareAndSet(false, true)) return
        scope.launch { check(fromColdStart = true) }
    }

    /** Settings "Check" / first time the row is shown. */
    fun refresh() {
        if (!BuildConfig.LEGACY_UPDATE_CHANNEL) return
        if (_state.value is UpdateState.Checking) return
        scope.launch { check(fromColdStart = false) }
    }

    internal fun check(fromColdStart: Boolean, fetcher: () -> String? = ::fetchText) {
        _state.value = UpdateState.Checking
        val info = runCatching { fetcher()?.let { UpdateJson.parse(it, versionUrl) } }
            .onFailure { Log.w(TAG, "check failed: ${it.message}") }.getOrNull()
        apply(info, fromColdStart)
    }

    internal fun apply(info: UpdateInfo?, fromColdStart: Boolean) {
        val sdk = sdkInt()
        _state.value = if (UpdateRules.isAvailable(info, installedVersionCode, sdk)) UpdateState.Available(info!!)
        else UpdateState.UpToDate(checkFailed = info == null)
        if (fromColdStart && UpdateRules.shouldShowPopup(info, installedVersionCode, sdk, popupShownThisProcess)) _popup.value = info
    }

    private fun fetchText(): String? {
        val req = Request.Builder().url(versionUrl).header("Cache-Control", "no-cache").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val body = r.body ?: return null
            if (body.contentLength() > 256 * 1024) return null
            return body.string()
        }
    }

    /** The popup was shown (or tapped): never again in this process. */
    fun consumePopup() { popupShownThisProcess = true; _popup.value = null }

    /** "Website se download": the site in the browser. */
    fun openWebsite(context: Context, info: UpdateInfo?) {
        val url = ApkDistribution.website(info?.website)
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Log.w(TAG, "no browser: ${it.message}") }
    }

    /** "Telegram se download": the channel in the Telegram app (tg://resolve), else t.me in the browser. */
    fun openTelegram(context: Context, info: UpdateInfo?) {
        val user = info?.telegram ?: UpdateJson.DEFAULT_TELEGRAM
        val app = Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve?domain=$user")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(app)
        } catch (e: ActivityNotFoundException) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/$user")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        } catch (e: Exception) {
            Log.w(TAG, "telegram open failed: ${e.message}")
        }
    }

    /** tests only */
    internal fun resetForTest(installed: Int, sdk: Int = 34) {
        coldStartDone.set(false); popupShownThisProcess = false; installedVersionCode = installed; sdkInt = { sdk }
        _state.value = UpdateState.Idle; _popup.value = null
    }
}
