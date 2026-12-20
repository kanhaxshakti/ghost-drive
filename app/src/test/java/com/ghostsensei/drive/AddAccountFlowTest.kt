package com.ghostsensei.drive

import com.ghostsensei.drive.data.AddAccountFlow
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v2.9.49: the add-account cancel/collapse TRANSITIONS as pure state checks (Graph wires them to prefs and
 * clients; the destructive steps may only fire when these say so).
 */
class AddAccountFlowTest {

    // ---------- cancel transitions ----------

    @Test fun cancelOnTheFreshEntryTearsDownOnlyThatEntry() {
        assertEquals("acc_new", AddAccountFlow.cancelTarget("acc_new", "acc_1", "acc_new"))
    }

    @Test fun cancelWithNoPendingAddIsInert() {
        assertEquals(null, AddAccountFlow.cancelTarget("acc_1", null, null))
    }

    @Test fun cancelWithAHalfWrittenMarkerIsInert() {
        assertEquals(null, AddAccountFlow.cancelTarget("acc_new", "acc_1", null))
        assertEquals(null, AddAccountFlow.cancelTarget("acc_new", null, "acc_new"))
    }

    @Test fun cancelAfterTheMarkerWasClearedByACompletedLoginIsInert() {
        assertEquals(null, AddAccountFlow.cancelTarget("acc_new", null, null))
    }

    @Test fun cancelWhenAlreadyBackOnTheOriginIsInert() {
        assertEquals(null, AddAccountFlow.cancelTarget("acc_1", "acc_1", "acc_new"))
    }

    @Test fun theOriginEntryIsNeverTheCancelTarget() {
        // a corrupt marker pointing the fresh id AT the origin (id == from) must not tear the origin down
        assertEquals(null, AddAccountFlow.cancelTarget("acc_1", "acc_1", "acc_1"))
    }

    // ---------- collapse transitions ----------

    @Test fun aFreshDuplicateLoginCollapses() {
        assertEquals(true, AddAccountFlow.shouldCollapse("acc_1", "acc_new", "acc_new"))
    }

    @Test fun anEstablishedEntryNeverAutoCollapses() {
        // duplicate found but the login was NOT a pending add: left for the person
        assertEquals(false, AddAccountFlow.shouldCollapse("acc_2", null, "acc_1"))
        assertEquals(false, AddAccountFlow.shouldCollapse("acc_2", "acc_other", "acc_1"))
    }

    @Test fun noVerifiedDuplicateMeansNoCollapse() {
        assertEquals(false, AddAccountFlow.shouldCollapse(null, "acc_new", "acc_new"))
    }

    // ---------- close-vs-logout on cancel ----------

    @Test fun aCompletedLoginIsLoggedOutOnCancelAnIncompleteOneIsJustClosed() {
        assertEquals(true, AddAccountFlow.closeWithLogout(clientReady = true))
        assertEquals(false, AddAccountFlow.closeWithLogout(clientReady = false))
    }
}
