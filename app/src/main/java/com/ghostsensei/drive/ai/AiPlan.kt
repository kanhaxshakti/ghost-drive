package com.ghostsensei.drive.ai

import android.content.Context
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.data.FolderEntity
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * v2.9.22 (Kanha 8:14 AM Nov 5: "order ki tarah maane — pehle meri baat samjhe, phir files dekhe kaun si kya hai,
 * phir kaam kare"): Ghost AI does drive work again, but always the same safe way:
 *   understand the ask → find ALL the files it means → show a short plan ("Ye 12 files 'Mandir' folder me move
 *   karu?") with the files → do it only after one tap on Confirm → report what happened.
 * Confirm is needed for anything that moves/trashes/restores, for bulk work (more than [DIRECT_MAX] files) and for
 * anything the chat model proposed. Only one rename, star/unstar of up to [DIRECT_MAX] files, a new folder and
 * opening a share link run straight away. Nothing is ever deleted permanently from the chat: "delete" = move to the
 * Bin (restorable). This replaces the v2.9.17 read-only rule (that one came from a background-removal chip that put
 * photos in a "Trash" folder by itself; now every change waits for the user's own tap).
 * Pure parts JVM-tested in GhostAiV2922Test.
 */
object AiPlan {
    const val TYPE = "plan"
    const val DIRECT_MAX = 5

    enum class Op { MOVE, RENAME, STAR, UNSTAR, NEW_FOLDER, TRASH, RESTORE, SHARE_LINK }

    data class Plan(
        val op: Op,
        val keys: List<String>,
        /** new name (RENAME), folder name (MOVE / NEW_FOLDER) */
        val name: String? = null,
        /** target folder id for MOVE (null = My Drive / to be created) */
        val folderId: String? = null,
        /** MOVE into a folder that doesn't exist yet: create it first */
        val createFolder: Boolean = false,
        val fromModel: Boolean = false,
    ) {
        val count: Int get() = keys.size
    }

    fun needsConfirm(p: Plan): Boolean = when {
        p.fromModel -> true
        p.op == Op.RENAME -> p.count > 1
        p.op == Op.STAR || p.op == Op.UNSTAR -> p.count > DIRECT_MAX
        p.op == Op.NEW_FOLDER || p.op == Op.SHARE_LINK -> false
        else -> true   // MOVE, TRASH, RESTORE
    }

    fun toStored(p: Plan): StoredAction = StoredAction(TYPE, p.keys, name = p.name, folderId = p.folderId, op = p.op.name,
        a = if (p.createFolder) 1.0 else 0.0, b = if (p.fromModel) 1.0 else 0.0, summary = "Plan")

    fun fromStored(s: StoredAction): Plan? = if (s.type != TYPE) null else runCatching {
        Plan(Op.valueOf(s.op ?: return null), s.keys, s.name, s.folderId, (s.a ?: 0.0) > 0.5, (s.b ?: 0.0) > 0.5)
    }.getOrNull()

    private fun t(lang: AppLang, en: String, hing: String, hi: String) = when (lang) { AppLang.ENGLISH -> en; AppLang.HINDI -> hi; else -> hing }

    private fun files(n: Int, lang: AppLang) = when (lang) {
        AppLang.ENGLISH -> if (n == 1) "1 file" else "$n files"; AppLang.HINDI -> "$n फ़ाइलें"; else -> "$n files"
    }

    /** The short plan line shown above Confirm. [first] = the name when it's one file. */
    fun question(p: Plan, lang: AppLang, first: String? = null): String {
        val what = if (p.count == 1 && first != null) "**$first**" else "**" + files(p.count, lang) + "**"
        val f = p.name ?: "My Drive"
        return when (p.op) {
            Op.MOVE -> if (p.createFolder) t(lang, "No folder \"$f\" yet — create it and move $what into it?", "\"$f\" folder abhi nahi hai — bana ke $what usme move karu?", "\"$f\" फ़ोल्डर अभी नहीं है — बनाकर $what उसमें डालूँ?")
                else t(lang, "Move $what to the \"$f\" folder?", "Ye $what \"$f\" folder me move karu?", "ये $what \"$f\" फ़ोल्डर में डालूँ?")
            Op.RENAME -> t(lang, "Rename $what to \"${p.name}\"?", "$what ka naam \"${p.name}\" kar du?", "$what का नाम \"${p.name}\" कर दूँ?")
            Op.STAR -> t(lang, "Star $what?", "Ye $what star karu?", "ये $what स्टार करूँ?")
            Op.UNSTAR -> t(lang, "Remove the star from $what?", "$what se star hata du?", "$what से स्टार हटा दूँ?")
            Op.NEW_FOLDER -> t(lang, "Create the folder \"$f\"?", "\"$f\" folder bana du?", "\"$f\" फ़ोल्डर बना दूँ?")
            Op.TRASH -> t(lang, "Move $what to the Bin? (You can restore them from drawer › Bin; nothing is deleted for good.)",
                "Ye $what Bin me daal du? (drawer › Bin se wapas la sakte ho; hamesha ke liye kuch delete nahi hoga.)",
                "ये $what बिन में डाल दूँ? (ड्रॉअर › बिन से वापस ला सकते हो; हमेशा के लिए कुछ डिलीट नहीं होगा।)")
            Op.RESTORE -> t(lang, "Restore $what from the Bin?", "Ye $what Bin se wapas lau?", "ये $what बिन से वापस लाऊँ?")
            Op.SHARE_LINK -> t(lang, "Make a share link for $what?", "$what ka share link banau?", "$what का शेयर लिंक बनाऊँ?")
        }
    }

    /** One line after it ran. */
    fun doneText(p: Plan, ok: Int, failed: Int, lang: AppLang, first: String? = null): String {
        val what = if (ok == 1 && first != null) "**$first**" else "**" + files(ok, lang) + "**"
        val f = p.name ?: "My Drive"
        val base = when (p.op) {
            Op.MOVE -> t(lang, "Done ✓ $what moved to \"$f\".", "Ho gaya ✓ $what \"$f\" folder me chali gayi.", "हो गया ✓ $what \"$f\" में चली गईं।")
            Op.RENAME -> t(lang, "Done ✓ renamed to \"${p.name}\".", "Ho gaya ✓ naam \"${p.name}\" kar diya.", "हो गया ✓ नाम \"${p.name}\" कर दिया।")
            Op.STAR -> t(lang, "Done ✓ $what starred ⭐", "Ho gaya ✓ $what star ho gayi ⭐", "हो गया ✓ $what स्टार हो गईं ⭐")
            Op.UNSTAR -> t(lang, "Done ✓ star removed from $what.", "Ho gaya ✓ $what se star hat gaya.", "हो गया ✓ $what से स्टार हट गया।")
            Op.NEW_FOLDER -> t(lang, "Done ✓ folder \"$f\" created.", "Ho gaya ✓ \"$f\" folder ban gaya.", "हो गया ✓ \"$f\" फ़ोल्डर बन गया।")
            Op.TRASH -> t(lang, "Done ✓ $what moved to the Bin (restore any time from drawer › Bin).", "Ho gaya ✓ $what Bin me chali gayi (drawer › Bin se kabhi bhi wapas).", "हो गया ✓ $what बिन में (ड्रॉअर › बिन से कभी भी वापस)।")
            Op.RESTORE -> t(lang, "Done ✓ $what restored — they're back in your lists.", "Ho gaya ✓ $what wapas aa gayi — lists me dikh rahi hain.", "हो गया ✓ $what वापस आ गईं।")
            Op.SHARE_LINK -> t(lang, "Opening the share link for $what.", "$what ka share link khol raha hoon.", "$what का शेयर लिंक खोल रहा हूँ।")
        }
        return if (failed > 0) base + "\n" + t(lang, "$failed couldn't be done.", "$failed nahi ho payi.", "$failed नहीं हो पाईं।") else base
    }

    fun nothingFound(lang: AppLang, what: String): String =
        t(lang, "I couldn't find files for \"$what\". Tell me the name, type or what's in them (e.g. \"temple photos\").",
            "\"$what\" ke liye koi file nahi mili. Naam, type ya andar kya hai batao (jaise \"mandir wali photos\").",
            "\"$what\" के लिए कोई फ़ाइल नहीं मिली। नाम, टाइप या अंदर क्या है बताइए।")

    private val LIST_ASK = Regex("(?i)(\\b(saari|sari|saare|sare|sab|sabhi|sabko|all|every|list|kitne|kitni|kitna)\\b|kaun\\s*kaun|kon\\s*kon|konsi|kaunsi|kaun\\s*si|naam\\s+batao|name\\s+batao|\\bshow\\s+me\\b|सारी|सारे|सब|सभी|कितनी|कितने)")

    /** v2.9.22: is this an ask for a list of files ("mandir wali saari photos ka naam batao")? */
    fun wantsList(q: String): Boolean = LIST_ASK.containsMatchIn(q)

    fun cancelledText(lang: AppLang): String = t(lang, "Cancelled — nothing changed.", "Cancel kar diya — kuch nahi badla.", "रद्द — कुछ नहीं बदला।")

    /**
     * Builds the plan from what was understood: [targets] = ALL files found for the ask, [inBin] = keys now in the Bin.
     * TRASH / MOVE / STAR / RENAME / SHARE work on files outside the Bin, RESTORE only on files in it.
     */
    fun build(op: Op, targets: List<DriveItem>, inBin: Set<String>, name: String? = null, folders: List<FolderEntity> = emptyList(), fromModel: Boolean = false): Plan? {
        val pool = if (op == Op.RESTORE) targets.filter { it.key in inBin } else targets.filter { it.key !in inBin }
        if (op == Op.NEW_FOLDER) return name?.takeIf { it.isNotBlank() }?.let { Plan(op, emptyList(), it.trim(), fromModel = fromModel) }
        val keys = pool.map { it.key }.distinct()
        if (keys.isEmpty()) return null
        return when (op) {
            Op.MOVE -> {
                val n = name?.trim().orEmpty()
                val f = folderFor(n, folders)
                val files = keys.filter { k -> f == null || k != "f:" + f.id }
                if (files.isEmpty()) null
                else if (n.isBlank() || n.equals("my drive", true) || n.equals("root", true)) Plan(op, files, "My Drive", null, false, fromModel)
                else Plan(op, files, f?.name ?: n, f?.id, f == null, fromModel)
            }
            Op.RENAME -> if (name.isNullOrBlank()) null else Plan(op, keys.take(1), name.trim(), fromModel = fromModel)
            Op.SHARE_LINK -> Plan(op, keys.filter { it.startsWith("m:") }.take(1).ifEmpty { return null }, fromModel = fromModel)
            else -> Plan(op, keys, fromModel = fromModel)
        }
    }

    fun folderFor(name: String, folders: List<FolderEntity>): FolderEntity? {
        val l = name.lowercase().removeSuffix(" folder").trim()
        if (l.isBlank()) return null
        return folders.firstOrNull { it.name.lowercase() == l } ?: folders.firstOrNull { it.name.lowercase().removeSuffix("s") == l.removeSuffix("s") }
    }

    // ------------------------------------------------------------------ running it (repository layer)
    /** Share-link requests from the chat → the Drive screen opens its share-link sheet for that file. */
    val shareLink = MutableStateFlow<Long?>(null)

    data class Result(val ok: Int, val failed: Int, val text: String)

    /** What a plan needs from the drive (the app's repository layer; a fake in tests). */
    interface Runner {
        suspend fun createFolder(name: String): String
        suspend fun move(items: List<DriveItem>, folderId: String?): Boolean
        suspend fun rename(item: DriveItem, name: String)
        suspend fun star(items: List<DriveItem>, on: Boolean)
        /** ONE write for the whole batch (the lists update once, all together) */
        fun toBin(keys: List<String>)
        fun fromBin(keys: List<String>)
        fun shareLink(messageId: Long)
        suspend fun changed() {}
    }

    /** Runs a confirmed plan on [items] (the plan's files as they are now). Pure apart from [runner]. */
    suspend fun run(p: Plan, items: List<DriveItem>, folders: List<FolderEntity>, runner: Runner, lang: AppLang): Result {
        val missing = (p.keys.size - items.size).coerceAtLeast(0)
        val first = items.singleOrNull()?.name
        var ok = items.size
        var failed = missing
        when (p.op) {
            Op.MOVE -> {
                val target = when {
                    p.name == "My Drive" && p.folderId == null && !p.createFolder -> null
                    p.createFolder -> folderFor(p.name.orEmpty(), folders)?.id ?: runner.createFolder(p.name.orEmpty())
                    else -> p.folderId
                }
                if (items.isNotEmpty() && !runCatching { runner.move(items, target) }.getOrDefault(false)) { failed += items.size; ok = 0 }
            }
            Op.RENAME -> items.firstOrNull()?.let { runCatching { runner.rename(it, p.name.orEmpty()) }.onFailure { ok = 0; failed += 1 } }
            Op.STAR, Op.UNSTAR -> if (items.isNotEmpty()) runCatching { runner.star(items, p.op == Op.STAR) }.onFailure { failed += ok; ok = 0 }
            Op.NEW_FOLDER -> { ok = if (runCatching { runner.createFolder(p.name.orEmpty()) }.isSuccess) 1 else { failed = 1; 0 } }
            Op.TRASH -> runner.toBin(items.map { it.key })
            Op.RESTORE -> runner.fromBin(items.map { it.key })
            Op.SHARE_LINK -> (items.firstOrNull() as? DriveItem.File)?.let { runner.shareLink(it.f.messageId) }
        }
        if (p.op != Op.NEW_FOLDER && p.op != Op.SHARE_LINK) runCatching { runner.changed() }
        return Result(ok, failed, doneText(p, ok, failed, lang, first))
    }

    suspend fun execute(context: Context, p: Plan, lang: AppLang): Result {
        val repo = Graph.repo
        val bin = com.ghostsensei.drive.ui.drawer.BinStore.get(context)
        val folders = repo.dao.allFolders()
        val items: List<DriveItem> = p.keys.mapNotNull { k ->
            when {
                k.startsWith("m:") -> k.removePrefix("m:").toLongOrNull()?.let { repo.dao.item(it) }?.let { DriveItem.File(it) }
                k.startsWith("f:") -> folders.firstOrNull { it.id == k.removePrefix("f:") }?.let { DriveItem.Folder(it) }
                else -> null
            }
        }
        return run(p, items, folders, object : Runner {
            override suspend fun createFolder(name: String): String = repo.createFolder(name, null).id
            override suspend fun move(items: List<DriveItem>, folderId: String?): Boolean = repo.move(items, folderId)
            override suspend fun rename(item: DriveItem, name: String) = repo.rename(item, name)
            override suspend fun star(items: List<DriveItem>, on: Boolean) = repo.setStarred(items, on)
            override fun toBin(keys: List<String>) = bin.add(keys)
            override fun fromBin(keys: List<String>) = bin.remove(keys)
            override fun shareLink(messageId: Long) { shareLink.value = messageId }
            override suspend fun changed() { repo.metaChanged() }
        }, lang)
    }
}
