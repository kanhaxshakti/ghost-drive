package com.ghostsensei.drive.work

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.core.SplitPlan
import com.ghostsensei.drive.core.SplitTag
import org.json.JSONObject
import com.ghostsensei.drive.td.TdException
import com.ghostsensei.drive.td.TdMapper
import org.drinkless.tdlib.TdApi
import java.io.File
import java.io.FileNotFoundException

/**
 * Uploads one file into Saved Messages as an original-quality document (no compression).
 * Appends new uploads to the end of the folder's custom order, preserving multi-file selection order.
 */
class UploadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    companion object {
        const val KEY_URI = "uri"
        const val KEY_FOLDER = "folder"
        const val KEY_NAME = "name"
        const val KEY_SEQ = "seq"
        const val P_DONE = "done"
        const val P_TOTAL = "total"
        const val P_PHASE = "phase"
        const val P_NAME = "name"
        const val MAX_BYTES = 4L * 1024 * 1024 * 1024
    }

    private val notifId = id.hashCode()
    private var lastNotify = 0L

    override suspend fun doWork(): Result = performUpload()

    private val transferAccount: String? get() = inputData.getString("transfer_account")
        ?: pinnedExternalAccount
    private val pinnedExternalAccount: String? get() = inputData.getString(com.ghostsensei.drive.player.external.ExternalSavePolicy.KEY_ACCOUNT)
    private fun externalDestinationMatches(repo: com.ghostsensei.drive.data.DriveRepository, td: com.ghostsensei.drive.td.TdClient? = null): Boolean {
        if (transferAccount != null && transferAccount != com.ghostsensei.drive.data.Accounts.activeId(applicationContext)) return false
        if (pinnedExternalAccount == null) return repo === Graph.repo && (td == null || (!td.closed && Graph.td.value === td && runCatching { repo.td() === td }.getOrDefault(false)))
        return com.ghostsensei.drive.player.external.ExternalSavePolicy.matches(
            pinnedExternalAccount, com.ghostsensei.drive.data.Accounts.activeId(applicationContext), repo === Graph.repo,
            td == null || (!td.closed && td.auth.value == com.ghostsensei.drive.td.AuthUi.Ready && Graph.td.value === td && runCatching { repo.td() === td }.getOrDefault(false)),
        )
    }
    private suspend fun externalChanged(name: String): Result = fail(name, com.ghostsensei.drive.player.external.ExternalSavePolicy.CHANGED)

    private suspend fun performUpload(): Result {
        val uri = Uri.parse(inputData.getString(KEY_URI) ?: return Result.failure())
        val folder = inputData.getString(KEY_FOLDER)
        val repo = Graph.repo
        if (!externalDestinationMatches(repo)) return externalChanged("External video")
        val info = repo.describe(uri)
        val name = inputData.getString(KEY_NAME) ?: info.name
        report(name, "Preparing", 0, info.size, force = true)

        val td = Graph.readyTd() ?: return if (runAttemptCount < 5) Result.retry() else fail(name, tr("Not logged in to Telegram", "Telegram login nahi hai", "Telegram लॉगिन नहीं है"))
        if (!externalDestinationMatches(repo, td)) return externalChanged(name)
        val premium = runCatching { td.send(TdApi.GetMe()).isPremium }.getOrDefault(false)
        val limit = UploadLimits.maxBytes(premium)
        var waited = 0
        while (repo.savedChatId == 0L && waited < 30) { kotlinx.coroutines.delay(1000); waited++ }
        if (!externalDestinationMatches(repo, td)) return externalChanged(name)
        val chat = repo.savedChatId.takeIf { it != 0L } ?: return Result.retry()

        report(name, "Queued", 0, info.size, force = true)
        val split = SplitPlan.needsSplit(info.size, limit)
        val required = if (split) minOf(info.size, SplitPlan.partSize(limit, applicationContext.cacheDir.usableSpace) ?: limit) else info.size
        return try {
            TransferAdmission.run(applicationContext, required, { externalDestinationMatches(repo, td) }) {
                if (split) doSplitUpload(uri, folder, name, info, td, chat, limit, pinnedRepo = repo)
                else doUpload(uri, folder, name, info, td, chat, pinnedRepo = repo)
            }
        } catch (e: java.io.IOException) { fail(name, e.message ?: "Could not start transfer") }

    }

    private suspend fun doUpload(
        uri: Uri, folder: String?, name: String, info: com.ghostsensei.drive.data.DriveRepository.SourceInfo,
        td: com.ghostsensei.drive.td.TdClient, chat: Long,
        pinnedRepo: com.ghostsensei.drive.data.DriveRepository? = null,
    ): Result {
        val repo = pinnedRepo ?: Graph.repo
        if (!externalDestinationMatches(repo, td)) return externalChanged(name)
        val dir = File(applicationContext.cacheDir, "up/$id").apply { mkdirs() }
        val uploadAccount = com.ghostsensei.drive.data.Accounts.activeId(applicationContext)
        var uploadedFileId = 0
        try {
            val local = File(dir, name)
            try {
                copy(uri, local, name, info.size)
            } catch (e: SecurityException) {
                return fail(name, tr("File permission expired, please select the file again", "File ki permission khatam ho gayi, dobara select karo", "फ़ाइल की अनुमति समाप्त हो गई, कृपया फिर से चुनें"))
            } catch (e: FileNotFoundException) {
                return fail(name, tr("File not found", "File nahi mili", "फ़ाइल नहीं मिली"))
            }
            if (local.length() > MAX_BYTES) return fail(name, tr(
                "File is too large (${formatBytes(local.length())}). Telegram limit is 2 GB (Premium: 4 GB)",
                "File bahut badi hai (${formatBytes(local.length())}). Telegram limit 2 GB (Premium: 4 GB)",
                "फ़ाइल बहुत बड़ी है (${formatBytes(local.length())})। Telegram सीमा 2 GB (Premium: 4 GB)"
            ))
            val lower = name.lowercase()
            if ((lower.endsWith(".mp4") || lower.endsWith(".m4v") || lower.endsWith(".mov")) &&
                applicationContext.cacheDir.usableSpace > local.length() * 2 + 50L * 1024 * 1024
            ) {
                runCatching {
                    report(name, "Preparing", local.length(), local.length(), force = true)
                    val fs = File(dir, "fs_" + name)
                    if (com.ghostsensei.drive.core.Mp4Faststart.process(local, fs) && fs.length() == local.length()) {
                        local.delete(); fs.renameTo(local)
                    } else fs.delete()
                }.onFailure { Log.w("GhostDrive", "faststart", it) }
            }
            val thumb = Thumbs.make(applicationContext, local, info.mime, File(dir, "thumb.jpg"))
            val content = TdApi.InputMessageDocument(
                TdApi.InputFileLocal(local.absolutePath),
                thumb?.let { TdApi.InputThumbnail(TdApi.InputFileLocal(it.file.absolutePath), it.width, it.height) },
                true,
                TdApi.FormattedText(com.ghostsensei.drive.core.UploadCaption.build(lang = captionLang()), emptyArray()),
            )
            if (!externalDestinationMatches(repo, td)) return externalChanged(name)
            val msg = repo.sendAndWait(td, chat, content) { up, total -> reportBlocking(name, "Uploading", up, total) }
            if (!externalDestinationMatches(repo, td)) return externalChanged(name)
            val mapped = TdMapper.map(msg)
            uploadedFileId = mapped?.fileId ?: 0
            if (mapped != null && !mapped.isSending) {
                UploadPlacement.persist(repo, mapped, folder)
                if (mapped.kind.name == "VIDEO" || mapped.kind.name == "AUDIO" || mapped.kind.name == "IMAGE") {
                    runCatching { com.ghostsensei.drive.ai.MediaProbe.recordLocal(mapped.messageId, local, info.mime) }
                }
                if (folder != null || repo.prefs.hasCustomOrder(folder)) repo.metaChanged()
            }
            Notifications.done(applicationContext, notifId, tr("Uploaded ✓", "Uploaded ✓", "अपलोड पूरा ✓"), name)
            return Result.success(workDataOf(P_NAME to name))
        } catch (e: TdException) {
            Log.w("GhostDrive", "upload", e)
            val transient = e.code == 429 || e.code >= 500 || e.message.contains("FLOOD") || e.message.contains("network", true)
            return if (transient && runAttemptCount < 8) Result.retry() else fail(name, com.ghostsensei.drive.td.TdClient.friendlyMessage(e.code, e.message))
        } catch (e: java.io.IOException) {
            return if (runAttemptCount < 8) Result.retry() else fail(name, e.message ?: "network error")
        } finally {
            if (uploadedFileId != 0) runCatching { td.send(TdApi.DeleteFile(uploadedFileId)) }
            dir.deleteRecursively()
        }
    }

    private suspend fun doSplitUpload(
        uri: Uri, folder: String?, name: String, info: com.ghostsensei.drive.data.DriveRepository.SourceInfo,
        td: com.ghostsensei.drive.td.TdClient, chat: Long, limit: Long,
        pinnedRepo: com.ghostsensei.drive.data.DriveRepository? = null,
    ): Result {
        val repo = pinnedRepo ?: Graph.repo
        if (!externalDestinationMatches(repo, td)) return externalChanged(name)
        val dir = File(applicationContext.cacheDir, "up/$id").apply { mkdirs() }
        val sp = applicationContext.getSharedPreferences("gd_split_uploads", Context.MODE_PRIVATE)
        val key = "w_$id"
        val st = runCatching { JSONObject(sp.getString(key, "{}") ?: "{}") }.getOrDefault(JSONObject())
        val partSize = st.optLong("ps", 0L).takeIf { it > 0 } ?: SplitPlan.partSize(limit, dir.usableSpace)
            ?: return fail(name, tr(
                "Not enough free space on the phone: a big file is uploaded in parts and one part needs ~2 GB free",
                "Phone mein jagah kam hai: badi file parts mein jaati hai, ek part ke liye ~2 GB khaali jagah chahiye",
                "फ़ोन में जगह कम है: बड़ी फ़ाइल हिस्सों में जाती है, एक हिस्से के लिए ~2 GB खाली जगह चाहिए"))
        val ranges = SplitPlan.ranges(info.size, partSize)
        if (ranges.size > SplitPlan.MAX_PARTS) return fail(name, tr("File is too large (${formatBytes(info.size)})", "File bahut badi hai (${formatBytes(info.size)})", "फ़ाइल बहुत बड़ी है (${formatBytes(info.size)})"))
        val group = st.optString("g").ifBlank { SplitTag.newGroupId() }
        val done = st.optJSONObject("done") ?: JSONObject()
        st.put("g", group).put("ps", partSize).put("done", done)
        sp.edit().putString(key, st.toString()).apply()
        val n = ranges.size
        val order = (2..n).toList() + 1
        var lastFileId = 0
        try {
            for ((seq, idx) in order.withIndex()) {
                if (isStopped) throw java.io.IOException("stopped")
                if (done.has(idx.toString())) continue
                val range = ranges[idx - 1]
                val len = range.last - range.first + 1
                val label = "Part ${seq + 1}/$n"
                val partFile = File(dir, SplitTag.partFileName(name, idx, n))
                if (dir.usableSpace < len + 64L * 1024 * 1024) {
                    return fail(name, tr("Not enough free space for the next part (${formatBytes(len)})",
                        "Agle part ke liye jagah nahi (${formatBytes(len)} chahiye)", "अगले हिस्से के लिए जगह नहीं (${formatBytes(len)} चाहिए)"))
                }
                try {
                    copyRange(uri, partFile, range.first, len, name, label)
                } catch (e: SecurityException) {
                    return fail(name, tr("File permission expired, please select the file again", "File ki permission khatam ho gayi, dobara select karo", "फ़ाइल की अनुमति समाप्त हो गई, कृपया फिर से चुनें"))
                } catch (e: FileNotFoundException) {
                    return fail(name, tr("File not found", "File nahi mili", "फ़ाइल नहीं मिली"))
                }
                if (partFile.length() != len) throw java.io.IOException("source changed while reading (part $idx)")
                val thumb = if (idx == 1) Thumbs.makeFromUri(applicationContext, uri, info.mime, File(dir, "thumb.jpg")) else null
                val tag = SplitTag.Info(group, idx, n, info.size, info.mime, name)
                val content = TdApi.InputMessageDocument(
                    TdApi.InputFileLocal(partFile.absolutePath),
                    thumb?.let { TdApi.InputThumbnail(TdApi.InputFileLocal(it.file.absolutePath), it.width, it.height) },
                    true,
                    TdApi.FormattedText(com.ghostsensei.drive.core.UploadCaption.build(metadata = SplitTag.metadata(tag), lang = captionLang()), emptyArray()),
                )
                if (!externalDestinationMatches(repo, td)) return externalChanged(name)
                val msg = repo.sendAndWait(td, chat, content) { up, total -> reportBlocking(name, "$label · Uploading", up, total) }
                if (!externalDestinationMatches(repo, td)) return externalChanged(name)
                val mapped = TdMapper.map(msg)
                lastFileId = mapped?.fileId ?: 0
                if (lastFileId != 0) runCatching { td.send(TdApi.DeleteFile(lastFileId)) }
                partFile.delete()
                thumb?.file?.delete()
                done.put(idx.toString(), msg.id)
                sp.edit().putString(key, st.toString()).apply()
                if (mapped != null) {
                    repo.dao.upsertParts(listOf(com.ghostsensei.drive.data.PartEntity(msg.id, group, idx, n, info.size, mapped.fileId, mapped.partBytes.takeIf { it > 0 } ?: len)))
                    if (idx != 1) repo.dao.deleteItems(listOf(msg.id))
                }
                if (idx == 1 && mapped != null && !mapped.isSending) {
                    UploadPlacement.persist(repo, mapped, folder)
                }
            }
            repo.metaChanged()
            sp.edit().remove(key).apply()
            Notifications.done(applicationContext, notifId, tr("Uploaded ✓ ($n parts)", "Uploaded ✓ ($n parts)", "अपलोड पूरा ✓ ($n हिस्से)"), name)
            return Result.success(workDataOf(P_NAME to name))
        } catch (e: TdException) {
            Log.w("GhostDrive", "split upload", e)
            val transient = e.code == 429 || e.code >= 500 || e.message.contains("FLOOD") || e.message.contains("network", true)
            return if (transient && runAttemptCount < 8) Result.retry() else { sp.edit().remove(key).apply(); fail(name, com.ghostsensei.drive.td.TdClient.friendlyMessage(e.code, e.message)) }
        } catch (e: java.io.IOException) {
            return if (runAttemptCount < 8) Result.retry() else { sp.edit().remove(key).apply(); fail(name, e.message ?: "network error") }
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun copyRange(uri: Uri, out: File, start: Long, len: Long, name: String, label: String) {
        val buf = ByteArray(1 shl 16)
        fun pump(ins: java.io.InputStream) {
            out.outputStream().use { os ->
                var left = len
                var done = 0L
                while (left > 0) {
                    if (isStopped) throw java.io.IOException("stopped")
                    val r = ins.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (r < 0) break
                    if (!externalDestinationMatches(Graph.repo)) throw java.io.IOException("Account changed")
                    if (out.parentFile!!.usableSpace < r + 128 * TransferCapacity.MIB) throw java.io.IOException("Not enough temporary storage")
                    os.write(buf, 0, r)
                    left -= r; done += r
                    reportBlocking(name, "$label · Preparing", done, len)
                }
            }
        }
        val pfd = runCatching { applicationContext.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
        if (pfd != null) {
            pfd.use {
                val fis = java.io.FileInputStream(it.fileDescriptor)
                val seekable = runCatching { fis.channel.position(start); fis.channel.position() == start }.getOrDefault(false)
                if (seekable) { pump(fis); return }
            }
        }
        val input = applicationContext.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
        input.use { ins ->
            var skip = start
            while (skip > 0) {
                if (isStopped) throw java.io.IOException("stopped")
                val s = ins.skip(skip)
                if (s <= 0) { if (ins.read() < 0) throw java.io.IOException("source shorter than expected"); skip-- } else skip -= s
            }
            pump(ins)
        }
    }

    private fun copy(uri: Uri, out: File, name: String, size: Long) {
        val input = applicationContext.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
        input.use { ins ->
            out.outputStream().use { os ->
                val buf = ByteArray(1 shl 16)
                var done = 0L
                while (true) {
                    if (isStopped) throw java.io.IOException("stopped")
                    if (!externalDestinationMatches(Graph.repo)) throw java.io.IOException("Account changed")
                    val n = ins.read(buf)
                    if (n < 0) break
                    if (out.parentFile!!.usableSpace < n + 128 * TransferCapacity.MIB) throw java.io.IOException("Not enough temporary storage")
                    os.write(buf, 0, n)
                    done += n
                    reportBlocking(name, "Preparing", done, size)
                }
            }
        }
    }

    private fun captionLang(): Int = when (Graph.prefs.lang.value) {
        com.ghostsensei.drive.data.AppLang.ENGLISH -> 0; com.ghostsensei.drive.data.AppLang.HINDI -> 2; else -> 1
    }

    private suspend fun fail(name: String, why: String): Result {
        Notifications.done(applicationContext, notifId, tr("Upload failed: $name", "Upload fail: $name", "अपलोड विफल: $name"), why)
        return Result.failure(workDataOf(P_NAME to name, "error" to why))
    }

    private fun reportBlocking(name: String, phase: String, done: Long, total: Long) {
        val now = System.currentTimeMillis()
        if (now - lastNotify < 700) return
        lastNotify = now
        setProgressAsync(workDataOf(P_NAME to name, P_PHASE to phase, P_DONE to done, P_TOTAL to total))
        runCatching { setForegroundAsync(info(name, phase, done, total)) }
    }

    private suspend fun report(name: String, phase: String, done: Long, total: Long, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotify < 700) return
        lastNotify = now
        setProgress(workDataOf(P_NAME to name, P_PHASE to phase, P_DONE to done, P_TOTAL to total))
        try { setForeground(info(name, phase, done, total)) } catch (e: Exception) { }
    }

    private fun info(name: String, phase: String, done: Long, total: Long) = Notifications.progressInfo(
        applicationContext, notifId, "$phase: $name",
        if (total > 0) "${formatBytes(done)} / ${formatBytes(total)}" else formatBytes(done),
        done, total, WorkManager.getInstance(applicationContext).createCancelPendingIntent(id),
    )
}
