package it.daybriefing.app.backup

import it.daybriefing.app.R
import it.daybriefing.app.dashboard.DashboardEvent
import it.daybriefing.app.data.backup.BackupManager
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

/**
 * Backup di Google Drive che non si riesce a leggere (revisione, punto 95; scelta dell'utente del 25/11/2026): un file
 * rovinato dà «File non valido», come dal selettore dei file; «Google Drive non è disponibile» resta solo per la rete e
 * Drive. Prima solo un file senza l'elenco delle parti era «File non valido» e gli altri errori di lettura finivano nel
 * messaggio di Drive, con il testo tecnico dell'errore (che può contenere un pezzo del file).
 */
class DriveReadFailureTest {

    private fun readError(text: String): Throwable =
        runCatching { BackupManager.decode(text.byteInputStream()) }.exceptionOrNull() ?: error("letto senza errori: $text")

    private val invalid = DashboardEvent.BackupMessage(R.string.backup_import_failed, toast = true)

    @Test fun aDamagedFileIsAnInvalidFile() {
        // Non è JSON, JSON tagliato a metà, versione sconosciuta, senza l'elenco delle parti.
        listOf(
            "questo non è un backup",
            """{"version":1,"createdAt":1,"parts":["NOTES"],"cities":[""",
            """{"version":2,"createdAt":1,"parts":["NOTES"],"cities":[],"useGps":false,"settings":{"orderMode":"","manualOrder":"","weights":"","remindersEnabled":false,"remindersMinute":0,"morningEnabled":false,"morningMinute":0,"birthdaysEnabled":false},"deadlines":[],"medicines":[],"intakes":[],"tasks":[],"completions":[],"newsSources":[]}""",
            """{"version":1,"createdAt":1,"cities":[],"useGps":false,"settings":{"orderMode":"","manualOrder":"","weights":"","remindersEnabled":false,"remindersMinute":0,"morningEnabled":false,"morningMinute":0,"birthdaysEnabled":false},"deadlines":[],"medicines":[],"intakes":[],"tasks":[],"completions":[],"newsSources":[]}""",
        ).forEach { text -> assertEquals(text, invalid, driveReadFailure(readError(text))) }
    }

    @Test fun networkAndDriveErrorsStayDriveErrors() {
        assertEquals(
            DashboardEvent.BackupMessage(R.string.drive_error, listOf("Drive HTTP 503"), toast = true),
            driveReadFailure(IOException("Drive HTTP 503")),
        )
        assertEquals(DashboardEvent.BackupMessage(R.string.drive_error, listOf(""), toast = true), driveReadFailure(IOException()))
    }
}
