package com.ghostsensei.drive

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.sanitizeFileName
import com.ghostsensei.drive.td.AuthUi
import com.ghostsensei.drive.ui.DriveScreen
import com.ghostsensei.drive.ui.DriveViewModel
import com.ghostsensei.drive.ui.LoginScreen
import com.ghostsensei.drive.ui.ScrollPositionStore
import com.ghostsensei.drive.ui.SettingsScreen
import com.ghostsensei.drive.ui.UiEvent
import com.ghostsensei.drive.ui.theme.GhostTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

class MainActivity : ComponentActivity() {
    private val vm: DriveViewModel by viewModels()
    private val notifPerm = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {}

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("open_ai", false)) vm.showAiSheet.value = true
        com.ghostsensei.drive.ui.web.WebLaunch.offer(intent.getStringExtra("gw_url"), intent.getBooleanExtra("gw_standalone", false))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBundle("ghost_scroll_positions", ScrollPositionStore.saveToBundle())
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        ScrollPositionStore.restoreFromBundle(savedInstanceState.getBundle("ghost_scroll_positions"))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.getBundle("ghost_scroll_positions")?.let { ScrollPositionStore.restoreFromBundle(it) }
        enableEdgeToEdge()
        Graph.init(this)
        if (intent?.getBooleanExtra("open_ai", false) == true) vm.showAiSheet.value = true
        com.ghostsensei.drive.ui.web.WebLaunch.offer(intent?.getStringExtra("gw_url"), intent?.getBooleanExtra("gw_standalone", false) == true)
        if (!Integrity.ok(this)) {
            setContent {
                GhostTheme(Graph.prefs.theme.collectAsState().value) { com.ghostsensei.drive.ui.TamperScreen(onClose = { finishAffinity() }) }
            }
            return
        }
        com.ghostsensei.drive.update.UpdateManager.checkOnColdStart()
        com.ghostsensei.drive.ui.settings.AppLock.applySecureFlag(this)
        setContent {
            val theme by Graph.prefs.theme.collectAsState()
            val locked by com.ghostsensei.drive.ui.settings.AppLock.locked.collectAsState()
            // v2.9.45: api/terms state loads off the launch path; hold the splash until it is in,
            // so the first real screen decision is made with actual values (no login-screen flash).
            val secureReady by Graph.prefs.secureLoaded.collectAsState()
            val secureFailed by Graph.prefs.secureLoadFailed.collectAsState()
            GhostTheme(theme) {
                if (!secureReady && !secureFailed) com.ghostsensei.drive.ui.GhostSplash()
                else if (secureFailed) com.ghostsensei.drive.ui.SecureStoreErrorScreen(onRetry = { Graph.retrySecureLoad() })
                else if (locked) com.ghostsensei.drive.ui.settings.LockScreen() else {
                var crash by rememberSaveable { mutableStateOf(CrashReporter.pending(this@MainActivity)) }
                val crashText = crash
                if (crashText != null) {
                    CrashReportScreen(
                        crashText,
                        onCopy = { CrashReporter.copy(this@MainActivity, crashText); Toast.makeText(this@MainActivity, "Copied ✓", Toast.LENGTH_SHORT).show() },
                        onContinue = { CrashReporter.clear(this@MainActivity); crash = null },
                    )
                } else com.ghostsensei.drive.ui.theme.AppRootSurface {
                    val td by Graph.td.collectAsState()
                    val auth by (td?.auth ?: MutableStateFlow(AuthUi.Starting)).collectAsState()
                    var settings by rememberSaveable { mutableStateOf(false) }
                    var updatePage by rememberSaveable { mutableStateOf(false) }
                    val hasKeys by Graph.prefs.api.collectAsState()
                    val startupError by Graph.fatal.collectAsState()
                    val termsOk by Graph.prefs.termsAccepted.collectAsState()
                    val screen = com.ghostsensei.drive.ui.rootScreen(auth, hasKeys != null, termsOk, settings, startupError)
                    val screenStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                    val sessionStateKey = Graph.prefs.offlineGeneration()
                    androidx.compose.animation.AnimatedContent(
                        targetState = screen,
                        transitionSpec = { com.ghostsensei.drive.ui.Motion.fadeThrough() },
                        label = "root",
                    ) { s ->
                        when (s) {
                            0 -> com.ghostsensei.drive.ui.GhostSplash()
                            1 -> com.ghostsensei.drive.ui.RememberRoute(screenStates, "$sessionStateKey:drive") {
                                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                                val viewerOpen = vm.activeViewer.collectAsState().value != null
                                com.ghostsensei.drive.ui.v3.BackdropGate.Cover(viewerOpen)
                                if (com.ghostsensei.drive.ui.v3.LocalUiModeV3.current == com.ghostsensei.drive.ui.v3.UiModeV3.PREMIUM)
                                    com.ghostsensei.drive.ui.v3.PremiumDriveScreen(vm, onEvent = ::handle, onSettings = { settings = true })
                                else DriveScreen(vm, onEvent = ::handle, onSettings = { settings = true })
                                com.ghostsensei.drive.update.UpdatePopupHost(onOpen = { updatePage = true })
                                }
                            }
                            2 -> com.ghostsensei.drive.ui.RememberRoute(screenStates, "$sessionStateKey:settings") { if (com.ghostsensei.drive.ui.v3.LocalUiModeV3.current == com.ghostsensei.drive.ui.v3.UiModeV3.PREMIUM)
                                com.ghostsensei.drive.ui.v3.PremiumSettingsScreen(vm) { settings = false }
                            else SettingsScreen(vm) { settings = false } }
                            4 -> com.ghostsensei.drive.ui.TermsGateScreen(
                                onAccept = { Graph.prefs.acceptTerms() },
                                onLogout = { vm.logout { } },
                            )
                            else -> LoginScreen()
                        }
                    }
                    if (updatePage && screen == 1) com.ghostsensei.drive.update.UpdateScreen { updatePage = false }
                    if (screen == 1 || screen == 2) com.ghostsensei.drive.jobs.JobsPillHost(onOpenItem = { item -> settings = false; vm.open(item) })
                }
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) runCatching { notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }

    override fun onStart() {
        super.onStart()
        runCatching { com.ghostsensei.drive.ui.settings.AppLock.onStart() }
    }

    override fun onStop() {
        super.onStop()
        runCatching { com.ghostsensei.drive.ui.settings.AppLock.onStop() }
    }

    private fun uriFor(f: File) = FileProvider.getUriForFile(this, "$packageName.files", f)

    private fun handle(e: UiEvent) {
        try {
            when (e) {
                is UiEvent.OpenExternal -> {
                    val i = Intent(Intent.ACTION_VIEW).setDataAndType(uriFor(e.file), e.mime)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    startActivity(Intent.createChooser(i, e.name))
                }
                is UiEvent.Share -> {
                    val dir = File(cacheDir, "share").apply { deleteRecursively(); mkdirs() }
                    val copy = File(dir, sanitizeFileName(e.name))
                    e.file.copyTo(copy, overwrite = true)
                    val i = Intent(Intent.ACTION_SEND).setType(e.mime)
                        .putExtra(Intent.EXTRA_STREAM, uriFor(copy))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    startActivity(Intent.createChooser(i, "Share ${e.name}"))
                }
                is UiEvent.Toast -> Toast.makeText(this, e.text, Toast.LENGTH_SHORT).show()
            }
        } catch (ex: ActivityNotFoundException) {
            Toast.makeText(this, tr("No app found to open this file", "Is file ko kholne wala app nahi mila", "इस फ़ाइल को खोलने वाला ऐप नहीं मिला"), Toast.LENGTH_LONG).show()
        } catch (ex: Exception) {
            Toast.makeText(this, "Error: ${ex.message}", Toast.LENGTH_LONG).show()
        }
    }
}
