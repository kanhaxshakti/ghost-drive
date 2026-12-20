package com.ghostsensei.drive
import com.ghostsensei.drive.player.ActiveTransferProgress
import org.junit.Assert.*
import org.junit.Test
class ActiveTransferProgressTest {
 @Test fun freshAndAdvancingRequestsKeepGraceButFrozenRequestsExpire() {
  val p=ActiveTransferProgress();p.reset(100,0)
  assertTrue(p.progressing(100,2499));assertFalse(p.progressing(100,2500))
  assertTrue(p.progressing(200,2600));assertTrue(p.progressing(200,5099));assertFalse(p.progressing(200,5100))
 }
 @Test fun restartingResetsGraceAndDecreasingCounterDoesNotFakeProgress() {
  val p=ActiveTransferProgress();p.reset(500,0)
  assertFalse(p.progressing(100,3000));p.reset(100,3000)
  assertTrue(p.progressing(100,3001));assertFalse(p.progressing(100,5500))
 }
}
