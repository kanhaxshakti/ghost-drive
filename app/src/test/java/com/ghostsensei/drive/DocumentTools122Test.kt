package com.ghostsensei.drive
import android.app.Application
import android.content.Context
import android.graphics.*
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.additional.DocumentTools
import com.tom_roush.pdfbox.pdmodel.PDDocument
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File
@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DocumentTools122Test {
 private lateinit var c:Context
 @Before fun init(){c=ApplicationProvider.getApplicationContext();DocumentTools.init(c)}
 private fun image(name:String,color:Int,png:Boolean):File {val f=File(c.cacheDir,name);val b=Bitmap.createBitmap(240,320,Bitmap.Config.ARGB_8888);b.eraseColor(color);f.outputStream().use{b.compress(if(png)Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,95,it)};b.recycle();return f}
 @Test fun convertsOrderedImagesToPdfWithoutChangingOriginals(){
 val a=image("neutral-red.png",Color.RED,true);val b=image("neutral-blue.jpg",Color.BLUE,false);val beforeA=a.readBytes();val beforeB=b.readBytes();val dir=File(c.cacheDir,"output");val pdf=DocumentTools.imagesToPdf(listOf(a,b),dir)
 PDDocument.load(pdf).use{assertEquals(2,it.numberOfPages)}
 val out=File(File(System.getProperty("gd.shots") ?: "/tmp/ghost122-additional").apply{mkdirs()},"ghost122-document-ordered.pdf");pdf.copyTo(out,overwrite=true);assertArrayEquals(beforeA,a.readBytes());assertArrayEquals(beforeB,b.readBytes())

 }
 @Test fun allExifOrientationsPreserveJpegAndPageGeometry(){
 val dir=File(System.getProperty("gd.shots") ?: "/tmp/ghost122-additional").apply{mkdirs()}
 for(o in 1..8){val f=File(c.cacheDir,"orientation-$o.jpg");val bitmap=Bitmap.createBitmap(240,320,Bitmap.Config.ARGB_8888);val canvas=Canvas(bitmap);val paint=Paint();listOf(Color.RED,Color.GREEN,Color.BLUE,Color.YELLOW).forEachIndexed{i,color->paint.color=color;canvas.drawRect((i%2)*120f,(i/2)*160f,(i%2+1)*120f,(i/2+1)*160f,paint)};f.outputStream().use{bitmap.compress(Bitmap.CompressFormat.JPEG,95,it)};bitmap.recycle();android.media.ExifInterface(f.path).apply{setAttribute(android.media.ExifInterface.TAG_ORIENTATION,o.toString());saveAttributes()};val before=f.readBytes();val out=DocumentTools.imagesToPdf(listOf(f),File(c.cacheDir,"exif-out"));PDDocument.load(out).use{doc->assertEquals(if(o>=5)320f else 240f,doc.getPage(0).mediaBox.width);assertEquals(if(o>=5)240f else 320f,doc.getPage(0).mediaBox.height)};PDDocument.load(out).use{doc->val page=doc.getPage(0);val image=page.resources.xObjectNames.map{page.resources.getXObject(it)}.filterIsInstance<com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject>().single();image.cosObject.createRawInputStream().use{assertArrayEquals(before,it.readBytes())}};assertArrayEquals(before,f.readBytes());out.copyTo(File(dir,"exif-$o.pdf"),overwrite=true);f.copyTo(File(dir,"exif-$o.jpg"),overwrite=true)}
 }
 @Test fun lockRequiresPasswordAndCorrectPasswordOpens(){val src=DocumentTools.imagesToPdf(listOf(image("neutral.png",Color.GREEN,true)),File(c.cacheDir,"pdf"));val before=src.readBytes();val locked=DocumentTools.lockPdf(src,File(c.cacheDir,"locked"),"dummy-test-only");try {PDDocument.load(locked).close();fail("must need password")}catch(expected:com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException){};PDDocument.load(locked,"dummy-test-only").use{assertTrue(it.isEncrypted);assertEquals(1,it.numberOfPages)};assertArrayEquals(before,src.readBytes())}
 @Test fun invalidSecondImageCleansOnlyNewOutput(){val good=image("good.png",Color.RED,true);val bad=File(c.cacheDir,"bad.png").apply{writeText("not an image")};val dir=File(c.cacheDir,"invalid-output").apply{mkdirs()};val existing=File(dir,"existing.txt").apply{writeText("keep")};try{DocumentTools.imagesToPdf(listOf(good,bad),dir);fail()}catch(expected:IllegalArgumentException){};assertEquals(listOf("existing.txt"),dir.listFiles()!!.map{it.name});assertEquals("keep",existing.readText());assertTrue(good.exists());assertTrue(bad.exists())}
 @Test fun cancelAfterFirstPageCleansOnlyNewOutput(){val a=image("one.png",Color.RED,true);val b=image("two.png",Color.BLUE,true);val dir=File(c.cacheDir,"cancel-mid").apply{mkdirs()};val sentinel=File(dir,"existing.txt").apply{writeText("keep")};var checks=0;try{DocumentTools.imagesToPdf(listOf(a,b),dir,{if(++checks==2)throw java.util.concurrent.CancellationException()});fail()}catch(expected:java.util.concurrent.CancellationException){};assertEquals(listOf(sentinel.name),dir.listFiles()!!.map{it.name});assertTrue(a.exists());assertTrue(b.exists())}
 @Test fun canceledJobLeavesNoPartialOutput(){val f=image("neutral.png",Color.RED,true);val dir=File(c.cacheDir,"cancel");try{DocumentTools.imagesToPdf(listOf(f),dir,{throw java.util.concurrent.CancellationException()});fail()}catch(expected:java.util.concurrent.CancellationException){};assertTrue(dir.listFiles().orEmpty().isEmpty());assertTrue(f.exists())}
 @Test fun cancelAfterSavingLockedCopyRemovesOnlyNewOutput(){val src=DocumentTools.imagesToPdf(listOf(image("lock-cancel.png",Color.GREEN,true)),File(c.cacheDir,"src-lock"));val before=src.readBytes();val dir=File(c.cacheDir,"cancel-lock").apply{mkdirs()};val sentinel=File(dir,"keep.txt").apply{writeText("keep")};var checks=0;try{DocumentTools.lockPdf(src,dir,"dummy-test-only",{if(++checks==2)throw java.util.concurrent.CancellationException()});fail()}catch(expected:java.util.concurrent.CancellationException){};assertEquals(listOf(sentinel.name),dir.listFiles()!!.map{it.name});assertArrayEquals(before,src.readBytes())}
 @Test fun wrongPasswordIsRejectedAndOriginalRemains(){val src=DocumentTools.imagesToPdf(listOf(image("lock-reject.png",Color.BLUE,true)),File(c.cacheDir,"src-reject"));val locked=DocumentTools.lockPdf(src,File(c.cacheDir,"lock-reject"),"dummy-correct");try{PDDocument.load(locked,"dummy-wrong").close();fail()}catch(expected:com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException){};PDDocument.load(locked,"dummy-correct").use{doc->assertTrue(doc.isEncrypted);assertEquals(256,doc.encryption.length)};assertTrue(src.exists())}
 @Test fun corruptPdfLockCleansOnlyNewOutput(){val input=File(c.cacheDir,"bad-source.pdf").apply{writeText("dummy invalid PDF")};val before=input.readBytes();val dir=File(c.cacheDir,"bad-lock").apply{mkdirs()};val sentinel=File(dir,"keep.txt").apply{writeText("keep")};try{DocumentTools.lockPdf(input,dir,"dummy-test-only");fail()}catch(expected:java.io.IOException){};assertEquals(listOf(sentinel.name),dir.listFiles()!!.map{it.name});assertArrayEquals(before,input.readBytes())}

}
