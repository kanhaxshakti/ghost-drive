package com.ghostsensei.drive.player.adjust

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import java.util.concurrent.atomic.AtomicReference

/**
 * What the GL thread reads every frame. Immutable; swapped atomically from the UI thread (no effect rebuild).
 * v2.9.11: + the AI Enhance auto-grade target ([grade], eased on the GL thread with [gradeTauMs]) and its render
 * path ([quality]). [bypass] = compare held, or nothing at all to draw.
 */
class GpuUniforms(
    val coeffs: AdjustMath.Coeffs,
    val compare: Boolean,
    val paramsNeutral: Boolean,
    val grade: GradeLook = GradeLook.IDENTITY,
    val gradeTauMs: Long = AutoGrade.TAU_CUT_MS,
    val quality: GradeQuality = GradeQuality.FULL,
    /** v2.9.14: "Per scene" scene change — ease with a hard per-frame step limit. */
    val gradeLimited: Boolean = false,
) {
    val bypass: Boolean get() = compare || (paramsNeutral && grade.isIdentity)

    companion object {
        val NEUTRAL = GpuUniforms(AdjustMath.coeffs(AdjustParams.NEUTRAL), compare = false, paramsNeutral = true)
        fun of(p: AdjustParams, compare: Boolean, grade: GradeLook = GradeLook.IDENTITY, tauMs: Long = AutoGrade.TAU_CUT_MS,
               quality: GradeQuality = GradeQuality.FULL, limited: Boolean = false) =
            GpuUniforms(AdjustMath.coeffs(p), compare, p.isNeutral, grade, tauMs, quality, limited)
    }
}

/** Blur step in source pixels for the tone-mapping base (wider on bigger frames, wider still on the LITE path). */
internal fun gradeBlurStepPx(height: Int, quality: GradeQuality): Float {
    val px = (height / 360f).coerceIn(1.5f, 3.5f)
    return if (quality == GradeQuality.LITE) px * 1.6f else px
}

/**
 * v2.9.9 Smart Adjust: ONE cheap fragment-shader pass (v2.9.10: + curve, clarity, 8 HSL bands, edge-aware sharpen) doing white balance, brightness, contrast, gamma, shadows,
 * highlights, saturation, HSL bands, hue, split-tone, fade, vignette, sharpen (4-tap unsharp mask), grain and film
 * grain. Values come from [live] each frame, so slider moves never rebuild the effect chain or restart playback.
 * Neutral / compare = a straight copy (early return).
 */
@UnstableApi
class SmartAdjustGlEffect(private val live: AtomicReference<GpuUniforms>) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = Program(live, useHdr)
    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false

    internal class Program(private val live: AtomicReference<GpuUniforms>, useHdr: Boolean, private val paused: Boolean = false) :
        BaseGlShaderProgram(/* useHighPrecisionColorComponents = */ useHdr, /* texturePoolCapacity = */ 1) {

        private val program: GlProgram = try {
            GlProgram(VERTEX, FRAGMENT).also {
                it.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
            }
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e)
        }
        private var texelW = 1f / 1920f
        private var texelH = 1f / 1080f
        private var height = 1080
        /** v2.9.11: the look on screen, eased towards the target every frame (GL thread only). */
        private var shown = GradeLook.IDENTITY
        private var lastNs = 0L

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            texelW = 1f / inputWidth.coerceAtLeast(1)
            texelH = 1f / inputHeight.coerceAtLeast(1)
            height = inputHeight.coerceAtLeast(1)
            return Size(inputWidth, inputHeight)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            val u = live.get()
            val c = u.coeffs
            val now = System.nanoTime()
            val dtMs = if (lastNs == 0L) Long.MAX_VALUE else (now - lastNs) / 1_000_000L
            lastNs = now
            shown = if (paused) u.grade else if (u.gradeLimited) GradeSmoother.stepLimited(shown, u.grade, dtMs, u.gradeTauMs) else GradeSmoother.step(shown, u.grade, dtMs, u.gradeTauMs)
            val g = shown
            val gradeOn = !g.isIdentity
            val bypass = u.compare || (u.paramsNeutral && !gradeOn)
            try {
                program.use()
                program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
                fun f(name: String, v: Float) = program.setFloatsUniformIfPresent(name, floatArrayOf(v))
                fun v3(name: String, a: Float, b: Float, d: Float) = program.setFloatsUniformIfPresent(name, floatArrayOf(a, b, d))
                fun v4f(name: String, a: Float, b: Float, d: Float, e: Float) = program.setFloatsUniformIfPresent(name, floatArrayOf(a, b, d, e))
                program.setFloatsUniformIfPresent("uTexel", floatArrayOf(texelW, texelH))
                f("uBypass", if (bypass) 1f else 0f)
                // v2.9.11 AI Enhance auto-grade
                v4f("uG0", g.black, 1f / (g.white - g.black).coerceAtLeast(0.01f), g.gamma, if (gradeOn) 1f else 0f)
                v4f("uG1", g.shadowLift, g.highlightRecover, g.localContrast, g.sCurve)
                v4f("uG2", g.wbR, g.wbG, g.wbB, g.vibrance)
                v4f("uG3", g.skinProtect, if (u.quality == GradeQuality.LITE) 0f else g.denoise, g.sharpen, g.deband)
                program.setFloatsUniformIfPresent("uGStep", floatArrayOf(0f, texelH * gradeBlurStepPx(height, u.quality)))
                f("uGLite", if (u.quality == GradeQuality.LITE) 1f else 0f)
                f("uBright", c.bright); f("uContrast", c.contrast); f("uSat", c.sat)
                f("uTemp", c.temp); f("uTint", c.tint); f("uGammaExp", c.gammaExp)
                f("uShadows", c.shadows); f("uHighlights", c.highlights); f("uHue", c.hueRad)
                f("uFade", c.fade); f("uVignette", c.vignette); f("uSharpen", c.sharpen)
                f("uGrain", c.grain); f("uFilmGrain", c.filmGrain); f("uSplit", c.split)
                f("uHslOn", if (c.hslOn) 1f else 0f)
                f("uTime", ((presentationTimeUs / 1000L) % 10_000L) / 1000f)
                v3("uSplitShadow", c.splitShadow[0], c.splitShadow[1], c.splitShadow[2])
                v3("uSplitHighlight", c.splitHighlight[0], c.splitHighlight[1], c.splitHighlight[2])
                fun v4(name: String, a: FloatArray, from: Int) = program.setFloatsUniformIfPresent(name, floatArrayOf(a[from], a[from + 1], a[from + 2], a[from + 3]))
                // v2.9.10: 8 HSL bands as two vec4 halves
                v4("uHslHueA", c.hslHue, 0); v4("uHslHueB", c.hslHue, 4)
                v4("uHslSatA", c.hslSat, 0); v4("uHslSatB", c.hslSat, 4)
                v4("uHslLumA", c.hslLum, 0); v4("uHslLumB", c.hslLum, 4)
                f("uCurve", c.curve); f("uClarity", c.clarity)
                program.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                GlUtil.checkGlError()
            } catch (e: Exception) {
                throw VideoFrameProcessingException(e, presentationTimeUs)
            }
        }

        override fun release() {
            super.release()
            try { program.delete() } catch (e: Exception) { throw VideoFrameProcessingException(e) }
        }
    }

    companion object {
        private const val VERTEX = """
attribute vec4 aFramePosition;
varying vec2 vTex;
void main() {
  gl_Position = aFramePosition;
  vTex = aFramePosition.xy * 0.5 + 0.5;
}
"""
        // Same formulas as AdjustMath.apply (keep them in step).
        private const val FRAGMENT = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uTexSampler;
uniform vec2 uTexel;
uniform float uBypass, uBright, uContrast, uSat, uTemp, uTint, uGammaExp, uShadows, uHighlights, uHue;
uniform float uFade, uVignette, uSharpen, uGrain, uFilmGrain, uSplit, uHslOn, uTime, uCurve, uClarity;
uniform vec3 uSplitShadow, uSplitHighlight;
uniform vec4 uHslHueA, uHslHueB, uHslSatA, uHslSatB, uHslLumA, uHslLumB;
uniform vec4 uG0, uG1, uG2, uG3;
uniform vec2 uGStep;
uniform float uGLite;
varying vec2 vTex;

float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
vec3 rgb2hsv(vec3 c) {
  vec4 K = vec4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
  vec4 p = mix(vec4(c.bg, K.wz), vec4(c.gb, K.xy), step(c.b, c.g));
  vec4 q = mix(vec4(p.xyw, c.r), vec4(c.r, p.yzx), step(p.x, c.r));
  float d = q.x - min(q.w, q.y);
  float e = 1.0e-10;
  return vec3(abs(q.z + (q.w - q.y) / (6.0 * d + e)), d / (q.x + e), q.x);
}
vec3 hsv2rgb(vec3 c) {
  vec4 K = vec4(1.0, 2.0 / 3.0, 1.0 / 3.0, 3.0);
  vec3 p = abs(fract(c.xxx + K.xyz) * 6.0 - K.www);
  return c.z * mix(K.xxx, clamp(p - K.xxx, 0.0, 1.0), c.y);
}
float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }
float skinW(vec3 c) {
  if (!(c.r > c.g && c.g > c.b)) return 0.0;
  float h = (c.g - c.b) / (c.r - c.b + 1e-4);
  float s = (c.r - c.b) / (c.r + 1e-4);
  return clamp(smoothstep(0.12, 0.25, h) * (1.0 - smoothstep(0.7, 0.9, h)) * smoothstep(0.12, 0.2, s) * (1.0 - smoothstep(0.6, 0.8, s)), 0.0, 1.0);
}
float baseAt(vec2 o) { return texture2D(uTexSampler, vTex + o).a; }

// v2.9.11 AI Enhance auto-grade (same maths as AutoGrade.applyPixel + the neighbourhood parts).
// src.a carries the horizontally blurred luma written by GradePrepEffect; the vertical half of the blur is here.
vec3 autoGrade(vec3 c, float a0) {
  vec2 st = uGStep;
  float base;
  if (uGLite > 0.5) {
    base = a0 * 0.30 + (baseAt(st) + baseAt(-st)) * 0.23 + (baseAt(2.0 * st) + baseAt(-2.0 * st)) * 0.12;
  } else {
    base = a0 * 0.18 + (baseAt(st) + baseAt(-st)) * 0.15 + (baseAt(2.0 * st) + baseAt(-2.0 * st)) * 0.12
      + (baseAt(3.0 * st) + baseAt(-3.0 * st)) * 0.09 + (baseAt(4.0 * st) + baseAt(-4.0 * st)) * 0.05;
  }
  vec3 n1 = texture2D(uTexSampler, vTex + vec2(uTexel.x, 0.0)).rgb;
  vec3 n2 = texture2D(uTexSampler, vTex - vec2(uTexel.x, 0.0)).rgb;
  vec3 n3 = texture2D(uTexSampler, vTex + vec2(0.0, uTexel.y)).rgb;
  vec3 n4 = texture2D(uTexSampler, vTex - vec2(0.0, uTexel.y)).rgb;
  vec3 nb = (n1 + n2 + n3 + n4) * 0.25;
  vec3 gain = uG2.rgb;
  float blk = uG0.x; float inv = uG0.y;
  vec3 cc = (c * gain - blk) * inv;          // white balance + auto levels
  vec3 bl = (nb * gain - blk) * inv;
  float y0 = luma(cc); float yb = luma(bl);
  if (uG3.y > 0.0) {                          // light denoise, flat areas only (edges untouched)
    float flatW = 1.0 - smoothstep(0.015, 0.06, abs(y0 - yb));
    cc = mix(cc, bl, uG3.y * flatW * 0.8);
  }
  cc = clamp(cc, 0.0, 1.5);
  float y = luma(cc);
  float bm = clamp((base * dot(gain, vec3(0.299, 0.587, 0.114)) - blk) * inv, 0.0, 1.0);
  float d = y - bm;
  if (uG3.w > 0.0) d *= mix(1.0, smoothstep(0.004, 0.012, abs(d)), uG3.w * 0.7);   // deband: flatten tiny steps
  float att = 1.0 - smoothstep(0.12, 0.35, abs(d));                                    // strong edges: no halo
  float om = 1.0 - bm;
  float y2 = bm + uG1.x * 2.37 * bm * om * om * om - uG1.y * 1.9 * om * bm * bm * bm + d * (1.0 + uG1.z * att);
  y2 = clamp(y2, 0.0, 1.2);
  if (uG0.z != 1.0) y2 = pow(max(y2, 0.0), uG0.z);
  y2 = clamp(y2, 0.0, 1.0);
  y2 = y2 + uG1.w * 0.6 * (y2 * y2 * (3.0 - 2.0 * y2) - y2);
  float ratio = y2 / max(y, 0.02);
  cc = mix(cc + (y2 - y), cc * ratio, smoothstep(0.02, 0.2, y));
  if (uG3.z > 0.0) {                          // HD Boost: contrast-adaptive sharpening, clamped to the local range
    float l1 = luma(n1); float l2 = luma(n2); float l3 = luma(n3); float l4 = luma(n4); float lc = luma(c);
    float mn = min(min(min(l1, l2), min(l3, l4)), lc);
    float mx = max(max(max(l1, l2), max(l3, l4)), lc);
    float amp = sqrt(clamp(min(mn, 1.0 - mx) / max(mx, 0.001), 0.0, 1.0));
    float lim = (mx - mn) * 0.5 * inv + 0.004;
    float det = clamp((lc - (l1 + l2 + l3 + l4) * 0.25) * uG3.z * 1.6 * amp * inv, -lim, lim);
    cc += det;
  }
  float mxc = max(cc.r, max(cc.g, cc.b)); float mnc = min(cc.r, min(cc.g, cc.b));
  float sat = (mxc - mnc) / max(mxc, 0.001);
  float amt = uG2.w * (1.0 - sat) * (1.0 - sat) * (1.0 - skinW(cc) * uG3.x);   // vibrance, skin protected
  float yy = luma(cc);
  cc = vec3(yy) + (cc - vec3(yy)) * (1.0 + amt);
  vec3 knee = 0.9 + 0.1 * (1.0 - exp(-(cc - 0.9) / 0.1));                         // no blown whites
  cc = mix(cc, knee, step(0.9, cc));
  if (uG3.w > 0.0) cc += (hash(floor(vTex / uTexel) + uTime * 17.0) - 0.5) * uG3.w * (1.5 / 255.0);
  return clamp(cc, 0.0, 1.0);
}

void main() {
  vec4 src = texture2D(uTexSampler, vTex);
  if (uBypass > 0.5) { gl_FragColor = vec4(src.rgb, 1.0); return; }
  vec3 c = src.rgb;
  if (uG0.w > 0.5) c = autoGrade(c, src.a);
  if (uSharpen > 0.0 || uClarity > 0.0) {
    vec3 blur = (texture2D(uTexSampler, vTex + vec2(uTexel.x, 0.0)).rgb + texture2D(uTexSampler, vTex - vec2(uTexel.x, 0.0)).rgb
      + texture2D(uTexSampler, vTex + vec2(0.0, uTexel.y)).rgb + texture2D(uTexSampler, vTex - vec2(0.0, uTexel.y)).rgb) * 0.25;
    if (uSharpen > 0.0) {
      // v2.9.10: edge-aware — flat areas (noise) are boosted less, real detail more
      float edge = smoothstep(0.004, 0.04, abs(luma(c) - luma(blur)));
      c = clamp(c + (c - blur) * uSharpen * (0.35 + 0.65 * edge), 0.0, 1.0);
    }
    if (uClarity > 0.0) {
      vec2 w = uTexel * 3.0;
      vec3 wide = (texture2D(uTexSampler, vTex + vec2(w.x, w.y)).rgb + texture2D(uTexSampler, vTex - vec2(w.x, w.y)).rgb
        + texture2D(uTexSampler, vTex + vec2(w.x, -w.y)).rgb + texture2D(uTexSampler, vTex + vec2(-w.x, w.y)).rgb) * 0.25;
      float mid = 1.0 - abs(luma(c) - 0.5) * 1.6;
      c = clamp(c + (c - wide) * uClarity * max(mid, 0.0), 0.0, 1.0);
    }
  }
  c.r += uTemp + uTint * 0.5;
  c.b += -uTemp + uTint * 0.5;
  c.g -= uTint;
  c = clamp((c + uBright - 0.5) * uContrast + 0.5, 0.0, 1.0);
  if (uGammaExp != 1.0) c = pow(c, vec3(uGammaExp));
  if (uCurve != 0.0) c = clamp(c + uCurve * (c * c * (3.0 - 2.0 * c) - c), 0.0, 1.0);
  float l = luma(c);
  c += uShadows * (1.0 - smoothstep(0.0, 0.55, l)) + uHighlights * smoothstep(0.45, 1.0, l);
  l = luma(c);
  c = clamp(mix(vec3(l), c, uSat), 0.0, 1.0);
  if (uHslOn > 0.5) {
    vec3 hsv = rgb2hsv(c);
    float hd = hsv.x * 360.0;
    // v2.9.10: 8 bands, centres 0/30/60/120/180/240/280/320, piecewise-linear weights (same as HslBands.weight)
    vec4 dA = mod(vec4(hd) - vec4(0.0, 30.0, 60.0, 120.0) + 540.0, 360.0) - 180.0;
    vec4 dB = mod(vec4(hd) - vec4(180.0, 240.0, 280.0, 320.0) + 540.0, 360.0) - 180.0;
    vec4 wA = max(vec4(0.0), 1.0 - max(dA / vec4(30.0, 30.0, 60.0, 60.0), -dA / vec4(40.0, 30.0, 30.0, 60.0)));
    vec4 wB = max(vec4(0.0), 1.0 - max(dB / vec4(60.0, 40.0, 40.0, 40.0), -dB / vec4(60.0, 60.0, 40.0, 40.0)));
    float hs = dot(wA, uHslHueA) + dot(wB, uHslHueB);
    float sm = dot(wA, uHslSatA) + dot(wB, uHslSatB);
    float va = dot(wA, uHslLumA) + dot(wB, uHslLumB);
    c = hsv2rgb(vec3(fract((hd + hs) / 360.0 + 1.0), clamp(hsv.y * (1.0 + sm), 0.0, 1.0), clamp(hsv.z + va * hsv.y, 0.0, 1.0)));
  }
  if (uHue != 0.0) {
    float y = dot(c, vec3(0.299, 0.587, 0.114));
    float i0 = dot(c, vec3(0.596, -0.274, -0.322));
    float q0 = dot(c, vec3(0.211, -0.523, 0.312));
    float cs = cos(uHue); float sn = sin(uHue);
    float i1 = i0 * cs - q0 * sn; float q1 = i0 * sn + q0 * cs;
    c = vec3(y + 0.956 * i1 + 0.621 * q1, y - 0.272 * i1 - 0.647 * q1, y - 1.106 * i1 + 1.703 * q1);
  }
  if (uSplit > 0.0) {
    float ls = luma(clamp(c, 0.0, 1.0));
    c += (uSplitShadow - 0.5) * uSplit * (1.0 - smoothstep(0.0, 0.6, ls)) + (uSplitHighlight - 0.5) * uSplit * smoothstep(0.4, 1.0, ls);
  }
  if (uFade > 0.0) c = mix(c, c * 0.78 + 0.12, uFade);
  if (uVignette != 0.0) {
    float wv = smoothstep(0.3, 1.0, length(vTex - 0.5) * 1.4142);
    if (uVignette > 0.0) c *= 1.0 - uVignette * 0.75 * wv;
    else c = mix(c, vec3(1.0), -uVignette * 0.5 * wv);
  }
  if (uGrain > 0.0) {
    c += (hash(floor(vTex / uTexel) + uTime * 61.0) - 0.5) * uGrain;
  }
  if (uFilmGrain > 0.0) {
    vec2 cell = floor(vTex / uTexel * 0.5);
    float n = hash(cell + uTime * 37.0) - 0.5;
    float n2 = hash(cell * 1.7 + uTime * 13.0) - 0.5;
    float mid = 1.0 - abs(luma(clamp(c, 0.0, 1.0)) - 0.5) * 1.4;
    c += (n * 0.8 + n2 * 0.2) * uFilmGrain * mid + vec3(n2, 0.0, -n2) * uFilmGrain * 0.15;
  }
  gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
"""
    }
}
