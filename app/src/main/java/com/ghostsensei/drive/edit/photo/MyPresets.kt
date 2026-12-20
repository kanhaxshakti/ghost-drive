package com.ghostsensei.drive.edit.photo

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostsensei.drive.ai.tr
import org.json.JSONArray
import org.json.JSONObject

// ───────────────────────── v2.9.17 "My presets": up to 10 named Filter + Adjust combinations ─────────────────────────

/** One saved look: the filter (with its intensity), the Adjust sliders and auto-enhance. No geometry, layers or frames. */
data class PhotoPreset(
    val id: Long,
    val name: String,
    val filter: PhotoFilter = PhotoFilter.NONE,
    val intensity: Float = 1f,
    val adjust: Adjustments = Adjustments(),
    val autoEnhance: Boolean = false,
) {
    /** Applies the look to [st]; crop, rotation, text, stickers, frame and background stay as they are. */
    fun applyTo(st: PhotoEditState): PhotoEditState = st.copy(filter = filter, filterIntensity = intensity, adjust = adjust, autoEnhance = autoEnhance)

    /** Colour matrix for the thumbnail (filter × adjust). */
    fun previewMatrix(): FloatArray = ColorMath.concat(filter.matrix(intensity), adjust.matrix())

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("filter", filter.name); put("intensity", intensity.toDouble()); put("auto", autoEnhance)
        val a = adjust
        put("adjust", JSONObject().apply {
            put("brightness", a.brightness.toDouble()); put("contrast", a.contrast.toDouble()); put("saturation", a.saturation.toDouble())
            put("warmth", a.warmth.toDouble()); put("tint", a.tint.toDouble()); put("highlights", a.highlights.toDouble())
            put("shadows", a.shadows.toDouble()); put("vignette", a.vignette.toDouble()); put("sharpen", a.sharpen.toDouble()); put("blur", a.blur.toDouble())
        })
    }

    companion object {
        fun from(id: Long, name: String, st: PhotoEditState) =
            PhotoPreset(id, name, st.filter, st.filterIntensity, st.adjust, st.autoEnhance)

        fun fromJson(o: JSONObject): PhotoPreset? = runCatching {
            val a = o.optJSONObject("adjust") ?: JSONObject()
            fun f(k: String) = a.optDouble(k, 0.0).toFloat().let { if (it.isNaN()) 0f else it }
            PhotoPreset(
                id = o.getLong("id"),
                name = o.optString("name").ifBlank { "Preset" },
                filter = PhotoFilter.of(o.optString("filter")),
                intensity = o.optDouble("intensity", 1.0).toFloat().let { if (it.isNaN()) 1f else it.coerceIn(0f, 1f) },
                adjust = Adjustments(f("brightness"), f("contrast"), f("saturation"), f("warmth"), f("tint"), f("highlights"), f("shadows"), f("vignette"), f("sharpen"), f("blur")),
                autoEnhance = o.optBoolean("auto", false),
            )
        }.getOrNull()
    }
}

sealed interface PresetSave {
    data class Saved(val preset: PhotoPreset) : PresetSave
    /** Already [PhotoPresetStore.MAX] presets: the UI asks which one to replace. */
    data object Full : PresetSave
}

/** Local store (SharedPreferences, one JSON array). Order = save order; newest last. */
class PhotoPresetStore(private val prefs: SharedPreferences, private val clock: () -> Long = { System.currentTimeMillis() }) {
    companion object {
        const val MAX = 10
        const val MAX_NAME = 24
        const val PREFS = "photo_presets"
        const val KEY = "my_presets_v1"

        fun open(ctx: Context) = PhotoPresetStore(ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

        fun encode(list: List<PhotoPreset>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()
        fun decode(s: String?): List<PhotoPreset> {
            if (s.isNullOrBlank()) return emptyList()
            val arr = runCatching { JSONArray(s) }.getOrNull() ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(PhotoPreset::fromJson) }.distinctBy { it.id }.take(MAX)
        }

        /** Trimmed, one line, at most [MAX_NAME] characters; blank → "Preset N" (first free number). */
        fun cleanName(raw: String, existing: List<PhotoPreset>): String {
            val n = raw.replace('\n', ' ').trim().take(MAX_NAME).trim()
            if (n.isNotEmpty()) return n
            val used = existing.map { it.name }.toSet()
            return (1..MAX + 1).map { "Preset $it" }.first { it !in used }
        }
    }

    fun all(): List<PhotoPreset> = decode(prefs.getString(KEY, null))
    private fun write(list: List<PhotoPreset>) { prefs.edit().putString(KEY, encode(list)).apply() }
    private fun newId(list: List<PhotoPreset>): Long { var id = clock(); while (list.any { it.id == id }) id++; return id }

    val isFull get() = all().size >= MAX

    /** Saves the current look; at [MAX] nothing is written and [PresetSave.Full] comes back. */
    fun save(name: String, st: PhotoEditState): PresetSave {
        val list = all()
        if (list.size >= MAX) return PresetSave.Full
        val p = PhotoPreset.from(newId(list), cleanName(name, list), st)
        write(list + p)
        return PresetSave.Saved(p)
    }

    /** Overwrites preset [oldId] (same place in the row) with the current look under [name]. Null if it is gone. */
    fun replace(oldId: Long, name: String, st: PhotoEditState): PhotoPreset? {
        val list = all()
        val i = list.indexOfFirst { it.id == oldId }
        if (i < 0) return null
        val p = PhotoPreset.from(newId(list), cleanName(name, list.filterIndexed { j, _ -> j != i }), st)
        write(list.toMutableList().also { it[i] = p })
        return p
    }

    fun rename(id: Long, name: String): Boolean {
        val list = all()
        if (list.none { it.id == id }) return false
        write(list.map { if (it.id == id) it.copy(name = cleanName(name, list.filter { o -> o.id != id })) else it })
        return true
    }

    fun delete(id: Long): Boolean {
        val list = all()
        if (list.none { it.id == id }) return false
        write(list.filterNot { it.id == id })
        return true
    }
}

private val PAccent = Color(0xFF8B7CFF)

/**
 * The "My presets" tab of the photo editor's Filters panel: "+ Save current" first, then the saved looks.
 * Tap = apply, long-press = rename / delete. Saving the 11th asks which one to replace.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MyPresetsRow(
    st: PhotoEditState,
    thumb: Bitmap?,
    store: PhotoPresetStore,
    onCommit: (PhotoEditState) -> Unit,
) {
    val img = remember(thumb) { thumb?.asImageBitmap() }
    var presets by remember { mutableStateOf(store.all()) }
    var saving by remember { mutableStateOf(false) }          // name dialog for a new preset
    var replacing by remember { mutableStateOf<String?>(null) } // name typed, list full → pick one to replace
    var menuFor by remember { mutableStateOf<PhotoPreset?>(null) }
    var renaming by remember { mutableStateOf<PhotoPreset?>(null) }
    val applied = presets.lastOrNull { it.applyTo(st) == st }

    Text(
        tr("My presets ${presets.size}/${PhotoPresetStore.MAX} · tap = apply, hold = rename / delete",
            "My presets ${presets.size}/${PhotoPresetStore.MAX} · tap = lagao, daba ke rakho = naam badlo / hatao",
            "मेरे प्रीसेट ${presets.size}/${PhotoPresetStore.MAX} · टैप = लगाएँ, दबाकर रखें = नाम बदलें / हटाएँ"),
        color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp,
    )
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("my_presets_row")) {
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(68.dp).testTag("preset_save").clickable { saving = true }) {
                Box(Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, PAccent, RoundedCornerShape(10.dp)).background(Color(0x332B2540)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Add, null, tint = PAccent)
                }
                Text(tr("Save current", "Save karo", "सेव करें"), color = PAccent, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        items(presets, key = { it.id }) { p ->
            val sel = applied?.id == p.id
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(68.dp).testTag("preset_${p.id}")
                .combinedClickable(onClick = { onCommit(p.applyTo(st)) }, onLongClick = { menuFor = p })) {
                Box(Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)).border(if (sel) 2.dp else 0.dp, if (sel) PAccent else Color.Transparent, RoundedCornerShape(10.dp)).background(Color.DarkGray)) {
                    if (img != null) Image(img, p.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                        colorFilter = ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(p.previewMatrix())))
                }
                Text(p.name, color = if (sel) PAccent else Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    if (saving) NameDialog(
        title = tr("Save as preset", "Preset save karo", "प्रीसेट सेव करें"),
        initial = "",
        onDismiss = { saving = false },
        onOk = { name ->
            saving = false
            when (store.save(name, st)) {
                is PresetSave.Saved -> presets = store.all()
                PresetSave.Full -> replacing = name
            }
        },
    )
    replacing?.let { name ->
        AlertDialog(
            onDismissRequest = { replacing = null },
            title = { Text(tr("10 presets saved", "10 presets bhar gaye", "10 प्रीसेट भर गए")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(tr("Pick one to replace with the current look:", "Kaunsa hata ke naya rakhein? Ek chuno:", "किसकी जगह नया रखें? एक चुनें:"), fontSize = 13.sp)
                    presets.forEach { p ->
                        TextButton(onClick = { store.replace(p.id, name, st); presets = store.all(); replacing = null }, modifier = Modifier.fillMaxWidth().testTag("replace_${p.id}")) {
                            Text(p.name, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { replacing = null }) { Text(tr("Cancel", "Cancel", "रद्द करें")) } },
        )
    }
    menuFor?.let { p ->
        AlertDialog(
            onDismissRequest = { menuFor = null },
            title = { Text(p.name) },
            text = { Text(tr("Rename or delete this preset?", "Is preset ka naam badlein ya hata dein?", "इस प्रीसेट का नाम बदलें या हटाएँ?")) },
            confirmButton = { TextButton(onClick = { renaming = p; menuFor = null }) { Text(tr("Rename", "Naam badlo", "नाम बदलें")) } },
            dismissButton = {
                TextButton(onClick = { store.delete(p.id); presets = store.all(); menuFor = null }) { Text(tr("Delete", "Hatao", "हटाएँ"), color = Color(0xFFFF6B6B)) }
            },
        )
    }
    renaming?.let { p ->
        NameDialog(tr("Rename preset", "Naam badlo", "नाम बदलें"), p.name, onDismiss = { renaming = null }) { name ->
            store.rename(p.id, name); presets = store.all(); renaming = null
        }
    }
}

@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(text, { text = it.replace("\n", "").take(PhotoPresetStore.MAX_NAME) }, singleLine = true,
                label = { Text(tr("Name", "Naam", "नाम")) }, modifier = Modifier.testTag("preset_name"))
        },
        confirmButton = { TextButton(onClick = { onOk(text) }, modifier = Modifier.testTag("preset_ok")) { Text(tr("Save", "Save", "सेव")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "Cancel", "रद्द करें")) } },
    )
}
