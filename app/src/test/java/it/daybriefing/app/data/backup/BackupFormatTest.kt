package it.daybriefing.app.data.backup

import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * Backup scritto e letto a flusso (revisione del 17/11/2026, parte 3, punto 14): il file deve restare identico a
 * quello che si scriveva prima tutto in memoria, e i file vecchi si devono leggere ancora.
 */
class BackupFormatTest {

    private val backup = BackupFile(
        version = 1,
        createdAt = 1_763_400_000_000,
        parts = listOf("DEADLINES", "NOTES"),
        cities = emptyList(),
        useGps = false,
        settings = BackupSettings("DYNAMIC", "", "", true, 540, false, 480, false),
        deadlines = listOf(BDeadline(1, "Bollo «auto» · àèìòù €", 20_400, 7, 12, "CAR_TAX", 1, null, monthDay = 31)),
        medicines = emptyList(),
        intakes = emptyList(),
        tasks = emptyList(),
        completions = emptyList(),
        newsSources = emptyList(),
        noteAudio = listOf(BAudio("voice-a.m4a", "AAECAwQFBgcICQ==")),
    )

    // Come scriveva il backup prima del 18/11/2026: tutto il testo in memoria, poi i suoi byte.
    private val before = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private fun oldBytes(b: BackupFile) = before.encodeToString(BackupFile.serializer(), b).toByteArray(Charsets.UTF_8)

    @Test fun streamWritesExactlyWhatWasWrittenBefore() {
        val out = ByteArrayOutputStream()
        BackupManager.write(backup, out)
        assertArrayEquals(oldBytes(backup), out.toByteArray())
    }

    @Test fun fileWrittenBeforeReadsBackTheSame() {
        assertEquals(backup, BackupManager.decode(ByteArrayInputStream(oldBytes(backup))))
    }

    @Test fun veryOldFileWithoutNewFieldsStillReads() {
        // Un file con l'elenco delle parti ma senza i campi nati dopo (note vocali, giorno del mese delle scadenze,
        // promemoria dell'umore, diario del ciclo): oggi hanno un valore predefinito. Un campo sconosciuto si ignora.
        val text = """
            {"version":1,"createdAt":5,"parts":["DEADLINES"],"cities":[],"useGps":true,
             "settings":{"orderMode":"DYNAMIC","manualOrder":"","weights":"","remindersEnabled":true,"remindersMinute":540,
                         "morningEnabled":false,"morningMinute":480,"birthdaysEnabled":false},
             "deadlines":[{"id":3,"title":"Tasse","dueEpochDay":20500,"notifyDaysBefore":7,"repeatMonths":0,"category":"TAXES","createdAt":1,"completedAt":null}],
             "medicines":[],"intakes":[],"tasks":[],"completions":[],"newsSources":[],"campoSconosciuto":42}
        """.trimIndent()
        val read = BackupManager.decode(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
        assertEquals(listOf("DEADLINES"), read.parts)
        assertEquals("Tasse", read.deadlines.single().title)
        assertEquals(0, read.deadlines.single().monthDay)
        assertEquals(emptyList<BAudio>(), read.noteAudio)
        // Senza il promemoria dell'umore (file di prima del 21/11/2026): null, al ripristino resta quello del telefono.
        assertEquals(null, read.moodReminder)
        assertEquals(null, read.moodReminderMinute)
        // Senza il diario del ciclo (file di prima del 23/11/2026): null, al ripristino il diario sul telefono resta.
        assertEquals(null, read.cycleDays)
        // Senza «Meteo sempre in cima» (file di prima del 30/11/2026): acceso, come all'inizio.
        assertEquals(true, read.settings.weatherOnTop)
        // Senza l'invito alla recensione (file di prima del 02/12/2026): non risposto.
        assertEquals(false, read.settings.reviewInviteDone)
    }

    /** L'invito alla recensione già risposto entra nel backup (02/12/2026). */
    @Test fun reviewInviteDoneGoesThroughTheBackup() {
        val done = backup.copy(settings = backup.settings.copy(reviewInviteDone = true))
        val out = ByteArrayOutputStream()
        BackupManager.write(done, out)
        assertEquals(true, BackupManager.decode(ByteArrayInputStream(out.toByteArray())).settings.reviewInviteDone)
    }

    /** «Meteo sempre in cima» spento entra nel backup e torna spento (30/11/2026). */
    @Test fun weatherOnTopGoesThroughTheBackup() {
        val off = backup.copy(settings = backup.settings.copy(weatherOnTop = false))
        val out = ByteArrayOutputStream()
        BackupManager.write(off, out)
        assertEquals(false, BackupManager.decode(ByteArrayInputStream(out.toByteArray())).settings.weatherOnTop)
    }

    /**
     * Un file senza l'elenco delle parti (backup delle versioni di prova, fatti prima che si scegliessero le parti) non
     * si legge: si rifiuta con il messaggio di file non valido e sul telefono non cambia niente (scelta dell'utente del
     * 24/11/2026). Prima si leggeva come «tutto tranne i temi».
     */
    @Test fun fileWithoutPartsIsRefused() {
        val withoutParts = """
            {"version":1,"createdAt":5,"cities":[],"useGps":true,
             "settings":{"orderMode":"DYNAMIC","manualOrder":"","weights":"","remindersEnabled":true,"remindersMinute":540,
                         "morningEnabled":false,"morningMinute":480,"birthdaysEnabled":false},
             "deadlines":[],"medicines":[],"intakes":[],"tasks":[],"completions":[],"newsSources":[]}
        """.trimIndent()
        val withNullParts = withoutParts.replace("\"createdAt\":5,", "\"createdAt\":5,\"parts\":null,")
        for (text in listOf(withoutParts, withNullParts)) {
            assertThrows(BackupWithoutPartsException::class.java) {
                BackupManager.decode(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
            }
        }
    }

    /** Il diario del ciclo entra nel backup e torna uguale, compresi i valori «non detto» (null). */
    @Test fun cycleDiaryGoesThroughTheBackup() {
        val days = listOf(
            BCycleDay(20_415, flow = 3, symptoms = "HEADACHE:3,MUCUS_CREAMY:1", moods = "HAPPY", temperature = 36.45, sex = 2, protectedSex = false, orgasm = null, note = "àè «x»", at = 7),
            BCycleDay(20_416, masturbation = true),
        )
        val withDiary = backup.copy(parts = listOf("CYCLE"), cycleDays = days)
        val out = ByteArrayOutputStream()
        BackupManager.write(withDiary, out)
        val read = BackupManager.decode(ByteArrayInputStream(out.toByteArray()))
        assertEquals(days, read.cycleDays)
    }

    /** Il promemoria serale dell'umore entra nel backup e torna uguale (revisione, punto 63). */
    @Test fun moodReminderGoesThroughTheBackup() {
        val withReminder = backup.copy(moodReminder = true, moodReminderMinute = 22 * 60 + 15)
        val out = ByteArrayOutputStream()
        BackupManager.write(withReminder, out)
        val read = BackupManager.decode(ByteArrayInputStream(out.toByteArray()))
        assertEquals(true, read.moodReminder)
        assertEquals(22 * 60 + 15, read.moodReminderMinute)
    }
}
