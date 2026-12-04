package it.daybriefing.app.data.news

import it.daybriefing.app.data.fetchPage
import it.daybriefing.app.data.readUpTo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import net.dankito.readability4j.Readability4J
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.nio.charset.Charset

/** Un pezzo dell'articolo in modalità lettura (salvabile in JSON per leggerlo senza internet). */
@Serializable
sealed interface ReaderBlock {
    @Serializable @SerialName("h") data class Heading(val text: String) : ReaderBlock
    @Serializable @SerialName("p") data class Paragraph(val text: String) : ReaderBlock
    @Serializable @SerialName("q") data class Quote(val text: String) : ReaderBlock
    @Serializable @SerialName("li") data class Bullet(val text: String, val number: Int?) : ReaderBlock
    @Serializable @SerialName("img") data class Image(val url: String, val caption: String?) : ReaderBlock
}

/** Il testo da leggere ad alta voce: titolo e testo, senza immagini. */
fun ReaderArticle.speakable(fallbackTitle: String): String = buildString {
    appendLine(title.ifBlank { fallbackTitle }).appendLine()
    blocks.forEach { b ->
        when (b) {
            is ReaderBlock.Heading -> appendLine(b.text).appendLine()
            is ReaderBlock.Paragraph -> appendLine(b.text)
            is ReaderBlock.Quote -> appendLine(b.text)
            is ReaderBlock.Bullet -> appendLine(b.text)
            is ReaderBlock.Image -> Unit
        }
    }
}

@Serializable
data class ReaderArticle(
    val url: String,
    val title: String,
    val byline: String?,
    val site: String?,
    val blocks: List<ReaderBlock>,
) {
    /** Abbastanza testo da valere la lettura (altrimenti meglio la pagina completa). */
    val readable: Boolean get() = blocks.filterIsInstance<ReaderBlock.Paragraph>().sumOf { it.text.length } >= 400
}

/**
 * Modalità lettura: scarica la pagina ed estrae titolo, autore e testo con Readability4J
 * (lo stesso metodo della modalità lettura di Firefox). Niente pubblicità né script: solo il contenuto.
 * Il testo si salva sul telefono solo per gli articoli «Salvati per dopo» (`NewsRepository.saveForLater`); per il
 * resto si legge e basta, con la fonte sempre indicata.
 */
object ArticleReader {

    /**
     * Indirizzo da aprire nell'app: http diventa https, perché Android blocca il traffico in chiaro e una notizia con
     * link http non si apriva né in Testo né in Pagina (revisione del 17/11/2026). Il link salvato resta com'è.
     */
    fun secure(url: String): String =
        if (url.startsWith("http://", ignoreCase = true)) "https://" + url.substring("http://".length) else url

    /** Vero solo per gli indirizzi di pagine web (http o https): gli altri (javascript:, file:, intent:…) non si aprono. */
    fun isWebLink(url: String): Boolean {
        val t = url.trim()
        return t.startsWith("https://", ignoreCase = true) || t.startsWith("http://", ignoreCase = true)
    }

    /** La pagina, seguendo i reindirizzamenti (anche da http a https). Restituisce (indirizzo finale, html). */
    suspend fun fetch(url: String): Pair<String, String> =
        fetchPage(secure(url)) { c, finalUrl, charset -> finalUrl to readPage(c.inputStream, charset) }
            ?: throw IOException("reindirizzamenti non seguibili")

    /**
     * Oltre questa misura (byte) la pagina non si legge più: l'articolo sta all'inizio, il resto non serve. Prima la
     * pagina si leggeva tutta in memoria, qualunque fosse la sua misura (revisione, punto 35).
     */
    const val MAX_PAGE_BYTES = 5 * 1024 * 1024

    /** Il testo della pagina, al massimo [MAX_PAGE_BYTES] (poco di più). Chiude [input]. */
    fun readPage(input: InputStream, charset: Charset): String =
        String(input.use { it.readUpTo(limit = MAX_PAGE_BYTES, bufferSize = 64 * 1024) }, charset)

    suspend fun read(url: String): ReaderArticle {
        val (finalUrl, html) = fetch(url)
        return withContext(Dispatchers.Default) { extract(finalUrl, html) }
    }

    /** Estrae l'articolo da un html già scaricato (usato anche con la pagina caricata nella WebView). */
    fun extract(url: String, html: String): ReaderArticle {
        val article = Readability4J(url, html).parse()
        val blocks = mutableListOf<ReaderBlock>()
        article.articleContent?.let { walk(it, blocks) }
        val title = article.title?.trim().orEmpty()
        // Il primo titolo uguale al titolo dell'articolo non si ripete.
        if (blocks.firstOrNull().let { it is ReaderBlock.Heading && it.text.equals(title, ignoreCase = true) }) blocks.removeAt(0)
        return ReaderArticle(
            url = url,
            title = title,
            byline = article.byline?.trim()?.ifEmpty { null },
            site = runCatching { URL(url).host.removePrefix("www.") }.getOrNull(),
            blocks = blocks.dedupe(),
        )
    }

    private fun walk(el: Element, out: MutableList<ReaderBlock>) {
        when (el.tagName().lowercase()) {
            "h1", "h2", "h3", "h4", "h5", "h6" -> el.text().clean()?.let { out += ReaderBlock.Heading(it) }
            "p", "pre" -> {
                el.select("img").forEach { img -> image(img, null)?.let { out += it } }
                el.text().clean()?.let { out += ReaderBlock.Paragraph(it) }
            }
            "blockquote" -> el.text().clean()?.let { out += ReaderBlock.Quote(it) }
            "ul", "ol" -> {
                val ordered = el.tagName().equals("ol", ignoreCase = true)
                el.children().filter { it.tagName().equals("li", ignoreCase = true) }.forEachIndexed { i, li ->
                    li.text().clean()?.let { out += ReaderBlock.Bullet(it, if (ordered) i + 1 else null) }
                }
            }
            "figure" -> {
                val caption = el.selectFirst("figcaption")?.text()?.clean()
                el.select("img").firstOrNull()?.let { img -> image(img, caption)?.let { out += it } }
            }
            "img", "picture" -> (if (el.tagName() == "img") el else el.selectFirst("img"))?.let { img -> image(img, null)?.let { out += it } }
            "script", "style", "noscript", "iframe", "form", "button", "nav", "aside", "footer" -> Unit
            else -> {
                // Contenitori (div, section, article...): testo diretto come paragrafo, poi i figli.
                val loose = el.childNodes().filterIsInstance<TextNode>().joinToString(" ") { it.text() }.clean()
                if (loose != null && loose.length > 40) out += ReaderBlock.Paragraph(loose)
                el.children().forEach { walk(it, out) }
            }
        }
    }

    private fun image(img: Element, caption: String?): ReaderBlock.Image? {
        val src = listOf("src", "data-src", "data-lazy-src", "data-original")
            .map { img.absUrl(it) }.firstOrNull { it.startsWith("https://") }
            ?: img.absUrl("srcset").substringBefore(' ').takeIf { it.startsWith("https://") }
            ?: return null
        // Pixel di tracciamento e icone minuscole non sono immagini dell'articolo.
        val w = img.attr("width").toIntOrNull()
        if (w != null && w < 80) return null
        return ReaderBlock.Image(src, caption ?: img.attr("alt").clean()?.takeIf { it.length > 3 })
    }

    private val spaces = Regex("\\s+")

    private fun String.clean(): String? = replace(spaces, " ").trim().ifEmpty { null }

    private fun List<ReaderBlock>.dedupe(): List<ReaderBlock> {
        val seen = HashSet<String>()
        return filter { b ->
            val key = when (b) {
                is ReaderBlock.Image -> "img:" + b.url
                is ReaderBlock.Paragraph -> "p:" + b.text
                else -> null
            }
            key == null || seen.add(key)
        }
    }
}
