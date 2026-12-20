package com.ghostsensei.drive.ghostball

import com.ghostsensei.drive.player.adjust.AdjustMath
import com.ghostsensei.drive.player.adjust.AdjustParams
import com.ghostsensei.drive.player.adjust.AdjustState
import com.ghostsensei.drive.player.adjust.AdjustTool
import com.ghostsensei.drive.player.adjust.AiMode
import com.ghostsensei.drive.player.adjust.Presets
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * v2.9.19 Ghost Ball (Kanha, Nov 4 2:30–3:07 PM): pure state logic, no Android classes, so it is unit-tested
 * (GhostBallV2919Test). The effects are Ghost Player's own: the filter list ([Presets]), the Adjust tools
 * ([AdjustTool.ROW]) and the parameter model ([AdjustState]) are used as they are — nothing new, nothing renamed.
 */

enum class GbSide { LEFT, RIGHT }

/** Everything the person set. [effect] is a Ghost Player AdjustState (filter + strength + Adjust values + AI). */
data class GbSettings(
    val enabled: Boolean = false,          // default OFF
    val side: GbSide = GbSide.RIGHT,
    val yFraction: Float = 0.42f,          // handle centre, 0 = top … 1 = bottom
    val effect: AdjustState = AdjustState.NEUTRAL,
)

/** The rings of the wheel. */
sealed class GbLevel {
    object Top : GbLevel()
    object FilterCategories : GbLevel()
    data class FilterPresets(val category: String) : GbLevel()
    object AdjustTools : GbLevel()

    val parent: GbLevel? get() = when (this) {
        Top -> null
        FilterCategories, AdjustTools -> Top
        is FilterPresets -> FilterCategories
    }
}

/** One entry on a ring. [id]: "filter", "adjust", "original", a category name, a preset id, or an AdjustTool name. */
data class GbEntry(val id: String, val kind: Kind) {
    /** v2.9.21: [SHARE] = the "Share" tab next to Filter and Adjust (the only thing that opens Android's prompt). */
    enum class Kind { FILTER_ROOT, ADJUST_ROOT, ORIGINAL, CATEGORY, PRESET, TOOL, SHARE }
    val tool: AdjustTool? get() = if (kind == Kind.TOOL) runCatching { AdjustTool.valueOf(id) }.getOrNull() else null
}

/** What a value control edits (the arc slider). */
sealed class GbValue {
    data class Tool(val tool: AdjustTool) : GbValue()
    object FilterStrength : GbValue()
    object AiStrength : GbValue()
}

/** One full-screen colour layer (fallback when there is no copy layer): an opaque RGB drawn with [alpha]. */
data class GbLayer(val rgb: Int, val alpha: Float) {
    val visible: Boolean get() = alpha >= GhostBallLogic.MIN_VISIBLE_ALPHA
    companion object { val NONE = GbLayer(0x000000, 0f) }
}

object GhostBallLogic {
    /** Degrees between two neighbouring ring items (as in the approved demo). */
    const val STEP_DEG = 36f
    /** Items further than this from the centre line fade out (half circle). */
    const val VISIBLE_DEG = 100f
    /** Hold on the ghost this long → the Off button appears on the wheel. */
    const val OFF_HOLD_MS = 3000L
    /** Hold on a value this long → it ramps to max. */
    const val BOOST_HOLD_MS = 3000L
    /** A press shorter than this on a value is a tap (+step). */
    const val TAP_MAX_MS = 350L
    /** Wheel closes back into the line after this long with no touch. */
    const val IDLE_COLLAPSE_MS = 4000L
    /** Tap step on the value pill / minus button. */
    const val STEP = 10
    /**
     * Android 12+ lets touches pass through an untrusted overlay only while its opacity is ≤ 0.8
     * (InputManager.getMaximumObscuringOpacityForTouch). Both the copy layer and the colour layer stay at or below it.
     */
    const val MAX_OVERLAY_ALPHA = 0.8f
    const val MAX_LAYER_ALPHA = 0.78f
    const val MIN_VISIBLE_ALPHA = 0.004f

    // ---------------- rings ----------------

    fun ring(level: GbLevel): List<GbEntry> = when (level) {
        // v2.9.21 (Kanha 6:31 PM Nov 4): a third tab "Share" next to Filter and Adjust
        GbLevel.Top -> listOf(GbEntry("filter", GbEntry.Kind.FILTER_ROOT), GbEntry("adjust", GbEntry.Kind.ADJUST_ROOT), GbEntry("share", GbEntry.Kind.SHARE))
        GbLevel.FilterCategories -> listOf(GbEntry("original", GbEntry.Kind.ORIGINAL)) + Presets.CATEGORIES.map { GbEntry(it, GbEntry.Kind.CATEGORY) }
        is GbLevel.FilterPresets -> Presets.inCategory(level.category).map { GbEntry(it.id, GbEntry.Kind.PRESET) }
        GbLevel.AdjustTools -> AdjustTool.ROW.map { GbEntry(it.name, GbEntry.Kind.TOOL) }
    }

    /** Wrap x into [-n/2, n/2). */
    fun wrap(x: Float, n: Int): Float {
        if (n <= 0) return 0f
        val h = n / 2f
        return x - n * floor((x + h) / n)
    }

    /** Angle (degrees, 0 = centre line, + = below) of item [index] when the ring is at [rotation] (in items). */
    fun itemAngle(index: Int, rotation: Float, n: Int): Float = wrap(index - rotation, n) * STEP_DEG

    /** The selected (centre) item index; rotation snaps to the nearest item. */
    fun selectedIndex(rotation: Float, n: Int): Int = if (n <= 0) 0 else Math.floorMod(rotation.roundToInt(), n)

    /** Where the ring comes to rest after a release: nearest item, pushed by fling velocity (items/s), max 3 items. */
    fun snapTarget(rotation: Float, velocityItemsPerSec: Float = 0f): Float {
        val push = (velocityItemsPerSec * 0.18f).coerceIn(-3f, 3f)
        return (rotation + push).roundToInt().toFloat()
    }

    /** Rotation for a finger moving [dyPx] vertically on a ring of radius [radiusPx] (finger down → items move down). */
    fun dragToRotation(dyPx: Float, radiusPx: Float): Float =
        if (radiusPx <= 0f) 0f else -dyPx / (radiusPx * (STEP_DEG * PI.toFloat() / 180f))

    /** Shortest rotation that brings [index] to the centre, starting from [rotation]. */
    fun rotationFor(index: Int, rotation: Float, n: Int): Float = rotation + wrap(index - rotation, n)

    /** 1 at the centre line, 0 one step away (selection highlight). */
    fun proximity(angleDeg: Float): Float = (1f - abs(angleDeg) / STEP_DEG).coerceIn(0f, 1f)

    /** Fade for items near the ends of the half circle. */
    fun visibility(angleDeg: Float): Float {
        val a = abs(angleDeg)
        return (1f - (a - 78f) / (VISIBLE_DEG + 8f - 78f)).coerceIn(0f, 1f)
    }

    /** Index of the entry that shows what is applied now (so the ring opens there). */
    fun startIndex(level: GbLevel, e: AdjustState): Int {
        val ring = ring(level)
        val i = when (level) {
            GbLevel.FilterCategories -> e.filterId?.let { id -> Presets.byId(id)?.category }?.let { c -> ring.indexOfFirst { it.id == c } } ?: 0
            is GbLevel.FilterPresets -> ring.indexOfFirst { it.id == e.filterId }
            GbLevel.AdjustTools -> ring.indexOfFirst { it.id == AdjustTool.BRIGHTNESS.name }
            GbLevel.Top -> 0
        }
        return i.coerceAtLeast(0)
    }

    // ---------------- values (Ghost Player's own ranges and maths) ----------------

    fun range(v: GbValue): IntRange = when (v) {
        is GbValue.Tool -> v.tool.min.roundToInt()..v.tool.max.roundToInt()
        GbValue.FilterStrength, GbValue.AiStrength -> 0..100
    }

    /** The value control for a tool on the Adjust ring (AUTO has none: one tap). */
    fun valueFor(tool: AdjustTool): GbValue? = if (tool == AdjustTool.AUTO) null else GbValue.Tool(tool)

    fun get(e: AdjustState, v: GbValue, sub: com.ghostsensei.drive.player.adjust.SubChannel, band: Int): Int = when (v) {
        is GbValue.Tool -> when (v.tool) {
            AdjustTool.AI -> e.aiIntensity
            else -> com.ghostsensei.drive.player.adjust.ToolValues.get(e.manual, v.tool, sub, band).roundToInt()
        }
        GbValue.FilterStrength -> e.intensity
        GbValue.AiStrength -> e.aiIntensity
    }

    fun set(e: AdjustState, v: GbValue, value: Int, sub: com.ghostsensei.drive.player.adjust.SubChannel, band: Int): AdjustState {
        val r = range(v); val x = value.coerceIn(r.first, r.last)
        return when (v) {
            is GbValue.Tool -> when (v.tool) {
                AdjustTool.AI -> e.copy(aiIntensity = x)
                else -> e.copy(manual = com.ghostsensei.drive.player.adjust.ToolValues.set(e.manual, v.tool, x.toFloat(), sub, band))
            }
            GbValue.FilterStrength -> e.copy(intensity = x)
            GbValue.AiStrength -> e.copy(aiIntensity = x)
        }
    }

    fun step(value: Int, v: GbValue, up: Boolean): Int {
        val r = range(v)
        return (value + if (up) STEP else -STEP).coerceIn(r.first, r.last)
    }

    /** Press-and-hold boost: eased ramp from [start] to the max over [BOOST_HOLD_MS]. */
    fun holdRamp(start: Int, heldMs: Long, v: GbValue): Int {
        val r = range(v)
        val f = easeInOut(heldMs.toFloat() / BOOST_HOLD_MS)
        return (start + (r.last - start) * f).roundToInt().coerceIn(r.first, r.last)
    }

    fun holdProgress(heldMs: Long, totalMs: Long): Float = (heldMs.toFloat() / totalMs).coerceIn(0f, 1f)

    fun fraction(v: GbValue, value: Int): Float {
        val r = range(v)
        return ((value - r.first).toFloat() / (r.last - r.first)).coerceIn(0f, 1f)
    }

    fun valueAt(v: GbValue, fraction: Float): Int {
        val r = range(v)
        return (r.first + (r.last - r.first) * fraction.coerceIn(0f, 1f)).roundToInt()
    }

    /** Picking a filter keeps the player's default strength (80) unless one was set. */
    fun pickFilter(e: AdjustState, presetId: String?): AdjustState = e.copy(filterId = presetId)

    /** Auto = Ghost Player's Auto: AI Enhance "Same look" at its fixed preset strength. */
    fun auto(e: AdjustState, autoPreset: Int): AdjustState = e.copy(aiMode = AiMode.SAME, aiIntensity = autoPreset)

    /** Ghost Player's Color (toning) hue swatch — same rule as its controller: picking a hue turns the amount on at 30. */
    fun setToneHue(e: AdjustState, highlights: Boolean, hue: Float): AdjustState {
        val m = e.manual
        val m2 = if (highlights) m.copy(splitHighlightHue = hue) else m.copy(splitShadowHue = hue)
        return e.copy(manual = if (m2.splitAmount == 0f) m2.copy(splitAmount = 30f) else m2)
    }

    /** Nothing applied → no capture, no layer (privacy rule: release the projection). */
    fun isNeutral(e: AdjustState): Boolean = e.isNeutral

    /** v2.9.20 Reset button: every Filter + Adjust value back to ORIGINAL (the player's defaults). */
    fun resetAll(): AdjustState = AdjustState()

    /** Needs frames from the screen (AI Enhance / Auto analyse the picture) — only possible with the copy layer. */
    fun needsFrames(e: AdjustState): Boolean = e.aiMode != AiMode.OFF

    // ---------------- colour layer fallback ----------------

    /**
     * The closest single "colour on top" layer for Ghost Player's colour maths ([AdjustMath.apply]) — used where the copy
     * layer can't run. Least-squares fit of out ≈ (1−a)·in + a·C over a grid of colours. A blend can only pull colours
     * toward one colour: it can darken, tint, warm, cool and wash out; it can't brighten, sharpen or add contrast.
     */
    /** v2.9.20: a colour layer may only move overall brightness the same way as the effect (small changes don't count). */
    fun layerAgrees(effectDelta: Double, layerDelta: Double, eps: Double = 0.004): Boolean = when {
        effectDelta > eps -> layerDelta >= -eps
        effectDelta < -eps -> layerDelta <= eps
        else -> true
    }

    fun fitLayer(p: AdjustParams): GbLayer {
        if (p.isNeutral) return GbLayer.NONE
        val c = AdjustMath.coeffs(p.copy(vignette = 0f, sharpen = 0f, grain = 0f, filmGrain = 0f, clarity = 0f))
        val steps = floatArrayOf(0.05f, 0.3f, 0.55f, 0.8f, 0.97f)
        val ins = ArrayList<FloatArray>(); val outs = ArrayList<FloatArray>()
        for (r in steps) for (g in steps) for (b in steps) {
            val inp = floatArrayOf(r, g, b)
            ins += inp; outs += AdjustMath.apply(inp.copyOf(), c).let { o -> FloatArray(3) { k -> o[k].coerceIn(0f, 1f) } }
        }
        // constrained least squares: for each alpha, the best colour C in 0..1 per channel; keep the alpha with the least error
        var bestA = 0f; var bestC = FloatArray(3); var bestErr = Double.MAX_VALUE
        var ai = 0
        while (ai <= (MAX_LAYER_ALPHA * 100).roundToInt()) {
            val a = ai / 100f
            val cc = FloatArray(3)
            var err = 0.0
            for (ch in 0..2) {
                if (a <= 0f) { cc[ch] = 0f } else {
                    var sum = 0.0
                    for (n in ins.indices) sum += (outs[n][ch] - (1f - a) * ins[n][ch]) / a
                    cc[ch] = (sum / ins.size).toFloat().coerceIn(0f, 1f)
                }
                for (n in ins.indices) { val d = (1f - a) * ins[n][ch] + a * cc[ch] - outs[n][ch]; err += d * d }
            }
            if (err < bestErr - 1e-9) { bestErr = err; bestA = a; bestC = cc }
            ai++
        }
        if (bestA < MIN_VISIBLE_ALPHA) return GbLayer.NONE
        // v2.9.20: never the opposite of what the effect does — an effect that brightens (Brightness +, Exposure…) must
        // not get a layer that darkens the screen, and the other way round; then no layer at all is the honest answer.
        fun luma(v: FloatArray) = 0.299f * v[0] + 0.587f * v[1] + 0.114f * v[2]
        val effectDelta = outs.indices.sumOf { (luma(outs[it]) - luma(ins[it])).toDouble() } / outs.size
        val layerDelta = ins.indices.sumOf { n -> (bestA * (luma(bestC) - luma(ins[n]))).toDouble() } / ins.size
        if (!layerAgrees(effectDelta, layerDelta)) return GbLayer.NONE
        fun ch(i: Int) = (bestC[i] * 255).roundToInt().coerceIn(0, 255)
        return GbLayer((ch(0) shl 16) or (ch(1) shl 8) or ch(2), bestA)
    }

    // ---------------- handle ----------------

    fun snapSide(centerX: Float, screenWidth: Float): GbSide = if (centerX < screenWidth / 2f) GbSide.LEFT else GbSide.RIGHT

    fun clampY(fraction: Float): Float = fraction.coerceIn(0.08f, 0.92f)

    fun yFraction(centerYPx: Float, screenHeight: Float): Float =
        if (screenHeight <= 0f) 0.42f else clampY(centerYPx / screenHeight)

    // ---------------- v2.9.20 copy layer flow ----------------
    /**
     * Which layer the screen gets. Android 14+ uses ONLY the copy layer (Ghost Player's real effects on a live copy):
     * until its frames run — prompt open, refused, "Entire screen" rejected, sharing stopped — nothing is drawn, never a
     * colour layer that would dim the screen. v2.9.20: there is no colour layer at all any more (Android 13 and older too).
     */
    fun layerMode(neutral: Boolean, copySupported: Boolean, copyRunning: Boolean): GbLayerMode = when {
        neutral -> GbLayerMode.NONE
        copyRunning && copySupported -> GbLayerMode.COPY
        else -> GbLayerMode.WAIT   // v2.9.20 (Kanha 5:07 PM): no colour sheet ever — nothing until the real copy runs
    }

    /**
     * Ask Android's share prompt? Only for a finished pick ([finalPick]: a tap, or a slider let go — never on every
     * step of a drag), only when the copy isn't running and no prompt is open, and never within [REASK_GAP_MS] of a
     * refusal / "Entire screen" (so the prompt can't loop; it comes back only with a later pick).
     */
    const val REASK_GAP_MS = 8_000L
    fun shouldAskConsent(neutral: Boolean, copySupported: Boolean, copyRunning: Boolean, consentPending: Boolean, finalPick: Boolean, msSinceRefusal: Long): Boolean =
        !neutral && copySupported && !copyRunning && !consentPending && finalPick && msSinceRefusal >= REASK_GAP_MS

    /** What happens to a running capture: ORIGINAL keeps it paused (no second prompt); Ghost Ball off releases it. */
    fun captureOnChange(neutral: Boolean, ghostBallOn: Boolean): GbCaptureAction = when {
        !ghostBallOn -> GbCaptureAction.RELEASE
        neutral -> GbCaptureAction.KEEP_PAUSED
        else -> GbCaptureAction.KEEP_DRAWING
    }

    /** v2.9.20: sharing granted but no frame within this time → release, nothing drawn, one message. */
    const val FIRST_FRAME_MS = 2_000L
    /** "● Live" on the wheel while frames keep arriving (a still screen sends none for a while). */
    const val LIVE_WINDOW_MS = 5_000L
    fun isLive(lastFrameMs: Long, nowMs: Long): Boolean = lastFrameMs > 0L && nowMs - lastFrameMs <= LIVE_WINDOW_MS

    /** One message per refusal burst: not again within [MESSAGE_GAP_MS]. */
    const val MESSAGE_GAP_MS = 8_000L
    fun showRefusalMessage(nowMs: Long, lastShownMs: Long): Boolean = lastShownMs <= 0L || nowMs - lastShownMs >= MESSAGE_GAP_MS

    // v2.9.20 (Kanha 4:36 PM): the edge line is ~30 % thinner and ~20 % shorter (2.9.19: 9 / 4 dp wide, 60 dp long,
    // 92 dp touch window), and pulling it inward opens the ghost like a phone's edge panel.
    const val LINE_HALF_LEN_DP = 24f
    const val LINE_GLOW_W_DP = 6.3f
    const val LINE_CORE_W_DP = 2.8f
    /** Invisible touch window around the line (kept >= 24 dp wide so it's easy to grab). */
    const val LINE_TOUCH_W_DP = 26f
    const val LINE_TOUCH_H_DP = 76f
    /** An inward pull this far (dp) opens the ghost + wheel while the finger is still down. */
    const val LINE_PULL_OPEN_DP = 24f

    /**
     * Finger moving on the collapsed line. MOVE = vertical drag (moves the line along the edge, as before),
     * OPEN = pulled inward past [openPx] (left-docked → right, right-docked → left), NONE = not decided yet.
     * The dominant axis decides, after the touch slop.
     */
    fun lineMove(dx: Float, dy: Float, side: GbSide, slop: Float, openPx: Float): GbLineGesture {
        val inward = if (side == GbSide.RIGHT) -dx else dx
        return when {
            abs(dy) > slop && abs(dy) > abs(dx) -> GbLineGesture.MOVE
            inward >= openPx && abs(dx) >= abs(dy) -> GbLineGesture.OPEN
            else -> GbLineGesture.NONE
        }
    }

    /** Finger lifted on the line without a vertical drag: a tap or any inward swipe / fling opens; an outward flick doesn't. */
    fun lineReleaseOpens(dx: Float, side: GbSide, slop: Float): Boolean =
        (if (side == GbSide.RIGHT) -dx else dx) > -slop

    // ---------------- easing ----------------
    fun easeOut(x: Float): Float { val t = 1f - x.coerceIn(0f, 1f); return 1f - t * t * t }
    fun easeInOut(x: Float): Float = (0.5f - 0.5f * cos(PI.toFloat() * x.coerceIn(0f, 1f)))
    fun easeBack(x: Float, s: Float = 1.7f): Float { val t = x.coerceIn(0f, 1f) - 1f; return t * t * ((s + 1f) * t + s) + 1f }
}

/**
 * The Off button (Kanha 2:59–3:00 PM): NOT a normal wheel item. It appears on the wheel only after the ghost is held
 * for 3 full seconds; releasing earlier does nothing. Any other action (tap elsewhere, picking an item, the wheel
 * closing, auto-hide) hides it, and it stays hidden until another full 3 s hold.
 */
class GbOffGate {
    var shown: Boolean = false; private set
    private var holdStart: Long = -1L

    val holding: Boolean get() = holdStart >= 0

    fun pressGhost(nowMs: Long) { holdStart = nowMs }

    /** While still holding: true exactly once, when the 3 s are reached (Off appears). */
    fun tick(nowMs: Long): Boolean {
        if (holdStart < 0 || shown) return false
        if (nowMs - holdStart >= GhostBallLogic.OFF_HOLD_MS) { shown = true; holdStart = -1L; return true }
        return false
    }

    fun progress(nowMs: Long): Float =
        if (holdStart < 0) 0f else GhostBallLogic.holdProgress(nowMs - holdStart, GhostBallLogic.OFF_HOLD_MS)

    /** Finger lifted. Before 3 s → no Off. Returns true when the press was short enough to count as a tap. */
    fun release(nowMs: Long): Boolean {
        val was = holdStart
        if (was < 0) return false
        tick(nowMs)  // a release at/after 3 s still counts as the full hold
        holdStart = -1L
        return nowMs - was < GhostBallLogic.TAP_MAX_MS
    }

    fun cancelHold() { holdStart = -1L }

    /** Anything other than tapping Off: hide it. */
    fun dismiss() { shown = false; holdStart = -1L }

    /** Tapping Off: true when Off was really visible (then Ghost Ball turns off). */
    fun tapOff(): Boolean { val s = shown; shown = false; return s }
}

/**
 * Feedback guard for the copy layer. If Android's "Entire screen" capture was chosen, the capture contains our own
 * overlay and the effect would stack on itself every frame. While probing, the renderer draws a tiny marker in the
 * centre: magenta for [phaseFrames] frames, then green. If the captured frames show BOTH colours back (lag allowed),
 * the capture includes us → stop the copy. A still screen sends no frames: after [timeoutMs] it is "no feedback".
 */
class GbFeedbackProbe(private val phaseFrames: Int = 6, private val timeoutMs: Long = 1500L) {
    private var frames = 0
    private var seenMagenta = false
    private var seenGreen = false
    private var startMs = -1L
    var decided: Boolean = false; private set
    var feedback: Boolean = false; private set

    fun start(nowMs: Long) { if (startMs < 0) startMs = nowMs }

    /** Marker to draw on the next output frame (RGB). */
    fun marker(): Int = if (frames < phaseFrames) 0xFF00FF else 0x00FF00

    /** One captured frame: [r],[g],[b] 0..255 at the marker spot. */
    fun observe(r: Int, g: Int, b: Int) {
        if (decided) return
        if (r > 150 && b > 150 && g < 100) seenMagenta = true
        if (frames >= phaseFrames && g > 150 && r < 100 && b < 100) seenGreen = true
        frames++
        if (seenMagenta && seenGreen) { decided = true; feedback = true }
        else if (frames >= phaseFrames * 2 + 4) { decided = true; feedback = false }
    }

    /** Call now and then: a still screen gives no frames, so decide "no feedback" after the timeout. */
    fun checkTimeout(nowMs: Long): Boolean {
        if (decided || startMs < 0) return false
        if (nowMs - startMs >= timeoutMs) { decided = true; feedback = seenMagenta && seenGreen; return true }
        return false
    }
}

/** v2.9.20: what a finger on the collapsed edge line is doing. */
enum class GbLineGesture { NONE, OPEN, MOVE }

/** v2.9.20: what the screen shows for the current effect. WAIT = nothing (copy layer not running). No colour sheet mode exists. */
enum class GbLayerMode { NONE, COPY, WAIT }

/** v2.9.20: what a running capture does when the effect changes / Ghost Ball turns off. */
enum class GbCaptureAction { KEEP_DRAWING, KEEP_PAUSED, RELEASE }

/**
 * v2.9.20 copy-layer consent flow, strictly single-instance (Kanha 4:44 PM: in 2.9.19 prompts, toasts and layers piled
 * up and the screen went dark). Pure, so it is unit-tested: 100 quick effect changes → at most one Android prompt.
 * - one prompt at a time ([consentPending]); none during a drag (only a finished pick asks);
 * - a refusal / "Entire screen" → nothing on screen, at most one message, no new prompt for [GhostBallLogic.REASK_GAP_MS]
 *   and then only with a later pick.
 * v2.9.21: effect picks never ask any more — only the Share tab ([onShare]) and "Dusri app pe lagao" ([onAnotherApp]).
 */
class GbCopyFlow(private val copySupported: Boolean, private val now: () -> Long) {
    var consentPending: Boolean = false; private set
    var consentRequests: Int = 0; private set
    private var messageAt = 0L

    private var shareHintShown = false

    /**
     * An effect change. v2.9.21 (Kanha 6:31 PM Nov 4): a Filter / Adjust pick NEVER opens Android's share prompt — only
     * the Share tab does ([onShare]). The value is just set (and remembered). True = show the "Pehle Share dabao" hint
     * now: a finished pick of a real effect while nothing is captured, at most ONCE per Ghost Ball session.
     */
    fun onEffect(neutral: Boolean, finalPick: Boolean, copyRunning: Boolean): Boolean {
        if (neutral || !finalPick || copyRunning || consentPending || !copySupported || shareHintShown) return false
        shareHintShown = true
        return true
    }

    /**
     * v2.9.21 the wheel's "Share" tab: the ONLY way Android's "Share one app" prompt opens (besides "Dusri app pe
     * lagao", which uses this same flow). True = open it now; never while one is open or the copy already runs.
     */
    fun onShare(copyRunning: Boolean): Boolean {
        if (!copySupported || copyRunning || consentPending) return false
        consentPending = true; consentRequests++
        return true
    }

    /**
     * "Dusri app pe lagao" (the only re-ask besides the cases above): the running copy is ended by the caller and the
     * prompt opens once more. True = open it now (never a second one while one is open).
     */
    fun onAnotherApp(): Boolean {
        if (!copySupported || consentPending) return false
        consentPending = true; consentRequests++
        return true
    }

    /** One message at most per [GhostBallLogic.MESSAGE_GAP_MS] (no re-ask block). True = show it now. */
    fun takeMessage(): Boolean {
        val t = now()
        if (!GhostBallLogic.showRefusalMessage(t, messageAt)) return false
        messageAt = t
        return true
    }

    /** The prompt was answered "share" (the capture starts). */
    fun onGranted() { consentPending = false }

    /** Cancelled, "Entire screen", no answer, or the capture failed. True = show the one message now. */
    fun onRefused(wantMessage: Boolean): Boolean {
        consentPending = false
        val t = now()
        if (!wantMessage || !copySupported || !GhostBallLogic.showRefusalMessage(t, messageAt)) return false
        messageAt = t
        return true
    }

    fun layer(neutral: Boolean, copyRunning: Boolean): GbLayerMode = GhostBallLogic.layerMode(neutral, copySupported, copyRunning)
}

/**
 * v2.9.20 self-capture guard that needs no phone-maker callback (Kanha 4:52 PM, Xiaomi/HyperOS: "Entire screen" was not
 * caught and the copy copied itself → smeared loop). Every drawn frame carries a tiny 2×2 marker of four pure colours on
 * the screen edge away from the line. The renderer reads ONLY those four pixels back from the capture — for the first
 * [CHECK_FIRST_FRAMES] frames, then every [CHECK_EVERY_MS] — and if the marker is in the capture, the capture contains
 * Ghost Ball itself → stop at once. Nothing else is read; nothing is kept, logged or sent.
 */
object GbSelfCapture {
    /** Top-left, top-right, bottom-left, bottom-right cell (as seen on screen), RGB. */
    val COLOURS = intArrayOf(0xFF00FF, 0x00FF00, 0x0000FF, 0xFFFF00)
    const val CHECK_FIRST_FRAMES = 10
    const val CHECK_EVERY_MS = 2_000L
    /** Fraction of the screen height (from the top) where the marker sits. */
    const val Y_FRACTION = 0.55f

    /** Cell size in output px: big enough to survive the capture's downscale (≥ 3 capture px). */
    fun cellPx(outW: Int, capW: Int): Int = max(3, ceil(3f * outW / max(1, capW)).toInt())

    /** Marker's bottom-left corner in GL output coordinates (origin bottom-left) + cell size. */
    fun markerOrigin(outW: Int, outH: Int, cell: Int, rightSide: Boolean): IntArray {
        val size = 2 * cell
        val x = if (rightSide) outW - size else 0
        val yTop = (outH * Y_FRACTION).toInt()
        return intArrayOf(x, (outH - yTop - size).coerceAtLeast(0), cell)
    }

    /** Output-pixel rect (GL coords: x, y, w, h) of cell [i] (0 TL, 1 TR, 2 BL, 3 BR). */
    fun cellRect(i: Int, origin: IntArray): IntArray {
        val cell = origin[2]
        val col = i % 2; val rowFromTop = i / 2
        return intArrayOf(origin[0] + col * cell, origin[1] + (1 - rowFromTop) * cell, cell, cell)
    }

    /** Where cell [i]'s centre lands in the full-screen capture texture (GL coords). */
    fun captureSpot(i: Int, origin: IntArray, outW: Int, outH: Int, capW: Int, capH: Int): IntArray {
        val c = cellRect(i, origin)
        val cx = (c[0] + c[2] / 2f) * capW / max(1, outW)
        val cy = (c[1] + c[3] / 2f) * capH / max(1, outH)
        return intArrayOf(cx.toInt().coerceIn(0, max(0, capW - 1)), cy.toInt().coerceIn(0, max(0, capH - 1)))
    }

    /** [rgb] = 4 cells × (r, g, b) read from the capture. The copy window is 80 % opaque, so allow the blend. */
    fun matches(rgb: IntArray): Boolean {
        if (rgb.size < 12) return false
        for (i in 0 until 4) for (ch in 0 until 3) {
            val want = (COLOURS[i] shr (16 - 8 * ch)) and 0xFF
            val got = rgb[i * 3 + ch]
            if (want > 0 && got < 150) return false
            if (want == 0 && got > 110) return false
        }
        return true
    }

    fun shouldCheck(framesSinceStart: Int, msSinceLastCheck: Long, confirming: Boolean): Boolean =
        confirming || framesSinceStart < CHECK_FIRST_FRAMES || msSinceLastCheck >= CHECK_EVERY_MS
}

/** Two marker reads in a row (the next frame confirms the first) → stop. Marker absent → carry on. */
class GbSelfCaptureGuard {
    private var hits = 0
    val confirming: Boolean get() = hits > 0
    /** Returns true when the copy must stop now. */
    fun onRead(markerFound: Boolean): Boolean {
        hits = if (markerFound) hits + 1 else 0
        return hits >= 2
    }
}

/**
 * v2.9.20 (Kanha 4:58 PM: the copy sat lower than the real app → double image). Where the captured content goes on the
 * real screen, in px from the display's top-left. The overlay window covers the whole display (no inset fitting), so
 * status / navigation bar insets never move the picture. Content of the display's own shape fills it exactly; other
 * shapes are fitted without stretching, top-left anchored. Unknown size → nothing is drawn.
 */
object GbCopyPlacement {
    fun place(screenW: Int, screenH: Int, contentW: Int, contentH: Int): IntArray {
        if (screenW <= 0 || screenH <= 0 || contentW <= 0 || contentH <= 0) return intArrayOf(0, 0, 0, 0)
        val sa = screenW.toFloat() / screenH; val ca = contentW.toFloat() / contentH
        if (kotlin.math.abs(sa - ca) / sa <= 0.03f) return intArrayOf(0, 0, screenW, screenH)
        val k = min(screenW.toFloat() / contentW, screenH.toFloat() / contentH)
        return intArrayOf(0, 0, (contentW * k).roundToInt(), (contentH * k).roundToInt())
    }

    /** The same rect as a GL viewport (origin bottom-left). */
    fun viewport(rect: IntArray, outH: Int): IntArray = intArrayOf(rect[0], outH - rect[1] - rect[3], rect[2], rect[3])

    /** Capture buffer size for the content: same shape, short side at most 1080 px, even numbers. */
    fun captureSize(contentW: Int, contentH: Int): IntArray {
        val short = min(contentW, contentH)
        val k = if (short <= 1080) 1.0 else 1080.0 / short
        return intArrayOf(max(2, (contentW * k / 2).roundToInt() * 2), max(2, (contentH * k / 2).roundToInt() * 2))
    }
}

/**
 * v2.9.20: the copy window may be at most ~80 % opaque (Android's touch rule for overlays of other apps). What you see is
 * a·out + (1−a)·real; drawing out = (effect − (1−a)·original) / a makes it the effect itself, and the original when
 * nothing is applied. Same maths as GhostBallShaders.COMP_FRAGMENT.
 */
object GbWindowMix {
    fun alpha(windowAlpha: Float): Float = windowAlpha.coerceIn(0.5f, 1f)
    fun out(effect: Float, original: Float, windowAlpha: Float): Float {
        val a = alpha(windowAlpha)
        return ((effect - (1f - a) * original) / a).coerceIn(0f, 1f)
    }
    fun seen(out: Float, real: Float, windowAlpha: Float): Float { val a = alpha(windowAlpha); return a * out + (1f - a) * real }
}

/**
 * v2.9.20 (Kanha 5:05 PM: "sirf logo hai, pehchan nahi ho rahi"). Wheel previews: every filter item shows that filter on
 * one built-in sample picture (a colourful gradient made in code — no user content), rendered once on the CPU with the
 * player's own colour maths ([AdjustMath]) and cached; ORIGINAL shows the untouched sample. Adjust tools get icons.
 */
object GbThumbs {
    const val SIZE = 40

    /** The sample: a hue sweep (left→right) with light→dark (top→bottom) and a grey ramp along the bottom. RGB ints. */
    fun sample(size: Int = SIZE): IntArray = IntArray(size * size) { i ->
        val x = i % size; val y = i / size
        val fx = x / (size - 1f); val fy = y / (size - 1f)
        if (fy > 0.82f) { val v = (fx * 255).roundToInt(); (v shl 16) or (v shl 8) or v }
        else {
            val h = fx * 6f; val s = 0.65f; val v = 0.95f - fy * 0.6f
            val k = floor(h).toInt() % 6; val f = h - floor(h)
            val p = v * (1 - s); val q = v * (1 - s * f); val t = v * (1 - s * (1 - f))
            val (r, gg, b) = when (k) { 0 -> Triple(v, t, p); 1 -> Triple(q, v, p); 2 -> Triple(p, v, t); 3 -> Triple(p, q, v); 4 -> Triple(t, p, v); else -> Triple(v, p, q) }
            ((r * 255).roundToInt() shl 16) or ((gg * 255).roundToInt() shl 8) or (b * 255).roundToInt()
        }
    }

    /** The sample through [params] (same colour maths as the player). RGB ints. */
    fun render(params: AdjustParams, size: Int = SIZE): IntArray {
        val src = sample(size)
        val c = AdjustMath.coeffs(params)
        val px = FloatArray(3)
        return IntArray(src.size) { i ->
            val v = src[i]
            px[0] = ((v shr 16) and 0xFF) / 255f; px[1] = ((v shr 8) and 0xFF) / 255f; px[2] = (v and 0xFF) / 255f
            val o = AdjustMath.apply(px, c)
            ((o[0].coerceIn(0f, 1f) * 255).roundToInt() shl 16) or ((o[1].coerceIn(0f, 1f) * 255).roundToInt() shl 8) or (o[2].coerceIn(0f, 1f) * 255).roundToInt()
        }
    }

    /** What a wheel item previews: a filter at its default strength, a category's first filter, ORIGINAL untouched. */
    fun paramsFor(e: GbEntry): AdjustParams? = when (e.kind) {
        GbEntry.Kind.PRESET -> Presets.byId(e.id)?.let { AdjustState(filterId = it.id).effective() }
        GbEntry.Kind.CATEGORY -> Presets.inCategory(e.id).firstOrNull()?.let { AdjustState(filterId = it.id).effective() }
        GbEntry.Kind.ORIGINAL -> AdjustParams.NEUTRAL
        else -> null
    }

    /** Icon for every Adjust tool (none falls back to letters). */
    fun toolIcon(t: AdjustTool): String = when (t) {
        AdjustTool.BRIGHTNESS -> "BRIGHTNESS"; AdjustTool.CONTRAST -> "CONTRAST"; AdjustTool.SATURATION -> "SATURATION"
        AdjustTool.WARMTH -> "WARMTH"; AdjustTool.SHARPEN -> "SHARP"; AdjustTool.AI -> "SPARK"; AdjustTool.AUTO -> "AUTO"
        AdjustTool.TINT -> "TINT"; AdjustTool.CURVE -> "CURVE"; AdjustTool.HSL -> "HSL"; AdjustTool.FADE -> "FADE"
        AdjustTool.HIGHLIGHT -> "HIGHLIGHT"; AdjustTool.SHADOW -> "SHADOW"; AdjustTool.TONE, AdjustTool.COLOR -> "TONE"
        AdjustTool.HUE -> "HUE"; AdjustTool.VIGNETTE -> "VIGNETTE"; AdjustTool.GRAIN -> "GRAIN"; AdjustTool.FILM_GRAIN -> "FILM"
    }
}


/**
 * v2.9.21 (Kanha 6:31 PM Nov 4): Ghost Ball needs Android 14+ (API 34, "Share one app" capture). On Android 13 and
 * older the Settings switch is shown disabled with a one-line reason and the service is never started (not from the
 * switch, not after a reboot / app update).
 */
object GbSupport {
    const val MIN_SDK = 34
    fun supported(sdkInt: Int): Boolean = sdkInt >= MIN_SDK
}

/**
 * v2.9.21 lite mode for low-end phones: Android's low-RAM flag, OR total RAM under 3 GB, OR OpenGL ES below 3.0.
 * Lite = the capture at half resolution and at most 30 fps. Unknown values (0) never count as low-end.
 */
object GbLite {
    const val MIN_RAM_BYTES = 3L * 1024L * 1024L * 1024L
    /** OpenGL ES 3.0 as Android reports it (ConfigurationInfo.reqGlEsVersion: major << 16 | minor). */
    const val MIN_GLES = 0x30000
    const val MAX_FPS = 30
    /** Frames closer together than this are not drawn in lite mode (30 fps, with a little room for vsync jitter). */
    const val MIN_FRAME_GAP_MS = 30L
    /** One frame of the copy every 1000 / 30 ms. */
    const val FRAME_SLOT_MS = 1000L / MAX_FPS

    fun isLowEnd(lowRamDevice: Boolean, totalRamBytes: Long, glEsVersion: Int): Boolean =
        lowRamDevice || (totalRamBytes in 1 until MIN_RAM_BYTES) || (glEsVersion in 1 until MIN_GLES)

    /** Capture size: half of [w] × [h] in lite mode (even numbers, as the encoder wants), else unchanged. */
    fun captureSize(w: Int, h: Int, lite: Boolean): IntArray =
        if (!lite) intArrayOf(w, h) else intArrayOf(max(2, w / 4 * 2), max(2, h / 4 * 2))

    /** Draw this incoming frame now? Lite mode skips frames that come sooner than [MIN_FRAME_GAP_MS] after the last drawn one. */
    fun drawNow(lite: Boolean, nowMs: Long, lastDrawMs: Long): Boolean =
        !lite || lastDrawMs <= 0L || nowMs - lastDrawMs >= MIN_FRAME_GAP_MS
}

/**
 * v2.9.21: "Ye phone thoda slow hai, effect halka chalega" — shown ONCE when (in lite mode) every frame took longer than
 * [SLOW_MS] to render for [FOR_MS] straight. A fast frame, or a pause of more than [GAP_MS] between frames, starts over.
 */
class GbSlowFrameWatch(alreadyWarned: Boolean = false) {
    var warned: Boolean = alreadyWarned; private set
    private var slowSince = -1L
    private var lastAt = -1L

    /** One frame took [renderMs] to draw, finished at [nowMs]. True = show the message now (only ever once). */
    fun onFrame(renderMs: Long, nowMs: Long): Boolean {
        if (warned) return false
        if (renderMs <= SLOW_MS || (lastAt >= 0L && nowMs - lastAt > GAP_MS)) slowSince = -1L
        lastAt = nowMs
        if (renderMs <= SLOW_MS) return false
        if (slowSince < 0L) { slowSince = nowMs; return false }
        if (nowMs - slowSince >= FOR_MS) { warned = true; return true }
        return false
    }

    companion object {
        const val SLOW_MS = 50L
        const val FOR_MS = 3_000L
        const val GAP_MS = 1_000L
    }
}
