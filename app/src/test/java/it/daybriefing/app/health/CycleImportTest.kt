package it.daybriefing.app.health

import it.daybriefing.app.data.health.CycleDay
import it.daybriefing.app.data.health.CycleImportPlan
import it.daybriefing.app.data.health.CycleMood
import it.daybriefing.app.data.health.CycleSymptom
import it.daybriefing.app.data.health.Period
import it.daybriefing.app.data.health.SimpleDesignPc
import it.daybriefing.app.data.health.SimpleDesignPc.NoteRow
import it.daybriefing.app.data.health.SimpleDesignPc.PeriodRow
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Importazione da «Il mio calendario mestruale» (23/11/2026). I casi ricalcano quelli visti nel file dell'utente
 * (stessi codici e stesse forme), con date e valori inventati: i dati veri sono di salute e non entrano nel progetto.
 */
class CycleImportTest {

    private fun zipWith(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> entries.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return out.toByteArray()
    }

    /** Come lo scrive l'altra app: intestazione Java, 12 byte suoi, poi lo ZIP a blocchi da 1024 (più uno corto). */
    private fun javaStream(payload: ByteArray): ByteArray {
        val data = byteArrayOf(-1, -1, -1, -1, 0, 0, 0, 1, 0, 0, 0, 0) + payload
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xAC.toByte(), 0xED.toByte(), 0, 5))
        var i = 0
        while (i < data.size) {
            val n = minOf(1024, data.size - i)
            if (n < 256) {
                out.write(0x77); out.write(n)
            } else {
                out.write(0x7A); out.write(byteArrayOf(0, 0, (n shr 8).toByte(), n.toByte()))
            }
            out.write(data, i, n)
            i += n
        }
        out.write(0x70) // un oggetto dopo i dati (TC_NULL): si ignora
        return out.toByteArray()
    }

    @Test
    fun theDatabaseIsFoundInsideTheJavaStream() {
        val db = "SQLite format 3".toByteArray() + ByteArray(3000) { (it % 251).toByte() }
        val file = javaStream(zipWith("1.timezone" to "{}".toByteArray(), "cloud.db" to db, "1.note" to ByteArray(10)))
        assertArrayEquals(db, SimpleDesignPc.cloudDb(SimpleDesignPc.unwrap(file)))
    }

    @Test(expected = SimpleDesignPc.NotRecognized::class)
    fun anotherFileIsRefused() {
        SimpleDesignPc.unwrap("{\"version\":1}".toByteArray())
    }

    @Test(expected = SimpleDesignPc.NotRecognized::class)
    fun aZipWithoutTheDatabaseIsRefused() {
        SimpleDesignPc.cloudDb(SimpleDesignPc.unwrap(javaStream(zipWith("1.period" to ByteArray(5)))))
    }

    @Test
    fun periodsTakeTheirLengthFromTheNumberWhateverItsSign() {
        val p = SimpleDesignPc.parse(
            listOf(
                PeriodRow(20250104, -3), PeriodRow(20250201, 3), PeriodRow(20241111, 0), PeriodRow(20250231, 2), PeriodRow(20250301, 40),
                // File rovinato: il valore più piccolo possibile resta negativo anche senza segno (revisione della tappa 2).
                PeriodRow(20250401, Int.MIN_VALUE),
            ),
            emptyList(),
        )
        assertEquals(
            listOf(
                Period(0, LocalDate.of(2024, 11, 11), LocalDate.of(2024, 11, 11)),
                Period(0, LocalDate.of(2025, 1, 4), LocalDate.of(2025, 1, 7)),
                Period(0, LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 4)),
                // Durata senza senso: si tiene l'inizio, la fine resta da segnare.
                Period(0, LocalDate.of(2025, 3, 1), null),
                Period(0, LocalDate.of(2025, 4, 1), null),
            ),
            p.periods,
        )
        assertEquals(1, p.unknownItems) // il 31 febbraio
    }

    @Test
    fun aDayKeepsSymptomsFlowMoodsTemperatureAndIntimacy() {
        val p = SimpleDesignPc.parse(
            emptyList(),
            listOf(
                NoteRow(20250130, temperature = 36.3, symptom = "26:3#21:4#24:2#53:3#99:1#", mood = "66,6,3,77", sextimes = 1),
                NoteRow(20250408, intimate = 1, condom = 1, sextimes = 2, organsm = 2),
                NoteRow(20250419, intimate = 1, condom = 0, sextimes = 1, organsm = 1, masturbate = 1),
                NoteRow(20250520, intimate = 1, condom = -1, sextimes = 1),
                // Giorno con «quante volte» 1 ma senza rapporto e senza altro: non entra.
                NoteRow(20250601, sextimes = 1),
            ),
        )
        assertEquals(4, p.days.size)
        val a = p.days[0]
        assertEquals(2, a.flow)
        assertEquals(mapOf(CycleSymptom.HEADACHE to 3, CycleSymptom.DIZZINESS to 4, CycleSymptom.MUCUS_CREAMY to 3), a.symptoms)
        assertEquals(setOf(CycleMood.SLEEPY, CycleMood.MELANCHOLIC, CycleMood.ANXIOUS), a.moods)
        assertEquals(36.3, a.temperature!!, 0.0)
        assertEquals(0, a.sex)
        assertNull(a.protectedSex)
        assertEquals(2, p.unknownItems) // il sintomo 99 e lo stato d'animo 77
        assertEquals(CycleDay(LocalDate.of(2025, 4, 8), sex = 2, protectedSex = true, orgasm = true), p.days[1])
        assertEquals(CycleDay(LocalDate.of(2025, 4, 19), sex = 1, protectedSex = false, orgasm = false, masturbation = true), p.days[2])
        assertEquals(CycleDay(LocalDate.of(2025, 5, 20), sex = 1), p.days[3])
    }

    @Test
    fun temperatureInFahrenheitIsConvertedAndNonsenseDropped() {
        assertEquals(36.5, SimpleDesignPc.celsius(97.7)!!, 0.0)
        assertNull(SimpleDesignPc.celsius(0.0))
        assertNull(SimpleDesignPc.celsius(12.0))
    }

    @Test
    fun importingKeepsWhatIsThereAndTwiceChangesNothing() {
        val parsed = SimpleDesignPc.parse(
            listOf(PeriodRow(20250104, -3), PeriodRow(20250201, 3)),
            listOf(NoteRow(20250105, symptom = "26:3"), NoteRow(20250110, intimate = 1, sextimes = 1)),
        )
        // L'utente aveva già segnato le mestruazioni di febbraio (un giorno dopo) e un sintomo il 5 gennaio.
        val mine = listOf(Period(7, LocalDate.of(2025, 2, 2), LocalDate.of(2025, 2, 5)))
        val myDays = mapOf(LocalDate.of(2025, 1, 5) to CycleDay(LocalDate.of(2025, 1, 5), symptoms = mapOf(CycleSymptom.HEADACHE to 1)))
        val plan = CycleImportPlan.of(parsed, mine, myDays)
        assertEquals(listOf(LocalDate.of(2025, 1, 4)), plan.periods.map { it.start })
        // Il 5 gennaio c'era già lo stesso sintomo (con l'intensità dell'utente): non cambia, non si riscrive.
        assertEquals(listOf(LocalDate.of(2025, 1, 10)), plan.days.map { it.date })
        assertEquals(2, plan.periodsInFile)
        assertEquals(LocalDate.of(2025, 1, 4), plan.first)
        // L'ultimo giorno è la fine delle ultime mestruazioni, non il loro inizio.
        assertEquals(LocalDate.of(2025, 2, 4), plan.last)
        // Dopo l'importazione, importare di nuovo non aggiunge niente.
        val after = CycleImportPlan.of(
            parsed,
            mine + plan.periods,
            myDays + plan.days.associateBy { it.date },
        )
        assertTrue(after.isEmpty)
    }
}
