package com.ghostsensei.drive.ai

import kotlinx.serialization.Serializable
import java.util.Locale

/**
 * v2.6 📎 attachments in Ghost AI chat. A file picked from the drive ("m:<messageId>") or from the phone
 * ("p:<content uri>"). Phone files are edited from the phone; only the result goes to the drive (and the original
 * too when the user chose "Drive mein bhi daalo").
 */
@Serializable
data class ChatAttachment(
    val key: String,
    val name: String,
    /** FileKind name: IMAGE / VIDEO / AUDIO / … */
    val kind: String,
    val size: Long = 0,
    val messageId: Long = 0,
    val uri: String? = null,
    val mime: String? = null,
) {
    val isDrive: Boolean get() = messageId != 0L
    val isImage: Boolean get() = kind == "IMAGE"
    val isVideo: Boolean get() = kind == "VIDEO"

    companion object {
        fun drive(messageId: Long, name: String, kind: String, size: Long) = ChatAttachment("m:$messageId", name, kind, size, messageId)
        fun phone(uri: String, name: String, kind: String, size: Long, mime: String?) = ChatAttachment("p:$uri", name, kind, size, 0, uri, mime)

        /** FileKind name for a phone file from its mime type / name. */
        fun kindOf(mime: String?, name: String): String {
            val m = mime?.lowercase(Locale.ROOT).orEmpty()
            val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            return when {
                m.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp") -> "IMAGE"
                m.startsWith("video/") || ext in setOf("mp4", "mkv", "mov", "webm", "3gp", "avi", "m4v") -> "VIDEO"
                m.startsWith("audio/") || ext in setOf("mp3", "m4a", "aac", "wav", "ogg", "opus", "flac") -> "AUDIO"
                m == "application/pdf" || ext == "pdf" -> "PDF"
                else -> "OTHER"
            }
        }
    }
}

/** What the picker should show. */
enum class PickFilter { IMAGE, VIDEO, MEDIA, ANY;
    fun accepts(kind: String): Boolean = when (this) {
        IMAGE -> kind == "IMAGE"; VIDEO -> kind == "VIDEO"; MEDIA -> kind == "IMAGE" || kind == "VIDEO"; ANY -> true
    }
}

/** A command that works on files. */
sealed interface FileCmd {
    data class Edit(val op: EditOp, val a: Double? = null, val b: Double? = null) : FileCmd
    /** details card; [content] = "is video mein kya hai" (adds the on-device look) */
    data class Details(val content: Boolean) : FileCmd
    data object Play : FileCmd
    /** v2.7 photo AI tools (blur, bokeh, sky, expand, faces, adjust…) — [op] = AiPhotoOps op string */
    data class Photo(val op: String, val a: Double? = null) : FileCmd
    data object Delete : FileCmd
    data class Rename(val newName: String) : FileCmd

    /** the files this command can work on */
    val filter: PickFilter get() = when (this) {
        is Edit -> when {
            op.forImage && op.forVideo -> PickFilter.MEDIA
            op.forImage -> PickFilter.IMAGE
            else -> PickFilter.VIDEO
        }
        is Play -> PickFilter.MEDIA
        else -> PickFilter.ANY
    }
    /** how many files it needs at least */
    val min: Int get() = if (this is Edit && op == EditOp.MERGE) 2 else 1
    /** whether it uses one file (the newest) or every fitting file */
    val single: Boolean get() = this is Play || this is Rename || (this is Edit && op == EditOp.OPEN_EDITOR)
}

sealed interface AttachRoute {
    /** not a file command for the attachments / context: the normal chat path handles it */
    data object PassThrough : AttachRoute
    /** run [cmd] on [targets] (attached files, or the one the chat is about) */
    data class Apply(val cmd: FileCmd, val targets: List<ChatAttachment>, val fromContext: Boolean) : AttachRoute
    /**
     * the command needs a file and none is attached / known → open the picker (filtered) and run it after picking.
     * [have] = attached files that don't fit (e.g. a video for "background hata do"); [keep] = fitting ones to keep (merge).
     */
    data class Pick(val cmd: FileCmd, val filter: PickFilter, val min: Int, val have: List<ChatAttachment> = emptyList(), val keep: List<ChatAttachment> = emptyList()) : AttachRoute
}

/**
 * Pure routing (JVM-tested): which files does this message's command apply to?
 * 1. attached files (📎 chips) win;
 * 2. else "is photo / is video / this" means the last file attached, opened or shown in this chat ([context], newest first);
 * 3. else the picker opens (pre-filtered) instead of a dead end.
 * A command naming a file ("IMG_1234 ka background hata do") goes the normal way (search by name).
 */
object AttachRouter {
    /** words that only point at "the file(s) we're talking about" */
    private val GENERIC = IntentParser.THIS_WORDS + setOf(
        "photo", "photos", "pic", "pics", "picture", "pictures", "image", "images", "tasveer", "tasvir", "video", "videos", "clip", "clips",
        "file", "files", "dono", "donon", "sab", "sabhi", "saari", "sari", "saare", "sare", "inko", "inhe", "inhein", "in", "unko", "un", "these", "those",
        "them", "both", "all", "wali", "wala", "wale", "chuni", "chuna", "selected", "attached", "attach", "upar", "wo", "woh", "vo", "usko", "uska", "uski",
        "this", "that", "iss", "isse", "ismein", "isme", "and", "aur", "ko", "ka", "ki", "ke", "se", "me", "mein", "do", "karo", "kar", "the", "a", "an",
        "फ़ोटो", "फोटो", "वीडियो", "इन", "इन्हें", "दोनों", "सब", "उस", "उसे", "को", "का", "की", "के",
    )

    fun isGeneric(target: String?): Boolean {
        if (target == null || target == "this" || target.isBlank()) return true
        val words = target.lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotBlank() }
        return words.isEmpty() || words.all { it in GENERIC }
    }

    /** The file command in [q] and its target words, or null for anything else (data questions, how-tos, chat). */
    fun command(q: String, folderNames: List<String> = emptyList(), hasAttachments: Boolean = false): Pair<FileCmd, String>? {
        if (GhostAiPrompt.isGeneralExplanation(q)) return null
        val intent = IntentParser.parse(q)
        // edits / delete / rename are clear commands ("kya is video ko trim kar sakte ho" is a trim, not a description)
        when (intent) {
            is AiIntent.Edit -> return FileCmd.Edit(intent.op, intent.a, intent.b) to intent.target
            is AiIntent.Delete -> return FileCmd.Delete to intent.target
            is AiIntent.Rename -> return FileCmd.Rename(intent.newName) to intent.target
            else -> Unit
        }
        val dq = DataQueryParser.parse(q, folderNames)
        // v2.6 "in image main kya je" / "is photo mein kya hai" / "ye kya hai" (with a file attached) → describe the file(s)
        if (ChatRouter.isContentAsk(q, hasAttachments) && (dq == null || dq.op !in setOf(QOp.DETAILS, QOp.CONTENT) || isGeneric(dq.target))) {
            return FileCmd.Details(true) to "this"
        }
        if (dq != null && (dq.op == QOp.DETAILS || dq.op == QOp.CONTENT)) return FileCmd.Details(dq.op == QOp.CONTENT) to (dq.target ?: "this")
        if (intent is AiIntent.Play) return FileCmd.Play to intent.target
        return null
    }

    /** "photo" / "video" said in the text narrows which file "is …" means. */
    fun kindHint(q: String): String? {
        val s = " " + q.lowercase(Locale.ROOT) + " "
        val photo = Regex("\\b(photo|photos|pic|pics|picture|image|images|tasveer|tasvir|selfie)\\b").containsMatchIn(s) || s.contains("फ़ोटो") || s.contains("फोटो")
        val video = Regex("\\b(video|videos|clip|clips|movie|vedio|vidio)\\b").containsMatchIn(s) || s.contains("वीडियो")
        return when { photo && !video -> "IMAGE"; video && !photo -> "VIDEO"; else -> null }
    }

    /**
     * [lastShown] = the files of the newest answer that listed files ("in images mein kya hai" after a list of 3 photos
     * means all 3).
     */
    fun route(q: String, attachments: List<ChatAttachment>, context: List<ChatAttachment>, folderNames: List<String> = emptyList(), lastShown: List<ChatAttachment> = emptyList()): AttachRoute {
        val (cmd, target) = command(q, folderNames, attachments.isNotEmpty()) ?: return AttachRoute.PassThrough
        // a named file ("IMG_1234 ka background hata do") with nothing attached → the normal search by name
        if (!isGeneric(target) && attachments.isEmpty()) return AttachRoute.PassThrough
        val hint = kindHint(q)
        var filter = cmd.filter
        if (hint != null && filter.accepts(hint) && (filter == PickFilter.ANY || filter == PickFilter.MEDIA)) filter = if (hint == "IMAGE") PickFilter.IMAGE else PickFilter.VIDEO
        if (attachments.isNotEmpty()) {
            val fit = attachments.filter { filter.accepts(it.kind) }
            val misfit = attachments.filter { !filter.accepts(it.kind) }
            if (fit.size < cmd.min) return AttachRoute.Pick(cmd, filter, cmd.min, have = misfit, keep = fit)
            return AttachRoute.Apply(cmd, if (cmd.single) fit.take(1) else fit, fromContext = false)
        }
        // v2.9.22: "inko delete karo / inhe Bin me daalo" right after a list → every listed file (a plan with Confirm)
        if (cmd is FileCmd.Delete && ChatRouter.isPlural(q)) {
            val many = lastShown.filter { filter.accepts(it.kind) }
            if (many.isNotEmpty()) return AttachRoute.Apply(cmd, many, fromContext = true)
        }
        // "in images mein kya hai" right after a list → every listed file that fits (no cap)
        if (cmd is FileCmd.Details && ChatRouter.isPlural(q)) {
            val many = lastShown.filter { filter.accepts(it.kind) }
            if (many.isNotEmpty()) return AttachRoute.Apply(cmd, many, fromContext = true)
        }
        // nothing attached: the file this chat is about (newest first), never more than one
        val ctxFit = context.firstOrNull { filter.accepts(it.kind) }
        if (cmd.min <= 1 && ctxFit != null) return AttachRoute.Apply(cmd, listOf(ctxFit), fromContext = true)
        return AttachRoute.Pick(cmd, filter, cmd.min, keep = if (cmd.min > 1) listOfNotNull(ctxFit) else emptyList())
    }
}

/**
 * v2.6 chatbot routing (Kanha 2:11 PM: "ise ek chat bot banao"): only CLEAR commands and data questions go to the
 * instant engine; everything else is a conversation for the model. Pure, JVM-tested.
 */
object ChatRouter {
    private val MEDIA = Regex("\\b(image|images|imag|imge|photo|photos|foto|pic|pics|picture|pictures|tasveer|tasvir|video|videos|vedio|vidio|clip|clips|frame|frames|selfie|screenshot)\\b")
    private val POINTER = Regex("\\b(is|iss|in|inme|inmein|isme|ismein|ismai|inmai|ye|yeh|ya|this|these|un|us|usme|unme|wo|woh|isko|inko)\\b")
    private val ASK = Regex("\\b(kya|kia|kyaa|kiya|what|whats|kaun|kon|kaisi|kaisa)\\b")
    private val DESCRIBE = Regex("\\b(describe|explain|samjhao|samjha|batao\\s+(is|in|ye)|(me|mein|main|mai|mage|mei|ma|andar|isme|inme|ismein|inmein)\\s+(kya|kia|kyaa|what)|kya\\s+(dikh|dikha|likha|hota|ho\\s+raha)\\w*|what'?s?\\s+(in|inside|this))\\b")
    private val PLURAL = Regex("\\b(in|inme|inmein|inko|inhe|these|those|images|photos|pics|pictures|videos|clips|sab|saari|saare|sari|sare|dono|donon|un|unme|all)\\b")
    private val SUPERLATIVE = Regex("\\b(sabse|sbse|biggest|largest|smallest|longest|shortest|newest|oldest|latest|top|folder|kal|aaj|parso)\\b")

    private fun norm(q: String) = " " + q.lowercase(java.util.Locale.ROOT).replace(Regex("[?!.,।]+"), " ").replace(Regex("\\s+"), " ").trim() + " "

    /** "in image main kya je", "is photo mein kya hai", "ye kya hai" (a file attached), "describe this" */
    fun isContentAsk(q: String, hasAttachments: Boolean = false): Boolean {
        val s = norm(q)
        if (SUPERLATIVE.containsMatchIn(s)) return false
        val media = MEDIA.containsMatchIn(s)
        val pointer = POINTER.containsMatchIn(s)
        val describe = DESCRIBE.containsMatchIn(s)
        val ask = ASK.containsMatchIn(s) || describe
        return (ask && pointer && (media || hasAttachments)) || (describe && media)
    }

    fun isPlural(q: String): Boolean = PLURAL.containsMatchIn(norm(q))

    /** Hinglish filler / typos that are never a file name ("je", "he", "main", "mage"…). */
    val FILLER = setOf(
        "je", "he", "hai", "h", "hain", "hy", "hae", "ha", "main", "mai", "mage", "mein", "me", "ma", "mei", "ka", "ki", "ke", "ko", "kya", "kia", "kyaa", "ky",
        "kyu", "kyun", "kaise", "kaisa", "kaisi", "toh", "to", "bhi", "na", "naa", "ne", "ye", "yeh", "wo", "woh", "vo", "koi", "kuch", "batao", "bata", "btao",
        "bta", "do", "de", "dena", "please", "plz", "pls", "bhai", "yaar", "yar", "bro", "in", "inme", "inmein", "isme", "ismein", "is", "iss", "un", "us",
        "the", "a", "an", "is", "what", "how", "why", "tell", "me", "mujhe", "muje", "tum", "aap", "tu", "hum", "main", "mera", "meri", "mere", "apna", "apni",
        "and", "aur", "or", "ya", "se", "par", "pe", "tha", "thi", "the", "hota", "hoti", "kar", "karo", "kr", "kro", "sakte", "sakta", "skte", "ho", "hu", "hoon",
    )

    /** The words of [q] that could name something (filler and typos removed). */
    fun meaningfulWords(q: String): List<String> = norm(q).trim().split(" ").filter { it.length > 1 && it !in FILLER }

    /**
     * A data answer is only trusted when it is a clear question: a search word that matched nothing means the
     * engine misread a sentence, so it goes to the chat model instead of "couldn't find 'je'".
     */
    fun trustData(op: QOp, searchWords: List<String>, target: String?, total: Int): Boolean {
        val words = searchWords.filter { it !in FILLER }
        return when (op) {
            QOp.DETAILS, QOp.CONTENT -> target == null || target == "this" || total > 0
            else -> words.isEmpty() || total > 0
        }
    }

    /** Small talk / any-topic question: never the file engine. */
    private val SMALLTALK = Regex("^\\s*(hi+|hello+|hey+|helo|hlo|namaste|namaskar|salaam|good\\s+(morning|night|evening|afternoon)|gm|gn|thanks?|thank\\s+you|thx|shukriya|dhanyavad|ok+|okay|acha|achha|accha|hmm+|kaise\\s+ho|kya\\s+haal|how\\s+are\\s+you|who\\s+are\\s+you|tum\\s+kaun\\s+ho|aap\\s+kaun\\s+ho|kaun\\s+ho)\\b")
    fun isSmallTalk(q: String): Boolean = SMALLTALK.containsMatchIn(norm(q).trim())
}
