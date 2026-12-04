package it.daybriefing.app.money

import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.money.MoneyParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyParserTest {
    private val eur = listOf("€")

    @Test
    fun italianFormats() {
        assertEquals(1250L, MoneyParser.find("Pagamento di 12,50 € presso Esselunga", eur)?.cents)
        assertEquals(1250L, MoneyParser.find("Hai pagato 12,50€", eur)?.cents)
        assertEquals(123456L, MoneyParser.find("Addebito di € 1.234,56 sulla carta", eur)?.cents)
        assertEquals(900L, MoneyParser.find("Spesa: 9 €", eur)?.cents)
        assertEquals(1050L, MoneyParser.find("€10.5 caffè", eur)?.cents)
    }

    @Test
    fun englishFormatsAndSymbols() {
        val syms = listOf("€", "$", "£")
        val a = MoneyParser.find("You paid $1,234.56 to Amazon", syms)
        assertEquals(123456L, a?.cents)
        assertEquals("$", a?.symbol)
        assertEquals(399L, MoneyParser.find("Card payment £3.99", syms)?.cents)
        assertEquals(123400L, MoneyParser.find("Transfer $1,234 sent", syms)?.cents)
    }

    @Test
    fun ignoresOtherSymbolsAndPlainNumbers() {
        assertNull(MoneyParser.find("Codice 123456 per accedere", eur))
        assertNull(MoneyParser.find("You paid $5.00", eur))
        assertNull(MoneyParser.find("", eur))
    }

    @Test
    fun skipsBalanceKeepsPayment() {
        val text = "Pagamento di 25,00 € approvato. Saldo disponibile: 1.020,30 €"
        assertEquals(2500L, MoneyParser.find(text, eur)?.cents)
        assertNull(MoneyParser.find("Saldo disponibile 1.020,30 €", eur))
    }

    /** Un numero prima dell'importo (data, ora, carta) non diventa le sue migliaia. */
    @Test
    fun numberBeforeTheAmountIsNotItsThousands() {
        assertEquals(15000L, MoneyParser.find("Pagamento del 16/11/2026 150,00 € presso Esselunga", eur)?.cents)
        assertEquals(15000L, MoneyParser.find("Alle ore 10:30 150,00 € con la carta", eur)?.cents)
        assertEquals(25000L, MoneyParser.find("Carta 1234 250,00 € al supermercato", eur)?.cents)
        // Le migliaia separate da uno spazio restano valide, e anche l'importo attaccato ai due punti.
        assertEquals(123456L, MoneyParser.find("Pagamento di 1 234,56 € approvato", eur)?.cents)
        assertEquals(1250L, MoneyParser.find("Importo:12,50€", eur)?.cents)
    }

    /**
     * Titolo e testo della notifica arrivano uniti da un a capo: un numero alla fine del titolo (mittente dell'SMS,
     * «Carta *1234») non è l'importo del simbolo all'inizio del testo (collaudo 8.8: «123⏎€12.50» dava 123,00 €).
     */
    @Test
    fun numberAtTheEndOfTheTitleIsNotTheAmount() {
        assertEquals(1250L, MoneyParser.find("123\n€12.50 pagati", eur)?.cents)
        assertEquals(2500L, MoneyParser.find("Carta *1234\n€ 25,00 addebitati", eur)?.cents)
        assertEquals(990L, MoneyParser.find("Conto 2\n9,90 € da Amazon", eur)?.cents)
        // Lo spazio tra numero e simbolo sulla stessa riga resta valido.
        assertEquals(1250L, MoneyParser.find("123\nPagati 12,50 €", eur)?.cents)
    }

    /**
     * Codici di valuta di più lettere (scelta dell'utente del 20/11/2026, fatta il 24/11/2026): le banche svizzere,
     * polacche, nordiche e ceche scrivono «CHF 12.50», «Fr. 12.50», «12,50 zł», «120 kr», «250 Kč». La spesa prende la
     * valuta comune del codice («Fr.» → «CHF», «PLN» → «zł», «EUR» → «€»), così non si divide in due valute.
     */
    @Test
    fun currencyCodes() {
        val a = MoneyParser.find("Zahlung CHF 1'234.50 bei Migros", listOf("CHF"))
        assertEquals(123450L, a?.cents)
        assertEquals("CHF", a?.symbol)
        val fr = MoneyParser.find("Paiement de Fr. 12.50 chez Coop", listOf("Fr."))
        assertEquals(1250L, fr?.cents)
        assertEquals("CHF", fr?.symbol)
        assertEquals("zł", MoneyParser.find("Płatność 45,99 zł w Biedronka", listOf("zł"))?.symbol)
        assertEquals(4599L, MoneyParser.find("Płatność 45,99 PLN w Biedronka", listOf("PLN"))?.cents)
        assertEquals("zł", MoneyParser.find("Płatność 45,99 PLN w Biedronka", listOf("PLN"))?.symbol)
        assertEquals(12000L, MoneyParser.find("Köp 120 kr ICA", listOf("kr"))?.cents)
        // Le corone con il codice restano valute diverse: mai sommate tra loro.
        assertEquals("NOK", MoneyParser.find("Kjøp NOK 250,00 Rema", listOf("kr", "NOK"))?.symbol)
        assertEquals(12000L, MoneyParser.find("Køb kr. 120,00 Netto", listOf("kr."))?.cents)
        assertEquals("kr", MoneyParser.find("Køb kr. 120,00 Netto", listOf("kr."))?.symbol)
        assertEquals(25000L, MoneyParser.find("Platba 250 Kč Albert", listOf("Kč"))?.cents)
        val eur = MoneyParser.find("Pagamento di EUR 12,50 presso Esselunga", listOf("EUR"))
        assertEquals(1250L, eur?.cents)
        assertEquals("€", eur?.symbol)
        // Maiuscole indifferenti per i codici: «KR», «chf».
        assertEquals(12000L, MoneyParser.find("Köp 120 KR ICA", listOf("kr"))?.cents)
        assertEquals("CHF", MoneyParser.find("chf 5.00", listOf("CHF"))?.symbol)
    }

    /**
     * «numero CODICE importo»: il codice sta davanti all'importo, il numero prima è altro (carta, conto). Si sceglie
     * l'importo con i decimali; «12,50 EUR 24/11» resta 12,50 (il numero dopo è una data). Vale anche per «€».
     */
    @Test
    fun numberBeforeACodeWrittenBeforeTheAmount() {
        assertEquals(1250L, MoneyParser.find("Pagamento carta 1234 EUR 12,50 presso Bar", listOf("EUR"))?.cents)
        assertEquals(4500L, MoneyParser.find("Karte 5678 CHF 45.00 Migros", listOf("CHF"))?.cents)
        assertEquals(1250L, MoneyParser.find("Carta 1234 € 12,50 presso Bar", eur)?.cents)
        assertEquals(1250L, MoneyParser.find("Pagati 12,50 EUR 24/11 presso Bar", listOf("EUR"))?.cents)
        assertEquals(1250L, MoneyParser.find("Pagati 12,50 € 24/11", eur)?.cents)
        // Tutti e due senza decimali: si tiene il primo, come prima.
        assertEquals(500L, MoneyParser.find("Pagati 5 € 3 volte", eur)?.cents)
    }

    /** Un codice dentro una parola non è una valuta: «kr» in «krone», «ft» in «ftp», «lei» in «leilão». */
    @Test
    fun currencyCodesOnlyAsWholeWords() {
        assertNull(MoneyParser.find("Ordine 12 krone", listOf("kr")))
        assertNull(MoneyParser.find("Upload 30 ftp", listOf("Ft")))
        assertNull(MoneyParser.find("Lotto 12 leilão", listOf("lei")))
        assertNull(MoneyParser.find("Pacco 12 CHFX", listOf("CHF")))
        assertNull(MoneyParser.find("Codice Bkr 50", listOf("kr")))
        assertEquals(3000L, MoneyParser.find("Fizetés 30 Ft Tesco", listOf("Ft"))?.cents)
        assertEquals(3000L, MoneyParser.find("Plata 30,00 lei Kaufland", listOf("lei"))?.cents)
        // I simboli di un carattere restano attaccati come prima.
        assertEquals(1250L, MoneyParser.find("Hai pagato 12,50€presso", eur)?.cents)
    }

    /** Le valute con lettere si scrivono dopo l'importo, staccate; i simboli di un carattere come prima. */
    @Test
    fun formatOfCurrencyCodes() {
        val it = java.util.Locale.ITALIAN
        val en = java.util.Locale.ENGLISH
        assertEquals("12,50 CHF", Currencies.format(1250, "CHF", it))
        assertEquals("12.50 zł", Currencies.format(1250, "zł", en))
        assertEquals("12,50 €", Currencies.format(1250, "€", it))
        assertEquals("$12.50", Currencies.format(1250, "$", en))
        assertEquals("ƒ12.50", Currencies.format(1250, "ƒ", en))
        // Le scelte «CHF» e «Fr.» danno una valuta sola.
        assertEquals(listOf("CHF", "€"), Currencies.currenciesOf(listOf("CHF", "Fr.", "€", "EUR")))
    }

    /** Testo scritto a mano che non è un importo: nessun errore, solo "non valido". */
    @Test
    fun parseCentsRejectsWhatIsNotANumber() {
        assertNull(MoneyParser.parseCents("12,5-"))
        assertNull(MoneyParser.parseCents("12,ab"))
        assertNull(MoneyParser.parseCents(""))
        assertNull(MoneyParser.parseCents("-"))
        assertEquals(1250L, MoneyParser.parseCents("12,5"))
        assertEquals(123456L, MoneyParser.parseCents("1.234,56"))
    }

    @Test
    fun income() {
        assertTrue(MoneyParser.looksLikeIncome("Hai ricevuto 20,00 € da Marco"))
        assertTrue(MoneyParser.looksLikeIncome("Accredito stipendio 1.500,00 €"))
        assertFalse(MoneyParser.looksLikeIncome("Pagamento di 12,50 €"))
    }
}
