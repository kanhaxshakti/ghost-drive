package com.ghostsensei.drive.edit

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Video edits with Media3 Transformer (hardware H.264 + AAC, on the phone). */
@OptIn(UnstableApi::class)
object VideoOps {
    data class Probe(val width: Int, val height: Int, val durationMs: Long)

    fun probe(ctx: Context, uri: Uri): Probe? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            if (uri.scheme == "file") r.setDataSource(uri.path) else r.setDataSource(ctx, uri)
            var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
            Probe(w, h, r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L)
        } finally { runCatching { r.release() } }
    }.getOrNull()

    private fun clip(uri: Uri, range: LongRange?): MediaItem {
        val b = MediaItem.Builder().setUri(uri)
        if (range != null) b.setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setStartPositionMs(range.first).setEndPositionMs(range.last + 1).build()
        )
        return b.build()
    }

    /** Builds the composition for [spec] on [src]. */
    fun composition(ctx: Context, src: Uri, spec: VideoSpec): Composition {
        val p = probe(ctx, src) ?: Probe(0, 0, 0)
        val videoEffects = ArrayList<androidx.media3.common.Effect>()
        spec.crop?.let { if (p.width > 0) { val c = EditMath.cropNdc(p.width, p.height, it); videoEffects += Crop(c[0], c[1], c[2], c[3]) } }
        if (spec.rotate % 360 != 0) videoEffects += ScaleAndRotateTransformation.Builder().setRotationDegrees(-spec.rotate.toFloat()).build()
        if (spec.speed != 1f) videoEffects += SpeedChangeEffect(spec.speed)
        if (spec.compressHeight > 0) videoEffects += Presentation.createForHeight(spec.compressHeight)
        val audio = ArrayList<androidx.media3.common.audio.AudioProcessor>()
        if (spec.speed != 1f) audio += SonicAudioProcessor().apply { setSpeed(spec.speed); setPitch(1f) }
        val effects = Effects(audio, videoEffects)

        val ranges = if (p.durationMs > 0) EditMath.segments(p.durationMs, spec) else listOf(null)
        val removeAudio = spec.mute || spec.audioUri != null
        val items = ArrayList<EditedMediaItem>()
        for (r in ranges.ifEmpty { listOf(null) }) {
            items += EditedMediaItem.Builder(clip(src, r)).setRemoveAudio(removeAudio).setRemoveVideo(spec.extractAudio).setEffects(effects).build()
        }
        for (u in spec.mergeUris) {
            // merged clips are fitted to the first clip's height so the output has one size
            val fit = if (p.height > 0) Effects(audio, listOf(Presentation.createForHeight(spec.compressHeight.takeIf { it > 0 } ?: p.height))) else effects
            items += EditedMediaItem.Builder(clip(Uri.parse(u), null)).setRemoveAudio(removeAudio).setEffects(fit).build()
        }
        val sequences = arrayListOf(EditedMediaItemSequence(items))
        if (spec.audioUri != null && !spec.extractAudio) {
            val outMs = ranges.filterNotNull().sumOf { it.last - it.first + 1 }.let { if (it <= 0) p.durationMs else it }
            val aItem = MediaItem.Builder().setUri(Uri.parse(spec.audioUri))
                .apply { if (outMs > 0) setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs((outMs / spec.speed).toLong()).build()) }
                .build()
            sequences += EditedMediaItemSequence(listOf(EditedMediaItem.Builder(aItem).setRemoveVideo(true).build()))
        }
        return Composition.Builder(sequences).experimentalSetForceAudioTrack(!removeAudio || spec.audioUri != null).build()
    }

    /** Runs the export; suspends until done. [onPct] 0..100. */
    suspend fun export(ctx: Context, composition: Composition, out: File, audioOnly: Boolean, videoBitrate: Int = 0, onPct: (Int) -> Unit) {
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<Unit> { cont ->
                val handler = Handler(Looper.getMainLooper())
                val b = Transformer.Builder(ctx).setAudioMimeType(MimeTypes.AUDIO_AAC)
                if (!audioOnly) {
                    b.setVideoMimeType(MimeTypes.VIDEO_H264)
                    if (videoBitrate > 0) b.setEncoderFactory(
                        DefaultEncoderFactory.Builder(ctx)
                            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(videoBitrate).build())
                            .setEnableFallback(true).build()
                    )
                }
                val transformer = b.addListener(object : Transformer.Listener {
                    override fun onCompleted(c: Composition, r: ExportResult) { handler.removeCallbacksAndMessages(null); if (cont.isActive) cont.resume(Unit) }
                    override fun onError(c: Composition, r: ExportResult, e: ExportException) { handler.removeCallbacksAndMessages(null); if (cont.isActive) cont.resumeWithException(e) }
                }).build()
                transformer.start(composition, out.absolutePath)
                val holder = ProgressHolder()
                val tick = object : Runnable {
                    override fun run() {
                        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onPct(holder.progress)
                        handler.postDelayed(this, 500)
                    }
                }
                handler.post(tick)
                cont.invokeOnCancellation { handler.removeCallbacksAndMessages(null); handler.post { transformer.cancel() } }
            }
        }
    }

    /** One AI op → a spec (trim "first N s" / "last N s" / a..b, mute, speed, rotate, compress, extract). */
    fun specFor(op: String, a: Double?, b: Double?, durationMs: Long): VideoSpec = when (op) {
        "TRIM" -> when {
            a != null && b != null && b > a -> VideoSpec(trimStartMs = (a * 1000).toLong(), trimEndMs = (b * 1000).toLong())
            a != null && b == null -> VideoSpec(trimStartMs = (a * 1000).toLong())           // drop the first a seconds
            a == null && b != null && b < 0 -> VideoSpec(trimEndMs = (durationMs + b * 1000).toLong().coerceAtLeast(1))
            else -> VideoSpec(trimEndMs = minOf(durationMs, 60_000))                        // "1 min tak" default
        }
        "MUTE" -> VideoSpec(mute = true)
        "SPEED" -> VideoSpec(speed = (a ?: 2.0).toFloat())
        "ROTATE" -> VideoSpec(rotate = (a ?: 90.0).toInt())
        "COMPRESS" -> VideoSpec(compressHeight = 480)
        "EXTRACT_AUDIO" -> VideoSpec(extractAudio = true)
        else -> VideoSpec()
    }
}
