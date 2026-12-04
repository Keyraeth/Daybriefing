package it.daybriefing.app.data.money

import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import kotlin.math.abs

/**
 * Un simbolo o codice di valuta da cercare nelle notifiche, con i nomi per la ricerca. [currency] è la valuta che
 * prende la spesa: per i simboli è il simbolo stesso, per i codici quella comune («Fr.» → «CHF», «EUR» → «€»).
 */
data class CurrencySymbol(val symbol: String, val nameIt: String, val nameEn: String, val currency: String = symbol) {
    fun name(locale: Locale = Locale.getDefault()) = if (locale.language == "it") nameIt else nameEn
}

object Currencies {

    /** I più usati in cima, poi gli altri. Solo simboli di un carattere. */
    val popular: List<CurrencySymbol> = listOf(
        CurrencySymbol("€", "Euro", "Euro"),
        CurrencySymbol("$", "Dollaro", "Dollar"),
        CurrencySymbol("£", "Sterlina", "Pound sterling"),
        CurrencySymbol("¥", "Yen / Yuan", "Yen / Yuan"),
        CurrencySymbol("₹", "Rupia indiana", "Indian rupee"),
        CurrencySymbol("₿", "Bitcoin", "Bitcoin"),
    )

    val others: List<CurrencySymbol> = listOf(
        CurrencySymbol("₽", "Rublo russo", "Russian ruble"),
        CurrencySymbol("₩", "Won coreano", "Korean won"),
        CurrencySymbol("₺", "Lira turca", "Turkish lira"),
        CurrencySymbol("₪", "Nuovo siclo israeliano", "Israeli new shekel"),
        CurrencySymbol("₫", "Dong vietnamita", "Vietnamese dong"),
        CurrencySymbol("฿", "Baht thailandese", "Thai baht"),
        CurrencySymbol("₦", "Naira nigeriana", "Nigerian naira"),
        CurrencySymbol("₱", "Peso filippino", "Philippine peso"),
        CurrencySymbol("₴", "Grivnia ucraina", "Ukrainian hryvnia"),
        CurrencySymbol("₡", "Colón costaricano", "Costa Rican colón"),
        CurrencySymbol("₲", "Guaraní paraguaiano", "Paraguayan guaraní"),
        CurrencySymbol("₵", "Cedi ghanese", "Ghanaian cedi"),
        CurrencySymbol("₸", "Tenge kazako", "Kazakhstani tenge"),
        CurrencySymbol("₼", "Manat azero", "Azerbaijani manat"),
        CurrencySymbol("₾", "Lari georgiano", "Georgian lari"),
        CurrencySymbol("₭", "Kip laotiano", "Lao kip"),
        CurrencySymbol("₮", "Tögrög mongolo", "Mongolian tögrög"),
        CurrencySymbol("₨", "Rupia (Pakistan, Sri Lanka, Nepal)", "Rupee (Pakistan, Sri Lanka, Nepal)"),
        CurrencySymbol("៛", "Riel cambogiano", "Cambodian riel"),
        CurrencySymbol("₣", "Franco", "Franc"),
        CurrencySymbol("ƒ", "Fiorino (Aruba, Antille)", "Florin (Aruba, Antilles)"),
        CurrencySymbol("¢", "Centesimo", "Cent"),
        CurrencySymbol("₯", "Dracma", "Drachma"),
        CurrencySymbol("₤", "Lira (storica)", "Lira (historic)"),
        CurrencySymbol("₳", "Austral", "Austral"),
        CurrencySymbol("₠", "ECU", "ECU"),
    )

    /**
     * Codici di più lettere (scelta dell'utente del 20/11/2026, fatti il 24/11/2026): le banche di Svizzera, Polonia,
     * paesi nordici, Cechia, Ungheria e Romania scrivono così, e molte scrivono «EUR» invece di «€». Si cercano solo
     * come parole intere ([MoneyParser.find]); la spesa prende [CurrencySymbol.currency]. «SEK», «NOK» e «DKK»
     * restano tre valute: le valute non si sommano mai (scelta dell'utente del 17/11/2026), mentre «kr» (come scrivono
     * le banche nordiche) è una valuta a sé.
     */
    val codes: List<CurrencySymbol> = listOf(
        CurrencySymbol("CHF", "Franco svizzero", "Swiss franc"),
        CurrencySymbol("Fr.", "Franco svizzero (Fr.)", "Swiss franc (Fr.)", "CHF"),
        CurrencySymbol("zł", "Złoty polacco", "Polish złoty"),
        CurrencySymbol("PLN", "Złoty polacco (PLN)", "Polish złoty (PLN)", "zł"),
        CurrencySymbol("kr", "Corona (Svezia, Norvegia, Danimarca, Islanda)", "Krona / krone (Sweden, Norway, Denmark, Iceland)"),
        CurrencySymbol("kr.", "Corona danese (kr.)", "Danish krone (kr.)", "kr"),
        CurrencySymbol("SEK", "Corona svedese (SEK)", "Swedish krona (SEK)"),
        CurrencySymbol("NOK", "Corona norvegese (NOK)", "Norwegian krone (NOK)"),
        CurrencySymbol("DKK", "Corona danese (DKK)", "Danish krone (DKK)"),
        CurrencySymbol("Kč", "Corona ceca", "Czech koruna"),
        CurrencySymbol("CZK", "Corona ceca (CZK)", "Czech koruna (CZK)", "Kč"),
        CurrencySymbol("Ft", "Fiorino ungherese", "Hungarian forint"),
        CurrencySymbol("HUF", "Fiorino ungherese (HUF)", "Hungarian forint (HUF)", "Ft"),
        CurrencySymbol("lei", "Leu romeno", "Romanian leu"),
        CurrencySymbol("RON", "Leu romeno (RON)", "Romanian leu (RON)", "lei"),
        CurrencySymbol("EUR", "Euro (EUR)", "Euro (EUR)", "€"),
        CurrencySymbol("USD", "Dollaro (USD)", "Dollar (USD)", "$"),
        CurrencySymbol("GBP", "Sterlina (GBP)", "Pound sterling (GBP)", "£"),
    )

    val all: List<CurrencySymbol> get() = popular + others + codes

    /** Valuta che prende una spesa letta con [symbol] (un codice scelto in Lettura automatica o un simbolo). */
    fun currencyOf(symbol: String): String =
        codes.firstOrNull { it.symbol.equals(symbol, ignoreCase = true) }?.currency ?: symbol

    /** Valute dei simboli e codici scelti, senza doppioni («CHF» e «Fr.» → una sola «CHF»). */
    fun currenciesOf(symbols: List<String>): List<String> = symbols.map(::currencyOf).distinct()

    /** Simbolo della valuta del telefono (se è di un carattere), altrimenti l'euro. */
    fun default(locale: Locale = Locale.getDefault()): String = runCatching {
        Currency.getInstance(locale).getSymbol(locale)
    }.getOrNull()?.takeIf { it.length == 1 } ?: "€"

    /** "12,50 €" in italiano, "€12.50" / "$12.50" in inglese; le valute con lettere dopo: "12,50 CHF", "120,00 kr". */
    fun format(cents: Long, symbol: String, locale: Locale = Locale.getDefault(), signed: Boolean = false): String {
        val nf = NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }
        val n = nf.format(abs(cents) / 100.0)
        val sign = if (signed && cents < 0) "−" else if (signed && cents > 0) "+" else ""
        // Solo i codici di più lettere: «ƒ» (fiorino) è una lettera ma resta davanti, come prima.
        val suffix = (symbol == "€" && locale.language != "en") || (symbol.length > 1 && symbol.any { it.isLetter() })
        return if (suffix) "$sign$n $symbol" else "$sign$symbol$n"
    }
}
