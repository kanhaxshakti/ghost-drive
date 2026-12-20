package com.ghostsensei.drive.ghostball

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import com.ghostsensei.drive.player.adjust.AutoGrade
import com.ghostsensei.drive.player.adjust.FrameSample
import com.ghostsensei.drive.player.adjust.GpuUniforms
import com.ghostsensei.drive.player.adjust.GradeLook
import com.ghostsensei.drive.player.adjust.GradeQuality
import com.ghostsensei.drive.player.adjust.GradeSmoother
import com.ghostsensei.drive.player.adjust.gradeBlurStepPx
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicReference

/**
 * v2.9.19 Ghost Ball COPY LAYER renderer (GPU only). The screen capture arrives in an external texture, goes through
 * Ghost Player's own shaders ([GhostBallShaders], copied verbatim) and is drawn into the overlay's TextureView.
 *
 * Privacy (Kanha 3:07 PM): frames stay in GPU memory. Nothing is saved, logged, sent or screenshotted. The only CPU
 * reads are: 1 pixel per frame for a few frames at start (feedback guard), an 8×8 average every ~second (to hide the
 * layer on a black/protected screen), and — only while AI Enhance / Auto is on — Ghost Player's own 96×54 + 64×64
 * analysis sample, kept in memory for the grade maths and dropped.
 */
class GhostBallCopyRenderer(
    private val output: SurfaceTexture,
    private var outW: Int,
    private var outH: Int,
    private var capW: Int,
    private var capH: Int,
    private val listener: Listener,
) {
    interface Listener {
        /** GL thread: the surface the VirtualDisplay should draw into. */
        fun onInputSurface(surface: Surface)
        /** GL thread: the capture contains our own overlay ("Entire screen" chosen) → stop the copy. */
        fun onFeedbackDetected()
        /** GL thread: a sample for AI Enhance / Auto (Ghost Player's FrameSample format). */
        fun onAnalysisSample(sample: FrameSample)
        /** GL thread: GL could not start on this phone. */
        fun onRendererFailed(t: Throwable)
        /** v2.9.21 GL thread: lite mode and every frame took > 50 ms for 3 s straight (fires at most once). */
        fun onSlowFrames() {}
    }

    val uniforms = AtomicReference(GpuUniforms.NEUTRAL)
    /** The grade target (AI Enhance) + easing time, set from the service. */
    @Volatile var grade: GradeLook = GradeLook.IDENTITY
    @Volatile var gradeTauMs: Long = AutoGrade.TAU_CUT_MS
    /** Ask for an analysis sample: 0 = none, else every N ms. */
    @Volatile var sampleEveryMs: Long = 0L
    @Volatile var sampleOnce: Boolean = false
    /** False while the captured app is not on screen (projection callback) → draw nothing. */
    @Volatile var contentVisible: Boolean = true
    /** v2.9.20: ORIGINAL picked but the capture is kept (no second Android prompt): incoming frames are dropped, nothing drawn. */
    @Volatile var paused: Boolean = false
    private var pausedCleared = false
    /** v2.9.20: the captured content's size (onCapturedContentResize). Unknown (0) → nothing is drawn. */
    @Volatile var contentW: Int = 0
    @Volatile var contentH: Int = 0
    /** v2.9.20: the self-capture marker sits on this edge (the one away from the line). */
    @Volatile var markerRight: Boolean = true
    /** v2.9.20: the copy window's opacity (Android's touch limit, 0.8); the last pass pre-mixes for it → 100 % look. */
    @Volatile var windowAlpha: Float = 1f
    private var texE = 0; private var fboE = 0; private var progComp = 0
    /** v2.9.20: frames really arriving from the capture (for "● Live" and the 2 s self-check). */
    @Volatile var framesIn: Long = 0L; private set
    @Volatile var lastFrameMs: Long = 0L; private set
    /** After the chosen app was hidden: draw again only from a fresh frame (never a stale picture over another app). */
    private var needFresh = false
    private val selfGuard = GbSelfCaptureGuard()
    private var framesSinceStart = 0
    private var lastSelfCheckMs = 0L
    private var markerOrigin: IntArray? = null
    private val markerBuf = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
    /** v2.9.21 lite mode (low-end phone, set before [start]): at most 30 fps (capture is already half size). */
    @Volatile var lite: Boolean = false
    /** v2.9.21: render-time watch for the one "slow phone" message (lite mode only; null = off). */
    @Volatile var slowWatch: GbSlowFrameWatch? = null
    private var lastDrawMs = 0L
    private var renderedFull = false
    private var deferredPending = false
    private val deferredDraw = Runnable { deferredPending = false; if (!released) timedDraw(newFrame = false) }

    private val thread = HandlerThread("ghost-ball-gl").also { it.start() }
    private val gl = Handler(thread.looper)
    private var egl: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var ctx: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var oesTex = 0
    private var input: SurfaceTexture? = null
    private var inputSurface: Surface? = null
    private var texA = 0; private var fboA = 0
    private var texB = 0; private var fboB = 0
    private var texWide = 0; private var fboWide = 0
    private var texCrop = 0; private var fboCrop = 0
    private var texTiny = 0; private var fboTiny = 0
    private var progOes = 0; private var progAdjust = 0; private var progPrep = 0; private var progCopy = 0
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(4 * 4 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(floatArrayOf(-1f, -1f, 0f, 1f, 1f, -1f, 0f, 1f, -1f, 1f, 0f, 1f, 1f, 1f, 0f, 1f)); position(0)
    }
    private val st = FloatArray(16)
    private val px = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
    private val tinyBuf = ByteBuffer.allocateDirect(TINY * TINY * 4).order(ByteOrder.nativeOrder())
    private val wideBuf = ByteBuffer.allocateDirect(AutoGrade.WIDE_W * AutoGrade.WIDE_H * 4).order(ByteOrder.nativeOrder())
    private val cropBuf = ByteBuffer.allocateDirect(AutoGrade.CROP * AutoGrade.CROP * 4).order(ByteOrder.nativeOrder())

    private val probe = GbFeedbackProbe()
    private var markerDrawn = false
    private var shown = GradeLook.IDENTITY
    private var lastNs = 0L
    private var lastSampleMs = 0L
    private var lastBlackCheckMs = 0L
    private var black = false
    private var released = false
    private var seq = 0L

    fun start() { gl.post { runCatching { setUp() }.onFailure { listener.onRendererFailed(it) } } }

    fun resize(w: Int, h: Int) { gl.post { outW = w; outH = h; requestDraw() } }

    /** Rotation: new capture size (the VirtualDisplay is resized to the same). */
    fun resizeCapture(w: Int, h: Int) {
        gl.post {
            if (released || egl == EGL14.EGL_NO_DISPLAY) return@post
            capW = w; capH = h
            runCatching {
                GLES20.glDeleteTextures(3, intArrayOf(texA, texB, texE), 0)
                GLES20.glDeleteFramebuffers(3, intArrayOf(fboA, fboB, fboE), 0)
                fbo(capW, capH).let { texA = it[0]; fboA = it[1] }
                fbo(capW, capH).let { texB = it[0]; fboB = it[1] }
                fbo(capW, capH).let { texE = it[0]; fboE = it[1] }
                input?.setDefaultBufferSize(capW, capH)
            }
        }
    }

    /** Draw again now (values changed while the picture is still). */
    fun requestDraw() { gl.post { if (!released) timedDraw(newFrame = false) } }

    fun release() {
        gl.post {
            released = true
            runCatching { tearDown() }
            thread.quitSafely()
        }
    }

    private fun setUp() {
        egl = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val ver = IntArray(2)
        check(EGL14.eglInitialize(egl, ver, 0, ver, 1)) { "eglInitialize" }
        val attrs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_NONE,
        )
        val cfgs = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        check(EGL14.eglChooseConfig(egl, attrs, 0, cfgs, 0, 1, n, 0) && n[0] > 0) { "eglChooseConfig" }
        ctx = EGL14.eglCreateContext(egl, cfgs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(ctx != EGL14.EGL_NO_CONTEXT) { "eglCreateContext" }
        eglSurface = EGL14.eglCreateWindowSurface(egl, cfgs[0], output, intArrayOf(EGL14.EGL_NONE), 0)
        check(eglSurface != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface" }
        check(EGL14.eglMakeCurrent(egl, eglSurface, eglSurface, ctx)) { "eglMakeCurrent" }

        progOes = program(GhostBallShaders.OES_VERTEX, GhostBallShaders.OES_FRAGMENT)
        progAdjust = program(GhostBallShaders.ADJUST_VERTEX, GhostBallShaders.ADJUST_FRAGMENT)
        progPrep = program(GhostBallShaders.ADJUST_VERTEX, GhostBallShaders.PREP_FRAGMENT)
        progCopy = program(GhostBallShaders.COPY_VERTEX, GhostBallShaders.COPY_FRAGMENT)
        progComp = program(GhostBallShaders.COMP_VERTEX, GhostBallShaders.COMP_FRAGMENT)

        val t = IntArray(1); GLES20.glGenTextures(1, t, 0); oesTex = t[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        fbo(capW, capH).let { texA = it[0]; fboA = it[1] }
        fbo(capW, capH).let { texB = it[0]; fboB = it[1] }
        fbo(capW, capH).let { texE = it[0]; fboE = it[1] }
        fbo(AutoGrade.WIDE_W, AutoGrade.WIDE_H).let { texWide = it[0]; fboWide = it[1] }
        fbo(AutoGrade.CROP, AutoGrade.CROP).let { texCrop = it[0]; fboCrop = it[1] }
        fbo(TINY, TINY).let { texTiny = it[0]; fboTiny = it[1] }

        val inp = SurfaceTexture(oesTex)
        inp.setDefaultBufferSize(capW, capH)
        inp.setOnFrameAvailableListener({ if (!released) onFrameIn() }, gl)
        input = inp
        val s = Surface(inp)
        inputSurface = s
        // first frame: transparent (nothing captured yet)
        GLES20.glClearColor(0f, 0f, 0f, 0f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT); EGL14.eglSwapBuffers(egl, eglSurface)
        listener.onInputSurface(s)
    }

    /**
     * v2.9.21: a new captured frame. Normal phones draw every frame (as in 2.9.20). Lite mode draws at most 30 per second:
     * a frame that comes too soon is only latched (the capture keeps flowing) and drawn at the next 30 fps slot.
     */
    private fun onFrameIn() {
        val now = SystemClock.uptimeMillis()
        if (GbLite.drawNow(lite, now, lastDrawMs)) {
            if (deferredPending) { gl.removeCallbacks(deferredDraw); deferredPending = false }
            timedDraw(newFrame = true)
            return
        }
        val inp = input ?: return
        runCatching { inp.updateTexImage(); inp.getTransformMatrix(st) }
        framesIn++; lastFrameMs = now
        if (!deferredPending) {
            deferredPending = true
            gl.postDelayed(deferredDraw, (GbLite.FRAME_SLOT_MS - (now - lastDrawMs)).coerceIn(1L, GbLite.FRAME_SLOT_MS))
        }
    }

    /** v2.9.21: [draw] + how long a full frame took (lite mode: the slow-phone watch). */
    private fun timedDraw(newFrame: Boolean) {
        val t0 = SystemClock.uptimeMillis()
        renderedFull = false
        draw(newFrame)
        if (!renderedFull) return
        lastDrawMs = t0
        val w = slowWatch
        if (lite && w != null) {
            val t1 = SystemClock.uptimeMillis()
            if (w.onFrame(t1 - t0, t1)) listener.onSlowFrames()
        }
    }

    private fun draw(newFrame: Boolean) {
        val inp = input ?: return
        if (newFrame) { framesIn++; lastFrameMs = SystemClock.uptimeMillis() }
        try {
            // v2.9.20: chosen app not on screen → nothing at all; when it's back, wait for its next real frame
            if (!contentVisible) {
                if (newFrame) inp.updateTexImage()
                if (!needFresh) { clearAndSwap(); needFresh = true }
                framesSinceStart = 0
                return
            }
            if (needFresh) { if (!newFrame) return; needFresh = false }
            if (paused) {
                // keep the capture's buffer queue moving, but process nothing (no copy, no reads, no shader)
                if (newFrame) inp.updateTexImage()
                if (!pausedCleared) { clearAndSwap(); pausedCleared = true }
                framesSinceStart = 0   // drawing again later → check the first frames again
                return
            }
            pausedCleared = false
            if (newFrame) { inp.updateTexImage(); inp.getTransformMatrix(st) } else if (seq == 0L && !newFrame) return
            if (newFrame) seq++
            // 1) captured screen → texA (plain copy)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboA)
            GLES20.glViewport(0, 0, capW, capH)
            GLES20.glUseProgram(progOes)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(progOes, "uTexSampler"), 0)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(progOes, "uStMatrix"), 1, false, st, 0)
            drawQuad(progOes)

            // feedback guard: does the capture show the marker we drew last frame?
            if (newFrame && !probe.decided && markerDrawn) {
                px.clear()
                GLES20.glReadPixels(capW / 2, capH / 2, 1, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px)
                px.rewind()
                val r = px.get().toInt() and 0xFF; val g = px.get().toInt() and 0xFF; val b = px.get().toInt() and 0xFF
                probe.observe(r, g, b)
                if (probe.decided && probe.feedback) {
                    clearAndSwap(); listener.onFeedbackDetected(); return
                }
            }
            // v2.9.20 self-capture guard (no phone-maker callback needed): is our own edge marker inside the capture?
            if (newFrame) {
                val mo = markerOrigin
                val t = SystemClock.uptimeMillis()
                if (mo != null && GbSelfCapture.shouldCheck(framesSinceStart, t - lastSelfCheckMs, selfGuard.confirming)) {
                    lastSelfCheckMs = t
                    if (selfGuard.onRead(GbSelfCapture.matches(readMarker(mo)))) {
                        clearAndSwap(); listener.onFeedbackDetected(); return
                    }
                }
                framesSinceStart++
            }
            val now = SystemClock.uptimeMillis()
            if (newFrame && now - lastBlackCheckMs > 900) { lastBlackCheckMs = now; black = isBlack() }
            if (newFrame && (sampleOnce || (sampleEveryMs > 0 && now - lastSampleMs >= sampleEveryMs))) {
                lastSampleMs = now; sampleOnce = false; sample()
            }

            // v2.9.20: content size unknown yet → draw nothing (no stretched / shifted picture, no black bars)
            if (!contentVisible || black || contentW <= 0 || contentH <= 0) { clearAndSwap(); return }

            // 2) Ghost Player: AI Enhance prep pass (only when its grade is on) + the Smart Adjust pass
            val u = uniforms.get()
            val nowNs = System.nanoTime()
            val dtMs = if (lastNs == 0L) Long.MAX_VALUE else (nowNs - lastNs) / 1_000_000L
            lastNs = nowNs
            shown = GradeSmoother.step(shown, grade, dtMs, gradeTauMs)
            val gradeOn = !shown.isIdentity
            var src = texA
            val texelW = 1f / capW; val texelH = 1f / capH
            if (gradeOn) {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboB)
                GLES20.glViewport(0, 0, capW, capH)
                GLES20.glUseProgram(progPrep)
                bind2d(progPrep, texA)
                GLES20.glUniform2f(GLES20.glGetUniformLocation(progPrep, "uStep"), texelW * gradeBlurStepPx(capH, GradeQuality.FULL), 0f)
                GLES20.glUniform1f(GLES20.glGetUniformLocation(progPrep, "uOn"), 1f)
                GLES20.glUniform1f(GLES20.glGetUniformLocation(progPrep, "uLite"), 0f)
                drawQuad(progPrep)
                src = texB
            }
            // Ghost Player's Smart Adjust pass → texE (capture size)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboE)
            GLES20.glViewport(0, 0, capW, capH)
            GLES20.glUseProgram(progAdjust)
            bind2d(progAdjust, src)
            setAdjustUniforms(u, gradeOn, texelW, texelH)
            drawQuad(progAdjust)
            // v2.9.20 last pass → the screen: pre-mixed for the window's opacity, placed exactly on the content
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, outW, outH)
            GLES20.glClearColor(0f, 0f, 0f, 0f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)   // transparent, never black
            val vp = GbCopyPlacement.viewport(GbCopyPlacement.place(outW, outH, contentW, contentH), outH)
            GLES20.glViewport(vp[0], vp[1], vp[2], vp[3])
            GLES20.glUseProgram(progComp)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texE)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(progComp, "uEffect"), 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texA)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(progComp, "uOriginal"), 1)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(progComp, "uWinA"), GbWindowMix.alpha(windowAlpha))
            drawQuad(progComp)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            // feedback guard marker (a few px in the centre, a few frames only)
            if (!probe.decided) {
                if (!markerDrawn) {
                    probe.start(SystemClock.uptimeMillis())
                    gl.postDelayed({ if (!released && probe.checkTimeout(SystemClock.uptimeMillis())) {
                        if (probe.feedback) { clearAndSwap(); listener.onFeedbackDetected() } else draw(newFrame = false) } }, 1600)
                }
                val c = probe.marker()
                GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
                GLES20.glScissor(outW / 2 - 3, outH / 2 - 3, 6, 6)
                GLES20.glClearColor(((c shr 16) and 0xFF) / 255f, ((c shr 8) and 0xFF) / 255f, (c and 0xFF) / 255f, 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
                markerDrawn = true
            }
            // v2.9.20 self-capture marker: four pure-colour cells on the edge away from the line, every frame
            GLES20.glViewport(0, 0, outW, outH)
            val cell = GbSelfCapture.cellPx(outW, capW)
            val mo = GbSelfCapture.markerOrigin(outW, outH, cell, markerRight)
            GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
            for (i in 0 until 4) {
                val cr = GbSelfCapture.cellRect(i, mo); val col = GbSelfCapture.COLOURS[i]
                GLES20.glScissor(cr[0], cr[1], cr[2], cr[3])
                GLES20.glClearColor(((col shr 16) and 0xFF) / 255f, ((col shr 8) and 0xFF) / 255f, (col and 0xFF) / 255f, 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            }
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
            markerOrigin = mo
            renderedFull = true
            EGL14.eglSwapBuffers(egl, eglSurface)
        } catch (t: Throwable) {
            // a GL hiccup must never crash the app: show nothing and keep going
            runCatching { clearAndSwap() }
        }
    }

    private fun setAdjustUniforms(u: GpuUniforms, gradeOn: Boolean, texelW: Float, texelH: Float) {
        val p = progAdjust
        val c = u.coeffs
        val g = shown
        fun loc(n: String) = GLES20.glGetUniformLocation(p, n)
        fun f(n: String, v: Float) { val l = loc(n); if (l >= 0) GLES20.glUniform1f(l, v) }
        fun v2(n: String, a: Float, b: Float) { val l = loc(n); if (l >= 0) GLES20.glUniform2f(l, a, b) }
        fun v3(n: String, a: Float, b: Float, d: Float) { val l = loc(n); if (l >= 0) GLES20.glUniform3f(l, a, b, d) }
        fun v4(n: String, a: Float, b: Float, d: Float, e: Float) { val l = loc(n); if (l >= 0) GLES20.glUniform4f(l, a, b, d, e) }
        fun v4a(n: String, a: FloatArray, from: Int) = v4(n, a[from], a[from + 1], a[from + 2], a[from + 3])
        v2("uTexel", texelW, texelH)
        f("uBypass", if (u.compare || (u.paramsNeutral && !gradeOn)) 1f else 0f)
        // same uniform values as SmartAdjustGlEffect.drawFrame
        v4("uG0", g.black, 1f / (g.white - g.black).coerceAtLeast(0.01f), g.gamma, if (gradeOn) 1f else 0f)
        v4("uG1", g.shadowLift, g.highlightRecover, g.localContrast, g.sCurve)
        v4("uG2", g.wbR, g.wbG, g.wbB, g.vibrance)
        v4("uG3", g.skinProtect, g.denoise, g.sharpen, g.deband)
        v2("uGStep", 0f, texelH * gradeBlurStepPx(capH, GradeQuality.FULL))
        f("uGLite", 0f)
        f("uBright", c.bright); f("uContrast", c.contrast); f("uSat", c.sat)
        f("uTemp", c.temp); f("uTint", c.tint); f("uGammaExp", c.gammaExp)
        f("uShadows", c.shadows); f("uHighlights", c.highlights); f("uHue", c.hueRad)
        f("uFade", c.fade); f("uVignette", c.vignette); f("uSharpen", c.sharpen)
        f("uGrain", c.grain); f("uFilmGrain", c.filmGrain); f("uSplit", c.split)
        f("uHslOn", if (c.hslOn) 1f else 0f)
        f("uTime", (SystemClock.uptimeMillis() % 10_000L) / 1000f)
        v3("uSplitShadow", c.splitShadow[0], c.splitShadow[1], c.splitShadow[2])
        v3("uSplitHighlight", c.splitHighlight[0], c.splitHighlight[1], c.splitHighlight[2])
        v4a("uHslHueA", c.hslHue, 0); v4a("uHslHueB", c.hslHue, 4)
        v4a("uHslSatA", c.hslSat, 0); v4a("uHslSatB", c.hslSat, 4)
        v4a("uHslLumA", c.hslLum, 0); v4a("uHslLumB", c.hslLum, 4)
        f("uCurve", c.curve); f("uClarity", c.clarity)
    }

    /** v2.9.20: reads ONLY the 4 marker pixels from the capture copy (texA must be bound as the framebuffer). */
    private fun readMarker(mo: IntArray): IntArray {
        val out = IntArray(12)
        for (i in 0 until 4) {
            val sp = GbSelfCapture.captureSpot(i, mo, outW, outH, capW, capH)
            markerBuf.clear()
            GLES20.glReadPixels(sp[0], sp[1], 1, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, markerBuf)
            markerBuf.rewind()
            out[i * 3] = markerBuf.get().toInt() and 0xFF; out[i * 3 + 1] = markerBuf.get().toInt() and 0xFF; out[i * 3 + 2] = markerBuf.get().toInt() and 0xFF
        }
        return out
    }

    /** True when the captured picture is (almost) all black — a protected app; then the layer hides itself. */
    private fun isBlack(): Boolean {
        copyTo(fboTiny, TINY, TINY, 0f, 0f, 1f, 1f)
        tinyBuf.clear()
        GLES20.glReadPixels(0, 0, TINY, TINY, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, tinyBuf)
        tinyBuf.rewind()
        var max = 0
        repeat(TINY * TINY) {
            val r = tinyBuf.get().toInt() and 0xFF; val g = tinyBuf.get().toInt() and 0xFF; val b = tinyBuf.get().toInt() and 0xFF; tinyBuf.get()
            max = maxOf(max, r, g, b)
        }
        return max <= 3
    }

    /** Ghost Player's analysis sample (same sizes as GradePrepEffect): whole frame 96×54 + 64×64 centre crop. */
    private fun sample() {
        copyTo(fboWide, AutoGrade.WIDE_W, AutoGrade.WIDE_H, 0f, 0f, 1f, 1f)
        wideBuf.clear()
        GLES20.glReadPixels(0, 0, AutoGrade.WIDE_W, AutoGrade.WIDE_H, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, wideBuf)
        val cw = (AutoGrade.CROP.toFloat() / capW).coerceAtMost(1f); val ch = (AutoGrade.CROP.toFloat() / capH).coerceAtMost(1f)
        copyTo(fboCrop, AutoGrade.CROP, AutoGrade.CROP, (1f - cw) / 2f, (1f - ch) / 2f, cw, ch)
        cropBuf.clear()
        GLES20.glReadPixels(0, 0, AutoGrade.CROP, AutoGrade.CROP, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, cropBuf)
        listener.onAnalysisSample(FrameSample(toArgb(wideBuf, AutoGrade.WIDE_W * AutoGrade.WIDE_H), AutoGrade.WIDE_W, AutoGrade.WIDE_H,
            toArgb(cropBuf, AutoGrade.CROP * AutoGrade.CROP), AutoGrade.CROP, AutoGrade.CROP, seq))
    }

    private fun copyTo(fbo: Int, w: Int, h: Int, x: Float, y: Float, rw: Float, rh: Float) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glViewport(0, 0, w, h)
        GLES20.glUseProgram(progCopy)
        bind2d(progCopy, texA)
        GLES20.glUniform4f(GLES20.glGetUniformLocation(progCopy, "uRect"), x, y, rw, rh)
        drawQuad(progCopy)
    }

    private fun toArgb(b: ByteBuffer, n: Int): IntArray {
        b.rewind()
        return IntArray(n) {
            val r = b.get().toInt() and 0xFF; val g = b.get().toInt() and 0xFF; val bl = b.get().toInt() and 0xFF; b.get()
            (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
        }
    }

    private fun clearAndSwap() {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, outW, outH)
        GLES20.glClearColor(0f, 0f, 0f, 0f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        EGL14.eglSwapBuffers(egl, eglSurface)
    }

    private fun bind2d(prog: Int, tex: Int) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "uTexSampler"), 0)
    }

    private fun drawQuad(prog: Int) {
        val a = GLES20.glGetAttribLocation(prog, "aFramePosition")
        quad.position(0)
        GLES20.glEnableVertexAttribArray(a)
        GLES20.glVertexAttribPointer(a, 4, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(a)
    }

    private fun fbo(w: Int, h: Int): IntArray {
        val t = IntArray(1); GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        val f = IntArray(1); GLES20.glGenFramebuffers(1, f, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, f[0])
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, t[0], 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        return intArrayOf(t[0], f[0])
    }

    private fun program(vs: String, fs: String): Int {
        fun shader(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src); GLES20.glCompileShader(s)
            val ok = IntArray(1); GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "shader compile failed" }
            return s
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs))
        GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs))
        GLES20.glLinkProgram(p)
        val ok = IntArray(1); GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "program link failed" }
        return p
    }

    private fun tearDown() {
        input?.setOnFrameAvailableListener(null)
        inputSurface?.release(); inputSurface = null
        input?.release(); input = null
        if (egl != EGL14.EGL_NO_DISPLAY) {
            runCatching {
                GLES20.glDeleteTextures(7, intArrayOf(oesTex, texA, texB, texWide, texCrop, texTiny, texE), 0)
                GLES20.glDeleteFramebuffers(6, intArrayOf(fboA, fboB, fboWide, fboCrop, fboTiny, fboE), 0)
                for (p in intArrayOf(progOes, progAdjust, progPrep, progCopy, progComp)) if (p != 0) GLES20.glDeleteProgram(p)
            }
            EGL14.eglMakeCurrent(egl, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(egl, eglSurface)
            if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(egl, ctx)
            EGL14.eglTerminate(egl)
        }
        egl = EGL14.EGL_NO_DISPLAY; ctx = EGL14.EGL_NO_CONTEXT; eglSurface = EGL14.EGL_NO_SURFACE
        runCatching { output.release() }   // the overlay's TextureView hands its SurfaceTexture to us (returns false on destroy)
    }

    fun isOnGlThread(): Boolean = Looper.myLooper() == thread.looper

    private companion object { const val TINY = 8 }
}
