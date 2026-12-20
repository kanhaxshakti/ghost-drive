package com.ghostsensei.drive.ghostball

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.hardware.input.InputManager
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.ghostsensei.drive.MainActivity
import com.ghostsensei.drive.R
import com.ghostsensei.drive.player.adjust.AiMode
import com.ghostsensei.drive.player.adjust.AutoGrade
import com.ghostsensei.drive.player.adjust.FrameSample
import com.ghostsensei.drive.player.adjust.GpuUniforms
import com.ghostsensei.drive.player.adjust.GradeLook
import com.ghostsensei.drive.player.adjust.GradeQuality
import com.ghostsensei.drive.player.adjust.SceneGradeStabilizer
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * v2.9.19 Ghost Ball: its own foreground service (keeps running when Ghost Drive is closed or swiped away; restarts
 * after a reboot / app update when it was ON). Windows: the thin edge line / wheel, and one full-screen effect layer —
 * the COPY layer (Android 14+, "A single app" capture through Ghost Player's shaders) or, where that can't run, the
 * (2.9.19: closest colour layer — removed in 2.9.20). Only two ways turn it off: the Settings switch, or holding the ghost 3 s → Off.
 */
class GhostBallService : Service(), GhostBallView.Host {

    private lateinit var prefs: GhostBallPrefs
    private lateinit var wm: WindowManager
    private val main = Handler(Looper.getMainLooper())
    private var state = GbSettings()
    override val settings: GbSettings get() = state

    private var handleView: GhostBallView? = null
    private var handleParams: WindowManager.LayoutParams? = null

    // copy layer
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var copyView: TextureView? = null
    private var renderer: GhostBallCopyRenderer? = null
    private var capW = 0; private var capH = 0
    private var copyRunning = false
    /** v2.9.20: the captured content's size from Android (0 = not known yet → nothing drawn). */
    private var contentW = 0
    private var contentH = 0
    /** v2.9.20: one prompt at a time, no re-ask loop, one message (see GbCopyFlow). */
    private val flow = GbCopyFlow(Build.VERSION.SDK_INT >= 34) { SystemClock.uptimeMillis() }
    private val consentTimeout = Runnable { if (flow.consentPending) onCopyRefused(toast = false) }
    private val analysis = Executors.newSingleThreadExecutor()
    @Volatile private var gradeBase: GradeLook? = null
    private val sceneGrade = SceneGradeStabilizer()
    private var dead = false
    /** v2.9.21 low-end phone (low-RAM flag, < 3 GB RAM or OpenGL ES < 3.0) → lite copy: half resolution, 30 fps. */
    private val lite: Boolean by lazy { lowEndPhone() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = GhostBallPrefs(this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        state = prefs.load()
        if (!goForeground(withProjection = false)) { dead = true; stopSelf(); return }
        // v2.9.21: Android 13 and older never run Ghost Ball (safety net; start() already refuses there)
        if (!GbSupport.supported(Build.VERSION.SDK_INT)) { dead = true; runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }; stopSelf(); return }
        GhostBallState.setRunning(true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (dead) return START_NOT_STICKY
        // every start (also a repeated one) answers Android's foreground requirement at once
        if (intent?.action != ACTION_STOP && !goForeground(withProjection = copyRunning)) { shutDown(disable = false); return START_NOT_STICKY }
        when (intent?.action) {
            ACTION_STOP -> { shutDown(disable = true); return START_NOT_STICKY }
            ACTION_PROJECTION -> {
                val code = intent.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val data: Intent? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(EXTRA_DATA, Intent::class.java) else intent.getParcelableExtra(EXTRA_DATA)
                ensureWindows()
                main.removeCallbacks(consentTimeout)
                if (code == Activity.RESULT_OK && data != null) { flow.onGranted(); startCopy(code, data) } else onCopyRefused(toast = true)
                return START_STICKY
            }
        }
        // ACTION_START, or a restart by Android (null intent) after the process was killed
        state = prefs.load()
        if (!state.enabled || !Settings.canDrawOverlays(this)) { shutDown(disable = !Settings.canDrawOverlays(this)); return START_NOT_STICKY }
        ensureWindows()
        return START_STICKY
    }

    // ------------------------------------------------------------------ foreground + notification
    private fun goForeground(withProjection: Boolean): Boolean = try {
        ensureChannel(this)
        val n = notification()
        if (Build.VERSION.SDK_INT >= 34) {
            val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or (if (withProjection) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0)
            startForeground(NOTIF_ID, n, type)
        } else if (Build.VERSION.SDK_INT >= 29 && withProjection) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else startForeground(NOTIF_ID, n)
        true
    } catch (t: Throwable) {
        // Android refused the foreground start (e.g. a background-start rule): offer a tap to turn it back on
        postRestartNotification(this)
        false
    }

    private fun notification(): Notification = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_ghost)
        .setContentTitle(tr("Ghost Ball on", "Ghost Ball on hai", "Ghost Ball चालू है"))
        .setContentText(tr("Tap the line at the screen edge", "Screen ke kinare wali line pe tap karo", "स्क्रीन के किनारे वाली लाइन पर टैप करें"))
        .setPriority(NotificationCompat.PRIORITY_MIN)
        .setOngoing(true)
        .setShowWhen(false)
        .setContentIntent(PendingIntent.getActivity(this, 31, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        .build()

    // ------------------------------------------------------------------ windows
    private fun screen(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            return b.width() to b.height()
        }
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(dm)
        return dm.widthPixels to dm.heightPixels
    }

    private fun overlayParams(w: Int, h: Int, touchable: Boolean, fullDisplay: Boolean = false): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            if (fullDisplay && Build.VERSION.SDK_INT >= 30) {
                // v2.9.20: the copy covers the real display exactly — status/nav bar insets must not push it down
                setFitInsetsTypes(0); setFitInsetsSides(0); isFitInsetsIgnoringVisibility = true
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                x = 0; y = 0
            }
            title = "GhostBall"
        }
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density

    private fun collapsedParams(p: WindowManager.LayoutParams) {
        val (sw, sh) = screen()
        p.width = dp(GhostBallLogic.LINE_TOUCH_W_DP).roundToInt(); p.height = dp(GhostBallLogic.LINE_TOUCH_H_DP).roundToInt()
        p.x = if (state.side == GbSide.RIGHT) sw - p.width else 0
        p.y = (state.yFraction * sh - p.height / 2f).roundToInt().coerceIn(0, max(0, sh - p.height))
    }

    private fun ensureWindows() {
        if (handleView == null) {
            val v = GhostBallView(this, this)
            val p = overlayParams(0, 0, touchable = true).also { collapsedParams(it) }
            if (!safeAdd(v, p)) return
            handleView = v; handleParams = p
        }
        applyLayer()
    }

    /** Adds an overlay window; if Android refuses (permission revoked), Ghost Ball turns itself off cleanly. */
    private fun safeAdd(v: View, p: WindowManager.LayoutParams): Boolean = try {
        wm.addView(v, p); true
    } catch (t: Throwable) {
        main.post { shutDown(disable = true) }; false
    }

    private fun safeUpdate(v: View?, p: WindowManager.LayoutParams?) {
        if (v == null || p == null || !v.isAttachedToWindow) return
        try { wm.updateViewLayout(v, p) } catch (t: Throwable) { main.post { shutDown(disable = !Settings.canDrawOverlays(this)) } }
    }

    private fun safeRemove(v: View?) { if (v != null) runCatching { wm.removeViewImmediate(v) } }

    /** Keep the line / wheel above the effect layer (re-adding puts a window on top). */
    private fun raiseHandle() {
        val v = handleView ?: return; val p = handleParams ?: return
        safeRemove(v)
        if (!safeAdd(v, p)) handleView = null
    }

    // ------------------------------------------------------------------ effect layer
    /** Show what the current effect needs: the copy layer when running, else nothing (v2.9.20: no colour layer). */
    private fun applyLayer() {
        val e = state.effect
        when (flow.layer(GhostBallLogic.isNeutral(e), copyRunning)) {
            GbLayerMode.NONE -> {
                // v2.9.20 (Kanha 4:42 PM): ORIGINAL keeps the capture (so Android's prompt doesn't come again) but draws
                // and processes nothing — the GL loop only drops incoming frames. Turning Ghost Ball off releases it.
                if (copyRunning && GhostBallLogic.captureOnChange(neutral = true, ghostBallOn = true) == GbCaptureAction.KEEP_PAUSED) {
                    renderer?.let { it.sampleEveryMs = 0L; it.sampleOnce = false; it.paused = true; it.requestDraw() }
                } else {
                    stopCopy()
                }
                GhostBallState.setLayer(GhostBallState.Layer.NONE)
            }
            GbLayerMode.COPY -> {
                // the same uniforms Ghost Player's SmartAdjustGlEffect gets (GpuUniforms.of), drawn on the live copy
                renderer?.uniforms?.set(GpuUniforms.of(e.effective(), compare = false))
                renderer?.paused = false
                updateGradeTarget(); renderer?.requestDraw()
                GhostBallState.setLayer(GhostBallState.Layer.COPY)
            }
            // v2.9.20 (Kanha 5:07 PM): the copy layer not running (prompt open, refused, "Entire screen", sharing stopped,
            // Android 13 and older): draw NOTHING — the colour-sheet fallback is gone on every Android version
            GbLayerMode.WAIT -> GhostBallState.setLayer(GhostBallState.Layer.NONE)
        }
    }


    private fun maxObscuring(): Float =
        if (Build.VERSION.SDK_INT >= 31) runCatching { getSystemService(InputManager::class.java).maximumObscuringOpacityForTouch }.getOrDefault(GhostBallLogic.MAX_OVERLAY_ALPHA)
            .coerceAtMost(GhostBallLogic.MAX_OVERLAY_ALPHA)
        else GhostBallLogic.MAX_OVERLAY_ALPHA

    // ------------------------------------------------------------------ copy layer
    /** Copy layer needs Android 14+ (its "A single app" capture keeps our own overlay out of the copy). */
    private fun copySupported() = Build.VERSION.SDK_INT >= 34

    private fun askCaptureConsent() {
        if (!copySupported() || copyRunning) return
        main.removeCallbacks(consentTimeout); main.postDelayed(consentTimeout, CONSENT_TIMEOUT_MS)
        handleView?.close(immediate = true)   // the system prompt must not be under our full-screen wheel
        if (!pickerHintShown) {
            pickerHintShown = true   // once per Ghost Ball session
            runCatching {
                Toast.makeText(this, tr("Pick the first app at the top (the one open now)", "Upar wali pehli app (jo abhi khuli hai) chuno",
                    "ऊपर वाली पहली ऐप (जो अभी खुली है) चुनें"), Toast.LENGTH_LONG).show()
            }
        }
        try {
            startActivity(Intent(this, GhostBallCaptureActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        } catch (t: Throwable) {
            // no prompt possible → nothing on screen
            main.removeCallbacks(consentTimeout); onCopyRefused(toast = false)
        }
    }

    /**
     * v2.9.20: the copy layer couldn't start (prompt cancelled, "Entire screen", capture failed): the screen goes back to
     * normal at once (no colour layer, no dim), one message at most, and the prompt comes back only with a later pick.
     */
    /** v2.9.20: is one of Ghost Drive's own screens visible? (then the prompt isn't opened from here) */
    private fun ghostDriveOnScreen(): Boolean = runCatching {
        getSystemService(android.app.ActivityManager::class.java).appTasks.any { t ->
            val info = t.taskInfo
            Build.VERSION.SDK_INT >= 34 && info.isVisible && info.baseActivity?.className != GhostBallCaptureActivity::class.java.name
        }
    }.getOrDefault(false)

    private var pickerHintShown = false

    /** v2.9.20 self-check (no logs): no frame within 2 s of sharing → release, draw nothing, one message. */
    private val noFrameCheck = Runnable {
        if (copyRunning && (renderer?.framesIn ?: 0L) == 0L) { stopCopy(); onCopyRefused(toast = true, kind = MSG_NEED_SHARE) }
    }

    private fun onCopyRefused(toast: Boolean, entireScreen: Boolean = false, kind: Int = if (entireScreen) MSG_ENTIRE else MSG_CANCEL) {
        main.removeCallbacks(consentTimeout)
        val show = flow.onRefused(toast)
        applyLayer()
        if (show) showMessage(kind)
    }

    private fun showMessage(kind: Int) {
        run {
            runCatching {
                val msg = if (kind == MSG_SHARE_FIRST) tr(
                    "Tap Share first",
                    "Pehle Share dabao",
                    "पहले Share दबाएँ")
                else if (kind == MSG_OPEN_APP_FIRST) tr(
                    "Open the app you want the effect on, then tap Share",
                    "Pehle wo app kholo jispe effect chahiye, phir Share dabao",
                    "पहले वो ऐप खोलें जिस पर इफ़ेक्ट चाहिए, फिर Share दबाएँ")
                else if (kind == MSG_NEED_SHARE) tr(
                    "The effect needs screen sharing — choose 'Share one app'.",
                    "Effect ke liye screen share chahiye — 'Share one app' chuno",
                    "इफ़ेक्ट के लिए स्क्रीन शेयर चाहिए — 'Share one app' चुनें")
                else if (kind == MSG_ENTIRE) tr(
                    "Ghost Ball: choose 'Share one app' — the effect can't work with 'Entire screen'.",
                    "Ghost Ball: 'Share one app' chuno, 'Entire screen' se effect nahi chal sakta",
                    "Ghost Ball: 'Share one app' चुनें, 'Entire screen' से इफ़ेक्ट नहीं चल सकता")
                else tr(
                    "Ghost Ball: keep 'Share one app' in the popup → Next → pick the app you want the effect on.",
                    "Ghost Ball: popup mein 'Share one app' rehne do → Next → jis app pe effect chahiye wo chuno",
                    "Ghost Ball: पॉपअप में 'Share one app' रहने दें → Next → जिस ऐप पर इफ़ेक्ट चाहिए उसे चुनें")
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun startCopy(code: Int, data: Intent) {
        if (!copySupported()) { applyLayer(); return }
        // v2.9.20: consent given → start the capture even if ORIGINAL was picked meanwhile (kept paused, no second prompt)
        stopCopy()
        if (!goForeground(withProjection = true)) { onCopyRefused(toast = false); return }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val mp = try { mpm.getMediaProjection(code, data) } catch (t: Throwable) { null }
        if (mp == null) { goForeground(false); onCopyRefused(toast = false); return }
        projection = mp
        mp.registerCallback(projectionCallback, main)
        val (sw, sh) = screen()
        val cap = capSize(sw, sh); capW = cap.first; capH = cap.second
        val tv = TextureView(this).apply { isOpaque = false }
        val p = overlayParams(sw, sh, touchable = false, fullDisplay = true)
        p.alpha = maxObscuring()
        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                val r = GhostBallCopyRenderer(st, w, h, capW, capH, rendererListener)
                r.uniforms.set(GpuUniforms.of(state.effect.effective(), compare = false))
                r.paused = GhostBallLogic.isNeutral(state.effect)
                r.markerRight = state.side != GbSide.RIGHT
                r.windowAlpha = p.alpha
                r.lite = lite   // v2.9.21: 30 fps cap + the slow-phone watch
                if (lite && !prefs.slowWarned) r.slowWatch = GbSlowFrameWatch()
                if (contentW > 0) { r.contentW = contentW; r.contentH = contentH }
                renderer = r; r.start()
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) { renderer?.resize(w, h) }
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { renderer?.release(); renderer = null; return false }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        if (!safeAdd(tv, p)) { stopCopy(); return }
        copyView = tv
        copyRunning = true
        raiseHandle()
        applyLayer()   // COPY when an effect is on; ORIGINAL meanwhile → kept paused
    }

    private fun capSize(w: Int, h: Int): Pair<Int, Int> {
        val short = min(w, h)
        val full = if (short <= 1080) (w / 2 * 2) to (h / 2 * 2) else {
            val k = 1080.0 / short
            ((w * k / 2).roundToInt() * 2) to ((h * k / 2).roundToInt() * 2)
        }
        // v2.9.21 lite mode: half resolution
        return GbLite.captureSize(full.first, full.second, lite).let { it[0] to it[1] }
    }

    /** v2.9.21: Android's low-RAM flag, total RAM under 3 GB, or OpenGL ES below 3.0. */
    private fun lowEndPhone(): Boolean = runCatching {
        val am = getSystemService(android.app.ActivityManager::class.java)
        val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        GbLite.isLowEnd(am.isLowRamDevice, mi.totalMem, am.deviceConfigurationInfo.reqGlEsVersion)
    }.getOrDefault(false)

    /** v2.9.21: the lite copy is still too slow → one message, once (never again on this phone). */
    private fun onSlowPhone() {
        if (prefs.slowWarned) return
        prefs.slowWarned = true
        runCatching {
            Toast.makeText(this, tr("This phone is a bit slow, the effect will run lighter", "Ye phone thoda slow hai, effect halka chalega",
                "ये फ़ोन थोड़ा धीमा है, इफ़ेक्ट हल्का चलेगा"), Toast.LENGTH_LONG).show()
        }
    }

    private val rendererListener = object : GhostBallCopyRenderer.Listener {
        override fun onInputSurface(surface: Surface) {
            main.post {
                val mp = projection ?: return@post
                main.removeCallbacks(noFrameCheck); main.postDelayed(noFrameCheck, GhostBallLogic.FIRST_FRAME_MS)
                virtualDisplay = try {
                    mp.createVirtualDisplay("GhostBall", capW, capH, resources.displayMetrics.densityDpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null)
                } catch (t: Throwable) { null }
                if (virtualDisplay == null) { stopCopy(); onCopyRefused(toast = false) }
            }
        }
        override fun onFeedbackDetected() {
            // "Entire screen" was chosen: the copy would copy itself → stop, nothing on screen, one clear message
            main.post { stopCopy(); onCopyRefused(toast = true, entireScreen = true) }
        }
        override fun onAnalysisSample(sample: FrameSample) {
            val e = state.effect
            if (e.aiMode == AiMode.OFF) return
            analysis.execute {
                val stats = runCatching { AutoGrade.analyze(sample) }.getOrNull() ?: return@execute
                val fresh = AutoGrade.lookFor(stats, e.hdBoost, min(capW, capH), GradeQuality.FULL)
                if (e.aiMode == AiMode.SAME) {
                    gradeBase = fresh
                    main.post { renderer?.sampleEveryMs = 0L; pushGrade(AutoGrade.TAU_CUT_MS) }
                } else {
                    val first = sceneGrade.target == null
                    val r = sceneGrade.feed(stats.signature, stats.meanLuma, stats.p99, fresh, android.os.SystemClock.elapsedRealtime())
                    if (r.changed && r.target != null) {
                        gradeBase = r.target
                        main.post { pushGrade(if (first) AutoGrade.TAU_CUT_MS else SceneGradeStabilizer.TAU_MS) }
                    }
                }
            }
        }
        override fun onRendererFailed(t: Throwable) { main.post { stopCopy(); onCopyRefused(toast = false) } }
        override fun onSlowFrames() { main.post { onSlowPhone() } }
    }

    /** AI Enhance / Auto: ask the renderer for samples (Ghost Player's timing) and push the scaled look. */
    private fun updateGradeTarget() {
        val r = renderer ?: return
        val e = state.effect
        when (e.aiMode) {
            AiMode.OFF -> { gradeBase = null; sceneGrade.reset(); r.sampleEveryMs = 0L; r.grade = GradeLook.IDENTITY }
            AiMode.SAME -> { if (gradeBase == null) { r.sampleOnce = true } ; pushGrade(AutoGrade.TAU_SLIDER_MS) }
            AiMode.PER_SCENE -> { r.sampleEveryMs = SceneGradeStabilizer.TICK_MS; pushGrade(AutoGrade.TAU_SLIDER_MS) }
        }
    }

    private fun pushGrade(tau: Long) {
        val r = renderer ?: return
        val base = gradeBase
        val e = state.effect
        r.gradeTauMs = tau
        r.grade = if (e.aiMode == AiMode.OFF || base == null) GradeLook.IDENTITY else AutoGrade.scale(base, e.aiIntensity)
        r.requestDraw()
    }

    private val projectionCallback = object : MediaProjection.Callback() {
        // sharing ended by Android / the user: the next effect change asks again (nothing shown meanwhile)
        override fun onStop() { main.post { if (copyRunning) { stopCopy(); applyLayer() } } }
        // v2.9.20: the chosen app left the screen → the copy hides at once (never a stale frame over another app)
        override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
            renderer?.contentVisible = isVisible; renderer?.requestDraw()
        }
        // v2.9.20: the captured content's real size → capture buffer of the same shape (no black bars, no stretch)
        override fun onCapturedContentResize(width: Int, height: Int) {
            main.post {
                if (!copyRunning || width <= 0 || height <= 0) return@post
                contentW = width; contentH = height
                val cap = GbCopyPlacement.captureSize(width, height).let { GbLite.captureSize(it[0], it[1], lite) }
                if (cap[0] != capW || cap[1] != capH) {
                    capW = cap[0]; capH = cap[1]
                    renderer?.resizeCapture(capW, capH)
                    runCatching { virtualDisplay?.resize(capW, capH, resources.displayMetrics.densityDpi) }
                }
                renderer?.let { it.contentW = width; it.contentH = height; it.requestDraw() }
            }
        }
    }

    private fun stopCopy() {
        main.removeCallbacks(noFrameCheck)
        val wasRunning = copyRunning || projection != null
        copyRunning = false
        contentW = 0; contentH = 0
        runCatching { virtualDisplay?.release() }; virtualDisplay = null
        projection?.let { mp -> runCatching { mp.unregisterCallback(projectionCallback) }; runCatching { mp.stop() } }
        projection = null
        renderer?.release(); renderer = null
        safeRemove(copyView); copyView = null
        gradeBase = null; sceneGrade.reset()
        if (wasRunning) goForeground(withProjection = false)
    }

    // ------------------------------------------------------------------ GhostBallView.Host
    override fun onSettings(s: GbSettings, persist: Boolean) {
        state = s
        if (persist) prefs.save(s)
        applyLayer()
        // v2.9.21 (Kanha 6:31 PM Nov 4): a Filter / Adjust pick NEVER opens Android's share prompt — only the Share tab
        // does (requestShare). With no capture live the value is just set and remembered, and the first time the wheel
        // says "Pehle Share dabao" (one message per Ghost Ball session, not repeated). Once live, effects apply live.
        val neutralNow = GhostBallLogic.isNeutral(s.effect)
        if (flow.onEffect(neutralNow, finalPick = persist, copyRunning = copyRunning)) showMessage(MSG_SHARE_FIRST)
    }

    override fun requestExpanded() {
        if (!Settings.canDrawOverlays(this)) { shutDown(disable = true); return }
        val v = handleView ?: return; val p = handleParams ?: return
        p.x = 0; p.y = 0
        p.width = WindowManager.LayoutParams.MATCH_PARENT; p.height = WindowManager.LayoutParams.MATCH_PARENT
        safeUpdate(v, p)
        v.setExpandedWindow(true)
        v.open()
    }

    override fun requestCollapsed() {
        val v = handleView ?: return; val p = handleParams ?: return
        collapsedParams(p)
        v.setExpandedWindow(false)
        safeUpdate(v, p)
    }

    override fun dragAlongEdge(rawY: Float) {
        val (_, sh) = screen()
        state = state.copy(yFraction = GhostBallLogic.yFraction(rawY, sh.toFloat()))
        handleParams?.let { collapsedParams(it); safeUpdate(handleView, it) }
    }

    override fun dragFree(rawX: Float, rawY: Float) {
        val p = handleParams ?: return
        val (sw, sh) = screen()
        p.x = (rawX - p.width / 2f).roundToInt().coerceIn(0, max(0, sw - p.width))
        p.y = (rawY - p.height / 2f).roundToInt().coerceIn(0, max(0, sh - p.height))
        safeUpdate(handleView, p)
    }

    override fun dragEnd(rawX: Float, rawY: Float, free: Boolean) {
        val (sw, sh) = screen()
        val side = if (free) GhostBallLogic.snapSide(rawX, sw.toFloat()) else state.side
        state = state.copy(side = side, yFraction = GhostBallLogic.yFraction(rawY, sh.toFloat()))
        prefs.save(state)
        handleParams?.let { collapsedParams(it); safeUpdate(handleView, it) }
        handleView?.invalidate()
        renderer?.markerRight = state.side != GbSide.RIGHT   // the self-capture marker stays away from the line
    }

    override fun copyLayerSupported(): Boolean = copySupported()
    override fun copyLayerRunning(): Boolean = copyRunning
    override fun copyLive(): Boolean = copyRunning && GhostBallLogic.isLive(renderer?.lastFrameMs ?: 0L, SystemClock.uptimeMillis())

    /**
     * v2.9.21 the wheel's "Share" tab — the ONLY thing that opens Android's "Share one app" prompt (same capture flow as
     * 2.9.20: Android 14+ user-choice, asked from the app on screen so it is the first card). Already live → nothing.
     */
    override fun requestShare() {
        if (!copySupported() || copyRunning) return
        if (ghostDriveOnScreen()) { showMessage(MSG_OPEN_APP_FIRST); return }
        if (flow.onShare(copyRunning)) askCaptureConsent()
    }

    /** v2.9.20 "Dusri app pe lagao": end the current copy, then Android's prompt once more (from the app on screen). */
    override fun useOnAnotherApp() {
        if (!copyRunning || ghostDriveOnScreen()) return
        stopCopy()
        if (flow.onAnotherApp()) askCaptureConsent() else applyLayer()
    }

    override fun turnOff() { shutDown(disable = true) }

    // ------------------------------------------------------------------ lifecycle
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        handleView?.close(immediate = true)
        handleParams?.let { collapsedParams(it); safeUpdate(handleView, it) }
        copyView?.let { v -> (v.layoutParams as? WindowManager.LayoutParams)?.let { lp -> val (w, h) = screen(); lp.width = w; lp.height = h; safeUpdate(v, lp) } }
        if (copyRunning && contentW <= 0) {
            val (sw, sh) = screen()
            val cap = capSize(sw, sh)
            if (cap.first != capW || cap.second != capH) {
                capW = cap.first; capH = cap.second
                renderer?.resizeCapture(capW, capH)
                runCatching { virtualDisplay?.resize(capW, capH, resources.displayMetrics.densityDpi) }
            }
        }
    }

    /** Removes every window, stops capture, the notification and the service. [disable] = the switch shows OFF. */
    private fun shutDown(disable: Boolean) {
        if (disable) { state = state.copy(enabled = false); prefs.enabled = false }
        main.removeCallbacks(consentTimeout)
        // Ghost Ball off → the capture ends (GhostBallLogic.captureOnChange(ghostBallOn = false) == RELEASE)
        stopCopy()
        safeRemove(handleView); handleView = null; handleParams = null
        GhostBallState.setRunning(false)
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacks(consentTimeout); main.removeCallbacks(noFrameCheck)
        stopCopy(); safeRemove(handleView); handleView = null
        analysis.shutdownNow()
        GhostBallState.setRunning(false)
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "ghost_ball"
        private const val MSG_CANCEL = 0
        private const val MSG_ENTIRE = 1
        private const val MSG_NEED_SHARE = 2
        private const val MSG_SHARE_FIRST = 3
        private const val MSG_OPEN_APP_FIRST = 4
        private const val NOTIF_ID = 4471
        private const val RESTART_ID = 4472
        const val ACTION_START = com.ghostsensei.drive.BuildConfig.APPLICATION_ID + ".ghostball.START"
        const val ACTION_STOP = com.ghostsensei.drive.BuildConfig.APPLICATION_ID + ".ghostball.STOP"
        const val ACTION_PROJECTION = com.ghostsensei.drive.BuildConfig.APPLICATION_ID + ".ghostball.PROJECTION"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        /** v2.9.20: no answer from Android's share prompt in this time → treat as "no" (nothing drawn). */
        private const val CONSENT_TIMEOUT_MS = 90_000L

        fun ensureChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Ghost Ball", NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
            }
        }

        /** Start (Settings switch ON, boot, app update). Returns false if Android refused. */
        fun start(ctx: Context): Boolean {
            // v2.9.21: never on Android 13 and older (Ghost Ball needs Android 14+)
            if (!GbSupport.supported(Build.VERSION.SDK_INT)) return false
            if (!Settings.canDrawOverlays(ctx)) return false
            return try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, GhostBallService::class.java).setAction(ACTION_START)); true
            } catch (t: Throwable) { postRestartNotification(ctx); false }
        }

        /** Settings switch OFF. */
        fun stop(ctx: Context) {
            GhostBallPrefs(ctx).enabled = false
            if (GhostBallState.running.value) runCatching { ctx.startService(Intent(ctx, GhostBallService::class.java).setAction(ACTION_STOP)) }
            ctx.stopService(Intent(ctx, GhostBallService::class.java))
            GhostBallState.setRunning(false)
            ctx.getSystemService(NotificationManager::class.java)?.cancel(RESTART_ID)
        }

        /** Android didn't let Ghost Ball start by itself: a small "tap to turn it back on" notification. */
        @SuppressLint("MissingPermission")
        fun postRestartNotification(ctx: Context) {
            runCatching {
                ensureChannel(ctx)
                val pi = PendingIntent.getActivity(ctx, 32, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                val n = NotificationCompat.Builder(ctx, CHANNEL)
                    .setSmallIcon(R.drawable.ic_stat_ghost)
                    .setContentTitle(tr("Tap to turn Ghost Ball back on", "Ghost Ball wapas on karne ke liye tap karo", "Ghost Ball फिर से चालू करने के लिए टैप करें"))
                    .setAutoCancel(true).setContentIntent(pi).build()
                if (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                    ctx.getSystemService(NotificationManager::class.java)?.notify(RESTART_ID, n)
            }
        }
    }
}

/** tr() that also works when the service starts cold (after a reboot). */
private fun tr(en: String, hing: String, hi: String): String = runCatching { com.ghostsensei.drive.ai.tr(en, hing, hi) }.getOrDefault(en)
