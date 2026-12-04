package it.daybriefing.app.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Riprogrammazione dopo avvio dell'app, riavvio del telefono, cambio d'ora e ripristino (consolidamento, capitolo 6):
 * una funzione sola, con le differenze volute scritte in [reschedulePlan]. Questo test le fissa com'erano prima
 * dell'unione (`DaybriefingApp.onCreate`, `BootReceiver`, `BackupViewModel.afterRestore`).
 */
class ReschedulePlanTest {

    @Test
    fun appStartKeepsTheDailyWorkAndChecksParcels() {
        val p = reschedulePlan(RescheduleCause.APP_START)
        assertTrue(p.notifyMissedNotes)
        assertTrue(p.parcels)
        assertEquals(DailyWork.KEEP_EXISTING, p.daily)
    }

    @Test
    fun phoneRestartRedoesOnlyTheAlarms() {
        // WorkManager tiene i suoi lavori dopo il riavvio: spedizioni, scadenze e «Buongiorno» non si toccano.
        for (cause in listOf(RescheduleCause.PHONE_RESTART, RescheduleCause.EXACT_ALARMS_PERMISSION)) {
            val p = reschedulePlan(cause)
            assertTrue(p.notifyMissedNotes)
            assertFalse(p.parcels)
            assertEquals(DailyWork.UNTOUCHED, p.daily)
        }
    }

    @Test
    fun clockChangeRealignsTheDailyWork() {
        val p = reschedulePlan(RescheduleCause.CLOCK_CHANGED)
        assertTrue(p.notifyMissedNotes)
        assertFalse(p.parcels)
        assertEquals(DailyWork.REALIGN, p.daily)
    }

    @Test
    fun restoreFollowsTheRestoredSettings() {
        val p = reschedulePlan(RescheduleCause.RESTORE, notesRestored = false)
        assertTrue(p.notifyMissedNotes)
        assertTrue(p.parcels)
        assertEquals(DailyWork.FROM_SETTINGS, p.daily)
    }

    @Test
    fun restoredNotesDropPastRemindersWithoutNotifying() {
        // Scelta dell'utente del 18/11/2026: i promemoria vecchi di un backup sono già suonati sul telefono di prima.
        assertFalse(reschedulePlan(RescheduleCause.RESTORE, notesRestored = true).notifyMissedNotes)
        // Fuori dal ripristino le note restano quelle del telefono: un promemoria passato avvisa in ritardo.
        for (cause in RescheduleCause.entries.filter { it != RescheduleCause.RESTORE }) {
            assertTrue(reschedulePlan(cause, notesRestored = true).notifyMissedNotes)
        }
    }
}
