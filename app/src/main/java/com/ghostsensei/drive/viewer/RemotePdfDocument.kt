package com.ghostsensei.drive.viewer

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.core.PartMap
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.player.FileStreamGateway
import com.ghostsensei.drive.player.TdFileGateway
import kotlinx.coroutines.*

/**
 * Demand-loaded incremental/range-backed PDF reader.
 * Never blocks waiting for an entire 60MB+ PDF file to download before showing Page 1 —
 * opens a seekable proxy file descriptor backed by [PdfRangeReader] (including multi-part split PDFs via [SplitPdfGateway])
 * and immediately streams Page 1 and the sliding-window page cache.
 */
@Composable
internal fun RemotePdfDocument(item: ItemEntity, onFallback: () -> Unit) {
    var attempt by remember(item.messageId) { mutableIntStateOf(0) }
    key(item.messageId, attempt) {
        val diagnostics = remember { PdfDiagnostics() }
        var rangeReader by remember { mutableStateOf<PdfRangeReader?>(null) }
        var failed by remember { mutableStateOf(false) }
        var diagnosticText by remember { mutableStateOf<String?>(null) }
        val opened by produceState<Result<PdfProxySource>?>(null, item.messageId) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            var gateway: TdFileGateway? = null
            var source: PdfProxySource? = null
            try {
                value = withContext(Dispatchers.IO) {
                    runCatching {
                        diagnostics.record(PdfDiagnostics.Stage.RESOLVE)
                        val td = Graph.td.value ?: error("Telegram not connected")
                        val access = TdFileGateway(td, scope, onReadError = { op, code -> diagnostics.telegramFailure(op, code) }).also { gateway = it }
                        val parts = Graph.repo.splitParts(item.messageId)
                        val reader = if (parts.isNotEmpty()) {
                            val sizes = Graph.repo.partSizes(parts)
                            val partIds = parts.map { p -> access.resolve(p.messageId, Graph.repo.partFileId(p)) }
                            val splitGw = SplitPdfGateway(access, partIds, sizes)
                            PdfRangeReader(splitGw, fileId = 1, size = sizes.sum(), diagnostics = diagnostics).also {
                                it.prefetchHeadIfNeeded()
                                rangeReader = it
                            }
                        } else {
                            val id = access.resolve(item.messageId, item.fileId)
                            if (id == 0) error("PDF not found")
                            val size = access.size(id).takeIf { it > 0 } ?: item.size
                            PdfRangeReader(access, id, size, diagnostics = diagnostics).also {
                                it.prefetchHeadIfNeeded()
                                rangeReader = it
                            }
                        }
                        diagnostics.record(PdfDiagnostics.Stage.PROXY_OPEN)
                        PdfProxySource.open(Graph.app, reader).also { source = it }
                    }.onFailure { diagnostics.failure(PdfDiagnostics.Stage.FAILED, it) }
                }
                awaitCancellation()
            } finally {
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { source?.close() }
                    gateway?.close()
                    scope.cancel()
                }
            }
        }
        LaunchedEffect(opened?.isFailure) { if (opened?.isFailure == true) failed = true }
        diagnosticText?.let { text ->
            AlertDialog(
                onDismissRequest = { diagnosticText = null },
                title = { Text("PDF diagnostics (local only)") },
                text = { SelectionContainer { Text(text, modifier = Modifier.verticalScroll(rememberScrollState())) } },
                confirmButton = { TextButton(onClick = { diagnosticText = null }) { Text("Close") } },
            )
        }
        Box(Modifier.fillMaxSize()) {
            if (failed) {
                Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
                    Text("Live PDF could not open. The whole file has not been requested automatically.")
                    TextButton(onClick = { attempt++ }) { Text("Retry live pages") }
                    TextButton(onClick = {
                        diagnostics.record(PdfDiagnostics.Stage.WHOLE_FILE_CHOSEN)
                        onFallback()
                    }) { Text("Download whole PDF instead") }
                    // v2.9.42: the terminal lines first - one screenshot of this screen now carries the cause.
                    SelectionContainer { Text(diagnostics.tailSummary()) }
                    Spacer(Modifier.height(10.dp))
                    SelectionContainer { Text(diagnostics.summary()) }
                }
            } else {
                val source = opened?.getOrNull()
                if (source == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { PdfLoading() }
                } else {
                    val rr = rangeReader
                    PdfDocumentView(
                        key = source,
                        openDescriptor = { source.descriptor },
                        onOpenError = { failed = true },
                        interruptPending = { source.interruptPending() },
                        readIsHealthy = { source.readIsHealthy() },
                        diagnostics = diagnostics,
                        // True page heights from the document's own page tree, read over live byte ranges.
                        // Structural reads are LOW priority (never stall the visible page) and cancel-aware;
                        // a read that loses the download window to page traffic is retried a few times.
                        parseGeometry = { count ->
                            withContext(Dispatchers.IO) {
                                val reader = rr
                                if (reader == null) {
                                    null
                                } else {
                                    var dims: List<PdfPageDims>? = null
                                    var tries = 0
                                    while (dims == null && tries < 3 && coroutineContext.isActive) {
                                        tries++
                                        dims = runCatching {
                                            PdfBoxParser.parse({ off, len -> reader.readLowPriority(off, len) }, reader.size, count) { coroutineContext.isActive }
                                        }.getOrNull()
                                        if (dims == null && tries < 3) kotlinx.coroutines.delay(800)
                                    }
                                    dims
                                }
                            }
                        },
                    )
                }
            }
            TextButton(onClick = {
                diagnosticText = "App " + com.ghostsensei.drive.BuildConfig.VERSION_NAME + "\n" + diagnostics.summary()
            }, modifier = Modifier.align(Alignment.TopEnd)) { Text("Diagnostics") }
        }
    }
}

