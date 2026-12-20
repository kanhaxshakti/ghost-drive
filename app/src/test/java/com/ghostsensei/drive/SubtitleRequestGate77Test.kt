package com.ghostsensei.drive

import com.ghostsensei.drive.player.SubtitleRequestGate
import org.junit.Assert.*
import org.junit.Test

class SubtitleRequestGate77Test {
    @Test fun latestReadForCurrentVideoCanPublish() {
        val gate=SubtitleRequestGate();val repo=Any();val token=gate.begin(1,"one",repo)
        assertTrue(gate.accepts(token,1,"one",repo))
    }
    @Test fun readForPreviousVideoCannotPublish() {
        val gate=SubtitleRequestGate();val repo=Any();val token=gate.begin(1,"one",repo)
        assertFalse(gate.accepts(token,2,"one",repo))
    }
    @Test fun accountChangeRejectsSameMessageId() {
        val gate=SubtitleRequestGate();val repo=Any();val token=gate.begin(1,"one",repo)
        assertFalse(gate.accepts(token,1,"two",repo))
    }
    @Test fun repositoryReplacementRejectsSameMessageIdAndAccount() {
        val gate=SubtitleRequestGate();val token=gate.begin(1,"one",Any())
        assertFalse(gate.accepts(token,1,"one",Any()))
    }
    @Test fun secondChoiceWinsOverSlowFirstRead() {
        val gate=SubtitleRequestGate();val repo=Any();val first=gate.begin(1,"one",repo);val second=gate.begin(1,"one",repo)
        assertFalse(gate.accepts(first,1,"one",repo));assertTrue(gate.accepts(second,1,"one",repo))
    }
    @Test fun leaveAndReopenOriginalDoesNotReviveOldRead() {
        val gate=SubtitleRequestGate();val repo=Any();val old=gate.begin(1,"one",repo)
        gate.begin(2,"one",repo);val current=gate.begin(1,"one",repo)
        assertFalse(gate.accepts(old,1,"one",repo));assertTrue(gate.accepts(current,1,"one",repo))
    }
    @Test fun removeOrEmbeddedSelectionInvalidatesPendingRead() {
        val gate=SubtitleRequestGate();val repo=Any();val old=gate.begin(1,"one",repo);gate.cancel()
        assertFalse(gate.accepts(old,1,"one",repo))
    }
    @Test fun closeInvalidatesBeforeAnotherVideoOpens() {
        val gate=SubtitleRequestGate();val repo=Any();val old=gate.begin(1,"one",repo);gate.cancel()
        val current=gate.begin(1,"one",repo)
        assertFalse(gate.accepts(old,1,"one",repo));assertTrue(gate.accepts(current,1,"one",repo))
    }
}
