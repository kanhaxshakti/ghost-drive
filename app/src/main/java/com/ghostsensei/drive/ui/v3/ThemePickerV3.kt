package com.ghostsensei.drive.ui.v3

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostsensei.drive.data.ThemeEntry
import com.ghostsensei.drive.data.ThemeStore
import kotlinx.coroutines.launch

/** Strings: the app's 3-language helper, English when prefs aren't ready (tests, early start). */
internal fun tx(en: String, hing: String, hi: String = hing): String = runCatching { com.ghostsensei.drive.ai.tr(en, hing, hi) }.getOrDefault(en)

const val ORIGINAL_KEY = "original"

/** v2.9.15 (Kanha 2:41 AM): exactly three tabs. */
enum class PickerFilter { ALL, DOWNLOADED, FAVOURITES }

/** The online part of the theme list (state only; the screen owns the actions). */
data class StorePicker(
    val index: com.ghostsensei.drive.data.ThemeIndex?,
    val failed: String?,
    val installed: Set<String>,
    val applied: String?,
    val progress: Map<String, Float> = emptyMap(),
    val errors: Map<String, String> = emptyMap(),
    val onRetryIndex: () -> Unit = {},
    val favourites: Set<String> = emptySet(),
) {
    /** Pure (tested): which online themes the list shows for a filter. */
    fun visible(filter: PickerFilter): List<ThemeEntry> {
        val all = index?.themes.orEmpty()
        return when (filter) {
            PickerFilter.ALL -> all
            PickerFilter.DOWNLOADED -> all.filter { it.id in installed }
            PickerFilter.FAVOURITES -> all.filter { "store:" + it.id in favourites }
        }
    }
}

/** Card state words (pure; tested): Applied ✓ / Downloaded ✓ / ⬇ size. v2.9.16: no Premium state. */
object ThemeCardState {
    enum class S { APPLIED, DOWNLOADED, DOWNLOADING, NOT_DOWNLOADED, DEFAULT }
    fun of(applied: Boolean, installed: Boolean, downloading: Boolean): S = when {
        applied -> S.APPLIED; downloading -> S.DOWNLOADING; installed -> S.DOWNLOADED; else -> S.NOT_DOWNLOADED
    }
    fun label(s: S, bytes: Long = 0): String = when (s) {
        S.APPLIED -> tx("Applied ✓", "Laga hai ✓", "लगी है ✓")
        S.DOWNLOADED -> tx("Downloaded ✓", "Downloaded ✓", "डाउनलोड ✓")
        S.DOWNLOADING -> tx("Downloading…", "Download ho raha…", "डाउनलोड हो रहा…")
        S.NOT_DOWNLOADED -> "⬇ " + (if (bytes > 0) com.ghostsensei.drive.core.formatBytes(bytes) else tx("Download", "Download", "डाउनलोड"))
        S.DEFAULT -> tx("Default", "Default", "डिफ़ॉल्ट")
    }
}

/** Shared-element scopes for the grid → theme page move (absent in tests/previews = plain layout). */
@OptIn(ExperimentalSharedTransitionApi::class)
private class SharedScopes(val shared: SharedTransitionScope, val anim: AnimatedVisibilityScope)
private val LocalShared = compositionLocalOf<SharedScopes?> { null }
/** Test seam: Robolectric's software canvas can't draw the shared-element layer, screenshot tests switch it off. */
@Volatile var sharedThemeTransitions: Boolean = true

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Modifier.sharedPreview(key: String): Modifier {
    val s = LocalShared.current ?: return this
    return with(s.shared) { this@sharedPreview.sharedBounds(rememberSharedContentState("preview_$key"), s.anim, resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds) }
}

/** The default look as a theme value (for the Original card and its page). */
val ORIGINAL_THEME = ThemeV3(
    "original", "Original Ghost", ThemeFamily.GHOST_CLASSIC, true, 0xFF15131F, 0xFF0B0B10, 0xFF1C1A28, 0xFFA996FF, 0xFF7DB5FF,
    0xFFECECF4, Backdrop.NONE, CardStyle.SOFT, 16, TypeFace.SANS, MascotLook.CLASSIC, tagline = "The look you have today",
)

/** An online theme's colours as a theme value, so its page can show the real screens in its colours. */
fun storeAsTheme(e: ThemeEntry): ThemeV3 {
    val p = com.ghostsensei.drive.data.ThemeColorsUtil
    val bg = p.parseHex(e.background) ?: 0xFF101014
    return ThemeV3(
        "store-" + e.id, e.name, ThemeFamily.MINIMAL_LIGHT, e.dark, bg, bg, p.parseHex(e.surface) ?: 0xFF1C1C22,
        p.parseHex(e.primary) ?: 0xFF7C5CFF, p.parseHex(e.primary) ?: 0xFF7C5CFF, if (e.dark) 0xFFECECF4 else 0xFF17171F,
        Backdrop.NONE, CardStyle.SOFT, 16, TypeFace.SANS, MascotLook.CLASSIC,
    )
}

/**
 * Settings → Appearance → Themes. v2.9.15 (Kanha Nov 4, 2:36–2:41 AM, with the phone's own theme store as the model):
 *  - Tabs: All | Downloaded | Favourites. Downloaded = only what the user downloaded; Favourites = hearted.
 *  - Every theme: card "⬇ Download" → theme page (swipe through 5 real screens in that theme, tags,
 *    size, "You might also like") → sticky bar: ♥ + Download → progress → Lagao/Apply → Applied ✓.
 *  - "Effects" (Motion, Ghost buddy, 3D tilt) folded into one small card.
 *  - v2.9.16 (Kanha 4:12 AM: "sab premium ko hatao"): nothing is Premium any more — every theme, effect and font is free.
 * Grid cards are still pictures (smooth scroll); only the theme page's current screen animates.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun ThemePickerV3Screen(onBack: () -> Unit, onApplied: (String?) -> Unit = {}, registerDialogBack: (((() -> Unit)?) -> Unit) = {}) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext ?: ctx
    remember(ctx) { ThemeV3Prefs.load(app); Tilt3D.load(app); ThemeLibrary.load(app); 0 }
    val current by ThemeV3Prefs.themeId.collectAsState()
    val motion by ThemeV3Prefs.motion.collectAsState()
    val buddy by ThemeV3Prefs.buddy.collectAsState()
    val tilt by Tilt3D.enabled.collectAsState()
    var family by rememberSaveable { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf(PickerFilter.ALL.name) }
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val storeApplied by com.ghostsensei.drive.Graph.prefs.storeTheme.collectAsState()
    val storeInstalled by ThemeStore.installed.collectAsState()
    val builtinInstalled by ThemeLibrary.installed.collectAsState()
    val favs by ThemeLibrary.favourites.collectAsState()
    var index by remember { mutableStateOf<com.ghostsensei.drive.data.ThemeIndex?>(null) }
    var indexFailed by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val progress = remember { mutableStateMapOf<String, Float>() }
    val errors = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(reload) {
        indexFailed = null
        ThemeStore.loadInstalled(ctx)
        runCatching { ThemeStore.fetchIndex() }.onSuccess { index = it }.onFailure { indexFailed = ThemeStore.errorText(it) }
    }
    fun pickV3(id: String?) {
        ThemeV3Prefs.setTheme(ctx, id)
        // an online theme would fight with the built-in one → only one theme is ever on
        runCatching { com.ghostsensei.drive.Graph.prefs.setStoreTheme(null) }
        onApplied(id)
    }
    fun applyStore(id: String) {
        ThemeV3Prefs.setTheme(ctx, null)
        com.ghostsensei.drive.Graph.prefs.setStoreTheme(id)
        onApplied(null)
    }
    fun download(key: String) {
        if (progress.containsKey(key)) return
        errors.remove(key); progress[key] = 0f
        scope.launch {
            runCatching {
                if (key.startsWith("v3:")) ThemeLibrary.install(app, key.removePrefix("v3:")) { p -> scope.launch { if (progress.containsKey(key)) progress[key] = p } }
                else {
                    val e = index?.themes?.firstOrNull { "store:" + it.id == key } ?: error("gone")
                    ThemeStore.download(ctx, e) { p -> scope.launch { if (progress.containsKey(key)) progress[key] = p } }
                }
            }.onFailure { errors[key] = ThemeStore.errorText(it) }
            progress.remove(key)
        }
    }
    fun delete(key: String) {
        when {
            key.startsWith("v3:") -> ThemeLibrary.remove(app, key.removePrefix("v3:"))
            key.startsWith("store:") -> { val id = key.removePrefix("store:"); if (storeApplied == id) com.ghostsensei.drive.Graph.prefs.setStoreTheme(null); ThemeStore.remove(ctx, id) }
        }
    }
    val store = StorePicker(
        index = index, failed = indexFailed, installed = storeInstalled.map { it.id }.toSet(), applied = storeApplied,
        progress = progress.filterKeys { it.startsWith("store:") }.mapKeys { it.key.removePrefix("store:") },
        errors = errors.filterKeys { it.startsWith("store:") }.mapKeys { it.key.removePrefix("store:") },
        onRetryIndex = { reload++ }, favourites = favs,
    )
    fun goBack() { if (detail != null) detail = null else onBack() }
    androidx.compose.runtime.DisposableEffect(detail) {
        registerDialogBack { goBack() }
        onDispose { registerDialogBack(null) }
    }
    BackHandler { goBack() }
    val still = remember { mutableFloatStateOf(STILL_T) }
    SharedTransitionLayout {
        AnimatedContent(
            targetState = detail,
            transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(200)) },
            label = "themes",
        ) { d ->
            CompositionLocalProvider(LocalShared provides (if (sharedThemeTransitions) SharedScopes(this@SharedTransitionLayout, this@AnimatedContent) else null)) {
                if (d == null) {
                    ThemePickerContent(
                        current = current, ui = UiModeV3.CLASSIC, motion = motion, buddy = buddy,
                        family = family?.let { f -> ThemeFamily.entries.firstOrNull { it.name == f } }, clock = still,
                        onBack = onBack, onFamily = { family = it?.name },
                        onPick = { id -> detail = if (id == null) ORIGINAL_KEY else "v3:$id" },
                        onUi = {}, onMotion = { ThemeV3Prefs.setMotion(ctx, it) }, onBuddy = { ThemeV3Prefs.setBuddy(ctx, it) },
                        filter = PickerFilter.valueOf(filter), onFilter = { filter = it.name },
                        store = store, onOpenStore = { detail = "store:$it" },
                        builtinInstalled = builtinInstalled, favourites = favs, tilt = tilt,
                        onTilt = { Tilt3D.setEnabled(ctx, it) }, progress = progress, gridState = gridState,
                        onFonts = { detail = "fonts" },
                    )
                } else if (d == "fonts") {
                    FontPickerScreen(onBack = { detail = null })
                } else {
                    ThemeDetailScreen(
                        key = d, currentV3 = current, store = store, builtinInstalled = builtinInstalled, favourites = favs,
                        motion = motion,
                        progress = progress[d], error = errors[d],
                        onBack = { detail = null }, onOpen = { detail = it },
                        onDownload = { download(d) },
                        onApply = { if (d.startsWith("store:")) applyStore(d.removePrefix("store:")) else pickV3(if (d == ORIGINAL_KEY) null else d.removePrefix("v3:")) },
                        onDelete = { delete(d) },
                        onFavourite = { ThemeLibrary.toggleFavourite(app, d) },
                    )
                }
            }
        }
    }
}

/** The grid (also used by screenshot tests with fixed values). */
@Composable
fun ThemePickerContent(
    current: String?, ui: UiModeV3, motion: MotionV3, buddy: Boolean, family: ThemeFamily?, clock: State<Float>,
    onBack: () -> Unit, onFamily: (ThemeFamily?) -> Unit, onPick: (String?) -> Unit,
    onUi: (UiModeV3) -> Unit, onMotion: (MotionV3) -> Unit, onBuddy: (Boolean) -> Unit,
    filter: PickerFilter = PickerFilter.ALL, onFilter: (PickerFilter) -> Unit = {},
    store: StorePicker? = null, onOpenStore: (String) -> Unit = {},
    builtinInstalled: Set<String> = emptySet(), favourites: Set<String> = emptySet(),
    tilt: Boolean = true, onTilt: (Boolean) -> Unit = {}, progress: Map<String, Float> = emptyMap(),
    gridState: LazyGridState? = null, onFonts: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val list = remember(family) { ThemeCatalogV3.of(family) }
    val storeOn = store?.applied
    val storeOrder = remember(store?.index) { store?.index?.themes.orEmpty().map { it.id } }
    val storeById = remember(store?.index) { store?.index?.themes.orEmpty().associateBy { it.id } }
    val downloaded = remember(builtinInstalled, store?.installed, storeOrder) { ThemeLibrary.downloadedKeys(builtinInstalled, store?.installed.orEmpty(), storeOrder) }
    val favKeys = remember(favourites, storeOrder) { ThemeLibrary.favouriteKeys(favourites, storeOrder) }
    val allCount = ThemeCatalogV3.ALL.size + 1 + storeOrder.size
    val appliedKey = when { storeOn != null -> "store:$storeOn"; current != null -> "v3:$current"; else -> ORIGINAL_KEY }
    var effectsOpen by rememberSaveable { mutableStateOf(false) }
    val gs = gridState ?: rememberLazyGridState()
    BackdropGate.Scrolling(gs)

    @Composable
    fun Card(key: String) {
        when {
            key == ORIGINAL_KEY -> GridCard(key, ORIGINAL_THEME.name, tx("The look you have today", "Jo abhi hai wahi look"),
                if (appliedKey == ORIGINAL_KEY) ThemeCardState.S.APPLIED else ThemeCardState.S.DEFAULT, key in favourites, "theme_card_original",
                { onPick(null) }) { m -> MiniThemeScene(ORIGINAL_THEME, clock, m) }
            key.startsWith("v3:") -> {
                val t = ThemeCatalogV3.get(key.removePrefix("v3:")) ?: return
                val st = ThemeCardState.of(appliedKey == key, t.id in builtinInstalled || appliedKey == key, progress.containsKey(key))
                GridCard(key, t.name, t.tagline, st, key in favourites, "theme_card_" + t.id, { onPick(t.id) }) { m -> MiniThemeScene(t, clock, m) }
            }
            else -> {
                val e = storeById[key.removePrefix("store:")] ?: return
                val st = ThemeCardState.of(appliedKey == key, e.id in store?.installed.orEmpty(), progress.containsKey(key))
                GridCard(key, e.name, e.category.replaceFirstChar { it.uppercase() }, st, key in favourites, "store_card_" + e.id, { onOpenStore(e.id) }, bytes = e.bytes) { m ->
                    ThemeThumbs.Remote(e.preview, m, maxPx = 360)
                }
            }
        }
    }

    CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides cs.onBackground) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2), state = gs,
        modifier = Modifier.fillMaxSize().background(cs.background).statusBarsPadding().testTag("theme_picker_v3"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "head", contentType = "head") {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tx("Back", "Wapas")) }
                Column(Modifier.weight(1f)) {
                    Text(tx("Themes", "Themes", "थीम"), style = MaterialTheme.typography.headlineSmall)
                    Text(tx("Tap a theme: see it, Download, then Apply", "Theme pe tap karo: dekho, Download, phir Lagao", "थीम पर टैप करें: देखें, डाउनलोड, फिर लगाएँ"),
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }, key = "filter", contentType = "chips") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = filter == PickerFilter.ALL, onClick = { onFilter(PickerFilter.ALL) }, label = { Text(tx("All", "Sab", "सभी") + " ($allCount)", maxLines = 1) }, modifier = Modifier.height(40.dp).testTag("filter_all"))
                FilterChip(selected = filter == PickerFilter.DOWNLOADED, onClick = { onFilter(PickerFilter.DOWNLOADED) }, label = { Text(tx("Downloaded", "Downloaded", "डाउनलोड") + " (${downloaded.size})", maxLines = 1) }, modifier = Modifier.height(40.dp).testTag("filter_downloaded"))
                FilterChip(selected = filter == PickerFilter.FAVOURITES, onClick = { onFilter(PickerFilter.FAVOURITES) }, label = { Text("♥ " + tx("Favourites", "Favourite", "पसंदीदा") + " (${favKeys.size})", maxLines = 1) }, modifier = Modifier.height(40.dp).testTag("filter_favourites"))
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }, key = "effects", contentType = "effects") {
            EffectsCard(effectsOpen, { effectsOpen = !effectsOpen }, motion, buddy, tilt, onMotion, onBuddy, onTilt)
        }
        item(span = { GridItemSpan(maxLineSpan) }, key = "fonts", contentType = "fonts") {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(cs.surfaceVariant.copy(alpha = 0.55f)).clickable(onClick = onFonts)
                .padding(horizontal = 14.dp, vertical = 10.dp).testTag("fonts_card"), verticalAlignment = Alignment.CenterVertically) {
                Text("Aa", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 12.dp))
                Column(Modifier.weight(1f)) {
                    Text(tx("Fonts", "Fonts", "फ़ॉन्ट"), style = MaterialTheme.typography.titleSmall)
                    Text(tx("Change the app font · Hindi + English", "App ka font badlo · Hindi + English", "ऐप का फ़ॉन्ट बदलें · हिंदी + अंग्रेज़ी"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                Text("›", style = MaterialTheme.typography.titleLarge)
            }
        }
        when (filter) {
            PickerFilter.ALL -> {
                item(span = { GridItemSpan(maxLineSpan) }, key = "families", contentType = "chips") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                        item { FilterChip(selected = family == null, onClick = { onFamily(null) }, label = { Text(tx("All", "Sab")) }, modifier = Modifier.height(40.dp)) }
                        items(ThemeFamily.entries.toList()) { f ->
                            FilterChip(selected = family == f, onClick = { onFamily(f) }, label = { Text(tx(f.title, f.hing)) }, modifier = Modifier.height(40.dp))
                        }
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }, key = "builtin_label", contentType = "label") {
                    SectionLabel(tx("Ghost themes (${list.size + if (family == null) 1 else 0})", "Ghost themes (${list.size + if (family == null) 1 else 0})", "घोस्ट थीम (${list.size + if (family == null) 1 else 0})"))
                }
                if (family == null) item(key = ORIGINAL_KEY, contentType = "card") { Card(ORIGINAL_KEY) }
                items(list, key = { "v3:" + it.id }, contentType = { "card" }) { t -> Card("v3:" + t.id) }
                if (store != null && family == null) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "store_label", contentType = "label") {
                        Column {
                            SectionLabel(tx("Online themes", "Online themes", "ऑनलाइन थीम") + (store.index?.let { " (${it.themes.size})" } ?: ""))
                            when {
                                store.index == null && store.failed != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(store.failed, style = MaterialTheme.typography.bodySmall, color = cs.error, modifier = Modifier.weight(1f))
                                    TextButton(onClick = store.onRetryIndex) { Text(tx("Retry", "Dobara", "फिर से")) }
                                }
                                store.index == null -> Text(tx("Loading…", "Load ho raha…", "लोड हो रहा…"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                    items(storeOrder, key = { "store:$it" }, contentType = { "card" }) { id -> Card("store:$id") }
                }
            }
            PickerFilter.DOWNLOADED, PickerFilter.FAVOURITES -> {
                val keys = if (filter == PickerFilter.DOWNLOADED) downloaded else favKeys
                if (keys.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "empty", contentType = "empty") {
                    Column(Modifier.fillMaxWidth().padding(top = 40.dp).testTag("themes_empty"), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(84.dp).drawBehind {
                            drawGhost(Offset(size.width / 2, size.height / 2), size.height * 0.8f, STILL_T, Color(0xFFF4F1FF), Color(0xFF1B1530), Color(0xFFA996FF), MascotLook.SLEEPY)
                        })
                        Text(
                            if (filter == PickerFilter.DOWNLOADED) tx("No theme downloaded yet", "Abhi koi theme download nahi ki", "अभी कोई थीम डाउनलोड नहीं की")
                            else tx("No favourites yet", "Abhi koi favourite nahi", "अभी कोई पसंदीदा नहीं"),
                            style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 10.dp),
                        )
                        Text(
                            if (filter == PickerFilter.DOWNLOADED) tx("Open a theme in All and tap Download.", "All mein theme kholo aur Download dabao.", "All में थीम खोलें और डाउनलोड दबाएँ।")
                            else tx("Tap ♥ on a theme page to keep it here.", "Theme page pe ♥ dabao, yahan aa jayegi.", "थीम पेज पर ♥ दबाएँ।"),
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "list_label", contentType = "label") {
                        SectionLabel((if (filter == PickerFilter.DOWNLOADED) tx("Downloaded", "Downloaded", "डाउनलोड") else tx("Favourites", "Favourite", "पसंदीदा")) + " (${keys.size})")
                    }
                    items(keys, key = { it }, contentType = { "card" }) { k -> Card(k) }
                }
            }
        }
    }
    }
}

@Composable
private fun SectionLabel(s: String) {
    Text(s.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, letterSpacing = 1.2.sp,
        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
}

/** "Effects": Motion · Ghost buddy · 3D tilt, folded so the grid stays clean. v2.9.16: free for everyone, nothing locked. */
@Composable
private fun EffectsCard(
    open: Boolean, onToggle: () -> Unit, motion: MotionV3, buddy: Boolean, tilt: Boolean,
    onMotion: (MotionV3) -> Unit, onBuddy: (Boolean) -> Unit, onTilt: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(cs.surfaceVariant.copy(alpha = 0.55f)).testTag("effects_card")) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("✨ " + tx("Effects", "Effects", "इफ़ेक्ट"), style = MaterialTheme.typography.titleSmall)
                Text(tx("Motion, Ghost buddy, 3D tilt", "Motion, Ghost buddy, 3D tilt", "मोशन, घोस्ट बडी, 3D झुकाव"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null)
        }
        if (open) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp)) {
            // Same global controller as Appearance > Animation. No independent background setting.
            com.ghostsensei.drive.ui.settings.AnimationGroup()
            EffectRow(tx("Ghost buddy", "Ghost buddy (chhota bhoot)"), tx("The little animated ghost on screen", "Screen pe chhota animated ghost"), buddy, "buddy_switch") { onBuddy(it) }
            EffectRow(tx("3D tilt", "3D tilt (phone hilao)", "3D झुकाव"), tx("3D themes move gently when you tilt the phone", "Phone tilt karo, 3D theme halka sa ghoomega", "फ़ोन झुकाएँ, 3D थीम हल्का घूमेगी"), tilt, "tilt_switch") { onTilt(it) }
            Text(tx("Animation is shared with Appearance > Animation. System Remove animations is always respected.", "Animation Appearance > Animation se shared hai. System Remove animations hamesha maana jayega."),
                style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun EffectRow(title: String, sub: String, on: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onChange(!on) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        Switch(checked = on, onCheckedChange = onChange, modifier = Modifier.testTag(tag))
    }
}

/** One card in the grid: a STILL picture of the theme (its own layer: smooth scroll), badges, name, state. */
@Composable
private fun GridCard(
    key: String, title: String, subtitle: String, state: ThemeCardState.S, favourite: Boolean, tag: String,
    onClick: () -> Unit, bytes: Long = 0, preview: @Composable (Modifier) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val applied = state == ThemeCardState.S.APPLIED
    Column(Modifier.clickable(onClick = onClick).testTag(tag)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.72f).sharedPreview(key)
                .graphicsLayer()
                .clip(RoundedCornerShape(20.dp))
                .border(if (applied) 3.dp else 1.dp, if (applied) cs.primary else cs.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(20.dp)),
        ) {
            preview(Modifier.fillMaxSize())
            if (favourite) Icon(Icons.Filled.Favorite, null, tint = Color(0xFFFF5C8A),
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(26.dp).clip(CircleShape).background(Color(0x99000000)).padding(5.dp))
            StateChip(state, bytes, Modifier.align(Alignment.BottomCenter))
        }
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun StateChip(s: ThemeCardState.S, bytes: Long, modifier: Modifier) {
    val bg = when (s) { ThemeCardState.S.APPLIED -> MaterialTheme.colorScheme.primary; else -> Color(0xCC000000) }
    val fg = when (s) { ThemeCardState.S.APPLIED -> MaterialTheme.colorScheme.onPrimary; else -> Color.White }
    Text(ThemeCardState.label(s, bytes), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1,
        modifier = modifier.padding(8.dp).clip(RoundedCornerShape(10.dp)).background(bg).padding(horizontal = 8.dp, vertical = 3.dp))
}

/** The five screens a theme page shows, each drawn in that theme. */
enum class PreviewPage { PICTURE, HOME, FOLDER, PLAYER, SETTINGS, CHAT }

/** Pure (tested): the theme page's carousel — online themes lead with the site's own picture. */
fun previewPages(isStore: Boolean): List<PreviewPage> =
    if (isStore) listOf(PreviewPage.PICTURE, PreviewPage.HOME, PreviewPage.FOLDER, PreviewPage.PLAYER, PreviewPage.SETTINGS)
    else listOf(PreviewPage.HOME, PreviewPage.FOLDER, PreviewPage.PLAYER, PreviewPage.SETTINGS, PreviewPage.CHAT)

/**
 * Tap on a theme: its page (like a phone theme store). Swipe through 5 real screens in the theme (peeking edges, snap,
 * dots; only the screen in front animates), Free, size, about, tags, "You might also like",
 * and a sticky bar: ♥ + Download → progress → Lagao/Apply → Applied ✓.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun ThemeDetailScreen(
    key: String, currentV3: String?, store: StorePicker, builtinInstalled: Set<String>, favourites: Set<String>,
    motion: MotionV3, progress: Float?, error: String?,
    onBack: () -> Unit, onOpen: (String) -> Unit, onDownload: () -> Unit, onApply: () -> Unit, onDelete: () -> Unit,
    onFavourite: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val v3 = if (key.startsWith("v3:")) ThemeCatalogV3.get(key.removePrefix("v3:")) else null
    val entry = if (key.startsWith("store:")) store.index?.themes?.firstOrNull { it.id == key.removePrefix("store:") } else null
    val isOriginal = key == ORIGINAL_KEY
    val theme: ThemeV3 = v3 ?: entry?.let { storeAsTheme(it) } ?: ORIGINAL_THEME
    val title = v3?.name ?: entry?.name ?: tx("Original Ghost", "Original Ghost")
    val applied = when {
        entry != null -> store.applied == entry.id
        isOriginal -> currentV3 == null && store.applied == null
        else -> currentV3 == v3?.id && store.applied == null
    }
    val installed = when {
        entry != null -> entry.id in store.installed
        isOriginal -> true
        else -> v3?.id in builtinInstalled || currentV3 == v3?.id
    }
    val btn = ThemeButton.of(installed, progress != null, applied)
    val size = when {
        entry != null -> entry.bytes
        else -> 0L
    }
    val pages = remember(key) { previewPages(entry != null) }
    val pager = rememberPagerState(pageCount = { pages.size })
    val listState = rememberLazyListState()
    val scrolling by remember { derivedStateOf { pager.isScrollInProgress || listState.isScrollInProgress } }
    val clock = rememberThemeClock(motion != MotionV3.OFF && !scrolling, 24)
    val still = remember { mutableFloatStateOf(STILL_T) }
    Box(Modifier.fillMaxSize().background(cs.background).testTag("theme_detail")) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 110.dp)) {
            item(key = "top") {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tx("Back", "Wapas", "वापस")) }
                    Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (installed && !isOriginal && !applied) IconButton(onClick = onDelete, modifier = Modifier.testTag("delete_btn")) {
                        Icon(Icons.Filled.Delete, tx("Delete", "Delete karo", "हटाएँ"))
                    }
                }
            }
            item(key = "carousel") {
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val pageW = (maxWidth * 0.62f).coerceAtMost(260.dp)
                    val side = (maxWidth - pageW) / 2
                    HorizontalPager(
                        state = pager,
                        pageSize = androidx.compose.foundation.pager.PageSize.Fixed(pageW),
                        contentPadding = PaddingValues(horizontal = side),
                        pageSpacing = 14.dp,
                        beyondViewportPageCount = 1,
                        modifier = Modifier.fillMaxWidth().testTag("theme_carousel"),
                    ) { page ->
                        val front = page == pager.currentPage
                        val off = ((pager.currentPage - page) + pager.currentPageOffsetFraction)
                        val k = (1f - kotlin.math.abs(off).coerceIn(0f, 1f) * 0.08f)
                        Box(
                            Modifier.width(pageW).aspectRatio(0.5f)
                                .then(if (page == 0) Modifier.sharedPreview(key) else Modifier)
                                .graphicsLayer { scaleX = k; scaleY = k; alpha = 0.6f + 0.4f * k }
                                .clip(RoundedCornerShape(24.dp))
                                .border(1.dp, cs.outlineVariant, RoundedCornerShape(24.dp)),
                        ) {
                            MiniScreen(theme, pages[page], if (front) clock else still, entry?.let { it.preview_large.ifBlank { it.preview } }, Modifier.fillMaxSize())
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.Center) {
                    pages.indices.forEach { i ->
                        val on = pager.currentPage == i
                        val w by animateFloatAsState(if (on) 18f else 7f, tween(220), label = "dot")
                        Box(Modifier.padding(horizontal = 3.dp).height(7.dp).width(w.dp).clip(CircleShape).background(if (on) cs.primary else cs.outlineVariant))
                    }
                }
            }
            item(key = "price") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tx("Free", "Free", "फ़्री"), style = MaterialTheme.typography.titleMedium,
                        color = cs.primary, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("price_line"))
                    Spacer(Modifier.weight(1f))
                    if (size > 0) Text(com.ghostsensei.drive.core.formatBytes(size), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                }
            }
            item(key = "about") {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    val about = when {
                        isOriginal -> tx("The original Ghost Drive look. Always on your phone.", "Ghost Drive ka original look. Hamesha phone mein.", "घोस्ट ड्राइव का असली लुक।")
                        v3 != null -> v3.tagline.ifBlank { v3.family.title } + " · " + tx("${v3.family.title} family", "${v3.family.hing} family")
                        else -> tx("An online theme from the Ghost Drive site.", "Ghost Drive site ki online theme.", "Ghost Drive साइट की ऑनलाइन थीम।")
                    }
                    Text(about, style = MaterialTheme.typography.bodyMedium)
                    if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, color = cs.error, modifier = Modifier.padding(top = 4.dp))
                }
            }
            item(key = "tags") {
                val tags = v3?.let { ThemeLibrary.tags(it) } ?: entry?.let { ThemeLibrary.tags(it) } ?: listOf("Dark", "Ghost")
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tags.forEach { t ->
                        Text(t, style = MaterialTheme.typography.labelMedium, modifier = Modifier.clip(RoundedCornerShape(50)).background(cs.surfaceVariant).padding(horizontal = 12.dp, vertical = 6.dp))
                    }
                }
            }
            val similar = v3?.let { ThemeLibrary.similar(it) } ?: ThemeCatalogV3.ALL.filter { it.isAnimated }.take(6)
            item(key = "like_label") {
                Text(tx("You might also like", "Ye bhi pasand aayengi", "ये भी पसंद आएँगी"), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp))
            }
            items(similar.chunked(2), key = { row -> "like_" + row.joinToString { it.id } }) { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { t ->
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable { onOpen("v3:" + t.id) }.testTag("like_" + t.id)) {
                            Box(Modifier.fillMaxWidth().aspectRatio(0.72f).graphicsLayer().clip(RoundedCornerShape(18.dp)).border(1.dp, cs.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(18.dp))) {
                                MiniThemeScene(t, still, Modifier.fillMaxSize())
                            }
                            Text(t.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        // sticky bottom bar
        Surface(color = cs.surface, tonalElevation = 6.dp, shadowElevation = 8.dp, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            Row(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                val fav = key in favourites
                IconButton(onClick = onFavourite, modifier = Modifier.size(52.dp).testTag("fav_btn")) {
                    Icon(if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, tx("Favourite", "Favourite", "पसंदीदा"), tint = if (fav) Color(0xFFFF5C8A) else cs.onSurface)
                }
                Spacer(Modifier.width(8.dp))
                val btnMod = Modifier.weight(1f).height(52.dp)
                when (btn) {
                    ThemeButton.S.APPLIED -> Button(onClick = {}, enabled = false, modifier = btnMod.testTag("applied_btn")) { Text(ThemeButton.label(btn)) }
                    ThemeButton.S.APPLY -> Button(onClick = onApply, modifier = btnMod.testTag("apply_btn")) { Text(ThemeButton.label(btn), fontWeight = FontWeight.Bold) }
                    ThemeButton.S.DOWNLOAD -> Button(onClick = onDownload, modifier = btnMod.testTag("download_btn")) { Text("⬇ " + ThemeButton.label(btn, bytes = size), fontWeight = FontWeight.Bold) }
                    ThemeButton.S.DOWNLOADING -> Box(btnMod.clip(RoundedCornerShape(26.dp)).background(cs.surfaceVariant).testTag("downloading_btn"), contentAlignment = Alignment.Center) {
                        val p by animateFloatAsState(progress ?: 0f, tween(200), label = "dl")
                        Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(p.coerceIn(0.02f, 1f)).background(cs.primary.copy(alpha = 0.55f)))
                        Text(ThemeButton.label(btn, progress ?: 0f), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** One screen of the app, drawn in [theme] (its colours, shapes, type, card style, animated scene and Ghost). */
@Composable
fun MiniScreen(theme: ThemeV3, page: PreviewPage, clock: State<Float>, picture: String?, modifier: Modifier = Modifier) {
    if (page == PreviewPage.HOME) { MiniThemeScene(theme, clock, modifier); return }
    if (page == PreviewPage.PICTURE) {
        if (picture.isNullOrBlank()) MiniThemeScene(theme, clock, modifier) else ThemeThumbs.Remote(picture, modifier, maxPx = 720)
        return
    }
    val scheme = remember(theme.id) { ThemeV3Engine.scheme(theme, true) }
    val shapes = remember(theme.id) { ThemeV3Engine.shapes(theme) }
    val type = remember(theme.id) { ThemeV3Engine.typography(theme) }
    val body = mascotBody(theme); val ink = mascotInk(theme)
    val small = MaterialTheme.typography.bodySmall.copy(fontSize = 9.sp)
    MaterialTheme(colorScheme = scheme, shapes = shapes, typography = type) {
        Box(modifier.drawBehind {
            val t = clock.value
            if (page == PreviewPage.PLAYER) drawRect(Color(0xFF050507)) else drawBackdrop(theme, t, 0.6f)
            if (page == PreviewPage.CHAT && theme.mascot != MascotLook.NONE) {
                val u = size.width / 160f
                drawGhost(Offset(size.width * 0.5f, size.height * 0.16f), 26f * u, t, body, ink, Color(theme.primary), theme.mascot, seed = 4)
            }
        }) {
            when (page) {
                PreviewPage.FOLDER -> Column(Modifier.fillMaxSize().padding(10.dp)) {
                    Text("‹  Folder_A", style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.sp), color = scheme.onBackground, maxLines = 1)
                    Spacer(Modifier.height(8.dp))
                    val names = listOf("Video_01.mp4" to "VID", "Photo_02.jpg" to "IMG", "Notes.pdf" to "PDF", "Song_03.mp3" to "MP3", "Video_04.mp4" to "VID", "Trip.zip" to "ZIP")
                    names.forEachIndexed { i, (n, k) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).height(30.dp).themeCard(theme, MaterialTheme.shapes.small, scheme.surface).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(20.dp).clip(MaterialTheme.shapes.extraSmall).background(if (i % 2 == 0) scheme.primary else scheme.secondary), contentAlignment = Alignment.Center) {
                                Text(k, fontSize = 6.sp, color = if (i % 2 == 0) scheme.onPrimary else scheme.onSecondary, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.width(6.dp))
                            Column(Modifier.weight(1f)) {
                                Text(n, style = small, color = scheme.onSurface, maxLines = 1)
                                Text("${(i + 2) * 37} MB", style = small.copy(fontSize = 7.sp), color = scheme.onSurfaceVariant, maxLines = 1)
                            }
                        }
                    }
                }
                PreviewPage.PLAYER -> Column(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).background(Brush.linearGradient(listOf(Color(0xFF1D3B53), Color(0xFF6A4C93), Color(theme.primary).copy(alpha = 0.6f)))), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0x66000000)), contentAlignment = Alignment.Center) { Text("▶", color = Color.White, fontSize = 13.sp) }
                    }
                    Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(0.38f).background(scheme.primary))
                    }
                    Text("Ghost Player", style = MaterialTheme.typography.titleSmall.copy(fontSize = 11.sp), color = Color.White, modifier = Modifier.padding(horizontal = 8.dp))
                    Text("1.5x · HD Boost · PiP", style = small, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(horizontal = 8.dp))
                    Spacer(Modifier.height(8.dp))
                    repeat(3) { i ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp).height(26.dp).themeCard(theme, MaterialTheme.shapes.small, scheme.surface).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(30.dp).height(16.dp).clip(MaterialTheme.shapes.extraSmall).background(scheme.primary.copy(alpha = 0.6f)))
                            Spacer(Modifier.width(6.dp))
                            Text("Video_0${i + 2}.mp4", style = small, color = scheme.onSurface, maxLines = 1)
                        }
                    }
                }
                PreviewPage.SETTINGS -> Column(Modifier.fillMaxSize().padding(10.dp)) {
                    Text("Settings", style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp), color = scheme.onBackground)
                    Spacer(Modifier.height(8.dp))
                    listOf("Themes" to true, "Player" to false, "Ghost AI" to true, "Language" to false, "Privacy" to true).forEach { (n, on) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).height(28.dp).themeCard(theme, MaterialTheme.shapes.small, scheme.surface).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(scheme.primary))
                            Spacer(Modifier.width(6.dp))
                            Text(n, style = small, color = scheme.onSurface, modifier = Modifier.weight(1f), maxLines = 1)
                            Box(Modifier.width(20.dp).height(11.dp).clip(CircleShape).background(if (on) scheme.primary else scheme.onSurface.copy(alpha = 0.25f)))
                        }
                    }
                }
                PreviewPage.CHAT -> Column(Modifier.fillMaxSize().padding(10.dp)) {
                    Spacer(Modifier.height(56.dp))
                    Text("Ghost AI", style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.sp), color = scheme.onBackground, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Spacer(Modifier.height(8.dp))
                    Text(tx("Create a Movies folder", "Movies folder banao", "\u092e\u0942\u0935\u0940\u091c\u093c \u092b\u093c\u094b\u0932\u094d\u0921\u0930 \u092c\u0928\u093e\u0913"), style = small, color = scheme.onPrimary, modifier = Modifier.align(Alignment.End).clip(RoundedCornerShape(10.dp)).background(scheme.primary).padding(horizontal = 8.dp, vertical = 5.dp))
                    Spacer(Modifier.height(6.dp))
                    Text(tx("Done ✓ Movies folder is ready.", "Ho gaya ✓ Movies folder ready.", "\u0939\u094b \u0917\u092f\u093e ✓ \u092e\u0942\u0935\u0940\u091c\u093c \u092b\u093c\u094b\u0932\u094d\u0921\u0930 \u0924\u0948\u092f\u093e\u0930 \u0939\u0948\u0964"), style = small, color = scheme.onSurface, modifier = Modifier.themeCard(theme, RoundedCornerShape(10.dp), scheme.surface).padding(horizontal = 8.dp, vertical = 5.dp))
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(12.dp)).background(scheme.onBackground.copy(alpha = 0.10f)))
                }
                else -> Unit
            }
        }
    }
}

/** v2.9.13: preview pictures from the theme site, decoded OFF the main thread at the size shown, kept in a small memory cache. */
object ThemeThumbs {
    private val mem = object : android.util.LruCache<String, android.graphics.Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap) = value.byteCount
    }

    /** Pure (tested): the power-of-two step that brings [w]x[h] down to about [maxPx] on its longer side. */
    fun sampleSize(w: Int, h: Int, maxPx: Int): Int {
        var s = 1
        while (maxOf(w, h) / (s * 2) >= maxPx) s *= 2
        return s
    }

    fun decode(b: ByteArray, maxPx: Int): android.graphics.Bitmap? {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, o)
        if (o.outWidth <= 0) return null
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sampleSize(o.outWidth, o.outHeight, maxPx); inPreferredConfig = android.graphics.Bitmap.Config.RGB_565 }
        return android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, opts)
    }

    @Composable
    fun Remote(path: String, modifier: Modifier, maxPx: Int) {
        val key = "$path@$maxPx"
        var bmp by remember(key) { mutableStateOf(mem.get(key)) }
        var failed by remember(key) { mutableStateOf(false) }
        LaunchedEffect(key) {
            if (bmp == null && path.isNotBlank()) {
                val b = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { decode(com.ghostsensei.drive.data.ThemeStore.fetchBytes(path, 600_000), maxPx) }.getOrNull()
                }
                if (b != null) { mem.put(key, b); bmp = b } else failed = true
            }
        }
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            val b = bmp
            if (b != null) androidx.compose.foundation.Image(remember(b) { b.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            else if (failed) Text("⚠", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
    }
}

/** The mini app drawn inside a preview card, using the theme's own colours, shapes, type and card style. */
@Composable
fun MiniThemeScene(theme: ThemeV3, clock: State<Float>, modifier: Modifier = Modifier, contentScale: Float = 1f) {
    val scheme = remember(theme.id) { ThemeV3Engine.scheme(theme, true) }
    val shapes = remember(theme.id) { ThemeV3Engine.shapes(theme) }
    val type = remember(theme.id) { ThemeV3Engine.typography(theme) }
    val body = mascotBody(theme); val ink = mascotInk(theme)
    MaterialTheme(colorScheme = scheme, shapes = shapes, typography = type) {
        Box(modifier.drawBehind {
            val t = clock.value
            drawBackdrop(theme, t, 0.75f)
            if (theme.mascot != MascotLook.NONE) {
                val u = size.width / 160f
                drawGhost(Offset(size.width * 0.2f, size.height * 0.84f), 30f * u, t, body, ink, Color(theme.primary), theme.mascot, seed = 2)
            }
        }) {
            Column(Modifier.fillMaxSize().padding(10.dp)) {
                Text("Ghost Drive", style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp), color = scheme.onBackground, maxLines = 1)
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(20.dp).clip(RoundedCornerShape(10.dp)).background(scheme.onBackground.copy(alpha = 0.10f)))
                Spacer(Modifier.height(8.dp))
                repeat(3) { i ->
                    Row(
                        Modifier.fillMaxWidth().height(26.dp).themeCard(theme, MaterialTheme.shapes.small, scheme.surface).padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(14.dp).clip(MaterialTheme.shapes.extraSmall).background(if (i == 1) scheme.secondary else scheme.primary))
                        Spacer(Modifier.width(6.dp))
                        Column {
                            Box(Modifier.width((54 - i * 8).dp).height(4.dp).clip(CircleShape).background(scheme.onSurface.copy(alpha = 0.7f)))
                            Spacer(Modifier.height(3.dp))
                            Box(Modifier.width(30.dp).height(3.dp).clip(CircleShape).background(scheme.onSurface.copy(alpha = 0.35f)))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(10.dp).size(28.dp).clip(MaterialTheme.shapes.medium).background(scheme.primary), contentAlignment = Alignment.Center) {
                Text("+", color = scheme.onPrimary, fontWeight = FontWeight.Bold)
            }
        }
    }
}
