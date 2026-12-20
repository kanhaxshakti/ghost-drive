package com.ghostsensei.drive.jobs

import kotlin.math.roundToInt

/** What a row in the ⇅ Activity sheet is. */
enum class JobKind { UPLOAD, DOWNLOAD, AI, EXPORT, MODEL }

enum class JobStatus {
    QUEUED, RUNNING, DONE, FAILED, CANCELLED;

    val active: Boolean get() = this == QUEUED || this == RUNNING
}

/**
 * A plain snapshot of one background job (a WorkManager WorkInfo or an in-app job), free of Android types so the
 * queue logic can be unit-tested. [state] is a WorkInfo.State name (ENQUEUED, BLOCKED, RUNNING, SUCCEEDED, FAILED, CANCELLED).
 */
data class WorkSnap(
    val id: String,
    val tags: Set<String>,
    val state: String,
    val name: String? = null,
    val phase: String = "",
    val done: Long = 0L,
    val total: Long = 0L,
    /** Running but still waiting for its turn (one heavy job at a time). */
    val waiting: Boolean = false,
    val error: String? = null,
    /** The finished file's name / local path (edits only). */
    val outName: String? = null,
    val outPath: String? = null,
    /** Lower = older; keeps the queue in the order the jobs were started. */
    val seq: Long = 0L,
)

/** The chat model download (GhostAiEngine.modelState), flattened. */
data class ModelSnap(val downloading: Boolean, val ready: Boolean, val done: Long, val total: Long, val error: String?, val name: String = "Ghost AI model")

data class JobRow(
    val id: String,
    val kind: JobKind,
    val name: String,
    val tool: String,
    val phase: String,
    val done: Long,
    val total: Long,
    val status: JobStatus,
    val error: String? = null,
    val outName: String? = null,
    val outPath: String? = null,
    /** 1-based place in the waiting line (QUEUED rows only), else 0. */
    val queuePos: Int = 0,
    val inApp: Boolean = false,
) {
    /** 0..1 when known; DONE is always 1. */
    val fraction: Float? get() = when {
        status == JobStatus.DONE -> 1f
        status == JobStatus.RUNNING && total > 0 -> (done.toFloat() / total).coerceIn(0f, 1f)
        else -> null
    }
    val percent: Int? get() = fraction?.let { (it * 100).roundToInt() }
    val isTransfer: Boolean get() = kind == JobKind.UPLOAD || kind == JobKind.DOWNLOAD
    /** A finished edit whose result can be opened. */
    val canOpen: Boolean get() = status == JobStatus.DONE && (kind == JobKind.AI || kind == JobKind.EXPORT) && (outName != null || outPath != null)
}

/** Pure reducer for the Activity sheet: WorkManager/in-app snapshots + model state → ordered rows, badge, ring. */
object ActivityLogic {
    const val TAG_KIND_AI = "kind:ai"
    const val TAG_KIND_EXPORT = "kind:export"
    const val TAG_OP = "op:"
    const val TAG_IN_APP = "inapp"
    const val MODEL_ID = "model:ghost-ai"
    /** Progress / output data keys written by the edit workers. */
    const val KEY_WAITING = "waiting"
    const val KEY_OUT = "out"

    private val VIDEO_OPS = setOf("VIDEO_EXPORT", "VIDEO_SPEC", "TRIM", "MERGE", "MUTE", "SPEED", "COMPRESS", "EXTRACT_AUDIO")

    fun opOf(tags: Set<String>): String? = tags.firstOrNull { it.startsWith(TAG_OP) }?.removePrefix(TAG_OP)?.ifBlank { null }

    fun kindOf(tags: Set<String>): JobKind = when {
        TAG_KIND_AI in tags -> JobKind.AI
        TAG_KIND_EXPORT in tags -> JobKind.EXPORT
        "edit" in tags -> if (opOf(tags)?.uppercase() in VIDEO_OPS) JobKind.EXPORT else JobKind.AI
        "up" in tags -> JobKind.UPLOAD
        else -> JobKind.DOWNLOAD
    }

    /** "Ultra HD 4x", "AI Erase", "Video export" … (product names, same in every language). */
    fun toolLabel(op: String?, kind: JobKind): String {
        val o = op?.uppercase()
        return when {
            kind == JobKind.UPLOAD -> "Upload"
            kind == JobKind.DOWNLOAD -> "Download"
            kind == JobKind.MODEL -> "Model download"
            o == null -> if (kind == JobKind.EXPORT) "Video export" else "AI edit"
            o == "UPSCALE" || o == "UPSCALE_4X" -> "Ultra HD 4x"
            o == "UPSCALE_2X" -> "Ultra HD 2x"
            o == "VIDEO_EXPORT" -> "Video export"
            o == "VIDEO_SPEC" -> "Video edit"
            o == "TRIM" -> "Trim"
            o == "MERGE" -> "Merge"
            o == "MUTE" -> "Mute"
            o == "SPEED" -> "Speed"
            o == "COMPRESS" -> "Compress"
            o == "EXTRACT_AUDIO" -> "Audio nikalo"
            o == "REMOVE_BG" -> "Background hatao"
            o == "ENHANCE" -> "Auto enhance"
            o == "ROTATE" -> "Rotate"
            o.startsWith("EXPAND") -> "AI Expand " + o.removePrefix("EXPAND").trim('_').replace('_', ':')
            else -> "AI " + com.ghostsensei.drive.edit.ai.AiOpSpec.label(o)
        }.trim()
    }

    fun statusOf(state: String, waiting: Boolean): JobStatus = when (state.uppercase()) {
        "ENQUEUED", "BLOCKED" -> JobStatus.QUEUED
        "RUNNING" -> if (waiting) JobStatus.QUEUED else JobStatus.RUNNING
        "SUCCEEDED" -> JobStatus.DONE
        "FAILED" -> JobStatus.FAILED
        "CANCELLED" -> JobStatus.CANCELLED
        else -> JobStatus.QUEUED
    }

    fun row(s: WorkSnap): JobRow {
        val kind = kindOf(s.tags)
        val name = s.name?.ifBlank { null } ?: s.tags.firstOrNull { it.startsWith("name:") }?.removePrefix("name:")?.ifBlank { null } ?: "file"
        val status = statusOf(s.state, s.waiting)
        return JobRow(
            id = s.id, kind = kind, name = name, tool = toolLabel(opOf(s.tags), kind), phase = s.phase,
            done = s.done.coerceAtLeast(0), total = s.total.coerceAtLeast(0), status = status,
            error = if (status == JobStatus.FAILED) (s.error ?: "error") else null,
            outName = if (status == JobStatus.DONE) s.outName else null,
            outPath = if (status == JobStatus.DONE) s.outPath else null,
            inApp = TAG_IN_APP in s.tags,
        )
    }

    /** Only a download in progress (or one that failed) is a row; a ready / idle model is not. */
    fun modelRow(m: ModelSnap?): JobRow? {
        if (m == null) return null
        val status = when {
            m.downloading -> JobStatus.RUNNING
            !m.ready && !m.error.isNullOrBlank() -> JobStatus.FAILED
            else -> return null
        }
        return JobRow(MODEL_ID, JobKind.MODEL, m.name, toolLabel(null, JobKind.MODEL), "", m.done.coerceAtLeast(0), m.total.coerceAtLeast(0), status,
            error = if (status == JobStatus.FAILED) m.error else null)
    }

    private fun rank(s: JobStatus) = when (s) { JobStatus.RUNNING -> 0; JobStatus.QUEUED -> 1; else -> 2 }

    /**
     * Rows in sheet order: running first, then the waiting line (oldest first, numbered 1…n), then finished (newest first).
     * Duplicate ids keep the first snapshot.
     */
    fun reduce(snaps: List<WorkSnap>, model: ModelSnap? = null): List<JobRow> {
        val seen = HashSet<String>()
        val bySeq = snaps.withIndex().filter { seen.add(it.value.id) }
            .map { (i, s) -> Triple(row(s), s.seq, i) }
        val rows = ArrayList<Triple<JobRow, Long, Int>>(bySeq)
        modelRow(model)?.let { rows += Triple(it, Long.MAX_VALUE, Int.MAX_VALUE) }
        val active = rows.filter { it.first.status.active }
            .sortedWith(compareBy<Triple<JobRow, Long, Int>> { rank(it.first.status) }.thenBy { it.second }.thenBy { it.third })
        var pos = 0
        val numbered = active.map { (r, _, _) -> if (r.status == JobStatus.QUEUED) r.copy(queuePos = ++pos) else r }
        val finished = rows.filter { !it.first.status.active }
            .sortedWith(compareByDescending<Triple<JobRow, Long, Int>> { it.second }.thenByDescending { it.third })
            .map { it.first }
        return numbered + finished
    }

    /** Number on the ⇅ badge: running + waiting jobs. */
    fun badgeCount(rows: List<JobRow>): Int = rows.count { it.status.active }

    /** The ⇅ ring: average progress of running jobs with a known size; null = indeterminate (or nothing running). */
    fun overallFraction(rows: List<JobRow>): Float? {
        val known = rows.filter { it.status == JobStatus.RUNNING }.mapNotNull { it.fraction }
        return if (known.isEmpty()) null else known.average().toFloat()
    }

    /** (Uploads & downloads, AI & exports). */
    fun split(rows: List<JobRow>): Pair<List<JobRow>, List<JobRow>> = rows.partition { it.isTransfer }

    /** "Ultra HD 4x · 42%", "Line mein #2", "Done ✓" … */
    fun statusLine(r: JobRow): String = when (r.status) {
        JobStatus.RUNNING -> listOfNotNull(r.tool, r.percent?.let { "$it%" } ?: r.phase.ifBlank { null }).joinToString(" · ")
        JobStatus.QUEUED -> r.tool + " · " + (if (r.queuePos > 0) "Line mein #${r.queuePos}" else "Waiting…")
        JobStatus.DONE -> r.tool + " · Done ✓"
        JobStatus.FAILED -> r.tool + " · Failed: " + (r.error ?: "error")
        JobStatus.CANCELLED -> r.tool + " · Cancelled"
    }
}
