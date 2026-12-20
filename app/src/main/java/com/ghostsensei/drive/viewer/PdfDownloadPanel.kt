package com.ghostsensei.drive.viewer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * v2.9.45: the PDF full-download panel (progress + minimize, or error + retry + explicit live fallback),
 * pulled out of the viewer so tests can render it with neutral fixtures. Behavior and wording unchanged.
 *
 * [doneBytes]/[totalBytes]: <=0 total means "size unknown" (spinner instead of a bar).
 * [failed]: shows the failed state instead of progress; [error] is its optional detail suffix.
 */
@Composable
internal fun PdfDownloadPanel(
    doneBytes: Long,
    totalBytes: Long,
    failed: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onReadLive: () -> Unit,
    onMinimize: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (failed) {
            Text(pdfTr("PDF download failed", "PDF download nahi hua", "PDF \u0921\u093e\u0909\u0928\u0932\u094b\u0921 \u0928\u0939\u0940\u0902 \u0939\u0941\u0906") + (error?.let { ": $it" } ?: ""), modifier = Modifier.testTag("pdf_dl_error"))
            Spacer(Modifier.height(10.dp))
            TextButton(onClick = onRetry, modifier = Modifier.testTag("pdf_dl_retry")) { Text("Retry") }
            TextButton(onClick = onReadLive, modifier = Modifier.testTag("pdf_dl_live")) { Text("Read live pages instead") }
        } else {
            if (totalBytes > 0) {
                val frac = (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
                LinearProgressIndicator(progress = { frac }, modifier = Modifier.width(220.dp).testTag("pdf_dl_bar"))
                Spacer(Modifier.height(10.dp))
                Text(
                    "Downloading PDF… ${"%.1f".format(doneBytes / 1_048_576.0)} of ${"%.1f".format(totalBytes / 1_048_576.0)} MB",
                    modifier = Modifier.testTag("pdf_dl_progress_text"),
                )
            } else {
                CircularProgressIndicator(modifier = Modifier.testTag("pdf_dl_spinner"))
                Spacer(Modifier.height(10.dp))
                Text("Downloading PDF…", modifier = Modifier.testTag("pdf_dl_progress_text"))
            }
            Spacer(Modifier.height(10.dp))
            // Minimize: the durable offline worker + its notification keep the download going.
            TextButton(onClick = onMinimize, modifier = Modifier.testTag("pdf_dl_minimize")) { Text("Minimize (download continues)") }
        }
    }
}

/** v2.9.49: panel strings follow the app language (English mode was showing Hinglish). */
private fun pdfTr(en: String, hing: String, hi: String): String =
    runCatching { com.ghostsensei.drive.ai.tr(en, hing, hi) }.getOrDefault(en)
