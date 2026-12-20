package com.ghostsensei.drive.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** A file from Saved Messages, plus Ghost Drive's own folder/star/name/bookmarks/resume on top. */
@Entity(tableName = "items", indices = [Index("folderId"), Index("kind"), Index("date")])
data class ItemEntity(
    @PrimaryKey val messageId: Long,
    val date: Long,
    val kind: String,
    val tgName: String,
    val mime: String,
    val size: Long,
    val caption: String,
    val fileId: Int,
    val thumbFileId: Int?,
    val mini: ByteArray?,
    val width: Int,
    val height: Int,
    val duration: Int,
    val isForward: Boolean,
    val folderId: String? = null,
    val starred: Boolean = false,
    val customName: String? = null,
    val lastOpenedAt: Long = 0,
    val resumeMs: Long = 0,
    val bookmarksJson: String = "",
) {
    val name: String get() = customName ?: tgName

    override fun equals(other: Any?): Boolean =
        other is ItemEntity && other.messageId == messageId && other.date == date && other.tgName == tgName &&
            other.size == size && other.fileId == fileId && other.thumbFileId == thumbFileId &&
            other.folderId == folderId && other.starred == starred && other.customName == customName &&
            other.lastOpenedAt == lastOpenedAt && other.caption == caption &&
            other.resumeMs == resumeMs && other.bookmarksJson == bookmarksJson

    override fun hashCode(): Int = messageId.hashCode() * 31 + (folderId?.hashCode() ?: 0) + (if (starred) 1 else 0)
}

@Entity(tableName = "folders", indices = [Index("parentId")])
data class FolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val parentId: String?,
    val createdAt: Long,
    val starred: Boolean = false,
)

/** v2.3: a hidden low-quality copy of a video, linked to its original. */
@Entity(tableName = "renditions", indices = [Index("originalId")])
data class RenditionEntity(
    @PrimaryKey val messageId: Long,
    val originalId: Long,
    val height: Int,
    val width: Int = 0,
    val fileId: Int = 0,
    val size: Long = 0,
    val bitrate: Long = 0,
    val duration: Int = 0,
)

/** v2.5: real width/height/duration read from the file itself (documents only carry a thumbnail size). */
/** v2.9: one part of a split file (> Telegram's per-file limit). Part 1 is also the drive item; parts 2..N are hidden. */
@Entity(tableName = "parts", indices = [Index("groupId")])
data class PartEntity(
    @PrimaryKey val messageId: Long,
    val groupId: String,
    val idx: Int,
    val count: Int,
    val total: Long,
    val fileId: Int = 0,
    val size: Long = 0,
)

@Entity(tableName = "media_info")
data class MediaInfoEntity(
    @PrimaryKey val messageId: Long,
    val width: Int,
    val height: Int,
    val durationSec: Int,
    /** false = the probe could not read it (retried after a day) */
    val ok: Boolean,
    val probedAt: Long,
)

/** v2.9.8: files directly inside one folder (count + total size). */
data class FolderStat(val folderId: String?, val n: Int, val bytes: Long)

@Dao
interface DriveDao {
    // ---- media info (v2.5)
    @Query("SELECT * FROM media_info")
    suspend fun allMediaInfo(): List<MediaInfoEntity>

    @Upsert suspend fun upsertMediaInfo(m: MediaInfoEntity)

    // ---- split-file parts (v2.9)
    @Query("SELECT * FROM parts WHERE groupId = (SELECT groupId FROM parts WHERE messageId = :headId) ORDER BY idx")
    suspend fun partsOfHead(headId: Long): List<PartEntity>

    @Query("SELECT * FROM parts")
    suspend fun allParts(): List<PartEntity>

    @Query("SELECT messageId FROM parts WHERE idx = 1")
    fun splitHeadIds(): Flow<List<Long>>

    @Upsert suspend fun upsertParts(p: List<PartEntity>)

    @Query("DELETE FROM parts WHERE messageId IN (:ids)")
    suspend fun deleteParts(ids: List<Long>)

    @Query("DELETE FROM parts")
    suspend fun clearParts()

    // ---- renditions (v2.3)
    @Query("SELECT * FROM renditions WHERE originalId = :originalId ORDER BY height DESC")
    fun renditionsFlow(originalId: Long): Flow<List<RenditionEntity>>

    @Query("SELECT * FROM renditions WHERE originalId = :originalId ORDER BY height DESC")
    suspend fun renditionsOf(originalId: Long): List<RenditionEntity>

    @Query("SELECT * FROM renditions")
    suspend fun allRenditions(): List<RenditionEntity>

    @Query("SELECT * FROM renditions WHERE messageId = :id")
    suspend fun rendition(id: Long): RenditionEntity?

    @Upsert suspend fun upsertRendition(r: RenditionEntity)
    @Upsert suspend fun upsertRenditions(r: List<RenditionEntity>)

    @Query("DELETE FROM renditions WHERE messageId IN (:ids)")
    suspend fun deleteRenditions(ids: List<Long>)

    @Query("DELETE FROM renditions")
    suspend fun clearRenditions()


    @Query("SELECT * FROM folders WHERE parentId IS :parentId")
    fun foldersIn(parentId: String?): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders")
    fun allFoldersFlow(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders")
    suspend fun allFolders(): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE starred = 1 ORDER BY name COLLATE NOCASE")
    fun starredFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders WHERE name LIKE '%' || :q || '%' ORDER BY name COLLATE NOCASE LIMIT 200")
    fun searchFolders(q: String): Flow<List<FolderEntity>>

    @Upsert suspend fun upsertFolder(f: FolderEntity)
    @Upsert suspend fun upsertFolders(f: List<FolderEntity>)

    @Query("UPDATE folders SET name=:name WHERE id=:id")
    suspend fun setFolderName(id:String,name:String):Int
    @Query("UPDATE folders SET starred=:star WHERE id=:id")
    suspend fun setFolderStar(id:String,star:Boolean):Int
    @Query("UPDATE folders SET parentId=:parent WHERE id=:id")
    suspend fun setFolderParent(id:String,parent:String?):Int


    @Query("DELETE FROM folders WHERE id IN (:ids)")
    suspend fun deleteFolders(ids: List<String>)

    @Query("DELETE FROM folders")
    suspend fun clearFolders()

    // ---- items
    @Query("SELECT * FROM items WHERE folderId IS :folderId AND (:kind = '' OR kind = :kind) ORDER BY date DESC")
    fun itemsIn(folderId: String?, kind: String): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE folderId IS :folderId ORDER BY date DESC")
    suspend fun itemsInNow(folderId: String?): List<ItemEntity>

    @Query("SELECT * FROM items WHERE (:kind = '' OR kind = :kind) ORDER BY date DESC")
    fun allItems(kind: String): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE kind IN ('IMAGE','VIDEO') ORDER BY date DESC")
    fun media(): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE folderId IN (:folderIds)")
    suspend fun itemsInFolders(folderIds: List<String>): List<ItemEntity>

    @Query("SELECT * FROM items WHERE starred = 1 ORDER BY date DESC")
    fun starredItems(): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items ORDER BY MAX(lastOpenedAt, date) DESC LIMIT 60")
    fun recentItems(): Flow<List<ItemEntity>>

    /** v2.9.29: every item, newest first. Home "Recent" under a kind chip filters this list (the 60 above cap all kinds). */
    @Query("SELECT * FROM items ORDER BY MAX(lastOpenedAt, date) DESC")
    fun recentItemsAll(): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE COALESCE(customName, tgName) LIKE '%' || :q || '%' OR caption LIKE '%' || :q || '%' ORDER BY date DESC LIMIT 300")
    fun searchItems(q: String): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE messageId = :id")
    suspend fun item(id: Long): ItemEntity?

    @Query("SELECT * FROM items")
    suspend fun allItemsNow(): List<ItemEntity>

    @Query("SELECT messageId FROM items")
    suspend fun allIds(): List<Long>

    @Query("SELECT COALESCE(customName, tgName) FROM items WHERE folderId IS :folderId UNION SELECT name FROM folders WHERE parentId IS :folderId")
    suspend fun namesIn(folderId: String?): List<String>

    @Query("SELECT COALESCE(SUM(size), 0) FROM items")
    fun usedBytes(): Flow<Long>

    // v2.9.8: item count + size per folder (folder cards)
    @Query("SELECT folderId AS folderId, COUNT(*) AS n, COALESCE(SUM(size), 0) AS bytes FROM items WHERE folderId IS NOT NULL GROUP BY folderId")
    fun folderStats(): Flow<List<FolderStat>>

    @Query("SELECT COUNT(*) FROM items")
    fun itemCount(): Flow<Int>

    @Upsert suspend fun upsertItem(i: ItemEntity)
    @Upsert suspend fun upsertItems(i: List<ItemEntity>)

    /** Metadata-only local actions must not write an old UI snapshot's transport fields back. */
    @Query("UPDATE items SET folderId=:folder WHERE messageId=:id")
    suspend fun setItemFolder(id:Long,folder:String?):Int
    @Query("UPDATE items SET starred=:star WHERE messageId=:id")
    suspend fun setItemStar(id:Long,star:Boolean):Int
    @Query("UPDATE items SET customName=:name WHERE messageId=:id")
    suspend fun setItemName(id:Long,name:String?):Int
    @Query("UPDATE items SET lastOpenedAt=:time WHERE messageId=:id")
    suspend fun setItemOpened(id:Long,time:Long):Int
    @Query("UPDATE items SET resumeMs=:position WHERE messageId=:id")
    suspend fun setItemResume(id:Long,position:Long):Int
    @Query("UPDATE items SET bookmarksJson=:bookmarks WHERE messageId=:id")
    suspend fun setItemBookmarks(id:Long,bookmarks:String):Int


    /** A remote folder tree cannot replace a folder changed while its index was downloading. */
    @Transaction
    suspend fun replaceRemoteFoldersIfUnchanged(before:List<FolderEntity>,incoming:List<FolderEntity>):Boolean {
        val current=allFolders()
        if(current.associateBy{it.id}!=before.associateBy{it.id})return false
        val ids=incoming.map{it.id}.toHashSet()
        val removed=current.map{it.id}.filter{it !in ids}
        if(removed.isNotEmpty())deleteFolders(removed)
        upsertFolders(incoming)
        return true
    }

    /** Transport refresh preserves the current local metadata in one transaction. A row present
     * at sync start but deleted before its batch arrives must not be resurrected. */
    @Transaction
    suspend fun mergeTransportBatch(incoming:List<ItemEntity>, existedAtStart:List<Long>) {
        val known=existedAtStart.toHashSet()
        for(transport in incoming) {
            val current=item(transport.messageId)
            if(current==null && transport.messageId in known)continue
            upsertItem(if(current==null)transport else transport.copy(
                folderId=current.folderId,starred=current.starred,customName=current.customName,
                lastOpenedAt=current.lastOpenedAt,resumeMs=current.resumeMs,bookmarksJson=current.bookmarksJson))
        }
    }

    /** Remote metadata must not overwrite a row changed since its snapshot.
     * Never inserts a missing row and never rewrites transport fields. Does not resolve remote-version or folder-tree conflicts. */
    @Query("""UPDATE items SET folderId=:folder, starred=:star, customName=:name,
        resumeMs=:resume, bookmarksJson=:bookmarks
        WHERE messageId=:id AND folderId IS :oldFolder AND starred=:oldStar
        AND customName IS :oldName AND resumeMs=:oldResume AND bookmarksJson=:oldBookmarks""")
    suspend fun compareRemoteMetadata(id:Long, oldFolder:String?, oldStar:Boolean, oldName:String?,
        oldResume:Long, oldBookmarks:String, folder:String?, star:Boolean, name:String?,
        resume:Long, bookmarks:String):Int

    @Query("DELETE FROM items WHERE messageId IN (:ids)")
    suspend fun deleteItems(ids: List<Long>)

    @Query("DELETE FROM items")
    suspend fun clearItems()

    @Transaction
    suspend fun deleteItemsBatched(ids: List<Long>) {
        ids.chunked(500).forEach { deleteItems(it) }
    }
}

@Database(entities = [ItemEntity::class, FolderEntity::class, RenditionEntity::class, MediaInfoEntity::class, PartEntity::class], version = 6, exportSchema = false)
abstract class DriveDb : RoomDatabase() {
    abstract fun dao(): DriveDao

    companion object {
        /** v2.2 -> v2.3: only a new table, so the local cache is kept (no re-sync after the update). */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `renditions` (`messageId` INTEGER NOT NULL, `originalId` INTEGER NOT NULL, " +
                        "`height` INTEGER NOT NULL, `width` INTEGER NOT NULL, `fileId` INTEGER NOT NULL, `size` INTEGER NOT NULL, " +
                        "`bitrate` INTEGER NOT NULL, `duration` INTEGER NOT NULL, PRIMARY KEY(`messageId`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_renditions_originalId` ON `renditions` (`originalId`)")
            }
        }

        /** v2.4 -> v2.5: only a new table (media facts for Ghost AI), the local cache is kept. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `media_info` (`messageId` INTEGER NOT NULL, `width` INTEGER NOT NULL, `height` INTEGER NOT NULL, " +
                        "`durationSec` INTEGER NOT NULL, `ok` INTEGER NOT NULL, `probedAt` INTEGER NOT NULL, PRIMARY KEY(`messageId`))"
                )
            }
        }

        /** v2.8 -> v2.9: only a new table (split-file parts), the local cache is kept. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `parts` (`messageId` INTEGER NOT NULL, `groupId` TEXT NOT NULL, `idx` INTEGER NOT NULL, " +
                        "`count` INTEGER NOT NULL, `total` INTEGER NOT NULL, `fileId` INTEGER NOT NULL, `size` INTEGER NOT NULL, PRIMARY KEY(`messageId`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_parts_groupId` ON `parts` (`groupId`)")
            }
        }

        fun create(context: Context, name: String = "ghostdrive.db"): DriveDb =
            Room.databaseBuilder(context, DriveDb::class.java, name)
                .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .fallbackToDestructiveMigration()
                .build()
    }
}
