package com.ghostsensei.drive

import com.ghostsensei.drive.ui.SheetActionGate
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class SheetActionGate120Test {
 @Test fun hideCompletesBeforeOneAction() = runBlocking {
  val gate=SheetActionGate();val events=mutableListOf<String>()
  assertTrue(gate.run({events.add("hidden")},{events.add("action")}))
  assertFalse(gate.run({events.add("second hide")},{events.add("second action")}))
  assertEquals(listOf("hidden","action"),events)
 }
 @Test fun simultaneousTapDoesNotDoubleRun() = runBlocking {
  val gate=SheetActionGate();val hiding=CompletableDeferred<Unit>();val release=CompletableDeferred<Unit>();var actions=0
  val first=launch(start=CoroutineStart.UNDISPATCHED){gate.run({hiding.complete(Unit);release.await()},{actions++})}
  hiding.await();assertFalse(gate.run({},{actions++}));release.complete(Unit);first.join();assertEquals(1,actions)
 }
 @Test fun cancellationDoesNotRunActionAndCanRetry() = runBlocking {
  val gate=SheetActionGate();val hiding=CompletableDeferred<Unit>();var actions=0
  val first=launch(start=CoroutineStart.UNDISPATCHED){gate.run({hiding.complete(Unit);awaitCancellation()},{actions++})}
  hiding.await();first.cancelAndJoin();assertEquals(0,actions)
  assertTrue(gate.run({},{actions++}));assertEquals(1,actions)
 }
}
