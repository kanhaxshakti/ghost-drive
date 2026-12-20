package com.ghostsensei.drive
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.additional.DocumentTools
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34])
class JpxPreservation122Test {
 @Test fun lockPreservesRawJpxStreamWithoutCodec() {
  val c=ApplicationProvider.getApplicationContext<Application>();DocumentTools.init(c)
  val raw=javaClass.getResourceAsStream("/dummy-jpx.jp2")!!.use{it.readBytes()}
  assertTrue(raw.size>100)
  val dir=File(c.cacheDir,"dummy-jpx-proof").apply{mkdirs()};val src=File(dir,"source.pdf")
  PDDocument().use {doc ->
   val page=PDPage();doc.addPage(page)
   val image=PDImageXObject(doc,raw.inputStream(),COSName.JPX_DECODE,16,16,8,PDDeviceRGB.INSTANCE)
   page.resources=com.tom_roush.pdfbox.pdmodel.PDResources();page.resources.put(COSName.getPDFName("Fixture"),image)
   com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc,page).use{it.drawImage(image,0f,0f,16f,16f)}
   doc.save(src)
  }
  val original=src.readBytes();val locked=DocumentTools.lockPdf(src,dir,"dummy-jpx-only")
  PDDocument.load(locked,"dummy-jpx-only").use {doc ->
   assertTrue(doc.isEncrypted);assertEquals(256,doc.encryption.length)
   val page=doc.getPage(0);val image=page.resources.getXObject(COSName.getPDFName("Fixture")) as PDImageXObject
   assertEquals(COSName.JPX_DECODE,image.cosObject.getDictionaryObject(COSName.FILTER))
   assertArrayEquals(raw,image.cosObject.createRawInputStream().use{it.readBytes()})
  }
  assertArrayEquals(original,src.readBytes())
 }
}
