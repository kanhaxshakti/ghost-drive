package com.ghostsensei.drive

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ghostsensei.drive.additional.DocumentTools
import java.io.File
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Dummy-only native renderer qualification. Does not touch Drive, Telegram, accounts or user files. */
@RunWith(AndroidJUnit4::class)
class DocumentTools122NativeTest {
    private fun fixture(c:Context,dir:File):File {
        DocumentTools.init(c)
        val bitmap=Bitmap.createBitmap(240,320,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap);val paint=Paint()
        listOf(Color.RED,Color.GREEN,Color.BLUE,Color.YELLOW).forEachIndexed{i,color->paint.color=color;canvas.drawRect((i%2)*120f,(i/2)*160f,(i%2+1)*120f,(i/2+1)*160f,paint)}
        val image=File(dir,"dummy-quadrants.png")
        image.outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))};bitmap.recycle()
        val second=File(dir,"dummy-second.png")
        val solid=Bitmap.createBitmap(240,320,Bitmap.Config.ARGB_8888);solid.eraseColor(Color.MAGENTA)
        second.outputStream().use{assertTrue(solid.compress(Bitmap.CompressFormat.PNG,100,it))};solid.recycle()
        return DocumentTools.imagesToPdf(listOf(image,second),File(dir,"pdf"))
    }
    @Test fun realPdfRendererCreatesOrderedFullColorPngsAtExplicitDpi(){
        val c=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(c.cacheDir,"additional-native-${java.util.UUID.randomUUID()}").apply{mkdirs()}
        try {
            val pdf=fixture(c,dir);val original=pdf.readBytes()
            val outputs=DocumentTools.pdfToPng(pdf,File(dir,"png"),144)
            assertEquals(2,outputs.size)
            outputs.forEachIndexed{page,file->val b=BitmapFactory.decodeFile(file.path);assertNotNull(b);try{
                assertEquals(480,b.width);assertEquals(640,b.height)
                listOf(Color.RED,Color.GREEN,Color.BLUE,Color.YELLOW).forEachIndexed{i,color->
                    val expected=if(page==0)color else Color.MAGENTA
                    val actual=b.getPixel((i%2)*240+120,(i/2)*320+160)
                    assertTrue(kotlin.math.abs(Color.red(actual)-Color.red(expected))<5)
                    assertTrue(kotlin.math.abs(Color.green(actual)-Color.green(expected))<5)
                    assertTrue(kotlin.math.abs(Color.blue(actual)-Color.blue(expected))<5)
                }
            }finally{b.recycle()}}
            assertArrayEquals(original,pdf.readBytes())
        } finally {dir.deleteRecursively()}
    }
    @Test fun nativeMidConversionCancelRemovesOnlyNewPages(){
        val c=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(c.cacheDir,"additional-native-cancel-${java.util.UUID.randomUUID()}").apply{mkdirs()}
        try {
            val pdf=fixture(c,dir);val out=File(dir,"png").apply{mkdirs()};val sentinel=File(out,"existing.txt").apply{writeText("keep")};var checks=0
            try {DocumentTools.pdfToPng(pdf,out,72,checkActive={if(++checks==3)throw CancellationException()});fail("Expected cancellation")}catch(expected:CancellationException){}
            assertEquals(listOf(sentinel.name),out.listFiles()!!.map{it.name});assertEquals("keep",sentinel.readText());assertTrue(pdf.exists())
        } finally {dir.deleteRecursively()}
    }
}
