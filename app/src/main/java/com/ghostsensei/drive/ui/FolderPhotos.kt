package com.ghostsensei.drive.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Folder decoration only. Never registered as a drive item or upload source. */
object FolderPhotos {
    val revision = kotlinx.coroutines.flow.MutableStateFlow(0L)
    private fun key(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    internal fun path(ctx: Context, account: String, folder: String): File =
        File(File(File(ctx.noBackupFilesDir, "folder-photos"), key(account)), key(folder) + ".png")
    fun get(ctx: Context, account: String, folder: String): File? = path(ctx, account, folder).takeIf { it.isFile }
    fun removeAccount(ctx: Context, account: String) {File(File(ctx.noBackupFilesDir,"folder-photos"),key(account)).deleteRecursively();revision.value++}
    fun remove(ctx: Context, account: String, folder: String) { AtomicFile(path(ctx, account, folder)).delete();revision.value++ }
    suspend fun readPicked(ctx: Context, uri: Uri): Bitmap = withContext(Dispatchers.IO) {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream();val buffer=ByteArray(32768);var total=0
            while(true) {val n=input.read(buffer);if(n<0)break;total+=n;require(total<=20*1024*1024) {"Photo is too large. Choose a smaller photo."};out.write(buffer,0,n)}
            out.toByteArray()
        } ?: throw java.io.IOException("Could not read selected photo")
        val bounds=BitmapFactory.Options().apply {inJustDecodeBounds=true};BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
        require(bounds.outWidth>0 && bounds.outHeight>0) {"Could not read selected photo"}
        var sample=1;while(maxOf(bounds.outWidth,bounds.outHeight)/sample>512)sample*=2
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,BitmapFactory.Options().apply {inSampleSize=sample})
            ?: throw java.io.IOException("Could not read selected photo")
    }
    suspend fun put(ctx: Context, account: String, folder: String, bitmap: Bitmap) = withContext(Dispatchers.IO) {
        val file=path(ctx,account,folder);file.parentFile!!.mkdirs();val atomic=AtomicFile(file);val out=atomic.startWrite()
        try {check(bitmap.compress(Bitmap.CompressFormat.PNG,100,out));atomic.finishWrite(out);revision.value++}catch(e:Throwable){atomic.failWrite(out);throw e}
    }
}
