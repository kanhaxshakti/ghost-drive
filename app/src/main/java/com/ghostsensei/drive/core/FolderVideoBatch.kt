package com.ghostsensei.drive.core

/** Offline planning only. No Telegram API, account lookup, network or automatic retry. */
object FolderVideoBatch {
    data class Account(val localId: String, val userId: Long, val savedChatId: Long)
    data class Video(val id: Long, val name: String, val messageIds: List<Long>)
    data class Target(val id: Long, val label: String)
    data class Plan(val account: Account, val folderName: String, val videos: List<Video>, val targets: List<Target>) {
        val messageCount: Int get() = videos.sumOf { it.messageIds.size } * targets.size
    }
    data class Step(val target: Target, val video: Video, val messageId: Long)
    enum class Ack { CONFIRMED, FAILED, UNKNOWN }
    enum class Stop { COMPLETE, CANCELLED, ACCOUNT_CHANGED, FAILED, UNKNOWN }
    data class Result(val stop: Stop, val confirmed: List<Step>, val unresolved: Step?, val notAttempted: Int)

    private fun serverId(id: Long): Boolean = id > 0 && (id and ((1L shl 20) - 1)) == 0L && (id shr 20) <= Int.MAX_VALUE

    /** All file/split completeness must be resolved before this call. Empty/missing parts reject the WHOLE plan. */
    fun prepare(account: Account, folderName: String, videos: List<Video>, targets: List<Target>): Plan {
        require(account.localId.isNotBlank() && account.userId > 0 && account.savedChatId != 0L) { "Account not ready" }
        require(folderName.isNotBlank() && videos.isNotEmpty()) { "No videos selected" }
        require(videos.map { it.id }.distinct().size == videos.size) { "Duplicate video" }
        require(targets.isNotEmpty() && targets.map { it.id }.distinct().size == targets.size) { "Select distinct recipients" }
        require(targets.all { it.id != 0L && it.id != account.savedChatId && it.label.isNotBlank() }) { "Invalid recipient" }
        val allIds = videos.flatMap { v ->
            require(v.name.isNotBlank() && v.messageIds.isNotEmpty() && v.id == v.messageIds.first()) { "Missing file parts" }
            require(v.messageIds.all(::serverId)) { "File not uploaded" }
            v.messageIds
        }
        require(allIds.distinct().size == allIds.size) { "Duplicate message in folder" }
        require(allIds.size.toLong() * targets.size <= Int.MAX_VALUE) { "Batch too large" }
        // Copy input collections: later selection changes cannot widen an approved plan.
        return Plan(account.copy(), folderName, videos.map { it.copy(messageIds = it.messageIds.toList()) }, targets.map { it.copy() })
    }

    /**
     * Call ONLY with the plan whose full count/account/recipients were confirmed in the UI.
     * Adapter must capture that account's client, preflight permissions/missing files, and return
     * CONFIRMED only after UpdateMessageSendSucceeded (not SendMessage's pending local result).
     * Any timeout/transport exception/cancellation during a submitted send is UNKNOWN, never a retry.
     * No resend API exists here. A new user-reviewed action is required after a partial outcome.
     */
    suspend fun execute(
        plan: Plan,
        active: () -> Account?,
        cancelled: () -> Boolean,
        send: suspend (Step) -> Ack,
        progress: (Int, Int) -> Unit = { _, _ -> },
    ): Result {
        val done = arrayListOf<Step>()
        var attempted = 0
        fun result(stop: Stop, unresolved: Step? = null) = Result(stop, done.toList(), unresolved, plan.messageCount - attempted)
        for (target in plan.targets) for (video in plan.videos) for (messageId in video.messageIds) {
            if (cancelled()) return result(Stop.CANCELLED)
            if (active() != plan.account) return result(Stop.ACCOUNT_CHANGED)
            val step = Step(target, video, messageId)
            attempted++
            val ack = try { send(step) } catch (_: Exception) { Ack.UNKNOWN }
            when (ack) {
                Ack.CONFIRMED -> { done += step; progress(done.size, plan.messageCount) }
                Ack.FAILED -> return result(Stop.FAILED, step)
                Ack.UNKNOWN -> return result(Stop.UNKNOWN, step)
            }
        }
        return result(Stop.COMPLETE)
    }
}
