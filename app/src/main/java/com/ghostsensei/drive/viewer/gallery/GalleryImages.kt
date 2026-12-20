package com.ghostsensei.drive.viewer.gallery

import android.app.Activity
import android.app.WallpaperManager
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileInputStream

/** Decoding, wallpaper and small helpers for the gallery viewer (no UI). */
object GalleryImages {
    /** Long side of the full photo in memory: sharp at 2.5x on a phone, ~20 MB at most per page. */
    const val FULL_MAX_SIDE = 2560

    /** Decodes a downloaded photo down-sampled to [maxSide], rotated by its EXIF orientation. Null if not an image. */
    fun decode(path: String, maxSide: Int = FULL_MAX_SIDE): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) null
        else {
            val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply {
                inSampleSize = GalleryMath.sampleSize(o.outWidth, o.outHeight, maxSide)
            })
            bmp?.let { rotateByExif(path, it) }
        }
    } catch (_: OutOfMemoryError) {
        // last resort: a much smaller copy instead of a crash
        runCatching {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, o)
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = GalleryMath.sampleSize(o.outWidth, o.outHeight, 1024) })
        }.getOrNull()
    } catch (_: Exception) { null }

    private fun rotateByExif(path: String, bmp: Bitmap): Bitmap {
        val deg = runCatching {
            when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        if (deg == 0f) return bmp
        return runCatching {
            val r = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
            if (r !== bmp) bmp.recycle()
            r
        }.getOrDefault(bmp)
    }

    /** Original pixel size of photos the viewer has downloaded (Details shows it when the index has none). */
    val originalSize = java.util.concurrent.ConcurrentHashMap<Long, Pair<Int, Int>>()

    /** Image size from the file header (for Details when the index has no width/height). */
    fun boundsOf(path: String): Pair<Int, Int>? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        if (o.outWidth > 0 && o.outHeight > 0) o.outWidth to o.outHeight else null
    }.getOrNull()

    const val WALL_HOME = WallpaperManager.FLAG_SYSTEM
    const val WALL_LOCK = WallpaperManager.FLAG_LOCK
    const val WALL_BOTH = WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK

    /** Downloads the full photo (or reuses it) and sets it as wallpaper. Needs android.permission.SET_WALLPAPER (normal). */
    suspend fun setWallpaper(context: Context, item: ItemEntity, which: Int): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val f = Graph.repo.downloadLocal(item, priority = 28) { _, _ -> }
            val wm = WallpaperManager.getInstance(context.applicationContext)
            if (!wm.isWallpaperSupported || !wm.isSetWallpaperAllowed) error("Wallpaper not allowed on this phone")
            FileInputStream(f).use { wm.setStream(it, null, true, which) }
            Unit
        }
    }

    /** "Photos / Trip / Goa" for a folder id (root = "My Drive"). Cycles are cut. */
    fun folderPath(folderId: String?, folders: List<FolderEntity>, root: String = "My Drive"): String {
        if (folderId == null) return root
        val byId = folders.associateBy { it.id }
        val parts = ArrayList<String>()
        var cur = byId[folderId]
        val seen = HashSet<String>()
        while (cur != null && seen.add(cur.id)) { parts += cur.name; cur = cur.parentId?.let { byId[it] } }
        if (parts.isEmpty()) return root
        return (listOf(root) + parts.asReversed()).joinToString(" / ")
    }

    fun findActivity(context: Context): Activity? {
        var c: Context? = context
        while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
        return null
    }
}
