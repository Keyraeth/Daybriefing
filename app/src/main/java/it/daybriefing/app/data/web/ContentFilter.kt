package it.daybriefing.app.data.web

import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest

/**
 * Blocco di pubblicità e tracciatori per le pagine aperte dentro l'app (pagina completa delle notizie, browser
 * invisibile). Le estensioni come uBlock non funzionano nelle WebView: questo è l'equivalente, con le stesse liste
 * pubbliche, incluse nell'app (`assets/filters`, aggiornate con `tools\update-filter-lists.ps1`; nessuna richiesta esterna):
 * - EasyPrivacy = tracciatori, bloccati per tutti (è una questione di privacy);
 * - EasyList + EasyList Italy = pubblicità, bloccata per tutti dal 02/12/2026 (prima solo con il Premium).
 *
 * Si usa la parte più diffusa della sintassi di Adblock Plus: blocco delle richieste (eccezioni `@@`, `$third-party`,
 * `$domain=`) e riquadri nascosti con il CSS (`##`, `#@#`, `$generichide`, `$elemhide`). Le regole che non si
 * capiscono si saltano: meglio una pubblicità in più che una pagina rotta.
 */
object ContentFilter {
    /** Nome dell'oggetto che lo script [HIDE_JS] chiama per avere il CSS della pagina. */
    const val BRIDGE = "DaybriefingFilter"

    /**
     * Script iniettato a inizio pagina (solo nella finestra principale): chiede all'app il CSS che nasconde i riquadri
     * pubblicitari di questo sito e lo aggiunge alla pagina.
     */
    val HIDE_JS: String = """
(function () {
  if (window.top !== window || window.__dbHide || !window.$BRIDGE) return; window.__dbHide = true;
  var css = window.$BRIDGE.css(location.hostname); if (!css) return;
  var s = document.createElement('style'); s.textContent = css;
  function put() { if (!s.isConnected) (document.head || document.documentElement).appendChild(s); }
  put(); document.addEventListener('DOMContentLoaded', put);
})();
""".trimIndent()

    @Volatile private var loaded: FilterSet? = null

    /** Le liste, lette la prima volta che servono (circa un secondo): mai dal thread principale. */
    fun get(context: Context): FilterSet = loaded ?: synchronized(this) {
        loaded ?: FilterSet(
            trackers = read(context, "easyprivacy.txt"),
            ads = read(context, "easylist.txt", "easylistitaly.txt"),
        ).also { loaded = it }
    }

    private fun read(context: Context, vararg names: String): FilterList {
        val builder = FilterList.Builder()
        names.forEach { name -> context.assets.open("filters/$name").bufferedReader().useLines { it.forEach(builder::add) } }
        return builder.build()
    }
}

/** Ponte per lo script [ContentFilter.HIDE_JS]: dà il CSS da applicare alle pagine di un sito. */
class HidingBridge(private val css: (host: String) -> String) {
    @JavascriptInterface
    fun css(host: String?): String = runCatching { css(host.orEmpty()) }.getOrDefault("")
}

class FilterSet internal constructor(private val trackers: FilterList, private val ads: FilterList) {

    /** Richiesta di una WebView (le pagine intere non si bloccano mai). */
    fun shouldBlock(request: WebResourceRequest, pageHost: String?, blockAds: Boolean): Boolean =
        !request.isForMainFrame && shouldBlock(
            request.url.toString(), request.url.host, pageHost, blockAds,
            request.requestHeaders?.entries?.firstOrNull { it.key.equals("Accept", ignoreCase = true) }?.value,
        )

    /**
     * True se la richiesta a [url] (sito [host]) fatta dalla pagina di [pageHost] va bloccata. [accept] è l'intestazione
     * "Accept" della richiesta: con l'estensione dell'indirizzo dice il tipo di risorsa (immagine, script...).
     */
    fun shouldBlock(url: String, host: String?, pageHost: String?, blockAds: Boolean, accept: String? = null): Boolean {
        val h = host?.lowercase()?.trimEnd('.')
        if (h.isNullOrEmpty()) return false
        val u = url.lowercase()
        val request = FilterRequest(u, h, pageHost?.lowercase()?.trimEnd('.')?.ifEmpty { null }, resourceType(u, accept))
        // Le eccezioni valgono per tutte le liste, come nelle estensioni: servono a non rompere i siti.
        return (trackers.blocks(request) || (blockAds && ads.blocks(request))) && !trackers.allows(request) && !ads.allows(request)
    }

    /** Regole CSS che nascondono i riquadri pubblicitari nelle pagine di [host] ("" se non ce ne sono). */
    fun hidingCss(host: String, blockAds: Boolean): String {
        val h = host.lowercase().trimEnd('.')
        return trackers.hidingCss(h) + if (blockAds) ads.hidingCss(h) else ""
    }
}

/** [type]: tipo di risorsa con i nomi di Adblock Plus (`image`, `script`...), null se non si capisce. */
internal class FilterRequest(val url: String, val host: String, val pageHost: String?, val type: String? = null) {
    /** Senza pagina nota si considera di terze parti. */
    val thirdParty: Boolean = pageHost == null || baseDomain(host) != baseDomain(pageHost)
    val tokens: Set<String> by lazy(LazyThreadSafetyMode.NONE) { urlTokens(url) }
}

/** Una lista di regole: richieste da bloccare, loro eccezioni e riquadri da nascondere. */
internal class FilterList private constructor(
    private val blocked: NetworkRules,
    private val allowed: NetworkRules,
    private val generic: List<String>,
    private val genericCss: String,
    private val specific: Map<String, List<String>>,
    private val hideExceptions: Map<String, Set<String>>,
    private val noGenericHide: Set<String>,
    private val noHide: Set<String>,
) {
    fun blocks(r: FilterRequest): Boolean = blocked.matches(r)

    /** Eccezione (`@@`): la richiesta passa anche se un'altra regola la bloccherebbe. */
    fun allows(r: FilterRequest): Boolean = allowed.matches(r)

    fun hidingCss(host: String): String {
        if (anySuffixIn(host, noHide)) return ""
        val suffixes = domainSuffixes(host)
        val exceptions = suffixes.flatMap { hideExceptions[it].orEmpty() }.toSet()
        val genericPart = when {
            anySuffixIn(host, noGenericHide) -> ""
            exceptions.isEmpty() -> genericCss
            else -> css(generic.filter { it !in exceptions })
        }
        return genericPart + css(suffixes.flatMap { specific[it].orEmpty() }.filter { it !in exceptions })
    }

    class Builder {
        private val blocked = NetworkRules()
        private val allowed = NetworkRules()
        private val generic = LinkedHashSet<String>()
        private val globalExceptions = HashSet<String>()
        private val specific = HashMap<String, MutableList<String>>()
        private val hideExceptions = HashMap<String, MutableSet<String>>()
        private val noGenericHide = HashSet<String>()
        private val noHide = HashSet<String>()

        fun add(raw: String) {
            val line = raw.trim()
            if (line.isEmpty() || line[0] == '!' || line[0] == '[') return
            if (EXTENDED_MARKERS.any { it in line }) return
            val exc = line.indexOf("#@#")
            val hide = line.indexOf("##")
            when {
                exc >= 0 -> addHiding(line.substring(0, exc), line.substring(exc + 3), exception = true)
                hide >= 0 -> addHiding(line.substring(0, hide), line.substring(hide + 2), exception = false)
                else -> addNetwork(line)
            }
        }

        private fun addHiding(domainList: String, selector: String, exception: Boolean) {
            if (selector.isBlank() || '{' in selector || '}' in selector || selector.startsWith("^") || selector.startsWith("+js")) return
            if (UNSUPPORTED_PSEUDO.any { it in selector }) return
            val domains = domainList.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            val included = domains.filterNot { it.startsWith("~") }
            val excluded = domains.filter { it.startsWith("~") }.map { it.drop(1) }
            if (exception) {
                if (included.isEmpty()) globalExceptions += selector
                included.forEach { hideExceptions.getOrPut(it) { HashSet() } += selector }
                return
            }
            if (included.isEmpty()) generic += selector else included.forEach { specific.getOrPut(it) { ArrayList() } += selector }
            excluded.forEach { hideExceptions.getOrPut(it) { HashSet() } += selector }
        }

        private fun addNetwork(line: String) {
            val exception = line.startsWith("@@")
            var text = if (exception) line.substring(2) else line
            var options = ""
            val dollar = text.lastIndexOf('$')
            if (dollar >= 0) {
                options = text.substring(dollar + 1)
                text = text.substring(0, dollar)
            }
            if (text.length > 1 && text.startsWith("/") && text.endsWith("/")) return // espressioni regolari: saltate
            var pattern = text.lowercase()
            val hostAnchor = pattern.startsWith("||")
            val startAnchor = !hostAnchor && pattern.startsWith("|")
            if (hostAnchor) pattern = pattern.substring(2) else if (startAnchor) pattern = pattern.substring(1)
            val endAnchor = pattern.endsWith("|")
            if (endAnchor) pattern = pattern.dropLast(1)
            if (!hostAnchor && !startAnchor) pattern = pattern.trimStart('*')
            if (!endAnchor) pattern = pattern.trimEnd('*')

            var thirdParty: Boolean? = null
            var include: Set<String>? = null
            var exclude: Set<String>? = null
            var hideOption: String? = null
            val types = HashSet<String>()
            val notTypes = HashSet<String>()
            for (opt in options.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }) {
                val negated = opt.startsWith("~")
                val name = opt.removePrefix("~")
                when {
                    name == "third-party" || name == "3p" -> thirdParty = !negated
                    name == "first-party" || name == "1p" -> thirdParty = negated
                    name.startsWith("domain=") || name.startsWith("from=") -> {
                        val list = name.substringAfter('=').split('|').filter { it.isNotEmpty() }
                        include = list.filterNot { it.startsWith("~") }.toSet().ifEmpty { null }
                        exclude = list.filter { it.startsWith("~") }.map { it.drop(1) }.toSet().ifEmpty { null }
                    }
                    name in TYPE_ALIASES -> {
                        val type = TYPE_ALIASES.getValue(name)
                        if (negated) notTypes += type else types += type
                    }
                    name == "match-case" || name == "important" || name == "all" -> Unit
                    name == "generichide" || name == "ghide" -> hideOption = "generic"
                    name == "elemhide" || name == "ehide" -> hideOption = "all"
                    else -> return // opzione non gestita (csp, redirect, document...): regola saltata
                }
            }
            val plainHost = if (hostAnchor && !endAnchor && pattern.endsWith("^")) pattern.dropLast(1).takeIf { HOST.matches(it) } else null
            if (hideOption != null) {
                if (exception && plainHost != null && include == null && exclude == null) {
                    if (hideOption == "generic") noGenericHide += plainHost else noHide += plainHost
                }
                return
            }
            // Popup e pagine intere non passano da qui; "tutto" (modello vuoto) è troppo largo.
            if ("popup" in types || "document" in types || pattern.isEmpty()) return
            val rules = if (exception) allowed else blocked
            if (plainHost != null && include == null && exclude == null && thirdParty != false && types.isEmpty() && notTypes.isEmpty()) {
                if (thirdParty == true) rules.thirdPartyHosts += plainHost else rules.hosts += plainHost
                return
            }
            rules.add(
                NetworkRule(
                    pattern, hostAnchor, startAnchor, endAnchor, thirdParty, include, exclude,
                    types.ifEmpty { null }, notTypes.ifEmpty { null }, exception,
                ),
            )
        }

        fun build(): FilterList {
            val genericList = generic.filter { it !in globalExceptions }
            return FilterList(
                blocked, allowed, genericList, css(genericList),
                specific.mapValues { (_, v) -> v.filter { it !in globalExceptions } }, hideExceptions, noGenericHide, noHide,
            )
        }
    }

    private companion object {
        /** Sintassi estese (uBlock/AdGuard: script, testi, stili): non gestite. */
        val EXTENDED_MARKERS = listOf("#?#", "#@?#", "#$#", "#@$#", "#%#", "#@%#", "\$\$")
        val UNSUPPORTED_PSEUDO = listOf(
            ":-abp-", ":has-text(", ":contains(", ":xpath(", ":upward(", ":remove(", ":style(", ":matches-css",
            ":min-text-length(", ":watch-attr(", ":matches-path(", ":others(", ":if(", ":if-not(", ":matches-attr(",
            ":matches-prop(", ":nth-ancestor(", ":remove-attr(", ":remove-class(",
        )
        /** Tipi di risorsa (anche i nomi brevi di uBlock) → nome di Adblock Plus. */
        val TYPE_ALIASES = mapOf(
            "script" to "script", "image" to "image", "stylesheet" to "stylesheet", "css" to "stylesheet",
            "object" to "object", "object-subrequest" to "object", "xmlhttprequest" to "xmlhttprequest",
            "xhr" to "xmlhttprequest", "subdocument" to "subdocument", "frame" to "subdocument", "ping" to "ping",
            "beacon" to "ping", "media" to "media", "font" to "font", "other" to "other", "websocket" to "websocket",
            "webrtc" to "webrtc", "popup" to "popup", "document" to "document", "doc" to "document",
        )
        val HOST = Regex("[a-z0-9.-]+")
    }
}

/** Regole di rete: siti interi in insiemi (le più numerose), le altre indicizzate per una parola dell'indirizzo. */
internal class NetworkRules {
    val hosts = HashSet<String>()
    val thirdPartyHosts = HashSet<String>()
    private val byToken = HashMap<String, MutableList<NetworkRule>>()
    private val untokenized = ArrayList<NetworkRule>()

    fun add(rule: NetworkRule) {
        val token = rule.token
        if (token == null) untokenized += rule else byToken.getOrPut(token) { ArrayList(1) } += rule
    }

    fun matches(r: FilterRequest): Boolean {
        if (anySuffixIn(r.host, hosts)) return true
        if (r.thirdParty && anySuffixIn(r.host, thirdPartyHosts)) return true
        for (t in r.tokens) byToken[t]?.let { list -> if (list.any { it.matches(r) }) return true }
        return untokenized.any { it.matches(r) }
    }
}

/**
 * Una regola con un modello d'indirizzo: `*` = qualsiasi testo, `^` = separatore (o fine), `||` = inizio del nome del
 * sito (anche sottodominio), `|` = inizio/fine dell'indirizzo.
 */
internal class NetworkRule(
    private val pattern: String,
    private val hostAnchor: Boolean,
    private val startAnchor: Boolean,
    private val endAnchor: Boolean,
    private val thirdParty: Boolean?,
    private val include: Set<String>?,
    private val exclude: Set<String>?,
    /** Solo per questi tipi di risorsa. */
    private val types: Set<String>? = null,
    /** Non per questi tipi. */
    private val notTypes: Set<String>? = null,
    /**
     * Se il tipo della richiesta non si capisce: un blocco non vale, un'eccezione sì (nel dubbio la pagina deve
     * funzionare).
     */
    private val exception: Boolean = false,
) {
    /**
     * La parola più lunga del modello che nell'indirizzo è per forza una parola intera (non toccata da `*`): la regola
     * si prova solo sugli indirizzi che la contengono.
     */
    val token: String? = run {
        var best: String? = null
        var i = 0
        while (i < pattern.length) {
            if (!isTokenChar(pattern[i])) { i++; continue }
            val start = i
            while (i < pattern.length && isTokenChar(pattern[i])) i++
            val leftOk = if (start == 0) hostAnchor || startAnchor else pattern[start - 1] != '*'
            val rightOk = if (i == pattern.length) endAnchor else pattern[i] != '*'
            val word = pattern.substring(start, i)
            if (leftOk && rightOk && word.length >= 2 && word !in COMMON_TOKENS && word.length > (best?.length ?: 0)) best = word
        }
        best
    }

    fun matches(r: FilterRequest): Boolean {
        if (thirdParty != null && thirdParty != r.thirdParty) return false
        if (types != null && r.type !in types && !(exception && r.type == null)) return false
        if (notTypes != null && r.type in notTypes) return false
        if (include != null || exclude != null) {
            val page = r.pageHost ?: return include == null
            if (exclude != null && anySuffixIn(page, exclude)) return false
            if (include != null && !anySuffixIn(page, include)) return false
        }
        return urlMatches(r.url)
    }

    private fun urlMatches(url: String): Boolean {
        if (startAnchor) return matchAt(url, 0, 0)
        if (hostAnchor) {
            val hostStart = url.indexOf("://").let { if (it < 0) 0 else it + 3 }
            var hostEnd = hostStart
            while (hostEnd < url.length && url[hostEnd] != '/' && url[hostEnd] != '?' && url[hostEnd] != '#') hostEnd++
            if (matchAt(url, hostStart, 0)) return true
            for (i in hostStart until hostEnd) if (url[i] == '.' && matchAt(url, i + 1, 0)) return true
            return false
        }
        for (start in 0..url.length) if (matchAt(url, start, 0)) return true
        return false
    }

    private fun matchAt(url: String, from: Int, patternFrom: Int): Boolean {
        var u = from
        var p = patternFrom
        while (p < pattern.length) {
            when (val c = pattern[p]) {
                '*' -> {
                    while (p < pattern.length && pattern[p] == '*') p++
                    if (p == pattern.length) return true
                    for (k in u..url.length) if (matchAt(url, k, p)) return true
                    return false
                }
                '^' -> {
                    if (u == url.length) { p++; continue }
                    if (!isSeparator(url[u])) return false
                    u++; p++
                }
                else -> {
                    if (u >= url.length || url[u] != c) return false
                    u++; p++
                }
            }
        }
        return !endAnchor || u == url.length
    }

    private companion object {
        val COMMON_TOKENS = setOf("http", "https", "www", "com", "net", "org", "it", "js", "html")
    }
}

/**
 * Tipo di risorsa di una richiesta: dall'intestazione "Accept" (immagini, stili e riquadri la mandano precisa), se no
 * dall'estensione dell'indirizzo. Null se non si capisce (es. script senza estensione o chiamate dei dati).
 */
internal fun resourceType(url: String, accept: String?): String? {
    val a = accept?.lowercase().orEmpty()
    when {
        a.startsWith("image/") -> return "image"
        a.startsWith("text/css") -> return "stylesheet"
        a.startsWith("text/html") -> return "subdocument"
    }
    val path = url.substringBefore('#').substringBefore('?')
    return when (path.substringAfterLast('/').substringAfterLast('.', "")) {
        "js", "mjs" -> "script"
        "css" -> "stylesheet"
        "png", "jpg", "jpeg", "gif", "webp", "avif", "svg", "ico", "bmp" -> "image"
        "woff", "woff2", "ttf", "otf", "eot" -> "font"
        "mp4", "webm", "m3u8", "mp3", "ogg", "m4a", "ts" -> "media"
        "html", "htm" -> "subdocument"
        else -> null
    }
}

private fun isTokenChar(c: Char) = c in 'a'..'z' || c in '0'..'9' || c == '%'

/** `^` di Adblock Plus: tutto tranne lettere, cifre e `_ - . %`. */
private fun isSeparator(c: Char) = !(c.isLetterOrDigit() || c == '_' || c == '-' || c == '.' || c == '%')

internal fun urlTokens(url: String): Set<String> {
    val out = HashSet<String>()
    var i = 0
    while (i < url.length) {
        if (!isTokenChar(url[i])) { i++; continue }
        val start = i
        while (i < url.length && isTokenChar(url[i])) i++
        if (i - start >= 2) out += url.substring(start, i)
    }
    return out
}

/** "a.b.example.it" → a.b.example.it, b.example.it, example.it, it. */
internal fun domainSuffixes(host: String): List<String> {
    val out = ArrayList<String>(4)
    var d = host
    while (true) {
        out += d
        val dot = d.indexOf('.')
        if (dot < 0) return out
        d = d.substring(dot + 1)
    }
}

internal fun anySuffixIn(host: String, set: Set<String>): Boolean {
    if (set.isEmpty()) return false
    var d = host
    while (true) {
        if (d in set) return true
        val dot = d.indexOf('.')
        if (dot < 0) return false
        d = d.substring(dot + 1)
    }
}

/** Dominio "di base" per capire se una richiesta è di terze parti (approssimato: basta per i siti europei e i .co.uk). */
internal fun baseDomain(host: String): String {
    val parts = host.split('.')
    if (parts.size <= 2) return host
    val keep = if (parts.last().length == 2 && parts[parts.size - 2] in SECOND_LEVEL) 3 else 2
    return parts.takeLast(keep).joinToString(".")
}

private val SECOND_LEVEL = setOf("co", "com", "net", "org", "gov", "ac", "edu", "ne", "or", "go", "gv")

/** Selettori → CSS che li nasconde. Quelli semplici a gruppi; quelli con `:` da soli (se il browser non ne capisce uno, salta solo quello). */
internal fun css(selectors: List<String>): String {
    if (selectors.isEmpty()) return ""
    val sb = StringBuilder()
    val simple = ArrayList<String>()
    for (s in selectors) {
        if (':' in s) sb.append(s).append(HIDE) else simple += s
    }
    simple.chunked(50).forEach { group -> group.joinTo(sb, ","); sb.append(HIDE) }
    return sb.toString()
}

private const val HIDE = "{display:none!important}"
