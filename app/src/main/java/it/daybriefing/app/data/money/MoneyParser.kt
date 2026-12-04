package it.daybriefing.app.data.money

/**
 * Trova un importo accanto a un simbolo di valuta in un testo (es. "Pagamento di 12,50 € da Esselunga",
 * "You paid $9.99"). Si cercano SOLO numeri attaccati (o separati da uno spazio) a uno dei simboli scelti
 * dall'utente: il resto del testo non viene usato né salvato.
 */
object MoneyParser {

    data class Amount(val cents: Long, val symbol: String)

    /** Separatore dei decimali arabo e persiano (U+066B). */
    const val ARABIC_DECIMAL = '٫'

    /** Numero con eventuali separatori delle migliaia e fino a 2 decimali (virgola o punto). */
    private const val NUMBER = """\d{1,3}(?:[.,'   ]\d{3})+(?:[.,]\d{1,2})?|\d+(?:[.,]\d{1,2})?"""

    /** Parole vicine all'importo che indicano un saldo, non una spesa ("Saldo disponibile: 1.234 €"). */
    private val balanceWords = Regex("""(saldo|disponibil|balance|available|plafond|limite|limit)""", RegexOption.IGNORE_CASE)

    /** Parole che indicano soldi in entrata. */
    private val incomeWords = Regex(
        """(accredit|ricevut|hai ricevuto|bonifico in entrata|rimbors|stipendio|received|refund|incoming|deposit|cashback|you got)""",
        RegexOption.IGNORE_CASE,
    )

    fun find(text: String, symbols: Collection<String>): Amount? {
        val syms = symbols.filter { it.isNotBlank() }.distinct()
        if (syms.isEmpty() || text.isBlank()) return null
        // I codici di lettere («CHF», «kr», «zł») valgono solo come parole intere e con maiuscole indifferenti:
        // «kr» dentro «krone» non è una valuta. I simboli di un carattere restano attaccabili a tutto, come prima.
        val s = syms.sortedByDescending { it.length }.joinToString("|") { sym ->
            if (sym.any { it.isLetter() } && sym.length > 1) {
                val start = if (sym.first().isLetter()) """(?<!\p{L})""" else ""
                val end = if (sym.last().isLetter()) """(?!\p{L})""" else ""
                "$start(?i:${Regex.escape(sym)})$end"
            } else Regex.escape(sym)
        }
        // L'importo prima del simbolo non può cominciare a metà di un altro numero (data, ora, numero della carta):
        // in "del 16/11/2026 150,00 €" lo spazio veniva preso per separatore delle migliaia → 26.150,00 €.
        // Tra simbolo e numero uno spazio sulla stessa riga, mai un a capo: titolo e testo della notifica arrivano
        // uniti da un a capo, e il «123» del mittente seguito da «€12.50» del testo diventava 123,00 € (collaudo 8.8).
        val regex = Regex("""(?:($s)[^\S\r\n]?(-?)($NUMBER))|(?:(?<!\d)(?<!\d[.,:/])(-?)($NUMBER)[^\S\r\n]?($s))""")
        val candidates = regex.findAll(text).mapNotNull { m ->
            val found = m.groupValues[1].ifEmpty { m.groupValues[6] }
            // Valuta della spesa: quella comune del codice («Fr.» → «CHF», «EUR» → «€»), scritta come l'ha scelta
            // l'utente anche se la notifica la scrive in un altro modo («KR» → «kr»).
            val chosen = syms.firstOrNull { it.equals(found, ignoreCase = true) } ?: found
            val symbol = Currencies.currencyOf(chosen)
            var number = m.groupValues[3].ifEmpty { m.groupValues[5] }
            // «Carta 1234 EUR 12,50»: il numero prima del simbolo è altro (carta, conto), l'importo è quello dopo.
            // Si passa a quello dopo solo se ha i decimali e quello prima no: «12,50 EUR 24/11» resta 12,50 (revisore
            // del 24/11/2026; con i codici scritti davanti all'importo il caso è frequente).
            if (m.groupValues[5].isNotEmpty() && !hasDecimals(number)) {
                afterSymbol.find(text, m.range.last + 1)?.groupValues?.get(1)?.takeIf(::hasDecimals)?.let { number = it }
            }
            val cents = parseCents(number) ?: return@mapNotNull null
            if (cents <= 0) return@mapNotNull null
            // Prima dell'importo, nella stessa frase: "saldo", "disponibile"... → non è una spesa.
            val before = text.substring((m.range.first - 30).coerceAtLeast(0), m.range.first)
            val isBalance = balanceWords.containsMatchIn(before.substringAfterLast('.').substringAfterLast('\n'))
            Triple(Amount(cents, symbol), isBalance, m.range.first)
        }.toList()
        return (candidates.firstOrNull { !it.second } ?: return null).first
    }

    /** Numero subito dopo il simbolo (stessa riga), che non continua come una data o un'ora («24.11.2026», «10:30»). */
    private val afterSymbol = Regex("""\G[^\S\r\n]?-?($NUMBER)(?![.,/:]?\d)""")

    private fun hasDecimals(n: String) = Regex("""[.,]\d{1,2}$""").containsMatchIn(n)

    fun looksLikeIncome(text: String): Boolean = incomeWords.containsMatchIn(text)

    /** "1.234,56" → 123456; "12.5" → 1250; "1,234" → 123400 (migliaia); "9" → 900; "12,5-" → null (non è un importo). */
    fun parseCents(raw: String): Long? {
        val n = raw.replace(" ", "").replace(" ", "").replace(" ", "").replace("'", "")
        // Anche «٫», che le tastiere arabe e persiane possono scrivere nei campi a mano (revisione, parte 3 punto 55).
        val lastSep = n.indexOfLast { it == '.' || it == ',' || it == ARABIC_DECIMAL }
        val (intPart, decPart) = if (lastSep >= 0 && n.length - lastSep - 1 in 1..2) {
            n.substring(0, lastSep) to n.substring(lastSep + 1)
        } else {
            n to ""
        }
        val digits = intPart.filter { it.isDigit() }
        if (digits.isEmpty() || digits.length > 12) return null
        // I campi scritti a mano possono contenere altro dopo la virgola ("12,5-", "12,ab"): prima l'app si chiudeva.
        if (!decPart.all { it.isDigit() }) return null
        val dec = decPart.padEnd(2, '0').take(2)
        return digits.toLong() * 100 + dec.toLong()
    }
}
