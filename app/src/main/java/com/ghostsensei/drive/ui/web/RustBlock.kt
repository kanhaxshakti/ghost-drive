package com.ghostsensei.drive.ui.web

import org.json.JSONObject

/** Native network/cosmetic filter engine: adblock-rust (MPL-2.0) through a small JNI layer. Falls back silently if the library is missing. */
object RustBlock {
    @Volatile var ready = false
    private var loaded = false

    init { loaded = runCatching { System.loadLibrary("ghostblock"); true }.getOrElse { android.util.Log.w("GhostShield", "native engine not loaded: " + it); false } }

    @JvmStatic private external fun nativeInitFile(path: String): Boolean
    @JvmStatic private external fun nativeCheck(url: String, source: String, type: String): Int
    @JvmStatic private external fun nativeCosmetic(url: String): String
    @JvmStatic private external fun nativeGeneric(url: String, classes: String, ids: String): String

    private val PROC = listOf(":has-text", ":-abp-", ":matches-css", ":xpath", ":upward", ":remove", ":contains(", ":not(:has-text", ":watch-attr", ":min-text-length", ":others", ":style(", "##+js", "+js(")

    fun init(path: String) { if (loaded) { ready = runCatching { nativeInitFile(path) }.getOrElse { android.util.Log.w("GhostShield", "native engine init failed: " + it); false }; android.util.Log.d("GhostShield", "native engine ready=" + ready) } else android.util.Log.w("GhostShield", "native engine unavailable, using Kotlin matcher only") }

    fun typeOf(path: String, accept: String?, xhr: Boolean): String {
        val p = path.lowercase()
        return when {
            p.endsWith(".js") || p.endsWith(".mjs") -> "script"
            p.endsWith(".css") -> "stylesheet"
            p.endsWith(".png") || p.endsWith(".jpg") || p.endsWith(".jpeg") || p.endsWith(".gif") || p.endsWith(".webp") || p.endsWith(".svg") || p.endsWith(".ico") || p.endsWith(".avif") || accept?.startsWith("image/") == true -> "image"
            p.endsWith(".woff") || p.endsWith(".woff2") || p.endsWith(".ttf") -> "font"
            p.endsWith(".mp4") || p.endsWith(".webm") || p.endsWith(".m3u8") || p.endsWith(".mp3") -> "media"
            accept?.contains("text/html") == true -> "subdocument"
            xhr -> "xmlhttprequest"
            else -> "other"
        }
    }

    /** Request type for the engine: Sec-Fetch-Dest first, then URL and headers. */
    fun typeFor(dest: String?, path: String, accept: String?, xhr: Boolean): String = when (dest) {
        "script" -> "script"; "style" -> "stylesheet"; "image" -> "image"; "font" -> "font"
        "iframe", "frame" -> "subdocument"; "video", "audio", "track" -> "media"
        "empty" -> "xmlhttprequest"; "object", "embed" -> "object"
        else -> typeOf(path, accept, xhr).let { if (it == "sub_frame") "subdocument" else it }
    }

    fun block(url: String, pageUrl: String, type: String): Boolean =
        ready && runCatching { nativeCheck(url, pageUrl, type) == 1 }.getOrDefault(false)

    /** JS that hides the engine's cosmetic selectors for this page. */
    fun cosmeticJs(pageUrl: String): String {
        if (!ready) return ""
        val sels = runCatching { nativeCosmetic(pageUrl) }.getOrDefault("")
        if (sels.isEmpty()) return GENERIC_JS
        val list = sels.split('\u0001').filter { it.isNotBlank() && !NEVER_HIDE.containsMatchIn(it.trim()) && !it.contains("{") && !it.contains("}") && !PROC.any { x -> it.contains(x) } && !it.startsWith("+js") }
        if (list.isEmpty()) return GENERIC_JS
        val arr = org.json.JSONArray(list).toString()
        return "(function(){try{if(window.__gwCosR)return;window.__gwCosR=1;var a=$arr;function ins(sh,s){try{sh.insertRule(s+(s.indexOf(',')<0?':not([data-gw-keep])':'')+'{display:none!important}',sh.cssRules.length)}catch(e){try{sh.insertRule(s+'{display:none!important}',sh.cssRules.length)}catch(e2){}}}var s=document.createElement('style');(document.head||document.documentElement).appendChild(s);var sh=s.sheet;for(var i=0;i<a.length;i++){try{ins(sh,a[i])}}catch(e){}})();" + GENERIC_JS
    }

    private val NEVER_HIDE = Regex("(^|[\\s>+~,])(html|body|main|video|audio|iframe|\\*|#root|#app|#__next|#app-root)$", RegexOption.IGNORE_CASE)
    private fun usable(sel: String) = sel.isNotBlank() && !NEVER_HIDE.containsMatchIn(sel.trim()) && !sel.contains("{") && !sel.contains("}") && !PROC.any { x -> sel.contains(x) } && !sel.startsWith("+js")

    /** Generic class/id hide selectors (for example ###interads) for names the page script found. Separator \u0001 both ways. */
    fun genericSelectors(url: String, classes: String, ids: String): String {
        if (!ready) return ""
        val r = runCatching { nativeGeneric(url, classes, ids) }.getOrDefault("")
        if (r.isEmpty()) return ""
        return r.split('\u0001').filter { usable(it) }.joinToString("\u0001")
    }

    /** Scanner that sends the page's class and id names to the engine and hides what generic rules match. Runs once per document. */
    const val GENERIC_JS = "(function(){try{if(window.__gwGen)return;window.__gwGen=1;var sc={},si={},st=null,t=null;" +
        "function sheet(){if(!st){st=document.createElement('style');(document.head||document.documentElement).appendChild(st)}return st.sheet}" +
        "function scan(){try{var cs=[],is=[];var els=document.querySelectorAll('[class],[id]');" +
        "for(var i=0;i<els.length&&i<6000;i++){var e=els[i];if(e.id&&!si[e.id]){si[e.id]=1;is.push(e.id)}" +
        "var c=e.classList;if(c)for(var j=0;j<c.length;j++){if(!sc[c[j]]){sc[c[j]]=1;cs.push(c[j])}}}" +
        "if(!cs.length&&!is.length)return;var r=GhostShieldBridge.gen(location.href,cs.join('\\u0001'),is.join('\\u0001'));" +
        "if(!r)return;var a=r.split('\\u0001'),sh=sheet();for(var k=0;k<a.length;k++){var s=a[k];try{sh.insertRule(s+(s.indexOf(',')<0?':not([data-gw-keep])':'')+'{display:none!important}',sh.cssRules.length)}catch(x){try{sh.insertRule(s+'{display:none!important}',sh.cssRules.length)}catch(y){}}}}catch(e){}}" +
        "function keep(){try{var vs=document.querySelectorAll('video,audio');for(var i=0;i<vs.length;i++){var v=vs[i];if(!(v.currentSrc||v.src||v.readyState>0))continue;for(var e=v;e&&e!==document.documentElement;e=e.parentElement){var n=(typeof e.className==='string'?e.className:'')+' '+(e.id||'');if(e!==v&&/(^|[-_ ])(ad|ads|advert|sponsor|preroll)([-_ ]|$)/i.test(n))break;e.setAttribute('data-gw-keep','1')}}}catch(e){}}" +
        "var runs=0;function later(){if(t||runs>=15)return;t=setTimeout(function(){t=null;runs++;keep();scan()},1500+runs*500)}" +
        "keep();scan();document.addEventListener('DOMContentLoaded',function(){keep();scan()});window.addEventListener('load',function(){keep();scan()});" +
        "try{new MutationObserver(later).observe(document.documentElement,{childList:true,subtree:true})}catch(e){}}catch(e){}})();"
}
