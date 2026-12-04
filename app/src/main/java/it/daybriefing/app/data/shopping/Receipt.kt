package it.daybriefing.app.data.shopping

import java.text.Normalizer
import kotlin.math.abs

/** Riga di testo letta dalla foto, con il suo riquadro (pixel dell'immagine). */
data class TextBox(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val centerY: Int get() = (top + bottom) / 2
    val height: Int get() = bottom - top
}

/** Riga dello scontrino; [indented] = comincia più a destra della riga sopra (sullo scontrino c'era uno spazio). */
data class ReceiptRow(val text: String, val indented: Boolean = false)

/** Prodotto letto dallo scontrino. */
data class ReceiptLine(val text: String, val cents: Long)

data class Receipt(val lines: List<ReceiptLine>, val totalCents: Long?)

/**
 * Lettura dello scontrino (logica pura, provata nei test): dalle righe di testo riconosciute ai prodotti con il prezzo.
 * Funziona con gli scontrini italiani ("documento commerciale") e con quelli in inglese.
 */
object ReceiptParser {
    /**
     * Le righe dello scontrino: il riconoscimento del testo spesso separa il nome (a sinistra) dal prezzo (a destra);
     * si rimettono insieme i pezzi alla stessa altezza.
     */
    fun rows(boxes: List<TextBox>): List<ReceiptRow> {
        if (boxes.isEmpty()) return emptyList()
        val tolerance = (boxes.map { it.height }.sorted()[boxes.size / 2] * 0.55).coerceAtLeast(4.0)
        val rows = mutableListOf<MutableList<TextBox>>()
        boxes.sortedBy { it.centerY }.forEach { b ->
            val row = rows.lastOrNull()
            if (row != null && abs(b.centerY - row.map { it.centerY }.average()) <= tolerance) row += b else rows += mutableListOf(b)
        }
        val sorted = rows.map { r -> r.sortedBy { it.left } }
        return sorted.mapIndexed { i, r ->
            // Rientro di almeno mezzo carattere rispetto alla riga sopra (carattere stimato dalla riga sopra).
            val above = sorted.getOrNull(i - 1)?.first()
            val char = above?.let { (it.right - it.left).toDouble() / it.text.trim().length.coerceAtLeast(1) } ?: 0.0
            ReceiptRow(r.joinToString(" ") { it.text.trim() }, above != null && r.first().left - above.left >= char * 0.5)
        }
    }

    // Uno spazio dopo la virgola dei decimali è un errore di lettura comune («2, 20»): prima il prodotto spariva.
    private val PRICE = Regex("""(?:€\s*)?(-?\s?\d{1,4}(?:[.,]\d{3})*[.,] ?\d{2})\s*(?:€|EUR|EURO)?\s*(?:[A-Z]{1,2}|\*|\d{1,2}\s?%)?\s*$""", RegexOption.IGNORE_CASE)
    /** Riga della quantità ("2 x 0,89", "6 PZ x E. 0,30"): sta tra due prodotti, non è un prodotto. */
    private val QUANTITY = Regex(
        """^\s*\d+(?:[.,]\d+)?[\s_]*(?:(?:pz|kg|n)\.?[\s_]*(?:[x*][\s_]*)?|[x*][\s_]*)(?:(?:e|€|eur)\.?\s*)?\d{1,4}[.,] ?\d{2,3}\s*(?:€|eur)?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val PER_UNIT = Regex("""/\s*(?:kg|l|lt|pz)\b|€\s*/""", RegexOption.IGNORE_CASE)
    private val TOTAL = Regex("""\b(?:totale|total|tot\.?\s*complessivo|importo\s+pagato)\b""", RegexOption.IGNORE_CASE)
    private val SUBTOTAL = Regex("""\b(?:sub\s?-?totale?|subtotal|sub\s?tot)\b""", RegexOption.IGNORE_CASE)
    private val DISCOUNT = Regex("""\b(?:sconto|sconti|discount|promo|offerta|coupon|risparmio)\b""", RegexOption.IGNORE_CASE)
    /** Righe con un importo che non sono prodotti (niente "carta": c'è la carta igienica, i pagamenti vengono dopo il totale). */
    private val SKIP = Regex(
        """\b(?:iva|vat|tax|resto|change|contant[ei]|cash|pagamento|pagato|payment|elettronico|bancomat|credito|debito|""" +
            """arrotondamento|importo|documento|scontrino|receipt|cassiere|operatore|transazione|saldo|rt)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val VAT_RATE = Regex("""\s*\d{1,2}(?:[.,]\d{1,2})?\s?%$""")
    /** Codice IVA nella colonna prima del prezzo: "VI" (ventilazione), "VI*", "A*", "*". */
    private val VAT_CODE = Regex("""(?:(?:^|\s+)(?:V[I1L][*#]?|[A-Z]{1,2}[*#]|[*#]))+(?:\s+\S)?$""")
    /** Comincia come una riga della quantità ("2 PZ xE.0,95" con lettere a caso lette dopo): non è un nome. */
    private val QUANTITY_START = Regex("""^\s*\d+(?:[.,]\d+)?[\s_]*(?:pz|kg)\b""", RegexOption.IGNORE_CASE)
    /** Segno di promozione davanti al nome ("*OFF*ISOSTAD"). */
    private val PROMO = Regex("""^\*[A-Z]{2,6}\*\s*""")
    /** Numero di carta, codice a barre, partita IVA: non sono nomi. */
    private val LONG_NUMBER = Regex("""\d{6,}""")
    private val LETTERS3 = Regex("""\p{L}{3,}""")
    private val UNIT_START = Regex("""^[A-Z]{1,2}\d""")
    private val MULTI_SPACE = Regex("""\s{2,}""")
    /** Una lettera sola in fondo al nome, prima del prezzo: la colonna dell'IVA di alcune casse («LATTE B 1,85»). */
    private val VAT_LETTER = Regex("""\s+[A-Z]$""")
    /**
     * Prezzo con gli errori tipici del lettore del testo: virgola letta come spazio («2 49») e cifre lette come lettere
     * simili («i,80», «O» per 0, «S» per 5). Si usa solo nella seconda lettura, quando il totale non torna.
     */
    private val LOOSE_PRICE = Regex("""(?:^|(?<=\s))([0-9OoIil|SB]{1,4}(?:[.,] ?| )[0-9OoIil|SB]{2})\s*(?:€|EUR|EURO)?\s*$""")

    /**
     * I prodotti con il prezzo. Il nome può andare a capo: molte casse lo tagliano a larghezza fissa e mettono
     * l'ultimo pezzo sulla riga del prezzo ("DECO'PATATE SPICCHI GR.60" / "0  VI*  1,65"). Una riga continua quella
     * sopra (senza prezzo) se da sola non è un nome (niente parole di 3 lettere: "0", "GR79", "V.R.F.G55"), se è
     * rientrata, o se quella sopra arriva quasi al bordo come le righe più lunghe.
     */
    fun parse(rows: List<ReceiptRow>): Receipt {
        val strict = parse(rows, loose = false)
        val total = strict.totalCents ?: return strict
        if (strict.lines.sumOf { it.cents } == total) return strict
        // Il totale non torna: forse il lettore ha sbagliato un prezzo («MELE GOLDEN B 2 49», «ACQUA NATURALE i,80»;
        // collaudo giro 11, test 9.5) e quel prodotto è finito nel nome di quello sotto o è sparito. Si rilegge
        // tollerando questi errori e si tiene la seconda lettura solo se con lei il totale torna.
        val loose = parse(rows, loose = true)
        return if (loose.totalCents == total && loose.lines.sumOf { it.cents } == total) loose else strict
    }

    /** Il prezzo della riga: quello normale o, nella lettura tollerante, uno con gli errori tipici del lettore. */
    private fun price(row: String, loose: Boolean): Pair<IntRange, Long>? {
        PRICE.find(row)?.let { m -> return cents(m.groupValues[1])?.let { m.range to it } }
        if (!loose) return null
        val m = LOOSE_PRICE.find(row) ?: return null
        val raw = m.groupValues[1]
        if (raw.none { it.isDigit() }) return null
        val fixed = raw.map { c -> when (c) { 'O', 'o' -> '0'; 'I', 'i', 'l', '|' -> '1'; 'S' -> '5'; 'B' -> '8'; else -> c } }
            .joinToString("").let { if (it.any { c -> c == ',' || c == '.' }) it else it.replaceFirst(' ', ',') }
        return cents(fixed)?.let { m.range to it }
    }

    private fun parse(rows: List<ReceiptRow>, loose: Boolean): Receipt {
        val clean = rows.map { it.copy(text = it.text.trim()) }
        val width = clean.filter { price(it.text, loose) == null && isName(it.text) }.maxOfOrNull { cleanName(it.text).length } ?: 0
        // Colonna dell'IVA con una lettera sola («B», «A») prima del prezzo: si toglie solo se ce l'ha almeno metà delle
        // righe dei prodotti (almeno due), così «VITAMINA C» su uno scontrino senza colonna resta intero.
        val priced = clean.mapNotNull { r ->
            price(r.text, loose)?.let { r.text.substring(0, it.first.first).trim() }?.takeIf { isName(it) }
        }
        val letterColumn = priced.size >= 2 && priced.count { VAT_LETTER.containsMatchIn(it) } * 2 >= priced.size
        val lines = mutableListOf<ReceiptLine>()
        val above = ArrayDeque<ReceiptRow>() // righe senza prezzo subito sopra: i pezzi di nome andati a capo
        var total: Long? = null
        var afterSubtotal = false
        for (r in clean) {
            val row = r.text
            val found = price(row, loose)
            if (found == null) {
                // Una riga con solo il codice IVA ("VI*") resta vuota dopo la pulizia: non è un pezzo di nome
                // (tenerla vuota faceva fallire tutta la lettura dello scontrino).
                if (isName(row)) cleanName(row).takeIf { it.isNotEmpty() }?.let { above.addLast(r.copy(text = it)) } else above.clear()
                continue
            }
            val (range, cents) = found
            val pieces = above.toList()
            above.clear()
            if (TOTAL.containsMatchIn(row) && !SUBTOTAL.containsMatchIn(row)) {
                // Dopo il totale vengono pagamento e resto: i prodotti sono finiti.
                total = abs(cents)
                break
            }
            if (SUBTOTAL.containsMatchIn(row)) {
                afterSubtotal = true
                continue
            }
            if (DISCOUNT.containsMatchIn(row) || cents < 0) {
                // Dopo il subtotale gli sconti sono sull'intera spesa, non sull'ultimo prodotto.
                if (afterSubtotal) continue
                val last = lines.removeLastOrNull() ?: continue
                lines += last.copy(cents = (last.cents - abs(cents)).coerceAtLeast(0))
                continue
            }
            if (SKIP.containsMatchIn(row) || QUANTITY.matches(row) || PER_UNIT.containsMatchIn(row)) continue
            val own = row.substring(0, range.first).trim().let { if (letterColumn) it.replace(VAT_LETTER, "") else it }
            val name = withPiecesAbove(ReceiptRow(cleanName(own), r.indented), pieces, width)
            if (name.count { it.isLetter() } < 2 || cents == 0L) continue
            lines += ReceiptLine(name, cents)
        }
        return Receipt(lines, total)
    }

    private fun isName(row: String): Boolean =
        row.any { it.isLetter() } && !SKIP.containsMatchIn(row) && !LONG_NUMBER.containsMatchIn(row) && !TOTAL.containsMatchIn(row) &&
            !QUANTITY_START.containsMatchIn(row)

    /** Il nome della riga del prezzo con i pezzi andati a capo sopra (dal più vicino, finché la riga continua). */
    private fun withPiecesAbove(own: ReceiptRow, pieces: List<ReceiptRow>, width: Int): String {
        var name = own.text
        var lower = own
        for (up in pieces.asReversed()) {
            val fullLine = width > 0 && up.text.length >= width * 0.75
            val continues = !LETTERS3.containsMatchIn(lower.text) || lower.indented || fullLine
            if (!continues) break
            // Parola nuova se la riga è rientrata, se è una parola intera o se comincia con un'unità ("FRESCHE" / "GR500");
            // altrimenti la cassa ha spezzato una parola ("GR.60" / "0").
            val space = lower.indented || (LETTERS3.containsMatchIn(lower.text) && !lower.text.first().isDigit()) ||
                (UNIT_START.containsMatchIn(lower.text) && up.text.last().isLetter())
            name = if (name.isEmpty()) up.text else up.text + (if (space) " " else "") + name
            lower = up
        }
        return name
    }

    /** "1.234,56" / "1,29" / "- 0,50" → centesimi con il segno. */
    private fun cents(raw: String): Long? {
        val s = raw.replace(" ", "")
        val negative = s.startsWith("-")
        val digits = s.removePrefix("-")
        val dec = digits.takeLast(2)
        val int = digits.dropLast(3).filter { it.isDigit() }
        val v = (int.ifEmpty { "0" }.toLongOrNull() ?: return null) * 100 + (dec.toLongOrNull() ?: return null)
        return if (negative) -v else v
    }

    /** Nome senza aliquota o codice IVA in fondo ("PANE 10%", "PATATE VI*"), segni di promozione né simboli. */
    private fun cleanName(s: String): String =
        s.trim().replace(VAT_CODE, "").trimEnd('€', '*', '#', ',', ' ').replace(VAT_RATE, "").replace(VAT_CODE, "").trimEnd('€', '*', '#', ',', ' ')
            .replace(PROMO, "").replace(MULTI_SPACE, " ").trim()
}

/** Come un prodotto dello scontrino si lega alla lista. */
enum class MatchKind {
    /** Corrispondenza chiara con un articolo della lista. */
    SURE,
    /** Forse è uno di [ReceiptMatch.candidates]: lo sceglie l'utente. */
    DOUBT,
    /** Non è nella lista: si chiede se aggiungerlo. */
    EXTRA,
}

data class ReceiptMatch(val line: ReceiptLine, val kind: MatchKind, val itemId: Long?, val candidates: List<Long>)

/** Abbinamento tra prodotti dello scontrino e articoli della lista (logica pura, provata nei test). */
object ReceiptMatcher {
    /** Parole utili di un nome: senza accenti, numeri, unità di misura e parole corte. */
    fun words(s: String): List<String> =
        Normalizer.normalize(s.lowercase().replace(WITHOUT, " senza$1 "), Normalizer.Form.NFD).replace(MARKS, "")
            .split(NON_WORD).filter { w -> w.count { it.isLetter() } >= 2 && !UNIT.matches(w) && w !in STOP }

    private val UNIT = Regex("""\d+(?:g|gr|kg|ml|cl|l|lt|pz|x)?|(?:g|gr|kg|ml|cl|lt|pz)\d*""")
    /** "S/LATT." e "senza lattosio" diventano una parola sola ("senzalatt"): si abbinano tra loro, non a "latte". */
    private val WITHOUT = Regex("""\b(?:s/|senza\s+)\s*(\p{L}+)""")
    private val MARKS = Regex("""\p{M}+""")
    private val NON_WORD = Regex("""[^a-z0-9]+""")
    private val STOP = setOf("di", "da", "con", "al", "alla", "allo", "il", "la", "lo", "le", "gli", "the", "of", "and", "with", "per")

    /** Due parole sono la stessa se una abbrevia l'altra (scontrini: "MOZZ" = mozzarella) o differiscono di una lettera. */
    private fun same(a: String, b: String): Boolean =
        a == b || (minOf(a.length, b.length) >= 3 && (a.startsWith(b) || b.startsWith(a))) ||
            (minOf(a.length, b.length) >= 5 && abs(a.length - b.length) <= 1 && distance(a, b) <= 1)

    /** Quanto del nome dell'articolo si ritrova nella riga dello scontrino (0..1). */
    fun score(item: String, line: String): Double {
        val iw = words(item)
        if (iw.isEmpty()) return 0.0
        val lw = words(line)
        return iw.count { w -> lw.any { same(w, it) } }.toDouble() / iw.size
    }

    /**
     * Ogni riga dello scontrino: sicura se tutto il nome di un solo articolo vi compare (e nessun'altra riga lo prende
     * meglio), in dubbio se l'articolo compare solo in parte o ce n'è più d'uno, altrimenti fuori lista.
     */
    fun match(lines: List<ReceiptLine>, items: List<Pair<Long, String>>): List<ReceiptMatch> {
        val scores = lines.map { l -> items.map { (id, name) -> id to score(name, l.text) }.filter { it.second > 0 }.sortedByDescending { it.second } }
        val taken = mutableSetOf<Long>()
        val sure = mutableMapOf<Int, Long>()
        // Prima le corrispondenze complete e senza rivali, dalla più chiara.
        scores.withIndex()
            .filter { (_, s) -> s.isNotEmpty() && s[0].second >= 1.0 && (s.size == 1 || s[1].second < 1.0) }
            .sortedByDescending { (_, s) -> words(items.first { it.first == s[0].first }.second).size }
            .forEach { (i, s) -> if (taken.add(s[0].first)) sure[i] = s[0].first }
        return lines.mapIndexed { i, l ->
            val cands = scores[i].map { it.first }
            when {
                sure[i] != null -> ReceiptMatch(l, MatchKind.SURE, sure[i], cands)
                cands.isNotEmpty() -> ReceiptMatch(l, MatchKind.DOUBT, null, cands.sortedBy { it in taken })
                else -> ReceiptMatch(l, MatchKind.EXTRA, null, emptyList())
            }
        }
    }

    private fun distance(a: String, b: String): Int {
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            cur.copyInto(prev)
        }
        return prev[b.length]
    }
}
