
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.ghostsensei.drive.ui.v3.Cam3
import com.ghostsensei.drive.ui.v3.Tilt3D
import com.ghostsensei.drive.ui.v3.Tex3D
import com.ghostsensei.drive.ui.v3.drawBackdrop
import com.ghostsensei.drive.ui.v3.drawGhost
import com.ghostsensei.drive.ui.v3.mascotBody
import com.ghostsensei.drive.ui.v3.mascotInk
import com.ghostsensei.drive.ui.v3.MascotLook


/** 3D theme family: catalog rules, projection math, tilt prefs, every scene draws at all densities, and (with GD_SHOTS=<dir>) previews + frames. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Themes3DTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val ids3d = listOf("3d-solar", "3d-beach", "3d-sunset", "3d-night", "3d-galaxy", "3d-earth", "3d-tunnel", "3d-peaks")

    @Test fun familyIsComplete() {
        val fam = ThemeCatalogV3.of(ThemeFamily.THREE_D)
        assertEquals(listOf("studio-relief")+ids3d, fam.map { it.id })
        val scenes = setOf(Backdrop.SOLAR, Backdrop.BEACH, Backdrop.NIGHT_SKY, Backdrop.GALAXY, Backdrop.GLOBE, Backdrop.TUNNEL, Backdrop.PEAKS, Backdrop.RELIEF)
        assertEquals(scenes, fam.map { it.backdrop }.toSet())
        assertTrue(fam.all { it.isAnimated })
        assertTrue(fam.filter { it.id!="studio-relief" }.all { it.mascot != MascotLook.NONE })
        assertEquals(MascotLook.NONE,fam.first { it.id=="studio-relief" }.mascot)
        assertTrue(fam.first { it.id == "3d-beach" }.extra.size == 6 && fam.first { it.id == "3d-peaks" }.extra.size == 6)
    }

    @Test fun projectionIsPerspective() {
        val c = Cam3()
        c.set(0f, 0f, 10f, 500f, 100f, 100f)
        assertTrue(c.p(0f, 0f, 0f)); assertEquals(100f, c.sx, 1e-3f); assertEquals(100f, c.sy, 1e-3f); assertEquals(50f, c.scale, 1e-3f)
        c.p(1f, 0f, 0f); val near = c.sx - 100f
        c.p(1f, 0f, 10f); val far = c.sx - 100f
        assertTrue("farther = smaller", far < near && far > 0f)
        c.p(0f, 1f, 0f); assertTrue("y is up", c.sy < 100f)
        c.set(0f, 0.5f, 10f, 500f, 100f, 100f) // looking down: far points rise on screen
        c.p(0f, 0f, 5f); val farY = c.sy; c.p(0f, 0f, -5f); val nearY = c.sy
        assertTrue(farY < nearY)
        c.set(0f, 0f, 10f, 500f, 0f, 0f); assertTrue("behind the eye is culled", !c.p(0f, 0f, -11f))
    }

    @Test fun texturesArePaintedByCode() {
        Tex3D.prepareNow()
        assertTrue(Tex3D.ready)
        val e = Tex3D.earth!!; val oc = Tex3D.earthOcean!!
        val oceanShare = oc.count { it.toInt() == 1 } / oc.size.toFloat()
        assertTrue("globe has oceans and land ($oceanShare)", oceanShare in 0.35f..0.85f)
        assertEquals(Tex3D.EW * Tex3D.EH, e.size)
        assertEquals(256, Tex3D.galaxy!!.width)
    }

    @Test fun tiltPrefsAndDrag() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        Tilt3D.load(ctx); assertTrue(Tilt3D.enabled.value)
        Tilt3D.drag(0.2f, -0.1f); assertTrue(Tilt3D.x.floatValue > 0f && Tilt3D.y.floatValue < 0f)
        Tilt3D.drag(5f, 5f); assertEquals(1f, Tilt3D.x.floatValue, 0f)
        repeat(200) { Tilt3D.relax(0.12f) }; assertEquals(0f, Tilt3D.x.floatValue, 0f)
        Tilt3D.setEnabled(ctx, false); Tilt3D.load(ctx); assertTrue(!Tilt3D.enabled.value)
        Tilt3D.setEnabled(ctx, true); Tilt3D.reset()
    }

    /** Every 3D scene draws at every density, many times and with tilt, without throwing; timings logged (desktop CPU, rough). */
    @Test fun everySceneDraws() {
        Tex3D.prepareNow()
        val img = ImageBitmap(360, 780)
        val canvas = ComposeCanvas(img)
        val ds = CanvasDrawScope()
        val log = StringBuilder()
        ThemeCatalogV3.of(ThemeFamily.THREE_D).forEach { th ->
            for (k in floatArrayOf(1f, 0.6f, 0.3f)) {
                Tilt3D.x.floatValue = if (k < 0.5f) -0.6f else 0.4f; Tilt3D.y.floatValue = 0.3f
                val t0 = System.nanoTime()
                for (f in 0 until 12) {
                    ds.draw(Density(1f), LayoutDirection.Ltr, canvas, androidx.compose.ui.geometry.Size(360f, 780f)) {
                        drawBackdrop(th, 3f + f * 37.1f, k)
                    }
                }
                log.append("%s k=%.1f %.1f ms/frame\n".format(th.id, k, (System.nanoTime() - t0) / 12e6))
            }
        }
        Tilt3D.reset()
        System.out.println(log)
        shotsDir()?.let { File(it, "draw_timings.txt").writeText(log.toString()) }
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

    @Test fun renderPreviews3D() {
        val dir = shotsDir() ?: return
        Tex3D.prepareNow()
        val time = mutableFloatStateOf(STILL_T)
        val theme = mutableStateOf(ThemeCatalogV3.get("3d-solar")!!)
        val mode = mutableStateOf("classic")
        rule.setContent {
            val t = theme.value
            when (mode.value) {
                "classic" -> Themed(t, UiModeV3.CLASSIC, time) { ClassicMock(t) }
                "scene" -> Box(Modifier.fillMaxSize().drawBehind {
                    val tt = time.value
                    drawBackdrop(t, tt, 1f)
                    val u = size.width / 360f
                    drawGhost(Offset(size.width * 0.14f, size.height * 0.80f), 50f * u, tt, mascotBody(t), mascotInk(t), Color(t.primary), t.mascot, seed = 1, alpha = 0.95f)
                })
                "picker" -> Themed(t, UiModeV3.CLASSIC, time) {
                    Box(Modifier.fillMaxSize().background(Color(t.bg))) {
                        ThemePickerContent(t.id, UiModeV3.CLASSIC, MotionV3.FULL, true, ThemeFamily.THREE_D, time, {}, {}, {}, {}, {}, {})
                    }
                }
            }
        }
        ids3d.forEachIndexed { i, id ->
            theme.value = ThemeCatalogV3.get(id)!!; mode.value = "classic"; time.floatValue = STILL_T
            rule.waitForIdle(); shot(dir, "3d_%02d_%s.png".format(i + 1, id))
            mode.value = "scene"; rule.waitForIdle(); shot(dir, "scene_%02d_%s.png".format(i + 1, id), 0.6f)
        }
        theme.value = ThemeCatalogV3.get("3d-solar")!!; mode.value = "picker"; rule.waitForIdle(); shot(dir, "picker_3d.png")
        val sdir = File(dir, "site").apply { mkdirs() }
        ids3d.forEach { id ->
            theme.value = ThemeCatalogV3.get(id)!!; mode.value = "classic"; time.floatValue = STILL_T
            rule.waitForIdle(); shot(sdir, "$id.png", 0.25f)
        }
        // animation frames: 15 fps, 2.5 s per theme, rendered by the real drawing code (UI mock on top)
        val fps = (System.getenv("GD_FPS") ?: "15").toInt()
        val per = (System.getenv("GD_SECS") ?: "2.5").toFloat()
        val fdir = File(dir, "frames").apply { mkdirs() }
        var n = 0
        val order = (System.getenv("GD_IDS") ?: ids3d.joinToString(",")).split(",")
        order.forEach { id ->
            theme.value = ThemeCatalogV3.get(id)!!; mode.value = System.getenv("GD_MODE") ?: "classic"
            for (f in 0 until (fps * per).toInt()) {
                time.floatValue = STILL_T + f / fps.toFloat()
                Tilt3D.x.floatValue = 0.35f * kotlin.math.sin(f / (fps * per) * 6.283f); Tilt3D.y.floatValue = 0f
                rule.waitForIdle(); shot(fdir, "f_%04d.png".format(n++), (System.getenv("GD_SCALE") ?: "0.6").toFloat())
            }
        }
        Tilt3D.reset()
    }
}
