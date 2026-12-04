package it.daybriefing.app.data.prices

import it.daybriefing.app.data.news.ArticleImages
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URI

/** Quello che si ricava dalla pagina di un prodotto. [cents] null = prezzo non trovato. */
data class ProductInfo(
    val title: String?,
    val cents: Long?,
    val currency: String?,
    val image: String?,
    /** False se la pagina dice "esaurito". */
    val available: Boolean = true,
)

/**
 * Legge nome, prezzo e immagine dalla pagina di un prodotto, senza scaricare altro. In ordine:
 * 1. Amazon: i dati del riquadro d'acquisto;
 * 2. i dati per i motori di ricerca (JSON-LD `Product` con `offers`), che hanno quasi tutti i negozi (Subito, eBay,
 *    MediaWorld, IKEA, Decathlon, Zalando...);
 * 3. le meta `product:price:amount` e il microdata `itemprop="price"`;
 * 4. AliExpress: il prezzo mostrato nella pagina (si legge dalla pagina già disegnata, vedi [PricePages]).
 */
object PriceExtractor {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun extract(html: String, url: String): ProductInfo {
        val host = runCatching { URI(url).host.orEmpty().lowercase() }.getOrDefault("")
        val ld = fromJsonLd(html)
        val price: Pair<Long, String?>? =
            (if ("amazon." in host) amazonPrice(html) else null)
                ?: (if ("ebay." in host) ebayPrice(html) else null)
                ?: ld?.let { p -> p.cents?.let { it to p.currency } }
                ?: metaPrice(html)
                ?: microdataPrice(html)
                ?: (if ("aliexpress." in host) aliexpressPrice(html) else null)
        val title = (if ("amazon." in host) amazonTitle(html) else null)
            ?: ld?.title
            ?: metaContent(html, "og:title")
            ?: TITLE_TAG.find(html)?.groupValues?.get(1)?.let(::clean)
        val image = (if ("amazon." in host) amazonImage(html) else null)
            ?: ld?.image?.let { PriceText.absolute(it, url) }
            ?: ArticleImages.fromHtml(html, url)
        return ProductInfo(
            title = title?.let(::cleanTitle)?.ifBlank { null },
            cents = price?.first,
            currency = price?.second?.let(PriceText::symbol),
            image = image,
            available = ld?.available ?: true,
        )
    }

    // ---------------- Amazon ----------------

    private fun amazonPrice(html: String): Pair<Long, String?>? {
        // Dati del riquadro d'acquisto: {"displayPrice":"89,99 €","priceAmount":89.99,"currencySymbol":"€",...}
        AMAZON_AMOUNT.find(html)?.let { m ->
            PriceText.number(m.groupValues[1], dotDecimal = true)?.let { return it to m.groupValues[2] }
        }
        // Testo per l'accessibilità del prezzo da pagare, poi il primo prezzo del blocco principale.
        AMAZON_TO_PAY.find(html)?.let { m -> PriceText.parse(m.groupValues[1])?.let { return it } }
        val core = AMAZON_CORE.find(html) ?: return null
        val after = html.substring(core.range.first, minOf(html.length, core.range.first + 20_000))
        return AMAZON_OFFSCREEN.find(after)?.let { PriceText.parse(it.groupValues[1]) }
    }

    /**
     * Prima `productTitle`, poi il contenitore `title`, senza il testo di stili e script. Prima si prendeva il primo
     * dei due nella pagina: oggi Amazon mette prima un `id="title"` con dentro un `<style>`, e il nome del prodotto
     * diventava il codice dello stile (collaudo 10.1).
     */
    private fun amazonTitle(html: String): String? =
        sequenceOf(AMAZON_PRODUCT_TITLE, AMAZON_TITLE).firstNotNullOfOrNull { re ->
            re.find(html)?.groupValues?.get(1)?.replace(STYLE_SCRIPT, " ")?.let(::clean)?.ifBlank { null }
        }

    private fun amazonImage(html: String): String? =
        AMAZON_LANDING.find(html)?.groupValues?.get(1)
            ?: AMAZON_HIRES.find(html)?.groupValues?.get(1)
            ?: AMAZON_IMAGE.find(html)?.groupValues?.get(1)

    // ---------------- eBay ----------------

    /** Il prezzo dell'inserzione ("EUR 328,63"); i dati per i motori di ricerca hanno quelli di altre inserzioni. */
    private fun ebayPrice(html: String): Pair<Long, String?>? {
        val start = EBAY_PRICE.find(html) ?: return null
        val block = html.substring(start.range.first, minOf(html.length, start.range.first + 2_000))
        return EBAY_TEXT.findAll(block)
            .firstNotNullOfOrNull { m -> m.groupValues[1].takeIf { t -> t.any(Char::isDigit) }?.let { PriceText.parse(it) } }
    }

    // ---------------- JSON-LD ----------------

    private data class LdProduct(val title: String?, val cents: Long?, val currency: String?, val image: String?, val available: Boolean?)

    private fun fromJsonLd(html: String): LdProduct? {
        val blocks = LD_JSON.findAll(html).map { it.groupValues[1].trim() }
        var fallback: LdProduct? = null
        for (b in blocks) {
            val root = runCatching { json.parseToJsonElement(b) }.getOrNull() ?: continue
            for (p in products(root)) {
                val found = product(p)
                if (found.cents != null) return found
                if (fallback == null) fallback = found
            }
        }
        return fallback
    }

    /** Tutti gli oggetti di tipo Product (anche dentro @graph, elenchi o altri oggetti). */
    private fun products(e: JsonElement): List<JsonObject> = when (e) {
        is JsonArray -> e.flatMap { products(it) }
        is JsonObject -> {
            val self = if (types(e).any { it == "Product" || it == "ProductGroup" || it == "IndividualProduct" }) listOf(e) else emptyList()
            self + e.entries.filter { it.key != "offers" }.flatMap { products(it.value) }
        }
        else -> emptyList()
    }

    private fun types(o: JsonObject): List<String> = when (val t = o["@type"]) {
        is JsonPrimitive -> listOfNotNull(t.contentOrNull?.substringAfterLast('/'))
        is JsonArray -> t.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.substringAfterLast('/') }
        else -> emptyList()
    }

    private fun product(p: JsonObject): LdProduct {
        val offers = offers(p["offers"]) + (p["hasVariant"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().flatMap { offers(it["offers"]) }
        val priced = offers.mapNotNull { o -> offerPrice(o)?.let { o to it } }
        val best = priced.firstOrNull()
        val avail = (best?.first ?: offers.firstOrNull())?.get("availability")?.let { (it as? JsonPrimitive)?.contentOrNull }
        return LdProduct(
            title = (p["name"] as? JsonPrimitive)?.contentOrNull?.let(::clean),
            cents = best?.second?.first,
            currency = best?.second?.second,
            image = image(p["image"]),
            available = avail?.let { a -> !(a.contains("OutOfStock", true) || a.contains("SoldOut", true) || a.contains("Discontinued", true)) },
        )
    }

    private fun offers(e: JsonElement?): List<JsonObject> = when (e) {
        is JsonObject -> listOf(e) + offers(e["offers"])
        is JsonArray -> e.flatMap { offers(it) }
        else -> emptyList()
    }

    private fun offerPrice(o: JsonObject): Pair<Long, String?>? {
        val spec = when (val s = o["priceSpecification"]) {
            is JsonObject -> s
            is JsonArray -> s.firstOrNull() as? JsonObject
            else -> null
        }
        val raw = listOf(o["price"], o["lowPrice"], spec?.get("price")).firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
            ?: return null
        val cents = PriceText.number(raw, dotDecimal = true) ?: return null
        if (cents <= 0) return null
        val cur = listOf(o["priceCurrency"], spec?.get("priceCurrency")).firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull }
        return cents to cur
    }

    private fun image(e: JsonElement?): String? = when (e) {
        is JsonPrimitive -> e.contentOrNull
        is JsonArray -> e.firstNotNullOfOrNull { image(it) }
        is JsonObject -> (e["url"] as? JsonPrimitive)?.contentOrNull ?: (e["contentUrl"] as? JsonPrimitive)?.contentOrNull
        else -> null
    }

    // ---------------- Meta e microdata ----------------

    private fun metaContent(html: String, key: String): String? =
        META_TAG.findAll(html).map { it.value }
            .firstOrNull { Regex("""(?:property|name|itemprop)\s*=\s*["']${Regex.escape(key)}["']""", RegexOption.IGNORE_CASE).containsMatchIn(it) }
            ?.let { META_CONTENT.find(it)?.groupValues?.get(1) }
            ?.let(::clean)?.ifBlank { null }

    private fun metaPrice(html: String): Pair<Long, String?>? {
        val amount = metaContent(html, "product:price:amount") ?: metaContent(html, "og:price:amount") ?: return null
        val cents = PriceText.number(amount, dotDecimal = true)?.takeIf { it > 0 } ?: return null
        return cents to (metaContent(html, "product:price:currency") ?: metaContent(html, "og:price:currency"))
    }

    private fun microdataPrice(html: String): Pair<Long, String?>? {
        val tag = ITEMPROP_PRICE.find(html)?.value ?: return null
        val content = ITEMPROP_CONTENT.find(tag)?.groupValues?.get(1) ?: return null
        val cents = PriceText.number(content, dotDecimal = true)?.takeIf { it > 0 } ?: return null
        val cur = ITEMPROP_CURRENCY.find(html)?.value?.let { ITEMPROP_CONTENT.find(it)?.groupValues?.get(1) }
        return cents to cur
    }

    // ---------------- AliExpress ----------------

    /** Il prezzo grande della pagina disegnata (le classi cambiano nome: si cerca la parte stabile). */
    private fun aliexpressPrice(html: String): Pair<Long, String?>? =
        ALIEXPRESS_PRICE.findAll(html).firstNotNullOfOrNull { PriceText.parse(clean(it.groupValues[1])) }

    // ---------------- Testo ----------------

    private fun clean(s: String): String =
        s.replace(TAG, " ")
            .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'")
            .replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
            .replace(SPACES, " ").trim()

    /** Toglie dal titolo il nome del negozio ("... : Amazon.it: Elettronica", "... | Acquisti Online su eBay", "... - Subito"). */
    private fun cleanTitle(t: String): String = t.replace(AMAZON_SUFFIX, "").replace(AMAZON_PREFIX, "").replace(STORE_SUFFIX, "").trim()

    // Espressioni usate a ogni lettura (anche più volte per pagina mentre si scarica): preparate una volta sola.
    private val DOT_ALL_IC = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    private val TITLE_TAG = Regex("""<title[^>]*>(.*?)</title>""", DOT_ALL_IC)
    private val AMAZON_AMOUNT = Regex(""""priceAmount"\s*:\s*([0-9]+(?:\.[0-9]+)?)\s*,\s*"currencySymbol"\s*:\s*"([^"]+)"""")
    private val AMAZON_TO_PAY = Regex("""apex-pricetopay-accessibility-label"[^>]*>\s*([^<]+?)\s*<""")
    private val AMAZON_CORE = Regex("""id="(?:corePrice_feature_div|corePriceDisplay_desktop_feature_div|corePrice_desktop|apex_desktop|apex_mobile)""")
    private val AMAZON_OFFSCREEN = Regex("""class="a-offscreen">\s*([^<]+?)\s*<""")
    private val AMAZON_PRODUCT_TITLE = Regex("""id="productTitle"[^>]*>(.*?)</span>""", RegexOption.DOT_MATCHES_ALL)
    private val AMAZON_TITLE = Regex("""id="title"[^>]*>(.*?)</(?:span|h1)>""", RegexOption.DOT_MATCHES_ALL)
    private val STYLE_SCRIPT = Regex("""<(style|script)\b[^>]*>.*?</\1>""", DOT_ALL_IC)
    private val AMAZON_LANDING = Regex(""""landingImageUrl"\s*:\s*"([^"]+)"""")
    private val AMAZON_HIRES = Regex("""data-old-hires="(https://[^"]+)"""")
    private val AMAZON_IMAGE = Regex("""id="landingImage"[^>]*src="(https://[^"]+)"""")
    private val EBAY_PRICE = Regex("""class="x-price-primary"""")
    private val EBAY_TEXT = Regex("""<span class="ux-textspans[^"]*">\s*([^<]+?)\s*</span>""")
    private val LD_JSON = Regex("""<script[^>]*type\s*=\s*["']application/ld\+json["'][^>]*>(.*?)</script>""", DOT_ALL_IC)
    private val META_TAG = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val META_CONTENT = Regex("""content\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val ITEMPROP_PRICE = Regex("""<[^>]*itemprop\s*=\s*["']price["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val ITEMPROP_CURRENCY = Regex("""<[^>]*itemprop\s*=\s*["']priceCurrency["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val ITEMPROP_CONTENT = Regex("""content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val ALIEXPRESS_PRICE = Regex(
        """class="[^"]*(?:price--currentPriceText|price-default--current|product-price-current|price__current|currentPrice|uniform-banner-box-price)[^"]*"[^>]*>(.*?)</(?:span|div)>""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val TAG = Regex("<[^>]+>")
    private val SPACES = Regex("\\s+")
    private val AMAZON_SUFFIX = Regex("""\s*[:|\-–]\s*Amazon\.[a-z.]+.*$""", RegexOption.IGNORE_CASE)
    private val AMAZON_PREFIX = Regex("""^Amazon\.[a-z.]+\s*:\s*""", RegexOption.IGNORE_CASE)
    /**
     * Nome di un negozio conosciuto ([ProductLinks.storeNames]) in fondo al titolo, dopo «|», «-» o «–». Amazon resta
     * fuori: ha le sue regole ([AMAZON_SUFFIX], [AMAZON_PREFIX]), e qui toglierebbe anche «- Amazon Basics».
     */
    private val STORE_SUFFIX = Regex(
        """\s+[|\-–]\s+[^|\-–]*\b(${ProductLinks.storeNames.filter { it != ProductLinks.AMAZON }.joinToString("|") { Regex.escape(it) }})\b[^|\-–]*$""",
        RegexOption.IGNORE_CASE,
    )
}

/** Numeri e valute scritti nei modi più diversi ("1.299,00 €", "€1,299.00", "89.99", "US $3.45"). */
object PriceText {
    private val CODES = mapOf("EUR" to "€", "USD" to "$", "GBP" to "£", "JPY" to "¥", "CNY" to "¥", "INR" to "₹")
    private val SYMBOLS = listOf("€", "£", "$", "¥", "₹", "CHF", "EUR", "USD", "GBP")
    /** Spazi (anche quelli speciali) e apostrofi usati come separatori delle migliaia. */
    private val SEPARATORS = Regex("[\\s  ']")
    private val NUMBER = Regex("""\d{1,3}(?:[., ']\d{3})+(?:[.,]\d{1,2})?|\d+(?:[.,]\d{1,2})?""")

    /** Codice ISO → simbolo dove c'è ("EUR" → "€"); il resto resta com'è ("CHF"). */
    fun symbol(code: String): String = CODES[code.trim().uppercase()] ?: code.trim().ifEmpty { "€" }

    /**
     * Da un numero scritto a centesimi. [dotDecimal]: il punto da solo è il separatore dei decimali (dati per le macchine,
     * "1299.00"); altrimenti con 3 cifre dopo è quello delle migliaia (testo italiano, "1.299").
     */
    fun number(raw: String, dotDecimal: Boolean): Long? {
        val s = raw.trim().replace(SEPARATORS, "")
        if (s.isEmpty() || !s.any { it.isDigit() } || !s.all { it.isDigit() || it == '.' || it == ',' }) return null
        val lastDot = s.lastIndexOf('.')
        val lastComma = s.lastIndexOf(',')
        val decimalSep: Char? = when {
            lastDot >= 0 && lastComma >= 0 -> if (lastDot > lastComma) '.' else ','
            // Solo virgole: decimali se una sola con 1-2 cifre dopo ("12,50"), altrimenti migliaia ("1,299").
            lastComma >= 0 -> if (s.count { it == ',' } == 1 && s.length - lastComma - 1 in 1..2) ',' else null
            // Solo punti: decimali se uno solo e (dati per le macchine oppure 1-2 cifre dopo), altrimenti migliaia ("1.299").
            lastDot >= 0 -> if (s.count { it == '.' } == 1 && (dotDecimal || s.length - lastDot - 1 in 1..2)) '.' else null
            else -> null
        }
        val (intPart, decPart) = if (decimalSep != null) {
            val i = s.lastIndexOf(decimalSep)
            s.substring(0, i).filter { it.isDigit() } to s.substring(i + 1).filter { it.isDigit() }
        } else {
            s.filter { it.isDigit() } to ""
        }
        val whole = intPart.ifEmpty { "0" }.toLongOrNull() ?: return null
        val frac = (decPart + "00").take(2).toLongOrNull() ?: 0
        // Arrotondamento se ci sono più di 2 decimali (es. "12.345" con il punto decimale).
        val extra = decPart.getOrNull(2)?.digitToIntOrNull() ?: 0
        return whole * 100 + frac + if (extra >= 5) 1 else 0
    }

    /** Prezzo in un testo per le persone: numero + simbolo (prima o dopo). Null se manca il numero. */
    fun parse(text: String): Pair<Long, String?>? {
        val t = text.replace(' ', ' ').replace(' ', ' ')
        val num = NUMBER.find(t) ?: return null
        val cents = number(num.value, dotDecimal = false)?.takeIf { it > 0 } ?: return null
        val sym = SYMBOLS.firstOrNull { t.contains(it, ignoreCase = it.length > 1) }
        return cents to sym
    }

    fun absolute(u: String, base: String): String? = runCatching {
        val r = URI(base).resolve(u.trim()).toString()
        if (r.startsWith("http://")) "https://" + r.removePrefix("http://") else r
    }.getOrNull()?.takeIf { it.startsWith("https://") }
}
