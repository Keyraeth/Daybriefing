package it.daybriefing.app.data.prices

import android.content.Context
import android.util.Log
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.data.fetchPage
import it.daybriefing.app.data.findWebLink
import it.daybriefing.app.data.web.HeadlessPage
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.net.URI

/** Indirizzi dei prodotti: trovarli in un testo condiviso, ripulirli, dare il nome al negozio. */
object ProductLinks {
    /** Il primo indirizzo web nel testo (l'app del negozio condivide "Guarda questo prodotto: … https://…"). */
    fun find(text: String): String? = findWebLink(text)

    /**
     * Testo per il campo "Segui un prezzo": se è una frase con dentro un link (es. "Ho appena trovato questo articolo
     * su AliExpress: … https://…") resta solo il link; un link scritto a mano (senza spazi) si lascia com'è.
     */
    fun cleanInput(text: String): String =
        if (text.trim().any { it.isWhitespace() }) find(text) ?: text else text

    /** Amazon: solo `/dp/CODICE` (stesso prodotto = stesso indirizzo, senza i parametri di tracciamento). */
    fun normalize(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        val host = uri.host?.lowercase() ?: return url
        if ("amazon." in host) {
            Regex("""/(?:dp|gp/product|gp/aw/d|d)/([A-Z0-9]{10})""").find(uri.path.orEmpty())?.let { m ->
                return "https://$host/dp/${m.groupValues[1]}"
            }
        }
        return url
    }

    /** Nome del negozio da mostrare ("Amazon", "eBay", "Subito"...), altrimenti il dominio. */
    fun store(url: String): String {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull().orEmpty().removePrefix("www.").removePrefix("m.")
        return KNOWN.entries.firstOrNull { (k, _) -> host == k || host.startsWith("$k.") || host.contains(".$k.") }?.value ?: host
    }

    /**
     * Negozi che bloccano la lettura dei prezzi dal telefono: AliExpress chiede di dimostrare di non essere un robot
     * (provato il 13 e il 15/11/2026). Non si aggira e l'affiliazione AliExpress non si userà: si avvisa subito.
     */
    fun blocked(url: String): Boolean = store(url) == ALIEXPRESS

    /** Negozi trattati a parte: Amazon ha regole sue (`PriceExtractor`), AliExpress è bloccato ([blocked]). */
    const val AMAZON = "Amazon"
    const val ALIEXPRESS = "AliExpress"

    /**
     * Nomi dei negozi conosciuti. Servono anche a `PriceExtractor`, che li toglie dalla fine del titolo di un prodotto:
     * un negozio nuovo si aggiunge solo qui (capitolo 4 del consolidamento: prima l'elenco era scritto due volte).
     */
    internal val storeNames: Collection<String> get() = KNOWN.values

    private val KNOWN = linkedMapOf(
        "amazon" to AMAZON, "ebay" to "eBay", "subito" to "Subito", "aliexpress" to ALIEXPRESS,
        "mediaworld" to "MediaWorld", "decathlon" to "Decathlon", "zalando" to "Zalando", "ikea" to "IKEA",
    )
}

/** Risultato della lettura di una pagina: indirizzo finale (dopo i reindirizzamenti) e quello che si è trovato. */
data class PageRead(val url: String, val info: ProductInfo)

/**
 * Scarica la pagina di un prodotto e ne legge il prezzo, dal telefono.
 * Prima con una richiesta semplice (veloce, pochi dati); se il negozio la rifiuta o il prezzo arriva dopo (pagine fatte
 * con JavaScript), si apre la pagina in un browser invisibile (WebView, senza immagini, con i
 * tracciatori e la pubblicità bloccati) e la si legge una volta disegnata.
 */
object PricePages {
    private const val TAG = "DbPrices"

    suspend fun read(context: Context, url: String): PageRead? {
        val http = runCatching { fetchUntilPrice(url) }.onFailure { Log.i(TAG, "http ${it.message}") }.getOrNull()
        // Lettura annullata (l'utente ha chiuso "Segui un prezzo"): non si apre il browser invisibile.
        currentCoroutineContext().ensureActive()
        val finalUrl = http?.url ?: url
        val fromHttp = http?.info
        if (fromHttp?.cents != null) return PageRead(ProductLinks.normalize(finalUrl), fromHttp)
        val web = if (!HeadlessPage.usable(context)) null else runLogged("Pagina del negozio non letta") {
            HeadlessPage.poll(context, finalUrl, HeadlessPage.OUTER_HTML, { html, u -> PageRead(u, PriceExtractor.extract(html, u)) }) { it.info.cents != null }?.second
        }.getOrNull()
        currentCoroutineContext().ensureActive()
        if (web != null) return PageRead(ProductLinks.normalize(web.url), web.info.copy(title = web.info.title ?: fromHttp?.title, image = web.info.image ?: fromHttp?.image))
        return fromHttp?.let { PageRead(ProductLinks.normalize(finalUrl), it) }
    }

    /**
     * Scarica la pagina un pezzo alla volta e smette appena il prezzo c'è (su Amazon è a circa un terzo della pagina,
     * negli altri negozi spesso all'inizio): molti meno dati a ogni controllo. Segue i reindirizzamenti.
     */
    private suspend fun fetchUntilPrice(url: String): PageRead? = fetchPage(url) { c, current, charset ->
        val html = StringBuilder()
        val buf = CharArray(16 * 1024)
        var nextCheck = 96 * 1024
        c.inputStream.reader(charset).use { r ->
            while (html.length < MAX_PAGE) {
                ensureActive()
                val n = r.read(buf)
                if (n < 0) break
                html.append(buf, 0, n)
                if (html.length >= nextCheck) {
                    val info = PriceExtractor.extract(html.toString(), current)
                    if (info.cents != null) return@fetchPage PageRead(current, info)
                    nextCheck += 128 * 1024
                }
            }
        }
        PageRead(current, PriceExtractor.extract(html.toString(), current))
    }

    /** Oltre questa misura (caratteri) una pagina non si legge più: il prezzo, se c'è, è già passato. */
    private const val MAX_PAGE = 4_000_000
}
