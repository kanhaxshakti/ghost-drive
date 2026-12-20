package com.ghostsensei.drive.ui.settings

/** v2.7 open-source credits shown in Settings → About → Open-source licences. */
object Licences {
    val LIBRARIES: List<Pair<String, String>> = listOf(
        "TDLib (Telegram Database Library)" to "Boost Software License 1.0",
        "AndroidX, Jetpack Compose, Material 3" to "Apache-2.0",
        "Media3 / ExoPlayer (player, editor, transformer)" to "Apache-2.0",
        "MediaPipe Tasks (LLM Inference)" to "Apache-2.0",
        "LiteRT / TensorFlow Lite" to "Apache-2.0",
        "Google ML Kit (subject segmentation, labels, text, faces)" to "ML Kit Terms of Service (Google)",
        "OkHttp" to "Apache-2.0",
        "Kotlin, kotlinx.coroutines, kotlinx.serialization" to "Apache-2.0",
        "Room, WorkManager, Security-Crypto" to "Apache-2.0",
        // v2.9.15: app fonts, downloaded only when the user picks one (Themes → Fonts)
        "Fonts: Poppins, Mukta, Hind, Laila, Rajdhani, Martel, Kalam, Yatra One, Amita" to "SIL Open Font License 1.1",
    )
    val MODELS: List<Pair<String, String>> = listOf(
        "Gemma 3n E2B-it (Ghost AI Smart)" to "Gemma Terms of Use (Google)",
        "Qwen2.5-1.5B-Instruct (Ghost AI Light)" to "Apache-2.0",
        "Real-ESRGAN General x4v3 (AI Ultra HD)" to "BSD-3-Clause",
        "LaMa-Dilated (AI Erase, Expand)" to "Apache-2.0",
        "SegFormer-B0 ADE20K (AI Sky)" to "NVIDIA Source Code License (research / non-commercial)",
        "MiDaS v2 small (AI Bokeh depth)" to "MIT",
    )
}
