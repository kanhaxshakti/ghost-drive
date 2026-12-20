package com.ghostsensei.drive.ghostball

/**
 * v2.9.19 Ghost Ball copy layer: Ghost Player's own GLSL, copied VERBATIM from SmartAdjustGlEffect / GradePrepEffect
 * (those files are private and stay untouched). GhostBallV2919Test checks these strings still equal the player's.
 */
internal object GhostBallShaders {
    /** = SmartAdjustGlEffect.VERTEX */
    const val ADJUST_VERTEX = """
attribute vec4 aFramePosition;
varying vec2 vTex;
void main() {
  gl_Position = aFramePosition;
  vTex = aFramePosition.xy * 0.5 + 0.5;
}
"""

    /** = SmartAdjustGlEffect.FRAGMENT (the whole Smart Adjust + AI Enhance pass) */
    const val ADJUST_FRAGMENT = """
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

    /** = GradePrepEffect.FRAGMENT (AI Enhance pass 1: blurred luma into alpha) */
    const val PREP_FRAGMENT = """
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

    /** = GradePrepEffect.COPY_VERTEX / COPY_FRAGMENT (small CPU sample for AI Enhance / Auto) */
    const val COPY_VERTEX = """
attribute vec4 aFramePosition;
uniform vec4 uRect;
varying vec2 vTex;
void main() {
  gl_Position = aFramePosition;
  vTex = uRect.xy + (aFramePosition.xy * 0.5 + 0.5) * uRect.zw;
}
"""
    const val COPY_FRAGMENT = """
precision mediump float;
uniform sampler2D uTexSampler;
varying vec2 vTex;
void main() { gl_FragColor = vec4(texture2D(uTexSampler, vTex).rgb, 1.0); }
"""

    /**
     * v2.9.20 (Kanha 5:03 PM: "display must look exactly the same"). Android lets touches pass through another app's
     * overlay only when it is at most 80 % opaque, so the copy window can't be 100 %. Instead the last pass pre-mixes
     * the picture: shown = a·out + (1−a)·real, so out = (effect − (1−a)·original) / a makes what you see = the effect
     * itself (100 %), and with no effect = the original. Ghost Player's shaders above stay untouched.
     */
    const val COMP_VERTEX = """
attribute vec4 aFramePosition;
varying vec2 vTex;
void main() {
  gl_Position = aFramePosition;
  vTex = aFramePosition.xy * 0.5 + 0.5;
}
"""
    const val COMP_FRAGMENT = """
precision mediump float;
uniform sampler2D uEffect;
uniform sampler2D uOriginal;
uniform float uWinA;
varying vec2 vTex;
void main() {
  vec3 e = texture2D(uEffect, vTex).rgb;
  vec3 o = texture2D(uOriginal, vTex).rgb;
  gl_FragColor = vec4(clamp((e - (1.0 - uWinA) * o) / uWinA, 0.0, 1.0), 1.0);
}
"""

    // ---- Ghost Ball's own (not effects): the captured screen arrives as an external (OES) texture ----
    const val OES_VERTEX = """
attribute vec4 aFramePosition;
uniform mat4 uStMatrix;
varying vec2 vTex;
void main() {
  gl_Position = aFramePosition;
  vTex = (uStMatrix * vec4(aFramePosition.xy * 0.5 + 0.5, 0.0, 1.0)).xy;
}
"""
    const val OES_FRAGMENT = """#extension GL_OES_EGL_image_external : require
precision mediump float;
uniform samplerExternalOES uTexSampler;
varying vec2 vTex;
void main() { gl_FragColor = vec4(texture2D(uTexSampler, vTex).rgb, 1.0); }
"""
}
