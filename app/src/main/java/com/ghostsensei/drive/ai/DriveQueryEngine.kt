package com.ghostsensei.drive.ai

import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Answers a [DataQuery] over the whole index. Every file is scanned; the answer lists every match (paged with
 * "aur dikhao" when long, never silently cut). File names in the text are links `[name](gd:m:<id>)` that open/play.
 */
class DriveQueryEngine(
    items: List<ItemEntity>,
    val folders: List<FolderEntity>,
    private val facts: Map<Long, MediaFacts> = emptyMap(),
    private val lang: AppLang = AppLang.HINGLISH,
    private val now: Long = System.currentTimeMillis(),
    private val zone: TimeZone = TimeZone.getDefault(),
    private val pageSize: Int = PAGE_SIZE,
    /** v2.9.22 "Photo samjho": messageId → what's in the photo/video (on-device labels, text), see [ContentIndex]. */
    content: Map<Long, String> = emptyMap(),
) {
    private val contentHay: Map<Long, String> = content.mapValues { " " + DataQueryParser.normalize(it.value) + " " }
    /** drive files (v2.3 low-quality copies are never drive files) */
    val files: List<ItemEntity> = items.filter { !it.caption.contains("#gd-rendition") }
    private val folderById = folders.associateBy { it.id }
    private val childrenOf: Map<String?, List<FolderEntity>> = folders.groupBy { f -> f.parentId?.takeIf { it in folderById } }
    private val filesIn: Map<String?, List<ItemEntity>> = files.groupBy { f -> f.folderId?.takeIf { it in folderById } }

    data class Answer(
        val text: String,
        /** keys of the files/folders on this page ("m:<id>", "f:<id>") — all tappable */
        val keys: List<String>,
        val total: Int,
        val page: Int,
        val pages: Int,
        val query: DataQuery,
        /** files whose duration/resolution is not known yet (a probe can fill them) */
        val unknownMeta: List<Long> = emptyList(),
        /** the file a DETAILS/CONTENT answer is about */
        val subject: ItemEntity? = null,
    ) {
        val hasMore: Boolean get() = page + 1 < pages
    }

    private fun t(en: String, hing: String, hi: String) = when (lang) { AppLang.ENGLISH -> en; AppLang.HINDI -> hi; AppLang.HINGLISH -> hing }

    // ------------------------------------------------------------------ media facts
    fun durationOf(i: ItemEntity): Int? = facts[i.messageId]?.durationSec?.takeIf { it > 0 } ?: i.duration.takeIf { it > 0 }

    /** (width, height) when really known: probed, a Telegram video/photo, never a document's thumbnail size */
    fun resolutionOf(i: ItemEntity): Pair<Int, Int>? {
        facts[i.messageId]?.let { if (it.width > 0 && it.height > 0) return it.width to it.height }
        if (i.width <= 0 || i.height <= 0) return null
        return when (i.kind) {
            "VIDEO" -> if (i.duration > 0) i.width to i.height else null
            "IMAGE" -> if (maxOf(i.width, i.height) > 320 || i.size < 60_000) i.width to i.height else null
            else -> null
        }
    }

    /** Quality class in "p": the short side, or what the long side implies for wide/cinema frames (3840×1606 is 4K). */
    private fun shortSide(i: ItemEntity): Int? = resolutionOf(i)?.let { (w, h) ->
        val short = minOf(w, h); val long = maxOf(w, h)
        val byLong = when { long >= 7680 -> 4320; long >= 3840 -> 2160; long >= 2560 -> 1440; long >= 1920 -> 1080; long >= 1280 -> 720; long >= 854 -> 480; long >= 640 -> 360; else -> 0 }
        maxOf(short, byLong)
    }

    private fun needsMeta(i: ItemEntity) = (i.kind == "VIDEO" || i.kind == "AUDIO") && durationOf(i) == null || (i.kind == "VIDEO" || i.kind == "IMAGE") && resolutionOf(i) == null

    fun resLabel(i: ItemEntity): String? {
        val s = shortSide(i) ?: return null
        return Companion.labelForShortSide(s)
    }


    // ------------------------------------------------------------------ folders
    fun path(folderId: String?): String {
        if (folderId == null || folderId !in folderById) return "My Drive"
        val names = ArrayList<String>()
        var cur = folderById[folderId]
        val seen = HashSet<String>()
        while (cur != null && seen.add(cur.id)) { names.add(cur.name); cur = cur.parentId?.let { folderById[it] } }
        return names.reversed().joinToString(" / ")
    }

    fun descendants(id: String): Set<String> {
        val out = LinkedHashSet<String>()
        val stack = ArrayDeque<String>().apply { add(id) }
        while (stack.isNotEmpty()) {
            val x = stack.removeLast()
            if (!out.add(x)) continue
            childrenOf[x].orEmpty().forEach { stack.add(it.id) }
        }
        return out
    }

    private fun filesUnder(id: String): List<ItemEntity> = descendants(id).flatMap { filesIn[it].orEmpty() }

    /** Folders matching what the user typed: exact > plural/singular > prefix > contains > typo. */
    fun resolveFolders(hint: String): List<FolderEntity> {
        val h = DataQueryParser.normalize(hint).trim()
        if (h.isBlank()) return emptyList()
        fun n(f: FolderEntity) = DataQueryParser.normalize(f.name)
        val exact = folders.filter { n(it) == h || n(it).removeSuffix("s") == h.removeSuffix("s") }
        if (exact.isNotEmpty()) return exact
        val prefix = folders.filter { n(it).startsWith(h) }
        if (prefix.isNotEmpty()) return prefix
        val contains = folders.filter { n(it).contains(h) || h.contains(n(it)) && n(it).length >= 3 }
        if (contains.isNotEmpty()) return contains
        val max = if (h.length >= 7) 2 else 1
        return folders.filter { h.length >= 3 && DataQueryParser.distance(DataQueryParser.squash(n(it)), DataQueryParser.squash(h)) <= max }
    }

    // ------------------------------------------------------------------ formatting
    private val dateFmt = SimpleDateFormat("d MMM yyyy, h:mm a", Locale.US).apply { timeZone = zone }
    private val shortDate = SimpleDateFormat("d MMM", Locale.US).apply { timeZone = zone }

    fun fmtDur(sec: Int): String {
        val h = sec / 3600; val m = (sec % 3600) / 60; val s = sec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
    }

    private fun safe(name: String) = name.replace('[', '(').replace(']', ')').replace("\n", " ")

    fun link(i: ItemEntity) = "[${safe(i.name)}](gd:m:${i.messageId})"
    fun link(f: FolderEntity) = "[${safe(f.name)}](gd:f:${f.id})"

    fun line(i: ItemEntity, n: Int?, showFolder: Boolean = true): String {
        val parts = ArrayList<String>()
        parts.add(formatBytes(i.size))
        durationOf(i)?.let { parts.add(fmtDur(it)) }
        resLabel(i)?.let { parts.add(it) }
        if (showFolder) parts.add("📁 " + path(i.folderId))
        parts.add(shortDate.format(Date(i.date)))
        if (i.starred) parts.add("⭐")
        return (if (n != null) "$n. " else "• ") + link(i) + " — " + parts.joinToString(" · ")
    }

    fun detailsCard(i: ItemEntity): String = buildString {
        append("**").append(t("File", "File", "फ़ाइल")).append(":** ").append(link(i)).append("\n")
        append("• ").append(t("Size", "Size", "साइज़")).append(": ").append(formatBytes(i.size)).append(" (").append(String.format(Locale.US, "%,d", i.size)).append(" bytes)\n")
        append("• ").append(t("Type", "Type", "टाइप")).append(": ").append(kindLabel(i.kind)).append(" · ").append(i.mime).append("\n")
        durationOf(i)?.let { append("• ").append(t("Duration", "Duration", "अवधि")).append(": ").append(fmtDur(it)).append("\n") }
        resolutionOf(i)?.let { (w, h) ->
            append("• ").append(t("Resolution", "Resolution", "रिज़ॉल्यूशन")).append(": ").append("${w}×${h}").append(" (").append(resLabel(i)).append(", ")
                .append(if (h > w) t("vertical", "vertical", "वर्टिकल") else if (w > h) t("horizontal", "horizontal", "हॉरिज़ॉन्टल") else t("square", "square", "स्क्वेयर")).append(")\n")
        }
        if (durationOf(i) != null && i.size > 0) durationOf(i)?.let { d -> append("• Bitrate: ~").append(String.format(Locale.US, "%.1f", i.size * 8.0 / d / 1_000_000)).append(" Mbps\n") }
        append("• ").append(t("Folder", "Folder", "फ़ोल्डर")).append(": 📁 ").append(path(i.folderId)).append("\n")
        append("• ").append(t("Uploaded", "Upload hua", "अपलोड")).append(": ").append(dateFmt.format(Date(i.date))).append("\n")
        if (i.customName != null && i.customName != i.tgName) append("• ").append(t("Original name", "Asli naam", "मूल नाम")).append(": ").append(i.tgName).append("\n")
        if (i.caption.isNotBlank()) append("• Caption: ").append(i.caption.take(300)).append("\n")
        if (i.starred) append("• ⭐ Starred\n")
        if (i.lastOpenedAt > 0) append("• ").append(t("Last opened", "Last khola", "आख़िरी बार खोला")).append(": ").append(dateFmt.format(Date(i.lastOpenedAt))).append("\n")
        if (i.resumeMs > 0) append("• ").append(t("Watched up to", "Yahan tak dekha", "यहाँ तक देखा")).append(": ").append(fmtDur((i.resumeMs / 1000).toInt())).append("\n")
        if (needsMeta(i)) append("• _").append(t("Duration/resolution: not read yet (scanning in the background).", "Duration/resolution abhi padha nahi gaya (background mein scan ho raha hai).", "अवधि/रिज़ॉल्यूशन अभी पढ़ा नहीं गया (स्कैन चल रहा है)।")).append("_\n")
    }.trimEnd()

    fun kindLabel(k: String): String = when (k) {
        "VIDEO" -> t("Video", "Video", "वीडियो"); "IMAGE" -> t("Photo", "Photo", "फ़ोटो"); "AUDIO" -> t("Audio", "Audio", "ऑडियो")
        "PDF" -> "PDF"; "DOC" -> t("Document", "Document", "डॉक्यूमेंट"); "SHEET" -> t("Sheet", "Sheet", "शीट"); "SLIDES" -> t("Slides", "Slides", "स्लाइड्स")
        "ARCHIVE" -> "ZIP/Archive"; "APK" -> "APK"; "TEXT" -> t("Text", "Text", "टेक्स्ट"); "CODE" -> "Code"; else -> t("Other", "Other", "अन्य")
    }

    private fun kindsWord(q: DataQuery, n: Int): String {
        val k = q.kinds
        return when {
            k == listOf("VIDEO") -> if (n == 1) t("video", "video", "वीडियो") else t("videos", "videos", "वीडियो")
            k == listOf("IMAGE") -> if (n == 1) t("photo", "photo", "फ़ोटो") else t("photos", "photos", "फ़ोटो")
            k == listOf("AUDIO") -> t("audio", "audio", "ऑडियो")
            k == listOf("PDF") -> "PDF"
            k.contains("DOC") -> t("documents", "documents", "डॉक्यूमेंट")
            k == listOf("APK") -> "APK"
            k == listOf("ARCHIVE") -> "ZIP"
            else -> if (n == 1) t("file", "file", "फ़ाइल") else t("files", "files", "फ़ाइलें")
        }
    }

    /** "(in Movies · uploaded yesterday · above 1 GB · 4K)" */
    private fun scopeText(q: DataQuery, folderNames: List<String>): String {
        val p = ArrayList<String>()
        if (folderNames.isNotEmpty()) p.add("📁 " + folderNames.joinToString(", "))
        q.timeLabel?.let { p.add(timeWord(it)) }
        q.minSize?.let { p.add(t("above ", "", "") + formatBytes(it) + t("", " se bade", " से बड़ी")) }
        q.maxSize?.let { p.add(t("below ", "", "") + formatBytes(it) + t("", " se chhote", " से छोटी")) }
        q.minDur?.let { p.add(t("longer than ", "", "") + fmtDur(it) + t("", " se lambe", " से लंबी")) }
        q.maxDur?.let { p.add(t("shorter than ", "", "") + fmtDur(it) + t("", " se chhote", " से छोटी")) }
        q.resLabel?.let { p.add(it) }
        q.orientation?.let { p.add(when (it) { "portrait" -> t("vertical", "vertical", "वर्टिकल"); "landscape" -> t("horizontal", "horizontal", "हॉरिज़ॉन्टल"); else -> t("square", "square", "स्क्वेयर") }) }
        if (q.starred) p.add("⭐")
        if (q.exts.isNotEmpty()) p.add(q.exts.joinToString("/") { ".$it" })
        if (q.words.isNotEmpty()) p.add("\"" + q.words.joinToString(" ") + "\"")
        return if (p.isEmpty()) "" else " (" + p.joinToString(" · ") + ")"
    }

    private fun timeWord(l: String): String = when (l) {
        "today" -> t("today", "aaj", "आज"); "yesterday" -> t("yesterday", "kal", "कल"); "day before yesterday" -> t("day before yesterday", "parso", "परसों")
        "this week" -> t("this week", "is hafte", "इस हफ़्ते"); "last week" -> t("last week", "pichle hafte", "पिछले हफ़्ते")
        "this month" -> t("this month", "is mahine", "इस महीने"); "last month" -> t("last month", "pichle mahine", "पिछले महीने")
        "this year" -> t("this year", "is saal", "इस साल"); "last year" -> t("last year", "pichle saal", "पिछले साल")
        else -> l
    }

    // ------------------------------------------------------------------ matching
    private fun nameHay(i: ItemEntity) = DataQueryParser.normalize(i.name + " " + i.tgName + " " + i.caption + " " + path(i.folderId))

    private fun wordMatches(hay: String, w: String): Boolean {
        if (hay.contains(w)) return true
        if (w.length < 5) return false
        val sw = DataQueryParser.squash(w)
        return hay.split(Regex("[^\\p{L}\\d]+")).any { tok -> tok.length >= 4 && kotlin.math.abs(tok.length - w.length) <= 1 && DataQueryParser.distance(DataQueryParser.squash(tok), sw) <= 1 }
    }

    /** v2.9.22: a word matches a file by its name/caption/folder, or by what's IN the photo/video ("mandir" → Temple). */
    private fun matches(i: ItemEntity, nameHay: String, w: String): Boolean {
        if (wordMatches(nameHay, w)) return true
        val c = contentHay[i.messageId] ?: return false
        return ContentWords.expand(w).any { alt -> val a = DataQueryParser.normalize(alt).trim(); a.length >= 3 && c.contains(" $a ") }
    }

    /** Files that matched only by content (for the "seen in the photo" note). */
    fun matchedByContent(i: ItemEntity, words: List<String>): Boolean {
        val h = nameHay(i)
        val ws = words.map { DataQueryParser.normalize(it) }.filter { it.isNotBlank() }
        return ws.isNotEmpty() && ws.none { wordMatches(h, it) } && ws.any { matches(i, h, it) }
    }

    private class Filtered(val items: List<ItemEntity>, val folderNames: List<String>, val folderMissing: Boolean, val partialWords: Boolean, val unknown: List<ItemEntity>)

    private fun filter(q: DataQuery): Filtered {
        var pool = files
        var folderNames = emptyList<String>()
        var missing = false
        if (q.folder != null) {
            val fs = resolveFolders(q.folder)
            if (fs.isEmpty()) missing = true else {
                folderNames = fs.map { path(it.id) }
                val ids = fs.flatMap { descendants(it.id) }.toSet()
                pool = pool.filter { it.folderId in ids }
            }
        }
        if (q.kinds.isNotEmpty()) pool = pool.filter { it.kind in q.kinds }
        if (q.exts.isNotEmpty()) {
            val e = q.exts.flatMap { if (it == "jpg" || it == "jpeg") listOf("jpg", "jpeg") else listOf(it) }.toSet()
            pool = pool.filter { it.name.substringAfterLast('.', "").lowercase(Locale.ROOT) in e || it.tgName.substringAfterLast('.', "").lowercase(Locale.ROOT) in e }
        }
        q.fromMs?.let { f -> pool = pool.filter { it.date >= f } }
        q.toMs?.let { tt -> pool = pool.filter { it.date < tt } }
        q.minSize?.let { m -> pool = pool.filter { it.size >= m } }
        q.maxSize?.let { m -> pool = pool.filter { it.size <= m } }
        if (q.starred) pool = pool.filter { it.starred }
        val unknown = ArrayList<ItemEntity>()
        if (q.minDur != null || q.maxDur != null || q.sort == QSort.DURATION) {
            unknown.addAll(pool.filter { (it.kind == "VIDEO" || it.kind == "AUDIO") && durationOf(it) == null })
            if (q.minDur != null || q.maxDur != null) pool = pool.filter { d -> durationOf(d)?.let { (q.minDur == null || it >= q.minDur) && (q.maxDur == null || it <= q.maxDur) } ?: false }
        }
        if (q.minRes != null || q.maxRes != null || q.orientation != null || q.sort == QSort.RESOLUTION) {
            unknown.addAll(pool.filter { (it.kind == "VIDEO" || it.kind == "IMAGE") && resolutionOf(it) == null })
            if (q.minRes != null || q.maxRes != null) pool = pool.filter { d -> shortSide(d)?.let { (q.minRes == null || it >= q.minRes) && (q.maxRes == null || it < q.maxRes) } ?: false }
            q.orientation?.let { o -> pool = pool.filter { d -> resolutionOf(d)?.let { (w, h) -> when (o) { "portrait" -> h > w; "landscape" -> w > h; else -> w == h } } ?: false } }
        }
        var partial = false
        if (q.words.isNotEmpty()) {
            val ws = q.words.map { DataQueryParser.normalize(it) }.filter { it.isNotBlank() }
            val and = pool.filter { i -> val h = nameHay(i); ws.all { matches(i, h, it) } }
            pool = if (and.isNotEmpty() || ws.size == 1) and else { partial = true; pool.filter { i -> val h = nameHay(i); ws.any { matches(i, h, it) } } }
        }
        return Filtered(pool, folderNames, missing, partial, unknown.distinctBy { it.messageId })
    }

    private fun sorted(list: List<ItemEntity>, sort: QSort?, desc: Boolean): List<ItemEntity> {
        val known: (ItemEntity) -> Boolean = when (sort) {
            QSort.DURATION -> { i -> durationOf(i) != null }
            QSort.RESOLUTION -> { i -> resolutionOf(i) != null }
            else -> { _ -> true }
        }
        val (k, u) = list.partition(known)
        val cmp: Comparator<ItemEntity> = when (sort) {
            QSort.SIZE -> compareBy<ItemEntity> { it.size }
            QSort.DURATION -> compareBy { durationOf(it) ?: 0 }
            QSort.RESOLUTION -> compareBy<ItemEntity> { shortSide(it) ?: 0 }.thenBy { it.size }
            QSort.NAME -> compareBy { it.name.lowercase(Locale.ROOT) }
            QSort.DATE, null -> compareBy { it.date }
        }
        val c2 = cmp.thenBy { it.messageId }
        return (if (desc) k.sortedWith(c2.reversed()) else k.sortedWith(c2)) + u.sortedByDescending { it.date }
    }

    // ------------------------------------------------------------------ run
    fun run(q: DataQuery, current: ItemEntity? = null): Answer = when (q.op) {
        QOp.OVERVIEW -> overview(q)
        QOp.TREE -> tree(q)
        QOp.EMPTY_FOLDERS -> emptyFolders(q)
        QOp.FOLDER_RANK -> folderRank(q)
        QOp.FOLDER_CONTENTS -> folderContents(q)
        QOp.DUPLICATES -> duplicates(q)
        QOp.DETAILS, QOp.CONTENT -> details(q, current)
        QOp.TOP, QOp.LIST, QOp.COUNT -> listLike(q)
    }

    private fun folderMissingAnswer(q: DataQuery): Answer {
        val all = folders.sortedBy { path(it.id).lowercase(Locale.ROOT) }
        val text = t("I couldn't find a folder called **${q.folder}**.", "**${q.folder}** naam ka folder nahi mila.", "**${q.folder}** नाम का फ़ोल्डर नहीं मिला।") + "\n\n" +
            (if (all.isEmpty()) t("Your drive has no folders yet.", "Drive mein abhi koi folder nahi hai.", "ड्राइव में अभी कोई फ़ोल्डर नहीं है।")
            else t("Your folders (${all.size}):", "Tumhare folders (${all.size}):", "आपके फ़ोल्डर (${all.size}):") + "\n" + all.joinToString("\n") { "• 📁 " + link(it).replace("[${safe(it.name)}]", "[${safe(path(it.id))}]") + " — " + folderStat(it.id) })
        return Answer(text, all.map { "f:" + it.id }, all.size, 0, 1, q)
    }

    private fun folderStat(id: String): String {
        val fs = filesUnder(id)
        return "${fs.size} " + t("files", "files", "फ़ाइलें") + " · " + formatBytes(fs.sumOf { it.size })
    }

    private fun page(list: List<String>, q: DataQuery): Triple<List<String>, Int, Int> {
        if (q.all || list.size <= pageSize) return Triple(list, 0, 1)
        val pages = (list.size + pageSize - 1) / pageSize
        val p = q.page.coerceIn(0, pages - 1)
        return Triple(list.drop(p * pageSize).take(pageSize), p, pages)
    }

    private fun footer(total: Int, p: Int, pages: Int, shownFrom: Int, shownTo: Int): String =
        if (pages <= 1) "" else "\n\n" + t(
            "Showing $shownFrom–$shownTo of $total (page ${p + 1}/$pages). Say **more** for the next ${minOf(pageSize, total - shownTo)}, or **show all**.",
            "$shownFrom–$shownTo dikhaye, total $total (page ${p + 1}/$pages). Agle ${minOf(pageSize, total - shownTo)} ke liye **aur dikhao** likho, ya **sab dikhao**.",
            "$total में से $shownFrom–$shownTo (पेज ${p + 1}/$pages)। अगली के लिए **और दिखाओ** लिखें, या **सब दिखाओ**।")

    private fun unknownNote(unknown: List<ItemEntity>, q: DataQuery): String {
        if (unknown.isEmpty()) return ""
        val what = if (q.sort == QSort.DURATION || q.minDur != null || q.maxDur != null) t("duration", "duration", "अवधि") else t("resolution", "resolution", "रिज़ॉल्यूशन")
        return "\n\n_" + t("${unknown.size} file(s) have no $what saved yet (uploaded as documents). I'm reading it from the file headers in the background — ask again in a minute for the complete answer.",
            "${unknown.size} file(s) ka $what abhi saved nahi tha (document ki tarah upload hui thi). Background mein file ke header se padh raha hoon — ek minute baad dobara poochho, poora jawab milega.",
            "${unknown.size} फ़ाइल(ों) की $what अभी सेव नहीं थी। बैकग्राउंड में पढ़ रहा हूँ — एक मिनट बाद फिर पूछें।") + "_"
    }

    private fun listLike(q: DataQuery): Answer {
        val f = filter(q)
        if (f.folderMissing) return folderMissingAnswer(q)
        val sortedAll = sorted(f.items, q.sort ?: QSort.DATE, q.desc)
        val totalSize = f.items.sumOf { it.size }
        val scope = scopeText(q, f.folderNames)
        val noun = kindsWord(q, f.items.size)
        if (f.items.isEmpty()) {
            val base = t("No $noun found$scope.", "Koi $noun nahi mili$scope.", "कोई $noun नहीं मिली$scope।")
            val hint = if (q.words.isNotEmpty()) closest(q.words) else ""
            val within = if (q.fromMs != null || q.toMs != null) {
                val newest = files.maxByOrNull { it.date }
                if (newest != null) "\n\n" + t("Your latest upload: ", "Sabse latest upload: ", "सबसे नया अपलोड: ") + line(newest, null) else ""
            } else ""
            return Answer(base + hint + within + unknownNote(f.unknown, q), emptyList(), 0, 0, 1, q, f.unknown.map { it.messageId })
        }
        val sb = StringBuilder()
        val keysAll: List<ItemEntity>
        if (q.op == QOp.TOP && q.limit != null) {
            val top = sortedAll.take(q.limit)
            val word = superWord(q)
            if (q.limit == 1) {
                val x = top.first()
                val one = kindsWord(q, 1)
                sb.append(t("**$word $one$scope:**", "**$word $one$scope:**", "**$word $one$scope:**")).append("\n")
                sb.append(detailsCard(x))
                val runners = sortedAll.drop(1).take(2)
                if (runners.isNotEmpty()) {
                    sb.append("\n\n").append(t("Next:", "Uske baad:", "उसके बाद:")).append("\n")
                    sb.append(runners.mapIndexed { idx, r -> line(r, idx + 2) }.joinToString("\n"))
                }
                if (q.alsoDuration) {
                    val longest = sorted(f.items, QSort.DURATION, q.desc).firstOrNull { durationOf(it) != null }
                    if (longest != null && longest.messageId != x.messageId) sb.append("\n\n").append(if (q.desc) t("Longest by duration: ", "Duration mein sabse lambi: ", "अवधि में सबसे लंबी: ") else t("Shortest by duration: ", "Duration mein sabse chhoti: ", "अवधि में सबसे छोटी: ")).append(link(longest)).append(" — ").append(fmtDur(durationOf(longest)!!)).append(" · ").append(formatBytes(longest.size))
                }
                sb.append("\n\n").append(t("Out of ${f.items.size} $noun · ${formatBytes(totalSize)} checked.", "Total ${f.items.size} ${kindsWord(q, 2)} check kiye · ${formatBytes(totalSize)}.", "कुल ${f.items.size} जाँचीं · ${formatBytes(totalSize)}।"))
                keysAll = listOf(x) + runners
                return Answer(sb.toString().trimEnd() + unknownNote(f.unknown, q), keysAll.map { "m:${it.messageId}" }, f.items.size, 0, 1, q, f.unknown.map { it.messageId }, subject = x)
            }
            sb.append(t("**Top ${top.size} — $word $noun$scope:**", "**Top ${top.size} — $word ${kindsWord(q, 2)}$scope:**", "**टॉप ${top.size} — $word $noun$scope:**")).append("\n")
            top.forEachIndexed { idx, r -> sb.append(line(r, idx + 1)).append("\n") }
            if (top.size < q.limit) sb.append(t("(only ${top.size} match)", "(sirf ${top.size} hi hain)", "(सिर्फ़ ${top.size} हैं)")).append("\n")
            sb.append("\n").append(t("Out of ${f.items.size} · ${formatBytes(totalSize)}.", "Total ${f.items.size} · ${formatBytes(totalSize)} mein se.", "कुल ${f.items.size} · ${formatBytes(totalSize)} में से।"))
            return Answer(sb.toString().trimEnd() + unknownNote(f.unknown, q), top.map { "m:${it.messageId}" }, f.items.size, 0, 1, q, f.unknown.map { it.messageId })
        }
        val (pageKeys, p, pages) = page(sortedAll.map { it.messageId.toString() }, q)
        val pageItems = pageKeys.map { k -> sortedAll.first { it.messageId.toString() == k } }
        val head = when {
            q.op == QOp.COUNT -> t("**${f.items.size} $noun$scope · ${formatBytes(totalSize)}**", "**${f.items.size} $noun$scope · ${formatBytes(totalSize)}**", "**${f.items.size} $noun$scope · ${formatBytes(totalSize)}**")
            q.sort != null && q.op == QOp.LIST && (q.sort == QSort.SIZE || q.sort == QSort.DURATION) && q.minSize == null && q.maxSize == null && q.minDur == null && q.maxDur == null ->
                t("**All ${f.items.size} $noun$scope, ${sortWord(q)}** · ${formatBytes(totalSize)}", "**Saari ${f.items.size} $noun$scope, ${sortWord(q)}** · ${formatBytes(totalSize)}", "**सभी ${f.items.size} $noun$scope, ${sortWord(q)}** · ${formatBytes(totalSize)}")
            else -> t("**${f.items.size} $noun$scope** · ${formatBytes(totalSize)}", "**${f.items.size} $noun$scope** · ${formatBytes(totalSize)}", "**${f.items.size} $noun$scope** · ${formatBytes(totalSize)}")
        }
        sb.append(head)
        if (f.partialWords) sb.append("\n_").append(t("No file has all the words; showing files with any of them.", "Saare words ek saath kisi file mein nahi mile; jisme koi bhi word hai wo dikha raha hoon.", "सारे शब्द किसी फ़ाइल में नहीं मिले; कोई भी शब्द वाली दिखा रहा हूँ।")).append("_")
        if (q.op == QOp.COUNT && q.kinds.isEmpty() && f.items.map { it.kind }.distinct().size > 1) {
            sb.append("\n")
            f.items.groupBy { it.kind }.entries.sortedByDescending { e -> e.value.sumOf { it.size } }.forEach { (k, l) -> sb.append("• ").append(kindLabel(k)).append(": ").append(l.size).append(" · ").append(formatBytes(l.sumOf { it.size })).append("\n") }
        }
        sb.append("\n")
        val startN = p * pageSize
        pageItems.forEachIndexed { idx, r ->
            sb.append(line(r, startN + idx + 1))
            if (q.words.isNotEmpty() && contentHay.isNotEmpty() && matchedByContent(r, q.words)) sb.append(" · 👁")   // v2.9.22: found by what's in the photo
            sb.append("\n")
        }
        if (q.words.isNotEmpty() && contentHay.isNotEmpty() && pageItems.any { matchedByContent(it, q.words) })
            sb.append(t("👁 = found by what's in the photo/video (not its name). Ghost AI can make mistakes.", "👁 = photo/video ke andar dekh ke mila (naam se nahi). Ghost AI galti kar sakta hai.", "👁 = फ़ोटो/वीडियो के अंदर देखकर मिला (नाम से नहीं)। Ghost AI गलती कर सकता है।")).append("\n")
        sb.append(footer(f.items.size, p, pages, startN + 1, startN + pageItems.size))
        return Answer(sb.toString().trimEnd() + unknownNote(f.unknown, q), pageItems.map { "m:${it.messageId}" }, f.items.size, p, pages, q, f.unknown.map { it.messageId })
    }

    private fun superWord(q: DataQuery): String = when (q.sort) {
        QSort.SIZE -> if (q.desc) t("Biggest", "Sabse badi", "सबसे बड़ी") else t("Smallest", "Sabse chhoti", "सबसे छोटी")
        QSort.DURATION -> if (q.desc) t("Longest", "Sabse lambi", "सबसे लंबी") else t("Shortest", "Sabse chhoti (duration)", "सबसे छोटी (अवधि)")
        QSort.DATE -> if (q.desc) t("Newest", "Sabse nayi", "सबसे नई") else t("Oldest", "Sabse purani", "सबसे पुरानी")
        QSort.RESOLUTION -> if (q.desc) t("Highest-resolution", "Sabse high resolution", "सबसे ज़्यादा रिज़ॉल्यूशन") else t("Lowest-resolution", "Sabse kam resolution", "सबसे कम रिज़ॉल्यूशन")
        else -> ""
    }

    private fun sortWord(q: DataQuery): String = when (q.sort) {
        QSort.SIZE -> if (q.desc) t("biggest first", "badi se chhoti", "बड़ी से छोटी") else t("smallest first", "chhoti se badi", "छोटी से बड़ी")
        QSort.DURATION -> if (q.desc) t("longest first", "lambi se chhoti", "लंबी से छोटी") else t("shortest first", "chhoti se lambi", "छोटी से लंबी")
        QSort.DATE -> if (q.desc) t("newest first", "nayi pehle", "नई पहले") else t("oldest first", "purani pehle", "पुरानी पहले")
        else -> ""
    }

    private fun closest(words: List<String>): String {
        val w = DataQueryParser.normalize(words.joinToString(" "))
        val scored = files.map { it to DataQueryParser.distance(DataQueryParser.normalize(it.name.substringBeforeLast('.')).take(w.length + 3), w) }.sortedBy { it.second }.take(3)
        if (scored.isEmpty()) return ""
        return "\n\n" + t("Closest names:", "Milte-julte naam:", "मिलते-जुलते नाम:") + "\n" + scored.joinToString("\n") { line(it.first, null) }
    }

    private fun details(q: DataQuery, current: ItemEntity?): Answer {
        val target: ItemEntity? = if (q.target == null || q.target == "this") {
            current ?: files.filter { it.lastOpenedAt > 0 }.maxByOrNull { it.lastOpenedAt }
        } else {
            val f = filter(q.copy(words = q.target.split(" "), op = QOp.LIST))
            val tn = DataQueryParser.normalize(q.target)
            f.items.sortedWith(compareByDescending<ItemEntity> { if (q.kinds.isEmpty() || it.kind in q.kinds) 1 else 0 }
                .thenBy { kotlin.math.abs(DataQueryParser.normalize(it.name.substringBeforeLast('.')).length - tn.length) }
                .thenByDescending { it.lastOpenedAt }.thenByDescending { it.date }).firstOrNull()
        }
        if (target == null) {
            val msg = if (q.target == null || q.target == "this") t("Which file? Open the video/photo first (or say its name), then ask again.", "Kaunsi file? Pehle video/photo kholo (ya uska naam likho), phir poochho.", "कौन-सी फ़ाइल? पहले वीडियो/फ़ोटो खोलें या नाम लिखें।")
            else t("I couldn't find \"${q.target}\" in your drive.", "\"${q.target}\" drive mein nahi mili.", "\"${q.target}\" ड्राइव में नहीं मिली।") + closest(listOf(q.target))
            return Answer(msg, emptyList(), 0, 0, 1, q)
        }
        val note = if (current == null && (q.target == null || q.target == "this")) "_" + t("(the file you opened last)", "(jo file tumne last kholi thi)", "(जो फ़ाइल आख़िरी बार खोली)") + "_\n" else ""
        val body = if (q.op == QOp.CONTENT) {
            note + detailsCard(target) + "\n\n_" + t(
                "I check what's inside from its name, caption, duration, resolution, its thumbnail and 3 frames (25/50/75%) — on your phone, not by watching the whole video or hearing its audio.",
                "Andar kya hai, ye main naam, caption, duration, resolution, thumbnail aur 3 frames (25/50/75%) se phone pe hi check karta hoon — poori video dekh/sun ke nahi.",
                "अंदर क्या है, यह नाम, कैप्शन, अवधि, रिज़ॉल्यूशन, थंबनेल और 3 फ़्रेम (25/50/75%) से फ़ोन पर ही देखता हूँ — पूरा वीडियो देख/सुनकर नहीं।") + "_"
        } else note + detailsCard(target)
        return Answer(body, listOf("m:${target.messageId}"), 1, 0, 1, q, if (needsMeta(target)) listOf(target.messageId) else emptyList(), subject = target)
    }

    private fun overview(q: DataQuery): Answer {
        val total = files.sumOf { it.size }
        val sb = StringBuilder()
        sb.append(t("**${files.size} files · ${formatBytes(total)} · ${folders.size} folders**", "**${files.size} files · ${formatBytes(total)} · ${folders.size} folders**", "**${files.size} फ़ाइलें · ${formatBytes(total)} · ${folders.size} फ़ोल्डर**")).append("\n")
        files.groupBy { it.kind }.entries.sortedByDescending { e -> e.value.sumOf { it.size } }.forEach { (k, l) -> sb.append("• ").append(kindLabel(k)).append(": ").append(l.size).append(" · ").append(formatBytes(l.sumOf { it.size })).append("\n") }
        val tops = childrenOf[null].orEmpty().sortedByDescending { f -> filesUnder(f.id).sumOf { it.size } }
        if (tops.isNotEmpty() || filesIn[null].orEmpty().isNotEmpty()) {
            sb.append("\n").append(t("Folders (by size):", "Folders (size ke hisaab se):", "फ़ोल्डर (साइज़ से):")).append("\n")
            tops.forEach { f -> sb.append("• 📁 ").append(link(f)).append(" — ").append(folderStat(f.id)).append("\n") }
            val loose = filesIn[null].orEmpty()
            if (loose.isNotEmpty()) sb.append("• ").append(t("Outside folders (My Drive)", "Bina folder (My Drive)", "बिना फ़ोल्डर (My Drive)")).append(" — ").append(loose.size).append(" files · ").append(formatBytes(loose.sumOf { it.size })).append("\n")
        }
        files.maxByOrNull { it.size }?.let { sb.append("\n").append(t("Biggest file: ", "Sabse badi file: ", "सबसे बड़ी फ़ाइल: ")).append(link(it)).append(" — ").append(formatBytes(it.size)) }
        files.maxByOrNull { it.date }?.let { sb.append("\n").append(t("Latest upload: ", "Latest upload: ", "नया अपलोड: ")).append(link(it)).append(" — ").append(dateFmt.format(Date(it.date))) }
        val st = files.count { it.starred } + folders.count { it.starred }
        if (st > 0) sb.append("\n⭐ ").append(st).append(t(" starred", " starred", " स्टार"))
        return Answer(sb.toString().trimEnd(), tops.map { "f:" + it.id }, files.size, 0, 1, q)
    }

    private fun tree(q: DataQuery): Answer {
        val sb = StringBuilder()
        sb.append(t("**Folder tree · ${folders.size} folders · ${files.size} files**", "**Folder tree · ${folders.size} folders · ${files.size} files**", "**फ़ोल्डर ट्री · ${folders.size} फ़ोल्डर · ${files.size} फ़ाइलें**")).append("\n")
        sb.append("📂 My Drive — ").append(filesIn[null].orEmpty().size).append(t(" files directly", " files seedhe", " फ़ाइलें सीधे")).append("\n")
        val order = ArrayList<FolderEntity>()
        val seen = HashSet<String>()
        fun walk(parent: String?, depth: Int) {
            childrenOf[parent].orEmpty().sortedBy { it.name.lowercase(Locale.ROOT) }.forEach { f ->
                if (!seen.add(f.id)) return@forEach
                order.add(f)
                sb.append("   ".repeat(depth)).append("└ 📁 ").append(link(f)).append(" — ").append(folderStat(f.id))
                val direct = filesIn[f.id].orEmpty().size
                if (childrenOf[f.id].orEmpty().isNotEmpty()) sb.append(t(" ($direct directly)", " ($direct seedhe)", " ($direct सीधे)"))
                sb.append("\n")
                walk(f.id, depth + 1)
            }
        }
        walk(null, 1)
        if (folders.isEmpty()) sb.append(t("No folders yet.", "Abhi koi folder nahi hai.", "अभी कोई फ़ोल्डर नहीं।"))
        return Answer(sb.toString().trimEnd(), order.map { "f:" + it.id }, folders.size, 0, 1, q)
    }

    private fun emptyFolders(q: DataQuery): Answer {
        val empty = folders.filter { filesUnder(it.id).isEmpty() }.sortedBy { path(it.id).lowercase(Locale.ROOT) }
        val text = if (empty.isEmpty()) t("No empty folders — every folder has at least one file.", "Koi khali folder nahi hai — har folder mein kam se kam ek file hai.", "कोई खाली फ़ोल्डर नहीं है।")
        else t("**${empty.size} empty folder(s):**", "**${empty.size} khali folder:**", "**${empty.size} खाली फ़ोल्डर:**") + "\n" + empty.joinToString("\n") { "• 📁 [${safe(path(it.id))}](gd:f:${it.id})" + (if (childrenOf[it.id].orEmpty().isNotEmpty()) t(" (only empty subfolders)", " (andar sirf khali folders)", " (अंदर सिर्फ़ खाली फ़ोल्डर)") else "") }
        return Answer(text, empty.map { "f:" + it.id }, empty.size, 0, 1, q)
    }

    private fun folderRank(q: DataQuery): Answer {
        data class Row(val f: FolderEntity?, val n: Int, val bytes: Long)
        val rows = folders.map { f -> val l = filesUnder(f.id); Row(f, l.size, l.sumOf { it.size }) } +
            filesIn[null].orEmpty().let { listOf(Row(null, it.size, it.sumOf { x -> x.size })) }
        val sortedRows = if (q.desc) rows.sortedByDescending { it.bytes } else rows.sortedBy { it.bytes }
        if (folders.isEmpty()) return Answer(t("You have no folders yet.", "Abhi koi folder nahi hai.", "अभी कोई फ़ोल्डर नहीं है।"), emptyList(), 0, 0, 1, q)
        val sb = StringBuilder()
        val first = sortedRows.first { it.f != null }
        sb.append(if (q.desc) t("**Biggest folder:** ", "**Sabse bada folder:** ", "**सबसे बड़ा फ़ोल्डर:** ") else t("**Smallest folder:** ", "**Sabse chhota folder:** ", "**सबसे छोटा फ़ोल्डर:** "))
        sb.append("📁 [${safe(path(first.f!!.id))}](gd:f:${first.f.id}) — ${first.n} files · ${formatBytes(first.bytes)}\n\n")
        sb.append(t("All folders (incl. subfolders' files):", "Saare folders (subfolders ki files milake):", "सभी फ़ोल्डर (सबफ़ोल्डर समेत):")).append("\n")
        sortedRows.forEachIndexed { i, r ->
            val name = if (r.f == null) t("Outside folders (My Drive)", "Bina folder (My Drive)", "बिना फ़ोल्डर (My Drive)") else "📁 [${safe(path(r.f.id))}](gd:f:${r.f.id})"
            sb.append("${i + 1}. ").append(name).append(" — ").append(r.n).append(" files · ").append(formatBytes(r.bytes)).append("\n")
        }
        return Answer(sb.toString().trimEnd(), sortedRows.mapNotNull { it.f?.let { f -> "f:" + f.id } }, folders.size, 0, 1, q)
    }

    private fun folderContents(q: DataQuery): Answer {
        val fs = resolveFolders(q.folder ?: "")
        if (fs.isEmpty()) return folderMissingAnswer(q)
        val sb = StringBuilder()
        val keys = ArrayList<String>()
        val allFiles = ArrayList<ItemEntity>()
        fs.forEach { f ->
            val under = filesUnder(f.id)
            sb.append("**📁 ").append(safe(path(f.id))).append("** — ").append(under.size).append(" files · ").append(formatBytes(under.sumOf { it.size })).append("\n")
            val kinds = under.groupBy { it.kind }
            if (kinds.size > 1) sb.append(kinds.entries.sortedByDescending { e -> e.value.size }.joinToString(" · ") { (k, l) -> "${l.size} ${kindLabel(k).lowercase(Locale.ROOT)}" }).append("\n")
            val subs = childrenOf[f.id].orEmpty().sortedBy { it.name.lowercase(Locale.ROOT) }
            if (subs.isNotEmpty()) {
                sb.append(t("Subfolders:", "Andar ke folders:", "अंदर के फ़ोल्डर:")).append("\n")
                subs.forEach { s -> sb.append("• 📁 ").append(link(s)).append(" — ").append(folderStat(s.id)).append("\n"); keys.add("f:" + s.id) }
            }
            val direct = filesIn[f.id].orEmpty().sortedByDescending { it.date }
            if (direct.isEmpty() && subs.isEmpty()) sb.append(t("This folder is empty.", "Ye folder khali hai.", "यह फ़ोल्डर खाली है।")).append("\n")
            allFiles.addAll(direct)
        }
        val (pageKeys, p, pages) = page(allFiles.map { it.messageId.toString() }, q)
        val pageItems = pageKeys.map { k -> allFiles.first { it.messageId.toString() == k } }
        if (allFiles.isNotEmpty()) {
            sb.append(t("Files:", "Files:", "फ़ाइलें:")).append("\n")
            val startN = p * pageSize
            pageItems.forEachIndexed { i, it -> sb.append(line(it, startN + i + 1, showFolder = fs.size > 1)).append("\n") }
            sb.append(footer(allFiles.size, p, pages, startN + 1, startN + pageItems.size))
        }
        return Answer(sb.toString().trimEnd(), keys + pageItems.map { "m:${it.messageId}" }, allFiles.size, p, pages, q)
    }

    private fun duplicates(q: DataQuery): Answer {
        val f = filter(q.copy(op = QOp.LIST))
        if (f.folderMissing) return folderMissingAnswer(q)
        fun baseName(n: String) = DataQueryParser.normalize(n).replace(Regex("\\s*\\(\\d+\\)(?=\\.[^.]+$)|\\s*\\(\\d+\\)$|\\s*copy(?=\\.[^.]+$)|\\s*-\\s*copy"), "").trim()
        val groups = LinkedHashMap<String, MutableList<ItemEntity>>()
        f.items.filter { it.size > 0 }.forEach { i -> groups.getOrPut("${i.size}|${i.kind}") { ArrayList() }.add(i) }
        val dups = groups.values.filter { it.size >= 2 }.map { g ->
            val sameName = g.map { baseName(it.name) }.distinct().size == 1
            g.sortedBy { it.date } to sameName
        }.sortedByDescending { (g, _) -> g.first().size * (g.size - 1) }
        if (dups.isEmpty()) return Answer(t("No duplicates found${scopeText(q, f.folderNames)} — no two files have the same size and type.", "Koi duplicate nahi mila${scopeText(q, f.folderNames)} — kisi bhi do files ka size aur type same nahi hai.", "कोई डुप्लीकेट नहीं मिला।"), emptyList(), 0, 0, 1, q)
        val wasted = dups.sumOf { (g, _) -> g.first().size * (g.size - 1) }
        val sb = StringBuilder()
        sb.append(t("**${dups.size} duplicate group(s)** — extra copies use ${formatBytes(wasted)}", "**${dups.size} duplicate group** — extra copies ${formatBytes(wasted)} jagah le rahi hain", "**${dups.size} डुप्लीकेट ग्रुप** — अतिरिक्त कॉपी ${formatBytes(wasted)}")).append("\n")
        sb.append("_").append(t("Same size + same type (byte-exact size). \"same name\" = names match too.", "Same size + same type (size byte tak same). \"same naam\" = naam bhi same.", "एक ही साइज़ + टाइप।")).append("_\n")
        val keys = ArrayList<String>()
        dups.forEachIndexed { gi, (g, sameName) ->
            sb.append("\n").append(gi + 1).append(". ").append(formatBytes(g.first().size)).append(" × ").append(g.size).append(if (sameName) t(" (same name)", " (same naam)", " (एक ही नाम)") else "").append("\n")
            g.forEach { i -> sb.append("   ").append(line(i, null)).append("\n"); keys.add("m:${i.messageId}") }
        }
        return Answer(sb.toString().trimEnd(), keys, dups.size, 0, 1, q)
    }

    /** Compact facts for the language model: totals, every folder, and the given matches (as many as fit in [budget] chars). */
    fun modelContext(matches: List<ItemEntity>, budget: Int): String {
        val sb = StringBuilder()
        sb.append("Drive: ${files.size} files, ${formatBytes(files.sumOf { it.size })}, ${folders.size} folders. ")
        sb.append("By type: ").append(files.groupBy { it.kind }.entries.joinToString(", ") { (k, l) -> "${k.lowercase(Locale.ROOT)} ${l.size} (${formatBytes(l.sumOf { it.size })})" }).append(".\n")
        val fl = folders.sortedByDescending { f -> filesUnder(f.id).sumOf { it.size } }.map { f -> "${path(f.id)}: ${folderStat(f.id)}" }
        val fBudget = budget / 3
        val fText = StringBuilder("Folders: ")
        var shown = 0
        for (x in fl) { if (fText.length + x.length > fBudget) break; fText.append(x).append("; "); shown++ }
        if (shown < fl.size) fText.append("+${fl.size - shown} more folders")
        sb.append(fText.toString().trimEnd(' ', ';')).append("\n")
        if (matches.isNotEmpty()) {
            sb.append("Matching files (${matches.size}):\n")
            var n = 0
            for (i in matches) {
                val d = durationOf(i)?.let { ", " + fmtDur(it) } ?: ""
                val r = resLabel(i)?.let { ", $it" } ?: ""
                val l = "- ${i.name} (${kindLabel(i.kind)}, ${formatBytes(i.size)}$d$r, ${path(i.folderId)}, ${shortDate.format(Date(i.date))})\n"
                if (sb.length + l.length > budget) break
                sb.append(l); n++
            }
            if (n < matches.size) sb.append("(+${matches.size - n} more; the app shows the full list under your answer)\n")
        }
        return sb.toString()
    }

    companion object {
        /** v2.9.17: plain "p" labels only — never "4K"/"8K"/"2K" (a 3840×2160 file is "2160p"). */
        fun labelForShortSide(s: Int): String = when {
            s >= 4320 -> "4320p"; s >= 2160 -> "2160p"; s >= 1440 -> "1440p"; s >= 1080 -> "1080p"; s >= 720 -> "720p"; s >= 480 -> "480p"; s >= 360 -> "360p"; s >= 240 -> "240p"; else -> "${s}p"
        }

        /** v2.9.22 (Kanha 8:14 AM Nov 5: "sab chahiye the, 2 bataya"): every match is listed at once; only a list
         *  longer than this is paged ("aur dikhao"), and its cards still carry every match. */
        const val PAGE_SIZE = 500
    }
}
