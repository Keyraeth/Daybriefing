package it.daybriefing.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** «ad» davanti ai nomi di persone e città che iniziano per «a» (giro 14, prova 6.4, scelta del 26/11/2026). */
class ItalianAdTest {

    @Test fun nameStartingWithA() {
        assertEquals("Devi 15,00 € ad Anna", ItalianAd.text("Devi 15,00 € a Anna", "Anna"))
        assertEquals("Promemoria inviato ad Anna", ItalianAd.text("Promemoria inviato a Anna", "Anna"))
        assertEquals("Pioggia prevista ad Aosta tra circa 5 minuti.", ItalianAd.text("Pioggia prevista a Aosta tra circa 5 minuti.", "Aosta"))
    }

    @Test fun capitalAAtTheStartOfTheSentence() {
        assertEquals("Ad Ancona adesso ci sono 12 gradi.", ItalianAd.text("A Ancona adesso ci sono 12 gradi.", "Ancona"))
    }

    @Test fun otherNamesStayAsTheyAre() {
        assertEquals("Devi 15,00 € a Luca", ItalianAd.text("Devi 15,00 € a Luca", "Luca"))
        assertEquals("A Milano adesso ci sono 12 gradi.", ItalianAd.text("A Milano adesso ci sono 12 gradi.", "Milano"))
    }

    @Test fun onlyTheNameAfterTheWordA() {
        // Il nome all'inizio della frase non ha «a» davanti; quello dopo «a» sì.
        assertEquals("Anna deve 5,00 € a Luca", ItalianAd.text("Anna deve 5,00 € a Luca", "Anna", "Luca"))
        assertEquals("Luca deve 5,00 € ad Andrea", ItalianAd.text("Luca deve 5,00 € a Andrea", "Luca", "Andrea"))
        assertEquals("Andrea ha dato 5,00 € ad Anna: pari.", ItalianAd.text("Andrea ha dato 5,00 € a Anna: pari.", "Andrea", "Anna"))
    }

    @Test fun aInsideAWordIsNotTouched() {
        assertEquals("Prevista Anna", ItalianAd.text("Prevista Anna", "Anna"))
    }

    @Test fun lowercaseAndAccentedNames() {
        assertEquals("Promemoria inviato ad anna", ItalianAd.text("Promemoria inviato a anna", "anna"))
        assertEquals("Promemoria inviato ad Ágata", ItalianAd.text("Promemoria inviato a Ágata", "Ágata"))
    }

    @Test fun blankNameAndEnglishTextStayAsTheyAre() {
        assertEquals("Promemoria inviato a ", ItalianAd.text("Promemoria inviato a ", ""))
        assertEquals("Reminder sent to Anna", ItalianAd.text("Reminder sent to Anna", "Anna"))
    }
}
