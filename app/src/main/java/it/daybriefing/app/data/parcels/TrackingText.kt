package it.daybriefing.app.data.parcels

import kotlinx.serialization.Serializable
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Stato di una spedizione. I nomi sono salvati nel database: non rinominarli. */
enum class ParcelStatus { UNKNOWN, INFO, TRANSIT, PICKUP, OUT_FOR_DELIVERY, DELIVERED, PROBLEM }

/** Un passaggio della spedizione, come lo scrive il corriere. [hasTime] = la pagina indica anche l'ora. */
@Serializable
data class TrackEvent(
    val at: Long? = null,
    val text: String,
    val status: ParcelStatus = ParcelStatus.UNKNOWN,
    val hasTime: Boolean = true,
)

/** Cosa si è letto: [found] = la pagina parla di questo numero (altrimenti è un errore, una ricerca vuota...). */
data class TrackRead(val found: Boolean, val events: List<TrackEvent>, val status: ParcelStatus)

/**
 * Legge lo stato di una spedizione dal testo di una pagina di tracciamento qualsiasi, senza conoscerla: cerca i
 * blocchi che hanno una data (o un'ora) e una parola di stato ("in consegna", "delivered", "zugestellt"...) in
 * italiano, inglese, tedesco, francese, spagnolo, portoghese, olandese e polacco. [rows] = testo dei singoli
 * elementi della pagina (righe di tabelle, voci di elenchi...), il modo più preciso per separare i passaggi; se
 * non bastano si usano le righe del testo. Logica pura, provata nei test.
 */
object TrackingText {
    private const val MAX_EVENTS = 30

    fun read(
        text: String,
        rows: List<String>,
        number: String,
        today: LocalDate,
        zone: ZoneId,
        monthFirst: Boolean = false,
    ): TrackRead {
        val found = number.isEmpty() || compact(text).contains(compact(number))
        if (!found) return TrackRead(false, emptyList(), ParcelStatus.UNKNOWN)
        val fullFold = fold(text)
        val ctx = Ctx(today, zone, dayFirst(fullFold, !monthFirst))
        val fullDates = dateHits(fullFold, ctx)

        // ---- 1. Elementi della pagina: il più piccolo che contiene data (o ora) e stato è un passaggio ----
        // (Quelli con più date o più ore contengono più passaggi insieme: si scartano.)
        val qualifying = rows.asSequence().map { it.trim() }.filter { it.length in 6..500 }.distinct()
            .filter { classify(it) != ParcelStatus.UNKNOWN && whenCount(fold(it), ctx) == 1 }.toList()
        val minimal = qualifying.filter { r -> qualifying.none { o -> o.length < r.length && r.contains(o) } }
        var cursor = 0
        val fromRows = minimal.mapNotNull { row ->
            val first = fold(row.lineSequence().first().trim())
            val pos = fullFold.indexOf(first, cursor).takeIf { it >= 0 } ?: fullFold.indexOf(first)
            if (pos >= 0) cursor = pos
            val inherited = if (pos < 0) null else fullDates.lastOrNull { it.range.last < pos }?.date
            event(row, ctx, inherited)
        }

        // ---- 2. Righe del testo: stato e data sulla stessa riga (o la data nella riga sopra) ----
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val fromLines = if (fromRows.isNotEmpty()) emptyList() else {
            var lastDate: LocalDate? = null
            lines.mapIndexedNotNull { i, line ->
                val f = fold(line)
                val own = dateHits(f, ctx).firstOrNull()?.date
                val e = if (line.length > 200) null else when {
                    hasWhen(f, ctx) -> event(line, ctx, lastDate)
                    i > 0 && lines[i - 1].length <= 40 && onlyDate(lines[i - 1], ctx) -> event(lines[i - 1] + "\n" + line, ctx, null)
                    else -> null
                }
                if (own != null) lastDate = own
                e
            }
        }
        val events = order(fromRows.ifEmpty { fromLines })
        if (events.isNotEmpty()) return TrackRead(true, events, events.first().status)

        // ---- 3. Solo lo stato, senza passaggi: una riga breve vicino al numero ("Consegnato") ----
        val at = lines.indexOfFirst { number.isNotEmpty() && compact(it).contains(compact(number)) }
        val summary = if (at < 0) ParcelStatus.UNKNOWN else lines.drop(at).take(20)
            .filter { it.length <= 60 }.map { classify(it) }.firstOrNull { it != ParcelStatus.UNKNOWN } ?: ParcelStatus.UNKNOWN
        return TrackRead(true, emptyList(), summary)
    }

    /** Stato di un passaggio dalle parole che usa (le frasi al futuro non contano come "consegnato"). */
    fun classify(text: String): ParcelStatus {
        val f = fold(text)
        for ((status, re) in RULES) {
            if (!re.containsMatchIn(f)) continue
            if (re === DELIVERED_WORDS && FUTURE.containsMatchIn(f)) continue
            return status
        }
        return ParcelStatus.UNKNOWN
    }

    // ---------------------------------------------------------------------------------------------------------
    // Parole di stato (minuscole e senza accenti: si confrontano con il testo ripulito allo stesso modo).
    // ---------------------------------------------------------------------------------------------------------

    private fun words(vararg w: String): Regex =
        Regex("""(?<![\p{L}\p{N}])(?:${w.map { fold(it) }.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }})""")

    private val PROBLEM_WORDS = words(
        // it
        "tentata consegna", "tentativo di consegna", "mancata consegna", "non consegnat", "non e stato possibile", "impossibile consegnare",
        "destinatario assente", "giacenza", "respint", "rifiutat", "reso al mittente", "in restituzione", "ritorno al mittente",
        "rientro al mittente", "danneggiat", "smarrit", "ritardo", "eccezione", "indirizzo errato", "indirizzo incompleto", "trattenut",
        // en
        "attempted", "delivery attempt", "unable to deliver", "could not be delivered", "not delivered", "failed", "exception", "delay",
        "undelivered", "undeliverable", "returned to sender", "return to sender", "returning to sender", "being returned", "refused", "damaged", "held at", "on hold",
        "address issue", "incorrect address", "insufficient address", "recipient not available", "no one available", "missed",
        // de
        "zustellversuch", "nicht zugestellt", "konnte nicht", "nicht angetroffen", "rucksendung", "zuruck an absender", "verzogerung",
        "beschadigt", "annahme verweigert",
        // fr
        "tentative de livraison", "avis de passage", "non livre", "retour a l'expediteur", "retourne", "retard", "endommage", "refuse",
        "incident", "anomalie", "destinataire absent",
        // es / pt
        "intento de entrega", "no entregado", "ausente", "devuelto", "devolucion", "retraso", "incidencia", "danado", "rechazado",
        "tentativa de entrega", "nao entregue", "devolvido", "atraso", "destinatario ausente",
        // nl / pl
        "niet thuis", "bezorgpoging", "vertraging", "niet bezorgd", "nieudana", "zwrot", "opoznienie",
    )
    /** Ritirato dal destinatario: è arrivato, anche se la frase parla di un punto di ritiro. */
    private val COLLECTED_WORDS = words(
        "ritirato dal destinatario", "ritirata dal destinatario", "collected by", "picked up by recipient",
        "picked up by the recipient", "vom empfanger abgeholt", "retire par le destinataire", "recogido por el destinatario",
        "levantado pelo destinatario", "odebrana",
    )
    private val PICKUP_WORDS = words(
        "pronto per il ritiro", "pronta per il ritiro", "disponibile per il ritiro", "disponibile al ritiro", "in attesa di ritiro",
        "da ritirare", "punto di ritiro", "punto poste", "fermopoint", "depositato presso", "disponibile presso", "locker",
        "ready for pickup", "ready for collection", "ready to collect", "available for pickup", "available for collection",
        "awaiting collection", "awaiting pickup", "pickup point", "access point", "parcel locker",
        "abholbereit", "zur abholung", "packstation", "paketshop",
        "disponible en point", "disponible au retrait", "en attente de retrait", "point relais", "pret a etre retire", "a retirer",
        "disponible para recoger", "listo para recoger", "punto de recogida", "disponible en oficina",
        "aguardando retirada", "disponivel para retirada", "pronto para levantamento",
        "klaar om op te halen", "ophaalpunt", "afhaalpunt", "gotowa do odbioru", "w paczkomacie", "do odbioru",
    )
    private val DELIVERED_WORDS = words(
        "consegnat", "recapitat", "consegna effettuata", "consegna avvenuta",
        "delivered",
        "zugestellt", "ausgeliefert",
        "livre", "livree", "distribue", "remis au destinataire",
        "entregado", "entregada", "entrega realizada", "entregue",
        "bezorgd", "afgeleverd", "doreczon", "dostarczon",
    )
    /** Frasi al futuro o di previsione: "sarà consegnato", "expected to be delivered", "wird zugestellt". */
    private val FUTURE = words(
        "sara consegnat", "sara recapitat", "verra consegnat", "verra recapitat", "previst", "stimat", "will be", "to be delivered",
        "expected", "estimated", "scheduled", "wird", "voraussichtlich", "sera livre", "prevu", "sera entregado", "estimad", "verwacht",
        "przewidywan",
    )
    private val OUT_FOR_DELIVERY_WORDS = words(
        "in consegna", "in distribuzione", "per la consegna", "consegna in giornata", "consegna oggi", "affidato al portalettere",
        "affidata al portalettere", "affidato al postino", "affidata al postino",
        "out for delivery", "on vehicle for delivery", "with courier", "with delivery courier", "arriving today", "delivery today",
        "in zustellung", "zustellfahrzeug", "heute zugestellt", "wird heute",
        "en cours de livraison", "en livraison", "livraison aujourd'hui", "avec le livreur",
        "en reparto", "en entrega", "reparto hoy", "saiu para entrega", "em rota de entrega", "em distribuicao",
        "onderweg naar jou", "bezorger is onderweg", "wordt vandaag bezorgd", "wydana do doreczenia", "w doreczeniu",
    )
    private val TRANSIT_WORDS = words(
        "in transito", "transito", "partit", "arrivat", "in arrivo", "in viaggio", "centro", "hub", "smistament", "in lavorazione",
        "lavorat", "spedit", "ritirat", "presa in carico", "preso in carico", "accettat", "dogana", "sdoganat", "trasferit", "in partenza",
        "filiale", "deposito",
        "transit", "departed", "arrived", "arrival", "processed", "processing", "sorting", "facility", "depot", "picked up",
        "shipped", "dispatched", "customs", "cleared", "on the way", "on its way", "left", "received at", "accepted", "export", "import",
        "unterwegs", "zentrum", "verladen", "eingetroffen", "angekommen", "bearbeitet", "zoll", "versandt", "ubernommen", "sortiert",
        "en transit", "acheminement", "pris en charge", "arrive", "centre", "plateforme", "dedouan", "expedie", "traite",
        "en transito", "admitido", "en camino", "salida", "llegada", "clasificacion", "aduana", "enviado", "recogido",
        "em transito", "postado", "encaminhado", "saiu da unidade", "chegou", "recebido", "fiscalizacao", "unidade de tratamento",
        "onderweg", "gesorteerd", "sorteercentrum", "verwerkt", "aangenomen", "ontvangen",
        "w drodze", "przyjet", "wyslan", "w sortowni", "nadan",
    )
    private val INFO_WORDS = words(
        "informazioni", "registrat", "etichetta", "in preparazione", "dati della spedizione", "ricevuto i dati", "attesa di",
        "prenotat", "spedizione generata", "creat",
        "label created", "label", "information received", "shipment information", "electronic notification", "pre-advice",
        "awaiting item", "order processed", "created", "pending", "preparing",
        "angekundigt", "sendungsdaten", "elektronisch", "vorbereitet",
        "etiquette", "informations recues", "pris en compte", "annonce", "en preparation",
        "prealerta", "datos recibidos", "etiqueta", "pre-registrado", "registrado", "aguardando postagem",
        "aangemeld", "verzendlabel", "przygotowana", "utworzon", "zarejestrowan",
    )

    /** Affidato al corriere dal mittente: è partito, non arrivato ("consegnata al corriere"). */
    private val HANDED_OVER_WORDS = words(
        "consegnata al corriere", "consegnato al corriere", "consegnata al vettore", "consegnato al vettore", "affidata al corriere",
        "affidato al corriere", "handed over to", "delivered to the carrier", "ubergeben", "remis au transporteur", "entregado al transportista",
    )

    /** Nell'ordine in cui si controllano: il primo che trova parole adatte decide. */
    private val RULES: List<Pair<ParcelStatus, Regex>> = listOf(
        ParcelStatus.PROBLEM to PROBLEM_WORDS,
        ParcelStatus.TRANSIT to HANDED_OVER_WORDS,
        ParcelStatus.DELIVERED to COLLECTED_WORDS,
        ParcelStatus.PICKUP to PICKUP_WORDS,
        ParcelStatus.DELIVERED to DELIVERED_WORDS,
        ParcelStatus.OUT_FOR_DELIVERY to OUT_FOR_DELIVERY_WORDS,
        ParcelStatus.TRANSIT to TRANSIT_WORDS,
        ParcelStatus.INFO to INFO_WORDS,
    )

    // ---------------------------------------------------------------------------------------------------------
    // Date e ore
    // ---------------------------------------------------------------------------------------------------------

    private class Ctx(val today: LocalDate, val zone: ZoneId, val dayFirst: Boolean)
    private class DateHit(val range: IntRange, val date: LocalDate)

    private val MONTHS: Map<String, Int> = buildMap {
        fun add(m: Int, vararg names: String) = names.forEach { put(fold(it), m) }
        add(1, "gennaio", "gen", "january", "jan", "januar", "janner", "janvier", "janv", "enero", "ene", "janeiro", "januari", "stycznia", "sty")
        add(2, "febbraio", "feb", "february", "februar", "fevrier", "fevr", "febrero", "fevereiro", "fev", "februari", "lutego", "lut")
        add(3, "marzo", "mar", "march", "marz", "mrz", "mars", "marco", "maart", "mrt", "marca")
        add(4, "aprile", "apr", "april", "avril", "avr", "abril", "abr", "kwietnia", "kwi")
        add(5, "maggio", "mag", "may", "mai", "mayo", "maio", "mei", "maja")
        add(6, "giugno", "giu", "june", "jun", "juni", "juin", "junio", "junho", "czerwca", "cze")
        add(7, "luglio", "lug", "july", "jul", "juli", "juillet", "juil", "julio", "julho", "lipca", "lip")
        add(8, "agosto", "ago", "august", "aug", "aout", "augustus", "sierpnia", "sie")
        add(9, "settembre", "set", "september", "sep", "sept", "septembre", "septiembre", "setembro", "wrzesnia", "wrz")
        add(10, "ottobre", "ott", "october", "oct", "oktober", "okt", "octobre", "octubre", "outubro", "out", "pazdziernika", "paz")
        add(11, "novembre", "nov", "november", "noviembre", "novembro", "listopada", "lis")
        add(12, "dicembre", "dic", "december", "dec", "dezember", "dez", "decembre", "diciembre", "dezembro", "grudnia", "gru")
    }
    private val MONTH_ALT = MONTHS.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }

    private val ISO = Regex("""(?<!\d)(20\d{2})-(\d{1,2})-(\d{1,2})(?!\d)""")
    private val NUM = Regex("""(?<![\d.,/-])(\d{1,2})[./-](\d{1,2})[./-](\d{4}|\d{2})(?!\d)""")
    private val NUM2 = Regex("""(?<![\d.,/-])(\d{1,2})/(\d{1,2})(?![\d/])""")
    private val DMY = Regex("""(?<![\p{L}\d])(\d{1,2})(?:st|nd|rd|th|\.|º)?\s+(?:de\s+)?($MONTH_ALT)\.?(?![\p{L}])(?:,?\s+(?:de\s+)?(\d{4})(?!\d))?""")
    private val MDY = Regex("""(?<![\p{L}])($MONTH_ALT)\.?\s+(\d{1,2})(?:st|nd|rd|th)?(?!\d)(?:,?\s+(\d{4})(?!\d))?""")
    private val REL = Regex("""(?<![\p{L}])(oggi|today|heute|aujourd'hui|hoy|hoje|vandaag|dzisiaj|ieri|yesterday|gestern|ayer|ontem|gisteren|wczoraj)(?![\p{L}])""")
    private val TIME = Regex("""(?<![\d:])(\d{1,2})[:h](\d{2})(?::\d{2})?(?!\d)(?:\s*([ap])\.?\s?m\.?(?![\p{L}]))?""")
    private val WEEKDAYS = words(
        "lunedi", "martedi", "mercoledi", "giovedi", "venerdi", "sabato", "domenica",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "montag", "dienstag", "mittwoch", "donnerstag", "freitag", "samstag", "sonntag",
        "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche",
        "lunes", "martes", "miercoles", "jueves", "viernes", "domingo",
    )

    /** Giorno/mese o mese/giorno? Lo dicono le date della pagina con un numero oltre il 12; altrimenti [default]. */
    private fun dayFirst(f: String, default: Boolean): Boolean {
        var day = 0
        var month = 0
        (NUM.findAll(f) + NUM2.findAll(f)).forEach { m ->
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].toInt()
            if (a > 12 && b in 1..12) day++
            if (b > 12 && a in 1..12) month++
        }
        return if (day == month) default else day > month
    }

    private fun dateHits(f: String, ctx: Ctx): List<DateHit> {
        val hits = mutableListOf<DateHit>()
        fun add(range: IntRange, date: LocalDate?) {
            if (date == null) return
            if (date.isBefore(ctx.today.minusDays(365)) || date.isAfter(ctx.today.plusDays(1))) return
            if (hits.any { it.range.first <= range.last && range.first <= it.range.last }) return
            hits += DateHit(range, date)
        }
        ISO.findAll(f).forEach { m -> add(m.range, date(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt(), ctx)) }
        NUM.findAll(f).forEach { m ->
            val (a, b, y) = m.destructured
            val (d, mo) = if (ctx.dayFirst) a.toInt() to b.toInt() else b.toInt() to a.toInt()
            add(m.range, date(d, mo, y.toInt(), ctx))
        }
        DMY.findAll(f).forEach { m -> add(m.range, date(m.groupValues[1].toInt(), MONTHS[m.groupValues[2]] ?: 0, m.groupValues[3].toIntOrNull(), ctx)) }
        MDY.findAll(f).forEach { m -> add(m.range, date(m.groupValues[2].toInt(), MONTHS[m.groupValues[1]] ?: 0, m.groupValues[3].toIntOrNull(), ctx)) }
        NUM2.findAll(f).forEach { m ->
            val (a, b) = m.destructured
            val (d, mo) = if (ctx.dayFirst) a.toInt() to b.toInt() else b.toInt() to a.toInt()
            add(m.range, date(d, mo, null, ctx))
        }
        REL.findAll(f).forEach { m ->
            val yesterday = m.value in setOf("ieri", "yesterday", "gestern", "ayer", "ontem", "gisteren", "wczoraj")
            add(m.range, if (yesterday) ctx.today.minusDays(1) else ctx.today)
        }
        return hits.sortedBy { it.range.first }
    }

    /** Data completa; senza anno quella più recente che non sia nel futuro (oltre una settimana). */
    private fun date(day: Int, month: Int, year: Int?, ctx: Ctx): LocalDate? {
        if (month !in 1..12 || day !in 1..31) return null
        if (year != null) return runCatching { LocalDate.of(if (year < 100) 2000 + year else year, month, day) }.getOrNull()
        val d = runCatching { LocalDate.of(ctx.today.year, month, day) }.getOrNull() ?: return null
        return if (d.isAfter(ctx.today.plusDays(7))) d.minusYears(1) else d
    }

    private fun timeHits(f: String, dates: List<DateHit>): List<Pair<IntRange, LocalTime>> = TIME.findAll(f).mapNotNull { m ->
        if (dates.any { it.range.first <= m.range.last && m.range.first <= it.range.last }) return@mapNotNull null
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        when (m.groupValues[3]) {
            "p" -> if (h in 1..11) h += 12
            "a" -> if (h == 12) h = 0
        }
        if (h > 23 || min > 59) null else m.range to LocalTime.of(h, min)
    }.toList()

    /** Riga con solo una data (al più ora e giorno della settimana): "Mercoledì 12/11/2026, 18:20". */
    private fun onlyDate(line: String, ctx: Ctx): Boolean {
        val f = fold(line)
        val dates = dateHits(f, ctx)
        if (dates.isEmpty()) return false
        val chars = f.toCharArray()
        (dates.map { it.range } + timeHits(f, dates).map { it.first } + WEEKDAYS.findAll(f).map { it.range }).forEach { r -> for (i in r) chars[i] = ' ' }
        return chars.count { it.isLetter() } <= 4
    }

    private fun hasWhen(f: String, ctx: Ctx): Boolean = whenCount(f, ctx) > 0

    /** Quanti momenti diversi cita il testo: il più alto tra numero di date e numero di ore. */
    private fun whenCount(f: String, ctx: Ctx): Int {
        val d = dateHits(f, ctx)
        return maxOf(d.size, timeHits(f, d).size)
    }

    /** Un passaggio da un blocco di testo: stato, data e ora (o la data [inherited] da un titolo sopra), testo pulito. */
    private fun event(block: String, ctx: Ctx, inherited: LocalDate?): TrackEvent? {
        val status = classify(block)
        if (status == ParcelStatus.UNKNOWN) return null
        val f = fold(block)
        val dates = dateHits(f, ctx)
        val times = timeHits(f, dates)
        if (dates.isEmpty() && times.isEmpty()) return null
        val date = dates.firstOrNull()?.date ?: inherited
        val time = times.firstOrNull()?.second
        val at = date?.let { LocalDateTime.of(it, time ?: LocalTime.MIDNIGHT).atZone(ctx.zone).toInstant().toEpochMilli() }
        // Testo senza date, ore e giorni della settimana (si mostrano a parte).
        val remove = (dates.map { it.range } + times.map { it.first } + REL.findAll(f).map { it.range } + WEEKDAYS.findAll(f).map { it.range })
        val chars = block.toCharArray()
        remove.forEach { r -> for (i in r) if (i < chars.size) chars[i] = ' ' }
        val text = String(chars).lines()
            .map { it.replace(SPACES, " ").trim(' ', '-', '–', '—', '|', ',', '·', ':', ';', '/', '.') }
            .filter { line -> line.any { it.isLetter() } }
            .distinct()
            .joinToString(" · ")
            .take(200)
        if (text.isEmpty()) return null
        return TrackEvent(at = at, text = text, status = status, hasTime = time != null)
    }

    /** Dal più recente; a parità di data si segue l'ordine della pagina (girato se la pagina va dal più vecchio). */
    private fun order(events: List<TrackEvent>): List<TrackEvent> {
        val dated = events.mapNotNull { it.at }
        val ascending = dated.zipWithNext().count { (a, b) -> b > a } > dated.zipWithNext().count { (a, b) -> b < a }
        val doc = if (ascending) events.reversed() else events
        return doc.sortedWith(compareByDescending<TrackEvent> { it.at ?: Long.MIN_VALUE })
            .distinctBy { (it.at ?: 0L) to it.text.lowercase() }
            .take(MAX_EVENTS)
    }

    // ---------------------------------------------------------------------------------------------------------

    /** Minuscole e senza accenti, carattere per carattere (stessa lunghezza del testo originale). */
    internal fun fold(s: String): String {
        val out = CharArray(s.length)
        for (i in s.indices) {
            val c = s[i]
            out[i] = if (c.code < 128) c.lowercaseChar() else {
                val d = Normalizer.normalize(c.toString(), Normalizer.Form.NFD)
                (d.firstOrNull { Character.getType(it) != Character.NON_SPACING_MARK.toInt() } ?: c).lowercaseChar()
            }
        }
        return String(out)
    }

    private fun compact(s: String): String = s.uppercase().filter { it.isLetterOrDigit() }

    private val SPACES = Regex("""\s+""")
}
