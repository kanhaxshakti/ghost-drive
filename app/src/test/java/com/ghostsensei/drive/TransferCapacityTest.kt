package com.ghostsensei.drive

import com.ghostsensei.drive.work.*
import org.junit.Assert.*
import org.junit.Test

class TransferCapacityTest {
 private val g = 1024 * TransferCapacity.MIB
 private fun s(total:Long=8*g, available:Long=4*g, heap:Long=256*TransferCapacity.MIB, disk:Long=100*g, low:Boolean=false)=TransferCapacity.Snapshot(total,available,low,heap,disk)
 @Test fun smallerAndLargerPhonesDiffer() {assertEquals(1,TransferCapacity.slots(s(total=2*g)));assertEquals(4,TransferCapacity.slots(s()));assertEquals(6,TransferCapacity.slots(s(total=12*g)))}
 @Test fun notFixedTwo() {assertTrue(TransferCapacity.slots(s())>2)}
 @Test fun lowMemoryDropsToOne() {assertEquals(1,TransferCapacity.slots(s(low=true)))}
 @Test fun availableMemoryLimitsBigPhone() {assertEquals(1,TransferCapacity.slots(s(available=200*TransferCapacity.MIB)))}
 @Test fun heapPressureLimitsBigPhone() {assertEquals(1,TransferCapacity.slots(s(heap=12*TransferCapacity.MIB)))}
 @Test fun noMoreThanSafetyCeiling() {assertEquals(8,TransferCapacity.slots(s(total=100*g,available=100*g,heap=100*g)))}
 @Test fun unknownHasReservation() {assertTrue(TransferCapacity.reservation(0)>0)}
 @Test fun overflowNeverBecomesNegative() {assertEquals(Long.MAX_VALUE,TransferCapacity.reservation(Long.MAX_VALUE));assertFalse(TransferCapacity.fits(s(),0,Long.MAX_VALUE))}
 @Test fun diskSpaceCannotBeDoubleBooked() {val a=TransferAdmissionState();val x=Any();val y=Any();a.enqueue(x);a.enqueue(y);val snap=s(disk=3*g);assertTrue(a.admit(x,2*g,snap));assertFalse(a.admit(y,2*g,snap));a.remove(x);assertTrue(a.admit(y,2*g,snap))}
 @Test fun fourCanRunTogetherOnCapablePhone() {val a=TransferAdmissionState();val tokens=List(5){Any()};tokens.forEach(a::enqueue);tokens.take(4).forEach{assertTrue(a.admit(it,g,s()))};assertFalse(a.admit(tokens[4],g,s()))}
 @Test fun cancellationOfQueuedJobUnblocksNext() {val a=TransferAdmissionState();val x=Any();val y=Any();a.enqueue(x);a.enqueue(y);a.remove(x);assertTrue(a.admit(y,g,s()))}
 @Test fun cancelOneDoesNotReleaseOtherReservation() {val a=TransferAdmissionState();val x=Any();val y=Any();val z=Any();listOf(x,y,z).forEach(a::enqueue);assertTrue(a.admit(x,g,s()));assertTrue(a.admit(y,g,s()));a.remove(x);assertEquals(1,a.activeCount);assertFalse(a.admit(z,99*g,s()))}
 @Test fun pressureStopsNewAdmissionsWithoutCancelingActive() {val a=TransferAdmissionState();val x=Any();val y=Any();listOf(x,y).forEach(a::enqueue);assertTrue(a.admit(x,g,s()));assertFalse(a.admit(y,g,s(low=true)));assertEquals(1,a.activeCount)}
 @Test fun repeatedCleanupDoesNotCreateSlots() {val a=TransferAdmissionState();val x=Any();a.enqueue(x);assertTrue(a.admit(x,g,s()));a.remove(x);a.remove(x);assertEquals(0,a.activeCount)}
 @Test fun splitReservesDestinationPlusLargestPart() {assertEquals(8*g+64*TransferCapacity.MIB,TransferCapacity.downloadReservation(6*g,2*g));assertTrue(TransferCapacity.downloadReservation(6*g,2*g)<TransferCapacity.reservation(6*g))}
 @Test fun alreadyLocalReservesOnlyNewDestination() {assertEquals(6*g+64*TransferCapacity.MIB,TransferCapacity.downloadReservation(6*g,null,true))}
 @Test fun offlineSplitIncludesJoinedCopyBeforeDurableCopy() {assertEquals(14*g+64*TransferCapacity.MIB,TransferCapacity.downloadReservation(6*g,2*g,joinsBeforeCopy=true))}
 @Test fun splitOverflowFailsClosed() {assertEquals(Long.MAX_VALUE,TransferCapacity.downloadReservation(Long.MAX_VALUE,g))}
 @Test fun unknownDownloadStillReserves() {assertTrue(TransferCapacity.downloadReservation(0,null)>0)}
 @Test fun successMustMatchChatAndTemporaryMessage() {assertTrue(TransferSendCorrelation.matches(100,-10,100,-10));assertFalse(TransferSendCorrelation.matches(100,-10,200,-10));assertFalse(TransferSendCorrelation.matches(100,-10,100,-20));assertFalse(TransferSendCorrelation.matches(100,0,100,0))}
}
