package com.ghostsensei.drive.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.data.ItemEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * v2.9.22 "Photo samjho" (Kanha 8:14 AM Nov 5: "mandir gaya tha uski saari pictures ka naam batao" → all of them).
 *
 * A small content index of the drive's photos and videos, built ON THE PHONE ONLY:
 *  - for each photo / video the small Telegram thumbnail (a few KB, the same one the lists show) is read with the
 *    phone's own image labeler (objects / scenes: Temple, Person, Sky, Food…), text recognition (words in the image)
 *    and face count. For a photo whose original is on the phone, its EXIF "taken on" date and GPS place come too.
 *  - nothing is sent anywhere: no photo, no thumbnail, no label leaves the phone. That's why it's ON by default
 *    (Settings › Ghost AI › "Photo samjho (AI)" turns it off and deletes the index).
 *  - background, incremental and resumable: only new files are looked at, the index is saved every 25 files, a run
 *    stops after [BATCH] files and the next run continues. It runs only on Wi-Fi (thumbnails come from Telegram)
 *    and when the battery is not low.
 * Ghost AI's search (DriveQueryEngine) then matches words against these labels too, with Hinglish/Hindi words
 * mapped to the labeler's English ones ("mandir" → temple, shrine…). Pure parts are JVM-tested (GhostAiV2922Test).
 */
object ContentIndex {
    const val VERSION = 1
    const val FILE = "content_index_v1.json"
    private const val PREFS = "ghost_content_index"
    private const val KEY_ON = "photo_understand_on"

    data class Entry(
        val id: Long,
        val labels: List<String>,
        val text: String = "",
        val faces: Int = 0,
        val takenAt: Long = 0L,
        val lat: Double? = null,
        val lon: Double? = null,
        val ver: Int = VERSION,
    ) {
        /** What search reads: labels (+ their Hinglish words), the text in the image, "people"/"selfie" hints. */
        fun hay(): String = buildString {
            labels.forEach { l -> append(l.lowercase(Locale.ROOT)).append(' '); ContentWords.hindiFor(l).forEach { append(it).append(' ') } }
            if (faces == 1) append("person selfie face ")
            if (faces >= 2) append("people group log ")
            if (text.isNotBlank()) append(text.lowercase(Locale.ROOT)).append(' ')
        }.trim()
    }

    data class Progress(val done: Int = 0, val total: Int = 0, val running: Boolean = false, val on: Boolean = true)

    private val _progress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = _progress.asStateFlow()

    @Volatile private var entries: Map<Long, Entry>? = null
    private val lock = Any()

    // ------------------------------------------------------------------ pure (tested)
    fun encode(m: Map<Long, Entry>): String {
        val arr = JSONArray()
        m.values.sortedBy { it.id }.forEach { e ->
            arr.put(JSONObject().apply {
                put("i", e.id); put("l", JSONArray(e.labels)); if (e.text.isNotBlank()) put("t", e.text)
                if (e.faces > 0) put("f", e.faces); if (e.takenAt > 0) put("d", e.takenAt)
                e.lat?.let { put("la", it) }; e.lon?.let { put("lo", it) }; put("v", e.ver)
            })
        }
        return JSONObject().put("v", VERSION).put("items", arr).toString()
    }

    fun decode(s: String?): Map<Long, Entry> {
        if (s.isNullOrBlank()) return emptyMap()
        return runCatching {
            val arr = JSONObject(s).getJSONArray("items")
            val out = HashMap<Long, Entry>(arr.length() * 2)
            for (k in 0 until arr.length()) {
                val o = arr.getJSONObject(k)
                val l = o.optJSONArray("l") ?: JSONArray()
                out[o.getLong("i")] = Entry(o.getLong("i"), (0 until l.length()).map { l.getString(it) }, o.optString("t", ""), o.optInt("f", 0),
                    o.optLong("d", 0L), if (o.has("la")) o.getDouble("la") else null, if (o.has("lo")) o.getDouble("lo") else null, o.optInt("v", VERSION))
            }
            out
        }.getOrDefault(emptyMap())
    }

    /** Files still to look at: photos and videos (not low-quality copies), not yet in the index, newest first. */
    fun todo(items: List<ItemEntity>, done: Set<Long>): List<ItemEntity> =
        items.filter { (it.kind == "IMAGE" || it.kind == "VIDEO") && !it.caption.contains("#gd-rendition") && it.messageId !in done }
            .sortedByDescending { it.date }

    /** messageId → searchable content text, for DriveQueryEngine. */
    fun hayMap(m: Map<Long, Entry>): Map<Long, String> = m.mapValues { it.value.hay() }

    // ------------------------------------------------------------------ phone side
    private fun file(ctx: Context) = File(ctx.filesDir, FILE)
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isOn(ctx: Context): Boolean = runCatching { sp(ctx).getBoolean(KEY_ON, true) }.getOrDefault(true)

    fun setOn(ctx: Context, on: Boolean) {
        sp(ctx).edit().putBoolean(KEY_ON, on).apply()
        _progress.value = _progress.value.copy(on = on)
        if (on) schedule(ctx, kick = true) else {
            WorkManager.getInstance(ctx).cancelUniqueWork(NAME); WorkManager.getInstance(ctx).cancelUniqueWork(NAME_NOW)
            synchronized(lock) { entries = emptyMap(); runCatching { file(ctx).delete() } }
            _progress.value = Progress(on = false)
        }
    }

    fun all(ctx: Context): Map<Long, Entry> {
        entries?.let { return it }
        synchronized(lock) {
            entries?.let { return it }
            val m = runCatching { file(ctx).takeIf { it.isFile }?.readText() }.getOrNull().let(::decode)
            entries = m
            return m
        }
    }

    /** Searchable content per file — empty when the switch is off. */
    fun hay(ctx: Context): Map<Long, String> = if (!isOn(ctx)) emptyMap() else hayMap(all(ctx))

    private fun save(ctx: Context, m: Map<Long, Entry>) = synchronized(lock) {
        val tmp = File(ctx.filesDir, "$FILE.tmp")
        runCatching { tmp.writeText(encode(m)); tmp.renameTo(file(ctx)) }
        entries = m
    }

    /** Drops entries of files no longer in the drive. */
    fun prune(ctx: Context, liveIds: Set<Long>) {
        val m = all(ctx)
        if (m.keys.any { it !in liveIds }) save(ctx, m.filterKeys { it in liveIds })
    }

    fun refreshProgress(ctx: Context, items: List<ItemEntity>) {
        val media = items.count { (it.kind == "IMAGE" || it.kind == "VIDEO") && !it.caption.contains("#gd-rendition") }
        val done = all(ctx).size.coerceAtMost(media)
        _progress.value = _progress.value.copy(done = done, total = media, on = isOn(ctx))
    }

    const val NAME = "content-index"
    const val NAME_NOW = "content-index-now"
    const val BATCH = 400

    private fun constraints() = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.UNMETERED)   // thumbnails come from Telegram: Wi-Fi only
        .setRequiresBatteryNotLow(true)
        .setRequiresStorageNotLow(true)
        .build()

    /** Every ~6 h (and once now when [kick]) while the switch is on. */
    fun schedule(ctx: Context, kick: Boolean = false) {
        if (!isOn(ctx)) return
        runCatching {
            val wm = WorkManager.getInstance(ctx)
            wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ContentIndexWorker>(6, TimeUnit.HOURS).setConstraints(constraints()).build())
            if (kick) wm.enqueueUniqueWork(NAME_NOW, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<ContentIndexWorker>().setConstraints(constraints()).build())
        }
    }

    /** One run: looks at up to [BATCH] new files, saving as it goes. Returns true when files are left for later. */
    suspend fun runOnce(ctx: Context, stopped: () -> Boolean): Boolean {
        if (!isOn(ctx)) return false
        val items = Graph.repo.dao.allItemsNow()
        prune(ctx, items.map { it.messageId }.toSet())
        val todo = todo(items, all(ctx).keys)
        refreshProgress(ctx, items)
        if (todo.isEmpty()) return false
        _progress.value = _progress.value.copy(running = true)
        val labeler = com.google.mlkit.vision.label.ImageLabeling.getClient(
            com.google.mlkit.vision.label.defaults.ImageLabelerOptions.Builder().setConfidenceThreshold(0.6f).build())
        val ocr = com.google.mlkit.vision.text.TextRecognition.getClient(com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS)
        val faces = com.google.mlkit.vision.face.FaceDetection.getClient(com.google.mlkit.vision.face.FaceDetectorOptions.Builder()
            .setPerformanceMode(com.google.mlkit.vision.face.FaceDetectorOptions.PERFORMANCE_MODE_FAST).build())
        val m = HashMap(all(ctx))
        var n = 0
        try {
            for (it in todo.take(BATCH)) {
                // v2.9.30: no thumbnail downloads while a video is open (the active file gets the bandwidth)
                if (stopped() || !isOn(ctx) || !PlaybackGate.backgroundMayDownload(PlayerBus.openItemId)) break
                val e = look(it, labeler, ocr, faces) ?: Entry(it.messageId, emptyList())   // unreadable: don't try again every run
                m[it.messageId] = e
                n++
                if (n % 25 == 0) { save(ctx, m); _progress.value = _progress.value.copy(done = m.size.coerceAtMost(_progress.value.total)) }
            }
        } finally {
            save(ctx, m)
            runCatching { labeler.close(); ocr.close(); faces.close() }
            _progress.value = _progress.value.copy(done = m.size.coerceAtMost(_progress.value.total), running = false)
        }
        return todo.size > n
    }

    private suspend fun look(item: ItemEntity, labeler: com.google.mlkit.vision.label.ImageLabeler,
                             ocr: com.google.mlkit.vision.text.TextRecognizer, faces: com.google.mlkit.vision.face.FaceDetector): Entry? {
        val path = withTimeoutOrNull(20_000) { runCatching { Graph.repo.thumbnailPath(item) }.getOrNull() } ?: return null
        val bmp = decodeSmall(path) ?: return null
        val img = com.google.mlkit.vision.common.InputImage.fromBitmap(bmp, 0)
        val labels = withTimeoutOrNull(8_000) {
            suspendCancellableCoroutine<List<String>> { c -> labeler.process(img).addOnSuccessListener { l -> c.resume(l.sortedByDescending { it.confidence }.take(8).map { it.text }) }.addOnFailureListener { c.resume(emptyList()) } }
        }.orEmpty()
        val text = withTimeoutOrNull(8_000) {
            suspendCancellableCoroutine<String> { c -> ocr.process(img).addOnSuccessListener { c.resume(it.text) }.addOnFailureListener { c.resume("") } }
        }.orEmpty().replace(Regex("\\s+"), " ").trim().take(160)
        val nFaces = withTimeoutOrNull(8_000) {
            suspendCancellableCoroutine<Int> { c -> faces.process(img).addOnSuccessListener { c.resume(it.size) }.addOnFailureListener { c.resume(0) } }
        } ?: 0
        // EXIF only when the file read is the photo itself (small photos have no separate thumbnail)
        var taken = 0L; var lat: Double? = null; var lon: Double? = null
        if (item.kind == "IMAGE") runCatching {
            val x = android.media.ExifInterface(path)
            x.getAttribute(android.media.ExifInterface.TAG_DATETIME_ORIGINAL)?.let { s ->
                taken = runCatching { java.text.SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(s)?.time }.getOrNull() ?: 0L
            }
            val ll = FloatArray(2)
            if (x.getLatLong(ll)) { lat = ll[0].toDouble(); lon = ll[1].toDouble() }
        }
        bmp.recycle()
        return Entry(item.messageId, labels, if (text.length >= 3) text else "", nFaces, taken, lat, lon)
    }

    private fun decodeSmall(path: String): Bitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / s > 640) s *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
    }.getOrNull()
}

/** The background run of [ContentIndex]. */
class ContentIndexWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        if (!ContentIndex.isOn(applicationContext)) return Result.success()
        Graph.readyTd() ?: return Result.retry()
        val more = runCatching { ContentIndex.runOnce(applicationContext) { isStopped } }.getOrDefault(false)
        if (more && !isStopped) ContentIndex.schedule(applicationContext, kick = false).also {
            runCatching {
                WorkManager.getInstance(applicationContext).enqueueUniqueWork(ContentIndex.NAME_NOW + "-next", ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<ContentIndexWorker>().setInitialDelay(2, TimeUnit.MINUTES).setConstraints(
                        Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresBatteryNotLow(true).build()).build())
            }
        }
        return Result.success()
    }
}

/**
 * Words people use for what's in a photo ↔ the labeler's English labels. Search expands a Hinglish/Hindi word to
 * the labels it means ("mandir" → temple, shrine…) and every label also carries its Hinglish words in the index.
 */
object ContentWords {
    private val MAP: Map<String, List<String>> = mapOf(
        "temple" to listOf("mandir", "मंदिर", "devalay", "shrine", "pooja", "puja", "god", "bhagwan", "भगवान"),
        "shrine" to listOf("mandir", "मंदिर", "temple", "pooja", "puja"),
        "statue" to listOf("murti", "moorti", "मूर्ति", "idol"),
        "church" to listOf("girja", "चर्च"),
        "mosque" to listOf("masjid", "मस्जिद"),
        "monument" to listOf("smarak", "स्मारक"),
        "person" to listOf("insaan", "aadmi", "log", "व्यक्ति"),
        "people" to listOf("log", "लोग", "group"),
        "selfie" to listOf("selfi", "सेल्फी"),
        "smile" to listOf("muskaan", "hasi"),
        "baby" to listOf("bachcha", "baccha", "बच्चा"),
        "child" to listOf("bachcha", "baccha", "बच्चा", "kid"),
        "sky" to listOf("aasmaan", "asman", "आसमान"),
        "cloud" to listOf("badal", "बादल"),
        "sunset" to listOf("suryast", "शाम", "sham"),
        "night" to listOf("raat", "रात"),
        "mountain" to listOf("pahad", "parvat", "पहाड़"),
        "beach" to listOf("samundar", "samudra", "समुद्र", "sea"),
        "sea" to listOf("samundar", "samudra", "समुद्र"),
        "lake" to listOf("jheel", "झील"),
        "river" to listOf("nadi", "नदी"),
        "tree" to listOf("ped", "पेड़"),
        "flower" to listOf("phool", "फूल"),
        "plant" to listOf("paudha", "पौधा"),
        "food" to listOf("khana", "khaana", "खाना"),
        "cake" to listOf("birthday", "kek"),
        "dog" to listOf("kutta", "कुत्ता"),
        "cat" to listOf("billi", "बिल्ली"),
        "bird" to listOf("chidiya", "पक्षी"),
        "car" to listOf("gaadi", "gadi", "गाड़ी"),
        "bicycle" to listOf("cycle", "साइकिल"),
        "motorcycle" to listOf("bike", "बाइक"),
        "road" to listOf("sadak", "सड़क"),
        "building" to listOf("imarat", "इमारत"),
        "house" to listOf("ghar", "घर"),
        "room" to listOf("kamra", "कमरा"),
        "fire" to listOf("aag", "आग", "diya"),
        "candle" to listOf("diya", "deepak", "दीया"),
        "fireworks" to listOf("patakhe", "diwali", "पटाखे"),
        "wedding" to listOf("shaadi", "shadi", "शादी"),
        "dance" to listOf("naach", "नाच"),
        "crowd" to listOf("bheed", "भीड़", "mela"),
        "festival" to listOf("tyohar", "mela", "त्योहार"),
        "musical instrument" to listOf("baja", "बाजा"),
        "text" to listOf("likha", "screenshot"),
        "screenshot" to listOf("screen shot"),
        "document" to listOf("kagaz", "kagaj", "दस्तावेज़"),
        "paper" to listOf("kagaz", "kagaj"),
        "sports" to listOf("khel", "खेल"),
        "cricket" to listOf("क्रिकेट"),
        "school" to listOf("vidyalaya", "स्कूल"),
        "water" to listOf("paani", "pani", "पानी"),
        "snow" to listOf("baraf", "barf", "बर्फ"),
        "rain" to listOf("baarish", "barish", "बारिश"),
        "garden" to listOf("bagicha", "bageecha", "बगीचा"),
        "train" to listOf("rail", "ट्रेन"),
        "airplane" to listOf("plane", "jahaz", "हवाई जहाज़"),
    )

    /** label (English) → its Hinglish/Hindi words. */
    fun hindiFor(label: String): List<String> = MAP[label.lowercase(Locale.ROOT)].orEmpty()

    private val REVERSE: Map<String, Set<String>> by lazy {
        val out = HashMap<String, MutableSet<String>>()
        MAP.forEach { (label, words) -> words.forEach { w -> out.getOrPut(w.lowercase(Locale.ROOT)) { LinkedHashSet() }.add(label) } }
        out
    }

    /** A search word and everything it can mean in the content index ("mandir" → mandir, temple, shrine). */
    fun expand(word: String): List<String> {
        val w = word.lowercase(Locale.ROOT).trim()
        if (w.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>().apply { add(w) }
        REVERSE[w]?.let { out.addAll(it) }
        // plural / Hinglish endings: "mandiron", "photos" → "mandir", "photo"
        listOf("on", "o", "s", "ein", "en").forEach { suf -> if (w.length > suf.length + 3 && w.endsWith(suf)) REVERSE[w.removeSuffix(suf)]?.let { out.add(w.removeSuffix(suf)); out.addAll(it) } }
        return out.toList()
    }
}
