package com.ghostsensei.drive
import com.ghostsensei.drive.viewer.PdfDiagnostics
import com.ghostsensei.drive.viewer.PdfRangeReader
import com.ghostsensei.drive.player.StreamDiagnostics
import com.ghostsensei.drive.player.FileStreamGateway
import org.junit.Assert.*
import org.junit.Test
class TransferDiagnosticsTest {
 @Test fun noExceptionMessagesOrIdentityLeaks() {
  val d=PdfDiagnostics { 100 }
  d.failure(PdfDiagnostics.Stage.FAILED, java.io.IOException("secret-path private-name account-id"))
  d.telegramFailure("private-filename", 400)
  val s=d.summary(); assertFalse(s.contains("secret"));assertFalse(s.contains("private"));assertFalse(s.contains("account"));assertTrue(s.contains("code=400"))
 }
 @Test fun duplicateEmptyPollsKeepOpeningStageAndBoundedLog() {
  val d=PdfDiagnostics { 100 };d.record(PdfDiagnostics.Stage.RENDERER_OPEN)
  repeat(10000) { d.record(PdfDiagnostics.Stage.RANGE_AVAILABLE,10,50,0) }
  assertTrue(d.summary().contains("RENDERER_OPEN"));assertEquals(3,d.summary().lines().size)
  repeat(10000) { d.record(PdfDiagnostics.Stage.RANGE_READ,it.toLong()) }
  assertTrue(d.summary().lines().size<=129)
 }
 @Test fun timeoutCapturesExactMissingRangeWithoutReturningZeros() {
  var now=0L; val d=PdfDiagnostics {now}
  val g=object:FileStreamGateway {
   override fun requestDownload(fileId:Int,offset:Long,force:Boolean,limit:Long) {}
   override fun availableFrom(fileId:Int,offset:Long)=0L
   override fun read(fileId:Int,offset:Long,count:Int):ByteArray=error("Unverified read")
   override fun size(fileId:Int)=1000L
   override fun isComplete(fileId:Int)=false
   override fun isDownloading(fileId:Int)=false
   override fun awaitChange(fileId:Int,timeoutMs:Long){now+=timeoutMs}
  }
  try { PdfRangeReader(g,1,1000,timeoutMs=300,clock={now},diagnostics=d).read(700,12,ByteArray(12));fail() } catch(_:java.io.IOException){}
  assertTrue(d.summary().contains("RANGE_TIMEOUT offset=700 count=12 verified=0"))
 }
 @Test fun streamDeltaExcludesUnrelatedIdsAndExistingCache() {
  var now=0L;val d=StreamDiagnostics {now}
  d.track(123456789,1000);d.progress(22,1000000);d.progress(123456789,1500);now=1000
  val s=d.summary();assertTrue(s.contains("TD_downloaded_delta_bytes=500"));assertFalse(s.contains("123456789"));assertFalse(s.contains("1000000"))
 }
 @Test fun requestAckAndFirstVerifiedAreDifferentAndCachedReadsLabeled() {
  var now=100L;val d=StreamDiagnostics {now};d.request(500,1000,true,false);now=120;d.requestReturned(20)
  d.available(0,1000,3);now=700;d.available(500,50,4);d.read(50,2)
  val s=d.summary();assertTrue(s.contains("first_verified_after_request_ms=600"));assertTrue(s.contains("last_request_ack_ms=20"));assertTrue(s.contains("reader_bytes=50 (includes cached bytes)"));assertTrue(s.contains("full_download_owner=false"))
 }
 @Test fun fullOwnerAndNumericErrorDoNotExposeServerText() {
  val d=StreamDiagnostics {0};d.request(0,0,false,true);d.error(429)
  assertTrue(d.summary().contains("full_download_owner=true"));assertTrue(d.summary().contains("last_TD_error_code=429"))
 }
}
