package com.ghostsensei.drive.player.adjust

/** A filter: a parameter set rendered at "intensity" percent from neutral. Names stay English (photo-app style). */
data class Preset(val id: String, val name: String, val category: String, val params: AdjustParams)

/**
 * Smart Adjust filters. v2.9.10 (Kanha, reference layout): 16 categories, 3–6 looks each. The 24 v2.9.9 looks keep
 * their ids (saved looks still load) and moved into the new categories; the numbered ones (MOSS 01…) are new.
 * Pure data; every look is a plain parameter set (no LUT files, nothing downloaded).
 */
object Presets {
    val CATEGORIES: List<String> = listOf(
        "Feature", "Lunar", "Skin", "Moss", "Barn", "Moody", "Cream", "Amber",
        "Duo", "Fresh", "Film", "Plum", "Spot", "Cosy", "Neon", "Cinema",
    )

    /** Colour of the small label bar under each thumbnail, per category (ARGB). */
    val CATEGORY_COLORS: Map<String, Long> = mapOf(
        "Feature" to 0xFF7C5CFF, "Lunar" to 0xFF8FA3BF, "Skin" to 0xFFE8A598, "Moss" to 0xFF6B8E4E,
        "Barn" to 0xFFA0522D, "Moody" to 0xFF4A5568, "Cream" to 0xFFD9C3A5, "Amber" to 0xFFE0A030,
        "Duo" to 0xFF2E86AB, "Fresh" to 0xFF2BB673, "Film" to 0xFF8D7B68, "Plum" to 0xFF8E4585,
        "Spot" to 0xFFB8860B, "Cosy" to 0xFFC0703A, "Neon" to 0xFFFF2E93, "Cinema" to 0xFF1F8A99,
    )

    private fun p(id: String, name: String, cat: String, params: AdjustParams) = Preset(id, name, cat, params)
    /** 8 HSL bands: red, orange, yellow, green, cyan, blue, purple, magenta. */
    private fun bands(r: Float = 0f, o: Float = 0f, y: Float = 0f, g: Float = 0f, c: Float = 0f, b: Float = 0f, pu: Float = 0f, m: Float = 0f) =
        listOf(r, o, y, g, c, b, pu, m)

    val ALL: List<Preset> = listOf(
        // Feature
        p("vivid", "Vivid", "Feature", AdjustParams(contrast = 18f, saturation = 40f, shadows = 6f, sharpen = 20f)),
        p("anime", "Anime Pop", "Feature", AdjustParams(contrast = 28f, saturation = 55f, brightness = 5f, highlights = 8f, sharpen = 35f, hslSat = bands(b = 20f, m = 15f))),
        p("night", "Night Boost", "Feature", AdjustParams(brightness = 18f, gamma = 35f, shadows = 40f, contrast = 6f, saturation = 10f, sharpen = 10f)),
        p("feature01", "FEATURE 01", "Feature", AdjustParams(contrast = 12f, saturation = 12f, curve = 25f, clarity = 25f, sharpen = 15f)),
        p("feature02", "FEATURE 02", "Feature", AdjustParams(brightness = 4f, contrast = 8f, saturation = 18f, temperature = 6f, highlights = -12f, shadows = 12f, curve = 15f)),
        // Lunar
        p("cool", "Cool", "Lunar", AdjustParams(temperature = -40f, tint = -5f, saturation = -5f, contrast = 8f)),
        p("lunar01", "LUNAR 01", "Lunar", AdjustParams(temperature = -22f, saturation = -35f, contrast = 10f, highlights = 8f, fade = 10f, splitShadowHue = 220f, splitAmount = 25f)),
        p("lunar02", "LUNAR 02", "Lunar", AdjustParams(brightness = 6f, temperature = -15f, saturation = -55f, contrast = -6f, fade = 18f)),
        p("lunar03", "LUNAR 03", "Lunar", AdjustParams(temperature = -30f, tint = 6f, saturation = -20f, curve = 20f, vignette = 20f, splitHighlightHue = 200f, splitAmount = 20f)),
        p("lunar04", "LUNAR 04", "Lunar", AdjustParams(brightness = -4f, temperature = -18f, saturation = -45f, contrast = 22f, shadows = -10f, vignette = 30f)),
        // Skin
        p("skin", "Skin Glow", "Skin", AdjustParams(brightness = 6f, contrast = -6f, temperature = 10f, highlights = 6f, shadows = 8f, hslSat = bands(r = -10f, o = -10f, y = -8f), hslLum = bands(r = 20f, o = 25f, y = 15f))),
        p("rosy", "Rosy", "Skin", AdjustParams(brightness = 4f, tint = 10f, temperature = 6f, saturation = 4f, hslLum = bands(r = 15f, m = 10f), fade = 8f)),
        p("skin01", "SKIN 01", "Skin", AdjustParams(brightness = 5f, contrast = -4f, temperature = 8f, hslSat = bands(o = -12f), hslLum = bands(o = 22f, r = 10f), highlights = -6f)),
        p("skin02", "SKIN 02", "Skin", AdjustParams(brightness = 3f, temperature = 4f, tint = 4f, saturation = -6f, hslHue = bands(o = -6f), hslLum = bands(o = 15f), fade = 6f, clarity = 0f)),
        // Moss
        p("moss01", "MOSS 01", "Moss", AdjustParams(contrast = 10f, saturation = -10f, temperature = 6f, hslHue = bands(g = -18f, y = -10f), hslSat = bands(g = -25f), hslLum = bands(g = -10f), fade = 8f)),
        p("moss02", "MOSS 02", "Moss", AdjustParams(brightness = -4f, contrast = 16f, temperature = 10f, hslHue = bands(g = -25f, c = -10f), hslSat = bands(g = -15f, b = -20f), vignette = 20f)),
        p("moss03", "MOSS 03", "Moss", AdjustParams(saturation = -18f, temperature = -4f, tint = -8f, hslSat = bands(g = 10f), hslLum = bands(g = 8f), fade = 15f, curve = 10f)),
        // Barn
        p("barn01", "BARN 01", "Barn", AdjustParams(contrast = 8f, saturation = -15f, temperature = 20f, tint = 4f, fade = 20f, hslSat = bands(r = 10f, o = 8f), splitShadowHue = 25f, splitAmount = 20f)),
        p("barn02", "BARN 02", "Barn", AdjustParams(brightness = -3f, contrast = 18f, saturation = -25f, temperature = 16f, shadows = -8f, vignette = 25f, filmGrain = 15f)),
        p("barn03", "BARN 03", "Barn", AdjustParams(saturation = -8f, temperature = 26f, highlights = -10f, hslHue = bands(r = 6f), hslLum = bands(r = -8f, o = -6f), fade = 12f)),
        // Moody
        p("moody", "Moody", "Moody", AdjustParams(contrast = 22f, saturation = -28f, shadows = -18f, highlights = -10f, temperature = -8f, fade = 12f, vignette = 30f)),
        p("dusk", "Dusk", "Moody", AdjustParams(brightness = -6f, contrast = 15f, saturation = -15f, splitShadowHue = 230f, splitHighlightHue = 30f, splitAmount = 35f, vignette = 25f)),
        p("moody01", "MOODY 01", "Moody", AdjustParams(brightness = -8f, contrast = 25f, saturation = -35f, curve = 20f, shadows = -15f, vignette = 35f, splitShadowHue = 210f, splitAmount = 20f)),
        // Cream
        p("cream", "Cream", "Cream", AdjustParams(brightness = 6f, contrast = -12f, saturation = -18f, temperature = 14f, fade = 28f, highlights = -10f)),
        p("latte", "Latte", "Cream", AdjustParams(contrast = -8f, saturation = -30f, temperature = 22f, tint = 4f, fade = 22f, splitHighlightHue = 35f, splitShadowHue = 25f, splitAmount = 20f)),
        p("soft", "Soft", "Cream", AdjustParams(brightness = 8f, contrast = -18f, highlights = -18f, shadows = 14f, fade = 15f)),
        // Amber
        p("amber", "Amber", "Amber", AdjustParams(temperature = 38f, tint = 6f, contrast = 12f, saturation = 6f, splitHighlightHue = 38f, splitAmount = 25f)),
        p("warm", "Warm", "Amber", AdjustParams(temperature = 35f, saturation = 8f, brightness = 3f)),
        p("golden", "Golden", "Amber", AdjustParams(temperature = 28f, brightness = 6f, highlights = 10f, saturation = 14f, hslSat = bands(y = 25f, o = 15f), vignette = 15f)),
        // Duo
        p("duo", "Duo", "Duo", AdjustParams(contrast = 15f, saturation = -20f, splitShadowHue = 250f, splitHighlightHue = 330f, splitAmount = 70f)),
        p("duo01", "DUO 01", "Duo", AdjustParams(contrast = 12f, saturation = -30f, splitShadowHue = 200f, splitHighlightHue = 50f, splitAmount = 65f)),
        p("duo02", "DUO 02", "Duo", AdjustParams(contrast = 18f, saturation = -25f, splitShadowHue = 160f, splitHighlightHue = 310f, splitAmount = 55f, fade = 10f)),
        // Fresh
        p("fresh", "Fresh", "Fresh", AdjustParams(brightness = 8f, contrast = 10f, saturation = 18f, temperature = -6f, shadows = 10f, hslSat = bands(g = 20f, c = 15f))),
        p("fresh01", "FRESH 01", "Fresh", AdjustParams(brightness = 10f, contrast = 6f, saturation = 12f, temperature = -10f, tint = -4f, highlights = 6f, hslLum = bands(c = 10f, b = 8f))),
        p("fresh02", "FRESH 02", "Fresh", AdjustParams(brightness = 6f, saturation = 22f, temperature = 4f, hslSat = bands(y = 15f, g = 18f), shadows = 8f, clarity = 15f)),
        // Film
        p("film", "Film", "Film", AdjustParams(contrast = 10f, saturation = -12f, fade = 18f, temperature = 6f, filmGrain = 35f, splitShadowHue = 200f, splitHighlightHue = 40f, splitAmount = 20f)),
        p("vintage", "Vintage", "Film", AdjustParams(contrast = -6f, saturation = -30f, temperature = 25f, fade = 32f, vignette = 35f, filmGrain = 25f, splitHighlightHue = 45f, splitAmount = 25f)),
        p("bw", "B&W", "Film", AdjustParams(saturation = -100f, contrast = 18f)),
        p("noir", "Noir", "Film", AdjustParams(saturation = -100f, contrast = 40f, shadows = -20f, vignette = 45f, grain = 25f)),
        p("film01", "FILM 01", "Film", AdjustParams(contrast = 6f, saturation = -18f, curve = -15f, fade = 25f, temperature = 10f, hslHue = bands(g = -12f), filmGrain = 30f)),
        // Plum
        p("plum", "Plum", "Plum", AdjustParams(tint = 25f, temperature = -5f, saturation = -8f, contrast = 12f, splitShadowHue = 285f, splitAmount = 35f, fade = 10f)),
        p("lavender", "Lavender", "Plum", AdjustParams(brightness = 6f, tint = 18f, temperature = -12f, saturation = -15f, fade = 20f, splitHighlightHue = 270f, splitAmount = 25f)),
        p("plum01", "PLUM 01", "Plum", AdjustParams(contrast = 14f, tint = 14f, saturation = -20f, hslHue = bands(b = 15f, pu = 10f), hslSat = bands(pu = 20f, m = 15f), vignette = 20f)),
        // Spot
        p("spot01", "SPOT 01", "Spot", AdjustParams(contrast = 20f, vignette = 55f, highlights = 8f, shadows = -12f, curve = 15f)),
        p("spot02", "SPOT 02", "Spot", AdjustParams(brightness = 4f, contrast = 14f, saturation = -15f, vignette = 45f, temperature = 10f)),
        p("spot03", "SPOT 03", "Spot", AdjustParams(contrast = 26f, saturation = -100f, vignette = 60f, curve = 20f)),
        // Cosy
        p("cosy01", "COSY 01", "Cosy", AdjustParams(brightness = 4f, contrast = -6f, temperature = 24f, tint = 5f, fade = 14f, highlights = -10f, shadows = 10f)),
        p("cosy02", "COSY 02", "Cosy", AdjustParams(temperature = 18f, saturation = -10f, fade = 20f, vignette = 22f, splitHighlightHue = 30f, splitAmount = 22f)),
        p("cosy03", "COSY 03", "Cosy", AdjustParams(brightness = 2f, temperature = 30f, saturation = 6f, hslLum = bands(o = 12f), hslSat = bands(b = -20f), curve = 10f)),
        // Neon
        p("neon", "Neon", "Neon", AdjustParams(contrast = 25f, saturation = 30f, splitShadowHue = 280f, splitHighlightHue = 180f, splitAmount = 45f, vignette = 25f)),
        p("neon01", "NEON 01", "Neon", AdjustParams(contrast = 30f, saturation = 40f, hslSat = bands(pu = 30f, m = 30f, c = 25f), splitShadowHue = 300f, splitAmount = 30f, curve = 15f)),
        p("neon02", "NEON 02", "Neon", AdjustParams(brightness = -4f, contrast = 28f, saturation = 25f, temperature = -15f, tint = 15f, vignette = 30f, clarity = 20f)),
        // Cinema
        p("cinematic", "Cinematic", "Cinema", AdjustParams(contrast = 20f, saturation = -8f, splitShadowHue = 190f, splitHighlightHue = 30f, splitAmount = 60f, highlights = -8f, vignette = 20f)),
        p("cinema01", "CINEMA 01", "Cinema", AdjustParams(contrast = 22f, saturation = -15f, curve = 20f, splitShadowHue = 185f, splitHighlightHue = 35f, splitAmount = 45f, vignette = 15f)),
        p("cinema02", "CINEMA 02", "Cinema", AdjustParams(brightness = -5f, contrast = 18f, saturation = -25f, temperature = -8f, shadows = -10f, fade = 8f, vignette = 30f)),
        p("cinema03", "CINEMA 03", "Cinema", AdjustParams(contrast = 15f, saturation = -10f, temperature = 12f, hslHue = bands(g = -15f, c = -10f), hslSat = bands(b = -15f), curve = 15f, filmGrain = 15f)),
        p("cinema04", "CINEMA 04", "Cinema", AdjustParams(contrast = 26f, saturation = -35f, splitShadowHue = 210f, splitAmount = 35f, highlights = -12f, vignette = 35f, clarity = 15f)),
    )

    private val index: Map<String, Preset> = ALL.associateBy { it.id }

    fun byId(id: String?): Preset? = id?.let { index[it] }
    fun inCategory(cat: String): List<Preset> = ALL.filter { it.category == cat }
}
