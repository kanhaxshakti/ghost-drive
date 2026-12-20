package com.ghostsensei.drive.ghostball

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.text.TextPaint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import com.ghostsensei.drive.R
import com.ghostsensei.drive.player.adjust.AdjustMath
import com.ghostsensei.drive.player.adjust.AdjustTool
import com.ghostsensei.drive.player.adjust.AiMode
import com.ghostsensei.drive.player.adjust.AutoGrade
import com.ghostsensei.drive.player.adjust.Presets
import com.ghostsensei.drive.player.adjust.SubChannel
import com.ghostsensei.drive.player.adjust.ToneColors
import com.ghostsensei.drive.player.adjust.toolLabel
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * v2.9.19 Ghost Ball overlay view. Collapsed: a thin straight line at the screen edge (small window). Expanded
 * (full-screen window): the ghost slides out with the half-circle wheel, like the approved concept demo. Rings:
 * Filter / Adjust → Ghost Player's filter categories → their looks, or Ghost Player's Adjust tools → arc slider.
 */
@SuppressLint("ViewConstructor")
class GhostBallView(context: Context, private val host: Host) : View(context) {

    interface Host {
        val settings: GbSettings
        /** New values from the wheel; [persist] = save now (false while a finger is still dragging). */
        fun onSettings(s: GbSettings, persist: Boolean)
        fun requestExpanded()
        fun requestCollapsed()
        fun dragAlongEdge(rawY: Float)
        fun dragFree(rawX: Float, rawY: Float)
        fun dragEnd(rawX: Float, rawY: Float, free: Boolean)
        fun copyLayerSupported(): Boolean
        fun copyLayerRunning(): Boolean
        /** v2.9.20: copy-layer frames are arriving right now ("● Live" on the wheel). */
        fun copyLive(): Boolean
        /** v2.9.20 "Dusri app pe lagao": end the current copy and ask Android's prompt again (pick another app). */
        fun useOnAnotherApp()
        /** v2.9.21 the "Share" tab: the ONLY thing that opens Android's "Share one app" prompt. */
        fun requestShare()
        /** The Off button was tapped (after the 3 s hold): stop everything. */
        fun turnOff()
    }

    private enum class Mode { RING, VALUE, INFO }

    private val dp = resources.displayMetrics.density
    private val sp = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics).coerceAtMost(dp * 1.3f)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    /** True while the window is full screen. Set by the service. */
    var expanded = false
        private set

    // ---------- state ----------
    private var openP = 0f
    private var opening = false
    private var ringP = 1f
    private var controlP = 0f
    private var offP = 0f
    private var level: GbLevel = GbLevel.Top
    private var entries: List<GbEntry> = GhostBallLogic.ring(GbLevel.Top)
    private var rotation = 0f
    private var mode = Mode.RING
    private var value: GbValue = GbValue.FilterStrength
    private var sub: SubChannel = SubChannel.S
    private var band = 0
    private var toneHighlights = false
    private var infoText = ""
    private val offGate = GbOffGate()
    private var openAnim: ValueAnimator? = null
    private var controlAnim: ValueAnimator? = null
    private var rotAnim: ValueAnimator? = null
    private var offAnim: ValueAnimator? = null
    private var ringAnim: ValueAnimator? = null
    private var pendingOpen = false
    private var tapFlashItem = -1
    private var tapFlash = 0f

    // ---------- paints ----------
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val path = Path()
    private val rect = RectF()
    private val ghostLogo: Drawable? = runCatching { ContextCompat.getDrawable(context, R.drawable.ic_launcher_foreground)?.mutate() }.getOrNull()

    private val purple = 0xFF8B5CF6.toInt()
    private val purpleLight = 0xFFB794FF.toInt()
    private val purpleDark = 0xFF6D28D9.toInt()
    private val glass = 0xFF0E0820.toInt()
    private val chipBg = 0xFF1C1A26.toInt()
    private val offRed = 0xFFE5484D.toInt()
    /** Ghost Player's HSL band colours (BAND_COLORS in its panel). */
    private val bandColors = intArrayOf(0xFFFF4D4D.toInt(), 0xFFFF922B.toInt(), 0xFFFFD43B.toInt(), 0xFF51CF66.toInt(),
        0xFF3BC9DB.toInt(), 0xFF4C6EF5.toInt(), 0xFF9775FA.toInt(), 0xFFE64980.toInt())

    init { isHapticFeedbackEnabled = true }

    private val effect get() = host.settings.effect
    private fun setEffect(e: com.ghostsensei.drive.player.adjust.AdjustState, persist: Boolean) {
        if (e != effect || persist) host.onSettings(host.settings.copy(effect = e), persist)
        invalidate()
    }

    // ===================================================================== geometry
    private val side get() = host.settings.side
    private val inward get() = if (side == GbSide.RIGHT) -1f else 1f
    private val wheelR: Float get() = min(128 * dp, (height - 150 * dp) / 2f).coerceAtLeast(84 * dp)
    private val ghostR get() = 25 * dp
    private val itemR get() = 22 * dp
    private val handleY get() = host.settings.yFraction * height
    private val ghostRestX get() = if (side == GbSide.RIGHT) width - 42 * dp else 42 * dp
    private val edgeX get() = if (side == GbSide.RIGHT) width.toFloat() else 0f
    private val ghostRestY: Float get() {
        val r = wheelR
        val lo = r + 74 * dp; val hi = height - r - 74 * dp
        return if (hi < lo) height / 2f else handleY.coerceIn(lo, hi)
    }
    private fun eOpen() = GhostBallLogic.easeOut(openP)
    private fun gx() = lerp(edgeX, ghostRestX, eOpen())
    private fun gy() = lerp(handleY, ghostRestY, eOpen())
    private fun canvasAngle(rel: Float) = if (side == GbSide.RIGHT) 180f - rel else rel
    private fun pointAt(rel: Float, r: Float, out: FloatArray) {
        val a = Math.toRadians(canvasAngle(rel).toDouble())
        out[0] = gx() + r * cos(a).toFloat(); out[1] = gy() + r * sin(a).toFloat()
    }
    private val pt = FloatArray(2)

    // ===================================================================== public (service)
    fun setExpandedWindow(full: Boolean) {
        expanded = full
        if (!full) { openP = 0f; controlP = 0f; offP = 0f; mode = Mode.RING; offGate.dismiss() }
        invalidate()
    }

    fun open() {
        if (openAnim?.isRunning == true && opening) return
        enterLevel(GbLevel.Top, animate = false)
        pendingOpen = true
        if (expanded && width > 200 * dp) startOpen()
        else postDelayed({ if (pendingOpen) startOpen() }, 120)
    }

    fun close(immediate: Boolean = false) {
        removeCallbacks(idleRunnable)
        if (offGate.shown) dismissOff()
        pendingOpen = false
        if (!expanded) return
        if (immediate) { openAnim?.cancel(); openP = 0f; host.requestCollapsed(); return }
        if (!opening && openAnim?.isRunning == true) return
        opening = false
        openAnim?.cancel()
        animateControl(0f, 160)
        openAnim = ValueAnimator.ofFloat(openP, 0f).apply {
            duration = (300 * openP).toLong().coerceAtLeast(120)
            interpolator = DecelerateInterpolator(1.4f)
            addUpdateListener { openP = it.animatedValue as Float; invalidate() }
            addListener(object : AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) { if (!cancelled) { mode = Mode.RING; host.requestCollapsed() } }
            })
            start()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (pendingOpen && expanded && w > 200 * dp) startOpen()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (expanded) bumpIdle()
    }

    private fun startOpen() {
        pendingOpen = false
        opening = true
        mode = Mode.RING; controlP = 0f
        openAnim?.cancel()
        openAnim = ValueAnimator.ofFloat(openP, 1f).apply {
            duration = 460
            interpolator = LinearInterpolator()
            addUpdateListener { openP = it.animatedValue as Float; invalidate() }
            start()
        }
        bumpIdle()
    }

    private fun enterLevel(l: GbLevel, animate: Boolean = true) {
        level = l
        entries = GhostBallLogic.ring(l)
        rotation = GhostBallLogic.startIndex(l, effect).toFloat()
        mode = Mode.RING; controlP = 0f
        ringAnim?.cancel()
        if (animate) {
            ringP = 0f
            ringAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 380; interpolator = LinearInterpolator()
                addUpdateListener { ringP = it.animatedValue as Float; invalidate() }
                start()
            }
        } else ringP = 1f
        invalidate()
    }

    // ===================================================================== idle
    private val idleRunnable = Runnable {
        if (offGate.holding || draggingWheel || draggingArc || boostStart >= 0) bumpIdle() else close()
    }
    private fun bumpIdle(ms: Long = GhostBallLogic.IDLE_COLLAPSE_MS) {
        removeCallbacks(idleRunnable)
        if (expanded) postDelayed(idleRunnable, ms)
    }

    // ===================================================================== drawing
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!expanded) { drawLine(canvas, if (side == GbSide.RIGHT) width - 5 * dp else 5 * dp, height / 2f, 1f); return }
        if (width <= 0) return
        val e = eOpen()
        val lineA = (1f - openP * 2.2f).coerceIn(0f, 1f)
        if (lineA > 0f) drawLine(canvas, if (side == GbSide.RIGHT) width - 5 * dp else 5 * dp, handleY, lineA)
        if (openP <= 0.001f) return
        val gx = gx(); val gy = gy()
        fill.shader = null
        fill.color = withA(glass, (125 * e).toInt())
        canvas.drawCircle(gx, gy, wheelR + 70 * dp, fill)
        stroke.shader = null
        stroke.strokeWidth = 1.5f * dp; stroke.color = withA(Color.WHITE, (30 * e).toInt())
        canvas.drawCircle(gx, gy, wheelR + 70 * dp, stroke)
        stroke.color = withA(Color.WHITE, (24 * e * (1f - controlP)).toInt())
        canvas.drawCircle(gx, gy, wheelR, stroke)

        drawHeading(canvas, e)
        drawRing(canvas)
        val cp = GhostBallLogic.easeOut(controlP)
        if (cp > 0.01f) when (mode) {
            Mode.VALUE -> drawValue(canvas, cp)
            Mode.INFO -> drawInfo(canvas, cp)
            Mode.RING -> {}
        }
        if (mode == Mode.RING) drawRingPills(canvas, e * (1f - cp)) else { resetPill.setEmpty(); otherAppPill.setEmpty() }
        val now = SystemClock.uptimeMillis()
        if (offGate.holding) {
            val pr = offGate.progress(now)
            if (pr > 0.12f) {
                val ra = ((pr - 0.12f) / 0.1f).coerceIn(0f, 1f)
                val rr = ghostR + 12 * dp
                stroke.strokeWidth = 4 * dp; stroke.color = withA(Color.WHITE, (55 * ra).toInt())
                canvas.drawCircle(gx, gy, rr, stroke)
                stroke.color = withA(offRed, (240 * ra).toInt())
                rect.set(gx - rr, gy - rr, gx + rr, gy + rr)
                canvas.drawArc(rect, -90f, 360f * pr, false, stroke)
            }
        }
        drawGhost(canvas, gx, gy, (0.35f + 0.65f * e), (255 * min(1f, openP * 3f)).toInt())
    }

    private fun drawLine(c: Canvas, x: Float, cy: Float, a: Float) {
        val half = GhostBallLogic.LINE_HALF_LEN_DP * dp
        stroke.shader = null
        stroke.strokeWidth = GhostBallLogic.LINE_GLOW_W_DP * dp; stroke.color = withA(purple, (70 * a).toInt())
        c.drawLine(x, cy - half, x, cy + half, stroke)
        stroke.strokeWidth = GhostBallLogic.LINE_CORE_W_DP * dp; stroke.color = withA(Color.WHITE, (215 * a).toInt())
        c.drawLine(x, cy - half, x, cy + half, stroke)
    }

    private fun drawGhost(c: Canvas, x: Float, y: Float, sc: Float, alpha: Int) {
        if (alpha <= 2) return
        val r = ghostR * sc
        fill.shader = null
        fill.color = withA(purple, (alpha * 0.45f).toInt())
        c.drawCircle(x, y, r * 1.32f, fill)
        fill.shader = RadialGradient(x - r * 0.35f, y - r * 0.4f, r * 1.6f,
            intArrayOf(withA(purpleLight, alpha), withA(0xFF7C3AED.toInt(), alpha), withA(0xFF3B1478.toInt(), alpha)),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, fill)
        fill.shader = null
        stroke.strokeWidth = 1.6f * dp; stroke.color = withA(Color.WHITE, (alpha * 0.55f).toInt())
        c.drawCircle(x, y, r - 0.8f * dp, stroke)
        ghostLogo?.let { d ->
            val k = (r * 1.15f) / 44f      // the ghost body is ~44 of the 108 viewport units
            val half = 54f * k
            d.setBounds((x - half).roundToInt(), (y - half).roundToInt(), (x + half).roundToInt(), (y + half).roundToInt())
            d.alpha = alpha
            d.draw(c)
        }
    }

    /** Where we are: "Filter", a category name, "Adjust" or a tool name. */
    private fun drawHeading(c: Canvas, e: Float) {
        val title = when {
            mode != Mode.RING -> valueTitle()
            level == GbLevel.Top -> "Ghost Ball"
            level == GbLevel.FilterCategories -> tr("Filter", "Filter", "फ़िल्टर")
            level == GbLevel.AdjustTools -> tr("Adjust", "Adjust", "एडजस्ट")
            else -> (level as? GbLevel.FilterPresets)?.category ?: ""
        }
        if (title.isEmpty()) return
        text.textAlign = Paint.Align.CENTER; text.typeface = Typeface.DEFAULT_BOLD; text.textSize = 12.5f * sp
        text.color = withA(0xFFE9E3FF.toInt(), (220 * e).toInt())
        val x = gx() + inward * (wheelR * 0.62f)
        val y = gy() - wheelR - 40 * dp
        val back = level.parent != null || mode != Mode.RING
        c.drawText((if (back) "‹ " else "") + title.uppercase(), x, y, text)
    }

    private fun valueTitle(): String = when (val v = value) {
        is GbValue.Tool -> toolLabel(v.tool)
        GbValue.FilterStrength -> Presets.byId(effect.filterId)?.name ?: tr("Filter", "Filter", "फ़िल्टर")
        GbValue.AiStrength -> toolLabel(AdjustTool.AI)
    }

    private fun drawRing(c: Canvas) {
        val n = entries.size
        val ringVis = (1f - GhostBallLogic.easeOut(controlP))
        if (ringVis <= 0.01f || n == 0) return
        val drawRot = rotation + 0.5f * GhostBallLogic.easeInOut(offP)
        val sel = GhostBallLogic.selectedIndex(rotation, n)
        val grow = openP * ringP
        for (i in 0 until n) {
            val ang = GhostBallLogic.itemAngle(i, drawRot, n)
            val vis = GhostBallLogic.visibility(ang)
            if (vis <= 0.01f) continue
            val order = abs(GhostBallLogic.wrap(i - rotation, n))
            val stg = (grow * 1.35f - order * 0.06f).coerceIn(0f, 1f)
            val ee = if (opening || ringP < 1f) GhostBallLogic.easeBack(stg, 1.5f) else GhostBallLogic.easeOut(stg)
            val r = wheelR * ee * (0.25f + 0.75f * ringVis)
            pointAt(ang, r, pt)
            val prox = GhostBallLogic.proximity(ang) * (1f - offP)
            var s = (0.8f + 0.38f * prox) * (0.4f + 0.6f * ee) * (0.75f + 0.25f * vis)
            if (i == tapFlashItem) s *= 1f + 0.18f * sin(Math.PI.toFloat() * tapFlash)
            val al = (stg * 1.5f).coerceIn(0f, 1f) * vis * ringVis * (1f - 0.55f * offP)
            drawEntry(c, entries[i], pt[0], pt[1], itemR * s, al, prox)
            if (prox < 0.5f) {
                text.textSize = 11f * sp; text.typeface = Typeface.DEFAULT; text.textAlign = Paint.Align.CENTER
                text.color = withA(Color.WHITE, (170 * al * (1f - prox * 2f)).toInt())
                c.drawText(ellipsize(entryLabel(entries[i]), 84 * dp), pt[0], pt[1] + itemR * s + 15 * dp, text)
            }
        }
        if (offP > 0.01f) {
            val ee = GhostBallLogic.easeBack(offP, 1.6f)
            pointAt(0f, wheelR * ee, pt)
            drawBubble(c, pt[0], pt[1], itemR * 1.2f * ee.coerceAtLeast(0.2f), offP * ringVis, 1f, true, null)
            drawIcon(c, "OFF", pt[0], pt[1], itemR * 1.1f, withA(Color.WHITE, (255 * offP * ringVis).toInt()))
            drawPill(c, pt[0], pt[1], itemR * 1.2f, offLabel(), (255 * offP * ringVis).toInt(), true)
        } else {
            val a = ((grow * 1.4f - 0.3f).coerceIn(0f, 1f) * ringVis * 255).toInt()
            if (a > 0) { pointAt(0f, wheelR, pt); drawPill(c, pt[0], pt[1], itemR * 1.18f, entryLabel(entries[sel]), a, false) }
        }
    }

    private fun entryLabel(e: GbEntry): String = when (e.kind) {
        GbEntry.Kind.FILTER_ROOT -> tr("Filter", "Filter", "फ़िल्टर")
        GbEntry.Kind.ADJUST_ROOT -> tr("Adjust", "Adjust", "एडजस्ट")
        GbEntry.Kind.SHARE -> tr("Share", "Share", "शेयर")
        GbEntry.Kind.ORIGINAL -> tr("ORIGINAL", "ORIGINAL", "मूल")
        GbEntry.Kind.CATEGORY -> e.id
        GbEntry.Kind.PRESET -> Presets.byId(e.id)?.name ?: e.id
        GbEntry.Kind.TOOL -> e.tool?.let { toolLabel(it) } ?: e.id
    }

    /** Is this entry what's applied now? (a small dot, like the player's "dot" under an active tool) */
    private fun entryActive(e: GbEntry): Boolean {
        val s = effect
        return when (e.kind) {
            GbEntry.Kind.FILTER_ROOT -> s.filterId != null
            GbEntry.Kind.ADJUST_ROOT -> !s.manual.isNeutral || s.aiMode != AiMode.OFF
            GbEntry.Kind.SHARE -> host.copyLayerRunning()
            GbEntry.Kind.ORIGINAL -> s.filterId == null
            GbEntry.Kind.CATEGORY -> Presets.byId(s.filterId)?.category == e.id
            GbEntry.Kind.PRESET -> s.filterId == e.id
            GbEntry.Kind.TOOL -> when (val t = e.tool) { null -> false; AdjustTool.AI -> s.aiMode != AiMode.OFF; else -> s.manual.isToolActive(t) }
        }
    }

    private fun drawEntry(c: Canvas, e: GbEntry, x: Float, y: Float, r: Float, al: Float, prox: Float) {
        if (al <= 0.01f) return
        val swatch: Int? = when (e.kind) {
            GbEntry.Kind.CATEGORY -> (Presets.CATEGORY_COLORS[e.id] ?: 0xFF7C5CFF).toInt()
            GbEntry.Kind.PRESET -> (Presets.CATEGORY_COLORS[Presets.byId(e.id)?.category] ?: 0xFF7C5CFF).toInt()
            else -> null
        }
        drawBubble(c, x, y, r, al, prox, false, swatch)
        val col = withA(Color.WHITE, (255 * al).toInt())
        when (e.kind) {
            GbEntry.Kind.FILTER_ROOT -> drawIcon(c, "PRESETS", x, y, r * 0.95f, col)
            GbEntry.Kind.ADJUST_ROOT -> drawIcon(c, "ADJUST", x, y, r * 0.95f, col)
            GbEntry.Kind.SHARE -> drawIcon(c, "SHARE", x, y, r * 0.95f, col)
            // v2.9.20: filters show a real preview of the filter on a sample picture (ORIGINAL = the untouched sample)
            GbEntry.Kind.ORIGINAL, GbEntry.Kind.CATEGORY, GbEntry.Kind.PRESET ->
                if (!drawThumb(c, e, x, y, r, al)) drawGlyph(c, initials(entryLabel(e)), x, y, r, col)
            // v2.9.20: every Adjust tool has an icon for what it does + its current value
            GbEntry.Kind.TOOL -> {
                val t = e.tool
                val v = t?.let { toolValueText(it) }
                if (t != null) drawIcon(c, GbThumbs.toolIcon(t), x, if (v != null) y - r * 0.14f else y, r * (if (v != null) 0.78f else 0.95f), col)
                if (v != null) {
                    text.textAlign = Paint.Align.CENTER; text.typeface = Typeface.DEFAULT_BOLD; text.textSize = r * 0.36f; text.color = col
                    c.drawText(v, x, y + r * 0.72f, text)
                }
            }
        }
        if (entryActive(e)) {
            // v2.9.20: the selected item gets a highlight ring
            stroke.shader = null; stroke.strokeWidth = 2.2f * dp; stroke.color = withA(0xFF22D3EE.toInt(), (230 * al).toInt())
            c.drawCircle(x, y, r + 2.5f * dp, stroke)
            fill.shader = null; fill.color = withA(0xFF22D3EE.toInt(), (255 * al).toInt())
            c.drawCircle(x + r * 0.72f, y - r * 0.72f, 3.6f * dp, fill)
        }
    }

    // ---------- v2.9.20 filter previews (built-in sample picture, cached) ----------
    private val thumbs = HashMap<String, android.graphics.Bitmap>()
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val thumbClip = Path()
    private fun thumbFor(e: GbEntry): android.graphics.Bitmap? {
        val key = e.kind.name + ":" + e.id
        thumbs[key]?.let { return it }
        val p = GbThumbs.paramsFor(e) ?: return null
        val px = GbThumbs.render(p)
        for (i in px.indices) px[i] = px[i] or (0xFF shl 24)
        val b = runCatching { android.graphics.Bitmap.createBitmap(px, GbThumbs.SIZE, GbThumbs.SIZE, android.graphics.Bitmap.Config.ARGB_8888) }.getOrNull() ?: return null
        thumbs[key] = b
        return b
    }

    private fun drawThumb(c: Canvas, e: GbEntry, x: Float, y: Float, r: Float, al: Float): Boolean {
        val b = thumbFor(e) ?: return false
        val rr = r * 0.9f
        thumbClip.reset(); thumbClip.addCircle(x, y, rr, Path.Direction.CW)
        c.save(); c.clipPath(thumbClip)
        rect.set(x - rr, y - rr, x + rr, y + rr)
        thumbPaint.alpha = (255 * al).toInt()
        c.drawBitmap(b, null, rect, thumbPaint)
        c.restore()
        return true
    }

    /** The tool's current value as shown on its item ("+20"), or null when it's at zero. */
    private fun toolValueText(t: AdjustTool): String? {
        val s = effect
        val v = when (t) {
            AdjustTool.AI -> if (s.aiMode != AiMode.OFF) s.aiIntensity.toFloat() else 0f
            AdjustTool.AUTO -> 0f
            else -> com.ghostsensei.drive.player.adjust.ToolValues.get(s.manual, t)
        }
        val n = v.roundToInt()
        return when { n == 0 -> null; n > 0 && t.min < 0f -> "+$n"; else -> "$n" }
    }

    private fun initials(name: String): String {
        val w = name.trim().split(' ', '/').filter { it.isNotEmpty() }
        return when {
            w.isEmpty() -> ""
            w.size >= 2 && w[1].first().isDigit() -> w[0].take(1).uppercase() + w[1].take(2)
            w.size >= 2 -> (w[0].take(1) + w[1].take(1)).uppercase()
            else -> w[0].take(2).let { it.take(1).uppercase() + it.drop(1).lowercase() }
        }
    }

    private fun drawGlyph(c: Canvas, g: String, x: Float, y: Float, r: Float, col: Int) {
        text.textAlign = Paint.Align.CENTER; text.typeface = Typeface.DEFAULT_BOLD
        text.textSize = (if (g.length >= 3) r * 0.62f else r * 0.78f)
        text.color = col
        c.drawText(g, x, y + text.textSize * 0.36f, text)
    }

    private fun drawBubble(c: Canvas, x: Float, y: Float, r: Float, al: Float, prox: Float, off: Boolean, swatch: Int?) {
        if (al <= 0.01f) return
        fill.shader = null
        if (prox > 0.05f) { fill.color = withA(if (off) offRed else purple, (110 * prox * al).toInt()); c.drawCircle(x, y, r * 1.32f, fill) }
        fill.color = withA(swatch ?: chipBg, ((if (swatch != null) 150 else 170) * al).toInt()); c.drawCircle(x, y, r, fill)
        if (prox > 0.01f) {
            val a = (255 * prox * al).toInt()
            fill.shader = if (off) RadialGradient(x - r * 0.3f, y - r * 0.4f, r * 1.7f, withA(0xFFFF8A8E.toInt(), a), withA(0xFFB4232A.toInt(), a), Shader.TileMode.CLAMP)
            else RadialGradient(x - r * 0.3f, y - r * 0.4f, r * 1.7f, withA(purpleLight, a), withA(purpleDark, a), Shader.TileMode.CLAMP)
            c.drawCircle(x, y, r, fill); fill.shader = null
        }
        stroke.shader = null
        stroke.strokeWidth = 1.4f * dp; stroke.color = withA(Color.WHITE, ((50 + 160 * prox) * al).toInt())
        c.drawCircle(x, y, r, stroke)
    }

    /** The label pill next to the centre item, on the inward side. */
    private fun drawPill(c: Canvas, ix: Float, iy: Float, itemRadius: Float, label: String, a: Int, off: Boolean) {
        if (a <= 0 || label.isEmpty()) return
        text.textSize = 16f * sp; text.typeface = Typeface.DEFAULT_BOLD; text.textAlign = Paint.Align.LEFT
        val maxW = (if (side == GbSide.RIGHT) ix - itemRadius - 34 * dp else width - ix - itemRadius - 34 * dp) - 8 * dp
        val tw = min(text.measureText(label), maxW.coerceAtLeast(40 * dp))
        val h = 36 * dp; val w = tw + 30 * dp
        val start = ix + inward * (itemRadius + 14 * dp)
        val l = if (inward > 0) start else start - w
        rect.set(l, iy - h / 2, l + w, iy + h / 2)
        fill.shader = null; fill.color = withA(if (off) 0xFF2A0E12.toInt() else 0xFF120A24.toInt(), (a * 0.88f).toInt())
        c.drawRoundRect(rect, h / 2, h / 2, fill)
        stroke.strokeWidth = 1.3f * dp; stroke.color = withA(if (off) offRed else 0xFFA78BFA.toInt(), (a * 0.85f).toInt())
        c.drawRoundRect(rect, h / 2, h / 2, stroke)
        path.reset()
        val tipX = start - inward * 1 * dp
        path.moveTo(tipX, iy - 6 * dp); path.lineTo(tipX - inward * 8 * dp, iy); path.lineTo(tipX, iy + 6 * dp); path.close()
        fill.color = withA(if (off) offRed else 0xFFA78BFA.toInt(), (a * 0.85f).toInt()); c.drawPath(path, fill)
        text.color = withA(Color.WHITE, a)
        c.drawText(ellipsize(label, tw), rect.left + 15 * dp, iy + text.textSize * 0.36f, text)
    }

    // ---------- v2.9.20 pills under the wheel: Reset (any effect on) + "Dusri app pe lagao" (copy layer running) ----------
    private val resetPill = RectF()
    private val otherAppPill = RectF()
    private fun drawRingPills(c: Canvas, a: Float) {
        resetPill.setEmpty(); otherAppPill.setEmpty()
        if (a <= 0.01f) return
        if (host.copyLive()) {
            // v2.9.20: tiny status so it's clear the copy is really working
            text.textSize = 11 * sp; text.typeface = Typeface.DEFAULT_BOLD; text.textAlign = Paint.Align.CENTER
            text.color = withA(0xFF4ADE80.toInt(), (235 * a).toInt())
            c.drawText(tr("● Live", "● Live", "● लाइव"), gx() + inward * (wheelR * 0.62f), gy() + wheelR + 22 * dp, text)
            postInvalidateDelayed(1000)
        } else if (!effect.isNeutral && host.copyLayerSupported() && !host.copyLayerRunning()) {
            // v2.9.21: an effect is chosen (remembered) but nothing is shared yet → small hint where "● Live" would be
            text.textSize = 11 * sp; text.typeface = Typeface.DEFAULT_BOLD; text.textAlign = Paint.Align.CENTER
            text.color = withA(0xFFFBBF24.toInt(), (235 * a).toInt())
            c.drawText(tr("Tap Share first", "Pehle Share dabao", "पहले Share दबाएँ"), gx() + inward * (wheelR * 0.62f), gy() + wheelR + 22 * dp, text)
        }
        var top = gy() + wheelR + 30 * dp
        if (!effect.isNeutral) { drawPill(c, a, tr("Reset", "Reset", "रीसेट"), top, resetPill); top += 42 * dp }
        if (host.copyLayerRunning()) drawPill(c, a, tr("Use on another app", "Dusri app pe lagao", "दूसरी ऐप पर लगाएँ"), top, otherAppPill)
    }

    private fun drawPill(c: Canvas, a: Float, label: String, top: Float, out: RectF) {
        text.textSize = 13 * sp; text.typeface = Typeface.DEFAULT_BOLD; text.textAlign = Paint.Align.CENTER
        val cx = gx() + inward * (wheelR * 0.62f)
        val maxW = (if (inward > 0) width - cx else cx) * 2f - 24 * dp
        val tw = min(text.measureText(label), maxW)
        out.set(cx - tw / 2 - 14 * dp, top, cx + tw / 2 + 14 * dp, top + 32 * dp)
        fill.shader = null; fill.color = withA(0xFF0B0616.toInt(), (200 * a).toInt())
        c.drawRoundRect(out, 16 * dp, 16 * dp, fill)
        stroke.shader = null; stroke.strokeWidth = 1.2f * dp; stroke.color = withA(Color.WHITE, (90 * a).toInt())
        c.drawRoundRect(out, 16 * dp, 16 * dp, stroke)
        text.color = withA(Color.WHITE, (240 * a).toInt())
        c.drawText(ellipsize(label, tw), cx, top + 21 * dp, text)
    }

    // ---------- value control (arc slider) ----------
    private val sliderSpan = 140f
    private fun sliderRel(f: Float) = sliderSpan / 2f - sliderSpan * f
    private fun valuePillCenter(out: FloatArray) { out[0] = gx() + inward * (wheelR + 72 * dp); out[1] = gy() }
    private val pillW get() = 104 * dp
    private val pillH get() = 56 * dp
    private fun minusCenter(out: FloatArray) { valuePillCenter(out); out[0] += inward * (pillW / 2 + 26 * dp) }
    private fun currentValue(): Int = GhostBallLogic.get(effect, value, sub, band)
    private fun setValue(v: Int, persist: Boolean) { setEffect(GhostBallLogic.set(effect, value, v, sub, band), persist) }

    /** Chip rows above the value pill (AI modes, HSL channel + bands, Color shadows/highlights + hues). */
    private class Chip(val label: String, val color: Int?, val selected: Boolean, val action: () -> Unit)
    private val chipRects = ArrayList<Pair<RectF, () -> Unit>>()

    private fun chipRows(): List<List<Chip>> {
        val v = value as? GbValue.Tool ?: return emptyList()
        val e = effect
        return when (v.tool) {
            AdjustTool.AI -> listOf(listOf(
                Chip(tr("Off", "Off", "बंद"), null, e.aiMode == AiMode.OFF) { setEffect(e.copy(aiMode = AiMode.OFF), true) },
                Chip(tr("Same look", "Ek jaisa", "एक जैसा"), null, e.aiMode == AiMode.SAME) { setEffect(e.copy(aiMode = AiMode.SAME), true) },
                Chip(tr("Per scene", "Har scene", "हर सीन"), null, e.aiMode == AiMode.PER_SCENE) { setEffect(e.copy(aiMode = AiMode.PER_SCENE), true) },
            ), listOf(Chip((if (e.hdBoost) "✓ " else "") + "HD Boost", null, e.hdBoost) { setEffect(e.copy(hdBoost = !e.hdBoost), true) }))
            AdjustTool.HSL -> listOf(
                listOf(SubChannel.H to tr("Hue", "Hue", "ह्यू"), SubChannel.S to tr("Saturation", "Saturation", "संतृप्ति"), SubChannel.L to tr("Luminance", "Luminance", "चमक"))
                    .map { (s, l) -> Chip(l, null, sub == s) { sub = s; invalidate() } },
                List(8) { i -> Chip("", bandColors[i], band == i) { band = i; invalidate() } },
            )
            AdjustTool.TONE -> listOf(
                listOf(Chip(tr("Shadows", "Shadows", "छाया"), null, !toneHighlights) { toneHighlights = false; sub = SubChannel.TONE_SH; invalidate() },
                    Chip(tr("Highlights", "Highlights", "हाइलाइट"), null, toneHighlights) { toneHighlights = true; sub = SubChannel.TONE_HL; invalidate() }),
                ToneColors.HUES.map { h ->
                    val rgb = AdjustMath.hueToRgb(h)
                    val col = Color.rgb((rgb[0] * 255).roundToInt(), (rgb[1] * 255).roundToInt(), (rgb[2] * 255).roundToInt())
                    val cur = if (toneHighlights) e.manual.splitHighlightHue else e.manual.splitShadowHue
                    Chip("", col, e.manual.splitAmount > 0f && cur == h) { setEffect(GhostBallLogic.setToneHue(effect, toneHighlights, h), true) }
                },
            )
            else -> emptyList()
        }
    }

    private fun drawValue(c: Canvas, cp: Float) {
        val v = currentValue()
        val f = GhostBallLogic.fraction(value, v)
        val gx = gx(); val gy = gy(); val r = wheelR
        rect.set(gx - r, gy - r, gx + r, gy + r)
        val a = cp
        val startA = canvasAngle(sliderRel(0f))
        val dir = if (side == GbSide.RIGHT) 1f else -1f
        stroke.shader = null
        stroke.strokeWidth = 26 * dp; stroke.color = withA(Color.WHITE, (38 * a).toInt())
        c.drawArc(rect, startA, dir * sliderSpan * cp, false, stroke)
        stroke.strokeWidth = 1.2f * dp; stroke.color = withA(Color.WHITE, (60 * a).toInt())
        c.drawArc(rect, startA, dir * sliderSpan * cp, false, stroke)
        val range = GhostBallLogic.range(value)
        val zeroF = if (range.first < 0) GhostBallLogic.fraction(value, 0) else 0f
        val fs = sliderSpan * (f - zeroF) * cp
        stroke.strokeWidth = 26 * dp
        stroke.shader = LinearGradient(gx, gy + r, gx, gy - r, withA(0xFFA78BFA.toInt(), (200 * a).toInt()), withA(Color.WHITE, (235 * a).toInt()), Shader.TileMode.CLAMP)
        if (abs(fs) > 0.5f) c.drawArc(rect, canvasAngle(sliderRel(zeroF)), dir * fs, false, stroke)
        stroke.shader = null
        if (range.first < 0) {   // centre tick for two-sided tools
            pointAt(sliderRel(0.5f), r - 17 * dp, pt); val x0 = pt[0]; val y0 = pt[1]
            pointAt(sliderRel(0.5f), r + 17 * dp, pt)
            stroke.strokeWidth = 1.5f * dp; stroke.color = withA(Color.WHITE, (120 * a).toInt()); c.drawLine(x0, y0, pt[0], pt[1], stroke)
        }
        pointAt(sliderRel(f * cp + (1f - cp) * zeroF), r, pt)
        fill.shader = null
        fill.color = withA(0xFFC4B5FD.toInt(), (150 * a).toInt()); c.drawCircle(pt[0], pt[1], 17 * dp, fill)
        fill.color = withA(Color.WHITE, (245 * a).toInt()); c.drawCircle(pt[0], pt[1], 12 * dp, fill)

        valuePillCenter(pt)
        val vx = pt[0]; val vy = pt[1]
        rect.set(vx - pillW / 2, vy - pillH / 2, vx + pillW / 2, vy + pillH / 2)
        fill.color = withA(0xFF0B0616.toInt(), (130 * a).toInt()); c.drawRoundRect(rect, pillH / 2, pillH / 2, fill)
        stroke.strokeWidth = 1.2f * dp; stroke.color = withA(Color.WHITE, (80 * a).toInt()); c.drawRoundRect(rect, pillH / 2, pillH / 2, stroke)
        text.textAlign = Paint.Align.CENTER; text.typeface = Typeface.DEFAULT_BOLD
        text.textSize = 26f * sp; text.color = withA(Color.WHITE, (255 * a).toInt())
        c.drawText(valueText(v), vx, vy + 9.5f * sp, text)
        if (boostStart >= 0) {
            val held = SystemClock.uptimeMillis() - boostStart
            if (held >= GhostBallLogic.TAP_MAX_MS) {
                val pr = GhostBallLogic.holdProgress(held - GhostBallLogic.TAP_MAX_MS, GhostBallLogic.BOOST_HOLD_MS)
                val rr = pillW / 2 + 12 * dp
                rect.set(vx - rr, vy - rr, vx + rr, vy + rr)
                stroke.strokeWidth = 4 * dp; stroke.color = withA(Color.WHITE, (50 * a).toInt()); c.drawCircle(vx, vy, rr, stroke)
                stroke.color = withA(Color.WHITE, (235 * a).toInt())
                c.drawArc(rect, -90f, 360f * pr, false, stroke)
            }
        }
        var below = vy + pillH / 2 + 24 * dp
        if (v >= range.last) {
            text.textSize = 11f * sp; text.typeface = Typeface.DEFAULT_BOLD
            val ty = vy + pillH / 2 + 18 * dp
            rect.set(vx - 24 * dp, ty - 13 * dp, vx + 24 * dp, ty + 9 * dp)
            fill.color = withA(purple, (230 * a).toInt()); c.drawRoundRect(rect, 11 * dp, 11 * dp, fill)
            text.color = withA(Color.WHITE, (255 * a).toInt()); c.drawText("MAX", vx, ty + 1 * dp, text)
            below += 20 * dp
        }
        minusCenter(pt)
        fill.color = withA(chipBg, (190 * a).toInt()); c.drawCircle(pt[0], pt[1], 18 * dp, fill)
        stroke.strokeWidth = 1.2f * dp; stroke.color = withA(Color.WHITE, (110 * a).toInt()); c.drawCircle(pt[0], pt[1], 18 * dp, stroke)
        stroke.strokeWidth = 2.4f * dp; stroke.color = withA(Color.WHITE, (230 * a).toInt())
        c.drawLine(pt[0] - 7 * dp, pt[1], pt[0] + 7 * dp, pt[1], stroke)
        drawHintBox(c, vx, below, valueHint(), a)
        drawChipRows(c, vx, vy - pillH / 2 - 14 * dp, a)
    }

    private fun drawChipRows(c: Canvas, cx: Float, bottom: Float, a: Float) {
        chipRects.clear()
        val rows = chipRows()
        var y = bottom
        val maxW = ((if (inward > 0) width - cx else cx) - 10 * dp) * 2f
        for (row in rows.asReversed()) {
            val dots = row.all { it.label.isEmpty() }
            val h = if (dots) 26 * dp else 30 * dp
            text.textSize = 11.5f * sp; text.typeface = Typeface.DEFAULT_BOLD; text.textAlign = Paint.Align.CENTER
            val widths = row.map { if (dots) 22 * dp else text.measureText(it.label) + 20 * dp }
            val gap = 6 * dp
            var total = widths.sum() + gap * (row.size - 1)
            val scale = if (total > maxW) maxW / total else 1f
            total *= scale
            // keep the row on screen
            var x = (cx - total / 2).coerceIn(8 * dp, width - 8 * dp - total)
            val top = y - h
            row.forEachIndexed { i, chip ->
                val w = widths[i] * scale
                val r = RectF(x, top, x + w, top + h)
                if (dots) {
                    val rad = min(w, h) / 2 - 2 * dp
                    fill.shader = null; fill.color = withA(chip.color ?: Color.WHITE, (255 * a).toInt())
                    c.drawCircle(r.centerX(), r.centerY(), rad, fill)
                    if (chip.selected) { stroke.shader = null; stroke.strokeWidth = 2.2f * dp; stroke.color = withA(Color.WHITE, (255 * a).toInt()); c.drawCircle(r.centerX(), r.centerY(), rad + 1.5f * dp, stroke) }
                } else {
                    fill.shader = null; fill.color = if (chip.selected) withA(Color.WHITE, (240 * a).toInt()) else withA(0xFF0B0616.toInt(), (170 * a).toInt())
                    c.drawRoundRect(r, h / 2, h / 2, fill)
                    text.color = if (chip.selected) withA(Color.BLACK, (255 * a).toInt()) else withA(Color.WHITE, (220 * a).toInt())
                    c.drawText(ellipsize(chip.label, w - 8 * dp), r.centerX(), r.centerY() + text.textSize * 0.36f, text)
                }
                chipRects += r to chip.action
                x += w + gap * scale
            }
            y = top - 8 * dp
        }
    }

    private fun valueHint(): String {
        val t = (value as? GbValue.Tool)?.tool
        val pixelOnly = t == AdjustTool.SHARPEN || t == AdjustTool.GRAIN || t == AdjustTool.FILM_GRAIN || t == AdjustTool.VIGNETTE || t == AdjustTool.AI
        return if (pixelOnly && !host.copyLayerRunning()) tr("Works on the copy layer only", "Sirf copy layer pe chalta hai", "सिर्फ़ कॉपी लेयर पर चलता है")
        else tr("Tap +10 · Hold = Max", "Tap +10 · Hold = Max", "टैप +10 · होल्ड = मैक्स")
    }

    private fun drawHintBox(c: Canvas, cx: Float, top: Float, s: String, a: Float) {
        text.textSize = 11.5f * sp; text.typeface = Typeface.DEFAULT; text.textAlign = Paint.Align.CENTER
        val maxW = (if (inward > 0) width - cx else cx) * 2f - 16 * dp
        val tw = min(text.measureText(s), maxW)
        val x = cx.coerceIn(tw / 2 + 20 * dp, width - tw / 2 - 20 * dp)
        rect.set(x - tw / 2 - 12 * dp, top, x + tw / 2 + 12 * dp, top + 28 * dp)
        fill.shader = null; fill.color = withA(0xFF0B0616.toInt(), (160 * a).toInt()); c.drawRoundRect(rect, 14 * dp, 14 * dp, fill)
        text.color = withA(Color.WHITE, (240 * a).toInt())
        c.drawText(ellipsize(s, tw), x, top + 18.5f * dp, text)
    }

    private fun valueText(v: Int): String = if (GhostBallLogic.range(value).first < 0 && v > 0) "+$v" else "$v"

    // ---------- info card ----------
    private val infoRect = RectF()
    private fun drawInfo(c: Canvas, cp: Float) {
        text.textSize = 13f * sp; text.typeface = Typeface.DEFAULT; text.textAlign = Paint.Align.LEFT
        val w = min(240 * dp, (if (inward > 0) width - gx() else gx()) - wheelR * 0.5f - 12 * dp).coerceAtLeast(140 * dp)
        val lines = wrap(infoText, w - 28 * dp)
        val h = 28 * dp + lines.size * 18 * sp
        val start = gx() + inward * (wheelR * 0.5f)
        val l = (if (inward > 0) start else start - w).coerceIn(8 * dp, width - 8 * dp - w)
        infoRect.set(l, gy() - h / 2, l + w, gy() + h / 2)
        fill.shader = null; fill.color = withA(0xFF140C28.toInt(), (235 * cp).toInt()); c.drawRoundRect(infoRect, 20 * dp, 20 * dp, fill)
        stroke.shader = null; stroke.strokeWidth = 1.3f * dp; stroke.color = withA(0xFFA78BFA.toInt(), (140 * cp).toInt()); c.drawRoundRect(infoRect, 20 * dp, 20 * dp, stroke)
        text.color = withA(0xFFDDD6FE.toInt(), (240 * cp).toInt())
        lines.forEachIndexed { i, s -> c.drawText(s, infoRect.left + 14 * dp, infoRect.top + 14 * dp + (i + 1) * 18 * sp - 4 * sp, text) }
    }

    private fun wrap(s: String, maxW: Float): List<String> {
        val out = ArrayList<String>(); var line = ""
        for (w in s.split(' ')) {
            val t = if (line.isEmpty()) w else "$line $w"
            if (text.measureText(t) <= maxW || line.isEmpty()) line = t else { out += line; line = w }
        }
        if (line.isNotEmpty()) out += line
        return out
    }

    // ---------- icons ----------
    private fun drawIcon(c: Canvas, name: String, x: Float, y: Float, s: Float, col: Int) {
        val st = stroke; st.shader = null; st.color = col; st.strokeWidth = max(1.5f, s * 0.09f)
        val fl = fill; fl.shader = null; fl.color = col
        when (name) {
            "PRESETS" -> for ((dx, dy) in listOf(-0.17f to -0.1f, 0.17f to -0.1f, 0f to 0.17f)) c.drawCircle(x + dx * s, y + dy * s, s * 0.27f, st)
            "ADJUST" -> for ((yy, kx) in listOf(-0.28f to 0.15f, 0f to -0.18f, 0.28f to 0.05f)) {
                c.drawLine(x - s * 0.4f, y + yy * s, x + s * 0.4f, y + yy * s, st); c.drawCircle(x + kx * s * 1.6f, y + yy * s, s * 0.1f, fl)
            }
            // v2.9.21 Share tab: three linked dots (share sign)
            "SHARE" -> { val a = floatArrayOf(x + s * 0.24f, y - s * 0.28f); val b = floatArrayOf(x - s * 0.26f, y); val d = floatArrayOf(x + s * 0.24f, y + s * 0.28f)
                c.drawLine(a[0], a[1], b[0], b[1], st); c.drawLine(b[0], b[1], d[0], d[1], st)
                for (p in listOf(a, b, d)) c.drawCircle(p[0], p[1], s * 0.13f, fl) }
            "SHARP" -> { path.reset(); val k = s * 0.45f; val m = s * 0.11f
                path.moveTo(x, y - k); path.quadTo(x + m, y - m, x + k, y); path.quadTo(x + m, y + m, x, y + k); path.quadTo(x - m, y + m, x - k, y); path.quadTo(x - m, y - m, x, y - k); path.close()
                c.drawPath(path, fl) }
            "CONTRAST" -> { c.drawCircle(x, y, s * 0.38f, st); rect.set(x - s * 0.38f, y - s * 0.38f, x + s * 0.38f, y + s * 0.38f); c.drawArc(rect, -90f, 180f, true, fl) }
            "BRIGHTNESS" -> { c.drawCircle(x, y, s * 0.19f, fl)
                for (i in 0 until 8) { val a = i * Math.PI / 4; c.drawLine(x + cos(a).toFloat() * s * 0.31f, y + sin(a).toFloat() * s * 0.31f, x + cos(a).toFloat() * s * 0.45f, y + sin(a).toFloat() * s * 0.45f, st) } }
            "WARMTH" -> { rect.set(x - s * 0.1f, y - s * 0.45f, x + s * 0.1f, y + s * 0.15f); c.drawRoundRect(rect, s * 0.1f, s * 0.1f, st)
                c.drawCircle(x, y + s * 0.27f, s * 0.17f, fl); c.drawLine(x, y - s * 0.15f, x, y + s * 0.2f, st) }
            "SATURATION" -> { path.reset(); path.moveTo(x, y - s * 0.45f)
                path.cubicTo(x + s * 0.1f, y - s * 0.25f, x + s * 0.36f, y - s * 0.02f, x + s * 0.36f, y + s * 0.15f)
                rect.set(x - s * 0.36f, y - s * 0.21f, x + s * 0.36f, y + s * 0.51f); path.arcTo(rect, 0f, 180f, false)
                path.cubicTo(x - s * 0.36f, y - s * 0.02f, x - s * 0.1f, y - s * 0.25f, x, y - s * 0.45f); path.close()
                c.drawPath(path, st); c.save(); c.clipPath(path); c.drawRect(x - s * 0.5f, y + s * 0.12f, x + s * 0.5f, y + s * 0.6f, fl); c.restore() }
            "EYE_CARE" -> { // crescent moon
                path.reset(); path.addCircle(x, y, s * 0.36f, Path.Direction.CW)
                val cut = Path().apply { addCircle(x + s * 0.2f, y - s * 0.14f, s * 0.31f, Path.Direction.CW) }
                path.op(cut, Path.Op.DIFFERENCE); c.drawPath(path, fl) }
            "BLOCK" -> { c.drawCircle(x, y, s * 0.38f, st); val k = s * 0.27f; c.drawLine(x - k, y + k, x + k, y - k, st) }
            // v2.9.20 icons for the other Adjust tools
            "SPARK" -> { for ((cx, cy, k) in listOf(Triple(0f, 0.05f, 0.42f), Triple(0.3f, -0.3f, 0.18f))) { path.reset(); val px = x + cx * s; val py = y + cy * s; val m = k * s; val n = m * 0.25f
                path.moveTo(px, py - m); path.quadTo(px + n, py - n, px + m, py); path.quadTo(px + n, py + n, px, py + m); path.quadTo(px - n, py + n, px - m, py); path.quadTo(px - n, py - n, px, py - m); path.close(); c.drawPath(path, fl) } }
            "AUTO" -> { rect.set(x - s * 0.38f, y - s * 0.38f, x + s * 0.38f, y + s * 0.38f); c.drawArc(rect, -60f, 300f, false, st)
                path.reset(); path.moveTo(x + s * 0.19f, y - s * 0.46f); path.lineTo(x + s * 0.34f, y - s * 0.3f); path.lineTo(x + s * 0.12f, y - s * 0.24f); path.close(); c.drawPath(path, fl) }
            "TINT" -> { c.drawCircle(x - s * 0.14f, y, s * 0.27f, st); c.drawCircle(x + s * 0.14f, y, s * 0.27f, fl) }
            "CURVE" -> { rect.set(x - s * 0.4f, y - s * 0.4f, x + s * 0.4f, y + s * 0.4f); c.drawRect(rect, st)
                path.reset(); path.moveTo(x - s * 0.4f, y + s * 0.4f); path.cubicTo(x - s * 0.05f, y + s * 0.35f, x + s * 0.05f, y - s * 0.35f, x + s * 0.4f, y - s * 0.4f); c.drawPath(path, st) }
            "HSL" -> for (i in 0 until 3) { rect.set(x - s * 0.4f, y - s * 0.4f, x + s * 0.4f, y + s * 0.4f); c.drawArc(rect, i * 120f, 100f, false, st); c.drawCircle(x, y, s * 0.1f, fl) }
            "FADE" -> { c.drawCircle(x, y, s * 0.38f, st); for (i in 0 until 4) { val yy = y - s * 0.24f + i * s * 0.16f; c.drawLine(x - s * 0.3f + i * s * 0.03f, yy, x + s * 0.3f - i * s * 0.03f, yy, st) } }
            "HIGHLIGHT" -> { c.drawCircle(x, y, s * 0.38f, st); rect.set(x - s * 0.38f, y - s * 0.38f, x + s * 0.38f, y + s * 0.38f); c.drawArc(rect, 180f, 180f, true, fl) }
            "SHADOW" -> { c.drawCircle(x, y, s * 0.38f, st); rect.set(x - s * 0.38f, y - s * 0.38f, x + s * 0.38f, y + s * 0.38f); c.drawArc(rect, 0f, 180f, true, fl) }
            "TONE" -> { rect.set(x - s * 0.38f, y - s * 0.38f, x + s * 0.38f, y + s * 0.38f); c.drawArc(rect, 135f, 180f, true, fl); c.drawCircle(x, y, s * 0.38f, st) }
            "HUE" -> { c.drawCircle(x, y, s * 0.38f, st); c.drawCircle(x, y, s * 0.16f, st); for (i in 0 until 6) { val a = i * Math.PI / 3
                c.drawLine(x + cos(a).toFloat() * s * 0.16f, y + sin(a).toFloat() * s * 0.16f, x + cos(a).toFloat() * s * 0.38f, y + sin(a).toFloat() * s * 0.38f, st) } }
            "VIGNETTE" -> { rect.set(x - s * 0.42f, y - s * 0.34f, x + s * 0.42f, y + s * 0.34f); c.drawRect(rect, st); rect.inset(s * 0.12f, s * 0.08f); c.drawOval(rect, st) }
            "GRAIN" -> for ((dx, dy) in listOf(-0.25f to -0.2f, 0.1f to -0.28f, 0.28f to -0.05f, -0.1f to 0.02f, -0.3f to 0.22f, 0.15f to 0.25f, 0f to -0.02f)) c.drawCircle(x + dx * s, y + dy * s, s * 0.06f, fl)
            "FILM" -> { rect.set(x - s * 0.3f, y - s * 0.42f, x + s * 0.3f, y + s * 0.42f); c.drawRect(rect, st)
                for (i in 0 until 4) { val yy = y - s * 0.3f + i * s * 0.2f; c.drawRect(x - s * 0.26f, yy - s * 0.04f, x - s * 0.18f, yy + s * 0.04f, fl); c.drawRect(x + s * 0.18f, yy - s * 0.04f, x + s * 0.26f, yy + s * 0.04f, fl) } }
            "OFF" -> { rect.set(x - s * 0.36f, y - s * 0.33f, x + s * 0.36f, y + s * 0.39f); c.drawArc(rect, -55f, 290f, false, st)
                c.drawLine(x, y - s * 0.45f, x, y - s * 0.02f, st) }
        }
    }


    // ===================================================================== touch
    private var downX = 0f; private var downY = 0f; private var downT = 0L
    private var lineFree = false; private var lineDragV = false
    /** v2.9.20: the line was pulled open mid-gesture; the rest of that finger's gesture is ignored. */
    private var lineOpened = false; private var swallowGesture = false
    private val longPressLine = Runnable { if (!expanded) { lineFree = true; performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) } }
    private var target = Target.NONE
    private enum class Target { NONE, GHOST, WHEEL, ITEM, ARC, PILL, MINUS, CHIP, OFF, RESET, OTHER_APP, CARD, OUTSIDE }
    private var targetIndex = -1
    private var targetChip: (() -> Unit)? = null
    private var draggingWheel = false
    private var draggingArc = false
    private var boostStart = -1L
    private var boostFrom = 0
    private var lastRot = 0f
    private var vt: VelocityTracker? = null
    private var lastSel = -1

    private val ticker = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            if (offGate.holding && offGate.tick(now)) { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); showOff() }
            if (boostStart >= 0) {
                val held = now - boostStart
                if (held >= GhostBallLogic.TAP_MAX_MS) setValue(GhostBallLogic.holdRamp(boostFrom, held - GhostBallLogic.TAP_MAX_MS, value), persist = false)
            }
            invalidate()
            if (offGate.holding || boostStart >= 0) postOnAnimation(this)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) swallowGesture = false
        if (swallowGesture) {
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) swallowGesture = false
            return true
        }
        if (!expanded) return onLineTouch(ev)
        bumpIdle()
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; downT = SystemClock.uptimeMillis()
                vt?.recycle(); vt = VelocityTracker.obtain().also { it.addMovement(ev) }
                target = hitTest(ev.x, ev.y)
                if (offGate.shown && target != Target.OFF) dismissOff()
                when (target) {
                    Target.GHOST -> { offGate.pressGhost(downT); removeCallbacks(ticker); postOnAnimation(ticker) }
                    Target.PILL -> { boostStart = downT; boostFrom = currentValue(); removeCallbacks(ticker); postOnAnimation(ticker) }
                    Target.ARC -> { draggingArc = true; setFromArc(ev.x, ev.y, persist = false) }
                    Target.WHEEL, Target.ITEM -> { rotAnim?.cancel(); lastRot = rotation; lastSel = GhostBallLogic.selectedIndex(rotation, entries.size) }
                    else -> {}
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(ev)
                val dx = ev.x - downX; val dy = ev.y - downY
                when (target) {
                    Target.GHOST -> if (hypot(dx, dy) > slop * 2) offGate.cancelHold()
                    Target.PILL -> if (hypot(dx, dy) > slop * 2 && boostStart >= 0 && SystemClock.uptimeMillis() - boostStart < GhostBallLogic.TAP_MAX_MS) boostStart = -1L
                    Target.ARC -> setFromArc(ev.x, ev.y, persist = false)
                    Target.WHEEL, Target.ITEM -> if (mode == Mode.RING && (draggingWheel || abs(dy) > slop)) {
                        draggingWheel = true
                        rotation = lastRot + GhostBallLogic.dragToRotation(dy, wheelR)
                        val s = GhostBallLogic.selectedIndex(rotation, entries.size)
                        if (s != lastSel) { lastSel = s; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                        invalidate()
                    }
                    else -> {}
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val cancel = ev.actionMasked == MotionEvent.ACTION_CANCEL
                vt?.addMovement(ev)
                val now = SystemClock.uptimeMillis()
                val isTap = !cancel && hypot(ev.x - downX, ev.y - downY) < slop * 2 && now - downT < 600
                when (target) {
                    Target.GHOST -> {
                        val shortTap = offGate.release(now)
                        removeCallbacks(ticker)
                        if (offGate.shown) showOff()
                        else if (shortTap && isTap) back()
                    }
                    Target.PILL -> {
                        val start = boostStart; boostStart = -1L; removeCallbacks(ticker)
                        if (start >= 0) {
                            if (now - start < GhostBallLogic.TAP_MAX_MS) { if (isTap) setValue(GhostBallLogic.step(currentValue(), value, true), true) }
                            else setValue(currentValue(), true)
                        }
                    }
                    Target.MINUS -> if (isTap) setValue(GhostBallLogic.step(currentValue(), value, false), true)
                    Target.ARC -> { draggingArc = false; setFromArc(ev.x, ev.y, persist = true) }
                    Target.WHEEL, Target.ITEM -> {
                        if (draggingWheel) {
                            draggingWheel = false
                            vt?.computeCurrentVelocity(1000)
                            val vy = vt?.yVelocity ?: 0f
                            animateRotation(GhostBallLogic.snapTarget(rotation, GhostBallLogic.dragToRotation(vy, wheelR)), null)
                        } else if (isTap && target == Target.ITEM && targetIndex >= 0) pick(targetIndex)
                        else animateRotation(GhostBallLogic.snapTarget(rotation), null)
                    }
                    Target.CHIP -> if (isTap) { targetChip?.invoke(); performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); invalidate() }
                    Target.OFF -> if (isTap && offGate.tapOff()) { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); host.turnOff() }
                    Target.RESET -> if (isTap) { setEffect(GhostBallLogic.resetAll(), true); performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
                    Target.OTHER_APP -> if (isTap && host.copyLayerRunning()) { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); host.useOnAnotherApp() }
                    Target.OUTSIDE -> if (isTap) close()
                    else -> {}
                }
                target = Target.NONE; targetIndex = -1; targetChip = null
                vt?.recycle(); vt = null
                return true
            }
        }
        return true
    }

    /** Ghost tap: one step back (control → ring → parent ring), and from the first ring the wheel closes. */
    private fun back() {
        when {
            mode != Mode.RING -> animateControlTo(Mode.RING)
            level.parent != null -> enterLevel(level.parent!!)
            else -> close()
        }
    }

    private fun onLineTouch(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX; downY = ev.rawY; lineFree = false; lineDragV = false; lineOpened = false
                postDelayed(longPressLine, 450)
            }
            MotionEvent.ACTION_MOVE -> {
                if (lineOpened) return true
                val dx = ev.rawX - downX; val dy = ev.rawY - downY
                if (lineFree) host.dragFree(ev.rawX, ev.rawY)
                else if (lineDragV) host.dragAlongEdge(ev.rawY)
                else when (GhostBallLogic.lineMove(dx, dy, side, slop, GhostBallLogic.LINE_PULL_OPEN_DP * dp)) {
                    GbLineGesture.MOVE -> { removeCallbacks(longPressLine); lineDragV = true; host.dragAlongEdge(ev.rawY) }
                    GbLineGesture.OPEN -> {
                        // v2.9.20: pulled inward like an edge panel → the ghost slides out now, not on release
                        removeCallbacks(longPressLine); lineOpened = true; swallowGesture = true
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); host.requestExpanded()
                    }
                    GbLineGesture.NONE -> if (abs(dx) > slop) removeCallbacks(longPressLine)
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressLine)
                val dx = ev.rawX - downX
                when {
                    lineFree -> host.dragEnd(ev.rawX, ev.rawY, true)
                    lineDragV -> host.dragEnd(ev.rawX, ev.rawY, false)
                    lineOpened -> {}
                    else -> {
                        // a tap, or a swipe from the edge inward, brings the ghost and the wheel out
                        val inwardSwipe = GhostBallLogic.lineReleaseOpens(dx, side, slop)
                        if (inwardSwipe) { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); host.requestExpanded() }
                    }
                }
                lineFree = false; lineDragV = false; lineOpened = false
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(longPressLine); if (lineFree || lineDragV) host.dragEnd(ev.rawX, ev.rawY, lineFree); lineFree = false; lineDragV = false; lineOpened = false }
        }
        return true
    }

    private fun hitTest(x: Float, y: Float): Target {
        targetIndex = -1; targetChip = null
        val gx = gx(); val gy = gy()
        val dGhost = hypot(x - gx, y - gy)
        if (dGhost <= ghostR + 12 * dp) return Target.GHOST
        if (offGate.shown) { pointAt(0f, wheelR, pt); if (hypot(x - pt[0], y - pt[1]) <= itemR * 1.6f) return Target.OFF }
        when (mode) {
            Mode.RING -> {
                if (!resetPill.isEmpty && resetPill.contains(x, y)) return Target.RESET
                if (!otherAppPill.isEmpty && otherAppPill.contains(x, y)) return Target.OTHER_APP
                val n = entries.size
                var best = -1; var bestD = Float.MAX_VALUE
                for (i in 0 until n) {
                    val ang = GhostBallLogic.itemAngle(i, rotation, n)
                    if (GhostBallLogic.visibility(ang) < 0.3f) continue
                    pointAt(ang, wheelR, pt)
                    val d = hypot(x - pt[0], y - pt[1])
                    if (d < bestD) { bestD = d; best = i }
                }
                if (best >= 0 && bestD <= itemR * 1.5f) { targetIndex = best; return Target.ITEM }
                if (dGhost <= wheelR + 70 * dp) return Target.WHEEL
                if (abs(y - gy) < 24 * dp && (x - gx) * inward > 0 && abs(x - gx) < wheelR + 220 * dp) {
                    targetIndex = GhostBallLogic.selectedIndex(rotation, n); return Target.ITEM
                }
            }
            Mode.VALUE -> {
                for ((r, action) in chipRects) if (RectF(r).apply { inset(-3 * dp, -3 * dp) }.contains(x, y)) { targetChip = action; return Target.CHIP }
                valuePillCenter(pt)
                if (abs(x - pt[0]) <= pillW / 2 + 6 * dp && abs(y - pt[1]) <= pillH / 2 + 6 * dp) return Target.PILL
                minusCenter(pt)
                if (hypot(x - pt[0], y - pt[1]) <= 24 * dp) return Target.MINUS
                if (abs(dGhost - wheelR) <= 34 * dp && abs(relAngle(x, y)) <= sliderSpan / 2 + 12f) return Target.ARC
                if (dGhost <= wheelR + 70 * dp) return Target.CARD
            }
            Mode.INFO -> if (infoRect.contains(x, y) || dGhost <= wheelR + 70 * dp) return Target.CARD
        }
        return Target.OUTSIDE
    }

    private fun relAngle(x: Float, y: Float): Float {
        val th = Math.toDegrees(atan2((y - gy()).toDouble(), (x - gx()).toDouble())).toFloat()
        var rel = if (side == GbSide.RIGHT) 180f - th else th
        while (rel > 180f) rel -= 360f
        while (rel <= -180f) rel += 360f
        return rel
    }

    private fun setFromArc(x: Float, y: Float, persist: Boolean) {
        val f = ((sliderSpan / 2f - relAngle(x, y)) / sliderSpan).coerceIn(0f, 1f)
        setValue(GhostBallLogic.valueAt(value, f), persist)
    }

    private fun pick(index: Int) {
        val entry = entries.getOrNull(index) ?: return
        tapFlashItem = index
        ValueAnimator.ofFloat(0f, 1f).apply { duration = 260; addUpdateListener { tapFlash = it.animatedValue as Float; invalidate() }; start() }
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        animateRotation(GhostBallLogic.rotationFor(index, rotation, entries.size)) { open(entry) }
    }

    private fun open(entry: GbEntry) {
        when (entry.kind) {
            GbEntry.Kind.FILTER_ROOT -> enterLevel(GbLevel.FilterCategories)
            GbEntry.Kind.ADJUST_ROOT -> enterLevel(GbLevel.AdjustTools)
            // v2.9.21: only this opens Android's "Share one app" prompt (Filter / Adjust never do)
            GbEntry.Kind.SHARE -> host.requestShare()
            GbEntry.Kind.ORIGINAL -> setEffect(GhostBallLogic.pickFilter(effect, null), true)
            GbEntry.Kind.CATEGORY -> enterLevel(GbLevel.FilterPresets(entry.id))
            GbEntry.Kind.PRESET -> if (effect.filterId == entry.id) { value = GbValue.FilterStrength; animateControlTo(Mode.VALUE) }
                else setEffect(GhostBallLogic.pickFilter(effect, entry.id), true)
            GbEntry.Kind.TOOL -> {
                val t = entry.tool ?: return
                when (t) {
                    AdjustTool.AUTO -> {
                        setEffect(GhostBallLogic.auto(effect, AutoGrade.AUTO_PRESET), true)
                        if (!host.copyLayerRunning()) showInfo(copyOnlyInfo())
                    }
                    else -> {
                        value = GbValue.Tool(t)
                        if (t == AdjustTool.HSL) sub = SubChannel.S
                        if (t == AdjustTool.TONE) sub = if (toneHighlights) SubChannel.TONE_HL else SubChannel.TONE_SH
                        animateControlTo(Mode.VALUE)
                    }
                }
            }
        }
    }

    private fun copyOnlyInfo() = tr(
        "AI Enhance and Auto read the picture, so they work on the copy layer only (Android 14+, \"A single app\").",
        "AI Enhance aur Auto picture padhke kaam karte hain, isliye ye sirf copy layer pe chalte hain (Android 14+, \"A single app\").",
        "AI Enhance और Auto तस्वीर पढ़कर काम करते हैं, इसलिए ये सिर्फ़ कॉपी लेयर पर चलते हैं (Android 14+, \"A single app\")।")

    private fun showInfo(s: String) { infoText = s; animateControlTo(Mode.INFO) }

    private fun animateRotation(to: Float, then: (() -> Unit)?) {
        rotAnim?.cancel()
        val from = rotation
        if (abs(to - from) < 0.001f) { rotation = to; invalidate(); then?.invoke(); return }
        rotAnim = ValueAnimator.ofFloat(from, to).apply {
            duration = (180 + 90 * abs(to - from)).toLong().coerceAtMost(520)
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener {
                rotation = it.animatedValue as Float
                val s = GhostBallLogic.selectedIndex(rotation, entries.size)
                if (s != lastSel) { lastSel = s; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    rotation = GhostBallLogic.selectedIndex(rotation, entries.size).toFloat()
                    if (!cancelled) then?.invoke()
                }
            })
            start()
        }
    }

    private fun animateControlTo(m: Mode) {
        if (m == Mode.RING) animateControl(0f, 220) { mode = Mode.RING }
        else if (mode != Mode.RING && mode != m) animateControl(0f, 150) { mode = m; animateControl(1f, 280) }
        else { mode = m; animateControl(1f, 300) }
    }

    private fun animateControl(to: Float, ms: Long, end: (() -> Unit)? = null) {
        controlAnim?.cancel()
        controlAnim = ValueAnimator.ofFloat(controlP, to).apply {
            duration = ms
            interpolator = LinearInterpolator()
            addUpdateListener { controlP = it.animatedValue as Float; invalidate() }
            addListener(object : AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) { if (!cancelled) end?.invoke() }
            })
            start()
        }
    }

    private fun showOff() {
        if (mode != Mode.RING) animateControlTo(Mode.RING)
        offAnim?.cancel()
        offAnim = ValueAnimator.ofFloat(offP, 1f).apply { duration = 320; addUpdateListener { offP = it.animatedValue as Float; invalidate() }; start() }
        bumpIdle()
    }

    private fun dismissOff() {
        offGate.dismiss()
        offAnim?.cancel()
        offAnim = ValueAnimator.ofFloat(offP, 0f).apply { duration = 200; addUpdateListener { offP = it.animatedValue as Float; invalidate() }; start() }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(idleRunnable); removeCallbacks(ticker); removeCallbacks(longPressLine)
        boostStart = -1L; offGate.cancelHold()
        vt?.recycle(); vt = null
        super.onDetachedFromWindow()
    }

    // ===================================================================== text helpers
    private fun ellipsize(s: String, maxW: Float): String {
        if (text.measureText(s) <= maxW) return s
        var e = s
        while (e.isNotEmpty() && text.measureText("$e…") > maxW) e = e.dropLast(1)
        return "$e…"
    }

    private fun offLabel() = tr("Turn off Ghost Ball?", "Ghost Ball band karein?", "Ghost Ball बंद करें?")

    private fun withA(c: Int, a: Int): Int = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)
    private fun lerp(a: Float, b: Float, x: Float) = a + (b - a) * x
}

/** tr() that also works when the service starts cold (after a reboot). */
private fun tr(en: String, hing: String, hi: String): String = runCatching { com.ghostsensei.drive.ai.tr(en, hing, hi) }.getOrDefault(en)
