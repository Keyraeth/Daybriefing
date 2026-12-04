package it.daybriefing.app.data.parcels

import it.daybriefing.app.data.WEB_LINK
import it.daybriefing.app.data.findWebLink
import java.net.URI
import java.net.URLEncoder

/**
 * Un corriere: nome, pagina di tracciamento (con il numero dentro l'indirizzo) e forma dei suoi numeri.
 * [id] è salvato nel database e nei backup: mai rinominarlo.
 */
class Carrier(
    val id: String,
    val name: String,
    /** Paesi in cui lavora di più (per l'ordine delle proposte); vuoto = in tutto il mondo. */
    val countries: Set<String> = emptySet(),
    /** Numeri che usa solo questo corriere. */
    val own: List<Regex> = emptyList(),
    /** Numeri possibili ma usati anche da altri (es. solo cifre di una certa lunghezza). */
    val maybe: List<Regex> = emptyList(),
    /** Poste nazionali di questi paesi: per il formato internazionale "RR123456785IT". */
    val postOf: Set<String> = emptySet(),
    /** Siti del corriere (per riconoscerlo da un link). */
    val hosts: List<String> = emptyList(),
    /** Date scritte mese/giorno (Stati Uniti). */
    val monthFirst: Boolean = false,
    private val page: (number: String, country: String) -> String,
) {
    /** Pagina di tracciamento del numero; [country] = paese dell'utente (lingua e sito locale, dove c'è). */
    fun url(number: String, country: String): String = page(URLEncoder.encode(number, "UTF-8"), country)
}

/** Numero o link trovato in un testo (condiviso o incollato). */
data class FoundParcel(val number: String, val carriers: List<Carrier>, val link: String?)

/**
 * Catalogo dei corrieri e riconoscimento dei numeri di spedizione. Le poste di quasi tutto il mondo usano lo stesso
 * formato (UPU S10: 2 lettere, 8 cifre, cifra di controllo, sigla del paese di partenza); gli altri corrieri si
 * riconoscono dalla forma del numero. Quando più corrieri sono possibili si propongono prima quelli del paese
 * dell'utente: la scelta finale resta all'utente. Logica pura, provata nei test.
 */
object Carriers {
    /** Corriere Amazon: senza stato leggibile per gli ordini consegnati da Amazon (note e «Apri i miei ordini»). */
    const val AMAZON = "amazon"

    /** Corriere delle spedizioni AliExpress: lettura diretta dei suoi dati ([CainiaoTracking]). */
    const val CAINIAO = "cainiao"

    private fun r(p: String) = Regex(p)

    private val lang = mapOf("IT" to "it", "DE" to "de", "AT" to "de", "CH" to "de", "FR" to "fr", "ES" to "es", "PT" to "pt", "NL" to "nl", "PL" to "pl")

    /**
     * Negozi Amazon in Europa: sigla dei numeri «sigla + 10 cifre» → dominio del negozio. «UK» (non «GB») come nella
     * documentazione di Amazon Shipping; l'Austria compra su amazon.de. Sta prima di [all], che la usa mentre nasce.
     */
    private val AMAZON_EU = mapOf(
        "IT" to "it", "DE" to "de", "FR" to "fr", "ES" to "es", "UK" to "co.uk", "NL" to "nl",
        "BE" to "com.be", "PL" to "pl", "SE" to "se", "AT" to "de", "IE" to "ie",
    )

    val all: List<Carrier> = listOf(
        // ---- Italia ----
        Carrier("poste_it", "Poste Italiane", setOf("IT"), maybe = listOf(r("""\d{12,13}"""), r("""[0-9A-Z]{2}\d{9}[0-9A-Z]{2,3}""")), postOf = setOf("IT"), hosts = listOf("poste.it")) { n, _ ->
            "https://www.poste.it/cerca/index.html#/risultati-spedizioni/$n"
        },
        // Solo 12 cifre: la pagina legge solo i numeri di spedizione (prima da 11 a 19, e i numeri AliExpress di 18 cifre
        // partivano da BRT invece che da Cainiao, 18/11/2026).
        Carrier("brt", "BRT", setOf("IT"), maybe = listOf(r("""\d{12}""")), hosts = listOf("brt.it")) { n, _ ->
            "https://vas.brt.it/vas/sped_det_show.hsm?referer=sped_numspe_par.htm&Nspediz=$n"
        },
        Carrier("sda", "SDA", setOf("IT"), maybe = listOf(r("""\d{13}"""), r("""[A-Z]{2}\d{11}""")), hosts = listOf("sda.it")) { n, _ ->
            "https://www.sda.it/wps/portal/Servizi_online/dettaglio-spedizione?locale=it&tracing.letteraVettura=$n"
        },
        Carrier(
            "gls", "GLS", setOf("IT", "DE", "AT", "BE", "DK", "ES", "FR", "NL", "PT", "PL", "CZ", "HU", "SI", "HR"),
            maybe = listOf(r("""\d{11,12}"""), r("""(?=[A-Z0-9]*\d)(?=[A-Z0-9]*[A-Z])[A-Z0-9]{8}""")), hosts = listOf("gls-group.com", "gls-italy.com", "gls-group.eu"),
        ) { n, c ->
            if (c == "IT") "https://gls-group.com/IT/it/servizi-online/ricerca-spedizioni/?match=$n"
            else "https://gls-group.com/EU/en/parcel-tracking/?match=$n"
        },
        // Yodel nel Regno Unito ora è InPost (i suoi link portano a inpost.co.uk, verificato il 24/11/2026).
        Carrier("inpost", "InPost", setOf("IT", "PL", "GB", "FR", "ES", "PT"), maybe = listOf(r("""\d{24}""")), hosts = listOf("inpost.it", "inpost.pl", "inpost.co.uk", "inpost.eu", "yodel.co.uk")) { n, c ->
            when (c) {
                "IT" -> "https://inpost.it/trova-il-tuo-pacco?number=$n"
                "GB" -> "https://inpost.co.uk/tracking/result?parcel_code=$n"
                else -> "https://inpost.pl/sledzenie-przesylek?number=$n"
            }
        },
        // ---- In tutto il mondo ----
        // Sigla del paese + 10 cifre: «IT» visto su un pacco vero dell'utente, «UK» nella documentazione di Amazon
        // Shipping, «DE» in più siti; gli altri paesi europei di Amazon per la stessa regola (scelte dell'utente del
        // 24/11/2026). Solo «possibile» (da un testo condiviso non si propone da solo). Per gli ordini consegnati da
        // Amazon la pagina pubblica non trova il pacco: lo stato è solo in «I miei ordini» ([amazonOrders]).
        Carrier(AMAZON, "Amazon", own = listOf(r("""TB[ACM]\d{9,12}""")), maybe = listOf(r("""(${AMAZON_EU.keys.joinToString("|")})\d{10}""")), hosts = listOf("track.amazon.")) { n, c ->
            "https://track.amazon.${amazonTld(c)}/tracking/$n"
        },
        Carrier("ups", "UPS", own = listOf(r("""1Z[0-9A-Z]{16}""")), maybe = listOf(r("""T\d{10}""")), hosts = listOf("ups.com")) { n, c ->
            "https://www.ups.com/track?loc=${lang[c] ?: "en"}_${c.ifEmpty { "US" }}&tracknum=$n"
        },
        Carrier("fedex", "FedEx", own = listOf(r("""96\d{20}""")), maybe = listOf(r("""\d{12}"""), r("""\d{15}"""), r("""\d{20}""")), hosts = listOf("fedex.com")) { n, _ ->
            "https://www.fedex.com/fedextrack/?trknbr=$n"
        },
        Carrier(
            "dhl", "DHL",
            own = listOf(r("""JJD\d{8,}"""), r("""JVGL\d{8,}"""), r("""00340\d{15}"""), r("""GM\d{16,22}""")),
            maybe = listOf(r("""\d{10}"""), r("""\d{12}"""), r("""\d{20}""")), postOf = setOf("DE"), hosts = listOf("dhl.com", "dhl.de", "dhl.it"),
        ) { n, c ->
            if (c == "DE") "https://www.dhl.de/de/privatkunden/pakete-empfangen/verfolgen.html?piececode=$n"
            else "https://www.dhl.com/global-en/home/tracking.html?tracking-id=$n&submit=1"
        },
        Carrier("tnt", "TNT", own = listOf(r("""GE\d{9}WW""")), maybe = listOf(r("""\d{9}""")), hosts = listOf("tnt.com", "tnt.it")) { n, _ ->
            "https://www.tnt.com/express/en_gb/site/shipping-tools/tracking.html?searchType=con&cons=$n"
        },
        Carrier("dpd", "DPD", setOf("DE", "AT", "BE", "NL", "PL", "FR", "GB", "IE", "CZ", "PT", "CH"), maybe = listOf(r("""\d{14}""")), hosts = listOf("dpd.de", "dpd.com", "dpd.co.uk", "dpd.fr")) { n, c ->
            val l = lang[c] ?: "en"
            "https://tracking.dpd.de/status/${l}_${if (l == "en") "US" else c}/parcel/$n"
        },
        Carrier(CAINIAO, "Cainiao · AliExpress", own = listOf(r("""LP\d{14,}"""), r("""CNAQV\d+"""), r("""ALS\d{10,}""")), maybe = listOf(r("""\d{14,22}""")), postOf = setOf("CN"), hosts = listOf("cainiao.com")) { n, _ ->
            "https://global.cainiao.com/newDetail.htm?mailNoList=$n"
        },
        Carrier("yunexpress", "YunExpress", own = listOf(r("""YT\d{16}""")), hosts = listOf("yuntrack.com")) { n, _ ->
            "https://www.yuntrack.com/parcelTracking?id=$n"
        },
        // Spedizioni dalla Cina dei negozi online (aggiunti il 24/11/2026, «Più corrieri»; pagine aperte nella ricerca
        // del 24/11/2026, forme dei numeri non verificate su pacchi veri: per questo quasi tutti senza riconoscimento).
        Carrier("4px", "4PX", own = listOf(r("""4PX\d{10,}CN""")), hosts = listOf("4px.com")) { n, _ ->
            "https://track.4px.com/#/result/0/$n"
        },
        Carrier("yanwen", "Yanwen", hosts = listOf("yw56.com.cn")) { n, _ ->
            "https://track.yw56.com.cn/en/querydel?nums=$n"
        },
        Carrier("sunyou", "Sunyou", hosts = listOf("sypost.net")) { n, _ ->
            "https://www.sypost.net/search?orderNo=$n"
        },
        Carrier("spring_gds", "Spring GDS", hosts = listOf("mailingtechnology.com", "spring-gds.com")) { n, _ ->
            "https://mailingtechnology.com/tracking/?tn=$n"
        },
        // ---- Europa ----
        Carrier("hermes", "Hermes", setOf("DE"), maybe = listOf(r("""\d{14}"""), r("""H\d{19}""")), hosts = listOf("myhermes.de")) { n, _ ->
            "https://www.myhermes.de/empfangen/sendungsverfolgung/sendungsinformation#$n"
        },
        Carrier("evri", "Evri", setOf("GB"), own = listOf(r("""H[0-9A-Z]{15}""")), maybe = listOf(r("""\d{16}""")), hosts = listOf("evri.com")) { n, _ ->
            "https://www.evri.com/track/parcel/$n/details"
        },
        Carrier("royal_mail", "Royal Mail", setOf("GB"), postOf = setOf("GB"), hosts = listOf("royalmail.com")) { n, _ ->
            "https://www.royalmail.com/track-your-item#/tracking-results/$n"
        },
        Carrier("laposte", "La Poste · Colissimo", setOf("FR"), own = listOf(r("""\d[A-Z]\d{11}""")), postOf = setOf("FR"), hosts = listOf("laposte.fr", "colissimo.fr", "chronopost.fr")) { n, _ ->
            "https://www.laposte.fr/outils/suivre-vos-envois?code=$n"
        },
        Carrier("correos", "Correos", setOf("ES"), own = listOf(r("""PQ[A-Z0-9]{14,22}""")), postOf = setOf("ES"), hosts = listOf("correos.es")) { n, _ ->
            "https://www.correos.es/es/es/herramientas/localizador/envios/detalle?tracking-number=$n"
        },
        Carrier("ctt", "CTT", setOf("PT"), postOf = setOf("PT"), hosts = listOf("ctt.pt")) { n, _ ->
            "https://appserver.ctt.pt/CustomerArea/PublicArea_Detail?ObjectCodeInput=$n&SearchInput=$n"
        },
        Carrier("postnl", "PostNL", setOf("NL"), own = listOf(r("""3S[A-Z0-9]{11,13}""")), postOf = setOf("NL"), hosts = listOf("postnl.nl", "postnl.com")) { n, _ ->
            "https://jouw.postnl.nl/track-and-trace/$n-NL"
        },
        Carrier("bpost", "bpost", setOf("BE"), postOf = setOf("BE"), hosts = listOf("bpost.be", "bpost.cloud")) { n, _ ->
            "https://track.bpost.cloud/btr/web/#/search?itemCode=$n&lang=en"
        },
        Carrier("swiss_post", "Posta Svizzera", setOf("CH"), own = listOf(r("""99\d{16}""")), postOf = setOf("CH"), hosts = listOf("post.ch")) { n, _ ->
            "https://service.post.ch/ekp-web/ui/entry/search/$n"
        },
        Carrier("austrian_post", "Österreichische Post", setOf("AT"), postOf = setOf("AT"), hosts = listOf("post.at")) { n, _ ->
            "https://www.post.at/s/sendungssuche?snr=$n"
        },
        Carrier("postnord", "PostNord", setOf("SE", "DK"), postOf = setOf("SE", "DK"), hosts = listOf("postnord.com", "postnord.se", "postnord.dk")) { n, c ->
            "https://tracking.postnord.com/${if (c == "DK") "dk" else "se"}/?id=$n"
        },
        Carrier("posti", "Posti", setOf("FI"), postOf = setOf("FI"), hosts = listOf("posti.fi")) { n, _ ->
            "https://www.posti.fi/en/tracking#/lahetys/$n"
        },
        Carrier("posten", "Posten · Bring", setOf("NO"), postOf = setOf("NO"), hosts = listOf("posten.no", "bring.no")) { n, _ ->
            "https://sporing.posten.no/sporing/$n"
        },
        Carrier("poczta_polska", "Poczta Polska", setOf("PL"), postOf = setOf("PL"), hosts = listOf("poczta-polska.pl")) { n, _ ->
            "https://emonitoring.poczta-polska.pl/?numer=$n"
        },
        Carrier("ceska_posta", "Česká pošta", setOf("CZ"), postOf = setOf("CZ"), hosts = listOf("postaonline.cz", "ceskaposta.cz")) { n, _ ->
            "https://www.postaonline.cz/en/trackandtrace/-/zasilka/cislo?parcelNumbers=$n"
        },
        Carrier("an_post", "An Post", setOf("IE"), postOf = setOf("IE"), hosts = listOf("anpost.com", "anpost.ie")) { n, _ ->
            "https://www.anpost.com/Post-Parcels/Track/History?item=$n"
        },
        // Aggiunti il 24/11/2026 («Più corrieri»): pagine pubbliche con il numero nell'indirizzo, senza captcha né CAP
        // (ricerca del 24/11/2026). Esclusi perché la pagina non si legge da sola: Mondial Relay e Colis Privé (serve il
        // CAP), Seur (serve il telefono o l'email del destinatario), Omniva, Magyar Posta, Poșta Română, Speedy, SF Express, China
        // EMS (captcha o blocchi). Si può sempre incollare il link della loro pagina.
        Carrier("packeta", "Packeta · Zásilkovna", setOf("CZ", "SK", "HU", "RO", "PL"), own = listOf(r("""Z\d{10}""")), hosts = listOf("packeta.com", "zasilkovna.cz")) { n, c ->
            "https://tracking.packeta.com/${if (c == "IT") "it" else "en"}/$n"
        },
        Carrier("hrvatska_posta", "Hrvatska pošta", setOf("HR"), postOf = setOf("HR"), hosts = listOf("posta.hr")) { n, _ ->
            "https://posiljka.posta.hr/hr/tracking/trackingdata?barcode=$n"
        },
        Carrier("fan_courier", "FAN Courier", setOf("RO"), maybe = listOf(r("""\d{13}""")), hosts = listOf("fancourier.ro")) { n, _ ->
            "https://www.fancourier.ro/awb-tracking/?tracking=$n"
        },
        Carrier("sameday", "Sameday", setOf("RO", "HU", "BG"), hosts = listOf("sameday.ro")) { n, _ ->
            "https://sameday.ro/#awb=$n"
        },
        Carrier("econt", "Econt", setOf("BG"), hosts = listOf("econt.com")) { n, _ ->
            "https://www.econt.com/services/track-shipment/$n"
        },
        Carrier("venipak", "Venipak", setOf("LT", "LV", "EE"), hosts = listOf("venipak.com")) { n, _ ->
            "https://venipak.com/tracking/track/$n/"
        },
        // ---- Resto del mondo ----
        Carrier(
            "usps", "USPS", setOf("US"), own = listOf(r("""9[2-5]\d{20}"""), r("""420\d{5}9\d{21}""")), maybe = listOf(r("""82\d{8}""")),
            postOf = setOf("US"), hosts = listOf("usps.com"), monthFirst = true,
        ) { n, _ ->
            "https://tools.usps.com/go/TrackConfirmAction?tLabels=$n"
        },
        Carrier("canada_post", "Canada Post", setOf("CA"), maybe = listOf(r("""\d{16}""")), postOf = setOf("CA"), hosts = listOf("canadapost-postescanada.ca", "canadapost.ca")) { n, _ ->
            "https://www.canadapost-postescanada.ca/track-reperage/en#/details/$n"
        },
        Carrier("correios", "Correios", setOf("BR"), postOf = setOf("BR"), hosts = listOf("correios.com.br")) { n, _ ->
            "https://rastreamento.correios.com.br/app/index.php?objetos=$n"
        },
        Carrier("auspost", "Australia Post", setOf("AU"), postOf = setOf("AU"), hosts = listOf("auspost.com.au")) { n, _ ->
            "https://auspost.com.au/mypost/track/details/$n"
        },
        Carrier("nzpost", "NZ Post", setOf("NZ"), postOf = setOf("NZ"), hosts = listOf("nzpost.co.nz")) { n, _ ->
            "https://www.nzpost.co.nz/tools/tracking/item/$n"
        },
        Carrier("japan_post", "Japan Post", setOf("JP"), postOf = setOf("JP"), hosts = listOf("japanpost.jp")) { n, _ ->
            "https://trackings.post.japanpost.jp/services/srv/search/direct?reqCodeNo1=$n&locale=en"
        },
        Carrier("singpost", "SingPost", setOf("SG"), postOf = setOf("SG"), hosts = listOf("singpost.com")) { n, _ ->
            "https://www.singpost.com/track-items?trackingid=$n"
        },
        Carrier("hongkong_post", "Hongkong Post", setOf("HK"), postOf = setOf("HK"), hosts = listOf("hongkongpost.hk")) { n, _ ->
            "https://www.hongkongpost.hk/en/mail_tracking/index.html?trackcode=$n"
        },
    )

    private val byId = all.associateBy { it.id }

    /** Dominio della pagina pubblica di tracciamento di Amazon per il paese dell'utente (come prima del 24/11/2026). */
    private fun amazonTld(country: String) = mapOf("IT" to "it", "DE" to "de", "FR" to "fr", "ES" to "es", "GB" to "co.uk")[country] ?: "com"

    /** Negozio Amazon del paese dell'utente (sigla ISO: «GB», non «UK»). */
    private val AMAZON_SHOPS = AMAZON_EU.filterKeys { it != "UK" } + mapOf(
        "GB" to "co.uk", "US" to "com", "CA" to "ca", "MX" to "com.mx", "BR" to "com.br", "JP" to "co.jp",
        "AU" to "com.au", "IN" to "in", "TR" to "com.tr", "AE" to "ae", "SA" to "sa", "SG" to "sg",
    )

    /**
     * «I miei ordini» di Amazon: per gli ordini consegnati da Amazon lo stato si vede solo nell'account dell'utente
     * (la pagina pubblica dice «pacco non trovato», provato il 24/11/2026). Il negozio è quello del paese del numero
     * («DE…» → amazon.de), altrimenti quello del paese dell'utente. Si apre nel browser o nell'app di Amazon
     * dell'utente: Daybriefing non entra nell'account e non legge niente.
     */
    fun amazonOrders(number: String, country: String): String {
        val fromNumber = Regex("""([A-Z]{2})\d{10}""").matchEntire(normalize(number))?.groupValues?.get(1)?.let { AMAZON_EU[it] }
        return "https://www.amazon.${fromNumber ?: AMAZON_SHOPS[country] ?: "com"}/gp/css/order-history"
    }

    fun byId(id: String?): Carrier? = id?.let { byId[it] }

    /** Lettere e cifre, in maiuscolo (si tolgono spazi, trattini e punti: "1Z 999 AA1" = "1Z999AA1"). */
    fun normalize(raw: String): String = raw.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }

    private val S10 = Regex("""[A-Z]{2}(\d{9})([A-Z]{2})""")

    /** Cifra di controllo del formato postale internazionale (pesi 8 6 4 2 3 5 9 7). */
    fun s10Valid(n: String): Boolean {
        val m = S10.matchEntire(n) ?: return false
        val d = m.groupValues[1].map { it - '0' }
        val sum = listOf(8, 6, 4, 2, 3, 5, 9, 7).zip(d).sumOf { (w, x) -> w * x }
        val check = when (val c = 11 - sum % 11) { 10 -> 0; 11 -> 5; else -> c }
        return check == d[8]
    }

    /**
     * Corrieri possibili per [raw], dal più probabile. [country] = paese dell'utente (sigla ISO, es. "IT").
     * Ordine: formato postale valido (poste del paese di partenza, poi quelle dell'utente) → numeri che usa un solo
     * corriere → numeri possibili, prima i corrieri del paese dell'utente, poi quelli presenti ovunque.
     */
    fun detect(raw: String, country: String): List<Carrier> {
        val n = normalize(raw)
        if (n.length < 8 || n.none { it.isDigit() }) return emptyList()
        val postal = S10.matchEntire(n)?.let { m ->
            val origin = m.groupValues[2]
            listOfNotNull(all.firstOrNull { origin in it.postOf }, all.firstOrNull { country in it.postOf }).distinct()
        }.orEmpty()
        val own = all.filter { c -> c.own.any { it.matches(n) } }
        val maybe = all.filter { c -> c !in own && c.maybe.any { it.matches(n) } }
            .sortedBy { c -> if (country in c.countries) 0 else if (c.countries.isEmpty()) 1 else 2 }
        val ordered = if (s10Valid(n)) postal + own + maybe else own + postal + maybe
        return ordered.distinct()
    }

    /** Corriere di un link (dal sito: "ups.com", "poste.it"...). */
    fun fromLink(url: String): Carrier? {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return null
        return all.firstOrNull { c -> c.hosts.any { h -> if (h.endsWith(".")) host.startsWith(h) || host.contains(".$h") else host == h || host.endsWith(".$h") } }
    }

    private val TOKEN = Regex("""[A-Za-z0-9]{8,34}""")

    /**
     * Numero di spedizione (o link di tracciamento) in un testo condiviso o incollato. [FoundParcel.link] c'è solo se
     * va usato come pagina da leggere: link di un corriere conosciuto (tiene anche i parametri, es. il CAP), oppure,
     * senza [sure], qualsiasi link quando nel testo non c'è un numero riconoscibile (corriere non in elenco).
     * Con [sure] si accettano solo numeri dalla forma inconfondibile (formato postale valido o di un solo corriere) e
     * link di corrieri conosciuti: serve a proporre "Segui la spedizione" solo quando ha senso.
     */
    fun find(text: String, country: String, sure: Boolean = false): FoundParcel? {
        val link = findWebLink(text)
        val linkCarrier = link?.let { fromLink(it) }
        // Prima il testo senza link, poi le parti del link (spesso il numero è un suo parametro).
        val withoutLinks = WEB_LINK.replace(text, " ")
        // Un testo breve può essere il numero scritto a gruppi ("1Z 999 AA1 01 2345 6784"): prima lo si prova intero.
        val wholeText = withoutLinks.trim()
        val whole = sequenceOf(wholeText).filter { it.length <= 45 && normalize(it).length in 8..34 }
        // Condiviso solo un numero lungo (es. Cainiao di AliExpress, 18 cifre): è una spedizione, non un telefono.
        val onlyNumber = wholeText.all { it.isLetterOrDigit() || it == ' ' || it == '-' } && normalize(wholeText).length >= 14
        val tokens = whole + TOKEN.findAll(withoutLinks).map { it.value } + (link?.let { l -> TOKEN.findAll(l.substringAfter("://")).map { it.value } } ?: emptySequence())
        var weak: FoundParcel? = null
        for (t in tokens) {
            val n = normalize(t)
            if (n.count { it.isDigit() } < 4) continue
            val carriers = detect(n, country)
            if (carriers.isEmpty()) continue
            val strong = s10Valid(n) || all.any { c -> c.own.any { it.matches(n) } } || (onlyNumber && n == normalize(wholeText))
            val ordered = if (linkCarrier != null) (listOf(linkCarrier) + carriers).distinct() else carriers
            val found = FoundParcel(n, ordered, link.takeIf { linkCarrier != null })
            if (strong) return found
            if (weak == null) weak = found
        }
        return when {
            linkCarrier != null -> FoundParcel(weak?.number.orEmpty(), weak?.carriers ?: listOf(linkCarrier), link)
            sure -> null
            weak != null -> weak
            link != null -> FoundParcel("", emptyList(), link)
            else -> null
        }
    }
}
