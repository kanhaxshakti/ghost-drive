
package com.ghostsensei.drive

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.ui.Tab
import com.ghostsensei.drive.ui.v3.Backdrop
import com.ghostsensei.drive.ui.v3.BackdropMath
import com.ghostsensei.drive.ui.v3.LocalThemeClock
import com.ghostsensei.drive.ui.v3.MotionV3
import com.ghostsensei.drive.ui.v3.PremiumHomeContent
import com.ghostsensei.drive.ui.v3.PremiumPlayerChrome
import com.ghostsensei.drive.ui.v3.PremiumSettingsHome
import com.ghostsensei.drive.ui.v3.STILL_T
import com.ghostsensei.drive.ui.v3.ThemeCatalogV3
import com.ghostsensei.drive.ui.v3.ThemeFamily
import com.ghostsensei.drive.ui.v3.ThemePickerContent
import com.ghostsensei.drive.ui.v3.ThemeV3
import com.ghostsensei.drive.ui.v3.ThemeV3Engine
import com.ghostsensei.drive.ui.v3.ThemeV3Frame
import com.ghostsensei.drive.ui.v3.ThemeV3Prefs
import com.ghostsensei.drive.ui.v3.UiModeV3
import com.ghostsensei.drive.ui.v3.themeCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Themes v3 + Premium UI: catalog rules, prefs, and (with GD_SHOTS=<dir>) preview screenshots + animation frames. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemesV3Test {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun catalogIsBigDistinctAndValid() {
        val all = ThemeCatalogV3.ALL
        assertTrue("40–60 themes", all.size in 40..60)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        all.forEach { assertTrue(it.id, it.id.matches(Regex("^[a-z0-9][a-z0-9-]{0,60}$"))) }
        ThemeFamily.entries.forEach { f -> assertTrue("family $f has ≥4", all.count { it.family == f } >= 4) }
        assertTrue(all.filter { it.family == ThemeFamily.GHOST_PRIME }.all { it.premium })
        // every animated backdrop kind is used at least once
        Backdrop.entries.filter { it != Backdrop.NONE }.forEach { b -> assertTrue("backdrop $b used", all.any { it.backdrop == b }) }
        // no two themes share palette + backdrop + card style (really different, not recoloured copies)
        assertEquals(all.size, all.map { Triple(it.primary, it.backdrop, it.card) }.toSet().size)
        assertNull(ThemeCatalogV3.get("nope")); assertNotNull(ThemeCatalogV3.get("prime-onyx"))
    }

    @Test fun schemesAreReadable() {
        fun lum(c: Color) = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue
        ThemeCatalogV3.ALL.forEach { t ->
            val s = ThemeV3Engine.scheme(t, backdropBehind = true)
            val bgL = lum(Color(t.bg)); val onL = lum(s.onBackground)
            assertTrue("${t.id} text vs background", kotlin.math.abs(bgL - onL) > 0.45f)
            assertTrue("${t.id} button text", kotlin.math.abs(lum(s.primary) - lum(s.onPrimary)) > 0.3f)
            assertTrue("${t.id} see-through bg", s.background.alpha < 0.5f)
        }
    }

    @Test fun prefsRoundTrip() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        ThemeV3Prefs.resetForTest(); ThemeV3Prefs.load(ctx)
        assertEquals(UiModeV3.CLASSIC, ThemeV3Prefs.uiMode.value)
        ThemeV3Prefs.setTheme(ctx, "neon-synth"); ThemeV3Prefs.setUiMode(ctx, UiModeV3.PREMIUM); ThemeV3Prefs.setMotion(ctx, MotionV3.CALM); ThemeV3Prefs.setBuddy(ctx, false)
        ThemeV3Prefs.setTheme(ctx, "not-a-theme")
        assertNull(ThemeV3Prefs.themeId.value)
        ThemeV3Prefs.setTheme(ctx, "neon-synth")
        ThemeV3Prefs.resetForTest(); ThemeV3Prefs.load(ctx)
        assertEquals("neon-synth", ThemeV3Prefs.themeId.value)
        assertEquals(UiModeV3.CLASSIC, ThemeV3Prefs.uiMode.value)   // v2.9.13: one UI for everyone
        assertEquals(MotionV3.CALM, ThemeV3Prefs.motion.value)
        assertEquals(false, ThemeV3Prefs.buddy.value)
        ThemeV3Prefs.resetForTest()
    }

    @Test fun mathIsStable() {
        assertEquals(BackdropMath.h(3, 7), BackdropMath.h(3, 7), 0f)
        repeat(200) { assertTrue(BackdropMath.h(it, 1) in 0f..1f) }
        assertEquals(1f, BackdropMath.wrap(-1f, 2f), 1e-6f)
    }

    // ───────────────────────────────────────── previews (only when GD_SHOTS is set)

    private fun shotsDir(): File? = System.getProperty("gd.shots")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }

    private fun shot(dir: File, name: String, scale: Float = 0.5f) {
        runCatching {
            val v = rule.activity.window.decorView
            var drawn: Bitmap? = null     // our own draw target - this helper owns it
            var scaled: Bitmap? = null    // our own scaled copy - this helper owns it
            // The fallback capture may be framework/Compose-owned: never recycled here, only read.
            try {
                val base = runCatching {
                    Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }.also { drawn = it }
                }.getOrElse { rule.onRoot().captureToImage().asAndroidBitmap() }
                val out = if (scale != 1f) Bitmap.createScaledBitmap(base, (base.width * scale).toInt(), (base.height * scale).toInt(), true).also { scaled = it } else base
                File(dir, name).outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } finally {
                // @GraphicsMode(NATIVE): owned buffers are real skia memory; free them at once, or hundreds of
                // shots per class accumulate inside one test JVM. Only owned buffers are recycled (scaled is
                // always a distinct object when present); the fallback capture stays with the framework.
                runCatching { scaled?.recycle() }
                runCatching { drawn?.recycle() }
            }
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }

    private val sampleItems: List<DriveItem> = listOf(
        DriveItem.Folder(FolderEntity("f1", "College Notes", null, 0L)),
        DriveItem.Folder(FolderEntity("f2", "Movies", null, 0L, starred = true)),
        file(1, "Trip to Manali.mp4", "VIDEO", "video/mp4", 734_003_200),
        file(2, "Aadhaar scan.pdf", "PDF", "application/pdf", 1_240_000),
        file(3, "Diwali family photo.jpg", "IMAGE", "image/jpeg", 4_800_000, starred = true),
        file(4, "Project report final.docx", "DOC", "application/msword", 860_000),
        file(5, "Lo-fi beats.mp3", "AUDIO", "audio/mpeg", 6_300_000),
    )

    private fun file(id: Long, name: String, kind: String, mime: String, size: Long, starred: Boolean = false) = DriveItem.File(
        ItemEntity(id, 1_762_000_000L - id * 86_400, kind, name, mime, size, "", id.toInt(), null, null, 0, 0, 0, false, null, starred),
    )

    /** A classic-layout screen (top bar, search, list, bottom nav, +) in the theme — what Classic UI looks like with it. */
    @Composable
    private fun ClassicMock(t: ThemeV3) {
        val cs = MaterialTheme.colorScheme
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(top = 28.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Menu, null, tint = cs.onBackground)
                    Spacer(Modifier.width(14.dp))
                    Text("Ghost Drive", style = MaterialTheme.typography.titleLarge, color = cs.onBackground, modifier = Modifier.weight(1f))
                    Icon(Icons.Filled.Search, null, tint = cs.onBackground)
                }
                Text(t.name.uppercase() + " · " + t.family.title, style = MaterialTheme.typography.labelMedium, color = cs.primary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                val rows = listOf(Icons.Filled.Folder to "College Notes", Icons.Filled.Movie to "Trip to Manali.mp4", Icons.Filled.PictureAsPdf to "Aadhaar scan.pdf", Icons.Filled.Image to "Diwali family photo.jpg", Icons.Filled.Folder to "Movies")
                rows.forEachIndexed { i, (ic, n) ->
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 5.dp).fillMaxWidth().height(62.dp).themeCard(t, MaterialTheme.shapes.medium, cs.surface).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(38.dp).clip(MaterialTheme.shapes.small).background((if (i % 2 == 0) cs.primary else cs.secondary).copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                            Icon(ic, null, tint = if (i % 2 == 0) cs.primary else cs.secondary)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(n, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1)
                            Text(if (ic == Icons.Filled.Folder) "Folder" else "${12 + i * 37} MB · 2 Nov", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        }
                    }
                }
            }
            FloatingActionButton(onClick = {}, containerColor = cs.primary, shape = MaterialTheme.shapes.large,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 100.dp)) { Icon(Icons.Filled.Add, null) }
            NavigationBar(containerColor = cs.surfaceContainerLow.copy(alpha = 0.92f), modifier = Modifier.align(Alignment.BottomCenter)) {
                listOf(Icons.Filled.Home to "Home", Icons.Filled.Star to "Starred", Icons.Filled.Image to "Photos", Icons.Filled.Folder to "Files").forEachIndexed { i, (ic, l) ->
                    NavigationBarItem(selected = i == 0, onClick = {}, icon = { Icon(ic, null) }, label = { Text(l) })
                }
            }
        }
    }

    @Composable
    private fun Themed(t: ThemeV3, ui: UiModeV3, time: androidx.compose.runtime.State<Float>, content: @Composable () -> Unit) {
        MaterialTheme(colorScheme = ThemeV3Engine.scheme(t, true), shapes = ThemeV3Engine.shapes(t), typography = ThemeV3Engine.typography(t)) {
            ThemeV3Frame(t, ui, time, density = if (ui == UiModeV3.PREMIUM) 0.5f else 1f) { content() }
        }
    }

    @Test fun renderPreviews() {
        val dir = shotsDir() ?: return
        val time = mutableFloatStateOf(STILL_T)
        val theme = mutableStateOf(ThemeCatalogV3.get("ghost-violet")!!)
        val mode = mutableStateOf("classic")
        rule.setContent {
            val t = theme.value
            when (mode.value) {
                "classic" -> Themed(t, UiModeV3.CLASSIC, time) { ClassicMock(t) }
                "premium" -> Themed(t, UiModeV3.PREMIUM, time) {
                    PremiumHomeContent(Tab.HOME, sampleItems, emptyList(), null, "", false, {}, {}, {}, {}, {}, {}, {}, {}, {}, now = 1_762_180_000_000L, transitions = false)
                }
                "premium_settings" -> Themed(t, UiModeV3.PREMIUM, time) { PremiumSettingsHome({}, {}, {}) }
                "picker" -> Themed(t, UiModeV3.CLASSIC, time) {
                    Box(Modifier.fillMaxSize().background(Color(t.bg))) {
                        ThemePickerContent(t.id, UiModeV3.PREMIUM, MotionV3.FULL, true, null, time, {}, {}, {}, {}, {}, {})
                    }
                }
                "player" -> Themed(t, UiModeV3.PREMIUM, time) {
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF1D3B53), Color(0xFF6A4C93), Color(0xFFE76F51))))) {
                        PremiumPlayerChrome("Trip to Manali.mp4", playing = true, positionMs = 754_000, durationMs = 2_712_000, {}, {}, {}, {}, {}, {})
                    }
                }
            }
        }
        val classic = listOf("ghost-violet", "prime-onyx", "neon-synth", "ink-sakura", "pixel-sky", "fest-diwali", "space-orbit", "nature-snow", "fest-holi", "amoled-rain", "neon-arcade", "fest-rangoli")
        classic.forEachIndexed { i, id ->
            theme.value = ThemeCatalogV3.get(id)!!; mode.value = "classic"; time.floatValue = STILL_T + i * 0.37f
            rule.waitForIdle(); shot(dir, "theme_%02d_%s.png".format(i + 1, id))
        }
        listOf("prime-pearl", "ghost-midnight", "neon-rain").forEach { id ->
            theme.value = ThemeCatalogV3.get(id)!!; mode.value = "premium"; time.floatValue = STILL_T
            rule.waitForIdle(); shot(dir, "premium_home_$id.png")
        }
        theme.value = ThemeCatalogV3.get("prime-onyx")!!; mode.value = "premium_settings"; rule.waitForIdle(); shot(dir, "premium_settings_prime-onyx.png")
        theme.value = ThemeCatalogV3.get("prime-onyx")!!; mode.value = "player"; rule.waitForIdle(); shot(dir, "premium_player.png")
        theme.value = ThemeCatalogV3.get("ghost-violet")!!; mode.value = "picker"; rule.waitForIdle(); shot(dir, "theme_picker.png")

        // one small preview per theme for the site catalog (/themes/previews/<id>.png)
        val sdir = File(dir, "site").apply { mkdirs() }
        ThemeCatalogV3.ALL.forEach { t ->
            theme.value = t; mode.value = "classic"; time.floatValue = STILL_T
            rule.waitForIdle(); shot(sdir, t.id + ".png", 0.25f)
        }

        // animation frames: 12 fps, 2.5 s per theme → stitched into a short video by the build script
        val fdir = File(dir, "frames").apply { mkdirs() }
        var n = 0
        listOf("ghost-violet", "neon-synth", "fest-diwali", "ink-sakura", "space-orbit", "pixel-sky", "fest-holi", "prime-onyx").forEach { id ->
            theme.value = ThemeCatalogV3.get(id)!!; mode.value = "classic"
            for (f in 0 until 30) {
                time.floatValue = STILL_T + f / 12f
                rule.waitForIdle(); shot(fdir, "f_%04d.png".format(n++), 0.4f)
            }
        }
    }
}
