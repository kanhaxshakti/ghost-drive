package com.ghostsensei.drive

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Crash reports he can see: any crash is written to a file before the app dies, and the next launch
 * shows it once (with a Copy button) so he can send it on WhatsApp.
 */
object CrashReporter {
    private fun file(ctx: Context) = File(ctx.filesDir, "crash/last-crash.txt")

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                val info = runCatching { app.packageManager.getPackageInfo(app.packageName, 0) }.getOrNull()
                val head = "Ghost Drive ${info?.versionName} (${if (Build.VERSION.SDK_INT >= 28) info?.longVersionCode else 0})\n" +
                    "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL} · ${Build.SUPPORTED_ABIS.joinToString()}\n" +
                    "Time: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())} · thread ${thread.name}\n\n"
                file(app).apply { parentFile?.mkdirs() }.writeText(head + sw.toString().take(60_000))
            }
            previous?.uncaughtException(thread, e)
        }
    }

    fun pending(ctx: Context): String? = file(ctx).takeIf { it.exists() }?.let { runCatching { it.readText() }.getOrNull() }

    fun clear(ctx: Context) { runCatching { file(ctx).delete() } }

    fun copy(ctx: Context, text: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("Ghost Drive crash", text))
    }
}

/** v2.9.49: crash screen follows the app language (was always Hinglish + English together). */
private fun crashText(): String = runCatching {
    com.ghostsensei.drive.ai.tr(
        "The app closed unexpectedly last time. Tap Copy and send this text on WhatsApp; it will be fixed.",
        "Pichli baar app band ho gaya tha. \"Copy\" daba ke ye text WhatsApp pe bhej do, fix ho jayega.",
        "पिछली बार ऐप बंद हो गया था। \"Copy\" दबाकर यह टेक्स्ट WhatsApp पर भेज दें, ठीक हो जाएगा।",
    )
}.getOrDefault("The app closed unexpectedly last time. Tap Copy and send this text on WhatsApp; it will be fixed.")

@Composable
fun CrashReportScreen(text: String, onCopy: () -> Unit, onContinue: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp)) {
            Text("Crash report", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(6.dp))
            Text(
                crashText(),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            Surface(Modifier.weight(1f).fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
                SelectionContainer {
                    Text(text, Modifier.verticalScroll(rememberScrollState()).padding(12.dp), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onCopy, modifier = Modifier.weight(1f)) { Text("Copy") }
                OutlinedButton(onClick = onContinue, modifier = Modifier.weight(1f)) { Text("Continue / Aage") }
            }
        }
    }
}
