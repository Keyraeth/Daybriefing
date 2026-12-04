package it.daybriefing.app.backup

import it.daybriefing.app.R
import it.daybriefing.app.data.backup.BackupPart
import it.daybriefing.app.ui.Outcome
import org.junit.Assert.assertEquals
import org.junit.Test

/** Messaggio dopo «Ripristina backup» da file (revisione, punto 66, 19/11/2026). */
class RestoredMessageTest {
    private val label: (Int) -> String = { "L$it" }

    @Test
    fun onlyNotesNamesTheNotes() {
        // Prima: «Ripristinati: 0 scadenze, 0 medicine, 0 attività, 0 fonti, 0 città», senza le note.
        assertEquals(
            Outcome(R.string.backup_restored_one, listOf("L${R.string.backup_part_notes}")),
            restoredMessage(setOf(BackupPart.NOTES), label),
        )
    }

    @Test
    fun moreSectionsSaysHowMany() {
        // Quante sono, come plurale (revisione, punto 103, 25/11/2026).
        assertEquals(
            Outcome(R.plurals.backup_restored_many, listOf(3), quantity = 3),
            restoredMessage(setOf(BackupPart.NOTES, BackupPart.MONEY, BackupPart.DEADLINES), label),
        )
    }
}
