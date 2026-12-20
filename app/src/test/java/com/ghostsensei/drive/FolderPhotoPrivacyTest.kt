package com.ghostsensei.drive

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.ui.FolderPhotos
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk=[34],application=Application::class)
class FolderPhotoPrivacyTest {
 private val c:Context get()=ApplicationProvider.getApplicationContext()
 private fun bitmap()=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888).apply {eraseColor(Color.BLUE)}
 @Test fun accountAndFolderIsolationAndNoBackup()=runBlocking {val b=bitmap();FolderPhotos.put(c,"neutral-a","folder-one",b);val f=FolderPhotos.get(c,"neutral-a","folder-one")!!;assertTrue(f.canonicalPath.startsWith(c.noBackupFilesDir.canonicalPath+File.separator));assertNull(FolderPhotos.get(c,"neutral-b","folder-one"));assertNull(FolderPhotos.get(c,"neutral-a","folder-two"));assertTrue(f.length()>0);FolderPhotos.remove(c,"neutral-a","folder-one");b.recycle()}
 @Test fun specialIdentifiersCannotEscapePrivateDirectory() {val p=FolderPhotos.path(c,"../../outside","../../photo");assertTrue(p.canonicalPath.startsWith(c.noBackupFilesDir.canonicalPath+File.separator));assertFalse(p.name.contains(".."))}
 @Test fun removeOneKeepsOtherFolder()=runBlocking {val b=bitmap();FolderPhotos.put(c,"neutral-a","one",b);FolderPhotos.put(c,"neutral-a","two",b);FolderPhotos.remove(c,"neutral-a","one");assertNull(FolderPhotos.get(c,"neutral-a","one"));assertNotNull(FolderPhotos.get(c,"neutral-a","two"));FolderPhotos.remove(c,"neutral-a","two");b.recycle()}
 @Test fun pickPreviewDoesNotPersistUntilSave()=runBlocking {val b=bitmap();val input=File(c.cacheDir,"neutral-picked.png");input.outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)};val preview=FolderPhotos.readPicked(c,Uri.fromFile(input));assertEquals(64,preview.width);assertNull(FolderPhotos.get(c,"neutral-preview","not-saved"));preview.recycle();b.recycle();input.delete();Unit}
 @Test fun invalidImageCannotReplaceExisting()=runBlocking {val b=bitmap();FolderPhotos.put(c,"neutral-a","valid",b);val before=FolderPhotos.get(c,"neutral-a","valid")!!.readBytes();val bad=File(c.cacheDir,"neutral-invalid").apply{writeText("Neutral non-image bytes")};assertTrue(runCatching {FolderPhotos.readPicked(c,Uri.fromFile(bad))}.isFailure);assertArrayEquals(before,FolderPhotos.get(c,"neutral-a","valid")!!.readBytes());FolderPhotos.remove(c,"neutral-a","valid");b.recycle();bad.delete();Unit}
 @Test fun removingAccountCannotRemoveOtherAccountPhotos()=runBlocking {val b=bitmap();FolderPhotos.put(c,"neutral-a","same",b);FolderPhotos.put(c,"neutral-b","same",b);FolderPhotos.removeAccount(c,"neutral-a");assertNull(FolderPhotos.get(c,"neutral-a","same"));assertNotNull(FolderPhotos.get(c,"neutral-b","same"));FolderPhotos.removeAccount(c,"neutral-b");b.recycle()}
}
