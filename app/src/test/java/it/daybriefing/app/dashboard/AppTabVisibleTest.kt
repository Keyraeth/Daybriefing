package it.daybriefing.app.dashboard

import it.daybriefing.app.data.settings.NavPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppTabVisibleTest {
    @Test
    fun allTabsByDefault() {
        assertEquals(AppTab.ORDER, AppTab.visible(emptySet()))
    }

    @Test
    fun hiddenTabsAreRemovedButTodayStays() {
        val tabs = AppTab.visible(setOf("NEWS", "MOOD", "TODAY", "UNKNOWN"))
        assertTrue(AppTab.TODAY in tabs)
        assertTrue(AppTab.NEWS !in tabs && AppTab.MOOD !in tabs)
        assertEquals(AppTab.entries.size - 2, tabs.size)
    }

    /** Ordine sullo schermo scelto dall'utente il 30/11/2026, per argomento. */
    @Test
    fun orderOnScreen() {
        assertEquals(
            listOf(
                AppTab.TODAY,
                AppTab.CALENDAR, AppTab.TASKS, AppTab.DEADLINES, AppTab.NOTES,
                AppTab.MONEY,
                AppTab.WEATHER, AppTab.NEWS,
                AppTab.MEDICINES, AppTab.MOOD, AppTab.CYCLE, AppTab.MONTH,
            ),
            AppTab.ORDER,
        )
    }

    /** Una scheda nuova aggiunta in fondo all'enum deve trovare posto anche nell'ordine sullo schermo. */
    @Test
    fun orderHasEveryTabOnce() {
        assertEquals(AppTab.entries.toSet(), AppTab.ORDER.toSet())
        assertEquals(AppTab.entries.size, AppTab.ORDER.size)
    }

    /**
     * Barra in basso di partenza (scelta dell'utente del 30/11/2026), nell'ordine sullo schermo: chi accende o spegne
     * una scheda della barra la vede rimettere in quell'ordine (`BarTabsChooser`), quindi la partenza deve seguirlo.
     */
    @Test
    fun defaultBar() {
        val bar = NavPrefs.DEFAULT_BAR.map { AppTab.valueOf(it) }
        assertEquals(listOf(AppTab.TODAY, AppTab.CALENDAR, AppTab.NOTES, AppTab.MONEY), bar)
        assertEquals(AppTab.ORDER.filter { it in bar }, bar)
        assertTrue(bar.size <= NavPrefs.MAX_BAR)
    }
}
