package com.ghostsensei.drive.player.adjust

import android.content.Context
import android.opengl.GLES20
import android.os.SystemClock
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference

/**
 * v2.9.11 AI Enhance, pass 1 of 2 (runs right before [SmartAdjustGlEffect]):
 *  - writes the picture through unchanged (rgb) and puts a horizontally blurred luma into alpha — pass 2 blurs it
 *    vertically, giving the wide "base" that local tone mapping and clarity need (a cheap separable blur);
 *  - every ~0.6 s (or once on request, paused frames too) copies a 96×54 view of the whole ORIGINAL frame plus a
 *    64×64 full-resolution centre crop to the CPU for [AutoGrade.analyze] — no TextureView grab, no compare
 *    flash of the original on screen.
 * With AI Enhance off it is a plain copy (alpha = 1). A sampling failure only stops sampling; playback is unaffected.
 */
@UnstableApi
internal class GradePrepEffect(private val live: AtomicReference<GpuUniforms>, private val tap: FrameTap, private val paused: PausedFrameCapture? = null) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = Program(live, tap, useHdr, paused)
    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false

    internal class Program(private val live: AtomicReference<GpuUniforms>, private val tap: FrameTap, useHdr: Boolean, private val paused: PausedFrameCapture? = null) :
        BaseGlShaderProgram(useHdr, 1) {

        private val program: GlProgram = try {
            GlProgram(VERTEX, FRAGMENT).also {
                it.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
            }
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e)
        }
        private val useHdrForPreview = useHdr
        private var copy: GlProgram? = null
        private var wideTex = 0; private var wideFbo = 0
        private var cropTex = 0; private var cropFbo = 0
        private var samplingBroken = false
        private var lastSampleMs = Long.MIN_VALUE / 2
        private var texelW = 1f / 1920f
        private var texelH = 1f / 1080f
        private var height = 1080
        private var width = 1920
        private var pausedTex = 0; private var pausedFbo = 0
        private var pausedSize: Pair<Int, Int>? = null
        private val wideBuf: ByteBuffer = ByteBuffer.allocateDirect(AutoGrade.WIDE_W * AutoGrade.WIDE_H * 4).order(ByteOrder.nativeOrder())
        private val cropBuf: ByteBuffer = ByteBuffer.allocateDirect(AutoGrade.CROP * AutoGrade.CROP * 4).order(ByteOrder.nativeOrder())

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            width = inputWidth.coerceAtLeast(1)
            texelW = 1f / width
            texelH = 1f / inputHeight.coerceAtLeast(1)
            height = inputHeight.coerceAtLeast(1)
            return Size(inputWidth, inputHeight)
        }

        private var lastOnMs = Long.MIN_VALUE / 2

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            val u = live.get()
            val now = SystemClock.uptimeMillis()
            // keep the base going while pass 2 may still be easing the look out (AI just switched off)
            if (!u.grade.isIdentity) lastOnMs = now
            val on = now - lastOnMs < KEEP_BASE_MS
            try {
                program.use()
                program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
                program.setFloatsUniformIfPresent("uOn", floatArrayOf(if (on && !u.compare) 1f else 0f))
                program.setFloatsUniformIfPresent("uLite", floatArrayOf(if (u.quality == GradeQuality.LITE) 1f else 0f))
                program.setFloatsUniformIfPresent("uStep", floatArrayOf(texelW * gradeBlurStepPx(height, u.quality), 0f))
                program.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                GlUtil.checkGlError()
            } catch (e: Exception) {
                throw VideoFrameProcessingException(e, presentationTimeUs)
            }
            if (!useHdrForPreview && paused?.wanted() == true) capturePaused(inputTexId, presentationTimeUs)
            if (!samplingBroken && tap.due(now, lastSampleMs)) {
                lastSampleMs = now
                sample(inputTexId)
            }
        }

        private fun capturePaused(inputTexId: Int, timeUs: Long) {
            val request = paused?.begin() ?: return
            val prevFbo = IntArray(1); val vp = IntArray(4)
            GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, prevFbo, 0)
            GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, vp, 0)
            try {
                if (pausedSize != width to height) {
                    if (pausedFbo != 0) GlUtil.deleteFbo(pausedFbo)
                    if (pausedTex != 0) GlUtil.deleteTexture(pausedTex)
                    pausedTex = GlUtil.createTexture(width, height, false)
                    pausedFbo = GlUtil.createFboForTexture(pausedTex)
                    pausedSize = width to height
                }
                val cp = copy ?: GlProgram(COPY_VERTEX, COPY_FRAGMENT).also {
                    it.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
                    copy = it
                }
                cp.use(); cp.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
                cp.setFloatsUniform("uRect", floatArrayOf(0f, 0f, 1f, 1f)); cp.bindAttributesAndUniforms()
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, pausedFbo)
                GLES20.glViewport(0, 0, width, height)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                val bytes = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
                GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, bytes)
                GlUtil.checkGlError(); bytes.rewind()
                paused.publish(request, PausedFrame(width, height, bytes, timeUs))
            } catch (_: Exception) { /* existing seek redraw remains the fallback */ }
            finally {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prevFbo[0]); GLES20.glViewport(vp[0], vp[1], vp[2], vp[3])
            }
        }

        /** Copies the small views of the original frame to the CPU; restores the caller's framebuffer + viewport. */
        private fun sample(inputTexId: Int) {
            val prevFbo = IntArray(1); val vp = IntArray(4)
            GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, prevFbo, 0)
            GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, vp, 0)
            try {
                val cp = copy ?: GlProgram(COPY_VERTEX, COPY_FRAGMENT).also {
                    it.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
                    copy = it
                }
                if (wideTex == 0) { wideTex = GlUtil.createTexture(AutoGrade.WIDE_W, AutoGrade.WIDE_H, false); wideFbo = GlUtil.createFboForTexture(wideTex) }
                if (cropTex == 0) { cropTex = GlUtil.createTexture(AutoGrade.CROP, AutoGrade.CROP, false); cropFbo = GlUtil.createFboForTexture(cropTex) }
                cp.use()
                cp.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
                // whole frame
                cp.setFloatsUniform("uRect", floatArrayOf(0f, 0f, 1f, 1f))
                cp.bindAttributesAndUniforms()
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, wideFbo)
                GLES20.glViewport(0, 0, AutoGrade.WIDE_W, AutoGrade.WIDE_H)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                wideBuf.clear()
                GLES20.glReadPixels(0, 0, AutoGrade.WIDE_W, AutoGrade.WIDE_H, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, wideBuf)
                // full-resolution centre crop (noise / detail)
                val cw = (AutoGrade.CROP * texelW).coerceAtMost(1f); val ch = (AutoGrade.CROP * texelH).coerceAtMost(1f)
                cp.setFloatsUniform("uRect", floatArrayOf((1f - cw) / 2f, (1f - ch) / 2f, cw, ch))
                cp.bindAttributesAndUniforms()
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, cropFbo)
                GLES20.glViewport(0, 0, AutoGrade.CROP, AutoGrade.CROP)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                cropBuf.clear()
                GLES20.glReadPixels(0, 0, AutoGrade.CROP, AutoGrade.CROP, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, cropBuf)
                GlUtil.checkGlError()
                tap.seq = tap.seq + 1
                tap.publish(FrameSample(toArgb(wideBuf, AutoGrade.WIDE_W * AutoGrade.WIDE_H), AutoGrade.WIDE_W, AutoGrade.WIDE_H,
                    toArgb(cropBuf, AutoGrade.CROP * AutoGrade.CROP), AutoGrade.CROP, AutoGrade.CROP, tap.seq))
            } catch (t: Throwable) {
                samplingBroken = true            // AI Enhance keeps its last look; video unaffected
            } finally {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prevFbo[0])
                GLES20.glViewport(vp[0], vp[1], vp[2], vp[3])
                runCatching { program.use() }
            }
        }

        private fun toArgb(b: ByteBuffer, n: Int): IntArray {
            b.rewind()
            return IntArray(n) {
                val r = b.get().toInt() and 0xFF; val g = b.get().toInt() and 0xFF; val bl = b.get().toInt() and 0xFF; b.get()
                (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            }
        }

        override fun release() {
            super.release()
            try {
                program.delete(); copy?.delete()
                if (pausedFbo != 0) GlUtil.deleteFbo(pausedFbo); if (pausedTex != 0) GlUtil.deleteTexture(pausedTex)
                if (wideFbo != 0) GlUtil.deleteFbo(wideFbo); if (wideTex != 0) GlUtil.deleteTexture(wideTex)
                if (cropFbo != 0) GlUtil.deleteFbo(cropFbo); if (cropTex != 0) GlUtil.deleteTexture(cropTex)
            } catch (e: Exception) { throw VideoFrameProcessingException(e) }
        }
    }

    companion object {
        /** Longer than the slowest easing (TAU_SCENE_MS × ~4). */
        private const val KEEP_BASE_MS = 6_000L
        private const val VERTEX = """
attribute vec4 aFramePosition;
varying vec2 vTex;
void main() {
  gl_Position = aFramePosition;
  vTex = aFramePosition.xy * 0.5 + 0.5;
}
"""
        private const val FRAGMENT = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uTexSampler;
uniform vec2 uStep;
uniform float uOn, uLite;
varying vec2 vTex;
float lumAt(vec2 o) { return dot(texture2D(uTexSampler, vTex + o).rgb, vec3(0.299, 0.587, 0.114)); }
void main() {
  vec4 src = texture2D(uTexSampler, vTex);
  if (uOn < 0.5) { gl_FragColor = vec4(src.rgb, 1.0); return; }
  float l0 = dot(src.rgb, vec3(0.299, 0.587, 0.114));
  float a;
  if (uLite > 0.5) {
    a = l0 * 0.30 + (lumAt(uStep) + lumAt(-uStep)) * 0.23 + (lumAt(2.0 * uStep) + lumAt(-2.0 * uStep)) * 0.12;
  } else {
    a = l0 * 0.18 + (lumAt(uStep) + lumAt(-uStep)) * 0.15 + (lumAt(2.0 * uStep) + lumAt(-2.0 * uStep)) * 0.12
      + (lumAt(3.0 * uStep) + lumAt(-3.0 * uStep)) * 0.09 + (lumAt(4.0 * uStep) + lumAt(-4.0 * uStep)) * 0.05;
  }
  gl_FragColor = vec4(src.rgb, a);
}
"""
        private const val COPY_VERTEX = """
attribute vec4 aFramePosition;
uniform vec4 uRect;
varying vec2 vTex;
void main() {
  gl_Position = aFramePosition;
  vTex = uRect.xy + (aFramePosition.xy * 0.5 + 0.5) * uRect.zw;
}
"""
        private const val COPY_FRAGMENT = """
precision mediump float;
uniform sampler2D uTexSampler;
varying vec2 vTex;
void main() { gl_FragColor = vec4(texture2D(uTexSampler, vTex).rgb, 1.0); }
"""
    }
}
