package com.ghostsensei.drive.player.adjust

import android.content.Context
import android.graphics.Bitmap
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.ghostsensei.drive.ai.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Short user-facing lines (en / Hinglish / Hindi). */
internal object AdjustText {
    fun unsupported() = tr("Smart Adjust isn't supported on this phone", "Is phone pe Smart Adjust nahi chalta", "इस फ़ोन पर Smart Adjust नहीं चलता")
    fun noFrame() = tr("Play the video for a moment first", "Pehle video thoda chalao", "पहले वीडियो थोड़ा चलाएँ")
    fun autoDone() = tr("Auto adjusted", "Auto set ho gaya", "ऑटो सेट हो गया")
    fun aiSame() = tr("AI Enhance: light, shadows, colour & detail set for this video", "AI Enhance: light, shadow, colour aur detail is video ke hisaab se set", "AI Enhance: रोशनी, छाया, रंग और डिटेल इस वीडियो के हिसाब से सेट")
    fun aiScene() = tr("AI Enhance: re-tuned scene by scene", "AI Enhance: har scene pe khud adjust", "AI Enhance: हर सीन पर खुद एडजस्ट")
    fun aiAuto() = tr("Auto: picture balanced", "Auto: picture balance ho gaya", "ऑटो: तस्वीर बैलेंस हो गई")
    fun hdOn() = tr("HD Boost on", "HD Boost on", "HD Boost चालू")
    fun hdOff() = tr("HD Boost off", "HD Boost off", "HD Boost बंद")
    fun aiLowEnd() = tr("This phone runs AI Enhance in \"Same for whole video\" mode", "Is phone pe AI Enhance sirf \"Ek jaisa\" mode mein chalega", "इस फ़ोन पर AI Enhance सिर्फ़ \"एक जैसा\" मोड में चलेगा")
}

/**
 * State holder for Smart Adjust (one per player). Compose reads its fields; every change goes straight to the GPU
 * through [SmartAdjustEngine.push] (an atomic swap — nothing is rebuilt), saving is debounced.
 */
@UnstableApi
class SmartAdjustController internal constructor(context: Context, private val scope: CoroutineScope) {
    val engine = SmartAdjustEngine(context)
    private val store = SmartAdjustStore(context)

    var state by mutableStateOf(AdjustState.NEUTRAL); private set
    var rememberForVideo by mutableStateOf(false); private set
    var compare by mutableStateOf(false); private set
    var panelOpen by mutableStateOf(false); private set
    /** 0 = Filter, 1 = Adjust. */
    var tab by mutableIntStateOf(0)
    var tool by mutableStateOf(AdjustTool.BRIGHTNESS); private set
    var sub by mutableStateOf(SubChannel.TEMP); private set
    var band by mutableIntStateOf(0); private set
    var thumbs by mutableStateOf<Map<String, ImageBitmap>>(emptyMap()); private set
    var originalThumb by mutableStateOf<ImageBitmap?>(null); private set
    var busy by mutableStateOf(false); private set
    /** v2.9.10 Filter Manage: category order + hidden categories (global). */
    var categoryOrder by mutableStateOf<List<String>>(Presets.CATEGORIES); private set
    var hiddenCategories by mutableStateOf<Set<String>>(emptySet()); private set
    /** Low-end fallback: false = AI Enhance offers "Ek jaisa" only. */
    val aiPerSceneAllowed: Boolean = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        AiEnhance.perSceneAllowed(am.isLowRamDevice, mi.totalMem / (1024L * 1024L), Runtime.getRuntime().availableProcessors())
    }.getOrDefault(false)
    /** v2.9.11: auto-grade render path (LITE on low-end phones: fewer blur taps, no denoise, slower analysis). */
    val gradeQuality: GradeQuality = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        GradeQuality.select(am.isLowRamDevice, mi.totalMem / (1024L * 1024L), Runtime.getRuntime().availableProcessors(),
            am.deviceConfigurationInfo?.reqGlEsVersion ?: 0)
    }.getOrDefault(GradeQuality.LITE)
    private var aiJob: Job? = null
    /** v2.9.11: the analysed look at "natural" strength (null = not analysed yet) + the stats it came from. */
    private var gradeBase: GradeLook? = null
    private var lastStats: GradeStats? = null
    private var lastSeq = -1L
    private val detector = SceneDetector()
    /** v2.9.14: "Per scene" = scene-locked looks (no pumping inside a shot). */
    private val sceneGrade = SceneGradeStabilizer()

    init {
        categoryOrder = store.categoryOrder(); hiddenCategories = store.hiddenCategories()
        engine.quality = gradeQuality
        // v2.9.28: the device rule decides whether the button exists; a past GPU failure never shows a message
        engine.deviceOk = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            SmartAdjustSupport.deviceCanRun(android.os.Build.VERSION.SDK_INT, am.deviceConfigurationInfo?.reqGlEsVersion ?: 0, am.isLowRamDevice)
        }.getOrDefault(true)
    }

    /** Where short messages go (e.g. the player's HUD). */
    var onMessage: (String) -> Unit = {}
    internal var textureView: () -> TextureView? = { null }

    private var itemId = 0L
    private var videoW = 0
    private var videoH = 0
    private var saveJob: Job? = null

    val supported: Boolean get() = engine.supported
    /** Something is applied right now (for a highlighted player button). */
    val active: Boolean get() = !state.isNeutral

    fun bind(player: ExoPlayer) = engine.bind(player)

    /**
     * Call at the start of loadOriginal(), BEFORE setMediaItem/prepare: loads this video's (or the default) look
     * and, if there is one, installs the effects before prepare (no picture blink).
     */
    fun onItem(id: Long, width: Int, height: Int) {
        if (id != itemId) { flush(); thumbs = emptyMap(); originalThumb = null }
        itemId = id; videoW = width; videoH = height
        val (s, remembered) = store.load(id)
        stopAiLoop()
        // v2.9.11: the AI look is re-analysed per video on the GPU; an old v2.9.10 slider-based AI layer is dropped
        val s1 = if (s.aiMode == AiMode.PER_SCENE && !aiPerSceneAllowed) s.copy(aiMode = AiMode.SAME) else s
        val s2 = s1.copy(ai = AdjustParams.NEUTRAL)
        state = s2; rememberForVideo = remembered; compare = false
        gradeBase = null; lastStats = null
        if (!s2.isNeutral && engine.supported) engine.installBeforePrepare(width, height)
        engine.pushGrade(GradeLook.IDENTITY, 0L)
        engine.push(state.effective(), false)
        if (s2.aiMode != AiMode.OFF) startAiLoop()
    }

    fun onVideoSize(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        videoW = w; videoH = h
        engine.onVideoSize(w, h)
    }

    /** Opens the panel: grabs the original frame for thumbnails, then makes sure the effects are on. */
    fun open() {
        if (!engine.supported) return // v2.9.28: no "not supported" text; the button is hidden instead
        panelOpen = true
        scope.launch {
            buildThumbs()
            if (!engine.installLive(videoW, videoH)) { panelOpen = false; return@launch }
            engine.push(state.effective(), compare)
        }
    }

    /** ✓ — keep the look, close the panel. */
    fun done() {
        compare = false
        engine.push(state.effective(), false)
        panelOpen = false
        flush()
    }

    fun selectFilter(id: String?) = update(state.copy(filterId = id, intensity = if (id != null && state.filterId == null && state.intensity == 0) 80 else state.intensity))
    fun setIntensity(v: Int) = update(state.copy(intensity = v.coerceIn(0, 100)))

    fun selectTool(t: AdjustTool) {
        if (t == AdjustTool.AUTO) { auto(); return }
        tool = t
        sub = when (t) {
            AdjustTool.COLOR -> SubChannel.TEMP
            AdjustTool.HSL -> if (sub == SubChannel.H || sub == SubChannel.S || sub == SubChannel.L) sub else SubChannel.H
            AdjustTool.TONE -> if (sub == SubChannel.TONE_SH || sub == SubChannel.TONE_HL) sub else SubChannel.TONE_SH
            else -> sub
        }
    }
    fun selectSub(s: SubChannel) { sub = s }
    fun selectBand(b: Int) { band = b.coerceIn(0, HSL_BAND_COUNT - 1) }

    /** Sliders show what is applied: the AI layer (if any) + your own values. */
    fun toolValue(): Float = toolValue(tool, sub, band)
    fun toolValue(t: AdjustTool, s: SubChannel = sub, b: Int = band): Float =
        if (t == AdjustTool.AI) state.aiIntensity.toFloat() else ToolValues.get(PresetMath.add(state.ai, state.manual), t, s, b)
    fun setToolValue(v: Float) = setToolValue(tool, v, sub, band)
    fun setToolValue(t: AdjustTool, v: Float, s: SubChannel = sub, b: Int = band) {
        if (t == AdjustTool.AI) { setAiIntensity(v.roundToInt()); return }
        val aiV = ToolValues.get(state.ai, t, s, b)
        update(state.copy(manual = ToolValues.set(state.manual, t, v - aiV, s, b)))
    }
    /** A dot on the tool: you or AI changed it. */
    fun toolChanged(t: AdjustTool): Boolean =
        if (t == AdjustTool.AI) state.aiMode != AiMode.OFF else PresetMath.add(state.ai, state.manual).isToolActive(t)

    /** Color (toning) swatch for the selected part (shadows / highlights). */
    fun toneHue(): Float = if (sub == SubChannel.TONE_HL) state.manual.splitHighlightHue else state.manual.splitShadowHue
    fun setToneHue(h: Float) {
        val m = state.manual
        val m2 = if (sub == SubChannel.TONE_HL) m.copy(splitHighlightHue = h) else m.copy(splitShadowHue = h)
        update(state.copy(manual = if (m2.splitAmount == 0f) m2.copy(splitAmount = 30f) else m2))
    }

    /** Reset one tool (long-press its slider value). */
    fun resetTool(t: AdjustTool) {
        if (t == AdjustTool.AI) { setAiMode(AiMode.OFF); return }
        var m = state.manual
        if (t == AdjustTool.HSL) m = m.copy(hslHue = AdjustParams.ZERO8, hslSat = AdjustParams.ZERO8, hslLum = AdjustParams.ZERO8)
        else for (s in SubChannel.entries) m = ToolValues.set(m, t, 0f, s, band)
        update(state.copy(manual = m))
    }

    /** ↺ — back to the original look (the current scope: this video or the default). AI Enhance goes off too. */
    fun reset() {
        stopAiLoop(); gradeBase = null; lastStats = null
        update(AdjustState.NEUTRAL.copy(intensity = state.intensity, aiIntensity = state.aiIntensity, hdBoost = state.hdBoost))
        engine.pushGrade(GradeLook.IDENTITY, AutoGrade.TAU_CUT_MS)
    }

    /* ---------- AI Enhance ---------- */

    /**
     * v2.9.11 AI Enhance = a real auto-grade on the GPU (see [AutoGrade]): Off / "Ek jaisa" (analyse once, keep the
     * look) / "Har scene" (re-analysed every ~0.6 s, follows cuts). The slider scales the whole look; HD Boost adds
     * detail. Nothing is written into the user's own sliders.
     */
    fun setAiMode(mode0: AiMode, announce: Boolean = true) {
        val mode = if (mode0 == AiMode.PER_SCENE && !aiPerSceneAllowed) { onMessage(AdjustText.aiLowEnd()); AiMode.SAME } else mode0
        stopAiLoop()
        when (mode) {
            AiMode.OFF -> {
                gradeBase = null; lastStats = null
                update(state.copy(aiMode = AiMode.OFF, ai = AdjustParams.NEUTRAL))
                engine.pushGrade(GradeLook.IDENTITY, AutoGrade.TAU_CUT_MS)
            }
            AiMode.SAME, AiMode.PER_SCENE -> {
                if (!engine.supported) return
                if (!engine.installed && !engine.installLive(videoW, videoH)) return
                // a fresh analysis each time the mode is picked (e.g. "Ek jaisa" again = re-read this scene)
                gradeBase = null; lastStats = null
                update(state.copy(aiMode = mode, ai = AdjustParams.NEUTRAL))
                if (announce) onMessage(if (mode == AiMode.SAME) AdjustText.aiSame() else AdjustText.aiScene())
                startAiLoop()
            }
        }
    }

    fun setAiIntensity(v: Int) {
        val k = v.coerceIn(0, 100)
        update(state.copy(aiIntensity = k))
        pushGrade(AutoGrade.TAU_SLIDER_MS)
    }

    /** v2.9.11: HD Boost on / off (re-derives the look from the last analysis, no new grab needed). */
    fun setHdBoost(on: Boolean) {
        if (state.hdBoost == on) return
        update(state.copy(hdBoost = on))
        lastStats?.let { gradeBase = AutoGrade.lookFor(it, on, sourceShortSide(), gradeQuality) }
            ?: gradeBase?.let { gradeBase = AutoGrade.startLook(on, sourceShortSide()) }
        sceneGrade.replaceTarget(gradeBase)
        pushGrade(AutoGrade.TAU_SLIDER_MS)
        if (state.aiMode != AiMode.OFF) onMessage(if (on) AdjustText.hdOn() else AdjustText.hdOff())
    }

    private fun sourceShortSide(): Int = if (videoW > 0 && videoH > 0) minOf(videoW, videoH) else 0

    /** Sends the current AI look (scaled by the slider) to the GPU; the GL thread eases to it. */
    private fun pushGrade(tauMs: Long, limited: Boolean = false) {
        val base = gradeBase
        val look = if (state.aiMode == AiMode.OFF || base == null) GradeLook.IDENTITY else AutoGrade.scale(base, state.aiIntensity)
        engine.pushGrade(look, tauMs, limited)
    }

    private fun stopAiLoop() {
        aiJob?.cancel(); aiJob = null; detector.reset(); sceneGrade.reset()
        engine.tap.wantEveryMs = 0L; engine.tap.requestOnce.set(false)
    }

    /**
     * Reads GPU samples of the ORIGINAL frame (no flicker, works paused): "Ek jaisa" takes the first one and stops;
     * "Har scene" keeps going while the picture changes, moving slowly inside a scene and quickly on a cut.
     */
    private fun startAiLoop() {
        aiJob?.cancel(); detector.reset(); sceneGrade.reset()
        val tap = engine.tap
        lastSeq = tap.latest.get()?.seq ?: -1L
        if (gradeBase == null) { gradeBase = AutoGrade.startLook(state.hdBoost, sourceShortSide()); pushGrade(AutoGrade.TAU_CUT_MS) }
        val perScene = state.aiMode == AiMode.PER_SCENE
        tap.wantEveryMs = if (perScene) (if (gradeQuality == GradeQuality.LITE) SceneGradeStabilizer.TICK_MS_LITE else SceneGradeStabilizer.TICK_MS) else 0L
        tap.requestOnce.set(true)
        engine.requestRedraw()
        aiJob = scope.launch {
            var analysed = false
            var idle = 0
            while (state.aiMode != AiMode.OFF) {
                delay(AutoGrade.POLL_MS)
                val sample = tap.latest.get()
                if (sample == null || sample.seq == lastSeq) {
                    // nothing rendered yet (paused before the first frame, effects just installed): ask again now and then
                    if (!analysed && ++idle % 10 == 0) { tap.requestOnce.set(true); engine.requestRedraw() }
                    continue
                }
                lastSeq = sample.seq; idle = 0
                val mode = state.aiMode
                val stats = withContext(Dispatchers.Default) { AutoGrade.analyze(sample) }
                if (state.aiMode != mode || mode == AiMode.OFF) break
                val fresh = AutoGrade.lookFor(stats, state.hdBoost, sourceShortSide(), gradeQuality)
                if (mode == AiMode.SAME) {
                    lastStats = stats; gradeBase = fresh
                    pushGrade(AutoGrade.TAU_CUT_MS)
                } else {
                    // v2.9.14: only a confirmed scene cut changes the look; inside a scene it is held exactly
                    val first = sceneGrade.target == null
                    val r = sceneGrade.feed(stats.signature, stats.meanLuma, stats.p99, fresh, android.os.SystemClock.elapsedRealtime())
                    if (r.changed && r.target != null) {
                        lastStats = stats; gradeBase = r.target
                        if (first) pushGrade(AutoGrade.TAU_CUT_MS) else pushGrade(SceneGradeStabilizer.TAU_MS, limited = true)
                    }
                }
                analysed = true
                if (mode == AiMode.SAME) { tap.wantEveryMs = 0L; break }
            }
        }
    }

    /* ---------- Filter Manage ---------- */

    /** Categories shown in the Filter tab (manage order, hidden ones left out). */
    val visibleCategories: List<String> get() = categoryOrder.filter { it !in hiddenCategories }

    fun moveCategory(cat: String, delta: Int) {
        val l = categoryOrder.toMutableList(); val i = l.indexOf(cat); val j = (i + delta).coerceIn(0, l.lastIndex)
        if (i < 0 || i == j) return
        l.removeAt(i); l.add(j, cat); categoryOrder = l; store.saveCategories(categoryOrder, hiddenCategories)
    }

    fun toggleCategoryHidden(cat: String) {
        val h = hiddenCategories.toMutableSet()
        if (!h.remove(cat)) { if (Presets.CATEGORIES.size - h.size > 1) h.add(cat) }    // keep at least one visible
        hiddenCategories = h; store.saveCategories(categoryOrder, hiddenCategories)
    }

    fun resetCategories() { categoryOrder = Presets.CATEGORIES; hiddenCategories = emptySet(); store.saveCategories(categoryOrder, hiddenCategories) }

    /** Press-and-hold compare: true shows the untouched video. */
    fun setCompareHeld(held: Boolean) {
        if (compare == held) return
        compare = held
        engine.push(state.effective(), held)
    }

    fun toggleRememberForVideo() {
        rememberForVideo = !rememberForVideo
        store.save(itemId, state, rememberForVideo)
    }

    /**
     * v2.9.11 Auto = the same auto-grade engine at a fixed preset ([AutoGrade.AUTO_PRESET], "Ek jaisa", HD Boost kept
     * as chosen): one tap balances light, shadows, highlights, contrast and colour — not just brightness.
     */
    fun auto() {
        if (busy) return
        update(state.copy(aiIntensity = AutoGrade.AUTO_PRESET))
        setAiMode(AiMode.SAME, announce = false)
        if (state.aiMode == AiMode.SAME) onMessage(AdjustText.aiAuto())
    }

    /** Call first in Player.Listener.onPlayerError; true = handled (effects switched off, playback continues). */
    fun consumesError(error: PlaybackException): Boolean {
        val handled = engine.consumesError(error)
        if (handled) { panelOpen = false; compare = false; stopAiLoop() }
        return handled
    }

    private fun update(s: AdjustState) {
        state = s
        engine.push(s.effective(), compare)
        saveJob?.cancel()
        saveJob = scope.launch { delay(600); store.save(itemId, state, rememberForVideo) }
    }

    /** Writes the pending save now (item change, player close). */
    fun flush() {
        if (saveJob?.isActive == true) { saveJob?.cancel(); store.save(itemId, state, rememberForVideo) }
        saveJob = null
    }

    /** The untouched frame: straight from the view when effects are off, else with a short compare-bypass. */
    private suspend fun grabOriginal(maxW: Int): Bitmap? {
        val vw = if (videoW > 0) videoW else 16
        val vh = if (videoH > 0) videoH else 9
        val w = maxW; val h = (maxW * vh / vw).coerceIn(8, maxW * 2)
        if (!engine.installed) return engine.grab(textureView(), w, h)
        engine.push(state.effective(), true)
        delay(if (engine.isPlaying()) 120 else 500)
        val bmp = engine.grab(textureView(), w, h)
        engine.push(state.effective(), compare)
        return bmp
    }

    private suspend fun buildThumbs() {
        val bmp = grabOriginal(128) ?: return
        val side = minOf(bmp.width, bmp.height)
        val sq = runCatching { Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side) }.getOrNull() ?: return
        val small = if (side > 80) Bitmap.createScaledBitmap(sq, 80, 80, true) else sq
        originalThumb = small.asImageBitmap()
        val result = withContext(Dispatchers.Default) {
            val n = small.width; val px = IntArray(n * small.height)
            small.getPixels(px, 0, n, 0, 0, n, small.height)
            Presets.ALL.associate { pr ->
                val out = AdjustMath.applyArgb(px, n, small.height, PresetMath.combine(pr.params, 100, AdjustParams.NEUTRAL))
                pr.id to Bitmap.createBitmap(out, n, small.height, Bitmap.Config.ARGB_8888).asImageBitmap()
            }
        }
        thumbs = result
    }
}

/** One controller per ExoPlayer. [textureView] returns the player's TextureView (for frame grabs). */
@UnstableApi
@Composable
fun rememberSmartAdjust(player: ExoPlayer, textureView: () -> TextureView?): SmartAdjustController {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = remember(player) { SmartAdjustController(ctx, scope).also { it.bind(player) } }
    c.textureView = textureView
    DisposableEffect(c) { onDispose { c.flush() } }
    return c
}
