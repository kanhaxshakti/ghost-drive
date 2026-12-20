package com.ghostsensei.drive.edit.ai

/** The op strings the chat and EditWorker send to [AiPhotoOps.apply]; pure (JVM-tested). */
object AiOpSpec {
    val OPS: Set<String> = linkedSetOf(
        "BLUR", "PIXELATE", "BLUR_FACES", "PIXELATE_FACES",
        "BOKEH", "BG_BLUR", "SKY",
        "EXPAND_9_16", "EXPAND_1_1", "EXPAND_4_5", "EXPAND_16_9",
        "ERASE", "CUTOUT", "BG_COLOR",
        "BRIGHTNESS", "CONTRAST", "SATURATION", "WARMTH",
        "SHARPEN", "GRAYSCALE", "SEPIA", "VIVID", "VINTAGE",
        "CROP_1_1", "CROP_9_16", "CROP_4_5", "CROP_16_9", "FLIP_H", "ROTATE_90",
        "UPSCALE",
    )

    /** Ops that are marked Beta in the UI. */
    val BETA: Set<String> = setOf("EXPAND_9_16", "EXPAND_1_1", "EXPAND_4_5", "EXPAND_16_9")

    /** Which downloaded model an op needs (besides ML Kit, which Play services delivers). */
    fun modelsFor(op: String): List<String> = when (op) {
        "ERASE" -> listOf(AiModels.LAMA.id)
        "EXPAND_9_16", "EXPAND_1_1", "EXPAND_4_5", "EXPAND_16_9" -> listOf(AiModels.LAMA.id)   // optional: mirror fill without it
        "SKY" -> listOf(AiModels.SKY.id)
        "BOKEH", "BG_BLUR" -> listOf(AiModels.DEPTH.id)                                          // optional: mask-only blur without it
        else -> emptyList()
    }

    /** True when the op still works (lower quality) without its model. */
    fun modelOptional(op: String): Boolean = op.startsWith("EXPAND_") || op == "BOKEH" || op == "BG_BLUR"

    fun outputMime(op: String): String = if (op == "CUTOUT") "image/png" else "image/jpeg"
    fun ext(op: String): String = if (op == "CUTOUT") "png" else "jpg"

    fun label(op: String): String = when (op) {
        "BLUR" -> "Blur"; "PIXELATE" -> "Pixelate"
        "BLUR_FACES" -> "Chehre blur"; "PIXELATE_FACES" -> "Chehre pixelate"
        "BOKEH" -> "Bokeh"; "BG_BLUR" -> "Background blur"; "SKY" -> "Sky badla"
        "EXPAND_9_16" -> "Expand 9-16"; "EXPAND_1_1" -> "Expand 1-1"; "EXPAND_4_5" -> "Expand 4-5"; "EXPAND_16_9" -> "Expand 16-9"
        "ERASE" -> "Erase"; "CUTOUT" -> "Cutout"; "BG_COLOR" -> "Background rang"
        "BRIGHTNESS" -> "Brightness"; "CONTRAST" -> "Contrast"; "SATURATION" -> "Saturation"; "WARMTH" -> "Warmth"
        "SHARPEN" -> "Sharp"; "GRAYSCALE" -> "Black-white"; "SEPIA" -> "Sepia"; "VIVID" -> "Vivid"; "VINTAGE" -> "Vintage"
        "CROP_1_1" -> "Crop 1-1"; "CROP_9_16" -> "Crop 9-16"; "CROP_4_5" -> "Crop 4-5"; "CROP_16_9" -> "Crop 16-9"
        "FLIP_H" -> "Flip"; "ROTATE_90" -> "Ghumaya"; "UPSCALE" -> "Ultra HD"
        else -> op.lowercase().replaceFirstChar { it.uppercase() }
    }

    /** Default for the numeric argument. */
    fun defaultArg(op: String): Double? = when (op) {
        "BLUR" -> 12.0; "PIXELATE" -> 24.0; "BOKEH" -> 0.6; "BG_BLUR" -> 1.0; "SKY" -> 0.0
        "BG_COLOR" -> 0xFFFFFFFF.toInt().toDouble()
        "BRIGHTNESS", "CONTRAST", "SATURATION", "WARMTH" -> 0.3
        else -> null
    }

    /** Output file name: "<name> (AI <label>).jpg|png". */
    fun outName(original: String, op: String): String {
        val base = original.substringBeforeLast('.').ifBlank { "photo" }.take(80)
        return "$base (AI ${label(op)}).${ext(op)}"
    }
}
