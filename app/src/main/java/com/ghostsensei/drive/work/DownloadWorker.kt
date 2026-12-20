package com.ghostsensei.drive.work

import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.FileKind
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.core.kindOf
import com.ghostsensei.drive.core.sanitizeFileName
import com.ghostsensei.drive.td.TdException
import java.io.File

class DownloadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    companion object {
        const val KEY_MSG = "msg"
        /** v2.9.45: "offline" = durable offline copy (was a ViewModel coroutine that died with the screen). */
        const val KEY_MODE = "mode"
        const val MODE_OFFLINE = "offline"
    }

    private val notifId = id.hashCode()
    private var last = 0L

    private var pinnedRepo: com.ghostsensei.drive.data.DriveRepository? = null
    private var pinnedAccount: String? = null
    private fun accountMatches(): Boolean = pinnedRepo === Graph.repo && pinnedAccount == com.ghostsensei.drive.data.Accounts.activeId(applicationContext)
    private fun currentRepo(): com.ghostsensei.drive.data.DriveRepository {
        if (!accountMatches()) throw java.io.IOException("Account changed. Select the files again from the intended account.")
        return requireNotNull(pinnedRepo)
    }
    override suspend fun doWork(): Result {
        pinnedAccount = inputData.getString("transfer_account") ?: com.ghostsensei.drive.data.Accounts.activeId(applicationContext)
        pinnedRepo = Graph.repo
        return try {
            if (!accountMatches()) return Result.failure(workDataOf("error" to "Account changed"))
            val item = currentRepo().dao.item(inputData.getLong(KEY_MSG, 0))
            val parts = item?.let { currentRepo().splitParts(it.messageId) }.orEmpty()
            val sizes = if (parts.isNotEmpty()) currentRepo().partSizes(parts) else emptyList()
            val total = if (sizes.isNotEmpty() && sizes.all { it > 0 }) sizes.fold(0L) { a, b -> if (a > Long.MAX_VALUE - b) Long.MAX_VALUE else a + b } else item?.size ?: 0
            val reservation = TransferCapacity.downloadReservation(total, sizes.maxOrNull(), item?.let { currentRepo().prefs.localOfflineFile(it.messageId) != null } == true,
                joinsBeforeCopy = inputData.getString(KEY_MODE) == MODE_OFFLINE)
            TransferAdmission.run(applicationContext, total, { accountMatches() }, exactReservation = reservation) { performDownload() }
        } catch (e: java.io.IOException) { Result.failure(workDataOf("error" to (e.message ?: "Could not start transfer"))) }
    }

    private suspend fun performDownload(): Result {
        val msgId = inputData.getLong(KEY_MSG, 0L)
        Graph.readyTd() ?: return if (runAttemptCount < 5) Result.retry() else Result.failure()
        val repo = currentRepo()
        val item = repo.dao.item(msgId) ?: repo.refreshItem(msgId) ?: return Result.failure(workDataOf("error" to "not found"))
        val name = sanitizeFileName(item.name)
        if (inputData.getString(KEY_MODE) == MODE_OFFLINE) return runOffline(item, name)
        return try {
            progress(name, 0, item.size, true)
            val kind = runCatching { FileKind.valueOf(item.kind) }.getOrElse { kindOf(item.mime, name) }
            val parts = repo.splitParts(item.messageId)
            val (uri, folderLabel) = if (parts.isNotEmpty()) saveSplit(item, parts, name, kind) else {
                repo.useLocalDownload(item, priority = 32, onProgress = { d, t -> progressAsync(name, d, t) }) { local ->
                    currentRepo()
                    saveToGalleryOrDownloads(local, name, item.mime, kind)
                }
            }
            currentRepo()
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, item.mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            val pi = PendingIntent.getActivity(applicationContext, notifId, view, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            Notifications.done(
                applicationContext,
                notifId,
                tr("Saved ✓ $name", "Saved ✓ $name", "सेव हुआ ✓ $name"),
                tr("Saved in $folderLabel (Gallery ready)", "$folderLabel mein save hua (Gallery ready)", "$folderLabel में सेव हुआ (गैलरी तैयार)"),
                pi,
            )
            Result.success(workDataOf("name" to name))
        } catch (e: TdException) {
            if (runAttemptCount < 6 && (e.code == 429 || e.code >= 500)) Result.retry()
            else Result.failure(workDataOf("error" to e.message))
        } catch (e: java.io.IOException) {
            if (!accountMatches()) return Result.failure(workDataOf("error" to "Account changed"))
            if (runAttemptCount < 6) Result.retry() else Result.failure(workDataOf("error" to e.message))
        }
    }

    /**
     * v2.9.45 (Kanha: "download/save ke baad back aaya toh rok deta hai"): offline save now runs as durable
     * WorkManager work with a foreground notification, so Back / background / process restart do not kill it.
     * Progress still feeds [com.ghostsensei.drive.jobs.OfflineProgress], so the in-app transfer row and its
     * Cancel keep working exactly as before.
     */
    private suspend fun runOffline(item: com.ghostsensei.drive.data.ItemEntity, name: String): Result {
        val repo = currentRepo()
        val prog = com.ghostsensei.drive.jobs.OfflineProgress
        val progId = prog.begin(item.messageId, name, item.size, kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job])
        return try {
            progress(name, 0, item.size, true)
            repo.saveOffline(item, onStage = { prog.stage(progId, it) }) { d, total ->
                prog.progress(progId, d, total)
                progressAsync(name, d, total)
            }
            prog.finish(progId)
            Notifications.done(
                applicationContext, notifId,
                tr("Offline \u2713 $name", "Offline \u2713 $name", "\u0911\u092b\u093c\u094d\u0932\u093e\u0907\u0928 \u2713 $name"),
                tr("Plays without internet (Offline list)", "Bina net chalega (Offline list)", "\u092c\u093f\u0928\u093e \u0928\u0947\u091f \u091a\u0932\u0947\u0917\u093e (\u0911\u092b\u093c\u0932\u093e\u0907\u0928 \u0932\u093f\u0938\u094d\u091f)"),
            )
            Result.success(workDataOf("name" to name))
        } catch (e: kotlinx.coroutines.CancellationException) {
            prog.finish(progId, cancelled = true)
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { runCatching { repo.clearPendingOffline(item) } }
            throw e
        } catch (e: TdException) {
            prog.finish(progId, error = e.message)
            if (runAttemptCount < 6 && (e.code == 429 || e.code >= 500)) Result.retry() else Result.failure(workDataOf("error" to e.message))
        } catch (e: java.io.IOException) {
            prog.finish(progId, error = e.message)
            if (!accountMatches()) Result.failure(workDataOf("error" to "Account changed"))
            else if (runAttemptCount < 6) Result.retry() else Result.failure(workDataOf("error" to e.message))
        }
    }

    private fun dirsFor(kind: FileKind) = when (kind) {
        FileKind.IMAGE -> Triple(Environment.DIRECTORY_PICTURES + "/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER, Environment.DIRECTORY_PICTURES, "Pictures/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER)
        FileKind.VIDEO -> Triple(Environment.DIRECTORY_MOVIES + "/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER, Environment.DIRECTORY_MOVIES, "Movies/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER)
        FileKind.AUDIO -> Triple(Environment.DIRECTORY_MUSIC + "/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER, Environment.DIRECTORY_MUSIC, "Music/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER)
        else -> Triple(Environment.DIRECTORY_DOWNLOADS + "/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER, Environment.DIRECTORY_DOWNLOADS, "Download/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER)
    }

    private suspend fun saveSplit(item: com.ghostsensei.drive.data.ItemEntity, parts: List<com.ghostsensei.drive.data.PartEntity>, name: String, kind: FileKind): Pair<Uri, String> {
        val repo = currentRepo()
        val ctx = applicationContext
        if (!repo.isSplitComplete(parts)) {
            val have = parts.map { it.idx }.toSet()
            throw java.io.IOException("missing parts: " + (1..(parts.firstOrNull()?.count ?: 0)).filter { it !in have }.joinToString(","))
        }
        val sizes = repo.partSizes(parts)
        val map = com.ghostsensei.drive.core.PartMap(sizes)
        val sp = ctx.getSharedPreferences("gd_split_downloads", Context.MODE_PRIVATE)
        val key = "a_${pinnedAccount}_m_${item.messageId}"
        val st = runCatching { org.json.JSONObject(sp.getString(key, "{}") ?: "{}") }.getOrDefault(org.json.JSONObject())
        var done = st.optInt("done", 0).coerceIn(0, parts.size)
        val (relDir, legacyDir, label) = dirsFor(kind)
        if (Build.VERSION.SDK_INT >= 29) {
            var uri = st.optString("uri").takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
            if (uri != null && runCatching { ctx.contentResolver.openFileDescriptor(uri!!, "r")?.close(); true }.getOrDefault(false).not()) { uri = null; done = 0 }
            if (uri == null) {
                done = 0
                val collection: Uri = when (kind) {
                    FileKind.IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    FileKind.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    FileKind.AUDIO -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, item.mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relDir)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                uri = ctx.contentResolver.insert(collection, values) ?: throw java.io.IOException("MediaStore folder not writable")
                st.put("uri", uri.toString()).put("done", 0)
                sp.edit().putString(key, st.toString()).apply()
            }
            ctx.contentResolver.openFileDescriptor(uri!!, "rw")?.use { pfd ->
                java.io.FileOutputStream(pfd.fileDescriptor).channel.use { ch ->
                    ch.truncate(map.doneBefore(done)); ch.position(map.doneBefore(done))
                    repo.appendParts(parts, sizes, done, ch, 32, { d, t -> progressAsync(name, d, t) }) { n ->
                        st.put("done", n); sp.edit().putString(key, st.toString()).apply()
                    }
                }
            } ?: throw java.io.IOException("MediaStore file not writable")
            val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            ctx.contentResolver.update(uri!!, values, null, null)
            sp.edit().remove(key).apply()
            return uri!! to label
        } else {
            val dir = File(legacyBase(ctx, legacyDir), com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER).apply { mkdirs() }
            val target = st.optString("path").takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() } ?: run {
                done = 0
                var t = File(dir, name); var k = 1
                while (t.exists()) {
                    val dot = name.lastIndexOf('.')
                    t = File(dir, if (dot > 0) name.substring(0, dot) + " ($k)" + name.substring(dot) else "$name ($k)"); k++
                }
                st.put("path", t.absolutePath).put("done", 0); sp.edit().putString(key, st.toString()).apply()
                t
            }
            java.io.RandomAccessFile(target, "rw").use { raf ->
                val ch = raf.channel
                ch.truncate(map.doneBefore(done)); ch.position(map.doneBefore(done))
                repo.appendParts(parts, sizes, done, ch, 32, { d, t -> progressAsync(name, d, t) }) { n ->
                    st.put("done", n); sp.edit().putString(key, st.toString()).apply()
                }
            }
            sp.edit().remove(key).apply()
            MediaScannerConnection.scanFile(ctx, arrayOf(target.absolutePath), arrayOf(item.mime), null)
            return FileProvider.getUriForFile(ctx, ctx.packageName + ".files", target) to label
        }
    }

    @Suppress("DEPRECATION")
    private fun legacyBase(ctx: Context, legacyDir: String): File {
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        return if (granted) Environment.getExternalStoragePublicDirectory(legacyDir)
        else ctx.getExternalFilesDir(legacyDir) ?: File(ctx.filesDir, legacyDir)
    }

    private fun checkTransferSpace() {
        if (isStopped) throw kotlinx.coroutines.CancellationException("Transfer cancelled")
        currentRepo()
        if (minOf(applicationContext.cacheDir.usableSpace, Environment.getExternalStorageDirectory().usableSpace) < 128 * TransferCapacity.MIB)
            throw java.io.IOException("Not enough storage. Free space and try again.")
    }

    private fun guardedCopy(input: java.io.InputStream, out: java.io.OutputStream) {
        val buffer=ByteArray(1 shl 16)
        while(true) {
            if(isStopped)throw kotlinx.coroutines.CancellationException("Transfer cancelled")
            currentRepo()
            val n=input.read(buffer);if(n<0)break
            if(minOf(applicationContext.cacheDir.usableSpace,Environment.getExternalStorageDirectory().usableSpace)<n+128*TransferCapacity.MIB)
                throw java.io.IOException("Not enough storage. Free space and try again.")
            out.write(buffer,0,n)
        }
    }

    private fun saveToGalleryOrDownloads(src: File, name: String, mime: String, kind: FileKind): Pair<Uri, String> {
        val ctx = applicationContext
        val (relDir, legacyDir, label) = when (kind) {
            FileKind.IMAGE -> Triple(Environment.DIRECTORY_PICTURES + "/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER, Environment.DIRECTORY_PICTURES, "Pictures/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER)
            FileKind.VIDEO -> Triple(Environment.DIRECTORY_MOVIES + "/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER, Environment.DIRECTORY_MOVIES, "Movies/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER)
            FileKind.AUDIO -> Triple(Environment.DIRECTORY_MUSIC + "/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER, Environment.DIRECTORY_MUSIC, "Music/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER)
            else -> Triple(Environment.DIRECTORY_DOWNLOADS + "/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER, Environment.DIRECTORY_DOWNLOADS, "Download/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER)
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val collection: Uri = when (kind) {
                FileKind.IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                FileKind.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                FileKind.AUDIO -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = ctx.contentResolver.insert(collection, values)
                ?: throw java.io.IOException("MediaStore folder not writable")
            try {
                val output = ctx.contentResolver.openOutputStream(uri) ?: throw java.io.IOException("MediaStore file not writable")
                output.use { out -> src.inputStream().use { guardedCopy(it, out) } }
                currentRepo()
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                if (ctx.contentResolver.update(uri, values, null, null) <= 0) throw java.io.IOException("Could not finish saved file")
            } catch (e: Exception) {
                runCatching { ctx.contentResolver.delete(uri, null, null) }
                throw e
            }
            return uri to label
        } else {
            val dir = File(legacyBase(ctx, legacyDir), com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER).apply { mkdirs() }
            var target = File(dir, name)
            var n = 1
            while (target.exists()) {
                val dot = name.lastIndexOf('.')
                target = File(dir, if (dot > 0) name.substring(0, dot) + " ($n)" + name.substring(dot) else "$name ($n)")
                n++
            }
            try { src.inputStream().use { input -> target.outputStream().use { guardedCopy(input,it) } }; currentRepo() }
            catch (e: Exception) { target.delete(); throw e }
            MediaScannerConnection.scanFile(ctx, arrayOf(target.absolutePath), arrayOf(mime), null)
            return FileProvider.getUriForFile(ctx, ctx.packageName + ".files", target) to label
        }
    }

    private suspend fun progress(name: String, d: Long, t: Long, force: Boolean = false) {
        currentRepo()
        val now = System.currentTimeMillis()
        if (!force && now - last < 700) return
        last = now
        setProgress(workDataOf("name" to name, "phase" to "Downloading", "done" to d, "total" to t))
        try { setForeground(info(name, d, t)) } catch (e: Exception) { }
    }

    private fun progressAsync(name: String, d: Long, t: Long) {
        checkTransferSpace()
        val now = System.currentTimeMillis()
        if (now - last < 700) return
        last = now
        setProgressAsync(workDataOf("name" to name, "phase" to "Downloading", "done" to d, "total" to t))
        runCatching { setForegroundAsync(info(name, d, t)) }
    }

    private fun info(name: String, d: Long, t: Long) = Notifications.progressInfo(
        applicationContext, notifId, "Downloading: $name",
        if (t > 0) "${formatBytes(d)} / ${formatBytes(t)}" else formatBytes(d), d, t,
        WorkManager.getInstance(applicationContext).createCancelPendingIntent(id),
    )
}
