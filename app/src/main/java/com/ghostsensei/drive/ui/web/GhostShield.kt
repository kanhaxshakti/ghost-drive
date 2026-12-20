package com.ghostsensei.drive.ui.web

import android.content.Context
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.File
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

/**
 * Ghost Shield: own ad / tracker filter engine (written from scratch for Ghost Web).
 * Reads public Adblock-syntax filter lists (EasyList, EasyPrivacy, uBlock filters) bundled in assets and refreshed
 * from the internet. Supports network rules (||host^, substrings, wildcards, $third-party, $domain, resource types,
 * @@ exceptions) and cosmetic element hiding (##selector, domain##selector). Plus a small built-in host list.
 */
object GhostShield {
    const val T_SCRIPT = 1; const val T_IMAGE = 2; const val T_CSS = 4; const val T_XHR = 8; const val T_SUBDOC = 16
    const val T_MEDIA = 32; const val T_FONT = 64; const val T_OTHER = 128; const val T_WS = 256; const val T_PING = 512; const val T_OBJECT = 1024
    private const val T_ALL = 2047

    private class Rule(
        val pattern: String, val hostAnchor: Boolean, val startAnchor: Boolean, val endAnchor: Boolean,
        val third: Int, val types: Int, val inc: List<String>?, val exc: List<String>?,
    ) {
        var re: Regex? = null
        var important = false
        fun optionsOk(thirdParty: Boolean, type: Int, pageHost: String?): Boolean {
            if (third == 1 && !thirdParty) return false
            if (third == -1 && thirdParty) return false
            if (types != 0 && (types and type) == 0) return false
            if (types == 0 && (type and T_SUBDOC) != 0 && type == T_SUBDOC) { /* no type option: subdocuments allowed */ }
            if (pageHost != null) {
                if (inc != null && inc.none { domMatch(pageHost, it) }) return false
                if (exc != null && exc.any { domMatch(pageHost, it) }) return false
            } else if (inc != null) return false
            return true
        }
        fun urlMatches(url: String): Boolean {
            var r = re
            if (r == null) {
                val sb = StringBuilder()
                if (hostAnchor) sb.append("^[a-z][a-z0-9+.-]*://([^/?#]*\\.)?") else if (startAnchor) sb.append('^')
                for (c in pattern) when (c) {
                    '*' -> sb.append(".*")
                    '^' -> sb.append("(?:[^a-z0-9_.%-]|$)")
                    else -> sb.append(Regex.escape(c.toString()))
                }
                if (endAnchor) sb.append('$')
                r = Regex(sb.toString()); re = r
            }
            return r.containsMatchIn(url)
        }
    }

    private class Index {
        val hostRules = HashMap<String, MutableList<Rule>>()
        val tokenRules = HashMap<String, MutableList<Rule>>()
        val loose = ArrayList<Rule>()
    }

    private val builtin = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com",
        "googletagmanager.com", "googletagservices.com", "adservice.google.com", "adnxs.com",
        "adsrvr.org", "taboola.com", "outbrain.com", "criteo.com", "criteo.net", "pubmatic.com",
        "rubiconproject.com", "openx.net", "casalemedia.com", "moatads.com", "scorecardresearch.com",
        "quantserve.com", "amazon-adsystem.com", "hotjar.com", "mixpanel.com", "appsflyer.com",
        "popads.net", "propellerads.com", "adcolony.com", "applovin.com", "inmobi.com", "mopub.com",
        "smaato.net", "revcontent.com", "mgid.com", "exoclick.com", "juicyads.com", "trafficjunky.net",
    )

    @Volatile private var block = Index()
    @Volatile private var allow = Index()
    @Volatile private var generic: List<String> = emptyList()
    @Volatile private var perDomain: Map<String, List<String>> = emptyMap()
    @Volatile private var genericScript: String = ""
    @Volatile private var blockedHosts: Set<String> = builtin
    @Volatile private var procMap: Map<String, List<Pair<String, String>>> = emptyMap()
    @Volatile private var scriptlets: Map<String, List<String>> = emptyMap()
    @Volatile var ruleCount = 0
    @Volatile var disabledLists: Set<String> = emptySet()
    val listCounts = java.util.concurrent.ConcurrentHashMap<String, Int>()
    @Volatile var ready = false
    @Volatile var blockedSession = 0

    val LISTS = listOf(
        "easylist.txt" to "https://easylist.to/easylist/easylist.txt",
        "easyprivacy.txt" to "https://easylist.to/easylist/easyprivacy.txt",
        "ubo-filters.txt" to "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/filters.txt",
        "ubo-privacy.txt" to "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/privacy.txt",
        "brave-unbreak.txt" to "https://raw.githubusercontent.com/brave/adblock-lists/master/brave-unbreak.txt",
        "brave-specific.txt" to "https://raw.githubusercontent.com/brave/adblock-lists/master/brave-lists/brave-specific.txt",
        "ubo-badware.txt" to "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/badware.txt",
        "ubo-resource-abuse.txt" to "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/resource-abuse.txt",
        "ubo-unbreak.txt" to "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/unbreak.txt",
        "indianlist.txt" to "https://easylist-downloads.adblockplus.org/indianlist.txt",
        "easylist-annoyances.txt" to "https://easylist-downloads.adblockplus.org/easylist-annoyances.txt",
        "ubo-annoyances.txt" to "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/annoyances.txt",
        "ubo-cookies.txt" to "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/annoyances-cookies.txt",
        "ubo-quick-fixes.txt" to "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/quick-fixes.txt",
        "ubo-lan.txt" to "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/lan-block.txt",
        "adguard-base.txt" to "https://filters.adtidy.org/extension/ublock/filters/2_without_easylist.txt",
        "easylist-cookie.txt" to "https://easylist-downloads.adblockplus.org/easylist-cookie.txt",
        "peter-lowe.txt" to "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext",
    )

    private val UNSUPPORTED = setOf(
        "csp", "redirect", "redirect-rule", "removeparam", "rewrite", "replace", "badfilter", "header", "denyallow", "to", "from",
        "method", "permissions", "uritransform", "urlskip", "popup", "document", "doc", "elemhide", "generichide", "specifichide",
        "ghide", "shide", "inline-script", "inline-font", "empty", "mp4", "cname", "ehide", "popunder", "all-popup",
    )

    /** Does page host match list domain d? Supports entity domains like google.* (any TLD). */
    fun domMatch(host: String, d: String): Boolean {
        if (!d.endsWith(".*")) return host == d || host.endsWith(".$d")
        val base = d.dropLast(2)
        val parts = host.split('.')
        for (k in 1..2) {
            if (parts.size <= k) continue
            val b = parts.subList(0, parts.size - k).joinToString(".")
            if (b == base || b.endsWith(".$base")) return true
        }
        return false
    }
    private fun <T> lookupDomain(map: Map<String, List<T>>, host: String): List<T> {
        val out = ArrayList<T>()
        val parts = host.lowercase().split('.')
        for (i in parts.indices) { if (parts.size - i < 2) break; map[parts.subList(i, parts.size).joinToString(".")]?.let { out.addAll(it) } }
        for (k in 1..2) {
            if (parts.size <= k) continue
            val bp = parts.subList(0, parts.size - k)
            for (i in bp.indices) map[bp.subList(i, bp.size).joinToString(".") + ".*"]?.let { out.addAll(it) }
        }
        return out
    }

    fun psl(host: String): String {
        val p = host.split('.')
        if (p.size <= 2) return host
        val last2 = p[p.size - 2] + "." + p.last()
        val sld = setOf("co.uk", "com.au", "co.in", "com.br", "co.jp", "co.nz", "co.za", "com.cn", "com.mx", "org.uk", "gov.uk", "ac.uk", "com.tr", "com.sg", "co.kr")
        return if (last2 in sld && p.size >= 3) p[p.size - 3] + "." + last2 else last2
    }
    fun isThirdParty(host: String, pageHost: String?): Boolean = pageHost != null && psl(host) != psl(pageHost)

    // ---------------------------------------------------------------- loading
    fun load(ctx: Context) {
        val nb = Index(); val na = Index()
        val gen = LinkedHashSet<String>(); val dom = HashMap<String, MutableList<String>>()
        val hosts = HashSet<String>(builtin)
        val jsMap = HashMap<String, MutableList<String>>()
        val procs = HashMap<String, MutableList<Pair<String, String>>>()
        var count = 0
        val upd = File(ctx.filesDir, "gw2-filters")
        val combined = File(ctx.filesDir, "gw2-combined.txt")
        runCatching { combined.delete() }
        listCounts.clear()
        // Pass 1: write the combined list and start the native engine first, so it is ready while the fallback index is still being built.
        val texts = LinkedHashMap<String, String>()
        for ((name, _) in LISTS) {
            if (name in disabledLists) continue
            val text: String? = runCatching {
                val f = File(upd, name)
                if (f.exists() && f.length() > 1000) f.readText() else ctx.assets.open("gw2/$name").bufferedReader().readText()
            }.getOrNull()
            if (text == null) continue
            texts[name] = text
            runCatching {
                if (name == "peter-lowe.txt") text.lineSequence().map { it.trim() }.filter { it.startsWith("127.0.0.1 ") }.forEach { combined.appendText("||" + it.substring(10).trim() + "^\$third-party\n") }
                else { combined.appendText(text); combined.appendText("\n") }
            }
        }
        runCatching { for (h in builtin) combined.appendText("||$h^\$third-party\n") }
        runCatching { RustBlock.init(combined.absolutePath) }
        for ((name, text) in texts) {
            val countBefore = count
            for (raw in text.lineSequence()) {
                val line = raw.trim()
                if (line.isEmpty() || line[0] == '!' || line[0] == '[' || line[0] == '#' && !line.contains("##")) continue
                if (name == "peter-lowe.txt") {
                    if (line.startsWith("127.0.0.1 ")) { hosts.add(line.substring(10).trim().lowercase()); count++ }
                    continue
                }
                val ci = line.indexOf("##")
                if (ci >= 0) {
                    val sel = line.substring(ci + 2)
                    if (sel.startsWith("+js(") && sel.endsWith(")")) {
                        val parts = sel.substring(4, sel.length - 1).split(',').map { it.trim() }
                        val nm = parts.firstOrNull() ?: ""
                        if (nm in SCRIPTLETS) {
                            val dd = line.substring(0, ci)
                            if (dd.isNotEmpty()) for (d in dd.split(',')) if (!d.startsWith("~") && d.isNotEmpty()) jsMap.getOrPut(d.lowercase()) { ArrayList() }.add(JSONArray(parts).toString())
                            count++
                        }
                        continue
                    }
                    if (sel.contains(":has-text(") && sel.endsWith(")") && line.substring(0, ci).isNotEmpty()) {
                        val ti = sel.indexOf(":has-text(")
                        val base = sel.substring(0, ti); val txt = sel.substring(ti + 10, sel.length - 1)
                        if (base.isNotEmpty() && !base.contains(":") && txt.isNotEmpty()) {
                            for (d in line.substring(0, ci).split(',')) if (!d.startsWith("~") && d.isNotEmpty()) procs.getOrPut(d.lowercase()) { ArrayList() }.add(Pair(base, txt))
                            count++
                        }
                        continue
                    }
                    if (sel.isEmpty() || sel.startsWith("+js") || sel.contains(":has-text") || sel.contains(":-abp-") || sel.contains(":xpath") ||
                        sel.contains(":matches-") || sel.contains(":upward") || sel.contains(":remove") || sel.contains(":style") ||
                        sel.contains(":contains(") || sel.contains(":min-text") || sel.contains(":watch")) continue
                    val domains = line.substring(0, ci)
                    if (domains.isEmpty()) { if (gen.size < 25000) gen.add(sel) }
                    else for (d in domains.split(',')) if (!d.startsWith("~") && d.isNotEmpty()) dom.getOrPut(d.lowercase()) { ArrayList() }.add(sel)
                    count++
                    continue
                }
                if (line.contains("#@#") || line.contains("#?#") || line.contains("#$#") || line.contains("#%#")) continue
                if (parseNetwork(line, nb, na)) count++
            }
            listCounts[name] = count - countBefore
        }
        scriptlets = jsMap; procMap = procs; block = nb; allow = na; generic = gen.toList(); perDomain = dom; blockedHosts = hosts; ruleCount = count
        genericScript = buildString {
            append("(function(){try{var s=document.createElement('style');s.id='gw-shield';document.documentElement.appendChild(s);var sh=s.sheet;var a=")
            append(JSONArray(generic.take(25000)).toString())
            append(";for(var i=0;i<a.length;i++){try{sh.insertRule(a[i]+'{display:none!important}',sh.cssRules.length)}catch(e){}}}catch(e){}})();")
        }
        ready = true
    }

    private fun parseNetwork(lineIn: String, nb: Index, na: Index): Boolean {
        var l = lineIn
        var exception = false
        if (l.startsWith("@@")) { exception = true; l = l.substring(2) }
        var opts = ""
        val di = l.lastIndexOf('$')
        if (di >= 0 && !l.substring(di).contains('/') ) { opts = l.substring(di + 1); l = l.substring(0, di) }
        if (l.isEmpty() || l == "*" || (l.startsWith("/") && l.endsWith("/") && l.length > 1)) return false
        var third = 0; var types = 0; var neg = 0; var imp = false
        var inc: MutableList<String>? = null; var exc: MutableList<String>? = null
        if (opts.isNotEmpty()) for (o in opts.split(',')) {
            val name = o.trim().lowercase()
            val n2 = name.substringBefore('=')
            when {
                n2 == "third-party" || n2 == "3p" -> third = 1
                n2 == "~third-party" || n2 == "~3p" || n2 == "first-party" || n2 == "1p" -> third = -1
                n2 == "domain" || n2 == "from" -> {
                    for (d in name.substringAfter('=').split('|')) if (d.startsWith("~")) { if (exc == null) exc = ArrayList(); exc.add(d.substring(1)) } else if (d.isNotEmpty()) { if (inc == null) inc = ArrayList(); inc.add(d) }
                }
                n2 == "script" -> types = types or T_SCRIPT
                n2 == "image" -> types = types or T_IMAGE
                n2 == "stylesheet" || n2 == "css" -> types = types or T_CSS
                n2 == "xmlhttprequest" || n2 == "xhr" -> types = types or T_XHR
                n2 == "subdocument" || n2 == "frame" -> types = types or T_SUBDOC
                n2 == "media" -> types = types or T_MEDIA
                n2 == "font" -> types = types or T_FONT
                n2 == "object" || n2 == "object-subrequest" -> types = types or T_OBJECT
                n2 == "ping" -> types = types or T_PING
                n2 == "websocket" -> types = types or T_WS
                n2 == "other" -> types = types or T_OTHER
                n2 == "important" -> imp = true
                n2 == "redirect" -> {}
                n2 == "all" || n2 == "match-case" || n2 == "first-party" -> {}
                n2.startsWith("~") -> {
                    when (n2.substring(1)) { "script" -> neg = neg or T_SCRIPT; "image" -> neg = neg or T_IMAGE; "stylesheet" -> neg = neg or T_CSS
                        "xmlhttprequest" -> neg = neg or T_XHR; "subdocument" -> neg = neg or T_SUBDOC; "media" -> neg = neg or T_MEDIA; "font" -> neg = neg or T_FONT
                        "other" -> neg = neg or T_OTHER; "ping" -> neg = neg or T_PING; "object" -> neg = neg or T_OBJECT; "websocket" -> neg = neg or T_WS }
                }
                n2 in UNSUPPORTED -> return false
                else -> return false
            }
        }
        if (types == 0 && neg != 0) types = T_ALL and neg.inv()
        var p = l.lowercase()
        var host = false; var start = false; var end = false
        if (p.startsWith("||")) { host = true; p = p.substring(2) } else if (p.startsWith("|")) { start = true; p = p.substring(1) }
        if (p.endsWith("|")) { end = true; p = p.substring(0, p.length - 1) }
        if (p.isEmpty()) return false
        val rule = Rule(p, host, start, end, third, types, inc, exc); rule.important = imp
        val idx = if (exception) na else nb
        if (host && !end) {
            val core = if (p.endsWith("^")) p.substring(0, p.length - 1) else p
            if (core.isNotEmpty() && core.all { it.isLetterOrDigit() || it == '.' || it == '-' } && core.contains('.') && (p.endsWith("^") || p == core)) {
                idx.hostRules.getOrPut(core) { ArrayList() }.add(rule); return true
            }
        }
        // choose best token
        var best: String? = null
        var i = 0
        while (i < p.length) {
            if (p[i].isLetterOrDigit() || p[i] == '%') {
                var j = i
                while (j < p.length && (p[j].isLetterOrDigit() || p[j] == '%')) j++
                val okStart = (i > 0 && p[i - 1] != '*') || (i == 0 && (host || start))
                val okEnd = (j < p.length && p[j] != '*') || (j == p.length && end)
                if (okStart && okEnd && j - i >= 3 && (best == null || j - i > best.length)) best = p.substring(i, j)
                i = j
            } else i++
        }
        if (best != null) idx.tokenRules.getOrPut(best) { ArrayList() }.add(rule) else idx.loose.add(rule)
        return true
    }

    // ---------------------------------------------------------------- matching
    private fun matchIn(idx: Index, url: String, host: String, third: Boolean, type: Int, pageHost: String?, tokens: List<String>): Rule? {
        var h = host
        while (true) {
            idx.hostRules[h]?.let { for (r in it) if (r.optionsOk(third, type, pageHost)) return r }
            val dot = h.indexOf('.')
            if (dot < 0 || h.indexOf('.', dot + 1) < 0 && false) break
            h = h.substring(dot + 1)
            if (!h.contains('.')) break
        }
        for (t in tokens) idx.tokenRules[t]?.let { for (r in it) if (r.optionsOk(third, type, pageHost) && r.urlMatches(url)) return r }
        for (r in idx.loose) if (r.optionsOk(third, type, pageHost) && r.urlMatches(url)) return r
        return null
    }

    fun shouldBlock(url: String, host: String, pageHost: String?, type: Int): Boolean {
        val h = host.lowercase()
        val third = isThirdParty(h, pageHost)
        var s = h
        while (true) { if (s in blockedHosts && (third || pageHost == null)) { return true }; val d = s.indexOf('.'); if (d < 0) break; s = s.substring(d + 1); if (!s.contains('.')) break }
        if (!ready) return false
        val lu = url.lowercase()
        val tokens = ArrayList<String>()
        val m = TOKEN.findAll(lu); val seen = HashSet<String>()
        for (x in m) { val v = x.value; if (v.length >= 3 && seen.add(v)) tokens.add(v) }
        val hit = matchIn(block, lu, h, third, type, pageHost, tokens) ?: return false
        if (hit.important) return true
        return matchIn(allow, lu, h, third, type, pageHost, tokens) == null
    }
    private val TOKEN = Regex("[a-z0-9%]+")

    private val SCRIPTLETS = setOf("abort-on-property-read", "aopr", "abort-on-property-write", "aopw", "set-constant", "set", "nowoif", "no-window-open-if", "window.open-defuser",
        "no-setTimeout-if", "nostif", "no-setInterval-if", "nosiif", "json-prune", "addEventListener-defuser", "aeld", "prevent-addEventListener", "abort-current-script", "acs", "no-fetch-if", "no-xhr-if")

    private const val RUNTIME = """(function(h,L){try{
function G(o,c){var p=c.split('.'),r=o;for(var i=0;i<p.length-1;i++){r=r[p[i]];if(r==null)return null}return[r,p[p.length-1]]}
function R(x){if(!x)return null;if(x[0]=='/'&&x.lastIndexOf('/')>0){try{return new RegExp(x.slice(1,x.lastIndexOf('/')),x.slice(x.lastIndexOf('/')+1))}catch(e){return null}}return{test:function(s){return String(s).indexOf(x)>=0}}}
function trap(ch,w){var p=ch.split('.'),o=window;for(var i=0;i<p.length-1;i++){if(o[p[i]]==null)return;o=o[p[i]]}var k=p[p.length-1],v=o[k];
 try{Object.defineProperty(o,k,{configurable:true,get:function(){if(!w)throw new ReferenceError(k);return v},set:function(n){if(w)throw new ReferenceError(k);v=n}})}catch(e){}}
for(var i=0;i<L.length;i++){var a=L[i],n=a[0];try{
 if(n=='abort-on-property-read'||n=='aopr')trap(a[1],false);
 else if(n=='abort-on-property-write'||n=='aopw')trap(a[1],true);
 else if(n=='set-constant'||n=='set'){var t=G(window,a[1]);var val=a[2];var m={'true':true,'false':false,'null':null,'undefined':undefined,'noopFunc':function(){},'trueFunc':function(){return true},'falseFunc':function(){return false},'':undefined,'emptyStr':'','emptyArr':[],'emptyObj':{}};
  val=(val in m)?m[val]:(isNaN(+val)?val:+val);var p=a[1].split('.'),o=window;for(var j=0;j<p.length-1;j++){if(o[p[j]]==null)o[p[j]]={};o=o[p[j]]}
  try{Object.defineProperty(o,p[p.length-1],{configurable:true,get:function(){return val},set:function(){}})}catch(e){}}
 else if(n=='nowoif'||n=='no-window-open-if'||n=='window.open-defuser'){window.open=function(){return null}}
 else if(n=='no-setTimeout-if'||n=='nostif'||n=='no-setInterval-if'||n=='nosiif'){(function(nm,re){var f=window[nm];window[nm]=function(fn,d){if(re&&re.test(String(fn)))return 0;return f.apply(this,arguments)}})((n=='nostif'||n=='no-setTimeout-if')?'setTimeout':'setInterval',R(a[1]))}
 else if(n=='addEventListener-defuser'||n=='aeld'||n=='prevent-addEventListener'){(function(rt,rf){var f=EventTarget.prototype.addEventListener;EventTarget.prototype.addEventListener=function(t,fn){if((!rt||rt.test(t))&&(!rf||rf.test(String(fn))))return;return f.apply(this,arguments)}})(R(a[1]),R(a[2]))}
 else if(n=='json-prune'){(function(rm){var f=JSON.parse;JSON.parse=function(){var r=f.apply(this,arguments);try{for(var k=0;k<rm.length;k++){var q=rm[k].split('.'),o=r;for(var z=0;z<q.length-1&&o;z++)o=o[q[z]];if(o)delete o[q[q.length-1]]}}catch(e){}return r}})((a[1]||'').split(/ +/).filter(Boolean))}
 else if(n=='no-fetch-if'){(function(re){var f=window.fetch;window.fetch=function(u){if(re&&re.test(String(u&&u.url||u)))return Promise.resolve(new Response('',{status:200}));return f.apply(this,arguments)}})(R(a[1]))}
 else if(n=='no-xhr-if'){(function(re){var o=XMLHttpRequest.prototype.open;XMLHttpRequest.prototype.open=function(m,u){if(re&&re.test(String(u))){this.send=function(){};}return o.apply(this,arguments)}})(R(a[1]))}
 else if(n=='abort-current-script'||n=='acs'){trap(a[1],false)}
}catch(e){}}}catch(e){}})(location.hostname,""" 

    private const val PROC_JS = """(function(L){try{function T(x){if(x[0]=='/'&&x.lastIndexOf('/')>0){try{var r=new RegExp(x.slice(1,x.lastIndexOf('/')),x.slice(x.lastIndexOf('/')+1));return function(s){return r.test(s)}}catch(e){}}return function(s){return s.indexOf(x)>=0}}
var P=L.map(function(a){return[a[0],T(a[1])]});var q=0;function run(){q=0;for(var i=0;i<P.length;i++){try{document.querySelectorAll(P[i][0]).forEach(function(e){if(P[i][1](e.textContent||'')&&!e.__gwh){e.__gwh=1;e.style.setProperty('display','none','important')}})}catch(e){}}}
function sch(){if(!q){q=setTimeout(run,400)}}run();new MutationObserver(sch).observe(document.documentElement,{childList:true,subtree:true});}catch(e){}})("""

    fun scriptletScript(host: String?): String? {
        if (!ready || host == null) return null
        val l = ArrayList<String>(lookupDomain(scriptlets, host))
        if (l.isEmpty()) return null
        return RUNTIME + l.take(200).joinToString(",", "[", "]") + ");"
    }

    /** True when the host (or a parent domain) is on the ad/tracker host lists. Cheap suffix walk, no path matching. */
    fun hostBlocked(host: String): Boolean {
        var s = host.lowercase()
        while (true) { if (s in blockedHosts) return true; val d = s.indexOf('.'); if (d < 0) return false; s = s.substring(d + 1); if (!s.contains('.')) return s in blockedHosts }
    }

    fun cosmeticScript(host: String?): String? {
        if (!ready) return null
        val sb = StringBuilder()
        val rust = RustBlock.ready
        if (generic.isNotEmpty() && !rust) sb.append(genericScript)
        if (host != null) {
            val sels = if (rust) ArrayList<String>() else ArrayList<String>(lookupDomain(perDomain, host))
            val procs = lookupDomain(procMap, host)
            if (procs.isNotEmpty()) sb.append(PROC_JS).append(JSONArray(procs.take(300).map { JSONArray(listOf(it.first, it.second)) }).toString()).append(");")
            if (sels.isNotEmpty()) sb.append("(function(){try{var s=document.createElement('style');document.documentElement.appendChild(s);var sh=s.sheet;var a=")
                .append(JSONArray(sels.take(2000)).toString())
                .append(";for(var i=0;i<a.length;i++){try{sh.insertRule(a[i]+'{display:none!important}',sh.cssRules.length)}catch(e){}}}catch(e){}})();")
        }
        return if (sb.isEmpty()) null else sb.toString()
    }

    fun inferType(path: String, accept: String?, xhr: Boolean): Int {
        val p = path.substringBefore('?').lowercase()
        val ext = p.substringAfterLast('.', "")
        val a = accept?.lowercase() ?: ""
        return when {
            ext == "js" || ext == "mjs" -> T_SCRIPT
            ext == "css" || a.startsWith("text/css") -> T_CSS
            ext in setOf("png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "bmp", "avif") || a.startsWith("image/") -> T_IMAGE
            ext in setOf("woff", "woff2", "ttf", "otf", "eot") -> T_FONT
            ext in setOf("mp4", "webm", "m3u8", "mp3", "ogg", "mpd", "m4s", "ts") -> T_MEDIA
            a.startsWith("text/html") -> T_SUBDOC
            xhr -> T_XHR or T_PING or T_OTHER
            else -> T_SCRIPT or T_XHR or T_OTHER or T_PING
        }
    }

    fun emptyResponse() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    private val GIF1 = byteArrayOf(0x47,0x49,0x46,0x38,0x39,0x61,0x01,0x00,0x01,0x00,0x80.toByte(),0x00,0x00,0xFF.toByte(),0xFF.toByte(),0xFF.toByte(),0x00,0x00,0x00,0x21,0xF9.toByte(),0x04,0x01,0x00,0x00,0x00,0x00,0x2C,0x00,0x00,0x00,0x00,0x01,0x00,0x01,0x00,0x00,0x02,0x02,0x44,0x01,0x00,0x3B)

    /** Neutral stand-in for a blocked request: empty script / 1x1 gif / empty css, so pages do not break on a null body. */
    fun surrogate(path: String, accept: String?, dest: String?, query: String = ""): WebResourceResponse {
        val p = path.substringBefore('?').lowercase()
        val pq = p + "?" + query.lowercase()
        val a = accept?.lowercase() ?: ""
        val d = dest?.lowercase() ?: ""
        val vast = d != "script" && d != "image" && (pq.contains("vast") || pq.contains("vmap") || pq.contains("adtag") || (a.contains("xml") && !a.contains("html")))
        val r = when {
            vast -> WebResourceResponse("application/xml", "utf-8", ByteArrayInputStream((if (pq.contains("vmap")) "<?xml version=\"1.0\" encoding=\"UTF-8\"?><vmap:VMAP xmlns:vmap=\"http://www.iab.net/videosuite/vmap\" version=\"1.0\"></vmap:VMAP>" else "<?xml version=\"1.0\" encoding=\"UTF-8\"?><VAST version=\"3.0\"></VAST>").toByteArray()))
            p.contains("/sdkloader/ima3") -> WebResourceResponse("application/javascript", "utf-8", ByteArrayInputStream(IMA_STUB.toByteArray()))
            d == "script" || p.endsWith(".js") || p.endsWith(".mjs") -> WebResourceResponse("application/javascript", "utf-8", ByteArrayInputStream("/*blocked*/".toByteArray()))
            d == "image" || a.startsWith("image/") || p.endsWith(".gif") || p.endsWith(".png") || p.endsWith(".jpg") || p.endsWith(".jpeg") || p.endsWith(".webp") -> WebResourceResponse("image/gif", null, ByteArrayInputStream(GIF1))
            d == "style" || p.endsWith(".css") -> WebResourceResponse("text/css", "utf-8", ByteArrayInputStream(ByteArray(0)))
            else -> emptyResponse()
        }
        val plain = !(vast || p.contains("/sdkloader/ima3") || d == "script" || p.endsWith(".js") || p.endsWith(".mjs") || d == "image" || a.startsWith("image/") || p.endsWith(".gif") || p.endsWith(".png") || p.endsWith(".jpg") || p.endsWith(".jpeg") || p.endsWith(".webp") || d == "style" || p.endsWith(".css"))
        runCatching { r.setStatusCodeAndReasonPhrase(200, "OK"); r.responseHeaders = if (plain) mapOf("Cache-Control" to "no-store") else mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-store") }
        return r
    }

    private val AD_HOST_HINT = Regex("(^|\\.)(doubleclick|googlesyndication|googleadservices|adservice\\.google|moatads|imasdk\\.googleapis)\\.")
    fun isAdHost(h: String) = AD_HOST_HINT.containsMatchIn(h.lowercase())
    private val MEDIA_EXT = Regex("\\.(m3u8|mpd|ts|m4s|m4v|fmp4|cmfv|cmfa|aac|mp4|webm|m4a|mp3|key|vtt)(\\?|/|$)")

    private val SAFE_HOSTS = listOf("challenges.cloudflare.com", "hcaptcha.com", "recaptcha.net", "fonts.googleapis.com", "fonts.gstatic.com", "cdnjs.cloudflare.com", "cdn.jsdelivr.net", "unpkg.com", "ajax.googleapis.com")
    private val PLAYER_LIB = Regex("/(hls(\\.min)?|video(\\.min)?|videojs[\\w.-]*|jwplayer[\\w.-]*|dash\\.all(\\.min)?|shaka-player[\\w.-]*|plyr(\\.min)?|clappr[\\w.-]*|xplayer[\\w.-]*|fluidplayer[\\w.-]*|flowplayer[\\w.-]*|mediaelement[\\w.-]*|artplayer[\\w.-]*|dplayer[\\w.-]*|vidstack[\\w.-]*|bitmovin[\\w.-]*|video-js[\\w.-]*)\\.js$")
    /** Challenge, captcha, font/library CDNs and core player libraries are never filtered (unless the host is an explicit ad host). */
    fun neverBlock(host: String, path: String): Boolean {
        val h = host.lowercase()
        if (AD_HOST_HINT.containsMatchIn(h)) return false
        if (SAFE_HOSTS.any { h == it || h.endsWith(".$it") }) return true
        if (path.startsWith("/cdn-cgi/") || path.startsWith("/recaptcha/")) return true
        return PLAYER_LIB.containsMatchIn(path.lowercase())
    }

    /** Minimal local stand-in for the IMA ad SDK: ad requests fail at once, so the player carries on with the video. Our own code. */
    const val IMA_STUB = "(function(){var g=window.google=window.google||{};var T=function(o){return o};g.ima={VERSION:'3.0.0',AdDisplayContainer:function(){this.initialize=function(){};this.destroy=function(){}},AdsLoader:function(){var l={};this.addEventListener=function(t,f){(l[t]=l[t]||[]).push(f)};this.removeEventListener=function(){};this.requestAds=function(){var s=l['adError']||[];setTimeout(function(){for(var i=0;i<s.length;i++){try{s[i]({type:'adError',getError:function(){return{getErrorCode:function(){return 1005},getMessage:function(){return 'blocked'}}},getUserRequestContext:function(){return null}})}catch(e){}}},0)};this.contentComplete=function(){};this.destroy=function(){};this.getSettings=function(){return new g.ima.ImaSdkSettings()}},AdsRequest:function(){},ImaSdkSettings:function(){this.setLocale=function(){};this.setPlayerType=function(){};this.setPlayerVersion=function(){};this.setVpaidMode=function(){};this.setNumRedirects=function(){};this.setAutoPlayAdBreaks=function(){};this.setDisableCustomPlaybackForIOS10Plus=function(){}},AdsManagerLoadedEvent:{Type:{ADS_MANAGER_LOADED:'adsManagerLoaded'}},AdErrorEvent:{Type:{AD_ERROR:'adError'}},AdEvent:{Type:{CONTENT_RESUME_REQUESTED:'contentResumeRequested',ALL_ADS_COMPLETED:'allAdsCompleted',LOADED:'loaded',STARTED:'started',COMPLETE:'complete'}},ViewMode:{NORMAL:'normal',FULLSCREEN:'fullscreen'}};g.ima.ImaSdkSettings.VpaidMode={DISABLED:0,ENABLED:1,INSECURE:2}})();"

    /** Video and audio delivery is never blocked unless the host is an explicit ad host. */
    fun isMediaDelivery(url: String, host: String): Boolean {
        val h = host.lowercase()
        if (AD_HOST_HINT.containsMatchIn(h)) return false
        val l = url.lowercase()
        if (h.endsWith("googlevideo.com") && l.contains("/videoplayback")) return true
        if (h.endsWith("ytimg.com") || h.endsWith("ggpht.com")) return true
        if (h.endsWith("youtube.com") && (l.contains("/youtubei/v1/player") || l.contains("/youtubei/v1/next") || l.contains("/youtubei/v1/browse") || l.contains("/s/player/"))) return true
        return MEDIA_EXT.containsMatchIn(l.substringBefore('#'))
    }

    /** Download fresh lists into filesDir/gw2-filters and reload. Returns number of lists updated. */
    fun update(ctx: Context): Int {
        val dir = File(ctx.filesDir, "gw2-filters"); dir.mkdirs()
        val http = OkHttpClient.Builder().callTimeout(java.time.Duration.ofSeconds(60)).build()
        var n = 0
        for ((name, url) in LISTS) runCatching {
            http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                val b = r.body?.string()
                if (r.isSuccessful && b != null && b.length > 1000) { File(dir, name).writeText(b); n++ }
            }
        }
        if (n > 0) load(ctx)
        return n
    }
}
