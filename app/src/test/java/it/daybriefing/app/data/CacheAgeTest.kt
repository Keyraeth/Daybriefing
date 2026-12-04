package it.daybriefing.app.data

import it.daybriefing.app.notifications.RainAlert
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Copie del meteo in memoria e orologio che torna indietro (revisione, punto 65). */
class CacheAgeTest {
    private val fiveMinutes = 5 * 60_000L

    @Test fun recentCopyIsFreshOldCopyIsNot() {
        assertTrue(CacheAge.fresh(savedAt = 1_000_000, now = 1_000_000 + 60_000, maxAgeMs = fiveMinutes))
        assertFalse(CacheAge.fresh(savedAt = 1_000_000, now = 1_000_000 + fiveMinutes, maxAgeMs = fiveMinutes))
    }

    @Test fun copySavedInTheFutureIsOld() {
        // Salvata alle 18:00 con l'orologio avanti, ora sono le 17:05: prima risultava fresca per un'ora.
        assertFalse(CacheAge.fresh(savedAt = 18 * 3_600_000L, now = 17 * 3_600_000L + 5 * 60_000L, maxAgeMs = fiveMinutes))
    }

    /** Pausa di 3 ore tra due avvisi di pioggia (revisione, punto 98). */
    @Test fun rainAlertPauseWithClockMovedBack() {
        val h = 3_600_000L
        assertTrue(RainAlert.paused(lastAt = 10 * h, now = 12 * h))
        assertFalse(RainAlert.paused(lastAt = 10 * h, now = 13 * h))
        // Avviso alle 18:00 con l'orologio avanti, ora sono le 12:00: prima nessun avviso fino alle 18:00.
        assertFalse(RainAlert.paused(lastAt = 18 * h, now = 12 * h))
    }
}
