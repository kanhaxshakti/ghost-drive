package com.ghostsensei.drive

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.work.*
import androidx.work.impl.WorkManagerImpl
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.ghostsensei.drive.data.Accounts
import com.ghostsensei.drive.player.external.ExternalSavePolicy as P
import com.ghostsensei.drive.work.UploadWorker
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** No workers are scheduled to a network; the only real worker invocation must reject before reading a URI. */
@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34])
class ExternalSaveQueueTest {
 private lateinit var ctx: Context
 @Before fun setup() {
  ctx=ApplicationProvider.getApplicationContext()
  val factory=object: WorkerFactory() {
   override fun createWorker(context: Context,name:String,params:WorkerParameters): ListenableWorker? =
    if(name==UploadWorker::class.java.name) object: Worker(context,params) {
     override fun doWork(): Result = Result.success()
    } else null
  }
  WorkManagerTestInitHelper.initializeTestWorkManager(ctx,Configuration.Builder().setWorkerFactory(factory).build())
  Accounts.setActive(ctx,"fixture-a")
  Graph.init(ctx)
 }
 @Suppress("RestrictedApi")
 private fun data(name:String): Data {
  val wm=WorkManager.getInstance(ctx) as WorkManagerImpl
  val dao=wm.workDatabase.workSpecDao()
  val id=dao.getWorkSpecIdAndStatesForName(name).single().id
  return dao.getWorkSpec(id)!!.input
 }
 private fun uri(): Uri = Uri.fromFile(File(ctx.cacheDir,"neutral-account-queue.mp4").apply {writeText("Neutral routing bytes, no real video or account data")})
 private fun name(u:Uri)="up-"+u.toString().hashCode()+"-folder-fixture-0"
 @Test fun capturedAccountAndFolderPersistInActualWorkRequest() {
  val u=uri()
  Graph.repo.enqueueUploads(listOf(u),"folder-fixture",persist=false,expectedExternalAccount="fixture-a")
  val d=data(name(u)+"-external-fixture-a")
  assertEquals("fixture-a",d.getString(P.KEY_ACCOUNT))
  assertEquals("fixture-a",d.getString("transfer_account"))
  assertEquals("folder-fixture",d.getString(UploadWorker.KEY_FOLDER))
  assertEquals(u.toString(),d.getString(UploadWorker.KEY_URI))
 }
 @Test fun unrelatedCallerKeepsOriginalNameAndNoNewInput() {
  val u=uri();Graph.repo.enqueueUploads(listOf(u),"folder-fixture",persist=false)
  assertFalse(data(name(u)).keyValueMap.containsKey(P.KEY_ACCOUNT))
 }
 @Test fun twoPinnedAccountsDoNotDeduplicateIntoOneJob() {
  val u=uri()
  Graph.repo.enqueueUploads(listOf(u),"folder-fixture",persist=false,expectedExternalAccount="fixture-a")
  Graph.repo.enqueueUploads(listOf(u),"folder-fixture",persist=false,expectedExternalAccount="fixture-b")
  assertEquals("fixture-a",data(name(u)+"-external-fixture-a").getString(P.KEY_ACCOUNT))
  assertEquals("fixture-b",data(name(u)+"-external-fixture-b").getString(P.KEY_ACCOUNT))
 }
 @Test fun actualUploadWorkerRejectsSwitchedAccountBeforeReadingOrSending() = runBlocking {
  Accounts.setActive(ctx,"fixture-b")
  val worker=TestListenableWorkerBuilder<UploadWorker>(ctx).setInputData(workDataOf(
   P.KEY_ACCOUNT to "fixture-a",UploadWorker.KEY_URI to "content://unreadable-neutral-fixture/video",UploadWorker.KEY_FOLDER to "folder-fixture"
  )).build()
  val result=worker.doWork()
  assertEquals(ListenableWorker.Result.failure(workDataOf(UploadWorker.P_NAME to "External video","error" to P.CHANGED)),result)
 }
}
