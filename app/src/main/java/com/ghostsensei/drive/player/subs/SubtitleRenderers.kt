package com.ghostsensei.drive.player.subs

import android.content.Context
import android.os.Looper
import androidx.media3.common.Format
import androidx.media3.common.Timeline
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.MediaClock
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.text.TextOutput

/** v2.9.10: the subtitle sync offset the embedded-track renderer reads on the playback thread. */
class SubtitleClock {
    @Volatile var offsetUs: Long = 0L
}

/**
 * v2.9.10: embedded subtitle sync. Wraps the player's own text renderer and hands it a time-shifted position,
 * so the sync −/+ moves the REAL embedded subtitle lines (both directions), exactly like it does for files.
 * Everything else is passed straight through.
 */
@UnstableApi
class OffsetTextRenderer(private val inner: Renderer, private val clock: SubtitleClock) : Renderer {
    private fun shift(positionUs: Long): Long = SubTiming.rendererPositionUs(positionUs, clock.offsetUs)

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        inner.render(shift(positionUs), elapsedRealtimeUs)
    }

    override fun resetPosition(positionUs: Long) = inner.resetPosition(shift(positionUs))

    override fun enable(
        configuration: RendererConfiguration, formats: Array<out Format>, stream: SampleStream, positionUs: Long,
        joining: Boolean, mayRenderStartOfStream: Boolean, startPositionUs: Long, offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) = inner.enable(configuration, formats, stream, shift(positionUs), joining, mayRenderStartOfStream, startPositionUs, offsetUs, mediaPeriodId)

    override fun getName(): String = inner.name
    override fun getTrackType(): Int = inner.trackType
    override fun getCapabilities(): RendererCapabilities = inner.capabilities
    override fun init(index: Int, playerId: PlayerId, clock: Clock) = inner.init(index, playerId, clock)
    override fun getMediaClock(): MediaClock? = inner.mediaClock
    override fun getState(): Int = inner.state
    override fun start() = inner.start()
    override fun replaceStream(formats: Array<out Format>, stream: SampleStream, startPositionUs: Long, offsetUs: Long, mediaPeriodId: MediaSource.MediaPeriodId) =
        inner.replaceStream(formats, stream, startPositionUs, offsetUs, mediaPeriodId)
    override fun getStream(): SampleStream? = inner.stream
    override fun hasReadStreamToEnd(): Boolean = inner.hasReadStreamToEnd()
    override fun getReadingPositionUs(): Long = inner.readingPositionUs
    override fun getDurationToProgressUs(positionUs: Long, elapsedRealtimeUs: Long): Long = inner.getDurationToProgressUs(positionUs, elapsedRealtimeUs)
    override fun setCurrentStreamFinal() = inner.setCurrentStreamFinal()
    override fun isCurrentStreamFinal(): Boolean = inner.isCurrentStreamFinal
    override fun maybeThrowStreamError() = inner.maybeThrowStreamError()
    override fun setPlaybackSpeed(currentPlaybackSpeed: Float, targetPlaybackSpeed: Float) = inner.setPlaybackSpeed(currentPlaybackSpeed, targetPlaybackSpeed)
    override fun enableMayRenderStartOfStream() = inner.enableMayRenderStartOfStream()
    override fun setTimeline(timeline: Timeline) = inner.setTimeline(timeline)
    override fun isReady(): Boolean = inner.isReady
    override fun isEnded(): Boolean = inner.isEnded
    override fun stop() = inner.stop()
    override fun disable() = inner.disable()
    override fun reset() = inner.reset()
    override fun release() = inner.release()
    override fun handleMessage(messageType: Int, message: Any?) = inner.handleMessage(messageType, message)
}

/** v2.9.10: the default renderers, with the text renderer(s) wrapped for live sync. */
@UnstableApi
class GhostRenderersFactory(context: Context, private val subClock: SubtitleClock) : DefaultRenderersFactory(context) {
    override fun buildTextRenderers(
        context: Context, output: TextOutput, outputLooper: Looper, extensionRendererMode: Int, out: ArrayList<Renderer>,
    ) {
        val tmp = ArrayList<Renderer>()
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, tmp)
        tmp.forEach { out += OffsetTextRenderer(it, subClock) }
    }
}
