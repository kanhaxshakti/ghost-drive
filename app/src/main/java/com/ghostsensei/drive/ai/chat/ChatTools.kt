package com.ghostsensei.drive.ai.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import java.util.Locale

/** What a tool works on. */
enum class ToolTarget { NONE, ANY_FILE, IMAGE, VIDEO, VIDEOS }

enum class ArgType { STR, NUM }

data class ArgSpec(val type: ArgType, val required: Boolean = false, val min: Double? = null, val max: Double? = null, val choices: Set<String>? = null)

/** [op] = the EditWorker / AiPhotoOps op string (null for non-edit tools). */
data class ToolDef(val id: String, val target: ToolTarget, val args: Map<String, ArgSpec> = emptyMap(), val op: String? = null, val help: String)

data class ToolCall(val tool: ToolDef, val args: Map<String, Any>) {
    fun str(k: String): String? = args[k] as? String
    fun num(k: String): Double? = args[k] as? Double
}

sealed interface ToolParse {
    /** plain answer, no tool */
    data class Text(val text: String) : ToolParse
    data class Call(val call: ToolCall, val text: String) : ToolParse
    /** looked like a tool call but failed validation (the app answers honestly instead of guessing) */
    data class Invalid(val reason: String, val text: String) : ToolParse
}

/**
 * v2.7: the fixed tool list Ghost AI may call. The model answers with ONE JSON line like
 * {"tool":"blur","args":{"strength":12}}; the app validates it here (unknown tool / bad args → Invalid) and executes it.
 */
object ChatTools {
    private val S = ArgSpec(ArgType.STR)
    private val FILE = "file" to S
    private val RATIOS = setOf("1:1", "9:16", "4:5", "16:9")

    val ALL: List<ToolDef> = listOf(
        ToolDef("search", ToolTarget.NONE, mapOf("query" to ArgSpec(ArgType.STR, required = true)), help = "find files by name/words"),
        ToolDef("list", ToolTarget.NONE, mapOf("type" to ArgSpec(ArgType.STR, choices = setOf("photo", "video", "audio", "document", "any")), "folder" to S,
            "sort" to ArgSpec(ArgType.STR, choices = setOf("size", "date", "duration", "name")), "limit" to ArgSpec(ArgType.NUM, min = 1.0, max = 200.0)), help = "list/sort files"),
        ToolDef("open", ToolTarget.ANY_FILE, mapOf(FILE), help = "open a file"),
        ToolDef("play", ToolTarget.ANY_FILE, mapOf(FILE), help = "play a video/audio"),
        ToolDef("details", ToolTarget.ANY_FILE, mapOf(FILE), help = "file details"),
        ToolDef("blur", ToolTarget.IMAGE, mapOf(FILE, "strength" to ArgSpec(ArgType.NUM, min = 1.0, max = 25.0)), "BLUR", "blur the photo"),
        ToolDef("pixelate", ToolTarget.IMAGE, mapOf(FILE, "size" to ArgSpec(ArgType.NUM, min = 4.0, max = 128.0)), "PIXELATE", "pixelate"),
        ToolDef("blur_faces", ToolTarget.IMAGE, mapOf(FILE), "BLUR_FACES", "blur all faces"),
        ToolDef("remove_bg", ToolTarget.IMAGE, mapOf(FILE), "REMOVE_BG", "remove background"),
        ToolDef("replace_bg", ToolTarget.IMAGE, mapOf(FILE, "color" to S), "BG_COLOR", "new background colour"),
        ToolDef("upscale", ToolTarget.IMAGE, mapOf(FILE, "scale" to ArgSpec(ArgType.NUM, min = 2.0, max = 4.0)), "UPSCALE_2X", "AI Ultra HD"),
        ToolDef("erase", ToolTarget.IMAGE, mapOf(FILE), "ERASE", "AI Erase (opens the brush)"),
        ToolDef("bokeh", ToolTarget.IMAGE, mapOf(FILE, "strength" to ArgSpec(ArgType.NUM, min = 0.0, max = 1.0)), "BOKEH", "portrait background blur"),
        ToolDef("sky", ToolTarget.IMAGE, mapOf(FILE, "preset" to ArgSpec(ArgType.NUM, min = 0.0, max = 5.0)), "SKY", "replace the sky"),
        ToolDef("expand", ToolTarget.IMAGE, mapOf(FILE, "ratio" to ArgSpec(ArgType.STR, choices = RATIOS)), "EXPAND_9_16", "extend the canvas"),
        ToolDef("adjust", ToolTarget.IMAGE, mapOf(FILE, "brightness" to ArgSpec(ArgType.NUM, min = -1.0, max = 1.0), "contrast" to ArgSpec(ArgType.NUM, min = -1.0, max = 1.0),
            "saturation" to ArgSpec(ArgType.NUM, min = -1.0, max = 1.0), "warmth" to ArgSpec(ArgType.NUM, min = -1.0, max = 1.0)), "BRIGHTNESS", "brightness/contrast/saturation/warmth"),
        ToolDef("filter", ToolTarget.IMAGE, mapOf(FILE, "name" to ArgSpec(ArgType.STR, required = true, choices = setOf("grayscale", "sepia", "vivid", "vintage", "sharpen"))), "GRAYSCALE", "filter"),
        ToolDef("crop", ToolTarget.IMAGE, mapOf(FILE, "ratio" to ArgSpec(ArgType.STR, required = true, choices = RATIOS)), "CROP_1_1", "centre crop"),
        ToolDef("rotate", ToolTarget.ANY_FILE, mapOf(FILE), "ROTATE", "rotate 90°"),
        ToolDef("flip", ToolTarget.IMAGE, mapOf(FILE), "FLIP_H", "mirror"),
        ToolDef("trim", ToolTarget.VIDEO, mapOf(FILE, "start" to ArgSpec(ArgType.NUM, min = 0.0), "end" to ArgSpec(ArgType.NUM, min = 0.0)), "TRIM", "trim video (seconds)"),
        ToolDef("merge", ToolTarget.VIDEOS, emptyMap(), "MERGE", "join 2+ videos"),
        ToolDef("describe", ToolTarget.ANY_FILE, mapOf(FILE), help = "what is in the photo/video"),
        // v2.9.22: drive changes only as a PLAN the user confirms with one tap (AiPlan); never runs on its own
        ToolDef("plan", ToolTarget.NONE, mapOf(
            "action" to ArgSpec(ArgType.STR, required = true, choices = PLAN_ACTIONS),
            "files" to S, "folder" to S, "name" to S), help = "propose a drive change; runs only after the user taps Confirm"),
    )
    private val byId = ALL.associateBy { it.id }
    fun def(id: String): ToolDef? = byId[id]

    /** v2.9.22: what the "plan" tool may propose (each one waits for the user's Confirm). */
    val PLAN_ACTIONS: Set<String> get() = setOf("move", "rename", "star", "unstar", "folder", "share_link", "restore", "trash")

    /** v2.9.17: tool ids that would change the drive DIRECTLY. None of them may ever be in [ALL]; since v2.9.22 the
     *  only way to change the drive from the chat is the "plan" tool, which waits for Confirm. */
    val WRITE_IDS = setOf("rename", "move", "delete", "trash", "star", "unstar", "folder", "create_folder", "upload", "edit_file", "overwrite")

    /** Compact list for the prompt. */
    val PROMPT: String = ALL.joinToString("; ") { d ->
        val a = d.args.entries.joinToString(",") { (k, s) -> k + (if (s.required) "" else "?") }
        "${d.id}(${a})"
    }

    private val json = Json { isLenient = true; ignoreUnknownKeys = true }

    /** The first balanced {...} that mentions "tool", with its start/end, or null. */
    internal fun findJson(text: String): IntRange? {
        var i = text.indexOf('{')
        while (i >= 0) {
            var depth = 0; var inStr = false; var esc = false
            for (j in i until text.length) {
                val c = text[j]
                if (inStr) { if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false; continue }
                when (c) {
                    '"' -> inStr = true
                    '{' -> depth++
                    '}' -> { depth--; if (depth == 0) { val r = i..j; if (text.substring(r).contains("\"tool\"") || text.substring(r).contains("'tool'")) return r; break } }
                }
            }
            i = text.indexOf('{', i + 1)
        }
        return null
    }

    private fun visible(text: String, r: IntRange): String =
        (text.substring(0, r.first) + text.substring(r.last + 1))
            .replace(Regex("```(json)?", RegexOption.IGNORE_CASE), "").trim()

    fun parse(reply: String): ToolParse {
        val r = findJson(reply) ?: return ToolParse.Text(reply.trim())
        val rest = visible(reply, r)
        val obj: JsonObject = runCatching { json.parseToJsonElement(reply.substring(r).replace('\'', '"')).jsonObject }.getOrNull()
            ?: return ToolParse.Invalid("bad json", rest)
        val name = (obj["tool"] as? JsonPrimitive)?.content?.lowercase(Locale.ROOT)?.trim() ?: return ToolParse.Invalid("no tool", rest)
        val d = def(name) ?: return ToolParse.Invalid("unknown tool $name", rest)
        val argsObj = (obj["args"] as? JsonObject) ?: JsonObject(obj.filterKeys { it != "tool" })
        val out = LinkedHashMap<String, Any>()
        for ((k, spec) in d.args) {
            val v: JsonElement? = argsObj[k]
            val prim = v as? JsonPrimitive
            if (prim == null || prim.content.isBlank() || prim.content == "null") {
                if (spec.required) return ToolParse.Invalid("missing $k", rest) else continue
            }
            when (spec.type) {
                ArgType.STR -> {
                    val s = prim.content.trim()
                    if (spec.choices != null && s.lowercase(Locale.ROOT) !in spec.choices) {
                        if (spec.required) return ToolParse.Invalid("bad $k", rest) else continue
                    }
                    out[k] = if (spec.choices != null) s.lowercase(Locale.ROOT) else s.take(200)
                }
                ArgType.NUM -> {
                    val n = prim.doubleOrNull ?: prim.content.trim().removeSuffix("%").toDoubleOrNull()
                        ?: prim.booleanOrNull?.let { if (it) 1.0 else 0.0 }
                    if (n == null || n.isNaN()) { if (spec.required) return ToolParse.Invalid("bad $k", rest) else continue }
                    out[k] = n.coerceIn(spec.min ?: Double.NEGATIVE_INFINITY, spec.max ?: Double.POSITIVE_INFINITY)
                }
            }
        }
        return ToolParse.Call(ToolCall(d, out), rest)
    }

    /** The concrete EditWorker op string + numeric argument for an edit tool call. */
    fun opOf(c: ToolCall): Pair<String, Double?>? {
        val d = c.tool
        return when (d.id) {
            "blur" -> "BLUR" to c.num("strength")
            "pixelate" -> "PIXELATE" to c.num("size")
            "upscale" -> (if ((c.num("scale") ?: 2.0) >= 3.0) "UPSCALE_4X" else "UPSCALE_2X") to null
            "expand" -> "EXPAND_" + (c.str("ratio") ?: "9:16").replace(':', '_') to null
            "crop" -> "CROP_" + (c.str("ratio") ?: "1:1").replace(':', '_') to null
            "filter" -> (c.str("name") ?: "grayscale").uppercase(Locale.ROOT) to null
            "adjust" -> listOf("brightness", "contrast", "saturation", "warmth").firstOrNull { (c.num(it) ?: 0.0) != 0.0 }
                ?.let { it.uppercase(Locale.ROOT) to c.num(it) } ?: ("BRIGHTNESS" to 0.25)
            "replace_bg" -> {
                val col = c.str("color")?.let { colorOf(it) }
                if (col == null && c.str("color")?.contains("blur", true) == true) "BG_BLUR" to null else "BG_COLOR" to (col ?: 0xFFFFFFFF.toInt()).toDouble()
            }
            "bokeh" -> "BOKEH" to c.num("strength")
            "sky" -> "SKY" to c.num("preset")
            else -> d.op?.let { it to null }
        }
    }

    private val COLORS = mapOf(
        "white" to 0xFFFFFFFF, "safed" to 0xFFFFFFFF, "black" to 0xFF000000, "kala" to 0xFF000000, "red" to 0xFFE53935, "laal" to 0xFFE53935, "lal" to 0xFFE53935,
        "blue" to 0xFF1E88E5, "neela" to 0xFF1E88E5, "nila" to 0xFF1E88E5, "green" to 0xFF43A047, "hara" to 0xFF43A047, "yellow" to 0xFFFDD835, "peela" to 0xFFFDD835,
        "pink" to 0xFFEC407A, "gulabi" to 0xFFEC407A, "purple" to 0xFF8E24AA, "orange" to 0xFFFB8C00, "grey" to 0xFF9E9E9E, "gray" to 0xFF9E9E9E,
    )

    fun colorOf(s: String): Int? {
        val t = s.trim().lowercase(Locale.ROOT)
        COLORS.entries.firstOrNull { t.contains(it.key) }?.let { return it.value.toInt() }
        val hex = Regex("#?([0-9a-f]{6})").find(t)?.groupValues?.get(1) ?: return null
        return (0xFF000000 or hex.toLong(16)).toInt()
    }
}
