package com.ghostsensei.drive.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.data.DriveRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.drinkless.tdlib.TdApi
import java.io.File

private val recipientPhotoLoads = Semaphore(3)

/** TDLib-visible chat photo only. Does not resolve usernames, use public-web lookups or send messages. */
internal suspend fun recipientPhoto(repo: DriveRepository, chat: TgChat): ImageBitmap? = withContext(Dispatchers.IO) {
    val account = chat.photoAccountId ?: return@withContext null
    if (com.ghostsensei.drive.data.AccountsStore.currentActiveId() != account) return@withContext null
    val td = runCatching { repo.td() }.getOrNull() ?: return@withContext null
    if (Graph.repo !== repo || td.closed || com.ghostsensei.drive.data.AccountsStore.currentActiveId() != account) return@withContext null
    recipientPhotoLoads.withPermit {
        if (Graph.repo !== repo || td.closed || com.ghostsensei.drive.data.AccountsStore.currentActiveId() != account) return@withPermit null
        val cached = chat.photoPath?.let(::File)?.takeIf { it.isFile && it.canRead() }
        val file = cached ?: chat.photoFileId?.takeIf { it > 0 }?.let { id ->
            try { td.send(TdApi.DownloadFile(id, 4, 0, 0, true)) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { null }
                ?.local?.takeIf { it.isDownloadingCompleted }?.path?.let(::File)?.takeIf { it.isFile }
        }
        if (Graph.repo !== repo || td.closed || com.ghostsensei.drive.data.AccountsStore.currentActiveId() != account) return@withPermit null
        file?.let { runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(it.path, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 256 || bounds.outHeight / sample > 256) sample *= 2
            BitmapFactory.decodeFile(it.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
        }.getOrNull() }
    }
}

@Composable
internal fun RecipientAvatar(repo: DriveRepository, chat: TgChat, modifier: Modifier = Modifier.size(44.dp)) {
    val identity = listOf(repo, chat.id, chat.photoFileId, chat.photoPath, chat.photoAccountId)
    val image by produceState<Pair<List<Any?>, ImageBitmap?>?>(null, repo, chat.id, chat.photoFileId, chat.photoPath, chat.photoAccountId) {
        value = null
        value = identity to recipientPhoto(repo, chat)
    }
    val photo = image?.takeIf { it.first == identity }?.second
    if (photo != null && Graph.repo === repo && com.ghostsensei.drive.data.AccountsStore.currentActiveId() == chat.photoAccountId) Image(photo, null, modifier.clip(CircleShape), contentScale = ContentScale.Crop)
    else Avatar(chat.title.take(1).ifBlank { "?" }, modifier)
}
