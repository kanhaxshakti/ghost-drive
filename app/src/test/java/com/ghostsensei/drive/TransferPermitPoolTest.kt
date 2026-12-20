package com.ghostsensei.drive

import com.ghostsensei.drive.work.*
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.Assert.*

class TransferPermitPoolTest {
 private val g=1024*TransferCapacity.MIB
 private fun snap(low:Boolean=false)=TransferCapacity.Snapshot(8*g,4*g,low,256*TransferCapacity.MIB,100*g)
 @Test fun fourActualCoroutinesAdmittedNotFixedTwo()=runBlocking {
  val p=TransferPermitPool();val ready=CompletableDeferred<Unit>();val release=CompletableDeferred<Unit>();var n=0
  val jobs=List(4){launch {p.run(g,{snap()},{true}) {n++;if(n==4)ready.complete(Unit);release.await()}}}
  withTimeout(3000){ready.await()};assertEquals(4,n);release.complete(Unit);jobs.joinAll()
 }
 @Test fun canceledWaiterDoesNotRunAndPermitRecovers()=runBlocking {
  val p=TransferPermitPool();val entered=CompletableDeferred<Unit>();val release=CompletableDeferred<Unit>()
  val first=launch {p.run(g,{snap(true)},{true}) {entered.complete(Unit);release.await()}};entered.await()
  var ran=false;val second=launch {p.run(g,{snap(true)},{true}) {ran=true}};yield();second.cancelAndJoin();release.complete(Unit);first.join()
  p.run(g,{snap(true)},{true}) {assertFalse(ran)}
 }
 @Test fun exceptionReleasesOnlyOwnPermit()=runBlocking {
  val p=TransferPermitPool();try {p.run(g,{snap()},{true}) {throw IllegalStateException("neutral failure")}}catch(_:IllegalStateException){}
  withTimeout(1000){p.run(g,{snap(true)},{true}) {assertTrue(true)}}
 }
 @Test fun accountChangeWhileWaitingCannotStart()=runBlocking {
  val p=TransferPermitPool();val entered=CompletableDeferred<Unit>();val release=CompletableDeferred<Unit>();var valid=true;var ran=false
  val first=launch {p.run(g,{snap(true)},{true}) {entered.complete(Unit);release.await()}};entered.await()
  val second=async {runCatching {p.run(g,{snap(true)},{valid}) {ran=true}}};yield();valid=false;release.complete(Unit);first.join();assertTrue(withTimeout(3000){second.await()}.isFailure);assertFalse(ran)
 }
 @Test fun diskShortageFailsWithoutStarting()=runBlocking {
  val p=TransferPermitPool();var ran=false;val r=runCatching {p.run(100*g,{snap().copy(diskFree=g)},{true}) {ran=true}};assertTrue(r.exceptionOrNull() is java.io.IOException);assertFalse(ran)
 }
}
