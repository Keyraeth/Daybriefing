package it.daybriefing.app.data.news

import it.daybriefing.app.data.httpGet
import it.daybriefing.app.data.readUpTo
import kotlinx.coroutines.CancellationException
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.IOException
import java.io.StringReader
import java.net.URI
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/** Un articolo letto da un feed. */
data class FeedItem(
    val guid: String,
    val title: String,
    val link: String,
    val publisher: String?,
    val published: Instant?,
    /** Immagine di anteprima indicata dal feed, se c'è. */
    val image: String? = null,
    /** Testo della notizia nel feed (descrizione e, se il sito lo mette, l'articolo), senza HTML: per le parole da nascondere. */
    val text: String = "",
)

data class ParsedFeed(val title: String?, val items: List<FeedItem>)

/**
 * Lettura dei feed RSS 2.0 e Atom con il parser XML standard (funziona su Android e nei test).
 */
object FeedParser {

    fun isFeed(body: String): Boolean {
        val head = body.trimStart().take(600).lowercase()
        return head.contains("<rss") || head.contains("<feed") || head.contains("<rdf:rdf")
    }

    /** Il segno invisibile che alcuni server mettono all'inizio dei file UTF-8 (BOM). */
    private val BOM = Char(0xFEFF)
    private val XML_ENCODING =Regex("""^\s*<\?xml[^>]*?\bencoding\s*=\s*["']([A-Za-z0-9._:-]+)["']""")

    /**
     * Il testo del feed nella sua codifica: BOM, poi quella dichiarata dal feed (`<?xml ... encoding="ISO-8859-1"?>`),
     * poi quella del server (Content-Type), altrimenti UTF-8. Prima si leggeva sempre come UTF-8 e i feed in
     * ISO-8859-1 o windows-1252 avevano gli accenti rotti (revisione, punto 34). Il BOM non resta nel testo.
     */
    fun decode(bytes: ByteArray, contentType: String?): String {
        fun startsWith(vararg b: Int) = bytes.size >= b.size && b.indices.all { bytes[it] == b[it].toByte() }
        when {
            startsWith(0xEF, 0xBB, 0xBF) -> return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            startsWith(0xFE, 0xFF) -> return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            startsWith(0xFF, 0xFE) -> return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        // La dichiarazione è in lettere latine semplici: si legge in ISO-8859-1, che accetta qualsiasi byte.
        val head = String(bytes, 0, minOf(bytes.size, 300), Charsets.ISO_8859_1)
        val declared = XML_ENCODING.find(head)?.groupValues?.get(1)
        val fromServer = contentType?.lowercase(Locale.ROOT)?.substringAfter("charset=", "")?.substringBefore(';')?.trim()?.trim('"', '\'')
        val charset = listOf(declared, fromServer).firstNotNullOfOrNull { name ->
            name?.takeIf { it.isNotEmpty() }?.let { runCatching { charset(it) }.getOrNull() }
        } ?: Charsets.UTF_8
        return String(bytes, charset)
    }

    fun parse(xml: String): ParsedFeed {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            // Sicurezza: niente entità esterne né DTD.
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            isExpandEntityReferences = false
        }
        // Il testo è già decodificato (decode): si passa come caratteri, così il parser non lo rilegge con la codifica
        // dichiarata. Le righe vuote (e il BOM) prima di <?xml facevano fallire la lettura del feed (revisione, punto 34).
        val text = xml.trimStart { it.isWhitespace() || it == BOM }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(text)))
        val root = doc.documentElement
        return when (root.tagName.lowercase()) {
            "feed" -> parseAtom(root)
            else -> parseRss(root) // rss o rdf:RDF
        }
    }

    private fun parseRss(root: Element): ParsedFeed {
        val channel = root.children("channel").firstOrNull() ?: root
        val items = (channel.children("item") + root.children("item")).distinct().mapNotNull { e ->
            val title = e.text("title")?.let(::clean) ?: return@mapNotNull null
            val link = webLink(e.text("link"))
            val guid = e.text("guid")?.trim()?.ifBlank { null } ?: link.ifBlank { title }
            FeedItem(
                guid = guid,
                title = title,
                link = link,
                publisher = e.text("source")?.let(::clean),
                published = (e.text("pubDate") ?: e.text("dc:date"))?.let(::parseDate),
                image = imageOf(e, link),
                text = feedText(e, "description", "content:encoded"),
            )
        }
        return ParsedFeed(channel.text("title")?.let(::clean), items)
    }

    /**
     * Immagine di anteprima di un articolo, nei modi più usati dai giornali: media:content / media:thumbnail (anche
     * dentro media:group), enclosure di tipo immagine, link "enclosure" (Atom), oppure la prima <img> nel testo.
     */
    fun imageOf(e: Element, base: String): String? {
        val media = (e.children("media:group") + e).flatMap { g -> g.children("media:content") + g.children("media:thumbnail") }
        val fromMedia = media.firstOrNull { m ->
            val url = m.getAttribute("url")
            val type = m.getAttribute("type")
            val medium = m.getAttribute("medium")
            url.isNotBlank() && (m.tagName.equals("media:thumbnail", true) || medium == "image" || type.startsWith("image") || looksLikeImage(url))
        }?.getAttribute("url")
        val fromEnclosure = e.children("enclosure").firstOrNull { it.getAttribute("type").startsWith("image") || looksLikeImage(it.getAttribute("url")) }
            ?.getAttribute("url")
        val fromAtom = e.children("link").firstOrNull { it.getAttribute("rel") == "enclosure" && it.getAttribute("type").startsWith("image") }
            ?.getAttribute("href")
        val fromHtml = listOf("content:encoded", "description", "content", "summary").firstNotNullOfOrNull { tag ->
            e.text(tag)?.let { html -> IMG.find(html)?.groupValues?.get(1)?.replace("&amp;", "&") }
        }
        val raw = listOf(fromMedia, fromEnclosure, fromAtom, fromHtml).firstOrNull { !it.isNullOrBlank() } ?: return null
        return absoluteImage(raw, base)
    }

    private val IMG = Regex("""<img\b[^>]*?\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val IMAGE_EXTENSION = Regex("""\.(jpe?g|png|webp|gif)(\?|$)""", RegexOption.IGNORE_CASE)

    private fun looksLikeImage(url: String) = IMAGE_EXTENSION.containsMatchIn(url)

    /** Solo indirizzi web veri (niente immagini incorporate), sempre https se possibile. */
    fun absoluteImage(raw: String, base: String): String? {
        val t = raw.trim()
        if (t.startsWith("data:")) return null
        val abs = when {
            t.startsWith("//") -> "https:$t"
            t.startsWith("http://") || t.startsWith("https://") -> t
            base.startsWith("http") -> FeedClient.resolve(base, t)
            else -> return null
        }
        return abs.takeIf { it.startsWith("http") }?.replaceFirst("http://", "https://")
    }

    private fun parseAtom(root: Element): ParsedFeed {
        val items = root.children("entry").mapNotNull { e ->
            val title = e.text("title")?.let(::clean) ?: return@mapNotNull null
            val links = e.children("link")
            val link = webLink((links.firstOrNull { it.getAttribute("rel").let { r -> r.isBlank() || r == "alternate" } } ?: links.firstOrNull())
                ?.getAttribute("href"))
            FeedItem(
                guid = e.text("id")?.trim()?.ifBlank { null } ?: link.ifBlank { title },
                title = title,
                link = link,
                publisher = null,
                published = (e.text("published") ?: e.text("updated"))?.let(::parseDate),
                image = imageOf(e, link),
                text = feedText(e, "summary", "content"),
            )
        }
        return ParsedFeed(root.text("title")?.let(::clean), items)
    }

    /**
     * Il link di una notizia, solo se è una pagina web (http o https), altrimenti vuoto come un link che manca. Prima
     * passava così com'era e `javascript:`, `file:` o `intent:` arrivavano al lettore e al browser (revisione, punto 36).
     */
    private fun webLink(raw: String?): String = raw?.trim()?.takeIf(ArticleReader::isWebLink).orEmpty()

    /** Date RSS (RFC 1123) e Atom (ISO 8601). */
    fun parseDate(s: String): Instant? {
        val t = englishNames(s.trim())
        return runCatching { ZonedDateTime.parse(t, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(t).toInstant() }.getOrNull()
            ?: runCatching { Instant.parse(t) }.getOrNull()
            ?: OTHER_FORMATS.firstNotNullOfOrNull { f -> runCatching { ZonedDateTime.parse(t, f).toInstant() }.getOrNull() }
    }

    /**
     * Varianti comuni: "Tue, 10 Nov 2026 18:00:00 +0100", "Thu, 12 Nov 2026 04:37:10 EST" (fuso con la sigla),
     * "2026-11-12T12:22:39+0100" (fuso senza i due punti).
     */
    private val OTHER_FORMATS = listOf(
        DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm:ss Z", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm:ss z", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm z", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ", Locale.ENGLISH),
    )

    private val ITALIAN_NAMES = listOf(
        "lun" to "Mon", "mar" to "Tue", "mer" to "Wed", "gio" to "Thu", "ven" to "Fri", "sab" to "Sat", "dom" to "Sun",
    )
    private val ITALIAN_MONTHS = mapOf(
        "gen" to "Jan", "feb" to "Feb", "mar" to "Mar", "apr" to "Apr", "mag" to "May", "giu" to "Jun",
        "lug" to "Jul", "ago" to "Aug", "set" to "Sep", "ott" to "Oct", "nov" to "Nov", "dic" to "Dec",
    )

    private val ITALIAN_DATE = Regex("^([A-Za-z]{3}),\\s*(\\d{1,2})\\s+([A-Za-z]{3})\\s+(.*)$")

    /** Alcuni giornali italiani scrivono "gio, 12 nov 2026 11:58:51 +0100": giorno e mese tradotti in inglese. */
    private fun englishNames(s: String): String {
        val m = ITALIAN_DATE.find(s) ?: return s
        val (day, num, month, rest) = m.destructured
        val d = ITALIAN_NAMES.firstOrNull { it.first.equals(day, true) }?.second ?: return s
        val mo = ITALIAN_MONTHS[month.lowercase()] ?: return s
        return "$d, $num $mo $rest"
    }

    /** Quanto testo del feed si tiene per notizia: basta per le parole da nascondere e pesa poco (fino a 1000 notizie). */
    const val MAX_TEXT = 2000

    /**
     * Testo della notizia dai campi [tags] del feed, uniti e senza HTML, al massimo [MAX_TEXT] caratteri. L'HTML si
     * taglia prima di pulirlo, perché alcuni siti mettono nel feed l'articolo intero.
     */
    private fun feedText(e: Element, vararg tags: String): String =
        tags.mapNotNull { tag ->
            val html = e.text(tag) ?: return@mapNotNull null
            // Tagliato a metà di un tag, il pezzo rimasto («<img src=…») finirebbe nel testo.
            val head = if (html.length > MAX_TEXT * 4) html.take(MAX_TEXT * 4).substringBeforeLast('<') else html
            // Tag al posto di uno spazio: «<li>calcio</li><li>gta6</li>» non diventa «calciogta6».
            val plain = clean(decodeEntities(head.replace(TAG, " ")))
            WORDPRESS_FOOTER.replace(plain, "").trim().ifBlank { null }
        }.distinct().joinToString(" ").take(MAX_TEXT)

    /**
     * La frase che i siti WordPress mettono in fondo («L'articolo … proviene da Il Post.», «The post … appeared first
     * on …»): non è testo della notizia, e con il nome del sito e «post» dentro una parola comune nascondeva tutto il sito.
     */
    private val WORDPRESS_FOOTER = Regex(
        """\s*(?:L['’]articolo|The post)\s.{1,400}?\s(?:proviene da|appeared first on)\s.{1,200}$""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    private val NUMERIC_ENTITY = Regex("&#(x[0-9a-fA-F]{1,6}|[0-9]{1,7});")
    private val NAMED_ENTITIES = mapOf(
        "agrave" to "à", "aacute" to "á", "egrave" to "è", "eacute" to "é", "igrave" to "ì", "iacute" to "í",
        "ograve" to "ò", "oacute" to "ó", "ugrave" to "ù", "uacute" to "ú", "Agrave" to "À", "Egrave" to "È",
        "Eacute" to "É", "ccedil" to "ç", "ntilde" to "ñ", "auml" to "ä", "ouml" to "ö", "uuml" to "ü", "szlig" to "ß",
        "rsquo" to "’", "lsquo" to "‘", "ldquo" to "“", "rdquo" to "”", "laquo" to "«", "raquo" to "»",
        "hellip" to "…", "ndash" to "–", "mdash" to "—",
    )
    private val NAMED_ENTITY = Regex("&([A-Za-z]{2,8});")

    /** Accenti e segni scritti come codici HTML («citt&agrave;», «&#232;»): senza, «città» non si trovava. */
    private fun decodeEntities(s: String): String {
        if ('&' !in s) return s
        val numeric = NUMERIC_ENTITY.replace(s) { m ->
            val v = m.groupValues[1]
            val code = if (v.startsWith("x") || v.startsWith("X")) v.drop(1).toIntOrNull(16) else v.toIntOrNull()
            if (code == null || !Character.isValidCodePoint(code)) m.value else String(Character.toChars(code))
        }
        return NAMED_ENTITY.replace(numeric) { m -> NAMED_ENTITIES[m.groupValues[1]] ?: m.value }
    }

    private val TAG = Regex("<[^>]+>")
    private val SPACES = Regex("\\s+")

    /** Titoli puliti: spazi compattati ed entità HTML più comuni. */
    fun clean(s: String): String = s
        .replace(TAG, "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
        .replace(SPACES, " ")
        .trim()

    private fun Element.children(tag: String): List<Element> {
        val nodes = childNodes
        return (0 until nodes.length).mapNotNull { i -> (nodes.item(i) as? Element)?.takeIf { it.tagName.equals(tag, ignoreCase = true) } }
    }

    private fun Element.text(tag: String): String? = children(tag).firstOrNull()?.textContent?.ifBlank { null }
}

/** Download dei feed e ricerca del feed partendo dall'indirizzo di un sito. */
class FeedClient {

    suspend fun get(url: String): String = httpGet(
        url,
        readTimeout = 10_000,
        headers = mapOf(
            // Forma standard dei lettori di feed: alcuni siti rifiutano le richieste che non iniziano con "Mozilla/5.0".
            "User-Agent" to USER_AGENT,
            "Accept" to "application/rss+xml, application/atom+xml, application/xml, text/xml, text/html;q=0.8",
        ),
    ) { conn ->
        // Limite di 3 MB: un feed non deve essere più grande. Testo nella codifica del feed (FeedParser.decode).
        FeedParser.decode(conn.inputStream.use { it.readUpTo(limit = 3 * 1024 * 1024, bufferSize = 16 * 1024) }, conn.contentType)
    }

    /**
     * Da quello che scrive l'utente ("ilpost.it", "https://www.hdblog.it") trova il feed:
     * 1) l'indirizzo è già un feed; 2) la pagina dichiara il suo feed (<link rel="alternate">);
     * 3) prova gli indirizzi più comuni (/feed, /rss...).
     */
    suspend fun discover(input: String): Pair<String, ParsedFeed> {
        var start = ""
        var body: String? = null
        var failure: IOException? = null
        for (u in httpsFirst(normalizeUrl(input))) {
            try {
                body = get(u)
                start = u
                break
            } catch (e: IOException) {
                failure = e
            }
        }
        if (body == null) throw failure ?: IOException("feed not found")
        if (FeedParser.isFeed(body)) return start to FeedParser.parse(body)

        val candidates = FeedDiscovery.linksInHtml(body, start).flatMap(::httpsFirst) +
            listOf("/feed", "/rss", "/feed.xml", "/rss.xml", "/index.xml", "/atom.xml", "/feed/").map { resolve(start, it) }
        for (c in candidates.distinct()) {
            // Un indirizzo che non risponde è il caso normale (se ne provano tanti): niente registro. L'annullamento
            // (pannello chiuso durante la ricerca) invece passa: prima si prendeva per un indirizzo sbagliato e si
            // provavano gli altri per niente (revisione, punto 86).
            val text = try {
                get(c)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } ?: continue
            if (FeedParser.isFeed(text)) {
                val parsed = runCatching { FeedParser.parse(text) }.getOrNull() ?: continue
                return c to parsed
            }
        }
        throw IOException("feed not found")
    }

    companion object {
        const val USER_AGENT = "Mozilla/5.0 (compatible; Daybriefing/0.1; feed reader)"

        fun normalizeUrl(input: String): String {
            val t = input.trim()
            return if (t.startsWith("http://") || t.startsWith("https://")) t else "https://$t"
        }

        /**
         * Indirizzi da provare per [url]: prima in https, poi com'era. Da Android 9 l'http è bloccato e «http://sito.it»
         * scritto a mano (o un feed http dichiarato dalla pagina) dava «Non ho trovato un feed» (revisione, punto 37);
         * su Android 8 un sito solo http funziona ancora con il secondo tentativo.
         */
        fun httpsFirst(url: String): List<String> = listOf(ArticleReader.secure(url), url).distinct()

        fun resolve(base: String, href: String): String = runCatching { URI(base).resolve(href).toString() }.getOrDefault(href)

        /** Ricerca su Google News per un topic, nella lingua del telefono. */
        fun googleNewsUrl(query: String, locale: Locale = Locale.getDefault()): String {
            val lang = locale.language.ifBlank { "it" }
            val country = locale.country.ifBlank { if (lang == "it") "IT" else "US" }
            return "https://news.google.com/rss/search?q=${URLEncoder.encode(query.trim(), "UTF-8")}" +
                "&hl=$lang&gl=$country&ceid=$country:$lang"
        }
    }
}

object FeedDiscovery {
    private val LINK = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val HREF = Regex("href\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)

    /** Feed dichiarati nella pagina HTML con <link rel="alternate" type="application/rss+xml" href="...">. */
    fun linksInHtml(html: String, baseUrl: String): List<String> =
        LINK.findAll(html).map { it.value }
            .filter { tag ->
                tag.contains("alternate", ignoreCase = true) &&
                    (tag.contains("application/rss+xml", true) || tag.contains("application/atom+xml", true))
            }
            .mapNotNull { tag -> HREF.find(tag)?.groupValues?.get(1) }
            .map { FeedClient.resolve(baseUrl, it.replace("&amp;", "&")) }
            .toList()
}
