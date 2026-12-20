package com.ghostsensei.drive.core

import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.UiLocale
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * v2.9.19: translations of the app's inline English texts (the tr(en, hinglish, hindi) helper) for the 31 languages
 * that have no inline texts of their own (Indian + International). One file per language in assets/i18n/<tag>.json:
 * {"s": {english: translation}, "t": [[template, translation], ...]} where a template marks the changing parts
 * (numbers, names) as {0}, {1}… Hinglish, English and Hindi never come here. Anything not found stays English,
 * exactly as before.
 */
object UiTr {
    private class Table(val tag: String, val exact: Map<String, String>, val templates: List<Tmpl>)
    internal class Tmpl(val anchor: String, val regex: Regex, val order: List<Int>, val target: String)

    @Volatile private var table: Table? = null
    private val cache = ConcurrentHashMap<String, String>()
    private val lock = Any()

    /** [en] in the app's current language when that language has a translation table; otherwise [en] unchanged. */
    fun of(en: String): String = try {
        val u = Graph.prefs.uiLocale.value
        if (u.style != AppLang.ENGLISH || u == UiLocale.ENGLISH || en.isEmpty()) en else lookup(u.tag, en)
    } catch (_: Throwable) {
        en
    }

    private fun lookup(tag: String, en: String): String {
        val t = tableFor(tag) ?: return en
        t.exact[en]?.let { return it }
        cache[en]?.let { return it }
        var out = en
        for (m in t.templates) {
            if (m.anchor.isNotEmpty() && !en.contains(m.anchor)) continue
            val r = m.regex.matchEntire(en) ?: continue
            out = fill(m, r)
            break
        }
        if (cache.size > 3000) cache.clear()
        cache[en] = out
        return out
    }

    private fun fill(m: Tmpl, r: MatchResult): String {
        val values = HashMap<Int, String>()
        m.order.forEachIndexed { g, idx -> values[idx] = r.groupValues[g + 1] }
        return PLACEHOLDER.replace(m.target) { mr -> values[mr.groupValues[1].toInt()] ?: mr.value }
    }

    private fun tableFor(tag: String): Table? {
        table?.let { if (it.tag == tag) return it }
        synchronized(lock) {
            table?.let { if (it.tag == tag) return it }
            val loaded = runCatching { load(tag) }.getOrNull() ?: Table(tag, emptyMap(), emptyList())
            cache.clear()
            table = loaded
            return loaded
        }
    }

    private fun load(tag: String): Table {
        val text = Graph.app.assets.open("i18n/$tag.json").use { it.readBytes().toString(Charsets.UTF_8) }
        val root = JSONObject(text)
        val s = root.getJSONObject("s")
        val exact = HashMap<String, String>(s.length() * 2)
        val keys = s.keys()
        while (keys.hasNext()) { val k = keys.next(); exact[k] = s.getString(k) }
        // Reviewed additions can land per language without replacing existing translation tables.
        val additions = runCatching {
            Graph.app.assets.open("i18n/additions/$tag.json").use { JSONObject(it.readBytes().toString(Charsets.UTF_8)) }
        }.getOrNull()
        additions?.keys()?.forEach { k -> additions.optString(k).takeIf { it.isNotBlank() }?.let { exact[k] = it } }
        val arr = root.getJSONArray("t")
        val templates = ArrayList<Tmpl>(arr.length())
        for (i in 0 until arr.length()) {
            val pair = arr.getJSONArray(i)
            compile(pair.getString(0), pair.getString(1))?.let { templates.add(it) }
        }
        templates.sortByDescending { it.anchor.length }
        return Table(tag, exact, templates)
    }

    /** "Delete {0}?" → ^\QDelete \E(.*?)\Q?\E$ ; the longest fixed piece is checked first (fast skip). */
    internal fun compile(template: String, target: String): Tmpl? {
        val pieces = ArrayList<String>()
        val order = ArrayList<Int>()
        var last = 0
        for (mr in PLACEHOLDER.findAll(template)) {
            pieces.add(template.substring(last, mr.range.first))
            order.add(mr.groupValues[1].toInt())
            last = mr.range.last + 1
        }
        pieces.add(template.substring(last))
        if (order.isEmpty()) return null
        val sb = StringBuilder()
        pieces.forEachIndexed { i, p ->
            if (p.isNotEmpty()) sb.append(Regex.escape(p))
            if (i < order.size) sb.append("(.*?)")
        }
        val regex = Regex(sb.toString(), RegexOption.DOT_MATCHES_ALL)
        return Tmpl(pieces.maxByOrNull { it.length }.orEmpty(), regex, order, target)
    }

    private val PLACEHOLDER = Regex("""\{(\d+)\}""")
}
