package it.daybriefing.app.money

import it.daybriefing.app.data.prices.PriceExtractor
import it.daybriefing.app.data.prices.PriceFrequency
import it.daybriefing.app.data.prices.PricePlan
import it.daybriefing.app.data.prices.PriceRules
import it.daybriefing.app.data.prices.PriceText
import it.daybriefing.app.data.prices.ProductLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceTrackingTest {

    @Test
    fun numbersWrittenInManyWays() {
        assertEquals(129900L, PriceText.number("1.299,00", dotDecimal = false))
        assertEquals(129900L, PriceText.number("1,299.00", dotDecimal = true))
        assertEquals(8999L, PriceText.number("89.99", dotDecimal = true))
        assertEquals(8999L, PriceText.number("89,99", dotDecimal = false))
        assertEquals(95000L, PriceText.number("950", dotDecimal = true))
        assertEquals(129900L, PriceText.number("1.299", dotDecimal = false))
        assertEquals(129900L, PriceText.number("1 299,00", dotDecimal = false))
        assertNull(PriceText.number("gratis", dotDecimal = false))
        assertEquals(8999L to "€", PriceText.parse("89,99 €"))
        assertEquals(345L to "$", PriceText.parse("US $3.45"))
        assertEquals(129900L to "€", PriceText.parse("€ 1.299,00"))
        assertEquals("€", PriceText.symbol("EUR"))
        assertEquals("CHF", PriceText.symbol("CHF"))
    }

    @Test
    fun amazonBuyBox() {
        val html = """<html><head><title>Amazon.it : Echo Dot</title></head><body>
            <span id="productTitle" class="a-size-large">  Echo Dot (5ª generazione) | Altoparlante  </span>
            <div class="twister-plus-buying-options-price-data">{"mobile_buybox_group_1":[{"displayPrice":"64,99 €","priceAmount":64.99,"currencySymbol":"€","integerValue":"64"}]}</div>
            <script type="a-state">{"landingImageUrl":"https://m.media-amazon.com/images/I/61.jpg"}</script>
            <span class="a-price"><span class="a-offscreen">12,00€</span></span></body></html>"""
        val p = PriceExtractor.extract(html, "https://www.amazon.it/dp/B09B8X9RGM")
        assertEquals(6499L, p.cents)
        assertEquals("€", p.currency)
        assertEquals("Echo Dot (5ª generazione) | Altoparlante", p.title)
        assertEquals("https://m.media-amazon.com/images/I/61.jpg", p.image)
    }

    /**
     * Pagina di Amazon di oggi (collaudo 10.1): prima del titolo c'è un contenitore `id="title"` con dentro uno stile,
     * e il nome salvato era «.atfRedesignV2 .collapsed #expandTitleToggle {…}».
     */
    @Test
    fun amazonTitleSkipsStyleBlockBeforeProductTitle() {
        val html = """<html><head><title>Harry Potter e la pietra filosofale : Amazon.it: Libri</title></head><body>
            <div id="title_feature_div"><div id="title" class="a-section"><style>
            .atfRedesignV2 .collapsed #expandTitleToggle { background-image: url("https://m.media-amazon.com/images/x.png"); }
            </style><h1 id="title" class="a-size-large"><span id="productTitle" class="a-size-extra-large">
            Harry Potter e la pietra filosofale </span><span id="productSubtitle">Copertina flessibile</span></h1></div></div>
            <div class="twister-plus-buying-options-price-data">{"displayPrice":"12,35 €","priceAmount":12.35,"currencySymbol":"€"}</div>
            </body></html>"""
        val p = PriceExtractor.extract(html, "https://www.amazon.it/dp/8831020781")
        assertEquals("Harry Potter e la pietra filosofale", p.title)
        assertEquals(1235L, p.cents)
        // Pagina senza `productTitle`: si usa ancora il contenitore `title`, senza il testo di uno stile.
        val old = """<h1 id="title"><style>.x { color: red; }</style>Lampada da tavolo</h1>"""
        assertEquals("Lampada da tavolo", PriceExtractor.extract(old, "https://www.amazon.it/dp/B000").title)
    }

    @Test
    fun jsonLdProductLikeSubito() {
        val html = """<html><head><meta property="og:title" content="Bici da corsa - Subito"><script type="application/ld+json">
            {"@context":"https://schema.org","@type":"Product","name":"Bici da corsa Bianchi","image":["https://img.subito.it/1.jpg"],
             "offers":{"@type":"Offer","priceCurrency":"EUR","price":950,"availability":"https://schema.org/InStock"}}
            </script></head><body></body></html>"""
        val p = PriceExtractor.extract(html, "https://www.subito.it/biciclette/bici-123.htm")
        assertEquals(95000L, p.cents)
        assertEquals("€", p.currency)
        assertEquals("Bici da corsa Bianchi", p.title)
        assertEquals("https://img.subito.it/1.jpg", p.image)
        assertTrue(p.available)
    }

    @Test
    fun jsonLdInGraphWithAggregateOfferAndOutOfStock() {
        val html = """<script type="application/ld+json">{"@graph":[{"@type":"WebPage","name":"x"},
            {"@type":["Product"],"name":"Lampada","offers":[{"@type":"AggregateOffer","lowPrice":"19.90","priceCurrency":"EUR","availability":"http://schema.org/OutOfStock"}]}]}</script>"""
        val p = PriceExtractor.extract(html, "https://www.negozio.it/lampada")
        assertEquals(1990L, p.cents)
        assertFalse(p.available)
    }

    @Test
    fun metaAndMicrodata() {
        val meta = """<meta property="product:price:amount" content="49.90"><meta property="product:price:currency" content="EUR"><meta property="og:title" content="Zaino">"""
        assertEquals(4990L, PriceExtractor.extract(meta, "https://x.it/p").cents)
        val micro = """<span itemprop="price" content="1299.00">1.299,00 €</span><meta itemprop="priceCurrency" content="EUR">"""
        val p = PriceExtractor.extract(micro, "https://www.ebay.it/itm/123")
        assertEquals(129900L, p.cents)
        assertEquals("€", p.currency)
    }

    @Test
    fun ebayListingPriceNotOtherOffers() {
        val html = """<html><head><title>LEGO TECHNIC: Carro attrezzi (42070) | Acquisti Online su eBay</title>
            <script type="application/ld+json">{"@type":"WebPage","mainEntity":{"offers":{"itemOffered":[{"@type":"Product","name":"LEGO","offers":[null,{"@type":"Offer","price":"182.57","priceCurrency":"EUR"}]}]}}}</script></head>
            <body><span class="ux-textspans ux-textspans--SECONDARY">Circa</span><div class="x-price-primary" data-testid="x-price-primary"><span class="x-price-primary__price"><span class="ux-textspans">EUR 328,63</span></span></div></body></html>"""
        val p = PriceExtractor.extract(html, "https://www.ebay.it/itm/397828489929")
        assertEquals(32863L, p.cents)
        assertEquals("€", p.currency)
        assertEquals("LEGO TECHNIC: Carro attrezzi (42070)", p.title)
    }

    @Test
    fun aliexpressRenderedPage() {
        val html = """<div class="price--current--I3Zeidd product-price"><span class="price--currentPriceText--V8_y_b5 pdp-comp-price-current">3,45€</span></div>"""
        assertEquals(345L, PriceExtractor.extract(html, "https://it.aliexpress.com/item/100500.html").cents)
    }

    @Test
    fun noPriceOnAPageWithoutOne() {
        assertNull(PriceExtractor.extract("<html><head><title>Cerca</title></head></html>", "https://www.amazon.it/s?k=x").cents)
    }

    @Test
    fun linksFromSharedText() {
        assertEquals("https://amzn.eu/d/abc1234", ProductLinks.find("Guarda questo prodotto su Amazon: Echo Dot https://amzn.eu/d/abc1234"))
        assertEquals(
            "https://www.amazon.it/dp/B09B8X9RGM",
            ProductLinks.normalize("https://www.amazon.it/Echo-Dot/dp/B09B8X9RGM/ref=sr_1_1?crid=X&keywords=echo"),
        )
        assertEquals(
            "https://a.aliexpress.com/_EJk89k2",
            ProductLinks.cleanInput("Ho appena trovato questo articolo su AliExpress: \nMonitor In-Ear CrinEar Reference\nhttps://a.aliexpress.com/_EJk89k2"),
        )
        assertEquals("https://x.it/a.", ProductLinks.cleanInput("https://x.it/a."))
        assertEquals("cuffie bluetooth", ProductLinks.cleanInput("cuffie bluetooth"))
        assertTrue(ProductLinks.blocked("https://a.aliexpress.com/_EJk89k2"))
        assertTrue(ProductLinks.blocked("https://it.aliexpress.com/item/1005012155897151.html"))
        assertTrue(ProductLinks.blocked("https://aliexpress.com/item/1.html"))
        assertFalse(ProductLinks.blocked("https://www.amazon.it/dp/B09B8X9RGM"))
        assertEquals("Amazon", ProductLinks.store("https://www.amazon.it/dp/B09B8X9RGM"))
        assertEquals("AliExpress", ProductLinks.store("https://it.aliexpress.com/item/1.html"))
        assertEquals("eBay", ProductLinks.store("https://www.ebay.it/itm/1"))
        assertEquals("negozio.it", ProductLinks.store("https://www.negozio.it/p/1"))
    }

    @Test
    fun priorityPlan() {
        val items = (1L..7L).map { PricePlan.Entry(id = it, createdAt = it * 1000, priority = it == 2L || it == 4L || it == 6L) }
        // Senza limiti (dal 02/12/2026): tutti quelli scelti, anche oltre il quinto; con "Massima frequenza" tutti.
        assertEquals(setOf(2L, 4L, 6L), PricePlan.fastIds(items, allFast = false))
        assertEquals((1L..7L).toSet(), PricePlan.fastIds(items, allFast = true))
        assertTrue(PricePlan.fastIds(items.map { it.copy(priority = false) }, allFast = false).isEmpty())
    }

    @Test
    fun checkIntervals() {
        val min = 60_000L
        // Prioritari: ogni 5 o 10 minuti, come scelto (uguale con Wi-Fi e dati mobili).
        assertEquals(5 * min, PricePlan.interval(fast = true, fastMinutes = 5, frequency = PriceFrequency.NORMAL))
        assertEquals(10 * min, PricePlan.interval(fast = true, fastMinutes = 10, frequency = PriceFrequency.OFTEN))
        assertEquals(120 * min, PricePlan.interval(fast = false, fastMinutes = 5, frequency = PriceFrequency.OFTEN))
        assertEquals(480 * min, PricePlan.interval(fast = false, fastMinutes = 5, frequency = PriceFrequency.NORMAL))
        // Android non è puntuale: un prioritario da 10 minuti controllato 7 minuti fa tocca già (anticipo ammesso).
        assertTrue(PricePlan.due(lastAttempt = 0, interval = 10 * min, now = 7 * min))
        assertFalse(PricePlan.due(lastAttempt = 0, interval = 10 * min, now = 6 * min))
        // Stima dei dati: 1 prodotto ogni 10 minuti = 144 controlli da mezzo MB.
        assertEquals(72, PricePlan.megabytesPerDay(count = 1, minutes = 10))
        assertEquals(144, PricePlan.megabytesPerDay(count = 1, minutes = 5))
        assertFalse(PricePlan.due(lastAttempt = 0, interval = 480 * min, now = 400 * min))
        assertTrue(PricePlan.due(lastAttempt = null, interval = 480 * min, now = 1))
        assertEquals(15L, PricePlan.workerMinutes(anyFast = true, frequency = PriceFrequency.NORMAL))
        assertEquals(120L, PricePlan.workerMinutes(anyFast = false, frequency = PriceFrequency.OFTEN))
        assertEquals(480L, PricePlan.workerMinutes(anyFast = false, frequency = PriceFrequency.NORMAL))
    }

    @Test
    fun mostOverdueAreCheckedFirst() {
        // Android ferma il controllo in background dopo circa 10 minuti: chi è più in ritardo sul suo turno va per primo,
        // così gli ultimi dell'elenco non restano sempre fuori (prima: ordine fisso di creazione). Mai provati: subito.
        val dueAt = mapOf(1L to 300L, 2L to null, 3L to 100L, 4L to 200L)
        assertEquals(listOf(2L, 3L, 4L, 1L), PricePlan.mostOverdueFirst(dueAt.keys.toList()) { dueAt[it] })
        // Un prioritario (ogni 10 minuti) controllato 25 minuti fa è più in ritardo di un normale (ogni 8 ore) controllato
        // 8 ore e 5 minuti fa: va prima, anche se il suo ultimo controllo è più recente.
        val min = 60_000L
        val now = 1_000 * min
        val fast = now - 25 * min + 10 * min
        val normal = now - (8 * 60 + 5) * min + 480 * min
        assertEquals(listOf("prioritario", "normale"), PricePlan.mostOverdueFirst(listOf("normale", "prioritario")) { if (it == "normale") normal else fast })
        // A parità resta l'ordine di prima.
        assertEquals(listOf(5L, 6L), PricePlan.mostOverdueFirst(listOf(5L, 6L)) { 0L })
    }

    @Test
    fun whenToNotify() {
        // Senza soglia: a ogni ribasso.
        assertTrue(PriceRules.shouldNotify(previous = 1000, now = 900, target = null, lastNotified = null))
        assertFalse(PriceRules.shouldNotify(previous = 900, now = 900, target = null, lastNotified = 900))
        assertFalse(PriceRules.shouldNotify(previous = null, now = 900, target = null, lastNotified = null))
        // Con soglia: quando arriva sotto, poi solo se scende ancora.
        assertFalse(PriceRules.shouldNotify(previous = 1000, now = 950, target = 900, lastNotified = null))
        assertTrue(PriceRules.shouldNotify(previous = 950, now = 899, target = 900, lastNotified = null))
        assertFalse(PriceRules.shouldNotify(previous = 899, now = 899, target = 900, lastNotified = 899))
        assertTrue(PriceRules.shouldNotify(previous = 899, now = 850, target = 900, lastNotified = 899))
        // Risale sopra la soglia: la prossima volta che scende si avvisa di nuovo.
        assertNull(PriceRules.nextNotified(now = 1000, target = 900, notified = false, lastNotified = 850))
        assertEquals(850L, PriceRules.nextNotified(now = 870, target = 900, notified = false, lastNotified = 850))
    }
}
