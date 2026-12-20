package com.ghostsensei.drive.ui.web

import android.os.Bundle
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import com.ghostsensei.drive.Integrity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A website installed to the home screen: its own task and recents entry, no address bar, Shields on, site video fullscreen. Does not open the Ghost Drive app. */
class WebAppActivity : ComponentActivity() {
    private var st: BrowserState? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent?.dataString
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://")) || !Integrity.ok(this)) { finish(); return }
        val title = intent?.getStringExtra("gw_title")
        if (!title.isNullOrBlank()) runCatching { setTaskDescription(android.app.ActivityManager.TaskDescription(title)) }
        val state = BrowserState(this, WebStore(this), ephemeral = true)
        state.tabs[0].let { t -> t.url = url; t.pendingUrl = url }
        st = state
        setContent {
            val ctx = this@WebAppActivity
            val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> state.onFileResult(r.resultCode, r.data) }
            val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res -> state.onPermResult(res) }
            state.launchFile = { fileLauncher.launch(it) }
            state.launchPerms = { permLauncher.launch(it) }
            LaunchedEffect(Unit) {
                withContext(Dispatchers.IO) {
                    GhostShield.disabledLists = state.store.listOff.value.split(',').filter { it.isNotBlank() }.toSet()
                    if (!GhostShield.ready) GhostShield.load(ctx)
                }
            }
            val customActive = state.customView != null
            DisposableEffect(customActive) {
                var restore: (() -> Unit)? = null
                if (customActive) runCatching {
                    val prevOri = requestedOrientation
                    val lp = window.attributes
                    val prevCut = if (android.os.Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode else 0
                    val ctl = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                    requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    if (android.os.Build.VERSION.SDK_INT >= 28) { lp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES; window.attributes = lp }
                    ctl.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    ctl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                    restore = {
                        runCatching {
                            requestedOrientation = prevOri
                            ctl.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                            if (android.os.Build.VERSION.SDK_INT >= 28) { val l2 = window.attributes; l2.layoutInDisplayCutoutMode = prevCut; window.attributes = l2 }
                        }
                    }
                }
                onDispose { restore?.invoke() }
            }
            BackHandler {
                val t = state.tab
                when {
                    state.customView != null -> state.hideCustomView()
                    t.web?.canGoBack() == true -> t.web?.goBack()
                    else -> finish()
                }
            }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
                    val tab = state.tab
                    androidx.compose.runtime.key(tab.id) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { _ -> val w = state.ensureWeb(tab); (w.parent as? ViewGroup)?.removeView(w); w },
                        )
                    }
                }
                state.customView?.let { v ->
                    AndroidView(
                        modifier = Modifier.fillMaxSize().background(Color.Black),
                        factory = { c -> android.widget.FrameLayout(c).apply { setBackgroundColor(android.graphics.Color.BLACK); (v.parent as? ViewGroup)?.removeView(v); addView(v) } },
                    )
                }
                state.permReq?.let { r ->
                    val what = r.resources.joinToString(" and ") { if (it.contains("video")) "camera" else if (it.contains("audio")) "microphone" else "device access" }
                    AlertDialog(onDismissRequest = { state.answerPerm(false) },
                        title = { Text("Allow ${hostOf(r.origin.toString()) ?: "this site"}?") },
                        text = { Text("This site wants to use your $what.") },
                        confirmButton = { TextButton(onClick = { state.answerPerm(true) }) { Text("Allow") } },
                        dismissButton = { TextButton(onClick = { state.answerPerm(false) }) { Text("Block") } })
                }
                state.geoReq?.let { g ->
                    AlertDialog(onDismissRequest = { state.answerGeo(false) },
                        title = { Text("Allow ${hostOf(g.first) ?: g.first}?") },
                        text = { Text("This site wants to know your location.") },
                        confirmButton = { TextButton(onClick = { state.answerGeo(true) }) { Text("Allow") } },
                        dismissButton = { TextButton(onClick = { state.answerGeo(false) }) { Text("Block") } })
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { st?.dispose() }
        st = null
    }
}
