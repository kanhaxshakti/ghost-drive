package com.ghostsensei.drive.ui.v3

/**
 * Themes v3 (Kanha, 3 Nov 2026: "sirf colour idhar-udhar nahi — animated, innovative, ek premium simple UI bhi").
 *
 * A theme is no longer just colours: palette + type + shape + card style + an animated background ("backdrop",
 * drawn with Compose Canvas, no pictures) + an optional animated Ghost buddy. Everything is code, so the whole
 * set adds only a few hundred KB of dex and nothing is downloaded.
 */
enum class ThemeFamily(val title: String, val hing: String) {
    GHOST_CLASSIC("Ghost Classic", "Ghost Classic"),
    GHOST_PRIME("Ghost Prime", "Ghost Prime"),
    NEON("Neon", "Neon"),
    ANIME_INK("Anime Ink", "Anime Ink"),
    RETRO_PIXEL("Retro Pixel", "Retro Pixel"),
    NATURE("Nature", "Prakriti"),
    SPACE("Space", "Space"),
    MINIMAL_LIGHT("Minimal Light", "Minimal Light"),
    AMOLED("AMOLED", "AMOLED"),
    FESTIVAL("Festival India", "Tyohaar"),
    THREE_D("3D", "3D"),
}

/** The moving layer behind every screen. */
enum class Backdrop {
    NONE, AURORA, STARS, GHOSTS, RAIN, WAVES, NEON_GRID, FIREFLIES, PETALS, SNOW, BUBBLES, PIXEL_SKY, INK,
    DIYA, FIREWORKS, HOLI, RANGOLI, MESH, DOTS, CONSTELLATION, LAVA, SCANLINES, LEAVES, PLANETS, KITES,
    // 3D family (Scenes3D.kt): real perspective scenes
    SOLAR, BEACH, NIGHT_SKY, GALAXY, GLOBE, TUNNEL, PEAKS, RELIEF,
}

/** How cards / sheets are drawn — the "layout accent" that makes families look different, not just recoloured. */
enum class CardStyle { SOFT, OUTLINE, GLOW, PIXEL, INK, FLAT }

enum class TypeFace { SANS, SERIF, MONO, CONDENSED }

/** The Ghost buddy's outfit (original character, drawn in code). */
enum class MascotLook { NONE, CLASSIC, NEON, PIXEL, INK, ASTRO, LEAF, FESTIVE, CROWN, SCARF, SHADES, HEADPHONES, SLEEPY, GLASSES_3D, SUNHAT }

data class ThemeV3(
    val id: String,
    val name: String,
    val family: ThemeFamily,
    val dark: Boolean,
    /** Background gradient top → bottom. */
    val bg: Long,
    val bg2: Long,
    val surface: Long,
    val primary: Long,
    val secondary: Long,
    val onBg: Long,
    val backdrop: Backdrop,
    val card: CardStyle = CardStyle.SOFT,
    /** Base corner radius in dp (medium shapes); small/large derive from it. */
    val corner: Int = 16,
    val face: TypeFace = TypeFace.SANS,
    val mascot: MascotLook = MascotLook.CLASSIC,
    /** 0 = automatic (white on dark, ink on light). */
    val mascotTint: Long = 0,
    val tagline: String = "",
    val premium: Boolean = false,
    /** Extra colours some backdrops use (Holi, fireworks…). Empty = derived from primary/secondary. */
    val extra: List<Long> = emptyList(),
) {
    val isAnimated: Boolean get() = backdrop != Backdrop.NONE
}
