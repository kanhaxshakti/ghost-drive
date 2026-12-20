package com.ghostsensei.drive

import com.ghostsensei.drive.jobs.ActivityLogic
import com.ghostsensei.drive.jobs.JobKind
import com.ghostsensei.drive.jobs.JobStatus
import com.ghostsensei.drive.jobs.ModelSnap
import com.ghostsensei.drive.jobs.WorkSnap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityJobsTest {
    private fun ai(id: String, state: String, op: String = "UPSCALE", done: Long = 0, total: Long = 0, waiting: Boolean = false, seq: Long = 0, out: String? = null) =
        WorkSnap(id, setOf("transfer", "edit", "name:pic.jpg", ActivityLogic.TAG_KIND_AI, ActivityLogic.TAG_OP + op), state,
            name = "pic.jpg", done = done, total = total, waiting = waiting, seq = seq, outName = out, outPath = out?.let { "/c/$it" })

    private fun up(id: String, state: String, done: Long = 0, total: Long = 0) =
        WorkSnap(id, setOf("transfer", "up", "name:v.mp4"), state, name = "v.mp4", done = done, total = total)

    @Test fun lifecycle_queued_running_done() {
        val q = ActivityLogic.row(ai("a", "ENQUEUED"))
        assertEquals(JobStatus.QUEUED, q.status); assertNull(q.fraction)
        val r = ActivityLogic.row(ai("a", "RUNNING", done = 42, total = 100))
        assertEquals(JobStatus.RUNNING, r.status); assertEquals(42, r.percent)
        val d = ActivityLogic.row(ai("a", "SUCCEEDED", out = "pic (AI Ultra HD).jpg"))
        assertEquals(JobStatus.DONE, d.status); assertEquals(100, d.percent); assertTrue(d.canOpen)
        assertEquals("pic (AI Ultra HD).jpg", d.outName)
    }

    @Test fun waitingForGate_isQueued() {
        assertEquals(JobStatus.QUEUED, ActivityLogic.row(ai("a", "RUNNING", waiting = true)).status)
        assertEquals(JobStatus.QUEUED, ActivityLogic.row(ai("a", "BLOCKED")).status)
    }

    @Test fun failedAndCancelled() {
        val f = ActivityLogic.row(ai("a", "FAILED").copy(error = "OOM"))
        assertEquals(JobStatus.FAILED, f.status); assertEquals("OOM", f.error); assertFalse(f.canOpen)
        val c = ActivityLogic.row(ai("a", "CANCELLED"))
        assertEquals(JobStatus.CANCELLED, c.status); assertFalse(c.status.active); assertNull(c.error)
    }

    @Test fun ordering_runningThenQueueThenFinished_withQueueNumbers() {
        val rows = ActivityLogic.reduce(listOf(
            ai("done1", "SUCCEEDED", seq = 1),
            ai("q2", "ENQUEUED", seq = 5),
            ai("run", "RUNNING", done = 10, total = 100, seq = 3),
            ai("q1", "RUNNING", waiting = true, seq = 4),
            ai("fail", "FAILED", seq = 2),
        ))
        assertEquals(listOf("run", "q1", "q2", "fail", "done1"), rows.map { it.id })
        assertEquals(1, rows[1].queuePos); assertEquals(2, rows[2].queuePos); assertEquals(0, rows[0].queuePos)
    }

    @Test fun duplicateIds_keepFirst() {
        val rows = ActivityLogic.reduce(listOf(ai("a", "RUNNING", done = 1, total = 2), ai("a", "SUCCEEDED")))
        assertEquals(1, rows.size); assertEquals(JobStatus.RUNNING, rows[0].status)
    }

    @Test fun badgeAndRing() {
        val rows = ActivityLogic.reduce(listOf(
            ai("a", "RUNNING", done = 50, total = 100), up("u", "RUNNING", done = 0, total = 0),
            ai("b", "ENQUEUED"), ai("c", "SUCCEEDED"),
        ))
        assertEquals(3, ActivityLogic.badgeCount(rows))
        assertEquals(0.5f, ActivityLogic.overallFraction(rows)!!, 0.001f)   // the unknown-size upload is ignored
        assertNull(ActivityLogic.overallFraction(ActivityLogic.reduce(listOf(ai("c", "SUCCEEDED")))))
        assertEquals(0, ActivityLogic.badgeCount(emptyList()))
    }

    @Test fun kinds_andSections() {
        assertEquals(JobKind.AI, ActivityLogic.kindOf(setOf("edit", ActivityLogic.TAG_KIND_AI)))
        assertEquals(JobKind.EXPORT, ActivityLogic.kindOf(setOf("edit", ActivityLogic.TAG_KIND_EXPORT)))
        assertEquals(JobKind.EXPORT, ActivityLogic.kindOf(setOf("edit", "op:TRIM")))       // old jobs without a kind tag
        assertEquals(JobKind.AI, ActivityLogic.kindOf(setOf("edit")))
        assertEquals(JobKind.UPLOAD, ActivityLogic.kindOf(setOf("transfer", "up")))
        assertEquals(JobKind.DOWNLOAD, ActivityLogic.kindOf(setOf("transfer", "down")))
        val (tr, ai) = ActivityLogic.split(ActivityLogic.reduce(listOf(ai("a", "RUNNING"), up("u", "RUNNING"))))
        assertEquals(listOf("u"), tr.map { it.id }); assertEquals(listOf("a"), ai.map { it.id })
    }

    @Test fun toolLabels() {
        assertEquals("Ultra HD 4x", ActivityLogic.toolLabel("UPSCALE", JobKind.AI))
        assertEquals("Ultra HD 2x", ActivityLogic.toolLabel("UPSCALE_2X", JobKind.AI))
        assertEquals("AI Erase", ActivityLogic.toolLabel("ERASE", JobKind.AI))
        assertEquals("AI Expand 9:16", ActivityLogic.toolLabel("EXPAND_9_16", JobKind.AI))
        assertEquals("Video export", ActivityLogic.toolLabel("VIDEO_EXPORT", JobKind.EXPORT))
        assertEquals("Video export", ActivityLogic.toolLabel(null, JobKind.EXPORT))
        assertEquals("Upload", ActivityLogic.toolLabel("UPSCALE", JobKind.UPLOAD))
    }

    @Test fun modelDownload_row() {
        assertNull(ActivityLogic.modelRow(ModelSnap(downloading = false, ready = true, done = 1, total = 1, error = null)))
        assertNull(ActivityLogic.modelRow(ModelSnap(downloading = false, ready = false, done = 0, total = 9, error = null)))
        val r = ActivityLogic.modelRow(ModelSnap(downloading = true, ready = false, done = 25, total = 100, error = null))!!
        assertEquals(JobKind.MODEL, r.kind); assertEquals(25, r.percent)
        val f = ActivityLogic.modelRow(ModelSnap(downloading = false, ready = false, done = 0, total = 9, error = "net"))!!
        assertEquals(JobStatus.FAILED, f.status)
        val rows = ActivityLogic.reduce(listOf(ai("a", "ENQUEUED")), ModelSnap(true, false, 1, 4, null))
        assertEquals(listOf(ActivityLogic.MODEL_ID, "a"), rows.map { it.id })
        assertEquals(2, ActivityLogic.badgeCount(rows))
    }

    @Test fun statusLines() {
        val rows = ActivityLogic.reduce(listOf(ai("r", "RUNNING", done = 7, total = 100), ai("q", "ENQUEUED"), ai("d", "SUCCEEDED")))
        assertEquals("Ultra HD 4x · 7%", ActivityLogic.statusLine(rows[0]))
        assertEquals("Ultra HD 4x · Line mein #1", ActivityLogic.statusLine(rows[1]))
        assertEquals("Ultra HD 4x · Done ✓", ActivityLogic.statusLine(rows[2]))
    }

    @Test fun nameFallsBackToTag() {
        val r = ActivityLogic.row(WorkSnap("x", setOf("transfer", "down", "name:song.mp3"), "RUNNING"))
        assertEquals("song.mp3", r.name)
        assertEquals("file", ActivityLogic.row(WorkSnap("y", emptySet(), "RUNNING")).name)
    }
}
