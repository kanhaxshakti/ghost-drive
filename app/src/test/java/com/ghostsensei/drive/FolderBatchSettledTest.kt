package com.ghostsensei.drive.ui
import com.ghostsensei.drive.core.FolderVideoBatch as B
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import org.drinkless.tdlib.TdApi
import org.junit.Test
import org.junit.Assert.*

class FolderBatchSettledTest {
 private fun msg(id: Long=9,chat: Long=34,pending: Boolean=true)=TdApi.Message().also {it.id=id;it.chatId=chat;it.sendingState=if(pending) TdApi.MessageSendingStatePending() else null}
 @Test fun immediateServerResultConfirmed()= runBlocking {
  assertEquals(B.Ack.CONFIRMED,settledForwardFromEvents(MutableSharedFlow(),34,100){msg(pending=false)})
 }
 @Test fun pendingResponseAloneNeverSuccess()= runBlocking {
  var calls=0
  assertEquals(B.Ack.UNKNOWN,settledForwardFromEvents(MutableSharedFlow(),34,20){calls++;msg()});assertEquals(1,calls)
 }
 @Test fun listenerInstalledBeforeSubmitFastSuccess()= runBlocking {
  val events=MutableSharedFlow<TdApi.Object>()
  assertEquals(B.Ack.CONFIRMED,settledForwardFromEvents(events,34,100){
   check(events.subscriptionCount.value==1)
   events.emit(TdApi.UpdateMessageSendSucceeded().also {it.oldMessageId=9;it.message=msg(pending=false)})
   msg()
  })
 }
 @Test fun unrelatedChatAndMessageIgnored()= runBlocking {
  val events=MutableSharedFlow<TdApi.Object>()
  assertEquals(B.Ack.UNKNOWN,settledForwardFromEvents(events,34,20){
   events.emit(TdApi.UpdateMessageSendSucceeded().also {it.oldMessageId=9;it.message=msg(chat=55,pending=false)})
   events.emit(TdApi.UpdateMessageSendSucceeded().also {it.oldMessageId=10;it.message=msg(pending=false)})
   msg()
  })
 }
 @Test fun settledFailureNotSuccess()= runBlocking {
  val events=MutableSharedFlow<TdApi.Object>()
  assertEquals(B.Ack.FAILED,settledForwardFromEvents(events,34,100){
   events.emit(TdApi.UpdateMessageSendFailed().also {it.oldMessageId=9;it.message=msg()})
   msg()
  })
 }
 @Test fun transportExceptionUnknownNoRetry()= runBlocking {
  var calls=0;val events=MutableSharedFlow<TdApi.Object>()
  assertEquals(B.Ack.UNKNOWN,settledForwardFromEvents(events,34,100){calls++;error("neutral transport exception")})
  assertEquals(1,calls);yield();assertEquals(0,events.subscriptionCount.value)
 }
 @Test fun listenerCleanedAfterTimeout()= runBlocking {
  val events=MutableSharedFlow<TdApi.Object>()
  settledForwardFromEvents(events,34,20){msg()};yield();assertEquals(0,events.subscriptionCount.value)
 }
}
