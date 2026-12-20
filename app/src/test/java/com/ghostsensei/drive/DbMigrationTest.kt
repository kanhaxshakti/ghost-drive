package com.ghostsensei.drive

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.DriveDb
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.data.MediaInfoEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v2.4 (db v4) → v2.5 (db v5): the cache (items, folders) survives, media_info is added. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DbMigrationTest {
    @Test fun v4ToV5KeepsCache() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "mig-test.db"
        ctx.deleteDatabase(name)
        // a v5 database with data, turned back into exactly the v4 layout
        var db = Room.databaseBuilder(ctx, DriveDb::class.java, name).allowMainThreadQueries().build()
        db.dao().upsertFolder(FolderEntity("f1", "Movies", null, 1))
        db.dao().upsertItem(ItemEntity(7, 1000, "VIDEO", "a.mp4", "video/mp4", 99, "", 1, null, null, 0, 0, 0, false, folderId = "f1", starred = true))
        db.close()
        SQLiteDatabase.openDatabase(ctx.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("DROP TABLE media_info")
            raw.execSQL("DROP TABLE parts")
            raw.version = 4
        }
        db = Room.databaseBuilder(ctx, DriveDb::class.java, name).addMigrations(DriveDb.MIGRATION_3_4, DriveDb.MIGRATION_4_5, DriveDb.MIGRATION_5_6).allowMainThreadQueries().build()
        val items = db.dao().allItemsNow()
        assertEquals(1, items.size)
        assertEquals("f1", items[0].folderId)
        assertEquals(true, items[0].starred)
        db.dao().upsertMediaInfo(MediaInfoEntity(7, 1920, 1080, 600, true, 5))
        assertEquals(600, db.dao().allMediaInfo().single().durationSec)
        db.close()
        ctx.deleteDatabase(name)
    }

    /** v2.8 (db v5) → v2.9 (db v6): cache kept, the parts table is added and works. */
    @Test fun v5ToV6KeepsCacheAndAddsParts() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "mig-test6.db"
        ctx.deleteDatabase(name)
        var db = Room.databaseBuilder(ctx, DriveDb::class.java, name).allowMainThreadQueries().build()
        db.dao().upsertItem(ItemEntity(7, 1000, "VIDEO", "a.mp4", "video/mp4", 99, "", 1, null, null, 0, 0, 0, false, starred = true))
        db.close()
        SQLiteDatabase.openDatabase(ctx.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("DROP TABLE parts")
            raw.version = 5
        }
        db = Room.databaseBuilder(ctx, DriveDb::class.java, name).addMigrations(DriveDb.MIGRATION_3_4, DriveDb.MIGRATION_4_5, DriveDb.MIGRATION_5_6).allowMainThreadQueries().build()
        assertEquals(1, db.dao().allItemsNow().size)
        db.dao().upsertParts(listOf(
            com.ghostsensei.drive.data.PartEntity(30, "g1", 3, 3, 500, 3, 100),
            com.ghostsensei.drive.data.PartEntity(10, "g1", 1, 3, 500, 1, 200),
            com.ghostsensei.drive.data.PartEntity(20, "g1", 2, 3, 500, 2, 200),
            com.ghostsensei.drive.data.PartEntity(99, "g2", 1, 2, 50, 9, 25),
        ))
        assertEquals(listOf(10L, 20L, 30L), db.dao().partsOfHead(10).map { it.messageId })
        assertEquals(emptyList<Long>(), db.dao().partsOfHead(7).map { it.messageId })
        db.close()
        ctx.deleteDatabase(name)
    }
}
