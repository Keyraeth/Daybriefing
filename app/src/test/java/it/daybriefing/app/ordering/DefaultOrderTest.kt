package it.daybriefing.app.ordering

import it.daybriefing.app.model.SectionType
import it.daybriefing.app.model.SectionType.*
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * L'ordine predefinito delle sezioni è l'elenco scritto `SectionOrdering.DEFAULT_ORDER` (dal consolidamento, capitolo
 * 4, 24/11/2026). Dal 30/11/2026 è quello approvato dall'utente: prima le cose della giornata, poi il resto. Deve
 * restare questo (una sezione nuova va dove la vuole l'utente, e qui insieme).
 */
class DefaultOrderTest {
    private val ofToday = listOf(WEATHER, MEDICINES, TASKS, DEADLINES, PARCELS, SHOPPING, DIET, CYCLE, MOOD, NEWS, PRICES)

    @Test fun defaultOrderOfToday() {
        assertEquals(ofToday, SectionOrdering.DEFAULT_ORDER)
        assertEquals(ofToday, OrderSettings().manualOrder)
        // Nessun ordine salvato (o salvato rovinato): l'ordine predefinito.
        assertEquals(ofToday, OrderSettingsCodec.decodeOrder(null))
        assertEquals(ofToday, OrderSettingsCodec.decodeOrder("???"))
    }

    /**
     * Rete (capitolo 4): l'ordine predefinito è un elenco scritto, non più l'ordine dell'enum. Una sezione nuova
     * dimenticata lì non comparirebbe mai con «Ordine fisso»: deve esserci, una volta sola, nel posto scelto.
     */
    @Test fun defaultOrderHasEverySectionOnce() {
        assertEquals(SectionType.entries.toSet(), SectionOrdering.DEFAULT_ORDER.toSet())
        assertEquals(SectionType.entries.size, SectionOrdering.DEFAULT_ORDER.size)
    }

    @Test fun movingFromTheDefaultKeepsTheOthersInPlace() {
        assertEquals(
            listOf(MEDICINES, WEATHER, TASKS, DEADLINES, PARCELS, SHOPPING, DIET, CYCLE, MOOD, NEWS, PRICES),
            OrderSettings().move(MEDICINES, -1).manualOrder,
        )
    }
}
