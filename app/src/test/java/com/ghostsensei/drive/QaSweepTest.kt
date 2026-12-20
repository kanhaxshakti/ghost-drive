package com.ghostsensei.drive

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.data.ThemeMode
import com.ghostsensei.drive.data.UiLocale
import com.ghostsensei.drive.player.PlayerPrefs
import com.ghostsensei.drive.player.PlayerTopBar
import com.ghostsensei.drive.player.SubtitleCue
import com.ghostsensei.drive.player.TopBarAction
import com.ghostsensei.drive.player.adjust.SmartAdjustController
import com.ghostsensei.drive.player.adjust.SmartAdjustPanel
import com.ghostsensei.drive.player.adjust.rememberSmartAdjust
import com.ghostsensei.drive.player.subs.SubtitleClock
import com.ghostsensei.drive.player.subs.SubtitleController
import com.ghostsensei.drive.player.subs.SubtitlePanel
import com.ghostsensei.drive.player.subs.SubtitleStore
import com.ghostsensei.drive.td.AuthController
import com.ghostsensei.drive.td.AuthUi
import com.ghostsensei.drive.ui.DriveScreen
import com.ghostsensei.drive.ui.DriveViewModel
import com.ghostsensei.drive.ui.LoginScreen
import com.ghostsensei.drive.ui.LoginSteps
import com.ghostsensei.drive.ui.SettingsScreen
import com.ghostsensei.drive.ui.Tab
import com.ghostsensei.drive.ui.theme.GhostTheme
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.util.Collections

/**
 * 2.9.11 QA sweep ("platform khud chala ke dekho"). Renders every main screen on a small phone (360 dp wide) with a
 * large font (1.3×) and taps EVERY clickable it finds, one per fresh render, then every new clickable that the tap
 * opened (dialogs, sheets, sub-pages) — two levels deep. A tap that throws (in composition, in a click handler, or on
 * a background thread) fails the test. Also checked on every rendered state: text that is clipped without an
 * ellipsis, controls pushed off the right edge, clickables with no label.
 *
 * Findings go to app/build/qa-sweep/ (findings.txt + one PNG per screen state when GD_QA_SHOTS is set).
 * Telegram is never reached: login steps run on AuthController with a fake TDLib; the drive runs on a seeded database.
 */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h740dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QaSweepTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private var slot by mutableStateOf<(@Composable () -> Unit)?>(null)
    private var gen by mutableIntStateOf(0)
    private var fontScale by mutableStateOf(1.3f)
    private var themeMode by mutableStateOf(ThemeMode.DARK)
    private var reset: () -> Unit = {}
    private val bgErrors = Collections.synchronizedList(ArrayList<Throwable>())
    private var oldHandler: Thread.UncaughtExceptionHandler? = null
    private val crashes = ArrayList<String>()
    private var screen = ""

    @Before fun setUp() {
        // fail a stuck wait after a few seconds instead of 60 (espresso is on the runtime classpath only)
        runCatching {
            Class.forName("androidx.test.espresso.IdlingPolicies").getMethod("setMasterPolicyTimeout", Long::class.javaPrimitiveType, java.util.concurrent.TimeUnit::class.java)
                .invoke(null, 4L, java.util.concurrent.TimeUnit.SECONDS)
        }
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        Graph.init(app)
        oldHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e -> bgErrors += RuntimeException("on thread ${t.name}", e) }
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                GhostTheme(themeMode) { key(gen) { slot?.invoke() } }
            }
        }
    }

    @After fun tearDown() { Thread.setDefaultUncaughtExceptionHandler(oldHandler) }

    // ───────────────────────────────────────────────────────────── harness

    private fun outDir() = File("build/qa-sweep").apply { mkdirs() }
    private fun note(kind: String, text: String) {
        val line = "[$screen] $kind: $text"
        println("QA $line")
        synchronized(QaSweepTest::class.java) { File(outDir(), "findings.txt").appendText(line + "\n") }
    }

    /** Manual clock (auto-advance off): screens that poll in a `while (true) { delay() }` loop never look idle otherwise. */
    private fun idle() { rule.waitForIdle(); repeat(4) { rule.mainClock.advanceTimeBy(150); rule.waitForIdle() } }

    private fun show(name: String, onReset: () -> Unit = {}, content: @Composable () -> Unit) {
        screen = name; reset = onReset
        rule.runOnIdle { onReset(); slot = content; gen++ }
        idle()
    }

    private fun fresh() { rule.runOnUiThread { reset(); gen++ }; idle() }

    private fun roots(): List<SemanticsNode> = rule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false)

    private fun label(n: SemanticsNode): String {
        val c = n.config
        val parts = listOfNotNull(
            c.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" "),
            c.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text },
            c.getOrNull(SemanticsProperties.EditableText)?.text?.let { "field:" + c.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text.orEmpty() },
            c.getOrNull(SemanticsProperties.TestTag)?.let { "#$it" },
        ).filter { it.isNotBlank() }
        val own = parts.joinToString(" | ").take(80)
        if (own.isNotBlank()) return own
        // an icon-only control: describe by its first labelled descendant (unmerged)
        fun deep(x: SemanticsNode): String? {
            for (ch in x.children) {
                val t = ch.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")
                    ?: ch.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }
                    ?: ch.config.getOrNull(SemanticsProperties.TestTag)
                if (!t.isNullOrBlank()) return t
                deep(ch)?.let { return it }
            }
            return null
        }
        return deep(n)?.take(80) ?: "<unlabelled ${n.config.getOrNull(SemanticsProperties.Role) ?: "clickable"}>"
    }

    private fun norm(s: String) = s.replace(Regex("\\d+"), "#")

    /** The clickables on screen right now, labelled, in tree order (merged tree, every root). */
    private fun clickables(): List<String> = liveNodes().map { label(it) }

    private fun rootOf(n: SemanticsNode): Int { var x = n; while (true) x = x.parent ?: return x.id }

    /**
     * Enabled clickables a finger can reach: when a dialog / sheet / menu window is open, only the ones in the topmost
     * window (on a phone the scrim blocks the screen behind it; the test's touch injection would not).
     */
    private fun liveNodes(): List<SemanticsNode> {
        val all = rule.onAllNodes(hasClickAction() and isEnabled()).fetchSemanticsNodes(atLeastOneRootRequired = false)
        val rs = roots()
        if (rs.size <= 1) return all
        val top = rs.last().id
        return all.filter { rootOf(it) == top }.ifEmpty { all }
    }

    private fun snap(): String {
        val sb = StringBuilder()
        fun walk(n: SemanticsNode) {
            val c = n.config
            c.getOrNull(SemanticsProperties.Text)?.let { t -> sb.append(t.joinToString { it.text }).append('|') }
            c.getOrNull(SemanticsProperties.EditableText)?.let { sb.append("E:").append(it.text).append('|') }
            c.getOrNull(SemanticsProperties.ToggleableState)?.let { sb.append("T:").append(it).append('|') }
            c.getOrNull(SemanticsProperties.Selected)?.let { sb.append("S:").append(it).append('|') }
            c.getOrNull(SemanticsProperties.StateDescription)?.let { sb.append("D:").append(it).append('|') }
            c.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.let { sb.append("P:").append(it.current).append('|') }
            c.getOrNull(SemanticsProperties.ContentDescription)?.let { sb.append("C:").append(it).append('|') }
            if (c.contains(SemanticsProperties.Text) || c.contains(SemanticsProperties.ContentDescription)) {
                val b = n.boundsInRoot; sb.append("@").append((b.left / 20).toInt()).append(',').append((b.top / 20).toInt()).append(';')
            }
            n.children.forEach { walk(it) }
        }
        roots().forEach { sb.append("ROOT[").also { _ -> walk(it) }.append("]") }
        return sb.toString()
    }

    private fun intentsSeen(): List<String> {
        val out = ArrayList<String>()
        val sa = shadowOf(app)
        while (true) { val i = sa.nextStartedActivity ?: break; out += "${i.action} ${i.dataString ?: ""}".trim() }
        val sact = shadowOf(rule.activity)
        while (true) { val i = sact.nextStartedActivity ?: break; out += "${i.action} ${i.dataString ?: i.component?.shortClassName ?: ""}".trim() }
        while (true) { val r = sact.nextStartedActivityForResult ?: break; out += "forResult ${r.intent.action}" }
        return out
    }

    /** Layout checks on whatever is on screen now. */
    private fun layoutCheck(state: String) {
        val w = rule.activity.window.decorView.width.toFloat()
        val seen = HashSet<String>()
        fun scrollsH(n: SemanticsNode): Boolean {
            var p: SemanticsNode? = n.parent
            while (p != null) { if (p.config.contains(SemanticsProperties.HorizontalScrollAxisRange)) return true; p = p.parent }
            return false
        }
        fun walk(n: SemanticsNode) {
            val c = n.config
            val txt = c.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }
            if (!txt.isNullOrBlank()) {
                val res = ArrayList<TextLayoutResult>()
                runCatching { c.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(res) }
                val r = res.firstOrNull()
                // real cut-off only (Robolectric reports a hair of overflow on almost every single-line label)
                val cut = r != null && r.layoutInput.overflow == TextOverflow.Clip && r.lineCount > 0 &&
                    ((0 until r.lineCount).any { r.getLineRight(it) > r.size.width + 6f } || r.getLineBottom(r.lineCount - 1) > r.size.height + 12f)
                if (r != null && cut && seen.add("clip$txt"))
                    note("TEXT-CLIPPED", "'${txt.take(60)}' in $state (no ellipsis; ${r.size.width}x${r.size.height}px, lines=${r.lineCount})")
                val b: Rect = n.boundsInRoot
                if (b.width in 0.5f..24f && txt.length > 2 && seen.add("thin$txt")) note("TEXT-SQUEEZED", "'${txt.take(60)}' only ${b.width.toInt()}px wide in $state")
                if (!scrollsH(n) && b.right > w + 2 && b.left < w && seen.add("off$txt")) note("OFF-EDGE", "'${txt.take(60)}' right=${b.right.toInt()}px > screen ${w.toInt()}px in $state")
            }
            n.children.forEach { walk(it) }
        }
        roots().forEach { walk(it) }
    }

    private fun shot(name: String) {
        val dir = System.getenv("GD_QA_SHOTS")?.takeIf { it.isNotBlank() } ?: return
        runCatching {
            val rs = roots()
            val bmp = if (rs.size > 1) rule.onAllNodes(isRoot(), useUnmergedTree = true)[rs.size - 1].captureToImage().asAndroidBitmap() else {
                val v = rule.activity.window.decorView
                Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
            }
            val out = Bitmap.createScaledBitmap(bmp, bmp.width / 2, bmp.height / 2, true)
            File(dir).mkdirs()
            File(dir, name.replace(Regex("[^A-Za-z0-9_.-]"), "_").take(90) + ".png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }

    /** Taps the first clickable whose label is [l] (scrolling to it first). false = not found. */
    private fun tap(l: String): Boolean {
        val nodes = rule.onAllNodes(hasClickAction() and isEnabled())
        val all = nodes.fetchSemanticsNodes(atLeastOneRootRequired = false)
        val live = liveNodes().map { it.id }.toSet()
        val list = all.map { if (it.id in live) label(it) else "\u0000" }
        val i = list.indexOfFirst { it == l }.takeIf { it >= 0 } ?: list.indexOfFirst { norm(it) == norm(l) }
        if (i < 0) return false
        val node = nodes[i]
        runCatching { node.performScrollTo() }
        node.performClick()
        idle()
        return true
    }

    private fun failIfBg(path: List<String>) {
        if (bgErrors.isNotEmpty()) {
            val e = bgErrors.toList(); bgErrors.clear()
            e.forEach { crashes += "[$screen] background crash after ${path.joinToString(" › ")}: ${it.cause ?: it}"; note("CRASH", "background ${it.cause ?: it} after ${path.joinToString(" › ")}") }
        }
    }

    /**
     * Taps every clickable on the current screen (fresh render before each), then every NEW clickable a tap revealed,
     * [depth] levels deep. Returns the number of taps made.
     */
    /** Full sweep only with GD_QA_SWEEP=1 (it takes a long while); the normal test run does a quick pass of every screen. */
    private val full = System.getenv("GD_QA_SWEEP") == "1"
    /**
     * Quick mode (the normal test run): render + layout check of every screen; taps only where Robolectric stays fast
     * (login steps, player top bar). Dialog-heavy screens can spin Robolectric's main looper for minutes on a tap.
     */
    private var quickTaps = 0

    private fun sweep(state: String, depth0: Int = 2, maxTaps0: Int = 140, skip: (String) -> Boolean = { false }, noDeeper: (String) -> Boolean = { false }): Int {
        val depth = if (full) depth0 else 1
        val maxTaps = if (full) maxTaps0 else minOf(maxTaps0, quickTaps)
        fresh(); intentsSeen()
        layoutCheck(state); shot(state)
        var taps = 0
        val done = HashSet<String>()
        val unlabelled = HashSet<String>()
        var stuck = false
        val deadline = System.currentTimeMillis() + if (full) 10 * 60_000L else 25_000L
        fun go(path: List<String>, level: Int) {
            val here = clickables()
            here.filter { it.startsWith("<unlabelled") }.forEach { if (unlabelled.add(path.joinToString(">") + it)) note("NO-LABEL", "a clickable with no text/description at ${path.joinToString(" › ").ifBlank { "start" }}") }
            val targets = here.distinctBy { norm(it) }.filter { !skip(it) }.sortedBy { if (noDeeper(it)) 1 else 0 }   // text dialogs last: they wedge the harness
            for (t in targets) {
                if (taps >= maxTaps || stuck) return
                if (System.currentTimeMillis() > deadline) { if (!stuck) note("TIME-BUDGET", "stopped $state after $taps taps"); stuck = true; return }
                val p = path + t
                val keyP = p.joinToString(" › ") { norm(it) }
                if (!done.add(keyP)) continue
                taps++
                var ok = true
                var before = ""; var after = ""; var newOnes: List<String> = emptyList()
                try {
                    fresh(); intentsSeen(); ShadowToast.reset()
                    for (step in path) if (!tap(step)) { ok = false; break }
                    if (!ok) continue
                    before = snap()
                    val beforeClicks = clickables().toSet()
                    if (!tap(t)) continue
                    after = snap()
                    val effects = intentsSeen() + listOfNotNull(ShadowToast.getTextOfLatestToast()?.let { "toast '$it'" })
                    newOnes = clickables().filter { it !in beforeClicks }
                    if (before == after && effects.isEmpty()) note("NO-VISIBLE-EFFECT", keyP)
                    else if (effects.isNotEmpty()) note("EFFECT", "$keyP → ${effects.joinToString("; ").take(160)}")
                    if (before != after) { layoutCheck(keyP); if (level == 1 || newOnes.isNotEmpty()) shot("$state-$keyP") }
                } catch (e: Throwable) {
                    val msg = (e.message ?: e.toString()).lineSequence().first().take(300)
                    if (e is AssertionError && (msg.contains("Failed to inject") || msg.contains("Failed to perform"))) note("CANNOT-TAP", "$keyP: $msg")
                    // Robolectric never reports a window holding a Material3 dialog + text field as idle (QaProbeTest shows it on a
                    // bare AlertDialog), so this is a harness limit, recorded for a screenshot / phone check, not an app crash.
                    else if (e::class.simpleName == "AppNotIdleException") { note("NOT-IDLE", keyP); stuck = true }
                    else { crashes += "[$screen] $keyP: ${e::class.simpleName}: $msg"; note("CRASH", "$keyP: ${e::class.simpleName}: $msg"); e.printStackTrace() }
                    runCatching { rule.runOnUiThread { gen++ } }; runCatching { idle() }
                }
                failIfBg(p)
                if (stuck) { note("STOPPED", "the rest of $state after a dialog the harness cannot idle on ($keyP)"); return }
                if (level < depth && newOnes.isNotEmpty() && before != after && !noDeeper(t)) go(p, level + 1)
            }
        }
        go(emptyList(), 1)
        note("SUMMARY", "$taps taps")
        return taps
    }

    private fun assertNoCrashes() = assertTrue("crashes:\n" + crashes.joinToString("\n"), crashes.isEmpty())

    // ───────────────────────────────────────────────────────────── data

    private fun seedDrive() {
        app.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE).edit().putString("lang", "hi-Latn").commit()
        runBlocking {
            Graph.repo.dao.upsertFolders(listOf(FolderEntity("f1", "College Notes", null, 1L), FolderEntity("f2", "Movies", "f1", 2L, true)))
            val kinds = listOf("VIDEO" to ("Trip video.mp4" to "video/mp4"), "IMAGE" to ("Diwali photo.jpg" to "image/jpeg"),
                "PDF" to ("Aadhaar scan.pdf" to "application/pdf"), "AUDIO" to ("Lofi beats.mp3" to "audio/mpeg"),
                "OTHER" to ("Notes backup.zip" to "application/zip"))
            Graph.repo.dao.upsertItems(kinds.mapIndexed { i, (k, nm) ->
                ItemEntity((i + 1).toLong(), 1_762_000_000L - i * 86_400L, k, nm.first, nm.second, (i + 1) * 3_000_000L, "",
                    i + 1, null, null, 1920, 1080, 60, false, folderId = if (i == 4) "f1" else null, starred = i == 0)
            })
        }
    }

    private fun langEnglish() = rule.runOnIdle { Graph.prefs.chooseLanguage(UiLocale.ENGLISH) }

    // ───────────────────────────────────────────────────────────── screens

    @Test fun loginLanguageAndTerms() {
        // quick mode renders only: the language dialog is one of the dialogs Robolectric spins on (deep sweep: GD_QA_SWEEP=1)
        show("login-first-run") { LoginScreen() }
        sweep("login-first-run", depth0 = 2)
        langEnglish()
        show("login-terms") { LoginScreen() }
        sweep("login-terms", depth0 = 1)
        assertNoCrashes()
    }

    /** Phone → code → 2FA → email → registration → other device, on AuthController with a fake TDLib (answers Ok). */
    @Test fun loginSteps() {
        quickTaps = 12
        langEnglish()
        val sent = ArrayList<TdApi.Function<*>>()
        val ctl = AuthController({ fn, cb -> sent += fn; cb(TdApi.Ok()) })
        val states = listOf(
            "phone" to AuthUi.WaitPhone,
            "code" to AuthUi.WaitCode("919800000000", viaApp = true, length = 5, timeoutSec = 0),
            "password" to AuthUi.WaitPassword("my hint", hasRecovery = true, recoveryPattern = "k***@gmail.com"),
            "email" to AuthUi.WaitEmail,
            "email-code" to AuthUi.WaitEmailCode("k***@gmail.com"),
            "no-account" to AuthUi.WaitRegistration,
            "other-device" to AuthUi.WaitOtherDevice("tg://login?token=abc"),
            "connecting" to AuthUi.Starting,
        )
        for ((n, st) in states) {
            show("login-$n", onReset = { ctl.onState(AuthUi.Closed); ctl.onState(st) }) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    LoginSteps(ctl, showChangeKeys = true, onChangeKeys = {})
                }
            }
            sweep("login-$n", depth0 = 1)
        }
        assertNoCrashes()
    }

    @Test fun driveClassic() {
        langEnglish(); seedDrive()
        val vm = DriveViewModel(app)
        for (t in Tab.values()) {
            show("drive-${t.name.lowercase()}", onReset = { vm.tab.value = t; vm.folderStack.value = emptyList(); vm.selection.value = emptySet(); vm.query.value = ""; vm.searchActive.value = false; vm.activeViewer.value = null; vm.showAiSheet.value = false }) {
                DriveScreen(vm, onEvent = {}, onSettings = {})
            }
            sweep("drive-${t.name.lowercase()}", depth0 = 2, maxTaps0 = 22, noDeeper = ::opensTextDialog)
        }
        show("drive-folder", onReset = { vm.tab.value = Tab.FILES; vm.folderStack.value = listOf("f1"); vm.selection.value = emptySet(); vm.activeViewer.value = null }) {
            DriveScreen(vm, onEvent = {}, onSettings = {})
        }
        sweep("drive-folder", depth0 = 1, maxTaps0 = 15, noDeeper = ::opensTextDialog)
        assertNoCrashes()
    }

    @Test fun drivePremium() {
        langEnglish(); seedDrive()
        val vm = DriveViewModel(app)
        com.ghostsensei.drive.ui.v3.ThemeV3Prefs.setUiMode(app, com.ghostsensei.drive.ui.v3.UiModeV3.PREMIUM)
        try {
            show("premium-home", onReset = { vm.tab.value = Tab.HOME; vm.folderStack.value = emptyList(); vm.activeViewer.value = null; vm.showAiSheet.value = false }) {
                com.ghostsensei.drive.ui.v3.PremiumDriveScreen(vm, onEvent = {}, onSettings = {})
            }
            sweep("premium-home", depth0 = 2, maxTaps0 = 25, noDeeper = ::opensTextDialog)
            show("premium-settings") { com.ghostsensei.drive.ui.v3.PremiumSettingsScreen(vm) {} }
            sweep("premium-settings", depth0 = 1, maxTaps0 = 15, noDeeper = ::opensTextDialog)
        } finally {
            com.ghostsensei.drive.ui.v3.ThemeV3Prefs.setUiMode(app, com.ghostsensei.drive.ui.v3.UiModeV3.CLASSIC)
        }
        assertNoCrashes()
    }

    @Test fun shareLinkSheet() {
        langEnglish(); seedDrive()
        val item = runBlocking { Graph.repo.dao.item(1L) }!!
        show("share-link") { com.ghostsensei.drive.ui.privatelink.PrivateLinkSheet(item) {} }
        sweep("share-link", depth0 = 2)
        show("share-links-list") { com.ghostsensei.drive.ui.privatelink.PrivateLinksListSheet {} }
        sweep("share-links-list", depth0 = 1)
        assertNoCrashes()
    }

    /** Opens dialogs that hold a text field: Robolectric never idles on those (harness limit) — opened, not swept deeper. */
    private val textDialogs = setOf("Use your own API ID", "Set PIN", "Change PIN", "Rename", "New folder", "Watermark text", "Your name", "Custom...")
    private fun opensTextDialog(l: String) = textDialogs.any { l.startsWith(it) }

    @Test fun settingsHome() {
        langEnglish(); seedDrive()
        val vm = DriveViewModel(app)
        show("settings-home") { SettingsScreen(vm) {} }
        sweep("settings-home", depth0 = 1, maxTaps0 = 40, skip = { it == "Logout" })
        assertNoCrashes()
    }

    private fun page(p: com.ghostsensei.drive.ui.settings.SettingsPage) {
        langEnglish(); seedDrive()
        val vm = DriveViewModel(app)
        val n = "settings-${p.name.lowercase()}"
        show(n) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
                when (p) {
                    com.ghostsensei.drive.ui.settings.SettingsPage.ACCOUNT -> com.ghostsensei.drive.ui.settings.AccountPage(vm) {}
                    com.ghostsensei.drive.ui.settings.SettingsPage.APPEARANCE -> com.ghostsensei.drive.ui.settings.AppearancePage(vm)
                    com.ghostsensei.drive.ui.settings.SettingsPage.LANGUAGE -> com.ghostsensei.drive.ui.settings.LanguagePage()
                    com.ghostsensei.drive.ui.settings.SettingsPage.AI -> com.ghostsensei.drive.ui.settings.AiPage()
                    com.ghostsensei.drive.ui.settings.SettingsPage.PLAYER -> com.ghostsensei.drive.ui.settings.PlayerPage()
                    com.ghostsensei.drive.ui.settings.SettingsPage.EDITING -> com.ghostsensei.drive.ui.settings.EditingPage()
                    com.ghostsensei.drive.ui.settings.SettingsPage.UPLOADS -> com.ghostsensei.drive.ui.settings.UploadsPage(vm)
                    com.ghostsensei.drive.ui.settings.SettingsPage.STORAGE -> com.ghostsensei.drive.ui.settings.StoragePage(vm)
                    com.ghostsensei.drive.ui.settings.SettingsPage.NOTIFICATIONS -> com.ghostsensei.drive.ui.settings.NotificationsPage()
                    com.ghostsensei.drive.ui.settings.SettingsPage.PRIVACY -> com.ghostsensei.drive.ui.settings.PrivacyPage(onTerms = {})
                    com.ghostsensei.drive.ui.settings.SettingsPage.ABOUT -> com.ghostsensei.drive.ui.settings.AboutPage(onTerms = {}, onLicences = {})
                }
            }
        }
        if (!full) quickTaps = 0   // settings choice rows open dialogs, which Robolectric renders very slowly: render + layout check only
        sweep(n, depth0 = 2, maxTaps0 = 45, skip = { it == "Logout" || it.startsWith("Log Out") }, noDeeper = ::opensTextDialog)
        assertNoCrashes()
    }

    @Test fun settingsAccount() = page(com.ghostsensei.drive.ui.settings.SettingsPage.ACCOUNT)
    @Test fun settingsAppearance() = page(com.ghostsensei.drive.ui.settings.SettingsPage.APPEARANCE)
    @Test fun settingsLanguage() = page(com.ghostsensei.drive.ui.settings.SettingsPage.LANGUAGE)
    @Test fun settingsAi() = page(com.ghostsensei.drive.ui.settings.SettingsPage.AI)
    @Test fun settingsPlayer() = page(com.ghostsensei.drive.ui.settings.SettingsPage.PLAYER)
    @Test fun settingsEditing() = page(com.ghostsensei.drive.ui.settings.SettingsPage.EDITING)
    @Test fun settingsUploads() = page(com.ghostsensei.drive.ui.settings.SettingsPage.UPLOADS)
    @Test fun settingsStorage() = page(com.ghostsensei.drive.ui.settings.SettingsPage.STORAGE)
    @Test fun settingsNotifications() = page(com.ghostsensei.drive.ui.settings.SettingsPage.NOTIFICATIONS)
    @Test fun settingsPrivacy() = page(com.ghostsensei.drive.ui.settings.SettingsPage.PRIVACY)
    @Test fun settingsAbout() = page(com.ghostsensei.drive.ui.settings.SettingsPage.ABOUT)

    @Test fun settingsLightThemeLargeFont() {
        langEnglish(); seedDrive()
        val vm = DriveViewModel(app)
        rule.runOnIdle { themeMode = ThemeMode.LIGHT; fontScale = 1.5f }
        show("settings-light-1.5x") { SettingsScreen(vm) {} }
        sweep("settings-light-1.5x", depth0 = 1, maxTaps0 = 20)
        assertNoCrashes()
    }

    @Test fun drawerPages() {
        langEnglish(); seedDrive()
        val vm = DriveViewModel(app)
        for (p in com.ghostsensei.drive.ui.drawer.DrawerPage.values()) {
            show("drawer-${p.name.lowercase()}") { com.ghostsensei.drive.ui.drawer.DrawerPageHost(p, vm, onBack = {}, onMore = {}) }
            sweep("drawer-${p.name.lowercase()}", depth0 = 2, maxTaps0 = 25)
        }
        assertNoCrashes()
    }

    @Test fun themesPicker() {
        langEnglish()
        quickTaps = 0   // 50 animated previews: every frame is expensive here (render + layout check only unless GD_QA_SWEEP=1)
        show("themes-picker") { com.ghostsensei.drive.ui.v3.ThemePickerV3Screen(onBack = {}) }
        sweep("themes-picker", depth0 = 1, maxTaps0 = 14)
        com.ghostsensei.drive.ui.v3.ThemeV3Prefs.setUiMode(app, com.ghostsensei.drive.ui.v3.UiModeV3.CLASSIC)
        assertNoCrashes()
    }

    @Test fun botsScreen() {
        langEnglish()
        show("bots") { com.ghostsensei.drive.ui.bots.BotsScreen(onBack = {}) }
        sweep("bots", depth0 = 2, maxTaps0 = 30)
        assertNoCrashes()
    }

    @Test fun updatePopupAndPage() {
        langEnglish()
        val info = com.ghostsensei.drive.update.UpdateInfo(
            version = "9.9.9", versionCode = 999, notes = mapOf("en" to listOf("Smoother player", "AI Enhance upgrade", "Bug fixes")),
            minSdk = 26, published = "2026-11-03", popup = true, website = "https://ghostdrive.sites.tab.bot/", telegram = "CloudGhost_Store", apks = emptyMap(),
        )
        com.ghostsensei.drive.update.UpdateManager.resetForTest(BuildConfig.VERSION_CODE)
        show("update-popup", onReset = { com.ghostsensei.drive.update.UpdateManager.resetForTest(BuildConfig.VERSION_CODE); com.ghostsensei.drive.update.UpdateManager.apply(info, true) }) {
            var page by remember { mutableStateOf(false) }
            Box(Modifier.fillMaxSize()) {
                com.ghostsensei.drive.update.UpdatePopupHost(onOpen = { page = true })
                if (page) com.ghostsensei.drive.update.UpdateScreen { page = false }
            }
        }
        // the popup closes itself after a few seconds; sweep it before that (auto-advance is short per tap)
        sweep("update-popup", depth0 = 2, maxTaps0 = 30)
        show("update-page", onReset = { com.ghostsensei.drive.update.UpdateManager.resetForTest(BuildConfig.VERSION_CODE); com.ghostsensei.drive.update.UpdateManager.apply(info, false) }) {
            com.ghostsensei.drive.update.UpdateScreen {}
        }
        sweep("update-page", depth0 = 1)
        assertNoCrashes()
    }

    @Test fun aiKeyAndChat() {
        langEnglish(); seedDrive()
        val vm = DriveViewModel(app)
        show("ai-nokey") { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { com.ghostsensei.drive.ai.ui.NoKeyCard() } }
        sweep("ai-nokey", depth0 = 1)
        show("ai-settings") { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) { com.ghostsensei.drive.ui.settings.AiPage() } }
        sweep("ai-settings", depth0 = 2, maxTaps0 = 40, noDeeper = ::opensTextDialog)
        // The chat sheet holds a text field in its own window: Robolectric never idles on that (harness limit 1 in
        // QA_REPORT.md). Composing it without a crash is what is checked here; taps need a phone.
        try {
            show("ai-chat", onReset = { vm.showAiSheet.value = true }) {
                com.ghostsensei.drive.ai.AiAssistantSheet(vm, currentPlayingItem = null, onDismiss = {}, onOpenItem = {})
            }
            sweep("ai-chat", depth0 = 1, maxTaps0 = 40, skip = { it.contains("Mic", true) || it.contains("voice", true) })
        } catch (e: Throwable) {
            if (e::class.simpleName != "AppNotIdleException") throw e
            note("NOT-IDLE", "ai-chat sheet (composed; not idle under Robolectric)")
        }
        assertNoCrashes()
    }

    /** Player chrome pieces (the full PlayerScreen needs a Telegram stream): top bar, Smart Adjust, subtitles. */
    @Test fun playerChrome() {
        langEnglish()
        var closed = 0; var adjust = 0; var subs = 0; var info = 0; var share = 0
        show("player-topbar") {
            Box(Modifier.fillMaxSize()) {
                PlayerTopBar("A very long video file name that does not fit on a small phone.mkv", "1080p · 42:10 · 1.2 GB", onBack = { closed++ },
                    actions = listOf(
                        TopBarAction("subs", Icons.Filled.Subtitles, "Subtitles") { subs++ },
                        TopBarAction("adjust", Icons.Filled.Tune, "Smart Adjust") { adjust++ },
                        TopBarAction("share", Icons.Filled.Share, "Share") { share++ },
                        TopBarAction("info", Icons.Filled.Info, "Info") { info++ },
                    ))
            }
        }
        quickTaps = 12
        sweep("player-topbar", depth0 = 2)
        quickTaps = 0
        assertTrue("top bar buttons all fire: back=$closed subs=$subs adjust=$adjust share=$share info=$info", closed > 0 && subs > 0 && adjust > 0)

        lateinit var c: SmartAdjustController
        val exo = rule.runOnIdle { ExoPlayer.Builder(app).build() }
        show("smart-adjust") {
            c = rememberSmartAdjust(exo) { null }
            // the controller is re-created on every fresh render, so open the panel from inside
            androidx.compose.runtime.LaunchedEffect(c) { c.onItem(42L, 1920, 1080); c.open() }
            Box(Modifier.fillMaxSize()) { SmartAdjustPanel(c, Modifier.align(Alignment.BottomCenter)) }
        }
        assertTrue("Smart Adjust panel opens", c.panelOpen)
        sweep("smart-adjust", depth0 = 2, maxTaps0 = 40)
        // ✓ closes it
        rule.runOnIdle { c.done() }; idle()
        assertTrue("Smart Adjust panel closes", !c.panelOpen)
        rule.runOnIdle { exo.release() }

        val sc = SubtitleController(SubtitleStore.of(app), PlayerPrefs(app), SubtitleClock())
        sc.loadFor(7L)
        val cues = listOf(SubtitleCue(0, 5_000, "Kya haal hai bhai?"), SubtitleCue(6_000, 9_000, "Sab badhiya."))
        show("subtitles", onReset = { sc.page = com.ghostsensei.drive.player.subs.SubPage.MAIN }) {
            Box(Modifier.fillMaxSize()) {
                SubtitlePanel(c = sc, onDone = {}, onHeightChanged = {}, sources = emptyList(), externalName = "movie.srt",
                    externalCues = cues, onOpenDrive = {}, onOpenPhone = {}, onRemoveExternal = {}, positionMs = 1_000,
                    onSeek = {}, modifier = Modifier.align(Alignment.BottomCenter))
            }
        }
        sweep("subtitles", depth0 = 2, maxTaps0 = 40)
        assertNoCrashes()
    }
}
