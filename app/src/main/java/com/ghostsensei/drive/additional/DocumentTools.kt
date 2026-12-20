package com.ghostsensei.drive.additional

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import java.io.File

/** Offline copies only. Inputs are never modified. A failed operation removes only its own new output. */
internal object DocumentTools {
    fun init(context:Context) = PDFBoxResourceLoader.init(context.applicationContext)
    private fun output(dir:File,suffix:String):File { require(dir.isDirectory || dir.mkdirs());return File.createTempFile("ghost-document-",suffix,dir) }
    private inline fun safeOutput(dir:File,suffix:String,write:(File)->Unit):File {
        val out=output(dir,suffix)
        try {write(out);check(out.length()>0){"No output was written"};return out} catch(t:Throwable){out.delete();throw t}
    }
    private fun requireBitmapBudget(pixels:Long,label:String){
        val runtime=Runtime.getRuntime();val available=runtime.maxMemory()-(runtime.totalMemory()-runtime.freeMemory())
        require(pixels>0 && pixels<=32_000_000L && pixels*12L<available*2L/3L){"$label exceeds available full-quality memory. Choose a lower DPI or a smaller image explicitly."}
    }
    fun imagesToPdf(inputs:List<File>,dir:File,checkActive:()->Unit={},progress:(Int,Int)->Unit={_,_->}):File {
        require(inputs.isNotEmpty()) {"Choose at least one image"}
        return safeOutput(dir,".pdf") {out -> PDDocument(com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly()).use {doc ->
            inputs.forEachIndexed {index,file ->
                checkActive()
                val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeFile(file.path,bounds)
                require(bounds.outWidth>0 && bounds.outHeight>0){"Cannot read image ${index+1}"}
                val orientation=runCatching {android.media.ExifInterface(file.path).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,android.media.ExifInterface.ORIENTATION_NORMAL)}.getOrDefault(1)
                require(orientation in 0..8){"Image ${index+1} has unsupported orientation metadata"}
                val image=if(bounds.outMimeType=="image/jpeg") file.inputStream().use{JPEGFactory.createFromStream(doc,it)} else {
                    requireBitmapBudget(bounds.outWidth.toLong()*bounds.outHeight,"Image ${index+1}")
                    val bitmap=BitmapFactory.decodeFile(file.path) ?: error("Cannot decode image ${index+1}")
                    try {LosslessFactory.createFromImage(doc,bitmap)} finally {bitmap.recycle()}
                }
                val w=bounds.outWidth.toFloat();val h=bounds.outHeight.toFloat()
                val swap=orientation in 5..8
                val pageW=if(swap)h else w;val pageH=if(swap)w else h
                val scale=if(maxOf(pageW,pageH)>14400f)14400f/maxOf(pageW,pageH) else 1f
                val page=PDPage(PDRectangle(pageW*scale,pageH*scale));doc.addPage(page)
                // EXIF transforms apply at PDF placement, preserving encoded image pixels.
                val values=when(orientation){
                    2->floatArrayOf(-w,0f,0f,h,w,0f)
                    3->floatArrayOf(-w,0f,0f,-h,w,h)
                    4->floatArrayOf(w,0f,0f,-h,0f,h)
                    5->floatArrayOf(0f,-w,-h,0f,h,w)
                    6->floatArrayOf(0f,-w,h,0f,0f,w)
                    7->floatArrayOf(0f,w,h,0f,0f,0f)
                    8->floatArrayOf(0f,w,-h,0f,h,0f)
                    else->floatArrayOf(w,0f,0f,h,0f,0f)
                }.map{it*scale}
                PDPageContentStream(doc,page).use{it.drawImage(image,com.tom_roush.pdfbox.util.Matrix(values[0],values[1],values[2],values[3],values[4],values[5]))}
                progress(index+1,inputs.size)
            }
            checkActive();doc.save(out);checkActive()
        }}
    }
    fun pdfToPng(input:File,dir:File,dpi:Int=144,password:String="",checkActive:()->Unit={},progress:(Int,Int)->Unit={_,_->}):List<File> {
        require(dpi in 72..300){"Choose 72 to 300 DPI"}
        val outputs=mutableListOf<File>()
        require(password.isEmpty()){ "Password-protected PDFs cannot be rendered on all supported Android versions. Choose an unlocked copy." }
        try {android.os.ParcelFileDescriptor.open(input,android.os.ParcelFileDescriptor.MODE_READ_ONLY).use {descriptor ->
            android.graphics.pdf.PdfRenderer(descriptor).use {doc ->
            require(doc.pageCount>0){"PDF has no pages"}
            for(index in 0 until doc.pageCount) {
                checkActive();doc.openPage(index).use {page ->
                val width=kotlin.math.ceil(page.width*dpi/72.0).toInt().coerceAtLeast(1)
                val height=kotlin.math.ceil(page.height*dpi/72.0).toInt().coerceAtLeast(1)
                val pixels=width.toDouble()*height
                require(pixels>0 && pixels<=32_000_000){"Page ${index+1} is too large at $dpi DPI. Choose a lower DPI explicitly."}
                requireBitmapBudget(width.toLong()*height,"Page ${index+1}")
                val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)
                try {page.render(bitmap,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_PRINT);checkActive();outputs+=safeOutput(dir,".png"){f->f.outputStream().use {check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}}} finally {bitmap.recycle()}
                progress(index+1,doc.pageCount)
                }
            }
        }};checkActive();return outputs} catch(t:Throwable){outputs.forEach{it.delete()};throw t}
    }
    fun lockPdf(input:File,dir:File,password:String,checkActive:()->Unit={}):File {
        require(password.isNotEmpty()) {"Enter a password"}
        return safeOutput(dir,".pdf") {out -> PDDocument.load(input,com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly()).use {doc ->
            checkActive()
            val policy=StandardProtectionPolicy(password,password,AccessPermission()).apply {encryptionKeyLength=256;isPreferAES=true}
            doc.protect(policy);doc.save(out);checkActive()
        }}
    }
}
