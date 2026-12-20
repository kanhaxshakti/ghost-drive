package com.ghostsensei.drive.ghostball

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.core.content.ContextCompat

/**
 * v2.9.19 Ghost Ball: shows Android's own screen-capture prompt for the copy layer (no UI of its own) and hands the
 * answer to [GhostBallService]. "A single app" is the choice that works; "Entire screen" is detected and refused.
 */
class GhostBallCaptureActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        // v2.9.20: no toast before the prompt (it repeated on every prompt); the one clear message comes only if the
        // prompt is cancelled or "Entire screen" is chosen (GhostBallService.onCopyRefused).
        val mpm = getSystemService(MediaProjectionManager::class.java)
        try {
            // Android 14+: the user-choice config keeps "Share one app" as the prompt's default
            val intent = if (Build.VERSION.SDK_INT >= 34) mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForUserChoice())
                else mpm.createScreenCaptureIntent()
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ)
        } catch (t: Throwable) {
            answer(RESULT_CANCELED, null)   // no prompt possible: tell the service (nothing stays on screen)
            finish()
        }
    }

    private fun answer(resultCode: Int, data: Intent?) {
        val i = Intent(this, GhostBallService::class.java).setAction(GhostBallService.ACTION_PROJECTION)
            .putExtra(GhostBallService.EXTRA_CODE, resultCode)
        if (resultCode == RESULT_OK && data != null) i.putExtra(GhostBallService.EXTRA_DATA, data)
        runCatching { ContextCompat.startForegroundService(this, i) }
    }

    @Deprecated("Activity result API of the platform Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ) answer(resultCode, data)
        finish()
        overridePendingTransitionCompat()
    }

    private fun overridePendingTransitionCompat() {
        @Suppress("DEPRECATION") runCatching { overridePendingTransition(0, 0) }
    }

    private companion object { const val REQ = 4473 }
}
