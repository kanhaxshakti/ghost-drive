package com.ghostsensei.drive.player.external

import android.net.Uri
import com.ghostsensei.drive.data.ItemEntity

/**
 * v2.9.17 (Kanha 10:04 AM: "Open with" Ghost Player / Ghost Pop-up from the gallery showed only half the player):
 * what the full Ghost Player ([com.ghostsensei.drive.player.PlayerScreen]) needs to play a file another app handed over.
 * [streamKind]: "hls" / "dash" / null (ExternalMedia.streamKind).
 */
data class ExternalPlayback(
    val uri: Uri,
    val streamKind: String? = null,
    val startInPopup: Boolean = false,
    val onSave: (() -> Unit)? = null,
    val onOpenWith: (() -> Unit)? = null,
) {
    companion object {
        /** Id of the stand-in item (never a real Telegram message id, which is > 0). */
        const val ITEM_ID = -2917L

        /** A Drive-less stand-in item so the player shows the title, kind and size. */
        fun itemFor(src: ExternalSource): ItemEntity = ItemEntity(
            messageId = ITEM_ID,
            date = System.currentTimeMillis() / 1000,
            kind = if (src.isAudio) "AUDIO" else "VIDEO",
            tgName = src.title,
            mime = src.mime ?: if (src.isAudio) "audio/*" else "video/*",
            size = src.sizeBytes.coerceAtLeast(0L),
            caption = "",
            fileId = 0,
            thumbFileId = null,
            mini = null,
            width = 0,
            height = 0,
            duration = 0,
            isForward = false,
        )
    }
}
