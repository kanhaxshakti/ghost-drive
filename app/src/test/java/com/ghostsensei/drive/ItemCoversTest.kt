package com.ghostsensei.drive

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.ItemCovers
import java.io.File
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ItemCoversTest {
    private lateinit var context: Context
    private lateinit var input: File
    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "item_covers_v1").deleteRecursively()
        input = File(context.cacheDir, "neutral-cover.png")
        val bitmap = Bitmap.createBitmap(1600, 900, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xff245783.toInt())
        input.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
    }
    @Test fun persistsBoundedJpegAndRevisionChanges() {
        val before = ItemCovers.revision.value
        ItemCovers.put(context, "account-a", 42, input)
        assertTrue(ItemCovers.revision.value > before)
        val output = ItemCovers.get(context, "account-a", 42)!!
        assertTrue(output.canonicalPath.startsWith(context.filesDir.canonicalPath + File.separator))
        assertTrue(output.readBytes().take(2) == listOf(0xff.toByte(), 0xd8.toByte()))
        val bmp = BitmapFactory.decodeFile(output.path)
        assertTrue(maxOf(bmp.width, bmp.height) <= 1024)
        assertEquals(16f / 9f, bmp.width.toFloat() / bmp.height, 0.01f)
        bmp.recycle()
        assertEquals(output, ItemCovers.get(context, "account-a", 42))
    }
    @Test fun sameMessageInTwoAccountsNeverSharesCoverAndClearIsScoped() {
        ItemCovers.put(context, "account-a", 42, input)
        assertNull(ItemCovers.get(context, "account-b", 42))
        ItemCovers.put(context, "account-b", 42, input)
        assertNotEquals(ItemCovers.get(context, "account-a", 42), ItemCovers.get(context, "account-b", 42))
        ItemCovers.clear(context, "account-a", 42)
        assertNull(ItemCovers.get(context, "account-a", 42))
        assertNotNull(ItemCovers.get(context, "account-b", 42))
    }
    @Test fun arbitraryAccountTextCannotEscapePrivateRoot() {
        ItemCovers.put(context, "../../outside/account", 42, input)
        val output = ItemCovers.get(context, "../../outside/account", 42)!!
        val root = File(context.filesDir, "item_covers_v1").canonicalPath + File.separator
        assertTrue(output.canonicalPath.startsWith(root))
        assertEquals(64, output.parentFile!!.name.length)
        assertNull(ItemCovers.get(context, "outside/account", 42))
    }
    @Test fun invalidReplacementLeavesLastGoodCoverAndRevisionUntouched() {
        ItemCovers.put(context, "account-a", 42, input)
        val prior = ItemCovers.get(context, "account-a", 42)!!.readBytes()
        val rev = ItemCovers.revision.value
        val corrupt = File(context.cacheDir, "not-image.txt").apply { writeText("Neutral invalid image fixture") }
        assertTrue(runCatching { ItemCovers.put(context, "account-a", 42, corrupt) }.isFailure)
        assertArrayEquals(prior, ItemCovers.get(context, "account-a", 42)!!.readBytes())
        assertEquals(rev, ItemCovers.revision.value)
    }
    @Test fun rejectsOversizedInputAndMissingIdentity() {
        val oversized = File(context.cacheDir, "oversized-cover")
        java.io.RandomAccessFile(oversized, "rw").use { it.setLength(ItemCovers.MAX_INPUT_BYTES + 1) }
        assertTrue(runCatching { ItemCovers.put(context, "account-a", 42, oversized) }.isFailure)
        assertTrue(runCatching { ItemCovers.put(context, "", 42, input) }.isFailure)
        assertTrue(runCatching { ItemCovers.put(context, "account-a", 0, input) }.isFailure)
    }
    @Test fun interruptedAtomicWriteRestoresLastGoodBytes() {
        ItemCovers.put(context, "account-a", 42, input)
        val output = ItemCovers.get(context, "account-a", 42)!!
        val prior = output.readBytes()
        // Android AtomicFile's interrupted newer write must not replace committed bytes.
        File(output.path + ".new").writeText("Neutral interrupted write")
        assertArrayEquals(prior, ItemCovers.get(context, "account-a", 42)!!.readBytes())
    }
}
