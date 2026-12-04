package it.daybriefing.app.data.theme

import org.junit.Assert.assertEquals
import org.junit.Test

/** Nomi dei temi importati: un doppione prende il primo numero libero (collaudo giro 10, visto durante 17.14). */
class ThemeNamesTest {
    @Test fun freeNameStaysAsItIs() {
        assertEquals("Blu", ThemeCatalog.uniqueName("Blu", setOf("Notte")))
    }

    @Test fun eachDuplicateGetsTheNextFreeNumber() {
        assertEquals("Blu (2)", ThemeCatalog.uniqueName("Blu", setOf("Blu")))
        // Prima il secondo doppione diventava di nuovo «Blu (2)».
        assertEquals("Blu (3)", ThemeCatalog.uniqueName("Blu", setOf("Blu", "Blu (2)")))
        // Un file con «Blu (2)» non diventa «Blu (2) (2)».
        assertEquals("Blu (3)", ThemeCatalog.uniqueName("Blu (2)", setOf("Blu", "Blu (2)")))
    }
}
