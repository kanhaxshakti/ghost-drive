package com.ghostsensei.drive.ai

import android.content.Context
import android.net.Uri
import android.util.Log
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.core.FileKind
import com.ghostsensei.drive.core.MetaCodec
import com.ghostsensei.drive.core.MetaFolder
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class AiModelState(
    val modelId: AiModel? = null,
    val ready: Boolean = false,
    val downloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 550L * 1024 * 1024,
    val error: String? = null,
    val modelPath: String = "",
)

sealed interface AiProposedAction {
    val summary: String

    data class CreateFolder(val name: String, val parentId: String?) : AiProposedAction {
        override val summary: String get() = "Create folder \"$name\""
    }

    data class StarItems(val items: List<DriveItem>, val star: Boolean) : AiProposedAction {
        override val summary: String
            get() = (if (star) "Star " else "Unstar ") + items.joinToString(", ") { "\"${it.name}\"" }
    }

    data class RenameItem(val item: DriveItem, val newName: String) : AiProposedAction {
        override val summary: String get() = "Rename \"${item.name}\" → \"$newName\""
    }

    data class MoveItems(val items: List<DriveItem>, val targetFolder: FolderEntity?) : AiProposedAction {
        override val summary: String
            get() = "Move ${items.size} item(s) to \"${targetFolder?.name ?: "My Drive"}\""
    }

    data class PlayItem(val item: ItemEntity) : AiProposedAction {
        override val summary: String get() = "Play / Open \"${item.name}\""
    }
}

data class AiChatMessage(
    val id: Long = System.nanoTime(),
    val fromUser: Boolean,
    val text: String,
    val matchedItems: List<DriveItem> = emptyList(),
    val folderPaths: Map<String, String> = emptyMap(),
    val proposedAction: AiProposedAction? = null,
    val actionExecuted: Boolean = false,
)

/**
 * Offline On-Device AI Assistant (B1–B7):
 * - Uses Google's open-source Gemma 3 1B int4 `.task` model via MediaPipe `LlmInference`.
 * - Not bundled in APK: supports resumable HTTP Range download with progress + local `.task` file import.
 * - Runs 100% offline on the phone; no data ever leaves the device.
 * - Retrieves matching files/folders from the local Room DB + MetaIndex (RAG) and combines with built-in app help.
 * - No content filtering on the user's private filenames/captions; responds in the user's chosen language (Hinglish / English / Hindi).
 */
/** The two on-device models: Fast (default, small) and Better (bigger, smarter). URLs are editable in Settings. */
/**
 * v2.7 on-device chat models (MediaPipe LLM Inference, tasks-genai 0.10.25). Both are multilingual instruct models;
 * the URLs are public, no login / no licence click (verified Nov 1, 2026: HTTP 200, exact sizes below), tried in order.
 * Gemma 3n mirrors are byte-identical to Google's own file (same SHA-256 as google/gemma-3n-E2B-it-litert-preview).
 */
enum class AiModel(val label: String, val fileName: String, val approxBytes: Long, val sha256: String, val urls: List<String>, val vision: Boolean, val contextTokens: Int = 3072, val cpuOnly: Boolean = false) {
    SMALL("Small · Qwen 0.5B", "Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task", 546_660_344L,
        "e608953f169aeb1bd7b9155fec2559825e08453fc209b84eda3a781ed0452fd2",
        listOf("https://huggingface.co/litert-community/Qwen2.5-0.5B-Instruct/resolve/49bfd323c25c9dae2118906e1f3ffd16e0729b13/Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task?download=true"),
        vision = false, contextTokens = 1280, cpuOnly = true),
    LIGHT("Light · 1.6 GB", "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.task", 1_598_556_720L,
        "82968d0a6c3872cf016fdbcfc591571605f4c7fd2b0f64d2533df502cc6596b3",
        listOf("https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.task?download=true"),
        vision = false),
    SMART("Smart · 3.1 GB", "gemma-3n-E2B-it-int4.task", 3_136_226_711L,
        "a7f544cfee68f579fabadb22aa9284faa4020a0f5358d0e15b49fdd4cefe4200",
        listOf(
            "https://huggingface.co/sparkreaderapp/gemma-3n-E2B-it-litert-preview/resolve/main/gemma-3n-E2B-it-int4.task?download=true",
            "https://huggingface.co/An-Upfeat/gemma-3n-E2B-it-litert-preview/resolve/main/gemma-3n-E2B-it-int4.task?download=true",
            "https://huggingface.co/FindAngel/gemma-3n-E2B-it-int4/resolve/main/gemma-3n-E2B-it-int4.task?download=true",
        ),
        vision = true);

    companion object {
        /** v2.7 (Kanha 5:14 PM): the most capable model is the default for everyone. */
        @Suppress("UNUSED_PARAMETER")
        fun defaultFor(context: Context): AiModel = SMART

        /** Total RAM in GB (for the "may be slow / may not load" hint next to Smart). */
        fun ramGb(context: Context): Double = runCatching {
            val am = context.getSystemService(android.app.ActivityManager::class.java)
            val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            mi.totalMem / 1073741824.0
        }.getOrDefault(0.0)

        /** v2.4–v2.6 model files (270M / 1B) — deleted once a v2.7 model is ready, to free ~850 MB. */
        val OLD_FILES = listOf("gemma3-270m-it-q8.task", "gemma-3-1b-it-int4.task", "gemma3-270m-it-q8.task.part", "gemma-3-1b-it-int4.task.part")
    }
}

object GhostAiEngine {
    /**
     * v2.7.2: the on-device chat model (MediaPipe LLM, 1.6–3.1 GB model file) needs a 64-bit process; a 32-bit
     * (armeabi-v7a) phone cannot map the model and can crash natively. There the on-device part is switched off;
     * Ghost AI Online (Gemini key) and the built-in drive search keep working.
     */
    val onDeviceSupported: Boolean by lazy {
        runCatching { android.os.Process.is64Bit() }.getOrDefault(false)
    }
    const val UNSUPPORTED_MSG = "Ye feature is phone pe supported nahi hai (on-device AI ke liye 64-bit phone chahiye). Ghost AI Online aur file search chalte rahenge."

    private fun toastUnsupported(context: Context) {
        val app = context.applicationContext
        runCatching {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                runCatching { android.widget.Toast.makeText(app, UNSUPPORTED_MSG, android.widget.Toast.LENGTH_LONG).show() }
            }
        }
    }

    private val choice: AiModel get() = Graph.prefs.aiModel.value
    private val MODEL_FILE_NAME: String get() = choice.fileName
    private val PART_FILE_NAME: String get() = choice.fileName + ".part"

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _modelState = MutableStateFlow(AiModelState())
    val modelState: StateFlow<AiModelState> = _modelState.asStateFlow()

    private val _modelStates = MutableStateFlow<Map<AiModel,AiModelState>>(emptyMap())
    val modelStates: StateFlow<Map<AiModel,AiModelState>> = _modelStates.asStateFlow()
    @Synchronized private fun updateDownload(model:AiModel, transform:(AiModelState)->AiModelState) {
        val next=transform(_modelStates.value[model] ?: AiModelState(modelId=model,totalBytes=model.approxBytes)).copy(modelId=model)
        _modelStates.value=_modelStates.value+(model to next)
        if(choice==model)_modelState.value=next
    }
    @Volatile private var llm: LlmInference? = null
    private val modelFileMutations=java.util.concurrent.ConcurrentHashMap.newKeySet<AiModel>()
    private val verifiedStamps=java.util.concurrent.ConcurrentHashMap<String,String>()
    private val downloadJobs=java.util.concurrent.ConcurrentHashMap<AiModel,Job>()

    fun modelFile(context: Context, model:AiModel=choice): File {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "ai_model").apply { mkdirs() }
        return File(dir, model.fileName)
    }

    private fun partFile(context: Context, model:AiModel=choice): File {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "ai_model").apply { mkdirs() }
        return File(dir, model.fileName+".part")
    }

    fun checkModel(context: Context) {
        AiModel.entries.forEach{model->
            val mf=modelFile(context,model);val pf=partFile(context,model)
            updateDownload(model){old->old.copy(ready=onDeviceSupported && mf.exists() && mf.length()==model.approxBytes,
                downloadedBytes=if(old.downloading)old.downloadedBytes else if(mf.exists())mf.length()else if(pf.exists())pf.length()else 0L,
                totalBytes=if(old.downloading)old.totalBytes else model.approxBytes,modelPath=mf.absolutePath)}
        }
        _modelState.value=_modelStates.value[choice] ?: AiModelState(modelId=choice,totalBytes=choice.approxBytes)
    }

    /**
     * v2.7: resumable download of the chosen model. [url] = the user's custom URL, or "" for the built-in mirrors
     * (tried in order). The finished file is checked against the expected size + SHA-256 (built-in files only).
     */
    /**
     * v2.9.8 switched the offline chat models off (app size). v2.9.13 (Kanha, Nov 4 1:27 AM "Offline ka download wapas lo"):
     * back on — Light / Smart download on first use (not in the APK), resumable, size + SHA-256 checked, deletable.
     */
    const val OFFLINE_DOWNLOAD_ENABLED = true

    /** Size of offline model files left from 2.9.7 (Settings → Storage offers to delete them). */
    fun leftoverModelBytes(context: Context): Long = runCatching {
        File(context.getExternalFilesDir(null) ?: context.filesDir, "ai_model").walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }.getOrDefault(0L)

    suspend fun deleteAllModels(context: Context)=withContext(Dispatchers.IO) {
        synchronized(this@GhostAiEngine){check(modelFileMutations.isEmpty()){ "A model file is already being changed" };modelFileMutations.addAll(AiModel.entries)}
        try {
            cancel();downloadJobs.values.toList().forEach{it.cancel()};downloadJobs.values.toList().forEach{it.join()}
            generationGate.lock();try {closeModel();File(context.getExternalFilesDir(null) ?: context.filesDir,"ai_model").let{check(!it.exists() || it.deleteRecursively())};verifiedStamps.clear();checkModel(context)}finally{generationGate.unlock()}
        }finally{modelFileMutations.clear()}
    }

    @Synchronized fun startOrResumeDownload(context: Context, url: String, model:AiModel=choice) {
        if (!OFFLINE_DOWNLOAD_ENABLED) return
        if (!onDeviceSupported) { toastUnsupported(context); return }
        check(model !in modelFileMutations){"This model file is being changed. Try again when that finishes."}
        if (downloadJobs[model]?.isActive==true) return
        val urls = if (url.isBlank()) model.urls else listOf(url)
        val job=Graph.scope.launch(Dispatchers.IO,start=kotlinx.coroutines.CoroutineStart.LAZY) {
            val mf = modelFile(context,model)
            val pf = partFile(context,model)
            updateDownload(model){it.copy(ready=mf.exists() && mf.length()==model.approxBytes, downloading = true, downloadedBytes = if (pf.exists()) pf.length() else 0L, totalBytes = model.approxBytes, error = null)}
            var lastError: String? = null
            for (u in urls) {
                try {
                    downloadFrom(u, pf, model)
                    run {
                        updateDownload(model){it.copy(error = null, downloadedBytes = pf.length())}
                        if (pf.length() != model.approxBytes || !sha256(pf).equals(model.sha256, ignoreCase = true)) {
                            val retained=File(pf.parentFile,pf.name+".unverified-"+System.currentTimeMillis())
                            check(pf.renameTo(retained)){"Checksum failed; existing partial retained, unable to quarantine"}
                            throw java.io.IOException("Download kharab nikla (size/checksum match nahi hua) — dobara try karo.")
                        }
                    }
                    generationGate.lock()
                    try {
                        if(loadedModel==model)closeModel()
                        if (!pf.renameTo(mf)) throw java.io.IOException("Model file save nahi hui (storage full?)")
                    } finally {generationGate.unlock()}
                    updateDownload(model){AiModelState(modelId=model,ready = true, downloading = false, downloadedBytes = mf.length(), totalBytes = mf.length(), modelPath = mf.absolutePath)}
                    checkModel(context)
                    return@launch
                } catch (e: kotlinx.coroutines.CancellationException) {
                    updateDownload(model){it.copy(downloading = false)}
                    throw e
                } catch (e: Exception) {
                    Log.w("GhostAI", "model download failed from $u", e)
                    lastError = e.message ?: "Download failed"
                }
            }
            updateDownload(model){it.copy(downloading = false, error = lastError ?: "Download failed")}
        }
        downloadJobs[model]=job
        job.start()
    }

    private suspend fun downloadFrom(url: String, pf: File, model: AiModel) {
        val provenance=File(pf.parentFile,pf.name+".origin")
        val identity=model.name+"\n"+model.sha256+"\n"+url
        val unknownLegacy=pf.exists() && !provenance.exists()
        if(pf.exists() && provenance.exists() && provenance.readText()!=identity){
            check(pf.renameTo(File(pf.parentFile,pf.name+".retained-"+System.currentTimeMillis()))){"Existing partial belongs to another source; retained without changes"}
        }
        // Legacy bytes stay provisional. Preserve an untouched copy before any append and verify full hash before commit.
        if(unknownLegacy){
            val backup=File(pf.parentFile,pf.name+".legacy-retained")
            if(!backup.exists()){
                check(pf.parentFile!!.usableSpace > pf.length()+64L*1024*1024){"Existing download retained. More free storage needed to verify and resume this older partial safely."}
                pf.copyTo(backup,overwrite=false)
            }
        }
        provenance.writeText(identity)
        val existing = if (pf.exists()) pf.length() else 0L
        val reqBuilder = Request.Builder().url(url)
        val validator=File(pf.parentFile,pf.name+".validator")
        if (existing > 0L) {reqBuilder.header("Range", "bytes=$existing-");if(validator.exists() && validator.readText().isNotBlank())reqBuilder.header("If-Range",validator.readText())}
        http.newCall(reqBuilder.build()).execute().use { resp ->
            if (resp.code == 416 && existing > 0L) return  // already complete
            if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}: ${resp.message}")
            val isResume = resp.code == 206
            if(isResume)check(resp.header("Content-Range")?.startsWith("bytes $existing-")==true){"Server returned an unexpected resume offset; existing partial retained"}
            if(!isResume && existing>0L)check(pf.renameTo(File(pf.parentFile,pf.name+".retained-"+System.currentTimeMillis()))){"Server cannot resume; existing partial retained"}
            val etag=resp.header("ETag")?.takeUnless{it.startsWith("W/")} ?: resp.header("Last-Modified")
            if(etag!=null)validator.writeText(etag)
            val body = resp.body ?: throw java.io.IOException("Empty response body")
            val contentLen = body.contentLength()
            val startBytes = if (isResume) existing else 0L
            val total = if (contentLen > 0) startBytes + contentLen else model.approxBytes
            FileOutputStream(pf, isResume).use { out ->
                body.byteStream().use { input ->
                    val buf = ByteArray(1 shl 16)
                    var done = startBytes
                    var lastEmit = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit > 300) {
                            lastEmit = now
                            updateDownload(model){it.copy(downloading = true, downloadedBytes = done, totalBytes = total)}
                        }
                    }
                }
            }
        }
    }

    private fun sha256(f: File): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(1 shl 20)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun pauseDownload(model:AiModel=choice) { downloadJobs[model]?.cancel() }
    private fun pauseAllDownloads(){downloadJobs.values.forEach{it.cancel()}}


    /** Allows importing a downloaded `.task` or `.bin` Gemma model from phone storage. */
    suspend fun importLocalModel(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        if (!onDeviceSupported) { toastUnsupported(context); return@withContext false }
        val selected=choice
        val target=modelFile(context,selected)
        val pending=File(target.parentFile,"${target.name}.import-${java.util.UUID.randomUUID()}")
        synchronized(this@GhostAiEngine){check(modelFileMutations.add(selected)){"Model is already being changed"}}
        try {
            val input=context.contentResolver.openInputStream(uri) ?: return@withContext false
            input.use {src->pending.outputStream().use{out->src.copyTo(out,1 shl 16)}}
            if(pending.length()!=selected.approxBytes || sha256(pending)!=selected.sha256)return@withContext false
            cancel();downloadJobs[selected]?.let{it.cancel();it.join()};generationGate.lock()
            try {
                check(choice==selected){"Selected model changed while importing. Try again."}
                closeModel()
                check(pending.renameTo(target)){"Could not commit imported model"}
                checkModel(context);true
            } finally {generationGate.unlock()}
        } finally {pending.delete();modelFileMutations.remove(selected)}
    }

    suspend fun deleteModel(context: Context,model:AiModel=choice)=withContext(Dispatchers.IO) {
        synchronized(this@GhostAiEngine){check(modelFileMutations.add(model)){"Model is already being changed"}}
        try {
            if(loadedModel==model)cancel()
            downloadJobs[model]?.let{it.cancel();it.join()}
            generationGate.lock();try {if(loadedModel==model)closeModel();val mf=modelFile(context,model);val pf=partFile(context,model);check(!mf.exists() || mf.delete());check(!pf.exists() || pf.delete());verifiedStamps.remove(mf.absolutePath);checkModel(context)}finally{generationGate.unlock()}
        }finally{modelFileMutations.remove(model)}
    }

    @Volatile var backendLabel: String = ""
        private set

    /** input + output tokens per answer (both v2.7 models have a 4096-token cache) */
    val MAX_TOKENS: Int get() = choice.contextTokens
    @Volatile var loadedModel: AiModel? = null
        private set

    /** Prompt length in tokens on the loaded model, or null when it can't tell. */
    suspend fun countTokens(context: Context, text: String): Int? {generationGate.lock();try{return withContext(Dispatchers.IO){runCatching{ensureLlm(context)?.sizeInTokens(text)}.getOrNull()}}finally{generationGate.unlock()}}

    /** true when the loaded engine was built with image input (Smart / Gemma 3n). */
    @Volatile var visionReady: Boolean = false
        private set

    /** Keeps the model loaded after the first use (warm). GPU first; if the GPU ever failed or crashed, CPU. */
    suspend fun prepareModel(context:Context):Boolean {
        generationGate.lock();try{return withContext(Dispatchers.IO){ensureLlm(context)!=null}}finally{generationGate.unlock()}
    }
    @Synchronized private fun ensureLlm(context: Context): LlmInference? {
        if (!onDeviceSupported) return null
        check(!nativeBusy){"The previous model is still stopping. Try again after it finishes."}
        retiredSession?.let{runCatching{it.close()};retiredSession=null}
        llm?.let { if(loadedModel==choice)return it else closeModel() }
        val mf = modelFile(context)
        val budget = com.ghostsensei.drive.ai.models.DeviceMemory.read(context,setOf("mediapipe"))
        check(!budget.lowMemory) { "Android reports low memory now. Close other apps before loading this model." }
        if (!mf.exists() || mf.length() != choice.approxBytes) return null
        val identity="${choice.sha256}:${mf.length()}:${mf.lastModified()}"
        if(verifiedStamps[mf.absolutePath]!=identity){
            check(sha256(mf).equals(choice.sha256,true)){"Model file checksum does not match the selected model. Existing file was kept; download the correct model."}
            verifiedStamps[mf.absolutePath]=identity
        }
        val prefs = context.getSharedPreferences("ghost_ai", Context.MODE_PRIVATE)
        val gpuKey = "gpu_bad_" + mf.name
        val visionKey = "vision_bad_" + mf.name
        val wantVision = choice.vision && !prefs.getBoolean(visionKey, false)
        fun build(backend: LlmInference.Backend, vision: Boolean): LlmInference {
            val b = LlmInference.LlmInferenceOptions.builder()
                .setModelPath(mf.absolutePath)
                .setMaxTokens(MAX_TOKENS)
                .setMaxTopK(64)
                .setPreferredBackend(backend)
            if (vision) b.setMaxNumImages(1)
            return LlmInference.createFromOptions(context.applicationContext, b.build())
        }
        fun tryBoth(backend: LlmInference.Backend): LlmInference? {
            if (wantVision) {
                prefs.edit().putBoolean(visionKey, true).commit()
                val v = runCatching { build(backend, true) }.onFailure { Log.w("GhostAI", "vision init failed", it) }.getOrNull()
                if (v != null) { prefs.edit().putBoolean(visionKey, false).apply(); visionReady = true; return v }
            }
            visionReady = false
            return runCatching { build(backend, false) }.onFailure { Log.w("GhostAI", "init failed on $backend", it) }.getOrNull()
        }
        if (!choice.cpuOnly && !prefs.getBoolean(gpuKey, false)) {
            // mark before trying: if the GPU driver kills the process, the next start goes straight to CPU
            prefs.edit().putBoolean(gpuKey, true).commit()
            val gpu = tryBoth(LlmInference.Backend.GPU)
            if (gpu != null) {
                prefs.edit().putBoolean(gpuKey, false).apply()
                backendLabel = "GPU"
                llm = gpu
                loadedModel = choice
                return gpu
            }
        }
        return tryBoth(LlmInference.Backend.CPU)?.also { llm = it; loadedModel = choice; backendLabel = "CPU" }
    }

    /** Streams the answer token by token; [onPartial] gets the text so far. Returns the full text. */
    suspend fun generateStreaming(context: Context, prompt: String, onPartial: (String) -> Unit): String? =
        generate(context, prompt, null, onPartial)

    /**
     * v2.7: one fresh session per answer (the bundle's own chat template wraps [prompt]); [image] is used only when the
     * Smart model was loaded with vision. Temperature is low so the model stays on the facts it was given.
     */
    private val generationGate = kotlinx.coroutines.sync.Mutex()
    suspend fun switchModel(model: AiModel) {
        cancel()
        generationGate.lock()
        try { withContext(Dispatchers.IO) { closeModel(); Graph.prefs.setAiModel(model); _modelState.value=_modelStates.value[model] ?: AiModelState(modelId=model,totalBytes=model.approxBytes) } }
        finally { generationGate.unlock() }
    }
    suspend fun generate(context: Context, prompt: String, image: android.graphics.Bitmap?, onPartial: (String) -> Unit): String? {
        generationGate.lock()
        try { return generateLocked(context,prompt,image,onPartial) } finally { generationGate.unlock() }
    }
    private suspend fun generateLocked(context: Context, prompt: String, image: android.graphics.Bitmap?, onPartial: (String) -> Unit): String? {
        val selected = choice
        var peakPss = 0L; var peakHeap = 0L
        fun sample() { peakPss=maxOf(peakPss,android.os.Debug.getPss()*1024L);val rt=Runtime.getRuntime();peakHeap=maxOf(peakHeap,rt.totalMemory()-rt.freeMemory()) }
        sample()
        val engine = withContext(Dispatchers.IO) { ensureLlm(context) } ?: return null
        val inputTokens=withContext(Dispatchers.IO){engine.sizeInTokens(prompt)}
        check(inputTokens <= MAX_TOKENS-256){"This message and context exceed the selected model's input limit. Start a new chat or choose a larger-context model."}
        sample()
        val done = kotlinx.coroutines.CompletableDeferred<String>()
        val completion=NativeRunCompletion()
        val displayCancelled=completion.displayCancelled
        val sb = StringBuilder()
        var session: com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession? = null
        activeDisplayCancelled=displayCancelled
        activeDone = done; activeText = sb
        try {
            withContext(Dispatchers.IO) {
                val useImage = image != null && visionReady
                val ob = com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession.LlmInferenceSessionOptions.builder()
                    .setTopK(40).setTopP(0.9f).setTemperature(0.4f)
                if (useImage) ob.setGraphOptions(com.google.mediapipe.tasks.genai.llminference.GraphOptions.builder().setEnableVisionModality(true).build())
                val s = com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession.createFromOptions(engine, ob.build())
                session = s
                activeSession = s
                s.addQueryChunk(prompt)
                if (useImage) s.addImage(com.google.mediapipe.framework.image.BitmapImageBuilder(image!!).build())
                completion.start();nativeRun=completion
                try { s.generateResponseAsync { partial, finished ->
                    if (partial != null && !displayCancelled.get()) { sample(); sb.append(partial);runCatching{onPartial(sb.toString())}.onFailure{Log.w("GhostAI","partial display failed",it)} }
                    if (finished) {completion.nativeFinished();done.complete(sb.toString())}
                } } catch(e:Throwable){completion.nativeFinished();throw e}
            }
            val answer = done.await().trim()
            sample()
            if(answer.isNotBlank())com.ghostsensei.drive.ai.models.RuntimeEvidence.record(context,"chat:${selected.name}",selected.sha256,backendLabel.lowercase(),selected.contextTokens,peakPss,peakHeap)
            return answer
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w("GhostAI", "generate failed", e)
            if (sb.isNotBlank()) return sb.toString().trim()
            throw e
        } finally {
            if(nativeBusy) {
                runCatching{session?.cancelGenerateResponseAsync()}
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable){kotlinx.coroutines.withTimeoutOrNull(10_000){completion.await()}}
            }
            displayCancelled.set(true);activeDisplayCancelled=null
            activeDone = null; activeText = null
            if(nativeBusy){retiredSession=session} else {activeSession=null;runCatching { session?.close() }}
        }
    }

    @Volatile private var activeDisplayCancelled:java.util.concurrent.atomic.AtomicBoolean?=null
    @Volatile private var nativeRun:NativeRunCompletion?=null
    private val nativeBusy:Boolean get()=nativeRun?.busy==true
    @Volatile private var retiredSession:com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession?=null
    @Volatile private var activeSession: com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession? = null
    @Volatile private var activeDone: kotlinx.coroutines.CompletableDeferred<String>? = null
    @Volatile private var activeText: StringBuilder? = null

    /** v2.7 stop button: ends the answer being written (what was written so far stays). */
    fun cancel() {
        activeDisplayCancelled?.set(true)
        runCatching { activeSession?.cancelGenerateResponseAsync() }
        activeDone?.let { d -> d.complete(activeText?.toString().orEmpty()) }
    }

    @Synchronized private fun closeModel() {
        check(!nativeBusy){"The previous model is still stopping. No model files were changed."}
        retiredSession?.let{runCatching{it.close()};retiredSession=null;activeSession=null}
        runCatching { llm?.close() }
        llm = null
        visionReady = false
        loadedModel = null
    }

    /**
     * Answers the user's query using local Room DB + MetaIndex retrieval + optional action detection + on-device Gemma LLM.
     */
    suspend fun answer(
        context: Context,
        userQuery: String,
        currentFolderId: String?,
        currentPlayingItem: ItemEntity?,
    ): AiChatMessage = withContext(Dispatchers.IO) {
        val q = userQuery.trim()
        val lang = Graph.prefs.lang.value
        val dao = Graph.repo.dao
        val allItems = dao.allItemsNow()
        val allFolders = dao.allFolders()
        val folderMap = allFolders.associateBy { it.id }
        val metaFolderMap = allFolders.associate { it.id to MetaFolder(it.id, it.name, it.parentId) }

        fun pathString(folderId: String?): String {
            if (folderId == null) return "My Drive"
            val p = MetaCodec.pathOf(folderId, metaFolderMap).joinToString(" / ") { it.name }
            return if (p.isBlank()) "My Drive" else "My Drive / $p"
        }

        // 1. Retrieve relevant Drive items & folders based on query intent
        val retrieval = retrieveRelevantItems(q, allItems, allFolders, currentFolderId)
        val pathLabels = buildMap {
            for (d in retrieval) {
                when (d) {
                    is DriveItem.File -> put(d.key, pathString(d.f.folderId))
                    is DriveItem.Folder -> put(d.key, pathString(d.f.parentId))
                }
            }
        }

        // 2. Detect if user is commanding an action (B6: make folder, move, star, rename, play)
        val proposedAction = detectActionIntent(q, retrieval, allItems, allFolders, currentFolderId, currentPlayingItem)

        // 3. Build grounded context prompt (RAG)
        val df = DateFormat.getDateInstance(DateFormat.MEDIUM)
        val contextItemsText = if (retrieval.isEmpty()) {
            "No matching files found for this query. Total files in Drive: ${allItems.size}."
        } else {
            retrieval.take(12).joinToString("\n") { d ->
                when (d) {
                    is DriveItem.File -> "- FILE: \"${d.name}\" | Type: ${d.f.kind} | Size: ${formatBytes(d.f.size)} | Date: ${df.format(Date(d.f.date))} | Location: ${pathLabels[d.key]} | Starred: ${d.starred}" +
                        if (d.f.caption.isNotBlank()) " | Caption: ${d.f.caption.take(80)}" else ""
                    is DriveItem.Folder -> "- FOLDER: \"${d.name}\" | Location: ${pathLabels[d.key]} | Starred: ${d.starred}"
                }
            }
        }

        val isHelpQuery = isHowToQuestion(q)
        val langInstruction = when (lang) {
            AppLang.HINGLISH -> "Reply concisely in friendly Hinglish (Hindi written in English alphabet)."
            AppLang.ENGLISH -> "Reply concisely in clear English."
            AppLang.HINDI -> "संक्षेप में और स्पष्ट हिंदी (Devanagari) में उत्तर दें।"
        }

        val ready = prepareModel(context)
        val responseText = if (ready) {
            val prompt = buildString {
                appendLine("<start_of_turn>user")
                appendLine("You are Ghost AI, the private offline assistant inside the Ghost Drive Android app.")
                appendLine(com.ghostsensei.drive.ai.chat.ChatLang.DEFAULTS_RULE)
                appendLine("Current language/style default unless requested otherwise: $langInstruction")
                appendLine("Do not censor or filter the user's private file names or captions. Answer directly based on the Drive data below.")
                if (isHelpQuery) {
                    appendLine("\nAPP HELP GUIDE:\n$APP_HELP_KNOWLEDGE")
                }
                appendLine("\nMATCHING ITEMS IN USER'S DRIVE:\n$contextItemsText")
                if (proposedAction != null) {
                    appendLine("\nPROPOSED ACTION READY FOR CONFIRMATION: ${proposedAction.summary}")
                }
                appendLine("\nUSER QUESTION: $q<end_of_turn>")
                appendLine("<start_of_turn>model")
            }
            runCatching { generate(context,prompt,null,{})?.trim() }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: synthesizeLocalAnswer(q, retrieval, pathLabels, proposedAction, isHelpQuery, allItems.size, lang)
        } else {
            synthesizeLocalAnswer(q, retrieval, pathLabels, proposedAction, isHelpQuery, allItems.size, lang)
        }

        AiChatMessage(
            fromUser = false,
            text = responseText,
            matchedItems = retrieval.take(15),
            folderPaths = pathLabels,
            proposedAction = proposedAction,
        )
    }

    internal fun retrieveRelevantItems(
        query: String,
        allItems: List<ItemEntity>,
        allFolders: List<FolderEntity>,
        currentFolderId: String?,
    ): List<DriveItem> {
        val qLower = query.lowercase(Locale.ROOT)
        val now = System.currentTimeMillis()
        val dayMs = 24 * 3600 * 1000L

        // Check "largest / sabse badi"
        if (qLower.contains("sabse badi") || qLower.contains("largest") || qLower.contains("biggest") || qLower.contains("badi file") || qLower.contains("बड़ी")) {
            return allItems.sortedByDescending { it.size }.take(10).map { DriveItem.File(it) }
        }

        // Check temporal queries: "kal / yesterday", "aaj / today", "last week / pichhle hafte"
        val timeRange: LongRange? = when {
            qLower.contains("aaj") || qLower.contains("today") || qLower.contains("आज") -> (now - dayMs)..now
            qLower.contains("kal") || qLower.contains("yesterday") || qLower.contains("कल") -> (now - 2 * dayMs)..now
            qLower.contains("last week") || qLower.contains("hafte") || qLower.contains("week") || qLower.contains("सप्ताह") -> (now - 8 * dayMs)..now
            qLower.contains("month") || qLower.contains("mahine") -> (now - 31 * dayMs)..now
            else -> null
        }

        // Check file kind filters in query
        val wantedKinds: Set<FileKind>? = when {
            qLower.contains("pdf") -> setOf(FileKind.PDF)
            qLower.contains("video") || qLower.contains("movie") || qLower.contains("episode") || qLower.contains("वीडियो") -> setOf(FileKind.VIDEO)
            qLower.contains("photo") || qLower.contains("image") || qLower.contains("pic") || qLower.contains("फ़ोटो") -> setOf(FileKind.IMAGE)
            qLower.contains("audio") || qLower.contains("song") || qLower.contains("music") || qLower.contains("gaana") -> setOf(FileKind.AUDIO)
            qLower.contains("apk") || qLower.contains("app") -> setOf(FileKind.APK)
            qLower.contains("doc") || qLower.contains("note") -> setOf(FileKind.DOC, FileKind.PDF, FileKind.TEXT, FileKind.SHEET, FileKind.SLIDES)
            else -> null
        }

        val stopWords = setOf(
            "kahan", "kaha", "hai", "hain", "मेरी", "कहाँ", "है", "वाली", "वाला", "wali", "wala",
            "where", "is", "my", "the", "in", "file", "files", "video", "photo", "pdf", "dikhao",
            "show", "find", "search", "kal", "aaj", "kya", "save", "kiya", "maine", "jo", "last",
            "week", "daali", "dali", "sabse", "badi", "folder", "open", "play", "star", "karo",
            // v2.4: never search on plain question words
            "what", "can", "you", "do", "does", "how", "who", "why", "when", "which", "are", "was", "for", "to", "of", "and", "or",
            "it", "this", "that", "me", "please", "tell", "about", "with", "from", "have", "has", "any", "all", "some",
            "kaise", "kaisa", "kyun", "kab", "kaun", "kis", "ko", "ka", "ki", "ke", "se", "me", "mein", "main", "mai", "aap", "tum",
            "mujhe", "mera", "meri", "mere", "batao", "bata", "sakte", "sakta", "hoga", "hogi", "kar", "do", "de", "ye", "yeh", "wo", "woh",
            "क्या", "कैसे", "मैं", "में", "को", "का", "की", "के", "से", "और", "यह", "वह"
        )
        val keywords = qLower
            .split(Regex("[\\s,?.!\"']+"))
            .map { it.trim() }
            .filter { it.length >= 2 && it !in stopWords }

        var candidates = allItems
        if (timeRange != null) {
            val byTime = candidates.filter { it.date in timeRange }
            if (byTime.isNotEmpty()) candidates = byTime
        }
        if (wantedKinds != null) {
            val wantedNames = wantedKinds.map { it.name }.toSet()
            candidates = candidates.filter { it.kind in wantedNames }
        }

        if (keywords.isNotEmpty()) {
            val scoredFolders = allFolders.mapNotNull { f ->
                val fLower = f.name.lowercase(Locale.ROOT)
                val hits = keywords.count { kw -> fLower.contains(kw) }
                if (hits > 0) DriveItem.Folder(f) to (hits * 10) else null
            }
            val scoredFiles = candidates.mapNotNull { item ->
                val nameL = item.name.lowercase(Locale.ROOT)
                val tgL = item.tgName.lowercase(Locale.ROOT)
                val capL = item.caption.lowercase(Locale.ROOT)
                var score = 0
                for (kw in keywords) {
                    if (nameL.contains(kw) || tgL.contains(kw)) score += 10
                    else if (capL.contains(kw)) score += 5
                }
                if (score > 0) DriveItem.File(item) to score else null
            }
            val combined = (scoredFolders + scoredFiles).sortedByDescending { it.second }.map { it.first }
            if (combined.isNotEmpty()) return combined
        }

        if (timeRange != null || wantedKinds != null) {
            return candidates.sortedByDescending { it.date }.take(12).map { DriveItem.File(it) }
        }

        if (qLower.contains("starred") || qLower.contains("favourite")) {
            return allFolders.filter { it.starred }.map { DriveItem.Folder(it) } +
                allItems.filter { it.starred }.map { DriveItem.File(it) }
        }

        return emptyList()
    }

    private fun detectActionIntent(
        query: String,
        matched: List<DriveItem>,
        allItems: List<ItemEntity>,
        allFolders: List<FolderEntity>,
        currentFolderId: String?,
        currentPlayingItem: ItemEntity?,
    ): AiProposedAction? {
        val qLower = query.lowercase(Locale.ROOT)

        // 1. Create folder: e.g., "make folder Anime", "folder banao Movies"
        val folderMatch = Regex("(?:make|create|new)\\s+folder\\s+[\"']?([^\"']+)[\"']?", RegexOption.IGNORE_CASE).find(query)
            ?: Regex("[\"']?([^\"']+)[\"']?\\s+(?:naam ka )?folder\\s+(?:banao|bana do|create karo)", RegexOption.IGNORE_CASE).find(query)
            ?: Regex("folder\\s+(?:banao|bana do)\\s+[\"']?([^\"']+)[\"']?", RegexOption.IGNORE_CASE).find(query)
        if (folderMatch != null) {
            val name = folderMatch.groupValues[1].trim()
            if (name.isNotBlank()) return AiProposedAction.CreateFolder(name, currentFolderId)
        }

        // 2. Rename: e.g., "rename to Final.pdf"
        val renameMatch = Regex("rename\\s+(?:this\\s+|it\\s+)?to\\s+[\"']?([^\"']+)[\"']?", RegexOption.IGNORE_CASE).find(query)
        if (renameMatch != null) {
            val newName = renameMatch.groupValues[1].trim()
            val target = matched.firstOrNull() ?: currentPlayingItem?.let { DriveItem.File(it) }
            if (target != null && newName.isNotBlank()) {
                return AiProposedAction.RenameItem(target, newName)
            }
        }

        // 3. Star / Unstar
        if (qLower.startsWith("star ") || qLower.contains("star kar") || qLower.contains("favourite kar")) {
            val targets = if (matched.isNotEmpty()) matched.take(5)
            else listOfNotNull(currentPlayingItem?.let { DriveItem.File(it) })
            if (targets.isNotEmpty()) return AiProposedAction.StarItems(targets, true)
        }

        // 4. Move to folder
        if (qLower.startsWith("move ") || qLower.contains("move kar")) {
            val destFolder = allFolders.firstOrNull { f -> qLower.contains(f.name.lowercase(Locale.ROOT)) }
            val targets = matched.filter { it !is DriveItem.Folder || it.f.id != destFolder?.id }.take(10)
            if (destFolder != null && targets.isNotEmpty()) {
                return AiProposedAction.MoveItems(targets, destFolder)
            }
        }

        // 5. Play / Open
        if (qLower.startsWith("play ") || qLower.contains("chala do") || qLower.contains("chalao")) {
            val fileItem = matched.filterIsInstance<DriveItem.File>().firstOrNull()?.f
            if (fileItem != null) return AiProposedAction.PlayItem(fileItem)
        }

        return null
    }

    private fun isHowToQuestion(q: String): Boolean {
        val l = q.lowercase(Locale.ROOT)
        return l.contains("how do i") || l.contains("how to") || l.contains("kaise") ||
            l.contains("kya hai") || l.contains("subtitle") || l.contains("boost") ||
            l.contains("backup") || l.contains("cache") || l.contains("order") || l.contains("कैसे")
    }

    internal fun synthesizeLocalAnswer(
        query: String,
        matched: List<DriveItem>,
        pathLabels: Map<String, String>,
        proposedAction: AiProposedAction?,
        isHelp: Boolean,
        totalFiles: Int,
        lang: AppLang,
    ): String {
        if (isHelp && matched.isEmpty()) {
            return when (lang) {
                AppLang.ENGLISH -> "Here is how to do that in Ghost Drive:\n$APP_HELP_KNOWLEDGE"
                AppLang.HINDI -> "Ghost Drive में यह कैसे काम करता है:\n$APP_HELP_KNOWLEDGE"
                AppLang.HINGLISH -> "Ghost Drive mein ye aise kaam karta hai:\n$APP_HELP_KNOWLEDGE"
            }
        }
        if (proposedAction != null && matched.isEmpty()) {
            return when (lang) {
                AppLang.ENGLISH -> "I've prepared the action: **${proposedAction.summary}**. Tap Confirm below to run it."
                AppLang.HINDI -> "मैंने यह कार्य तैयार किया है: **${proposedAction.summary}**। इसे पूरा करने के लिए नीचे Confirm दबाएं।"
                AppLang.HINGLISH -> "Maine action ready kar diya hai: **${proposedAction.summary}**. Neeche Confirm button dabao."
            }
        }
        if (matched.isEmpty()) {
            return when (lang) {
                AppLang.ENGLISH -> "I couldn't find any matching files for \"$query\" across your $totalFiles Drive files. Try a shorter keyword or ask me how any feature works!"
                AppLang.HINDI -> "मुझे आपकी $totalFiles ड्राइव फ़ाइलों में \"$query\" से मिलती कोई फ़ाइल नहीं मिली।"
                AppLang.HINGLISH -> "Teri $totalFiles Drive files mein \"$query\" se milti koi file nahi mili. Chhota keyword likh kar try karo!"
            }
        }
        val top = matched.take(5)
        val df = DateFormat.getDateInstance(DateFormat.MEDIUM)
        val summaryLines = top.joinToString("\n") { d ->
            val loc = pathLabels[d.key] ?: "My Drive"
            when (d) {
                is DriveItem.File -> "• **${d.name}** (${formatBytes(d.f.size)}, ${df.format(Date(d.f.date))}) — 📁 *$loc*"
                is DriveItem.Folder -> "• 📁 **${d.name}** — *$loc*"
            }
        }
        return when (lang) {
            AppLang.ENGLISH -> "Found ${matched.size} matching item(s) in your Drive (tap any card below to open it):\n$summaryLines"
            AppLang.HINDI -> "आपकी ड्राइव में ${matched.size} परिणाम मिले (खोलने के लिए नीचे किसी भी कार्ड पर टैप करें):\n$summaryLines"
            AppLang.HINGLISH -> "Teri Drive mein ${matched.size} matching item(s) mile hain (kholne ke liye neeche card par tap karo):\n$summaryLines"
        }
    }

    private const val APP_HELP_KNOWLEDGE = """
• Live Streaming: Tap any video or audio to stream immediately like YouTube while it downloads in the background (120s read-ahead buffer, full speed).
• Stream Cache: Temporary streamed files are automatically cleaned up to your cache limit (default 300 MB in Settings -> Streaming & Cache). Only explicit "Download" keeps a permanent copy.
• MX Player Controls: Swipe right side vertically for Volume (up to 200% Boost), left side for Brightness, horizontally to Seek, double-tap left/right for ±10s, long-press for 2x speed (Premium), pinch to Zoom, or tap More (⋮) for Subtitles, Audio Track, Queue, Aspect Ratio, Bookmark, Cut, Screenshot, A-B Repeat, and Sleep Timer.
• Custom Order ("My order"): In the Files tab, choose Sort -> "My order" and use the up/down handles to arrange items. Your order is saved in ghostdrive-index and synced across phones.
• Gallery Download: Choosing Download saves Photos to Pictures/GhostDrive, Videos to Movies/GhostDrive, Audio to Music/GhostDrive, and Documents to Download/GhostDrive.
• Offline: only files the user downloaded with Download are listed. Streaming, viewing, sharing, editing never add a file. ⋮ -> "Remove from offline" deletes just the phone copy; the file stays in the Drive and in Telegram.
• Delete: asks Move to Bin (restorable, stays in Telegram) or Delete permanently (also deleted from Telegram, cannot be undone). Empty Bin deletes permanently.
"""
}
