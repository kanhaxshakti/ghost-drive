package com.ghostsensei.drive.folderchecks

import com.ghostsensei.drive.core.FolderVideoBatch as B
import kotlin.coroutines.*

private fun <T> runNow(block: suspend () -> T): T {
    var result: Result<T>? = null
    block.startCoroutine(object : Continuation<T> {
        override val context = EmptyCoroutineContext
        override fun resumeWith(r: Result<T>) { result = r }
    })
    return checkNotNull(result) { "Unexpected asynchronous suspension" }.getOrThrow()
}
fun main() {
    val a = B.Account("fixture-account", 12, 12)
    fun id(n: Long) = n shl 20
    val v = B.Video(id(1), "neutral-one.mp4", listOf(id(1), id(2)))
    val t = B.Target(34, "Neutral test bot")
    fun plan(videos: List<B.Video> = listOf(v), targets: List<B.Target> = listOf(t)) = B.prepare(a,"Neutral folder",videos,targets)
    var passed = 0
    fun test(name: String, block: () -> Unit) { block(); println("PASS $name"); passed++ }
    fun rejects(block: () -> Unit) { check(runCatching(block).isFailure) }
    test("empty videos") { rejects { plan(emptyList()) } }
    test("empty recipients") { rejects { plan(targets = emptyList()) } }
    test("local/unuploaded ID") { rejects { plan(listOf(v.copy(id=3,messageIds=listOf(3)))) } }
    test("missing split list") { rejects { plan(listOf(v.copy(messageIds=emptyList()))) } }
    test("duplicate videos") { rejects { plan(listOf(v,v)) } }
    test("duplicate recipients") { rejects { plan(targets=listOf(t,t)) } }
    test("Saved Messages recipient") { rejects { plan(targets=listOf(t.copy(id=12))) } }
    test("overlapping part") { rejects { plan(listOf(v,B.Video(id(2),"two.mp4",listOf(id(2))))) } }
    test("invalid account") { rejects { B.prepare(a.copy(userId=0),"f",listOf(v),listOf(t)) } }
    test("snapshot defensive copies") {
        val ids=mutableListOf(id(1));val videos=mutableListOf(v.copy(messageIds=ids));val targets=mutableListOf(t)
        val p=plan(videos,targets);ids.add(id(2)); videos.clear();targets.clear()
        check(p.messageCount==1 && p.videos.size==1 && p.targets.size==1)
    }
    test("exact order count two targets") {
        val seen=mutableListOf<Pair<Long,Long>>()
        val r=runNow { B.execute(plan(targets=listOf(t,t.copy(id=56))),{a},{false},{s->seen+=s.target.id to s.messageId;B.Ack.CONFIRMED}) }
        check(r.stop==B.Stop.COMPLETE && r.confirmed.size==4 && r.notAttempted==0)
        check(seen==listOf(34L to id(1),34L to id(2),56L to id(1),56L to id(2)))
    }
    test("cancel before any send") {
        val r=runNow { B.execute(plan(),{a},{true},{error("must not send")}) }
        check(r.stop==B.Stop.CANCELLED && r.notAttempted==2 && r.confirmed.isEmpty())
    }
    test("account changed before send") {
        val r=runNow { B.execute(plan(),{a.copy(localId="other")},{false},{error("must not send")}) }
        check(r.stop==B.Stop.ACCOUNT_CHANGED && r.notAttempted==2)
    }
    test("account switch after one confirmed") {
        var active=a
        val r=runNow { B.execute(plan(),{active},{false},{active=a.copy(userId=99);B.Ack.CONFIRMED}) }
        check(r.stop==B.Stop.ACCOUNT_CHANGED && r.confirmed.size==1 && r.notAttempted==1)
    }
    test("cancel after one confirmed") {
        var cancel=false
        val r=runNow { B.execute(plan(),{a},{cancel},{cancel=true;B.Ack.CONFIRMED}) }
        check(r.stop==B.Stop.CANCELLED && r.confirmed.size==1 && r.notAttempted==1)
    }
    test("explicit failure no retries") {
        var calls=0
        val r=runNow { B.execute(plan(),{a},{false},{calls++;B.Ack.FAILED}) }
        check(calls==1 && r.stop==B.Stop.FAILED && r.unresolved?.messageId==id(1) && r.notAttempted==1)
    }
    test("pending unknown no retries") {
        var calls=0
        val r=runNow { B.execute(plan(),{a},{false},{calls++;B.Ack.UNKNOWN}) }
        check(calls==1 && r.stop==B.Stop.UNKNOWN && r.confirmed.isEmpty() && r.notAttempted==1)
    }
    test("transport exception unknown not false failure") {
        val r=runNow { B.execute(plan(),{a},{false},{throw IllegalStateException("neutral simulated transport")}) }
        check(r.stop==B.Stop.UNKNOWN && r.confirmed.isEmpty() && r.unresolved!=null)
    }
    println("$passed/$passed deterministic offline core checks passed. No Android rendering or live Telegram exercised.")
}

class FolderVideoBatchCoreTest { @org.junit.Test fun deterministic18OfflineChecks() { main() } }
