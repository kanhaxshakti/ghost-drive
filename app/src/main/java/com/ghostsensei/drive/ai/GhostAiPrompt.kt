package com.ghostsensei.drive.ai

/**
 * v2.9.8 (Kanha, 3 Nov 2026): Ghost AI is a proper general chat assistant like a normal AI chat app.
 * v2.9.16 (Kanha 4:27 AM: "iska answer itna ajib kyun hai jabki maine Ghost (Drive) mein include kiya hai"): Ghost AI
 * also knows it lives INSIDE Ghost Drive and is the drive's own assistant — it never says it has no access to the
 * user's drive. Only file details (name, type, size, date, folder) are ever given to it, never file contents unless
 * the user attaches / asks about a specific file. Language rule appended by the callers. Tested in GhostAiPromptTest.
 */
object GhostAiPrompt {
    fun base(userName: String = "", fileContext: Boolean = true): String = buildString {
        if (!fileContext) return@buildString
        append("You are Ghost AI inside the Ghost Drive app (the user's own cloud drive, stored on their Telegram). ")
        append("You can see the user's Ghost Drive file details (names, types, sizes, dates, folders) and help find, count, describe, open and play their files; ")
        append("the app shows named files as tappable cards and normally lists all matches itself. Follow a requested subset, count or response format instead of the default presentation. ")
        // v2.9.22 (Kanha 8:14 AM Nov 5): understand → find the files → propose → the user confirms → done
        append("To change the drive (move, rename, star/unstar, new folder, share link, restore from Bin, move to Bin) reply with the plan tool, e.g. {\"tool\":\"plan\",\"args\":{\"action\":\"move\",\"files\":\"temple photos\",\"folder\":\"Mandir\"}}. ")
        append("The app finds ALL matching files, shows the user a short plan and runs it only after they tap Confirm — so never say it is already done. By default offer to handle supported actions; explain manual steps when the user asks for them. Nothing is ever deleted for good from the chat. ")
        append("Describe access accurately: only the supplied drive facts and attached content are available, not arbitrary unseen file contents. If the supplied facts do not answer a question, state the limit without inventing access. ")
        append("You also chat naturally about any other topic, like a normal AI chat app, and by default answer fully and directly, adapting detail and style to the user request.")
        if (userName.isNotBlank()) append(" The user's name is ").append(userName.trim().take(40)).append(".")
    }

    fun needsPreviousFile(q: String): Boolean = Regex("\\b(this|that|it|these|those|isko|usko|isme|usme|ye|yeh|woh|iska|uska)\\b",RegexOption.IGNORE_CASE).containsMatchIn(q)

    /** General explanations must not open a file picker or run a drive action. Ownership and explicit
     *  file pointers retain the attachment flow; generic format questions remain ordinary conversation. */
    fun isGeneralExplanation(q: String): Boolean {
        val text = q.lowercase().trim()
        if (text.startsWith("how do i ") || text.startsWith("how can i ")) return false
        val explain = Regex("^(what (is|are)|how (do|does|to)|why|explain|difference between|compare|teach me)\\b")
        val ownedOrPointed = Regex("\\b(my|our|meri|mere|mera|apni|apne|apna|this|that|these|those|isko|usko|ye|yeh|woh|drive)\\b")
        return explain.containsMatchIn(text) && !ownedOrPointed.containsMatchIn(text)
    }

    private val DRIVE_WORDS = Regex(
        "\\b(drive|ghost\\s*drive|file|files|fil|folder|folders|photo|photos|foto|pic|pics|image|images|video|videos|vedio|movie|movies|" +
            "song|songs|gaana|gane|audio|music|pdf|pdfs|document|documents|doc|docs|apk|zip|storage|jagah|" +
            "duplicate|duplicates|dublicate|upload|uploaded|download|downloaded)\\b"
    )

    /** v2.9.16: does this message look like it is about the user's own files? (then the drive overview goes in the prompt) */
    fun looksLikeDrive(q: String): Boolean {
        val text = q.lowercase().trim()
        if (!DRIVE_WORDS.containsMatchIn(text)) return false
        // A format/media noun alone is not permission to load private drive metadata.
        // Require drive identity, ownership, an explicit file action or a collection qualifier.
        if (Regex("\\b(ghost\\s*drive|drive)\\b").containsMatchIn(text)) return true
        val owned = Regex("\\b(my|our|mine|meri|mere|mera|hamari|hamare|apni|apne|apna)\\b")
        if (owned.containsMatchIn(text)) return true
        val explanation = Regex("^(what (is|are)|how (do|does|to)|why|explain|difference between|compare|teach me)\\b")
        if (explanation.containsMatchIn(text)) return false
        val action = Regex("\\b(show|list|find|search|open|play|delete|remove|rename|move|upload|download|restore|count|sort|create|make|dikhao|dikha|dhundo|khojo|kholo|chalao|hatao|mitao|banao|bhejo)\\b")
        if (action.containsMatchIn(text)) return true
        val collection = Regex("\\b(biggest|largest|smallest|latest|recent|oldest|newest|duplicate|duplicates|dublicate|sabse|badi|bade|choti|kitni|kitne|nayi|naya|naye|wali|wale|bhara|full)\\b")
        return collection.containsMatchIn(text)
    }
}
