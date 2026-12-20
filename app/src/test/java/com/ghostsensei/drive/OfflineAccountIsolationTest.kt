package com.ghostsensei.drive
import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.*
import java.io.File
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=Application::class)
class OfflineAccountIsolationTest {
 @Test fun oldPrefsMustNotReadOtherAccountsSameLengthMessage(){
  val c=ApplicationProvider.getApplicationContext<Context>()
  Accounts.setActive(c,"neutral-a");val a=Prefs(c);a.clearSession()
  val sa=File(c.cacheDir,"neutral-a-source").apply{writeText("AAA")}
  OfflineCopies(File(c.filesDir,a.offlineSessionDirName())).persist(42,sa,3)
  a.markPermanentDownload(42,7);a.markOfflineReady(42,3)
  Accounts.setActive(c,"neutral-b");val b=Prefs(c);b.clearSession()
  val sb=File(c.cacheDir,"neutral-b-source").apply{writeText("BBB")}
  OfflineCopies(File(c.filesDir,b.offlineSessionDirName())).persist(42,sb,3)
  b.markPermanentDownload(42,8);b.markOfflineReady(42,3)
  assertEquals("BBB",b.localOfflineFile(42)!!.readText())
  assertEquals("AAA",a.localOfflineFile(42)!!.readText())
 }
 @Test fun staleOwnerRemovalOnlyTouchesItsPinnedAccount(){
  val c=ApplicationProvider.getApplicationContext<Context>()
  Accounts.setActive(c,"remove-a");val a=Prefs(c);a.clearSession();val generation=a.offlineGeneration()
  val source=File(c.cacheDir,"neutral-remove-source").apply{writeText("AAA")}
  val copiesA=OfflineCopies(File(c.filesDir,a.offlineSessionDirName(generation)))
  copiesA.persist(43,source,3);a.markPermanentDownload(43,7);a.markOfflineReady(43,3)
  Accounts.setActive(c,"remove-b");val b=Prefs(c);b.clearSession()
  source.writeText("BBB");OfflineCopies(File(c.filesDir,b.offlineSessionDirName())).persist(43,source,3)
  b.markPermanentDownload(43,8);b.markOfflineReady(43,3)
  OfflineCopies(File(c.filesDir,a.offlineSessionDirName(generation))).remove(43)
  assertNull(a.localOfflineFile(43));assertEquals("BBB",b.localOfflineFile(43)!!.readText())
 }
 @Test fun lateCompletionCannotMarkOtherAccountsBytesReady(){
  val c=ApplicationProvider.getApplicationContext<Context>()
  Accounts.setActive(c,"complete-a");val a=Prefs(c);a.clearSession();val gen=a.offlineGeneration()
  a.markPermanentDownload(44,7)
  Accounts.setActive(c,"complete-b");val b=Prefs(c);b.clearSession()
  val source=File(c.cacheDir,"neutral-complete-source").apply{writeText("BBB")}
  OfflineCopies(File(c.filesDir,b.offlineSessionDirName())).persist(44,source,3)
  try {a.markOfflineReady(44,3,gen);fail("Account B bytes accepted by Account A prefs")}catch(_:IllegalStateException){}
  assertNull(a.localOfflineFile(44));assertFalse(a.isOffline(44))
 }

 @Test fun switchingDuringDurableCopyCannotChangeItsReadyNamespace(){
  val c=ApplicationProvider.getApplicationContext<Context>()
  Accounts.setActive(c,"during-a");val a=Prefs(c);a.clearSession();val gen=a.offlineGeneration()
  a.markPermanentDownload(45,7)
  val source=File(c.cacheDir,"neutral-during-source").apply{writeBytes(ByteArray(700000){65})}
  var checks=0
  val saved=OfflineCopies(File(c.filesDir,a.offlineSessionDirName(gen))).persist(45,source,source.length()){
   if(++checks==3)Accounts.setActive(c,"during-b")
  }
  a.markOfflineReady(45,saved.length(),gen)
  assertEquals(saved,a.localOfflineFile(45))
  val b=Prefs(c);assertNull(b.localOfflineFile(45));assertFalse(b.isOffline(45))
  assertFalse(File(c.filesDir,b.offlineSessionDirName()+"/45.bin").exists())
 }
 @Test fun coldAccountReadsRemainSeparateAfterSwitchBack(){
  val c=ApplicationProvider.getApplicationContext<Context>()
  for((id,bytes) in listOf("cold-a" to "AAA","cold-b" to "BBB")){
   Accounts.setActive(c,id);val p=Prefs(c);p.clearSession()
   val source=File(c.cacheDir,"neutral-cold-source").apply{writeText(bytes)}
   OfflineCopies(File(c.filesDir,p.offlineSessionDirName())).persist(46,source,3)
   p.markPermanentDownload(46,7);p.markOfflineReady(46,3)
  }
  Accounts.setActive(c,"cold-a");assertEquals("AAA",Prefs(c).localOfflineFile(46)!!.readText())
  Accounts.setActive(c,"cold-b");assertEquals("BBB",Prefs(c).localOfflineFile(46)!!.readText())
 }

}
