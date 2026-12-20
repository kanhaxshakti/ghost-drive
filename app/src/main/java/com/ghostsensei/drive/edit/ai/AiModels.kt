package com.ghostsensei.drive.edit.ai

import android.content.Context
import com.ghostsensei.drive.ai.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

/**
 * Open-source models for the AI photo tools, downloaded on first use (never in the APK) from Qualcomm AI Hub's public
 * asset bucket (no login, no licence click). Each URL serves a zip holding one .tflite; we resume the zip with HTTP
 * Range, extract the .tflite, check its SHA-256 (pinned, verified Nov 1 2026) and size, then delete the zip.
 */
object AiModels {
    data class Model(
        val id: String,
        val title: String,
        val urls: List<String>,
        val zipBytes: Long,
        val tflite: String,
        val tfliteBytes: Long,
        val sha256: Set<String>,
        val licence: String,
    ) {
        val sizeMb: Int get() = ((zipBytes + 999_999) / 1_000_000).toInt()
    }

    private const val HUB = "https://qaihub-public-assets.s3.us-west-2.amazonaws.com/qai-hub-models/models/"

    /** LaMa-Dilated inpainting (AI Erase, Expand). Input image 512×512×3 float 0..1 + mask 512×512×1 (1 = fill). */
    val LAMA = Model(
        id = "lama", title = "AI Erase (LaMa)",
        urls = listOf(
            HUB + "lama_dilated/releases/v0.65.0/lama_dilated-tflite-float.zip",
            HUB + "lama_dilated/releases/v0.64.0/lama_dilated-tflite-float.zip",
        ),
        zipBytes = 169_604_637, tflite = "lama_dilated.tflite", tfliteBytes = 182_646_320,
        sha256 = setOf("0d453a9a6fafdd52db8b11834799adc069b99465d1a65fc3df5b954773fa84d3"),
        licence = "Apache-2.0",
    )

    /** SegFormer-B0 ADE20K (150 classes, sky = 2). Input 512×512×3 float 0..1 → logits 128×128×150. */
    val SKY = Model(
        id = "sky", title = "AI Sky (SegFormer)",
        urls = listOf(
            HUB + "segformer_base/releases/v0.65.0/segformer_base-tflite-float.zip",
            HUB + "segformer_base/releases/v0.64.0/segformer_base-tflite-float.zip",
        ),
        zipBytes = 13_959_482, tflite = "segformer_base.tflite", tfliteBytes = 15_117_192,
        sha256 = setOf("b44c217df76d07f25fe28fd5210b5b40d13df16c8cd3cb81a2e99dc4c912b2f7"),
        licence = "Apache-2.0 (Qualcomm export); original SegFormer-B0 weights: NVIDIA licence (research/non-commercial)",
    )

    /** MiDaS v2 small depth, int8 (AI Bokeh). Input 256×256×3 uint8 (q = x/0.0048753 + 24) → 256×256 uint8 inverse depth. */
    val DEPTH = Model(
        id = "depth", title = "AI Bokeh depth (MiDaS)",
        urls = listOf(
            HUB + "midas/releases/v0.65.0/midas-tflite-w8a8.zip",
            HUB + "midas/releases/v0.64.0/midas-tflite-w8a8.zip",
        ),
        zipBytes = 15_337_900, tflite = "midas.tflite", tfliteBytes = 17_751_672,
        sha256 = setOf("b3f9de3ae1b2d0b1178f5097cb608b56021cda9dbfb255d14b6d4c0889fff85d"),
        licence = "MIT",
    )

    /** Modular optional edge AI pipeline descriptors (GFPGAN, U-2-Net / MobileSAM, Fast LCM / SDXL-Turbo). */
    val GFPGAN = Model(
        id = "gfpgan", title = "AI Face Restore (GFPGAN)",
        urls = listOf(HUB + "gfpgan/releases/v0.65.0/gfpgan-tflite-float.zip"),
        zipBytes = 135_000_000, tflite = "gfpgan_v1.4.tflite", tfliteBytes = 138_000_000,
        sha256 = emptySet(),
        licence = "Apache-2.0",
    )

    val U2NET_MOBILESAM = Model(
        id = "u2net_mobilesam", title = "AI Cutout (U-2-Net / MobileSAM)",
        urls = listOf(HUB + "mobilesam/releases/v0.65.0/mobilesam-tflite-float.zip"),
        zipBytes = 40_000_000, tflite = "u2net_mobilesam.tflite", tfliteBytes = 42_000_000,
        sha256 = emptySet(),
        licence = "Apache-2.0",
    )

    val LCM_SDXL_TURBO = Model(
        id = "lcm_sdxl_turbo", title = "AI Sky & Expand (Fast LCM / SDXL-Turbo)",
        urls = listOf(HUB + "sdxl_turbo/releases/v0.65.0/sdxl_turbo-tflite-w8a8.zip"),
        zipBytes = 980_000_000, tflite = "lcm_sdxl_turbo.tflite", tfliteBytes = 1_024_000_000,
        sha256 = emptySet(),
        licence = "OpenRAIL++ / Apache-2.0",
    )

    val ALL = listOf(LAMA, SKY, DEPTH)
    val OPTIONAL_PIPELINES = listOf(GFPGAN, U2NET_MOBILESAM, LCM_SDXL_TURBO)
    fun byId(id: String): Model? = ALL.firstOrNull { it.id == id } ?: OPTIONAL_PIPELINES.firstOrNull { it.id == id }

    fun dir(ctx: Context) = File(ctx.filesDir, "aimodels").apply { mkdirs() }
    fun file(ctx: Context, m: Model) = File(dir(ctx), m.tflite)
    fun isReady(ctx: Context, m: Model): Boolean = m.sha256.isNotEmpty() && file(ctx, m).let { it.exists() && (m.tfliteBytes <= 0L || it.length() == m.tfliteBytes) }
    fun delete(ctx: Context, m: Model) { file(ctx, m).delete(); File(dir(ctx), m.tflite + ".zip.part").delete() }

    private val lock = Mutex()
    private val http by lazy { OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build() }

    /**
     * Download (resumable) + verify. [progress] gets bytes done / total of the zip. Cancel by cancelling the coroutine;
     * the .part stays so the next try resumes. Throws AiToolException with a localized message on failure.
     */
    suspend fun ensure(ctx: Context, m: Model, progress: (Long, Long) -> Unit = { _, _ -> }): File = lock.withLock {
        if (m.sha256.isEmpty()) throw AiToolException("This optional model is not verified in this build.")
        val out = file(ctx, m)
        if (isReady(ctx, m)) return@withLock out
        withContext(Dispatchers.IO) {
            val free = dir(ctx).usableSpace
            if (free in 1 until (m.zipBytes + m.tfliteBytes + 50_000_000)) {
                val reqMb = (m.zipBytes + m.tfliteBytes) / 1_000_000
                throw AiToolException(tr(
                    "Not enough storage on phone: ~${reqMb} MB required for ${m.title}",
                    "Phone mein jagah kam hai: ${m.title} ke liye ~${reqMb} MB chahiye",
                    "फ़ोन में जगह कम है: ${m.title} के लिए ~${reqMb} MB चाहिए"
                ))
            }
            val part = File(dir(ctx), m.tflite + ".zip.part")
            var lastErr: Exception? = null
            for (url in m.urls) {
                try {
                    fetch(url, part, m.zipBytes, progress)
                    extract(part, m, out)
                    part.delete()
                    return@withContext
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: AiToolException) {
                    lastErr = e; part.delete()
                } catch (e: Exception) {
                    lastErr = e
                }
            }
            throw AiToolException(tr(
                "${m.title} download failed (check internet and try again). ${lastErr?.message ?: ""}".trim(),
                "${m.title} download nahi hua (internet check karo, phir dobara try karo). ${lastErr?.message ?: ""}".trim(),
                "${m.title} डाउनलोड नहीं हुआ (इंटरनेट जाँचें और फिर कोशिश करें)। ${lastErr?.message ?: ""}".trim()
            ))
        }
        out
    }

    private suspend fun fetch(url: String, part: File, expected: Long, progress: (Long, Long) -> Unit) {
        var have = if (part.exists()) part.length() else 0L
        if (have > expected) { part.delete(); have = 0 }
        if (have == expected && expected > 0) { progress(have, expected); return }
        val req = Request.Builder().url(url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}")
            val body = resp.body ?: throw java.io.IOException("empty")
            if (resp.code != 206) have = 0
            val total = if (resp.code == 206) have + body.contentLength() else body.contentLength().takeIf { it > 0 } ?: expected
            RandomAccessFile(part, "rw").use { raf ->
                raf.setLength(have); raf.seek(have)
                val buf = ByteArray(1 shl 16)
                var done = have; var lastTick = 0L
                body.byteStream().use { inp ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = inp.read(buf); if (n < 0) break
                        raf.write(buf, 0, n); done += n
                        val now = System.currentTimeMillis()
                        if (now - lastTick > 200) { lastTick = now; progress(done, total) }
                    }
                }
                progress(done, total)
                if (total > 0 && done < total) throw java.io.IOException("download cut at $done of $total")
            }
        }
    }

    private fun extract(zip: File, m: Model, out: File) {
        val tmp = File(out.parentFile, out.name + ".part")
        ZipFile(zip).use { zf ->
            val e = zf.entries().asSequence().firstOrNull { it.name.endsWith("/" + m.tflite) || it.name == m.tflite }
                ?: throw AiToolException(tr(
                    "${m.title}: model file not found in archive",
                    "${m.title}: model file zip mein nahi mila",
                    "${m.title}: मॉडल फ़ाइल ज़िप में नहीं मिली"
                ))
            val md = MessageDigest.getInstance("SHA-256")
            zf.getInputStream(e).use { inp -> tmp.outputStream().use { o ->
                val buf = ByteArray(1 shl 16)
                while (true) { val n = inp.read(buf); if (n < 0) break; md.update(buf, 0, n); o.write(buf, 0, n) }
            } }
            val sha = md.digest().joinToString("") { "%02x".format(it) }
            if (m.sha256.isNotEmpty() && sha !in m.sha256) {
                tmp.delete()
                throw AiToolException(tr(
                    "${m.title}: corrupted download (checksum mismatch)",
                    "${m.title}: download kharab nikla (checksum galat)",
                    "${m.title}: डाउनलोड खराब निकला (चेकसम गलत)"
                ))
            }
        }
        if (!tmp.renameTo(out)) { tmp.copyTo(out, overwrite = true); tmp.delete() }
    }
}

/** Failure with a localized message the user can read. */
class AiToolException(val userMessage: String) : Exception(userMessage)
