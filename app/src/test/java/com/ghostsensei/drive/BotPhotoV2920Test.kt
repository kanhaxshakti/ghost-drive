package com.ghostsensei.drive

import com.ghostsensei.drive.bots.BotPhotoGate
import com.ghostsensei.drive.bots.BotPhotoGate.Decision
import com.ghostsensei.drive.bots.BotPhotoGate.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.20: real bot profile photos in the Bots directory — fallback + throttle rules. */
class BotPhotoV2920Test {
    private var clock = 1_000_000L
    private fun gate(max: Int = 3) = BotPhotoGate(maxConcurrent = max, errorCooldownMs = 60_000L, now = { clock })

    @Test fun notLoggedInNeverFetches() {
        val g = gate()
        assertEquals(Decision.SKIP, g.decide("BotFather", loggedIn = false, visible = true))
        assertEquals(State.Unknown, g.state("BotFather"))
        assertEquals(0, g.running())
    }

    @Test fun offScreenRowNeverFetches() {
        val g = gate()
        assertEquals(Decision.SKIP, g.decide("SpamBot", loggedIn = true, visible = false))
        assertEquals(0, g.running())
    }

    @Test fun atMostThreeAtATime() {
        val g = gate()
        assertEquals(Decision.START, g.decide("a_bot", true, true))
        assertEquals(Decision.START, g.decide("b_bot", true, true))
        assertEquals(Decision.START, g.decide("c_bot", true, true))
        assertEquals(Decision.WAIT, g.decide("d_bot", true, true))
        assertEquals(3, g.running())
        g.onReady("a_bot", "/tdlib/photos/a.jpg")
        assertEquals(Decision.START, g.decide("d_bot", true, true))
        assertEquals(3, g.running())
    }

    @Test fun sameBotTwiceWaitsForTheFirst() {
        val g = gate()
        assertEquals(Decision.START, g.decide("@QuizBot", true, true))
        assertEquals(Decision.WAIT, g.decide("quizbot", true, true))
        g.onReady("QuizBot", "/p/q.jpg")
        assertEquals(Decision.SKIP, g.decide("quizbot", true, true))
        assertEquals("/p/q.jpg", g.readyPath("QUIZBOT"))
    }

    @Test fun noPhotoKeepsLetterAndIsNotAskedAgain() {
        val g = gate()
        g.decide("vote", true, true); g.onNoPhoto("vote")
        assertEquals(State.NoPhoto, g.state("vote"))
        assertNull(g.readyPath("vote"))
        assertEquals(Decision.SKIP, g.decide("vote", true, true))
        assertEquals(0, g.running())
    }

    @Test fun blankPathCountsAsNoPhoto() {
        val g = gate()
        g.decide("like", true, true); g.onReady("like", "")
        assertEquals(State.NoPhoto, g.state("like"))
    }

    @Test fun floodWaitIsNeverRetriedAndPausesEveryone() {
        val g = gate()
        g.decide("foursquare", true, true)
        g.onError("foursquare", 429, "Too Many Requests: retry after 30")
        assertEquals(State.Failed(0L), g.state("foursquare"))
        assertNull(g.readyPath("foursquare"))
        assertEquals(0, g.running())
        assertEquals(Decision.SKIP, g.decide("other_bot", true, true))      // global pause
        clock += 31_000L
        assertEquals(Decision.START, g.decide("other_bot", true, true))     // pause over for others
        clock += 10 * 3_600_000L
        assertEquals(Decision.SKIP, g.decide("foursquare", true, true))     // never this run
    }

    @Test fun floodWaitParsing() {
        assertEquals(30L, BotPhotoGate.floodWaitSeconds(429, "Too Many Requests: retry after 30"))
        assertEquals(12L, BotPhotoGate.floodWaitSeconds(420, "FLOOD_WAIT_12"))
        assertEquals(600L, BotPhotoGate.floodWaitSeconds(429, "Too Many Requests"))
        assertNull(BotPhotoGate.floodWaitSeconds(400, "USERNAME_NOT_OCCUPIED"))
        assertNull(BotPhotoGate.floodWaitSeconds(0, "timeout"))
    }

    @Test fun unknownUsernameIsNoPhoto() {
        val g = gate()
        g.decide("gone_bot", true, true)
        g.onError("gone_bot", 400, "USERNAME_NOT_OCCUPIED")
        assertEquals(State.NoPhoto, g.state("gone_bot"))
    }

    @Test fun offlineFallsBackThenMayTryLater() {
        val g = gate()
        g.decide("BotFather", true, true)
        g.onError("BotFather", 0, "timeout")
        assertTrue(g.state("BotFather") is State.Failed)
        assertEquals(Decision.SKIP, g.decide("BotFather", true, true))
        clock += 61_000L
        assertEquals(State.Unknown, g.state("BotFather"))
        assertEquals(Decision.START, g.decide("BotFather", true, true))
    }

    @Test fun scrolledAwayFreesTheSlotAndRemembersNothing() {
        val g = gate(max = 1)
        assertEquals(Decision.START, g.decide("a_bot", true, true))
        assertEquals(Decision.WAIT, g.decide("b_bot", true, true))
        g.onCancelled("a_bot")
        assertEquals(State.Unknown, g.state("a_bot"))
        assertEquals(0, g.running())
        assertEquals(Decision.START, g.decide("b_bot", true, true))
    }

    @Test fun savedPhotoNeedsNoNetwork() {
        val g = gate()
        g.remember("SpamBot", "/p/spam.jpg")
        assertEquals(Decision.SKIP, g.decide("spambot", true, true))
        assertEquals("/p/spam.jpg", g.readyPath("@SpamBot"))
        assertEquals(0, g.running())
    }

    @Test fun runningNeverGoesNegative() {
        val g = gate()
        g.onReady("never_started", "/x.jpg")
        g.onCancelled("never_started")
        assertEquals(0, g.running())
        assertEquals(Decision.SKIP, g.decide("", true, true))
    }
}
