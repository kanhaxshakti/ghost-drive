package com.ghostsensei.drive

import com.ghostsensei.drive.jobs.InAppKeepAliveWorker
import com.ghostsensei.drive.jobs.JobKind
import com.ghostsensei.drive.jobs.JobRow
import com.ghostsensei.drive.jobs.JobsPill
import com.ghostsensei.drive.jobs.ActivityLogic
import com.ghostsensei.drive.jobs.WorkSnap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.15 Minimize everywhere: the floating pill's logic, the background notification text, Find bots errors. */
class V2915MinimizeTest {
    private fun row(id: String, state: String, tags: Set<String>, done: Long = 0, total: Long = 0): JobRow =
        ActivityLogic.row(WorkSnap(id, tags, state, name = "x_$id.jpg", done = done, total = total, seq = 0))
    private val ai = setOf(ActivityLogic.TAG_KIND_AI, ActivityLogic.TAG_OP + "ERASE", ActivityLogic.TAG_IN_APP)
    private val up = setOf("transfer", "up")

    @Test fun pillShowsRunningJobsWithPercent() {
        val s = JobsPill.state(listOf(row("a", "RUNNING", ai, 40, 100)), emptySet(), suppressed = false)
        assertEquals(JobsPill.Mode.RUNNING, s.mode); assertEquals(1, s.active); assertEquals("40%", JobsPill.label(s))
        assertEquals("✨", JobsPill.icon(s.kind))
        val two = JobsPill.state(listOf(row("a", "RUNNING", ai, 40, 100), row("b", "RUNNING", up, 60, 100)), emptySet(), false)
        assertTrue(JobsPill.label(two).startsWith("2"))
    }

    @Test fun pillHiddenWhileTheJobsOwnCardIsOnScreen() {
        assertEquals(JobsPill.Mode.HIDDEN, JobsPill.state(listOf(row("a", "RUNNING", ai, 1, 100)), emptySet(), suppressed = true).mode)
        assertEquals(JobsPill.Mode.HIDDEN, JobsPill.state(emptyList(), emptySet(), false).mode)
    }

    @Test fun readyOnlyForResultsFromThisSessionAndOnlyOnce() {
        val done = row("a", "SUCCEEDED", ai)
        val s = JobsPill.state(listOf(done), emptySet(), false, sawActive = setOf("a"))
        assertEquals(JobsPill.Mode.READY, s.mode); assertTrue(JobsPill.label(s).startsWith("✓"))
        assertEquals(JobsPill.Mode.HIDDEN, JobsPill.state(listOf(done), setOf("a"), false, setOf("a")).mode)        // seen
        assertEquals(JobsPill.Mode.HIDDEN, JobsPill.state(listOf(done), emptySet(), false, emptySet()).mode)          // old job
        assertEquals(JobsPill.Mode.HIDDEN, JobsPill.state(listOf(row("u", "SUCCEEDED", up)), emptySet(), false, setOf("u")).mode) // uploads don't nag
        assertEquals(JobsPill.Mode.FAILED, JobsPill.state(listOf(row("f", "FAILED", ai)), emptySet(), false, setOf("f")).mode)
        // running beats ready
        assertEquals(JobsPill.Mode.RUNNING, JobsPill.state(listOf(done, row("b", "RUNNING", up)), emptySet(), false, setOf("a", "b")).mode)
    }

    @Test fun draggedPillSnapsToASideAndStaysOnScreen() {
        assertEquals(10f to 500f, JobsPill.snap(100f, 500f, 1000f, 2000f, 200f, 80f, 10f))
        assertEquals(790f to 1910f, JobsPill.snap(700f, 5000f, 1000f, 2000f, 200f, 80f, 10f))
        assertEquals(790f to 10f, JobsPill.snap(900f, -50f, 1000f, 2000f, 200f, 80f, 10f))
    }

    @Test fun backgroundNotificationText() {
        val one = InAppKeepAliveWorker.text(listOf(WorkSnap("a", emptySet(), "RUNNING", name = "photo_erase.jpg", done = 30, total = 100, seq = 0)))
        assertEquals("photo_erase.jpg", one.first); assertTrue(one.second.startsWith("30%"))
        val two = InAppKeepAliveWorker.text(listOf(WorkSnap("a", emptySet(), "RUNNING", name = "a", done = 20, total = 100, seq = 0), WorkSnap("b", emptySet(), "RUNNING", name = "b", done = 60, total = 100, seq = 0)))
        assertTrue(two.first.startsWith("2")); assertTrue(two.second.startsWith("40%"))
    }

    /** v2.9.17: the server-backed Find bots screen is gone (Kanha: too much load); no class, no entry point. */
    @Test fun findBotsScreenRemoved() {
        assertTrue(runCatching { Class.forName("com.ghostsensei.drive.ui.bots.FindApi") }.isFailure)
        assertTrue(runCatching { Class.forName("com.ghostsensei.drive.ui.bots.FindBotsKt") }.isFailure)
    }
}
