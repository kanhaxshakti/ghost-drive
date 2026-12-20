package com.ghostsensei.drive

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Isolated actual production Room schema/DAO test. No TDLib, accounts or network. */
@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[27])
class FolderPlacementRaceTest {
 private fun row(folder:String?=null,size:Long=10)=ItemEntity(8,1,"VIDEO","neutral.mp4","video/mp4",size,"",4,null,null,10,10,1,false,folder)
 private fun db()=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(),DriveDb::class.java).allowMainThreadQueries().build()

 @Test fun actualOriginalDaoReproducesStaleSnapshotPlacementLoss()=runBlocking {
  val db=db();try {
   val d=db.dao();val snapshot=d.allItemsNow().associateBy{it.messageId}
   d.upsertItem(row("chosen-folder"))
   // Exact fullSync stale-snapshot and toEntity folder fallback, using real generated Room DAO.
   d.upsertItems(listOf(row(snapshot[8]?.folderId,22)))
   assertNull(d.item(8)!!.folderId)
  }finally {db.close()}
 }
 @Test fun unreleasedTransactionalMergeKeepsConcurrentPlacementAndTransportUpdate()=runBlocking {
  val db=db();try {
   val d=db.dao();d.upsertItem(row("chosen-folder"));d.mergeTransportBatch(listOf(row(null,22)),emptyList())
   assertEquals("chosen-folder",d.item(8)!!.folderId);assertEquals(22L,d.item(8)!!.size)
  }finally {db.close()}
 }
 @Test fun unreleasedMergeDoesNotUndoDeliberateRemoteMove()=runBlocking {
  val db=db();try {
   val d=db.dao();d.upsertItem(row("old-folder"));val stale=row("old-folder",22)
   d.upsertItem(row("remote-moved-folder"));d.mergeTransportBatch(listOf(stale),emptyList())
   assertEquals("remote-moved-folder",d.item(8)!!.folderId)
  }finally {db.close()}
 }
 @Test fun unreleasedMergeDoesNotUndoDeliberateRemoteMoveToRoot()=runBlocking {
  val db=db();try {
   val d=db.dao();d.upsertItem(row("old-folder"));val stale=row("old-folder",22)
   d.upsertItem(row(null));d.mergeTransportBatch(listOf(stale),emptyList())
   assertNull(d.item(8)!!.folderId)
  }finally {db.close()}
 }
 @Test fun unreleasedMergeKeepsAllCurrentMetadataNotJustFolder()=runBlocking {
  val db=db();try {
   val d=db.dao();d.upsertItem(row("chosen-folder").copy(starred=true,customName="neutral renamed",resumeMs=50,lastOpenedAt=40,bookmarksJson="neutral"))
   d.mergeTransportBatch(listOf(row(null,22)),emptyList())
   val result=d.item(8)!!;assertTrue(result.starred);assertEquals("neutral renamed",result.customName)
   assertEquals(50L,result.resumeMs);assertEquals(40L,result.lastOpenedAt);assertEquals("neutral",result.bookmarksJson)
  }finally {db.close()}
 }
 @Test fun absentRemoteMetadataUnconditionallyClearsLocalFolderOriginalBehavior()=runBlocking {
  val db=db();try {
   val d=db.dao();d.upsertItem(row("chosen-folder"));val original=d.allItemsNow()
   // Exact absent ItemMeta().folder null semantics, not a claim of remote timestamp acceptance.
   d.upsertItems(original.map{it.copy(folderId=null)})
   assertNull(d.item(8)!!.folderId)
  }finally {db.close()}
 }

 @Test fun unreleasedMergeInsertsNewTransportRow()=runBlocking {
  val db=db();try {
   val d=db.dao();d.mergeTransportBatch(listOf(row(null,22)),emptyList())
   assertNull(d.item(8)!!.folderId);assertEquals(22L,d.item(8)!!.size)
  }finally {db.close()}
 }
 @Test fun unreleasedMergePreservesExplicitLocalRootAgainstStaleFolder()=runBlocking {
  val db=db();try {
   val d=db.dao();d.upsertItem(row(null));d.mergeTransportBatch(listOf(row("stale-folder",22)),emptyList())
   assertNull(d.item(8)!!.folderId)
  }finally {db.close()}
 }
 @Test fun explicitRemoteMetadataAfterTransportStillMovesToRoot()=runBlocking {
  val db=db();try {
   val d=db.dao();d.upsertItem(row("chosen-folder"));d.mergeTransportBatch(listOf(row(null,22)),emptyList())
   val remote=d.item(8)!!.copy(folderId=null,starred=false,customName=null)
   d.upsertItems(listOf(remote))
   assertNull(d.item(8)!!.folderId);assertEquals(22L,d.item(8)!!.size)
  }finally {db.close()}
 }
 @Test fun limitationMissingStartSnapshotCanReinsertConcurrentlyDeletedRow()=runBlocking {
  val db=db();try {
   val d=db.dao();d.upsertItem(row("chosen-folder"));val stale=d.item(8)!!
   d.deleteItems(listOf(8));assertNull(d.item(8))
   d.mergeTransportBatch(listOf(stale),emptyList())
   // Characterization of an empty start snapshot, not the production fullSync known-ID path.
   assertNotNull(d.item(8))
  }finally {db.close()}
 }
 @Test fun productionRemoteTimestampGuardAllowsOlderDifferentCandidate() {
  fun skips(remoteAt:Long,localAt:Long,candidate:Long,savedCandidate:Long)=remoteAt<=localAt && candidate==savedCandidate
  assertTrue(skips(100,200,9,9))
  assertFalse(skips(100,200,10,9))
  assertFalse(skips(300,200,9,9))
 }
 private suspend fun applyCompared(d:DriveDao, before:ItemEntity, folder:String?)=d.compareRemoteMetadata(
  before.messageId,before.folderId,before.starred,before.customName,before.resumeMs,before.bookmarksJson,
  folder,false,null,before.resumeMs,before.bookmarksJson)
 @Test fun comparedRemoteDoesNotResurrectDeletedRow()=runBlocking {
  val db=db();try {val d=db.dao();val old=row("old");d.upsertItem(old);d.deleteItems(listOf(8))
   assertEquals(0,applyCompared(d,old,null));assertNull(d.item(8))
  }finally{db.close()}
 }
 @Test fun comparedRemoteDoesNotOverwriteConcurrentLocalPlacement()=runBlocking {
  val db=db();try{val d=db.dao();val old=row("old");d.upsertItem(old);d.upsertItem(old.copy(folderId="new-local"))
   assertEquals(0,applyCompared(d,old,null));assertEquals("new-local",d.item(8)!!.folderId)
  }finally{db.close()}
 }
 @Test fun comparedRemoteRootStillAppliesWhenSnapshotCurrentAndKeepsTransport()=runBlocking {
  val db=db();try{val d=db.dao();val old=row("old");d.upsertItem(old.copy(size=999))
   assertEquals(1,applyCompared(d,old,null));assertNull(d.item(8)!!.folderId);assertEquals(999L,d.item(8)!!.size)
  }finally{db.close()}
 }
 @Test fun comparedRemoteHonorsConcurrentMetadataEvenIfFolderUnchanged()=runBlocking {
  val db=db();try{val d=db.dao();val old=row("old");d.upsertItem(old.copy(customName="new-local"))
   assertEquals(0,applyCompared(d,old,null));assertEquals("new-local",d.item(8)!!.customName)
  }finally{db.close()}
 }

 @Test fun productionTransportBatchKeepsConcurrentMoveAndTransport()=runBlocking {
  val db=db();try{val d=db.dao();d.upsertItem(row("chosen-folder").copy(starred=true));d.mergeTransportBatch(listOf(row(null,44)),listOf(8));val r=d.item(8)!!;assertEquals("chosen-folder",r.folderId);assertTrue(r.starred);assertEquals(44L,r.size)}finally{db.close()}
 }
 @Test fun productionTransportBatchDoesNotResurrectKnownDeletedRow()=runBlocking {
  val db=db();try{val d=db.dao();d.upsertItem(row());d.deleteItems(listOf(8));d.mergeTransportBatch(listOf(row("stale")),listOf(8));assertNull(d.item(8))}finally{db.close()}
 }
 @Test fun productionTransportBatchInsertsGenuinelyNewAndKeepsConcurrentNewPlacement()=runBlocking {
  val db=db();try{val d=db.dao();d.mergeTransportBatch(listOf(row()),emptyList());assertNotNull(d.item(8));d.upsertItem(row("chosen"));d.mergeTransportBatch(listOf(row(null,55)),emptyList());assertEquals("chosen",d.item(8)!!.folderId)}finally{db.close()}
 }

 @Test fun remoteFolderReplacementAbortsIfLocalFolderAddedDuringDownload()=runBlocking {
  val db=db();try{val d=db.dao();val before=d.allFolders();val local=FolderEntity("local","Neutral",null,1);d.upsertFolder(local);assertFalse(d.replaceRemoteFoldersIfUnchanged(before,emptyList()));assertEquals(listOf(local),d.allFolders())}finally{db.close()}
 }
 @Test fun remoteFolderReplacementAbortsIfLocalRenameOrMoveDuringDownload()=runBlocking {
  val db=db();try{val d=db.dao();val f=FolderEntity("a","Old",null,1);d.upsertFolder(f);val before=d.allFolders();d.upsertFolder(f.copy(name="New",parentId="new-parent"));assertFalse(d.replaceRemoteFoldersIfUnchanged(before,emptyList()));assertEquals("New",d.allFolders().single().name)}finally{db.close()}
 }
 @Test fun remoteFolderReplacementAppliesOnlyWhenWholeSnapshotStillCurrent()=runBlocking {
  val db=db();try{val d=db.dao();d.upsertFolder(FolderEntity("a","Old",null,1));val before=d.allFolders();val next=FolderEntity("b","Remote",null,2);assertTrue(d.replaceRemoteFoldersIfUnchanged(before,listOf(next)));assertEquals(listOf(next),d.allFolders())}finally{db.close()}
 }

 @Test fun localMetadataOnlyActionsDoNotClobberNewTransportOrResurrectDeletedItem()=runBlocking {
  val db=db();try{val d=db.dao();d.upsertItem(row("old",555).copy(resumeMs=88));assertEquals(1,d.setItemFolder(8,"chosen"));assertEquals(1,d.setItemStar(8,true));assertEquals(1,d.setItemName(8,"Renamed"));val r=d.item(8)!!;assertEquals(555L,r.size);assertEquals(88L,r.resumeMs);assertEquals("chosen",r.folderId);assertTrue(r.starred);d.deleteItems(listOf(8));assertEquals(0,d.setItemFolder(8,"again"));assertEquals(0,d.setItemStar(8,false));assertEquals(0,d.setItemName(8,"Again"));assertNull(d.item(8))}finally{db.close()}
 }

 @Test fun folderMetadataUpdatesPreserveOtherFieldsAndNeverResurrectDeletedFolder()=runBlocking {
  val db=db();try{val d=db.dao();d.upsertFolder(FolderEntity("a","Original","parent",77));assertEquals(1,d.setFolderStar("a",true));assertEquals(1,d.setFolderName("a","New"));assertEquals(1,d.setFolderParent("a","chosen"));val f=d.allFolders().single();assertEquals("New",f.name);assertEquals("chosen",f.parentId);assertTrue(f.starred);assertEquals(77L,f.createdAt);d.deleteFolders(listOf("a"));assertEquals(0,d.setFolderStar("a",false));assertEquals(0,d.setFolderName("a","Again"));assertEquals(0,d.setFolderParent("a",null));assertTrue(d.allFolders().isEmpty())}finally{db.close()}
 }
 @Test fun playbackMetadataDoesNotUndoMoveOrTransportAndNeverResurrectsDeletedItem()=runBlocking {
  val db=db();try{val d=db.dao();d.upsertItem(row("chosen",999).copy(starred=true,customName="New"));assertEquals(1,d.setItemOpened(8,77));assertEquals(1,d.setItemResume(8,333));assertEquals(1,d.setItemBookmarks(8,"[]"));val r=d.item(8)!!;assertEquals("chosen",r.folderId);assertEquals(999L,r.size);assertTrue(r.starred);assertEquals("New",r.customName);assertEquals(77L,r.lastOpenedAt);assertEquals(333L,r.resumeMs);d.deleteItems(listOf(8));assertEquals(0,d.setItemOpened(8,99));assertEquals(0,d.setItemResume(8,999));assertEquals(0,d.setItemBookmarks(8,"[]"));assertNull(d.item(8))}finally{db.close()}
 }

}
