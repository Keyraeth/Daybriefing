package it.daybriefing.app.money

import it.daybriefing.app.data.prices.PriceExtractor
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Fotografia del consolidamento (capitolo 1, 24/11/2026): il nome del negozio in fondo al titolo di un prodotto si
 * toglie (`STORE_SUFFIX` in `PriceExtractor`). Dal capitolo 4 quell'elenco nasce dai nomi di `ProductLinks`
 * (`storeNames`, Amazon escluso: ha le sue regole): i titoli devono restare questi.
 */
class PriceTitleTest {
    private fun title(t: String) = PriceExtractor.extract("""<html><head><meta property="og:title" content="$t"></head></html>""", "https://negozio.example/p/1").title

    @Test fun storeNamesAtTheEndAreRemoved() {
        listOf("eBay", "AliExpress", "Subito", "IKEA", "MediaWorld", "Decathlon", "Zalando").forEach { store ->
            assertEquals(store, "Lampada da tavolo", title("Lampada da tavolo - $store"))
            assertEquals(store, "Lampada da tavolo", title("Lampada da tavolo | $store"))
        }
        // Con altre parole intorno al nome del negozio, in qualsiasi forma di lettere.
        assertEquals("Zaino 30 L", title("Zaino 30 L | Acquista online su decathlon.it"))
        assertEquals("Scarpe", title("Scarpe – Zalando Italia"))
    }

    @Test fun otherSuffixesStay() {
        assertEquals("Lampada da tavolo - Rossa", title("Lampada da tavolo - Rossa"))
        assertEquals("Lampada | Leroy Merlin", title("Lampada | Leroy Merlin"))
        // Il nome del negozio dentro una parola non conta.
        assertEquals("Tazza - Subitosa", title("Tazza - Subitosa"))
        // Amazon ha le sue regole («: Amazon.it: …»): un marchio con «Amazon» nel nome resta.
        assertEquals("Cavo USB - Amazon Basics", title("Cavo USB - Amazon Basics"))
    }
}
