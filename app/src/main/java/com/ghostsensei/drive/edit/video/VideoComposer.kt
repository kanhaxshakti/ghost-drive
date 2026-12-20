package com.ghostsensei.drive.edit.video

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SpeedChangingAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Contrast
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import com.google.common.collect.ImmutableList
import java.io.File

/** Turns a [VProject] into one Media3 [Composition]: the clips in order + an optional music sequence mixed under them. */
@OptIn(UnstableApi::class)
object VideoComposer {

    /** [files] = the local file of each clip (same order as p.clips); [musicFile] = the music track's file. */
    fun build(p: VProject, files: List<File>, musicFile: File?): Composition {
        require(p.clips.isNotEmpty() && files.size == p.clips.size) { "no clips" }
        val (outW, outH) = Timeline.outputSize(p)
        val aspect = runCatching { VAspect.valueOf(p.aspect) }.getOrDefault(VAspect.ORIGINAL)
        val layout = if (aspect == VAspect.ORIGINAL) Presentation.LAYOUT_SCALE_TO_FIT else Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
        val shortSide = minOf(outW, outH)
        val items = ArrayList<EditedMediaItem>()
        p.clips.forEachIndexed { i, c ->
            val clipMs = Timeline.outMs(c)
            val media = MediaItem.Builder().setUri(Uri.fromFile(files[i]))
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(c.startMs).setEndPositionMs(c.endMs).build()
                ).build()
            val video = ArrayList<Effect>()
            if (c.speed != 1f) video += SpeedChangeEffect(c.speed)
            val filter = runCatching { VFilter.valueOf(c.filter) }.getOrDefault(VFilter.NONE)
            if (filter != VFilter.NONE) {
                video += FilterMatrix(filter)
                val k = FilterSpecs.of(filter).contrast
                if (k != 0f) video += Contrast(k)
            }
            val rot = ((p.rotate % 360) + 360) % 360
            if (rot != 0) video += ScaleAndRotateTransformation.Builder().setRotationDegrees(-rot.toFloat()).build()
            video += Presentation.createForWidthAndHeight(outW, outH, layout)
            if (p.fps > 0) video += FrameDropEffect.createDefaultFrameDropEffect(p.fps.toFloat())

            // transitions: "in" from this clip's own setting, "out" from the next clip's (or the outro)
            val inType = runCatching { VTransition.valueOf(c.transitionIn) }.getOrDefault(VTransition.NONE)
            val outType = if (i < p.clips.lastIndex) runCatching { VTransition.valueOf(p.clips[i + 1].transitionIn) }.getOrDefault(VTransition.NONE)
                else if (p.outroFade) VTransition.FADE else VTransition.NONE
            val inMs = Timeline.transitionMs(p, i)
            val outMs = Timeline.transitionOutMs(p, i)
            val fadeIn = if (inType.fades) inMs else 0L
            val fadeOut = if (outType.fades) outMs else 0L
            if (fadeIn > 0 || fadeOut > 0) video += FadeMatrix(clipMs, fadeIn, fadeOut)
            val moveIn = if (inType.moves) inMs else 0L; val moveOut = if (outType.moves) outMs else 0L
            if (moveIn > 0 || moveOut > 0) video += MotionTransition(inType, outType, clipMs, moveIn, moveOut)

            val overlays = p.texts.mapNotNull { t -> Timeline.textWindowInClip(p, t, i)?.let { TimedText(t, it, shortSide) as TextureOverlay } }
            if (overlays.isNotEmpty()) video += OverlayEffect(ImmutableList.copyOf(overlays))

            val audio = ArrayList<AudioProcessor>()
            if (c.speed != 1f) audio += SpeedChangingAudioProcessor(ConstantSpeed(c.speed))
            val vol = if (c.muted) 0f else VideoAnimMath.duckedVolume(c.volume, p.duckMusic, p.music != null && musicFile != null)
            val af = if (c.audioFadeMs > 0) c.audioFadeMs.coerceAtMost(clipMs / 2) else 0L
            if (vol != 1f || af > 0) audio += GainProcessor(vol, af, af, clipMs)
            items += EditedMediaItem.Builder(media).setEffects(Effects(audio, video)).build()
        }
        val sequences = arrayListOf(EditedMediaItemSequence(items))
        val m = p.music
        val plan = Timeline.musicPlan(p)
        if (m != null && plan != null && musicFile != null && musicFile.exists()) {
            val total = Timeline.totalMs(p)
            val mi = MediaItem.Builder().setUri(Uri.fromFile(musicFile))
                .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(plan.startMs).setEndPositionMs(plan.endMs).build())
                .build()
            val gain = GainProcessor(m.volume, m.fadeInMs, m.fadeOutMs, total)
            val em = EditedMediaItem.Builder(mi).setRemoveVideo(true).setEffects(Effects(listOf<AudioProcessor>(gain), emptyList())).build()
            sequences += EditedMediaItemSequence(listOf(em), plan.loop)
        }
        return Composition.Builder(sequences).experimentalSetForceAudioTrack(true).build()
    }
}
