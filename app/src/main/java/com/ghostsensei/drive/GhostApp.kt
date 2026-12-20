package com.ghostsensei.drive

import android.app.Application
import com.ghostsensei.drive.work.Notifications

import kotlinx.coroutines.launch

class GhostApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
        Graph.init(this)
        getSharedPreferences("ai-answer-seen",0).let{p->if(!p.contains("enabled-at"))p.edit().putLong("enabled-at",System.currentTimeMillis()).commit()}
        Graph.prefs.applySavedLocale()
        // v2.9.9: live remote content (config/flags, texts, notes, theme/icon packs, bots list) — verified, with rollback
        com.ghostsensei.drive.update.LiveContent.start(this)
        Notifications.createChannels(this)
        // an AI answer cut off by the process dying is marked, not left "writing" forever
        Graph.scope.launch { runCatching { com.ghostsensei.drive.ai.AiChat.dao.failInterrupted("\n\nAnswer interrupted when the app process stopped. Retry to continue.") } }
        // v2.9.22 "Photo samjho": keep the on-phone content index growing in the background (Wi-Fi, battery not low)
        Graph.scope.launch { runCatching { com.ghostsensei.drive.ai.ContentIndex.schedule(this@GhostApp, kick = true) } }
        // v2.4: low-quality copies are gone — drop any v2.3 copy job still queued, so none ever starts
        // (v2.6: off the main thread — WorkManager's first init opens its database)
        Graph.scope.launch { runCatching { androidx.work.WorkManager.getInstance(this@GhostApp).cancelAllWorkByTag("rend") } }
        // v2.7: AI image creation (Stable Diffusion) is removed — free its ~2 GB model, the downloaded engine libs and any queued job
        Graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { LegacyCleanup.run(this@GhostApp); runCatching { LegacyCleanup.runWebLink(this@GhostApp) }; runCatching { LegacyCleanup.runAiSubs(this@GhostApp) }; runCatching { LegacyCleanup.runWebBrowser(this@GhostApp) } }
        // v2.9.8: when the app goes to the background, throw away what was streamed (the app keeps no files).
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var started = 0
            override fun onActivityStarted(a: android.app.Activity) { started++ }
            override fun onActivityStopped(a: android.app.Activity) {
                started = (started - 1).coerceAtLeast(0)
                if (started == 0) Graph.scope.launch {
                    kotlinx.coroutines.delay(5_000)
                    if (started == 0) runCatching { Graph.repo.trimCache() }
                }
            }
            override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
            override fun onActivityResumed(a: android.app.Activity) {}
            override fun onActivityPaused(a: android.app.Activity) {}
            override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) {}
        })
    }
}
