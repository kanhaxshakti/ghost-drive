package com.ghostsensei.drive
import com.ghostsensei.drive.player.external.ExternalSavePolicy as P
import org.junit.Test
import org.junit.Assert.*
class ExternalSavePolicyTest {
 @Test fun matchingDestinationAllowed() { assertTrue(P.matches("a","a",true,true)) }
 @Test fun absentOrBlankCapturedAccountRejected() {
  assertFalse(P.matches(null,"a",true)); assertFalse(P.matches("","a",true)); assertFalse(P.matches(" "," ",true))
 }
 @Test fun accountSwitchBeforePickerConfirmationRejected() { assertFalse(P.matches("a","b",true)) }
 @Test fun repositoryReplacedDuringCopyRejected() { assertFalse(P.matches("a","a",false)) }
 @Test fun switchedClientWhileWaitingForLoginRejected() { assertFalse(P.matches("a","a",true,false)) }
 @Test fun queueStartsUnderDifferentAccountRejected() { assertFalse(P.matches("a","b",false,false)) }
 @Test fun splitPartAfterAccountSwitchIsNotSubmitted() {
  var active="a";var submissions=0
  repeat(3) { if (P.matches("a",active,true,true)) {submissions++;active="b"} }
  assertEquals(1,submissions)
 }
 @Test fun temporaryReturnToSameAccountStillRejectsDifferentRepository() { assertFalse(P.matches("a","a",false,true)) }
 @Test fun pickerMutationGuardRejectsBeforeOperation() {
  var changes=0
  val result=runCatching { P.requireDestination { false }; changes++ }
  assertTrue(result.isFailure); assertEquals(0,changes)
 }
 @Test fun pickerMutationGuardAllowsCapturedValidDestination() {
  var changes=0; P.requireDestination { true }; changes++; assertEquals(1,changes)
 }
}
