package com.ghostsensei.drive

import com.ghostsensei.drive.ghostball.GbCopyFlow
import com.ghostsensei.drive.ghostball.GbEntry
import com.ghostsensei.drive.ghostball.GbLayerMode
import com.ghostsensei.drive.ghostball.GbLevel
import com.ghostsensei.drive.ghostball.GbLite
import com.ghostsensei.drive.ghostball.GbSlowFrameWatch
import com.ghostsensei.drive.ghostball.GbSupport
import com.ghostsensei.drive.ghostball.GhostBallLogic
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.9.21 Ghost Ball (Kanha 6:31 PM Nov 4): only the new "Share" tab opens Android's "Share one app" prompt (Filter /
 * Adjust never do), Android 13 and older never run Ghost Ball, and low-end phones get the lite copy (half size, 30 fps)
 * with one "Ye phone thoda slow hai" message.
 */
class GhostBallV2921Test {
    private var clock = 10_000L
    private fun src(rel: String): File = listOf(File("src/main/$rel"), File("app/src/main/$rel")).first { it.exists() }
    private fun gb(name: String) = src("java/com/ghostsensei/drive/ghostball/$name").readText()

    // ---------------- 1) Share-only consent ----------------
    @Test fun shareIsTheThirdTabNextToFilterAndAdjust() {
        val top = GhostBallLogic.ring(GbLevel.Top)
        assertEquals(listOf("filter", "adjust", "share"), top.map { it.id })
        assertEquals(listOf(GbEntry.Kind.FILTER_ROOT, GbEntry.Kind.ADJUST_ROOT, GbEntry.Kind.SHARE), top.map { it.kind })
        // Share is only on the top ring
        val others = listOf(GbLevel.FilterCategories, GbLevel.AdjustTools).flatMap { GhostBallLogic.ring(it) }
        assertFalse(others.any { it.kind == GbEntry.Kind.SHARE })
    }

    @Test fun effectsNeverOpenThePrompt() {
        val f = GbCopyFlow(copySupported = true) { clock }
        // every kind of pick: finished taps, drags, neutral, after a refusal, hundreds of them
        repeat(300) { i ->
            assertFalse(f.consentPending)
            f.onEffect(neutral = i % 7 == 0, finalPick = i % 2 == 0, copyRunning = false)
            if (i == 150) f.onRefused(wantMessage = true)
            clock += 40
        }
        assertEquals(0, f.consentRequests)
        assertFalse(f.consentPending)
        // the value is remembered but nothing is drawn until sharing runs
        assertEquals(GbLayerMode.WAIT, f.layer(neutral = false, copyRunning = false))
    }

    @Test fun onlyShareOpensThePromptOnce() {
        val f = GbCopyFlow(true) { clock }
        assertTrue(f.onShare(copyRunning = false))
        assertTrue(f.consentPending)
        repeat(20) { assertFalse(f.onShare(copyRunning = false)) }          // never two prompts
        repeat(20) { assertFalse(f.onEffect(false, true, false)) }          // picks while it's open: nothing
        assertEquals(1, f.consentRequests)
        f.onGranted()
        // live: effects apply live, Share / picks ask nothing
        repeat(50) { assertFalse(f.onEffect(it % 3 == 0, true, copyRunning = true)) }
        assertFalse(f.onShare(copyRunning = true))
        assertEquals(1, f.consentRequests)
        assertEquals(GbLayerMode.COPY, f.layer(neutral = false, copyRunning = true))
    }

    @Test fun shareAfterCancelAsksAgain() {
        val f = GbCopyFlow(true) { clock }
        assertTrue(f.onShare(false)); f.onRefused(wantMessage = true)
        clock += 500
        assertTrue(f.onShare(false))   // a deliberate tap of Share may ask again
        assertEquals(2, f.consentRequests)
    }

    @Test fun pehleShareDabaoHintOnlyOnce() {
        val f = GbCopyFlow(true) { clock }
        assertFalse(f.onEffect(neutral = false, finalPick = false, copyRunning = false))   // a drag: no hint yet
        assertFalse(f.onEffect(neutral = true, finalPick = true, copyRunning = false))     // ORIGINAL: no hint
        assertTrue(f.onEffect(neutral = false, finalPick = true, copyRunning = false))     // first real pick → hint
        repeat(100) { assertFalse(f.onEffect(false, true, false)); clock += 1_000 }       // never repeated
        assertEquals(0, f.consentRequests)
        // live from the start → no hint at all; Android 13 → no hint, no prompt
        val live = GbCopyFlow(true) { clock }
        assertFalse(live.onEffect(false, true, copyRunning = true))
        val old = GbCopyFlow(false) { clock }
        assertFalse(old.onEffect(false, true, false)); assertFalse(old.onShare(false))
    }

    @Test fun wiringShareOnlyOpensThePrompt() {
        val svc = gb("GhostBallService.kt")
        // onSettings (every Filter / Adjust change) never calls the prompt
        val onSettings = svc.substring(svc.indexOf("override fun onSettings("), svc.indexOf("override fun requestExpanded("))
        assertFalse(onSettings.contains("askCaptureConsent"))
        assertTrue(onSettings.contains("MSG_SHARE_FIRST"))
        // the prompt is opened only from the Share tab and "Dusri app pe lagao" (both through the flow)
        val calls = Regex("""askCaptureConsent\(\)""").findAll(svc).count()
        assertEquals(3, calls)   // the definition + requestShare + useOnAnotherApp
        assertTrue(svc.contains("if (flow.onShare(copyRunning)) askCaptureConsent()"))
        assertTrue(svc.contains("if (flow.onAnotherApp()) askCaptureConsent()"))
        val view = gb("GhostBallView.kt")
        assertTrue(view.contains("GbEntry.Kind.SHARE -> host.requestShare()"))
        assertEquals(1, Regex("""host\.requestShare\(\)""").findAll(view).count())
        // the same capture flow as 2.9.20 (user-choice "Share one app" on Android 14+)
        assertTrue(gb("GhostBallCaptureActivity.kt").contains("MediaProjectionConfig.createConfigForUserChoice()"))
        // "● Live", Reset and "Dusri app pe lagao" are still there
        assertTrue(view.contains("tr(\"● Live\", \"● Live\", \"● लाइव\")"))
        assertTrue(view.contains("tr(\"Reset\", \"Reset\", \"रीसेट\")"))
        assertTrue(view.contains("tr(\"Use on another app\", \"Dusri app pe lagao\", \"दूसरी ऐप पर लगाएँ\")"))
        assertTrue(view.contains("tr(\"Tap Share first\", \"Pehle Share dabao\", \"पहले Share दबाएँ\")"))
    }

    // ---------------- 2) Android 13 and older ----------------
    @Test fun api34Gate() {
        for (sdk in 26..33) assertFalse("API $sdk", GbSupport.supported(sdk))
        for (sdk in 34..36) assertTrue("API $sdk", GbSupport.supported(sdk))
        assertEquals(34, GbSupport.MIN_SDK)
    }

    @Test fun api34GateWiring() {
        val svc = gb("GhostBallService.kt")
        val start = svc.substring(svc.indexOf("fun start(ctx: Context): Boolean"), svc.indexOf("fun stop(ctx: Context)"))
        assertTrue(start.contains("if (!GbSupport.supported(Build.VERSION.SDK_INT)) return false"))
        assertTrue(start.indexOf("GbSupport.supported") < start.indexOf("startForegroundService"))
        val boot = gb("GhostBallBootReceiver.kt")
        assertTrue(boot.contains("if (!GbSupport.supported(Build.VERSION.SDK_INT)) return"))
        assertTrue(boot.indexOf("GbSupport.supported") < boot.indexOf("GhostBallService.start(context)"))
        val card = gb("GhostBallSettingsCard.kt")
        assertTrue(card.contains("enabled = supported"))
        assertTrue(card.contains("\"Ghost Ball ke liye Android 14 ya usse naya chahiye\""))
    }

    // ---------------- 3) lite mode ----------------
    @Test fun liteModeSelection() {
        val gb = 1024L * 1024L * 1024L
        assertTrue(GbLite.isLowEnd(lowRamDevice = true, totalRamBytes = 8 * gb, glEsVersion = 0x30002))
        assertTrue(GbLite.isLowEnd(false, 2 * gb, 0x30002))
        assertTrue(GbLite.isLowEnd(false, 3 * gb - 1, 0x30002))
        assertFalse(GbLite.isLowEnd(false, 3 * gb, 0x30002))
        assertTrue(GbLite.isLowEnd(false, 6 * gb, 0x20000))       // OpenGL ES 2.0
        assertFalse(GbLite.isLowEnd(false, 6 * gb, 0x30000))      // ES 3.0
        assertFalse(GbLite.isLowEnd(false, 12 * gb, 0x30002))
        assertFalse(GbLite.isLowEnd(false, 0L, 0))                // unknown values never count
    }

    @Test fun liteCapturesAtHalfResolution() {
        assertEquals(listOf(540, 1200), GbLite.captureSize(1080, 2400, lite = true).toList())
        assertEquals(listOf(360, 780), GbLite.captureSize(720, 1560, true).toList())
        assertEquals(listOf(1080, 2400), GbLite.captureSize(1080, 2400, lite = false).toList())
        val odd = GbLite.captureSize(1082, 2318, true)
        assertTrue(odd[0] % 2 == 0 && odd[1] % 2 == 0)
        assertTrue(odd[0] <= 541 && odd[1] <= 1159)
        val svc = gb("GhostBallService.kt")
        assertTrue(svc.contains("GbLite.captureSize(full.first, full.second, lite)"))
        assertTrue(svc.contains("GbLite.captureSize(it[0], it[1], lite)"))
        assertTrue(svc.contains("GbLite.isLowEnd(am.isLowRamDevice, mi.totalMem, am.deviceConfigurationInfo.reqGlEsVersion)"))
    }

    private fun drawnPerSecond(lite: Boolean, hz: Int): Int {
        var last = 0L; var drawn = 0
        val step = 1000.0 / hz
        for (i in 0 until hz) {
            val t = 1_000L + (i * step).toLong()
            if (GbLite.drawNow(lite, t, last)) { drawn++; last = t }
        }
        return drawn
    }

    @Test fun liteCapsAt30Fps() {
        for (hz in listOf(60, 90, 120, 144)) {
            val n = drawnPerSecond(lite = true, hz = hz)
            assertTrue("$hz Hz → $n", n in 28..GbLite.MAX_FPS + 1)
            assertEquals(hz, drawnPerSecond(lite = false, hz = hz))   // normal phones: every frame, as before
        }
        assertEquals(30, GbLite.MAX_FPS)
        val r = gb("GhostBallCopyRenderer.kt")
        assertTrue(r.contains("GbLite.drawNow(lite, now, lastDrawMs)"))
    }

    @Test fun slowFrameWarningOnce() {
        val w = GbSlowFrameWatch()
        var t = 0L; var shown = 0
        // 2.9 s of slow frames → not yet
        while (t < 2_900) { if (w.onFrame(60, t)) shown++; t += 60 }
        assertEquals(0, shown)
        // a fast frame starts over
        assertFalse(w.onFrame(20, t)); t += 20
        val restart = t
        while (t - restart < 2_950) { if (w.onFrame(70, t)) shown++; t += 70 }
        assertEquals(0, shown)
        while (t - restart < 3_200) { if (w.onFrame(70, t)) shown++; t += 70 }
        assertEquals(1, shown)
        assertTrue(w.warned)
        // never again
        repeat(500) { if (w.onFrame(200, t)) shown++; t += 200 }
        assertEquals(1, shown)
    }

    @Test fun slowFrameWarningNeedsThreeSecondsStraight() {
        val w = GbSlowFrameWatch()
        var t = 0L
        // exactly 50 ms is not "> 50 ms"
        repeat(200) { assertFalse(w.onFrame(50, t)); t += 50 }
        // slow frames with a 2 s pause in between: the pause starts over
        repeat(30) { assertFalse(w.onFrame(80, t)); t += 80 }          // 2.4 s
        t += 2_000
        repeat(30) { assertFalse(w.onFrame(80, t)); t += 80 }          // 2.4 s again
        // already shown on this phone → never
        val shownBefore = GbSlowFrameWatch(alreadyWarned = true)
        var tt = 0L
        repeat(200) { assertFalse(shownBefore.onFrame(500, tt)); tt += 500 }
        val svc = gb("GhostBallService.kt")
        assertTrue(svc.contains("if (prefs.slowWarned) return"))
        assertTrue(svc.contains("\"Ye phone thoda slow hai, effect halka chalega\""))
    }

    // ---------------- new texts in all 31 tables ----------------
    @Test fun newTextsTranslatedEverywhere() {
        val dir = listOf(File("src/main/assets/i18n"), File("app/src/main/assets/i18n")).first { it.isDirectory }
        val files = dir.listFiles { f -> f.name.endsWith(".json") }!!.sortedBy { it.name }
        assertEquals(31, files.size)
        val keys = listOf("Share", "Tap Share first", "Open the app you want the effect on, then tap Share",
            "This phone is a bit slow, the effect will run lighter", "Ghost Ball needs Android 14 or newer")
        for (f in files) {
            val s = Json.parseToJsonElement(f.readText()).jsonObject["s"]!!.jsonObject
            for (k in keys) assertTrue("${f.name}: $k", s[k]?.jsonPrimitive?.content?.isNotBlank() == true)
            assertTrue(f.name, s["Ghost Ball needs Android 14 or newer"]!!.jsonPrimitive.content.contains("14"))
        }
    }
}
