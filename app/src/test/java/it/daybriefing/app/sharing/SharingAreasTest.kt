package it.daybriefing.app.sharing

import it.daybriefing.app.data.sharing.SharedArea
import it.daybriefing.app.data.sharing.SharedArea.*
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Rete del consolidamento (capitolo 1, 24/11/2026): un'area condivisibile nuova che non sta in `areaOrder` non
 * compare tra le scelte di «Cosa condividi» (`SharingSheet`) e nessuno se ne accorge.
 */
class SharingAreasTest {

    @Test fun everySharedAreaIsShownOnce() {
        assertEquals(SharedArea.entries.size, areaOrder.size)
        assertEquals(SharedArea.entries.toSet(), areaOrder.toSet())
    }

    /** L'ordine che si vede oggi: le parti della scheda Spese vicine, la salute in fondo. */
    @Test fun orderOfToday() {
        assertEquals(
            listOf(DEADLINES, TASKS, MONEY, SHOPPING, LOYALTY, DIET, RECIPES, PARCELS, PRICES, NOTES, MEDICINES, MOOD, CYCLE),
            areaOrder,
        )
    }
}
