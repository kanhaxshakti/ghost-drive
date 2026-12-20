package com.ghostsensei.drive.ui.v3

import com.ghostsensei.drive.ui.v3.Backdrop as B
import com.ghostsensei.drive.ui.v3.CardStyle as C
import com.ghostsensei.drive.ui.v3.MascotLook as M
import com.ghostsensei.drive.ui.v3.ThemeFamily as F
import com.ghostsensei.drive.ui.v3.TypeFace as T

/** The v3 set: 58 themes in 11 families (50 + the 3D family). Ids are stable (saved in prefs + used by the site catalog). */
object ThemeCatalogV3 {
    private fun d(
        id: String, name: String, f: F, bg: Long, bg2: Long, surface: Long, primary: Long, secondary: Long,
        backdrop: B, card: C = C.SOFT, corner: Int = 16, face: T = T.SANS, mascot: M = M.CLASSIC,
        tagline: String = "", tint: Long = 0, premium: Boolean = false, extra: List<Long> = emptyList(), onBg: Long = 0xFFECECF4,
    ) = ThemeV3(id, name, f, true, bg, bg2, surface, primary, secondary, onBg, backdrop, card, corner, face, mascot, tint, tagline, premium, extra)

    private fun l(
        id: String, name: String, f: F, bg: Long, bg2: Long, surface: Long, primary: Long, secondary: Long,
        backdrop: B, card: C = C.SOFT, corner: Int = 16, face: T = T.SANS, mascot: M = M.CLASSIC,
        tagline: String = "", tint: Long = 0, premium: Boolean = false, extra: List<Long> = emptyList(), onBg: Long = 0xFF17171F,
    ) = ThemeV3(id, name, f, false, bg, bg2, surface, primary, secondary, onBg, backdrop, card, corner, face, mascot, tint, tagline, premium, extra)

    val ALL: List<ThemeV3> = listOf(
        // Studio collection: quiet typography/structure rather than extra glow or particle layers.
        l("studio-paper", "Studio Paper", F.MINIMAL_LIGHT, 0xFFF4F0E7, 0xFFF4F0E7, 0xFFFFFCF6, 0xFF254D4D, 0xFF8E593E,
            B.NONE, C.INK, 6, T.SERIF, M.NONE, "Editorial paper · crisp asymmetric cards", onBg=0xFF242A27),
        d("studio-relief", "Studio Relief", F.THREE_D, 0xFF101C25, 0xFF1C303A, 0xFF20333E, 0xFFAFE4DA, 0xFFD4B997,
            B.RELIEF, C.SOFT, 14, T.SANS, M.NONE, "Sculpted panels · soft matte depth", onBg=0xFFECF4F2),
        // ── Ghost Classic: the brand, now alive
        d("ghost-violet", "Ghost Violet", F.GHOST_CLASSIC, 0xFF0E0B1F, 0xFF1B1240, 0xFF1A1630, 0xFFA996FF, 0xFF7DB5FF, B.GHOSTS, C.SOFT, 18,
            tagline = "Little ghosts float up behind your files"),
        d("ghost-midnight", "Midnight Haunt", F.GHOST_CLASSIC, 0xFF070A16, 0xFF111A33, 0xFF141B2E, 0xFF8FB4FF, 0xFFB79CFF, B.STARS, C.SOFT, 18,
            mascot = M.SLEEPY, tagline = "A sleepy ghost under a twinkling sky"),
        d("ghost-mist", "Haunted Mist", F.GHOST_CLASSIC, 0xFF101318, 0xFF1D2430, 0xFF1A2029, 0xFF9FE3D0, 0xFF8AA4FF, B.MESH, C.SOFT, 20,
            tagline = "Slow drifting fog, soft and calm"),
        l("ghost-candy", "Candy Ghost", F.GHOST_CLASSIC, 0xFFFFF4FA, 0xFFEDE6FF, 0xFFFFFFFF, 0xFFE0559A, 0xFF7C5CFF, B.BUBBLES, C.SOFT, 24,
            mascot = M.CLASSIC, tint = 0xFFFFFFFF, tagline = "Pastel bubbles, extra round corners"),
        d("ghost-lantern", "Ghost Lantern", F.GHOST_CLASSIC, 0xFF140E08, 0xFF24170C, 0xFF221A12, 0xFFFFB55C, 0xFFFF8A65, B.FIREFLIES, C.SOFT, 16,
            tagline = "Warm lantern lights wander around"),

        // ── Ghost Prime: premium, gold + glass-free depth
        d("prime-onyx", "Prime Onyx", F.GHOST_PRIME, 0xFF060608, 0xFF121018, 0xFF141319, 0xFFE8C877, 0xFFB79CFF, B.AURORA, C.GLOW, 22,
            mascot = M.CROWN, premium = true, tagline = "Black + gold with a slow aurora"),
        d("prime-gold", "Prime Gold Dust", F.GHOST_PRIME, 0xFF0F0B05, 0xFF1E160A, 0xFF1D170E, 0xFFF2D28B, 0xFFFFE9B8, B.CONSTELLATION, C.GLOW, 22,
            mascot = M.CROWN, premium = true, tagline = "Gold dust that links into stars"),
        l("prime-pearl", "Prime Pearl", F.GHOST_PRIME, 0xFFFAF8F3, 0xFFEDE9F7, 0xFFFFFFFF, 0xFF6B4EE6, 0xFFC9A24A, B.MESH, C.FLAT, 24,
            mascot = M.CROWN, premium = true, tint = 0xFFFFFFFF, tagline = "Pearl white, soft lilac light"),
        d("prime-sapphire", "Prime Sapphire", F.GHOST_PRIME, 0xFF040B1A, 0xFF0A1B3A, 0xFF0F1A30, 0xFF7FB2FF, 0xFFE8C877, B.WAVES, C.GLOW, 22,
            mascot = M.CROWN, premium = true, tagline = "Deep blue waves, gold edge"),
        d("prime-royal", "Prime Royal", F.GHOST_PRIME, 0xFF12061C, 0xFF240B33, 0xFF1F1029, 0xFFD9A6FF, 0xFFF2D28B, B.LAVA, C.GLOW, 22,
            mascot = M.CROWN, premium = true, tagline = "Royal purple, glowing slow blobs"),

        // ── Neon: cut corners, glow edges, wide titles
        d("neon-synth", "Synth Sunset", F.NEON, 0xFF0B0518, 0xFF2A0B3D, 0xFF170A26, 0xFFFF4FD8, 0xFF3DF5FF, B.NEON_GRID, C.GLOW, 10, T.CONDENSED,
            M.SHADES, "Retro sun + endless neon grid"),
        d("neon-rain", "Neon Rain", F.NEON, 0xFF05070F, 0xFF0D1426, 0xFF0E1322, 0xFF3DF5FF, 0xFFFF4FD8, B.RAIN, C.OUTLINE, 8, T.CONDENSED,
            M.NEON, "City rain in cyan and pink"),
        d("neon-arcade", "Arcade Night", F.NEON, 0xFF07040F, 0xFF130A24, 0xFF120C1E, 0xFFFFE14F, 0xFFFF4F7B, B.SCANLINES, C.GLOW, 6, T.MONO,
            M.NEON, "CRT scanlines + pixel ghosts marching"),
        d("neon-lime", "Lime Circuit", F.NEON, 0xFF050A06, 0xFF0B1A0E, 0xFF0D160F, 0xFFB6FF3D, 0xFF3DFFB0, B.CONSTELLATION, C.OUTLINE, 6, T.CONDENSED,
            M.NEON, "Circuit nodes that connect as they move"),
        d("neon-pulse", "Magenta Pulse", F.NEON, 0xFF0D0310, 0xFF22072A, 0xFF1A0820, 0xFFFF3DAE, 0xFF8C5CFF, B.LAVA, C.GLOW, 10, T.CONDENSED,
            M.HEADPHONES, "Neon blobs that pulse like music"),

        // ── Anime Ink: paper, brush strokes, serif titles, ink-outlined cards
        l("ink-sakura", "Sakura Ink", F.ANIME_INK, 0xFFFFF7F5, 0xFFFBE9EC, 0xFFFFFFFF, 0xFFD94C6A, 0xFF2B2B33, B.PETALS, C.INK, 14, T.SERIF,
            M.INK, "Petals fall on washi paper", tint = 0xFFFFFFFF),
        l("ink-sumi", "Sumi Brush", F.ANIME_INK, 0xFFF6F2EA, 0xFFEDE6D8, 0xFFFFFDF8, 0xFF1F1F24, 0xFFC0392B, B.INK, C.INK, 12, T.SERIF,
            M.INK, "Ink washes + a brush circle that draws itself", tint = 0xFFFFFFFF),
        d("ink-moon", "Moonlit Ink", F.ANIME_INK, 0xFF0D0F14, 0xFF1A1D26, 0xFF171A22, 0xFFF1E6C8, 0xFFE06B6B, B.INK, C.INK, 12, T.SERIF,
            M.INK, "Night ink sky with a big moon"),
        l("ink-manga", "Manga Panel", F.ANIME_INK, 0xFFFFFFFF, 0xFFF2F2F2, 0xFFFFFFFF, 0xFF111111, 0xFFFF3B30, B.DOTS, C.OUTLINE, 4, T.CONDENSED,
            M.INK, "Halftone dots + bold panel borders", tint = 0xFFFFFFFF),
        d("ink-koi", "Koi Pond", F.ANIME_INK, 0xFF06141A, 0xFF0B2630, 0xFF0E2129, 0xFFFF8A4C, 0xFFF4EBDD, B.WAVES, C.INK, 14, T.SERIF,
            M.INK, "Ink ripples on a dark pond"),

        // ── Retro Pixel: square corners, mono type, pixel-bordered cards
        l("pixel-sky", "8-bit Sky", F.RETRO_PIXEL, 0xFF8FD3FF, 0xFFD8F1FF, 0xFFFFFFFF, 0xFF2D5BFF, 0xFFFF7A2D, B.PIXEL_SKY, C.PIXEL, 2, T.MONO,
            M.PIXEL, "Blocky clouds drift across", tint = 0xFFFFFFFF),
        d("pixel-pocket", "Pocket Green", F.RETRO_PIXEL, 0xFF0F380F, 0xFF306230, 0xFF234D23, 0xFF9BBC0F, 0xFF8BAC0F, B.SCANLINES, C.PIXEL, 2, T.MONO,
            M.PIXEL, "Four greens, like an old handheld", onBg = 0xFFCADC9F),
        d("pixel-dungeon", "Pixel Dungeon", F.RETRO_PIXEL, 0xFF120E14, 0xFF231A22, 0xFF221A20, 0xFFFF9F43, 0xFF7BED9F, B.FIREFLIES, C.PIXEL, 2, T.MONO,
            M.PIXEL, "Torch sparks in a stone hall"),
        d("pixel-sunset", "Pixel Sunset", F.RETRO_PIXEL, 0xFF2B1240, 0xFF6E2A48 /* v2.9.13: was FF7E5F, white text 2.1:1 there */, 0xFF2A1838, 0xFFFFD166, 0xFFEF476F, B.PIXEL_SKY, C.PIXEL, 2, T.MONO,
            M.PIXEL, "Banded sunset, pixel sun"),
        d("pixel-terminal", "Terminal", F.RETRO_PIXEL, 0xFF020702, 0xFF051205, 0xFF071107, 0xFF39FF6A, 0xFF9DFFB4, B.RAIN, C.PIXEL, 0, T.MONO,
            M.PIXEL, "Green text rain on black", onBg = 0xFFB9FFC9),

        // ── Nature
        d("nature-forest", "Forest Breeze", F.NATURE, 0xFF0B1A12, 0xFF143224, 0xFF13261B, 0xFF7EE0A1, 0xFFFFC66B, B.LEAVES, C.SOFT, 18,
            mascot = M.LEAF, tagline = "Leaves tumble in the wind"),
        d("nature-monsoon", "Monsoon", F.NATURE, 0xFF0E1621, 0xFF1C2B3B, 0xFF182433, 0xFF8EC9FF, 0xFFB5E3C2, B.RAIN, C.SOFT, 18,
            mascot = M.CLASSIC, tagline = "Soft rain with ripples below"),
        l("nature-ocean", "Ocean Day", F.NATURE, 0xFFE9F7FF, 0xFFBFE6FF, 0xFFFFFFFF, 0xFF0077C8, 0xFF00B3A4, B.WAVES, C.SOFT, 22,
            mascot = M.CLASSIC, tagline = "Waves roll at the bottom", tint = 0xFFFFFFFF),
        d("nature-meadow", "Firefly Meadow", F.NATURE, 0xFF07110C, 0xFF10241A, 0xFF112018, 0xFFE6FF7A, 0xFF7EE0A1, B.FIREFLIES, C.SOFT, 18,
            mascot = M.LEAF, tagline = "Hundreds of tiny glowing fireflies"),
        l("nature-snow", "Snow Peak", F.NATURE, 0xFFF3F7FC, 0xFFDDE8F5, 0xFFFFFFFF, 0xFF3A6EA5, 0xFF8FB8DE, B.SNOW, C.SOFT, 20,
            mascot = M.SCARF, tagline = "Snowfall + a ghost in a scarf", tint = 0xFFFFFFFF),

        // ── Space
        d("space-nebula", "Nebula", F.SPACE, 0xFF07051A, 0xFF1A0C3A, 0xFF130E2A, 0xFFB39DFF, 0xFFFF9EDB, B.AURORA, C.SOFT, 18,
            mascot = M.ASTRO, tagline = "Glowing gas clouds drift"),
        d("space-orbit", "Orbit", F.SPACE, 0xFF02030A, 0xFF0A1024, 0xFF0D1222, 0xFFFFB86B, 0xFF7FB2FF, B.PLANETS, C.OUTLINE, 14,
            mascot = M.ASTRO, tagline = "A ringed planet with moons in orbit"),
        d("space-constellation", "Constellation", F.SPACE, 0xFF050814, 0xFF0C1430, 0xFF0F1630, 0xFF9CC4FF, 0xFFFFE08A, B.CONSTELLATION, C.OUTLINE, 14,
            mascot = M.ASTRO, tagline = "Stars that join into shapes"),
        d("space-astro", "Astro Ghost", F.SPACE, 0xFF03040C, 0xFF0B0F24, 0xFF0F1326, 0xFF66E3FF, 0xFFB39DFF, B.STARS, C.GLOW, 18,
            mascot = M.ASTRO, tagline = "Our ghost in a space helmet, shooting stars"),
        d("space-deep", "Deep Space", F.SPACE, 0xFF000000, 0xFF050510, 0xFF0B0B14, 0xFFFFFFFF, 0xFF8C9EFF, B.STARS, C.FLAT, 12,
            mascot = M.NONE, tagline = "Just stars. Quiet and dark"),

        // ── Minimal Light: lots of white, almost still
        l("min-paper", "Paper", F.MINIMAL_LIGHT, 0xFFFAFAF7, 0xFFF2F2EE, 0xFFFFFFFF, 0xFF222222, 0xFF8A8A8A, B.DOTS, C.FLAT, 14,
            mascot = M.NONE, tagline = "Dot paper. Nothing else"),
        l("min-cloud", "Cloud", F.MINIMAL_LIGHT, 0xFFF7F8FC, 0xFFEEF1FA, 0xFFFFFFFF, 0xFF4F6BED, 0xFF9AA8D6, B.MESH, C.FLAT, 20,
            mascot = M.CLASSIC, tagline = "Barely-there blue light", tint = 0xFFFFFFFF),
        l("min-sand", "Sand", F.MINIMAL_LIGHT, 0xFFFBF7F0, 0xFFF3EADB, 0xFFFFFFFF, 0xFFB5651D, 0xFF7A6A55, B.WAVES, C.FLAT, 18, T.SERIF,
            mascot = M.NONE, tagline = "Warm sand, slow dunes"),
        l("min-mint", "Mint", F.MINIMAL_LIGHT, 0xFFF4FBF8, 0xFFE4F5EE, 0xFFFFFFFF, 0xFF0F9D74, 0xFF6CC5A8, B.BUBBLES, C.FLAT, 20,
            mascot = M.CLASSIC, tagline = "Fresh mint, a few soft bubbles", tint = 0xFFFFFFFF),
        l("min-mono", "Mono", F.MINIMAL_LIGHT, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFF5F5F5, 0xFF000000, 0xFF666666, B.NONE, C.OUTLINE, 12,
            mascot = M.NONE, tagline = "Black on white. Zero motion"),

        // ── AMOLED: true black, tiny lights (battery friendly)
        d("amoled-void", "Void", F.AMOLED, 0xFF000000, 0xFF000000, 0xFF0A0A0A, 0xFFFFFFFF, 0xFF9E9E9E, B.STARS, C.OUTLINE, 14,
            mascot = M.NONE, tagline = "Pure black, a few faint stars"),
        d("amoled-ember", "Ember", F.AMOLED, 0xFF000000, 0xFF000000, 0xFF0D0805, 0xFFFF7A2D, 0xFFFFC14D, B.FIREFLIES, C.OUTLINE, 14,
            mascot = M.CLASSIC, tagline = "Embers rising from the dark"),
        d("amoled-ghostline", "Ghostline", F.AMOLED, 0xFF000000, 0xFF000000, 0xFF0A0A0F, 0xFFA996FF, 0xFF66E3FF, B.GHOSTS, C.OUTLINE, 14,
            mascot = M.NEON, tagline = "Outline ghosts drifting on black"),
        d("amoled-rain", "Digital Rain", F.AMOLED, 0xFF000000, 0xFF000000, 0xFF050A06, 0xFF39FF6A, 0xFF1EA84A, B.RAIN, C.OUTLINE, 4, T.MONO,
            mascot = M.SHADES, tagline = "Falling green code lines"),
        d("amoled-aurora", "Black Aurora", F.AMOLED, 0xFF000000, 0xFF000000, 0xFF07090A, 0xFF5CFFC8, 0xFF7C8CFF, B.AURORA, C.OUTLINE, 14,
            mascot = M.CLASSIC, tagline = "Thin aurora ribbons on true black"),

        // ── Festival India
        d("fest-diwali", "Diwali Diyas", F.FESTIVAL, 0xFF1A0A05, 0xFF33140A, 0xFF2A140C, 0xFFFFB627, 0xFFFF6B3D, B.DIYA, C.GLOW, 18,
            mascot = M.FESTIVE, tagline = "Flickering diyas + marigold toran",
            extra = listOf(0xFFFF9F1C, 0xFFFFD166, 0xFFE63946)),
        l("fest-holi", "Holi Rang", F.FESTIVAL, 0xFFFFFBF5, 0xFFFFF0F6, 0xFFFFFFFF, 0xFFE4007C, 0xFF00A6ED, B.HOLI, C.SOFT, 22,
            mascot = M.FESTIVE, tagline = "Colour clouds burst and float", tint = 0xFFFFFFFF,
            extra = listOf(0xFFFF2E93, 0xFFFFD400, 0xFF00C2FF, 0xFF7CFC00, 0xFFFF7A00, 0xFF9B5CFF)),
        d("fest-rangoli", "Rangoli", F.FESTIVAL, 0xFF140818, 0xFF241030, 0xFF221028, 0xFFFF4F9A, 0xFFFFC93C, B.RANGOLI, C.SOFT, 20,
            mascot = M.FESTIVE, tagline = "A rangoli that slowly turns",
            extra = listOf(0xFFFF4F9A, 0xFFFFC93C, 0xFF2EC4B6, 0xFF9B5CFF, 0xFFFF7A00)),
        l("fest-kites", "Kite Sky", F.FESTIVAL, 0xFFFFF3D6, 0xFFBDE6FF, 0xFFFFFFFF, 0xFFE8505B, 0xFF1F7AE0, B.KITES, C.SOFT, 18,
            mascot = M.FESTIVE, tagline = "Patang dance in a bright sky", tint = 0xFFFFFFFF,
            extra = listOf(0xFFE8505B, 0xFFFFC93C, 0xFF1F7AE0, 0xFF2EC4B6, 0xFF9B5CFF)),
        d("fest-navratri", "Navratri Nights", F.FESTIVAL, 0xFF0C0420, 0xFF1F0838, 0xFF190A2C, 0xFFFF5DA2, 0xFFFFD166, B.FIREWORKS, C.GLOW, 18,
            mascot = M.FESTIVE, tagline = "Fireworks over a festive night",
            extra = listOf(0xFFFF5DA2, 0xFFFFD166, 0xFF4CC9F0, 0xFF80FFDB, 0xFFF72585)),
        // ── 3D: real perspective scenes drawn by our own code (Scenes3D.kt) — tilt the phone for parallax
        d("3d-solar", "Solar System", F.THREE_D, 0xFF02030A, 0xFF0B1028, 0xFF10142A, 0xFFFFB547, 0xFF6EC8FF, B.SOLAR, C.GLOW, 20,
            mascot = M.ASTRO, tagline = "8 planets orbit the sun in real 3D"),
        l("3d-beach", "Sea Beach", F.THREE_D, 0xFF8ACBF0, 0xFFE6F5FF, 0xFFFFFFFF, 0xFF0E7FB5, 0xFFF2A65A, B.BEACH, C.SOFT, 24,
            mascot = M.SUNHAT, tagline = "Rolling 3D waves, sun glitter, palms", tint = 0xFFFFFFFF, onBg = 0xFF0B2233,
            extra = listOf(0xFF3A8EE0, 0xFFCDEBFF, 0xFFFFF6D0, 0xFF86CCEA, 0xFF0B5E91, 0xFFF2DCAE)),
        d("3d-sunset", "Sunset Beach", F.THREE_D, 0xFF1C1035, 0xFF4A1F4A, 0xFF24163A, 0xFFFF8A4C, 0xFFFFC46B, B.BEACH, C.GLOW, 22,
            mascot = M.SHADES, tagline = "Golden sunset over a 3D sea",
            extra = listOf(0xFF2B1650, 0xFFFF9A5A, 0xFFFFD27A, 0xFFB0628A, 0xFF231842, 0xFFC98B6B)),
        d("3d-night", "Night Stars", F.THREE_D, 0xFF03040F, 0xFF101A3A, 0xFF0E1430, 0xFF9CC4FF, 0xFF8E6CFF, B.NIGHT_SKY, C.OUTLINE, 16, T.SERIF,
            mascot = M.SLEEPY, tagline = "Stars fly towards you, Milky Way, shooting stars"),
        d("3d-galaxy", "Galaxy", F.THREE_D, 0xFF04020C, 0xFF140826, 0xFF140C26, 0xFFFF7AC8, 0xFF7FA8FF, B.GALAXY, C.GLOW, 18,
            mascot = M.GLASSES_3D, tagline = "A spiral galaxy turning in 3D"),
        d("3d-earth", "Blue Planet", F.THREE_D, 0xFF01030A, 0xFF061226, 0xFF0B1628, 0xFF4FC3F7, 0xFF7EE08A, B.GLOBE, C.OUTLINE, 18,
            mascot = M.ASTRO, tagline = "A spinning globe: day, night, city lights"),
        d("3d-tunnel", "Neon Tunnel", F.THREE_D, 0xFF05010D, 0xFF12052A, 0xFF120826, 0xFFFF3DCB, 0xFF3DF5FF, B.TUNNEL, C.GLOW, 8, T.CONDENSED,
            mascot = M.GLASSES_3D, tagline = "Fly through a bending ring of neon", extra = listOf(0xFFFFFFFF)),
        l("3d-peaks", "Misty Peaks", F.THREE_D, 0xFFFFE3CC, 0xFFFFF1E6, 0xFFFFFFFF, 0xFF6A5ACD, 0xFFFF9E7A, B.PEAKS, C.SOFT, 20, T.SERIF,
            mascot = M.SCARF, tagline = "Fly over low-poly mountains in the mist", tint = 0xFFFFFFFF, onBg = 0xFF2A2236,
            extra = listOf(0xFFFFB997, 0xFFFFE6D2, 0xFFF3DCE4, 0xFF5E8C6A, 0xFF7A6F86, 0xFF9CC3E6)),
    )

    val BY_ID: Map<String, ThemeV3> = ALL.associateBy { it.id }
    fun get(id: String?): ThemeV3? = id?.let { BY_ID[it] }
    fun of(family: F?): List<ThemeV3> = if (family == null) ALL else ALL.filter { it.family == family }
}
