package com.ghostsensei.drive.player.adjust

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Regrades ONE original paused picture. Decoder/stream/playhead are untouched during slider drags.
 * Reuses both playback shader programs; a graded TextureView screenshot is never graded a second time.
 * EGL work and resource deletion stay on one thread. UI events coalesce, never form a slider-value queue.
 */
@UnstableApi
internal class PausedAdjustPreview(
    context: Context,
    private val live: AtomicReference<GpuUniforms>,
    private val onDrawn: (PausedFrame) -> Unit,
    private val onFailure: () -> Unit,
) : TextureView(context), TextureView.SurfaceTextureListener {
    private val worker = HandlerThread("GhostPausedPreview").apply { start() }
    private val gl = Handler(worker.looper)
    private val frame = AtomicReference<PausedFrame?>(null)
    private val queued = AtomicBoolean(false)
    @Volatile private var disposed = false
    private var display: EGLDisplay? = null
    private var eglContext: EGLContext? = null
    private var window: EGLSurface? = null
    private var nativeSurface: Surface? = null
    private var prep: GradePrepEffect.Program? = null
    private var adjust: SmartAdjustGlEffect.Program? = null
    private var sourceTex = 0
    private var intermediateTex = 0
    private var intermediateFbo = 0
    private var uploaded: PausedFrame? = null
    private var outputW = 1
    private var outputH = 1

    init { isOpaque = false; alpha = 0f; surfaceTextureListener = this }

    fun showFrame(value: PausedFrame) { frame.set(value); requestRender() }
    fun hideFrame() { alpha = 0f; frame.set(null) }

    /**
     * Immediate GL redraw on slider drag (`onProgressChanged` / `onValueChange`):
     * posts directly to the GL handler thread without artificial 16ms delay and triggers
     * `postInvalidateOnAnimation()` so paused frames update live while dragging.
     */
    fun requestRender() {
        if (disposed || !queued.compareAndSet(false, true)) return
        gl.post {
            queued.set(false)
            val current = frame.get() ?: return@post
            if (window == null || window == EGL14.EGL_NO_SURFACE) return@post
            try {
                draw(current)
                postInvalidateOnAnimation()
                post { if (!disposed && frame.get() === current) { invalidate(); onDrawn(current) } }
            } catch (_: Exception) { post { if (!disposed) { hideFrame(); onFailure() } } }
        }
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        gl.post {
            try { initEgl(surface); outputW = width.coerceAtLeast(1); outputH = height.coerceAtLeast(1); requestRender() }
            catch (_: Exception) { releaseGl(); post { if (!disposed) onFailure() } }
        }
    }
    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        gl.post { outputW = width.coerceAtLeast(1); outputH = height.coerceAtLeast(1); requestRender() }
    }
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        alpha = 0f
        if (!gl.post { releaseGl(); surface.release() }) surface.release()
        return false // release only after the EGL window is gone
    }
    fun dispose() {
        if (disposed) return
        disposed = true; hideFrame()
        gl.post { releaseGl(); worker.quitSafely() }
    }

    private fun initEgl(texture: SurfaceTexture) {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != null && display != EGL14.EGL_NO_DISPLAY)
        check(EGL14.eglInitialize(display, IntArray(2), 0, IntArray(2), 0))
        val configs = arrayOfNulls<EGLConfig>(1); val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_NONE), 0, configs, 0, 1, count, 0) && count[0] > 0)
        eglContext = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(eglContext != null && eglContext != EGL14.EGL_NO_CONTEXT)
        nativeSurface = Surface(texture)
        window = EGL14.eglCreateWindowSurface(display, configs[0], nativeSurface, intArrayOf(EGL14.EGL_NONE), 0)
        check(window != null && window != EGL14.EGL_NO_SURFACE)
        check(EGL14.eglMakeCurrent(display, window, window, eglContext))
        prep = GradePrepEffect.Program(live, FrameTap(), false)
        adjust = SmartAdjustGlEffect.Program(live, false, paused = true)
    }

    private fun draw(value: PausedFrame) {
        check(EGL14.eglMakeCurrent(display, window, window, eglContext))
        if (uploaded !== value) {
            deleteTextures()
            sourceTex = GlUtil.createTexture(value.width, value.height, false)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sourceTex)
            value.rgba.rewind()
            GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, value.width, value.height,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, value.rgba)
            intermediateTex = GlUtil.createTexture(value.width, value.height, false)
            intermediateFbo = GlUtil.createFboForTexture(intermediateTex)
            prep!!.configure(value.width, value.height); adjust!!.configure(value.width, value.height)
            uploaded = value
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, intermediateFbo)
        GLES20.glViewport(0, 0, value.width, value.height)
        prep!!.drawFrame(sourceTex, value.timeUs)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, outputW, outputH)
        adjust!!.drawFrame(intermediateTex, value.timeUs)
        GlUtil.checkGlError()
        check(EGL14.eglSwapBuffers(display, window))
    }
    private fun deleteTextures() {
        if (intermediateFbo != 0) GlUtil.deleteFbo(intermediateFbo)
        if (sourceTex != 0) GlUtil.deleteTexture(sourceTex)
        if (intermediateTex != 0) GlUtil.deleteTexture(intermediateTex)
        intermediateFbo = 0; sourceTex = 0; intermediateTex = 0; uploaded = null
    }
    private fun releaseGl() {
        if (display != null && display != EGL14.EGL_NO_DISPLAY) {
            runCatching { deleteTextures(); prep?.release(); adjust?.release() }
            prep = null; adjust = null
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (window != null && window != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, window)
            if (eglContext != null && eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, eglContext)
            EGL14.eglTerminate(display)
        }
        nativeSurface?.release(); nativeSurface = null
        window = null; eglContext = null; display = null
    }
}
