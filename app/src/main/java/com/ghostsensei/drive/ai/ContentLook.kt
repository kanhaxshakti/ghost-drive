package com.ghostsensei.drive.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.ItemEntity
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * v2.5 "is video mein kya hai": on-device look at a video/photo. It labels the thumbnail and (for videos) three frames
 * at 25/50/75 % read by random access — a few MB, never the whole video — with ML Kit's on-device image labeler.
 * It sees objects/scenes (Person, Car, Sky, Food…), not the story or the speech.
 */
object ContentLook {
    private val lang: AppLang get() = Graph.prefs.lang.value
    private fun t(en: String, hing: String, hi: String) = when (lang) { AppLang.ENGLISH -> en; AppLang.HINDI -> hi; AppLang.HINGLISH -> hing }

    suspend fun describe(item: ItemEntity): String = withContext(Dispatchers.IO) {
        val shots = ArrayList<Pair<String, Bitmap>>()
        thumb(item)?.let { shots.add(t("thumbnail", "thumbnail", "थंबनेल") to it) }
        if (item.kind == "VIDEO") {
            withTimeoutOrNull(35_000) { MediaProbe.frames(item, listOf(0.25, 0.5, 0.75)) }?.forEach { (pct, bmp) -> shots.add("${(pct * 100).toInt()}%" to bmp) }
        } else if (item.kind == "IMAGE" && shots.isEmpty()) {
            runCatching { Graph.repo.thumbnailPath(item)?.let { BitmapFactory.decodeFile(it) } }.getOrNull()?.let { shots.add("photo" to it) }
        }
        signals(shots).text
    }

    /** v2.6: the same look for a phone file (📎 "Phone se"): the photo itself, or 3 frames of the video. */
    suspend fun describeLocal(context: android.content.Context, uri: android.net.Uri, kind: String): String = withContext(Dispatchers.IO) {
        val shots = ArrayList<Pair<String, Bitmap>>()
        if (kind == "IMAGE") {
            runCatching {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
                var sample = 1
                while (maxOf(o.outWidth, o.outHeight) / sample > 1024) sample *= 2
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            }.getOrNull()?.let { shots.add("photo" to it) }
        } else if (kind == "VIDEO") {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, uri)
                val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                for (p in listOf(0.25, 0.5, 0.75)) {
                    runCatching { r.getFrameAtTime((dur * p * 1000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC) }.getOrNull()
                        ?.let { shots.add("${(p * 100).toInt()}%" to it) }
                }
            } catch (_: Exception) {
            } finally { runCatching { r.release() } }
        }
        signals(shots).text
    }

    /** What one look found: the markdown shown in chat, a plain summary for the model, the frames (for Online vision). */
    data class Look(val text: String, val summary: String, val frames: List<java.io.File>)

    /** v2.6: last look per call, so the model / Online mode can write a natural description from it */
    suspend fun look(item: ItemEntity): Look = withContext(Dispatchers.IO) {
        val shots = ArrayList<Pair<String, Bitmap>>()
        thumb(item)?.let { shots.add(t("thumbnail", "thumbnail", "थंबनेल") to it) }
        if (item.kind == "VIDEO") {
            withTimeoutOrNull(35_000) { MediaProbe.frames(item, listOf(0.25, 0.5, 0.75)) }?.forEach { (pct, bmp) -> shots.add("${(pct * 100).toInt()}%" to bmp) }
        } else if (item.kind == "IMAGE") {
            // the real photo when it's cached / small enough, else the thumbnail
            runCatching { Graph.repo.thumbnailPath(item)?.let { BitmapFactory.decodeFile(it) } }.getOrNull()?.let { if (shots.isEmpty()) shots.add("photo" to it) }
        }
        signals(shots)
    }

    suspend fun lookLocal(context: android.content.Context, uri: android.net.Uri, kind: String): Look = withContext(Dispatchers.IO) {
        val shots = ArrayList<Pair<String, Bitmap>>()
        if (kind == "IMAGE") {
            runCatching {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
                var sample = 1
                while (maxOf(o.outWidth, o.outHeight) / sample > 1280) sample *= 2
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            }.getOrNull()?.let { shots.add("photo" to it) }
        } else if (kind == "VIDEO") {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, uri)
                val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                for (p in listOf(0.25, 0.5, 0.75)) {
                    runCatching { r.getFrameAtTime((dur * p * 1000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC) }.getOrNull()
                        ?.let { shots.add("${(p * 100).toInt()}%" to it) }
                }
            } catch (_: Exception) {
            } finally { runCatching { r.release() } }
        }
        signals(shots)
    }

    /** Labels (objects/scenes) + text (OCR) + face count on each shot, all on the phone. */
    private suspend fun signals(shots: List<Pair<String, Bitmap>>): Look {
        if (shots.isEmpty()) return Look("", "", emptyList())
        val labeler = ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.55f).build())
        val ocr = com.google.mlkit.vision.text.TextRecognition.getClient(com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS)
        val faces = com.google.mlkit.vision.face.FaceDetection.getClient(
            com.google.mlkit.vision.face.FaceDetectorOptions.Builder().setPerformanceMode(com.google.mlkit.vision.face.FaceDetectorOptions.PERFORMANCE_MODE_FAST).build())
        val lines = ArrayList<String>()
        val overall = HashMap<String, Float>()
        val texts = LinkedHashSet<String>()
        var maxFaces = 0
        val frames = ArrayList<java.io.File>()
        val dir = java.io.File(Graph.app.cacheDir, "ai_frames").apply { mkdirs() }
        // old frames from earlier looks
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3_600_000 }?.forEach { it.delete() }
        try {
            for ((where, bmp) in shots) {
                val img = InputImage.fromBitmap(bmp, 0)
                val labels = withTimeoutOrNull(8_000) {
                    suspendCancellableCoroutine<List<Pair<String, Float>>> { cont ->
                        labeler.process(img).addOnSuccessListener { l -> cont.resume(l.map { it.text to it.confidence }) }.addOnFailureListener { cont.resume(emptyList()) }
                    }
                }.orEmpty().sortedByDescending { it.second }.take(5)
                val text = withTimeoutOrNull(8_000) {
                    suspendCancellableCoroutine<String> { cont -> ocr.process(img).addOnSuccessListener { cont.resume(it.text) }.addOnFailureListener { cont.resume("") } }
                }.orEmpty().replace(Regex("\\s+"), " ").trim()
                val nFaces = withTimeoutOrNull(8_000) {
                    suspendCancellableCoroutine<Int> { cont -> faces.process(img).addOnSuccessListener { cont.resume(it.size) }.addOnFailureListener { cont.resume(0) } }
                } ?: 0
                maxFaces = maxOf(maxFaces, nFaces)
                if (text.length >= 3) texts += text.take(300)
                labels.forEach { (n, c) -> overall[n] = maxOf(overall[n] ?: 0f, c) }
                val bits = ArrayList<String>()
                if (labels.isNotEmpty()) bits += labels.joinToString(", ") { "${it.first} ${(it.second * 100).toInt()}%" }
                if (nFaces > 0) bits += t("$nFaces face(s)", "$nFaces chehre", "$nFaces चेहरे")
                if (text.length >= 3) bits += "\"" + text.take(80) + "\""
                if (bits.isNotEmpty()) lines.add("• $where: " + bits.joinToString(" · "))
                // a small JPEG for Online vision
                runCatching {
                    val scale = 768f / maxOf(bmp.width, bmp.height)
                    val small = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true) else bmp
                    val f = java.io.File(dir, "f${System.nanoTime()}.jpg")
                    f.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                    frames += f
                }
            }
        } finally { runCatching { labeler.close() }; runCatching { ocr.close() }; runCatching { faces.close() } }
        val top = overall.entries.sortedByDescending { it.value }.take(8).joinToString(", ") { it.key }
        val summary = buildString {
            append("frames looked at: ${shots.size}. ")
            if (top.isNotBlank()) append("objects/scenes: $top. ")
            append("faces: $maxFaces. ")
            if (texts.isNotEmpty()) append("text seen: ").append(texts.joinToString(" | ").take(500)).append(". ")
        }
        if (lines.isEmpty()) return Look(t("Looked at ${shots.size} frame(s) on the phone but couldn't recognise anything clearly.",
            "Phone pe ${shots.size} frame dekhe, par kuch saaf pehchaan nahi paya.", "फ़ोन पर ${shots.size} फ़्रेम देखे, कुछ साफ़ पहचान नहीं पाया।"), summary, frames)
        val head = buildString {
            if (top.isNotBlank()) append(t("**Seen:** $top", "**Dikha:** $top", "**दिखा:** $top"))
            if (maxFaces > 0) append(if (isNotEmpty()) " · " else "").append(t("**Faces:** $maxFaces", "**Chehre:** $maxFaces", "**चेहरे:** $maxFaces"))
            if (texts.isNotEmpty()) append("\n").append(t("**Text:** ", "**Likha hai:** ", "**लिखा है:** ")).append("\"").append(texts.first().take(160)).append("\"")
        }
        val text = head + "\n" + lines.joinToString("\n") +
            "\n_" + t("Read on the phone: objects, text and faces — not the story or the audio.", "Phone pe hi padha: cheezein, likha hua text aur chehre — kahani ya awaaz nahi.", "फ़ोन पर ही पढ़ा: चीज़ें, टेक्स्ट और चेहरे — कहानी या आवाज़ नहीं।") + "_"
        return Look(text, summary, frames)
    }

    private suspend fun thumb(item: ItemEntity): Bitmap? {
        val path = runCatching { Graph.repo.thumbnailPath(item) }.getOrNull()
        path?.let { p -> runCatching { BitmapFactory.decodeFile(p) }.getOrNull()?.let { return it } }
        return item.mini?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
    }
}
