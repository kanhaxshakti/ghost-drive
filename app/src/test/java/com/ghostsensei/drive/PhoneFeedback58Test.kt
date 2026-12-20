package com.ghostsensei.drive

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.edit.ai.*
import com.ghostsensei.drive.edit.photo.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneFeedback58Test {
    @Test fun removedAiApplyRefusesWithoutChangingInput() = runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val src=Bitmap.createBitmap(32,32,Bitmap.Config.ARGB_8888).apply {eraseColor(Color.RED)}
        val pixels=IntArray(1024);src.getPixels(pixels,0,32,0,0,32,32)
        var progressCalls=0
        try {AiPhotoOps.apply(ctx,src,"EXPAND_16_9",null){progressCalls++};fail("Removed AI operation must refuse")}
        catch(expected:IllegalStateException){assertEquals(PhotoModelPolicy.message,expected.message)}
        val after=IntArray(1024);src.getPixels(after,0,32,0,0,32,32)
        assertArrayEquals(pixels,after);assertEquals(0,progressCalls);src.recycle()
    }
    @Test fun allThemeForegroundsRemainReadableWithUserAccents() {
        for(theme in com.ghostsensei.drive.ui.v3.ThemeCatalogV3.ALL) {
            val original=com.ghostsensei.drive.ui.v3.ThemeV3Engine.scheme(theme,false)
            for(accent in listOf(0xFF00FF00L,0xFFFFFF00L,0xFF000000L)) {
                val result=com.ghostsensei.drive.ui.theme.ThemeColors.readableScheme(
                    com.ghostsensei.drive.ui.theme.ThemeColors.withUserAccent(original,theme.dark,accent))
                assertEquals(original.background,result.background)
                assertEquals(original.surface,result.surface)
                assertTrue(com.ghostsensei.drive.ui.theme.ThemeColors.contrast(result.onPrimary,result.primary)>=4.5f)
                assertTrue(com.ghostsensei.drive.ui.theme.ThemeColors.contrast(result.onSurface,result.surface)>=4.5f)
            }
        }
    }
    @Test fun shortcutRequestReportsUnsupportedWithoutSuccess() {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val manager=ctx.getSystemService(android.content.pm.ShortcutManager::class.java)
        org.robolectric.Shadows.shadowOf(manager).setIsRequestPinShortcutSupported(false)
        val status=com.ghostsensei.drive.ui.settings.pinCustomShortcut(ctx,"My Drive",null)
        assertTrue(status.contains("does not support"))
        assertFalse(status.contains("added"))
    }
    @Test fun customAiExpansionRefusesBeforeModelOrProgress() = runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val src=Bitmap.createBitmap(100,80,Bitmap.Config.ARGB_8888).apply{eraseColor(Color.RED)}
        val g=ExpandGeometry(-0.5f,-0.4f,1.5f,1.2f,0.25f,0.2f,0.5f)
        var progressCalls=0
        try {AiPhotoOps.expandCustom(ctx,src,g){progressCalls++};fail("Custom AI route must refuse")}
        catch(expected:IllegalStateException){assertEquals(PhotoModelPolicy.message,expected.message)}
        assertEquals(Color.RED,src.getPixel(50,40));assertEquals(0,progressCalls)
        val moved=g.moved(0.2f,-0.1f);assertEquals(0.45f,moved.photoX,0.0001f)
        val zoom=g.zoomed(1.5f,0f,0f);assertEquals(0.75f,zoom.photoScale,0.0001f)
        src.recycle()
    }
    @Test fun exportKeepsFullEditedDimensionsAndAlpha() = runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        // Robolectric defaults system memory to zero; this is a synthetic ample-memory device.
        val am=ctx.getSystemService(android.app.ActivityManager::class.java)
        org.robolectric.Shadows.shadowOf(am).setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply {
            availMem=2L*1024*1024*1024;threshold=64L*1024*1024;lowMemory=false
        })
        val source=File(ctx.cacheDir,"synthetic_alpha.png")
        val b=Bitmap.createBitmap(2400,1800,Bitmap.Config.ARGB_8888)
        b.setPixel(1200,900,Color.RED)
        source.outputStream().use { b.compress(Bitmap.CompressFormat.PNG,100,it) }
        val out=renderForSave(ctx,PhotoSource.Phone(Uri.fromFile(source),source.name),source,
            PhotoEditState(),null,null,null) { _,_-> }
        val decoded=android.graphics.BitmapFactory.decodeFile(out.path)
        assertEquals(2400,decoded.width); assertEquals(1800,decoded.height)
        assertTrue(out.extension=="png"); assertEquals(0,Color.alpha(decoded.getPixel(0,0)))
        assertTrue(source.exists()); assertNotEquals(source.absolutePath,out.absolutePath)
    }
}
