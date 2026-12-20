package com.ghostsensei.drive

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.edit.photo.Adjustments
import com.ghostsensei.drive.edit.photo.FilterPanel
import com.ghostsensei.drive.edit.photo.PhotoEditState
import com.ghostsensei.drive.edit.photo.PhotoFilter
import com.ghostsensei.drive.edit.photo.PhotoPreset
import com.ghostsensei.drive.edit.photo.PhotoPresetStore
import com.ghostsensei.drive.edit.photo.PresetSave
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** v2.9.17: up to 10 named "My presets" in the photo editor's Filters panel. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoPresetsV2917Test {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun prefs() = ctx.getSharedPreferences(PhotoPresetStore.PREFS, Context.MODE_PRIVATE)
    private var t = 1_000L
    private fun store() = PhotoPresetStore(prefs()) { t++ }
    private val look = PhotoEditState(filter = PhotoFilter.TEAL_ORANGE, filterIntensity = 0.7f,
        adjust = Adjustments(brightness = 0.2f, contrast = 0.3f, warmth = -0.4f, vignette = 0.5f), autoEnhance = true)

    @Before fun clean() { prefs().edit().clear().commit() }

    @Test fun saveApplyAndPersist() {
        val s = store()
        val r = s.save("  Golden hour  ", look)
        assertTrue(r is PresetSave.Saved)
        val p = (r as PresetSave.Saved).preset
        assertEquals("Golden hour", p.name)
        // a brand-new store on the same prefs (= app restart) reads it back exactly
        val back = PhotoPresetStore(prefs()).all()
        assertEquals(listOf(p), back)
        // applying changes only filter + adjust + auto-enhance; crop / rotation / layers stay
        val other = PhotoEditState(rotation = 90, filter = PhotoFilter.MONO)
        val applied = back[0].applyTo(other)
        assertEquals(90, applied.rotation)
        assertEquals(PhotoFilter.TEAL_ORANGE, applied.filter); assertEquals(0.7f, applied.filterIntensity, 1e-4f)
        assertEquals(look.adjust, applied.adjust); assertTrue(applied.autoEnhance)
    }

    @Test fun capAtTenThenReplace() {
        val s = store()
        repeat(10) { i -> assertTrue(s.save("P$i", look.copy(filterIntensity = i / 10f)) is PresetSave.Saved) }
        assertTrue(s.isFull)
        assertEquals(PresetSave.Full, s.save("eleventh", look))       // nothing written at 10
        assertEquals(10, s.all().size)
        val victim = s.all()[3]
        val np = s.replace(victim.id, "New look", PhotoEditState(filter = PhotoFilter.NOIR))!!
        val all = s.all()
        assertEquals(10, all.size)
        assertEquals("New look", all[3].name); assertEquals(PhotoFilter.NOIR, all[3].filter); assertEquals(np.id, all[3].id)
        assertFalse(all.any { it.id == victim.id })
        assertNull(s.replace(424242L, "x", look))
    }

    @Test fun renameDeleteAndNames() {
        val s = store()
        val a = (s.save("A", look) as PresetSave.Saved).preset
        val b = (s.save("", look) as PresetSave.Saved).preset
        assertEquals("Preset 1", b.name)                              // blank → first free "Preset N"
        assertTrue(s.rename(a.id, "Wedding warm tones for Instagram reels")) // long → trimmed to 24
        assertEquals(PhotoPresetStore.MAX_NAME, s.all().first { it.id == a.id }.name.length)
        assertTrue(s.delete(b.id)); assertFalse(s.delete(b.id))
        assertEquals(listOf(a.id), PhotoPresetStore(prefs()).all().map { it.id })
        assertFalse(s.rename(999L, "x"))
    }

    @Test fun corruptOrOldDataNeverCrashes() {
        prefs().edit().putString(PhotoPresetStore.KEY, "{not json").commit()
        assertEquals(emptyList<PhotoPreset>(), store().all())
        prefs().edit().putString(PhotoPresetStore.KEY, """[{"id":5,"name":"x","filter":"GONE_FILTER"},{"nope":1}]""").commit()
        val l = store().all()
        assertEquals(1, l.size); assertEquals(PhotoFilter.NONE, l[0].filter); assertEquals(Adjustments(), l[0].adjust)
    }

    private fun shot(name: String) {
        val dir = File(System.getProperty("gd.shots")?.takeIf { it.isNotBlank() } ?: return).apply { mkdirs() }
        runCatching {
            val v = rule.activity.window.decorView
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(bmp))
            File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }

    private fun thumb(): Bitmap {
        val b = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        for (y in 0 until 128) for (x in 0 until 128) b.setPixel(x, y, android.graphics.Color.rgb(60 + x, 90 + y / 2, 200 - x))
        return b
    }

    @Test fun myPresetsTabSaveApplyScreenshot() {
        rule.waitForIdle()
        rule.runOnUiThread { Graph.prefs.chooseLanguage(com.ghostsensei.drive.data.UiLocale.ENGLISH) }
        val s = PhotoPresetStore.open(ctx)
        s.save("Golden hour", look); s.save("Moody B&W", PhotoEditState(filter = PhotoFilter.NOIR)); s.save("Soft skin", PhotoEditState(filter = PhotoFilter.SOFT, adjust = Adjustments(brightness = 0.15f)))
        val tb = thumb()
        var current by mutableStateOf(PhotoEditState())
        rule.runOnUiThread {
            rule.activity.setContent {
                com.ghostsensei.drive.ui.theme.GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) {
                    Column(Modifier.fillMaxSize().background(Color.Black).padding(12.dp)) {
                        FilterPanel(current, tb, onLive = { current = it }, onCommit = { current = it }, onDone = {})
                    }
                }
            }
        }
        rule.waitForIdle()
        shot("photo_filters_tab.png")
        rule.onNodeWithTag("tab_my_presets").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Golden hour").assertExists()
        rule.onNodeWithText("Save current").assertExists()
        shot("photo_my_presets_tab.png")
        rule.onNodeWithText("Golden hour").performClick()              // tap = apply
        rule.waitForIdle()
        assertEquals(PhotoFilter.TEAL_ORANGE, current.filter); assertEquals(look.adjust, current.adjust)
        shot("photo_my_presets_applied.png")
        rule.onNodeWithTag("preset_save").assertExists()
        // long-press → rename / delete menu (a dialog without a text field) → Delete
        val moody = PhotoPresetStore.open(ctx).all().first { it.name == "Moody B&W" }
        rule.onNodeWithTag("preset_${moody.id}").performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithText("Rename or delete this preset?").assertExists()   // dialog window: not in the decorView screenshot
        rule.onNodeWithText("Delete").performClick()
        rule.waitForIdle()
        assertEquals(listOf("Golden hour", "Soft skin"), PhotoPresetStore.open(ctx).all().map { it.name })
        rule.onNodeWithText("Moody B&W").assertDoesNotExist()
        // NOTE: the name / replace / rename dialogs are not driven here: on this Robolectric setup any AlertDialog with a
        // text field opened over MainActivity never reaches Compose idle (AppNotIdleException), so they are code-reviewed only.
    }

    @Test fun fullListShowsTenOfTenScreenshot() {
        rule.waitForIdle()
        rule.runOnUiThread { Graph.prefs.chooseLanguage(com.ghostsensei.drive.data.UiLocale.ENGLISH) }
        val s = PhotoPresetStore.open(ctx)
        repeat(10) { s.save("Look ${it + 1}", PhotoEditState(filter = PhotoFilter.entries[it + 1])) }
        val tb = thumb()
        rule.runOnUiThread {
            rule.activity.setContent {
                com.ghostsensei.drive.ui.theme.GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) {
                    var st by remember { mutableStateOf(PhotoEditState(filter = PhotoFilter.SUNSET)) }
                    Column(Modifier.fillMaxSize().background(Color.Black).padding(12.dp)) {
                        FilterPanel(st, tb, onLive = { st = it }, onCommit = { st = it }, onDone = {})
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("tab_my_presets").performClick(); rule.waitForIdle()
        rule.onNodeWithText("My presets 10/10", substring = true).assertExists()
        shot("photo_my_presets_full_10.png")
        assertEquals(PresetSave.Full, s.save("eleventh", PhotoEditState()))
    }
}
