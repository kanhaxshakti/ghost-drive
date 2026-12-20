package com.ghostsensei.drive

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.impl.WorkManagerImpl
import androidx.work.testing.WorkManagerTestInitHelper
import com.ghostsensei.drive.data.DriveRepository
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.work.DownloadWorker
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * v2.9.45: explicit downloads / Save-to-device are DURABLE WorkManager jobs (survive Back / app
 * backgrounding / process restart - persistence itself is WorkManager's contract). This test covers
 * the executable part on the JVM: enqueue state + input data, KEEP de-dupe of a re-tap, the
 * cancel path covering BOTH unique names, and re-enqueue after cancel (the retry path).
 */
@RunWith(RobolectricTestRunner::class)
class DownloadWorkerLifecycleTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Suppress("RestrictedApi") // androidx internal; lint-only restriction, needed to assert input Data
    private fun specInput(wm: WorkManager, uniqueName: String): Data {
        val dao = (wm as WorkManagerImpl).workDatabase.workSpecDao()
        val id = dao.getWorkSpecIdAndStatesForName(uniqueName).single().id
        return dao.getWorkSpec(id)!!.input
    }

    private fun item(id: Long) = ItemEntity(
        messageId = id, date = 1L, kind = "video", tgName = "v$id.mp4", mime = "video/mp4",
        size = 1000L, caption = "", fileId = 7, thumbFileId = null, mini = null,
        width = 0, height = 0, duration = 0, isForward = false,
    )

    @Before fun setup() {
        WorkManagerTestInitHelper.initializeTestWorkManager(ctx, Configuration.Builder().build())
        Graph.init(ctx)   // Robolectric: secure state loads synchronously
    }

    @Test fun offlineSaveWorkEnqueuesUniqueAndSurvivesRetap() {
        val wm = WorkManager.getInstance(ctx)
        Graph.repo.enqueueOfflineSave(item(42))
        val infos = wm.getWorkInfosForUniqueWork(DriveRepository.offWorkName(42)).get()
        assertEquals(1, infos.size)
        assertEquals(WorkInfo.State.ENQUEUED, infos[0].state)
        // WorkInfo has no inputData in work-runtime 2.9.1; read the persisted WorkSpec instead.
        val input = specInput(wm, DriveRepository.offWorkName(42))
        assertEquals(42L, input.getLong(DownloadWorker.KEY_MSG, -1L))
        assertEquals(DownloadWorker.MODE_OFFLINE, input.getString(DownloadWorker.KEY_MODE))
        // A re-tap while the job exists must NOT queue a second copy (ExistingWorkPolicy.KEEP).
        Graph.repo.enqueueOfflineSave(item(42))
        assertEquals(1, wm.getWorkInfosForUniqueWork(DriveRepository.offWorkName(42)).get().size)
    }

    @Test fun cancelCoversBothNamesAndReenqueueWorks() {
        val wm = WorkManager.getInstance(ctx)
        Graph.repo.enqueueDownload(item(43))
        Graph.repo.enqueueOfflineSave(item(43))
        // Same message, two kinds of transfer: both enqueued, no name collision.
        assertEquals(1, wm.getWorkInfosForUniqueWork(DriveRepository.downWorkName(43)).get().size)
        assertEquals(1, wm.getWorkInfosForUniqueWork(DriveRepository.offWorkName(43)).get().size)
        // The ViewModel cancel path cancels BOTH names (DriveViewModel.kt:382-383).
        wm.cancelUniqueWork(DriveRepository.downWorkName(43))
        wm.cancelUniqueWork(DriveRepository.offWorkName(43))
        assertEquals(WorkInfo.State.CANCELLED, wm.getWorkInfosForUniqueWork(DriveRepository.downWorkName(43)).get()[0].state)
        assertEquals(WorkInfo.State.CANCELLED, wm.getWorkInfosForUniqueWork(DriveRepository.offWorkName(43)).get()[0].state)
        // Retry after cancel: a fresh enqueue is accepted (cancelled work does not block KEEP).
        Graph.repo.enqueueOfflineSave(item(43))
        assertEquals(WorkInfo.State.ENQUEUED, wm.getWorkInfosForUniqueWork(DriveRepository.offWorkName(43)).get()[0].state)
    }
}
