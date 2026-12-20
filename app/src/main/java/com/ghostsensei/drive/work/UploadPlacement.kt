package com.ghostsensei.drive.work

import com.ghostsensei.drive.data.DriveRepository
import com.ghostsensei.drive.td.MappedItem

/** The same confirmed-message placement boundary for normal uploads and split heads. */
internal object UploadPlacement {
    suspend fun persist(repo: DriveRepository, mapped: MappedItem, folder: String?) {
        val old = repo.dao.item(mapped.messageId)
        repo.dao.upsertItem(
            (old ?: com.ghostsensei.drive.data.ItemEntity(
                messageId = mapped.messageId, date = mapped.date, kind = mapped.kind.name, tgName = mapped.name,
                mime = mapped.mime, size = mapped.size, caption = mapped.caption, fileId = mapped.fileId,
                thumbFileId = mapped.thumbFileId, mini = mapped.mini, width = mapped.width, height = mapped.height,
                duration = mapped.duration, isForward = false,
            )).copy(folderId = folder)
        )
        repo.appendKeyToFolderOrder(folder, "m:${mapped.messageId}")
    }
}
