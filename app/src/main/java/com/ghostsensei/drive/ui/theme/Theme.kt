package com.ghostsensei.drive.ui.theme

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.asImageBitmap
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.data.ThemeMode
import java.util.Locale

val GhostViolet = Color(0xFF7C5CFF)

/** Ghost Drive's premium palette (v2.3): deep charcoal, violet → electric-blue accent, gold for stars. */
object Brand {
    val Violet = Color(0xFF7C5CFF)
    val VioletDeep = Color(0xFF5B3DF5)
    val Electric = Color(0xFF2F8CFF)
    val Cyan = Color(0xFF3FD0FF)
    val Gold = Color(0xFFFFC857)
    val GoldDeep = Color(0xFFE0A526)
    val Ink = Color(0xFF0B0C10)
    val Charcoal = Color(0xFF14151B)
    val Graphite = Color(0xFF1C1E26)
    val Slate = Color(0xFF262935)

    /** v2.9.53 (Shakti, Nov 20 20:26, approved 20:28): when the user picks their own accent, GhostTheme
     *  puts its gradient here and every control that uses [accent]/[accentHorizontal] follows it. */
    val accentOverride = androidx.compose.runtime.mutableStateOf<Brush?>(null)

    /** Main accent gradient (FAB, active tab, seekbar, buttons). */
    val accent: Brush get() = accentOverride.value ?: Brush.linearGradient(listOf(Violet, Electric))
    val accentHorizontal: Brush get() = accentOverride.value ?: Brush.horizontalGradient(listOf(Violet, Electric))
    /** Very soft glow for the top of screens. */
    fun topGlow(dark: Boolean): Brush = Brush.verticalGradient(
        if (dark) listOf(Violet.copy(alpha = 0.22f), Electric.copy(alpha = 0.06f), Color.Transparent)
        else listOf(Violet.copy(alpha = 0.12f), Electric.copy(alpha = 0.04f), Color.Transparent)
    )
}

private val Light = lightColorScheme(
    primary = Color(0xFF5B3DF5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6E0FF),
    onPrimaryContainer = Color(0xFF1C0A6B),
    secondary = Color(0xFF1F6FE0),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE8FF),
    onSecondaryContainer = Color(0xFF06204A),
    tertiary = Color(0xFFB27A00),
    tertiaryContainer = Color(0xFFFFE7B3),
    onTertiaryContainer = Color(0xFF3A2600),
    background = Color(0xFFF6F6FB),
    onBackground = Color(0xFF15161C),
    surface = Color(0xFFF6F6FB),
    onSurface = Color(0xFF15161C),
    surfaceVariant = Color(0xFFE6E6F0),
    onSurfaceVariant = Color(0xFF5A5B6A),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF0F0F7),
    surfaceContainer = Color(0xFFEAEAF3),
    surfaceContainerHigh = Color(0xFFE3E3EE),
    surfaceContainerHighest = Color(0xFFDCDCE8),
    outline = Color(0xFF8A8B9C),
    outlineVariant = Color(0xFFD3D3E0),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFA996FF),
    onPrimary = Color(0xFF1C0A6B),
    primaryContainer = Color(0xFF3A2A9E),
    onPrimaryContainer = Color(0xFFE6E0FF),
    secondary = Color(0xFF7DB5FF),
    onSecondary = Color(0xFF06204A),
    secondaryContainer = Color(0xFF1B3260),
    onSecondaryContainer = Color(0xFFDCE8FF),
    tertiary = Brand.Gold,
    onTertiary = Color(0xFF3A2600),
    tertiaryContainer = Color(0xFF4A3608),
    onTertiaryContainer = Color(0xFFFFE7B3),
    background = Brand.Ink,
    onBackground = Color(0xFFECECF4),
    surface = Brand.Ink,
    onSurface = Color(0xFFECECF4),
    surfaceVariant = Brand.Slate,
    onSurfaceVariant = Color(0xFFA9AABA),
    surfaceContainerLowest = Color(0xFF07080B),
    surfaceContainerLow = Color(0xFF111218),
    surfaceContainer = Brand.Charcoal,
    surfaceContainerHigh = Brand.Graphite,
    surfaceContainerHighest = Brand.Slate,
    outline = Color(0xFF6E7082),
    outlineVariant = Color(0xFF2E3140),
)

private val GhostShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

private fun scaledShapes(k: Float): Shapes {
    val s = k.coerceIn(0.5f, 2f)
    return Shapes(
        extraSmall = RoundedCornerShape((8 * s).dp), small = RoundedCornerShape((12 * s).dp), medium = RoundedCornerShape((16 * s).dp),
        large = RoundedCornerShape((24 * s).dp), extraLarge = RoundedCornerShape((32 * s).dp),
    )
}

private fun boostedType(t: androidx.compose.material3.Typography, boost: Int): androidx.compose.material3.Typography {
    fun b(st: androidx.compose.ui.text.TextStyle): androidx.compose.ui.text.TextStyle {
        val w = (st.fontWeight?.weight ?: 400) + boost.coerceIn(0, 300)
        return st.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(w.coerceIn(100, 900)))
    }
    return t.copy(
        displayLarge = b(t.displayLarge), displayMedium = b(t.displayMedium), displaySmall = b(t.displaySmall),
        headlineLarge = b(t.headlineLarge), headlineMedium = b(t.headlineMedium), headlineSmall = b(t.headlineSmall),
        titleLarge = b(t.titleLarge), titleMedium = b(t.titleMedium), titleSmall = b(t.titleSmall),
        labelLarge = b(t.labelLarge),
    )
}

@Composable
fun GhostTheme(mode: ThemeMode, animatedBackdrop: Boolean = true, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.AMOLED -> true
    }
    // v2.9.15: the screens keep their state (open page, scroll) when a theme is applied: switching between the
    // animated-theme host and the plain host moves the same content instead of rebuilding it.
    val latestContent = androidx.compose.runtime.rememberUpdatedState(content)
    val rootContent = remember { androidx.compose.runtime.movableContentOf { latestContent.value() } }
    val baseCtx = LocalContext.current
    val baseCfg = LocalConfiguration.current
    val uiLocale by Graph.prefs.uiLocale.collectAsState()
    val accentIdx by Graph.prefs.accent.collectAsState()
    val customAccent by Graph.prefs.customAccent.collectAsState()
    val storeThemeId by Graph.prefs.storeTheme.collectAsState()
    val storeTheme = remember(storeThemeId) { runCatching { com.ghostsensei.drive.data.ThemeStore.get(baseCtx, storeThemeId) }.getOrNull() }
    val bgImageState = androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, storeTheme?.id) {
        value = null
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        storeTheme?.let { t -> com.ghostsensei.drive.data.ThemeStore.imageFile(baseCtx, t) }?.let { f ->
            // v2.9.13 lag fix: decode at about screen size (RGB_565), not the full picture
            runCatching {
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(f.absolutePath, o)
                val opts = android.graphics.BitmapFactory.Options().apply {
                    inSampleSize = com.ghostsensei.drive.ui.v3.ThemeThumbs.sampleSize(o.outWidth, o.outHeight, 1440)
                    inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
                }
                android.graphics.BitmapFactory.decodeFile(f.absolutePath, opts)?.asImageBitmap()
            }.getOrNull()
        }
        }
    }
    val bgImage = bgImageState.value
    val fontSize by Graph.prefs.fontSize.collectAsState()
    // Themes v3 (2.9.10): animated themes + Premium UI mode. A v3 theme, when chosen, wins over the store theme.
    remember(baseCtx) { com.ghostsensei.drive.ui.v3.ThemeV3Prefs.load(baseCtx.applicationContext ?: baseCtx); 0 }
    val v3Id by com.ghostsensei.drive.ui.v3.ThemeV3Prefs.themeId.collectAsState()
    val uiModeV3 by com.ghostsensei.drive.ui.v3.ThemeV3Prefs.uiMode.collectAsState()
    val v3 = remember(v3Id) { com.ghostsensei.drive.ui.v3.ThemeCatalogV3.get(v3Id) }
    // v2.9.9: premium packs (Ghost Prime) — icon set + shape/type tokens, loaded once per applied theme
    remember(storeTheme?.id) { com.ghostsensei.drive.data.IconPack.load(baseCtx, storeTheme); 0 }
    val tokens = com.ghostsensei.drive.data.IconPack.tokens

    // v2.2.1 crash fix: the localized context must still WRAP the activity. A bare createConfigurationContext()
    // hides the activity from Compose, so rememberLauncherForActivityResult / BackHandler could not find their
    // owner and the Drive screen crashed the app on launch for every logged-in user.
    val (localizedCtx, localizedCfg) = remember(baseCtx, baseCfg, uiLocale) {
        val locale = Locale.forLanguageTag(uiLocale.tag)
        Locale.setDefault(locale)
        val cfg = Configuration(baseCfg).apply { setLocale(locale) }
        val res = baseCtx.createConfigurationContext(cfg).resources
        val wrapped: Context = object : ContextWrapper(baseCtx) {
            override fun getResources(): Resources = res
        }
        wrapped to cfg
    }
    val registryOwner = LocalActivityResultRegistryOwner.current
    val backOwner = LocalOnBackPressedDispatcherOwner.current

    // Brand colours always (no Material-You wallpaper colours), so the premium look is the same on every phone.
    // v2.7: AMOLED pure black + the user's accent colour (Settings → Appearance).
    val scheme0 = if (v3 != null) remember(v3.id) { com.ghostsensei.drive.ui.v3.ThemeV3Engine.scheme(v3, backdropBehind = false)   /* 2.9.10 integration: opaque by default so full-screen overlays/dialogs never look see-through; the root Surface in MainActivity is the see-through one */ }
        else ThemeColors.scheme(dark, mode == ThemeMode.AMOLED, accentIdx, customAccent, storeTheme, bgImage != null)
    // v2.9.53 (Shakti, Nov 20 20:26, approved 20:28): "theme laga ho tab bhi buttons, tabs, FAB aur storage
    // bar par tera selected accent chale, aur theme ka background/design waisa hi rahe". The user's own accent
    // takes over the control colours + the control gradient on top of ANY theme (default / store / v3);
    // backgrounds, surfaces and the theme design stay untouched.
    val userAccentArgb = ThemeColors.userAccentArgb(accentIdx, customAccent)
    val effectiveDark = v3?.dark ?: storeTheme?.dark ?: dark
    val themedScheme = if (userAccentArgb != null) ThemeColors.withUserAccent(scheme0, effectiveDark, userAccentArgb) else scheme0
    val scheme = ThemeColors.readableScheme(clearLightSelection(themedScheme, effectiveDark))
    val accentBrush = remember(userAccentArgb, v3?.id, storeTheme?.id, scheme.primary, scheme.secondary) {
        userAccentArgb?.let { ThemeColors.userAccentBrush(it) }
            ?: if (v3 != null || storeTheme != null) Brush.linearGradient(listOf(scheme.primary,scheme.secondary)) else null
    }
    androidx.compose.runtime.SideEffect { Brand.accentOverride.value = accentBrush }
    val baseDensity = androidx.compose.ui.platform.LocalDensity.current
    val density = remember(baseDensity, fontSize) {
        androidx.compose.ui.unit.Density(baseDensity.density, baseDensity.fontScale * fontSize.scale)
    }

    val extra = buildList {
        if (registryOwner != null) add(LocalActivityResultRegistryOwner provides registryOwner)
        if (backOwner != null) add(LocalOnBackPressedDispatcherOwner provides backOwner)
    }
    CompositionLocalProvider(
        LocalContext provides localizedCtx,
        LocalConfiguration provides localizedCfg,
        androidx.compose.ui.platform.LocalDensity provides density,
        *extra.toTypedArray(),
    ) {
        val shapes = if (v3 != null) remember(v3.id) { com.ghostsensei.drive.ui.v3.ThemeV3Engine.shapes(v3) }
            else remember(tokens.cornerScale) { if (tokens.cornerScale == 1f) GhostShapes else scaledShapes(tokens.cornerScale) }
        val baseType = MaterialTheme.typography
        val type0 = if (v3 != null) remember(v3.id) { com.ghostsensei.drive.ui.v3.ThemeV3Engine.typography(v3, baseType) }
            else remember(tokens.weightBoost) { if (tokens.weightBoost == 0) baseType else boostedType(baseType, tokens.weightBoost) }
        // v2.9.15: the font the user picked (Themes → Fonts) is used for every text in the app
        remember(baseCtx) { runCatching { com.ghostsensei.drive.data.AppFonts.load(baseCtx.applicationContext ?: baseCtx) }; 0 }
        val appFont by com.ghostsensei.drive.data.AppFonts.family.collectAsState()
        val type = remember(type0, appFont) { appFont?.let { com.ghostsensei.drive.data.AppFonts.withFamily(type0, it) } ?: type0 }
        MaterialTheme(colorScheme = scheme, shapes = shapes, typography = type) {
            // v3: the animated layer (backdrop + Ghost buddy) behind every screen; pauses off-screen / under viewers
            if (v3 != null) com.ghostsensei.drive.ui.v3.ThemeV3Host(v3, uiModeV3, enabled = animatedBackdrop) { rootContent() }
            else CompositionLocalProvider(com.ghostsensei.drive.ui.v3.LocalUiModeV3 provides uiModeV3) {
            // v2.9.8 theme store: the theme's picture behind every screen (screens' background is see-through then)
            if (bgImage != null) androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                androidx.compose.foundation.Image(bgImage, null, androidx.compose.ui.Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                rootContent()
            } else rootContent()
            }
        }
    }
}

/** v2.7 colour schemes: Light / Dark / AMOLED black, each tinted with the chosen accent (0 = Ghost violet). */
object ThemeColors {
    fun mix(a: Color, b: Color, t: Float): Color = Color(
        red = a.red + (b.red - a.red) * t, green = a.green + (b.green - a.green) * t,
        blue = a.blue + (b.blue - a.blue) * t, alpha = 1f,
    )

    fun scheme(
        dark0: Boolean, amoled: Boolean, accentIdx: Int,
        customAccent: Long? = null, store: com.ghostsensei.drive.data.StoreTheme? = null, hasImage: Boolean = false,
    ): androidx.compose.material3.ColorScheme {
        val dark = store?.dark ?: dark0
        var s = if (dark) Dark else Light
        val idx = accentIdx.coerceIn(0, com.ghostsensei.drive.data.Accents.ARGB.size - 1)
        // v2.9.8: a downloaded theme's primary, else the custom hex accent, else the preset
        val accentArgb: Long? = store?.let { com.ghostsensei.drive.data.ThemeColorsUtil.parseHex(it.primary) }
            ?: customAccent ?: if (idx != 0) com.ghostsensei.drive.data.Accents.ARGB[idx] else null
        if (accentArgb != null) {
            val a = Color(accentArgb)
            s = if (dark) s.copy(
                primary = mix(a, Color.White, 0.30f),
                onPrimary = Color(0xFF101014),
                primaryContainer = mix(a, Color.Black, 0.55f),
                onPrimaryContainer = mix(a, Color.White, 0.80f),
            ) else s.copy(
                primary = mix(a, Color.Black, 0.12f),
                onPrimary = Color.White,
                primaryContainer = mix(a, Color.White, 0.80f),
                onPrimaryContainer = mix(a, Color.Black, 0.65f),
            )
        }
        if (store != null) {
            fun c(h: String, fb: Color) = com.ghostsensei.drive.data.ThemeColorsUtil.parseHex(h)?.let { Color(it) } ?: fb
            val bg = c(store.background, s.background)
            val sf = c(store.surface, s.surface)
            val onBg = c(store.onBackground, s.onBackground)
            val onSf = c(store.onSurface, s.onSurface)
            val toward = if (dark) Color.White else Color.Black
            s = s.copy(
                secondary = c(store.secondary, s.secondary),
                background = if (hasImage) bg.copy(alpha = 0.72f) else bg,
                onBackground = onBg,
                surface = sf, onSurface = onSf, onSurfaceVariant = mix(onSf, sf, 0.30f),
                surfaceVariant = mix(sf, toward, 0.06f),
                surfaceContainerLowest = mix(sf, bg, 0.5f), surfaceContainerLow = sf,
                surfaceContainer = mix(sf, toward, 0.04f), surfaceContainerHigh = mix(sf, toward, 0.08f),
                surfaceContainerHighest = mix(sf, toward, 0.12f),
            )
            return s
        }
        if (dark && amoled) s = s.copy(
            background = Color.Black, surface = Color.Black,
            surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF070708),
            surfaceContainer = Color(0xFF0C0C0F), surfaceContainerHigh = Color(0xFF141418),
            surfaceContainerHighest = Color(0xFF1C1C22), surfaceVariant = Color(0xFF16161B),
        )
        return s
    }

    /**
     * v2.9.53 (Shakti, Nov 20 20:26, approved 20:28): the user's OWN accent wins the CONTROL slots
     * (primary/secondary/tertiary families) on top of ANY scheme - default, store or v3 theme.
     * Backgrounds, surfaces and the theme's design stay exactly as the theme made them.
     */
    fun withUserAccent(s: androidx.compose.material3.ColorScheme, dark: Boolean, accentArgb: Long): androidx.compose.material3.ColorScheme {
        val a = Color(accentArgb)
        return if (dark) s.copy(
            primary = mix(a, Color.White, 0.30f), onPrimary = Color(0xFF101014),
            primaryContainer = mix(a, Color.Black, 0.55f), onPrimaryContainer = mix(a, Color.White, 0.80f),
            secondary = mix(a, Color.White, 0.45f), onSecondary = Color(0xFF101014),
            secondaryContainer = mix(a, Color.Black, 0.65f), onSecondaryContainer = mix(a, Color.White, 0.85f),
            tertiary = mix(a, Color.White, 0.60f), onTertiary = Color(0xFF101014),
            tertiaryContainer = mix(a, Color.Black, 0.75f), onTertiaryContainer = mix(a, Color.White, 0.88f),
        ) else s.copy(
            primary = mix(a, Color.Black, 0.12f), onPrimary = Color.White,
            primaryContainer = mix(a, Color.White, 0.80f), onPrimaryContainer = mix(a, Color.Black, 0.65f),
            secondary = mix(a, Color.Black, 0.30f), onSecondary = Color.White,
            secondaryContainer = mix(a, Color.White, 0.70f), onSecondaryContainer = mix(a, Color.Black, 0.55f),
            tertiary = mix(a, Color.Black, 0.45f), onTertiary = Color.White,
            tertiaryContainer = mix(a, Color.White, 0.55f), onTertiaryContainer = mix(a, Color.Black, 0.45f),
        )
    }

    fun contrast(fg: Color, bg: Color): Float {
        val a=fg.luminance(); val b=bg.luminance()
        return (maxOf(a,b)+0.05f)/(minOf(a,b)+0.05f)
    }
    /** Preserve every surface and accent. Repair only unreadable foreground pairings from older packs. */
    fun readableScheme(s: androidx.compose.material3.ColorScheme): androidx.compose.material3.ColorScheme {
        fun text(fg:Color,bg:Color):Color = if(contrast(fg,bg)>=4.5f) fg
            else if(contrast(Color.Black,bg)>contrast(Color.White,bg)) Color.Black else Color.White
        return s.copy(onPrimary=text(s.onPrimary,s.primary),onSecondary=text(s.onSecondary,s.secondary),
            onTertiary=text(s.onTertiary,s.tertiary),onPrimaryContainer=text(s.onPrimaryContainer,s.primaryContainer),
            onSecondaryContainer=text(s.onSecondaryContainer,s.secondaryContainer),onTertiaryContainer=text(s.onTertiaryContainer,s.tertiaryContainer),
            onBackground=text(s.onBackground,s.background),onSurface=text(s.onSurface,s.surface),
            onSurfaceVariant=text(s.onSurfaceVariant,s.surfaceVariant))
    }

    /** v2.9.53: the user's own accent (a custom hex, or a preset other than the Ghost default 0), else null. */
    fun userAccentArgb(accentIdx: Int, customAccent: Long?): Long? =
        customAccent ?: accentIdx.takeIf { it != 0 }
            ?.let { com.ghostsensei.drive.data.Accents.ARGB.getOrNull(it.coerceIn(0, com.ghostsensei.drive.data.Accents.ARGB.size - 1)) }

    /** v2.9.53: the control gradient for a user accent: a gentle light -> deep sweep of THEIR colour. */
    fun userAccentBrush(accentArgb: Long): Brush {
        val a = Color(accentArgb)
        return Brush.linearGradient(listOf(mix(a, Color.White, 0.25f), mix(a, Color.Black, 0.15f)))
    }
}


/**
 * v2.9.13: the one root surface every main screen sits on (MainActivity + screenshot tests use the same code).
 * Kanha (Nov 4, 1:35 AM): file names were near-black on Synth Sunset. Cause: the root Surface had a see-through colour,
 * Material could not match it to a scheme slot, so its content colour fell back to the default BLACK. Now the content
 * colour is always the theme's onBackground, and with a v3 theme the scene stays visible behind (light veil only).
 */
@Composable
fun AppRootSurface(content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val v3 = com.ghostsensei.drive.ui.v3.LocalThemeV3.current
    val veil = if (v3 != null) cs.background.copy(alpha = com.ghostsensei.drive.ui.v3.ThemeV3Engine.veilAlpha(v3)) else cs.background
    androidx.compose.material3.Surface(androidx.compose.ui.Modifier.fillMaxSize(), color = veil, contentColor = cs.onBackground) { content() }
}
