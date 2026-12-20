package com.ghostsensei.drive.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.R
import com.ghostsensei.drive.core.TelegramLink
import com.ghostsensei.drive.data.ItemEntity

/**
 * v2.7.3: "Telegram mein dikhao / Show in Telegram" from a file's 3-dot menu.
 * Order: the exact message in Saved Messages → Saved Messages only → "Telegram app install nahi hai".
 */
object OpenInTelegram {
    fun open(context: Context, item: ItemEntity) {
        val me = runCatching { Graph.repo.me.value?.id }.getOrNull() ?: 0L
        if (me <= 0L) { toast(context, R.string.tg_show_not_ready); return }
        val exact = TelegramLink.savedMessageLink(me, item.messageId)
        if (exact != null && launch(context, exact)) return
        val chat = TelegramLink.savedChatLink(me)
        if (chat != null && launch(context, chat)) {
            toast(context, if (exact == null) R.string.tg_show_still_uploading else R.string.tg_show_chat_only)
            return
        }
        toast(context, R.string.tg_show_not_installed)
    }

    private fun launch(context: Context, link: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link))
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent); true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun toast(context: Context, res: Int) {
        runCatching { Toast.makeText(context, context.getString(res), Toast.LENGTH_LONG).show() }
    }
}
