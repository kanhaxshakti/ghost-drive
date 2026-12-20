package com.ghostsensei.drive.td

import com.ghostsensei.drive.core.UploadCaption
import com.ghostsensei.drive.core.UploadVisibility

import com.ghostsensei.drive.core.FileKind
import com.ghostsensei.drive.core.MetaIndex
import com.ghostsensei.drive.core.RenditionTag
import com.ghostsensei.drive.core.SplitTag
import com.ghostsensei.drive.core.kindOf
import com.ghostsensei.drive.core.sanitizeFileName
import org.drinkless.tdlib.TdApi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One file found in Saved Messages. */
data class MappedItem(
    val messageId: Long,
    val date: Long,          // epoch millis
    val kind: FileKind,
    val name: String,
    val mime: String,
    val size: Long,
    val caption: String,
    val fileId: Int,
    val thumbFileId: Int?,
    val mini: ByteArray?,
    val width: Int,
    val height: Int,
    val duration: Int,
    val isForward: Boolean,
    val isMetaIndex: Boolean,
    val isSending: Boolean,
    /** v2.3: a hidden low-quality copy of another video (caption tag #gd-rendition). */
    val renditionOf: Long = 0L,
    val renditionHeight: Int = 0,
    /** v2.9: this message is one part of a split file (caption tag #gd-split). */
    val split: SplitTag.Info? = null,
    /** v2.9: this message's own file size (for a split head [size] is the whole file's size). */
    val partBytes: Long = 0L,
) {
    val isSplitPart: Boolean get() = split != null && !split.isHead
    val isRendition: Boolean get() = renditionOf != 0L
}

object TdMapper {
    private fun stamp(dateSec: Int): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(dateSec * 1000L))

    private fun size(f: TdApi.File?): Long = when {
        f == null -> 0
        f.size > 0 -> f.size
        else -> f.expectedSize
    }

    /** Returns null for messages that carry no file (plain text, stickers, polls...). */
    fun map(m: TdApi.Message): MappedItem? {
        val caption: String
        val name: String
        val mime: String
        val file: TdApi.File
        var thumb: TdApi.File? = null
        var mini: ByteArray? = null
        var w = 0
        var h = 0
        var dur = 0
        var forcedKind: FileKind? = null
        when (val c = m.content) {
            is TdApi.MessageDocument -> {
                val d = c.document ?: return null
                caption = UploadCaption.strip(c.caption?.text)
                file = d.document ?: return null
                mime = d.mimeType?.ifBlank { null } ?: "application/octet-stream"
                name = d.fileName?.ifBlank { null } ?: "File_${stamp(m.date)}"
                thumb = d.thumbnail?.file
                mini = d.minithumbnail?.data
                w = d.thumbnail?.width ?: 0; h = d.thumbnail?.height ?: 0
            }
            is TdApi.MessagePhoto -> {
                val sizes = c.photo?.sizes ?: return null
                if (sizes.isEmpty()) return null
                val big = sizes.maxBy { it.width.toLong() * it.height }
                val small = sizes.filter { it.width >= 160 }.minByOrNull { it.width } ?: sizes.minBy { it.width }
                caption = UploadCaption.strip(c.caption?.text)
                file = big.photo
                thumb = small.photo
                mini = c.photo.minithumbnail?.data
                w = big.width; h = big.height
                mime = "image/jpeg"
                name = "IMG_${stamp(m.date)}.jpg"
                forcedKind = FileKind.IMAGE
            }
            is TdApi.MessageVideo -> {
                val v = c.video ?: return null
                caption = UploadCaption.strip(c.caption?.text)
                file = v.video ?: return null
                thumb = v.thumbnail?.file
                mini = v.minithumbnail?.data
                w = v.width; h = v.height; dur = v.duration
                mime = v.mimeType?.ifBlank { null } ?: "video/mp4"
                name = v.fileName?.ifBlank { null } ?: "VID_${stamp(m.date)}.mp4"
                forcedKind = FileKind.VIDEO
            }
            is TdApi.MessageAnimation -> {
                val a = c.animation ?: return null
                caption = UploadCaption.strip(c.caption?.text)
                file = a.animation ?: return null
                thumb = a.thumbnail?.file
                mini = a.minithumbnail?.data
                w = a.width; h = a.height; dur = a.duration
                mime = a.mimeType?.ifBlank { null } ?: "video/mp4"
                name = a.fileName?.ifBlank { null } ?: "GIF_${stamp(m.date)}.mp4"
                forcedKind = FileKind.VIDEO
            }
            is TdApi.MessageAudio -> {
                val a = c.audio ?: return null
                caption = UploadCaption.strip(c.caption?.text)
                file = a.audio ?: return null
                thumb = a.albumCoverThumbnail?.file
                mini = a.albumCoverMinithumbnail?.data
                dur = a.duration
                mime = a.mimeType?.ifBlank { null } ?: "audio/mpeg"
                val fallback = listOf(a.performer, a.title).filter { !it.isNullOrBlank() }.joinToString(" - ")
                    .ifBlank { "Audio_${stamp(m.date)}" } + ".mp3"
                name = a.fileName?.ifBlank { null } ?: fallback
                forcedKind = FileKind.AUDIO
            }
            is TdApi.MessageVoiceNote -> {
                val v = c.voiceNote ?: return null
                caption = UploadCaption.strip(c.caption?.text)
                file = v.voice ?: return null
                dur = v.duration
                mime = v.mimeType?.ifBlank { null } ?: "audio/ogg"
                name = "Voice_${stamp(m.date)}.ogg"
                forcedKind = FileKind.AUDIO
            }
            is TdApi.MessageVideoNote -> {
                val v = c.videoNote ?: return null
                caption = ""
                file = v.video ?: return null
                thumb = v.thumbnail?.file
                mini = v.minithumbnail?.data
                dur = v.duration
                w = v.length; h = v.length
                mime = "video/mp4"
                name = "VideoNote_${stamp(m.date)}.mp4"
                forcedKind = FileKind.VIDEO
            }
            else -> return null
        }
        val clean = sanitizeFileName(name)
        val isMeta = clean == MetaIndex.FILE_NAME && m.content is TdApi.MessageDocument
        val rend = RenditionTag.parse(caption)
        val split = if (m.content is TdApi.MessageDocument) SplitTag.parse(caption) else null
        val outName = split?.let { sanitizeFileName(it.name) } ?: clean
        val outMime = split?.mime?.takeIf { it != "application/octet-stream" } ?: mime
        return MappedItem(
            messageId = m.id,
            date = m.date * 1000L,
            kind = if (split != null) kindOf(outMime, outName) else forcedKind ?: kindOf(mime, clean),
            name = outName,
            mime = outMime,
            size = split?.total ?: size(file),
            caption = if (split != null) SplitTag.strip(caption) else caption,
            fileId = file.id,
            thumbFileId = thumb?.id,
            mini = mini,
            width = w,
            height = h,
            duration = dur,
            isForward = m.forwardInfo != null,
            isMetaIndex = isMeta,
            isSending = !UploadVisibility.visible(
                sendingPending = m.sendingState != null,
                uploadActive = file.remote?.isUploadingActive == true,
            ),
            renditionOf = rend?.first ?: 0L,
            renditionHeight = rend?.second ?: 0,
            split = split,
            partBytes = size(file),
        )
    }
}
