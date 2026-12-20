package com.ghostsensei.drive.player.adjust

import kotlin.math.abs
import kotlin.math.exp

/**
 * v2.9.14 "Per scene" (Har scene) — steady, scene-locked grading.
 *
 * Kanha (1:57 AM, Nov 4): "Same look acha hai, lekin 2nd (Per scene) — frame colour upar-neeche ho raha hai".
 * 2.9.13 nudged the target towards EVERY new analysis (~1.6/s), so moving content inside one shot pumped the colour.
 * Now:
 *  - the look is computed only when a REAL scene cut is confirmed: the frame's luma+hue signature is far from the
 *    current scene's anchor ([CUT_THRESHOLD]) AND the next sample agrees with it (not a flash / fast pan / fade step);
 *  - at least [MIN_SCENE_MS] between two changes; inside a scene the look is held exactly (no drift at all);
 *  - very dark / black / fading frames are ignored (no "brighten the black frame" jumps);
 *  - the GPU eases to the new look over ~0.6–1 s ([TAU_MS]) with a hard per-frame step limit ([GradeSmoother.stepLimited]);
 *  - analysis of a small frame grab off the main thread at ~3 fps (~2 fps on low-end phones).
 * Pure Kotlin, unit-tested ([V2914SceneTest]). "Same look" and "HD Boost" do not use this class.
 */
class SceneGradeStabilizer(
    private val minSceneMs: Long = MIN_SCENE_MS,
    private val cutThreshold: Float = CUT_THRESHOLD,
) {
    companion object {
        /** Analysis interval while "Per scene" is on: ~3 fps / ~2 fps (low-end). */
        const val TICK_MS = 333L
        const val TICK_MS_LITE = 500L
        /** Minimum time between two look changes. */
        const val MIN_SCENE_MS = 1500L
        /** Signature distance (0..1) from the scene anchor that counts as a different scene. */
        const val CUT_THRESHOLD = 0.30f
        /** Two consecutive samples must agree this closely to confirm a cut (stable new picture). */
        const val CONFIRM_DIST = 0.10f
        /** …and their mean brightness must not still be sliding (fade in / out). */
        const val CONFIRM_LUMA = 0.03f
        /** Frames this dark are ignored (black frames, fades, night-shot gaps). */
        const val DARK_MEAN = 0.07f
        const val DARK_P99 = 0.16f
        /** GPU easing time constant for a scene change (~95 % in ~0.85 s). */
        const val TAU_MS = 280L

        fun isDark(meanLuma: Float, p99: Float): Boolean = meanLuma < DARK_MEAN || p99 < DARK_P99

        fun average(a: GradeLook, b: GradeLook): GradeLook {
            val x = a.toArray(); val y = b.toArray()
            return gradeLookOf(FloatArray(x.size) { i -> (x[i] + y[i]) / 2f })
        }
    }

    /** What one sample did: [target] = the look to show (null = nothing analysed yet), [changed] = push it. */
    class Result(val target: GradeLook?, val changed: Boolean, val cut: Boolean)

    var target: GradeLook? = null; private set
    private var anchor: FloatArray? = null
    private var lastChangeMs = Long.MIN_VALUE / 2
    private var pendSig: FloatArray? = null
    private var pendLook: GradeLook? = null
    private var pendLuma = 0f
    var cuts = 0; private set

    fun feed(signature: FloatArray, meanLuma: Float, p99: Float, fresh: GradeLook, nowMs: Long): Result {
        if (isDark(meanLuma, p99)) { pendSig = null; pendLook = null; return Result(target, false, false) }
        val a = anchor
        if (a == null || target == null) {                       // first usable frame: take it straight away
            anchor = signature; target = fresh; lastChangeMs = nowMs; pendSig = null; pendLook = null
            return Result(fresh, true, true)
        }
        if (SceneDetector.distance(a, signature) < cutThreshold) {   // same scene: hold, forget any candidate
            pendSig = null; pendLook = null
            return Result(target, false, false)
        }
        val ps = pendSig; val pl = pendLook
        if (ps == null || pl == null || SceneDetector.distance(ps, signature) > CONFIRM_DIST || abs(pendLuma - meanLuma) > CONFIRM_LUMA) {
            pendSig = signature; pendLook = fresh; pendLuma = meanLuma          // new candidate, wait for a second look
            return Result(target, false, false)
        }
        if (nowMs - lastChangeMs < minSceneMs) {                  // confirmed but too soon: keep the candidate fresh
            pendSig = signature; pendLook = average(pl, fresh); pendLuma = meanLuma
            return Result(target, false, false)
        }
        val next = average(pl, fresh)
        anchor = signature; target = next; lastChangeMs = nowMs; pendSig = null; pendLook = null; cuts++
        return Result(next, true, true)
    }

    /** HD Boost / slider re-derived the look of the current scene: keep the scene, swap its look. */
    fun replaceTarget(look: GradeLook?) { if (target != null && look != null) target = look }

    fun reset() { target = null; anchor = null; lastChangeMs = Long.MIN_VALUE / 2; pendSig = null; pendLook = null; cuts = 0 }
}
