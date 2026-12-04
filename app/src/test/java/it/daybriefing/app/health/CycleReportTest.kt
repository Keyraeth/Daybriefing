package it.daybriefing.app.health

import it.daybriefing.app.data.health.CycleDay
import it.daybriefing.app.data.health.CycleMood
import it.daybriefing.app.data.health.CycleReport
import it.daybriefing.app.data.health.CycleReport.PeriodMark
import it.daybriefing.app.data.health.CycleReportLabels
import it.daybriefing.app.data.health.CycleSymptom
import it.daybriefing.app.data.health.Period
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/** Resoconto del ciclo per il medico (23/11/2026): conti, giorni scelti e testo del CSV. */
class CycleReportTest {
    private fun d(m: Int, day: Int) = LocalDate.of(2026, m, day)

    private val periods = listOf(
        Period(1, d(1, 6), d(1, 9)),
        Period(2, d(2, 3), d(2, 6)),
        Period(3, d(3, 3), d(3, 3)),
        Period(4, d(5, 20), null), // dopo una pausa lunga (più di 60 giorni), ancora aperto
    )

    private val labels = CycleReportLabels(
        title = "T", period = "P", summary = "S", footer = "F", cyclesTitle = "C", cycleColumns = listOf("a", "b", "c", "d"),
        diaryTitle = "D", flow = "Flusso", flowLevels = listOf("Leggero", "Medio", "Abbondante", "Molto abbondante"),
        symptoms = "Sintomi", moods = "Stato d'animo", temperature = "Temperatura", masturbation = "Masturbazione", note = "Nota",
        withCondom = "con profilattico", withoutCondom = "senza profilattico", orgasmYes = "orgasmo", orgasmNo = "senza orgasmo",
        yes = "Sì", no = "No", sexTimes = { "rapporti: $it" },
        symptomName = { it.name.lowercase() }, moodName = { it.name.lowercase() },
        periodMark = { it.name.lowercase() },
        csvColumns = { intimacy -> listOf("data", "mestruazioni", "flusso", "sintomi", "umore", "temp") + (if (intimacy) listOf("r", "p", "o", "m") else emptyList()) + "nota" },
    )

    @Test
    fun cyclesCountToTheNextStartAndAveragesSkipNonsense() {
        val rows = CycleReport.cycles(periods, d(1, 1), d(12, 31))
        assertEquals(listOf(28, 28, 78, null), rows.map { it.cycleDays })
        assertEquals(listOf(4, 4, 1, null), rows.map { it.periodDays })
        val s = CycleReport.summary(rows)
        assertEquals(4, s.cycles)
        assertEquals(28, s.avgCycle) // il 78 (inizio dimenticato) non conta
        assertEquals(3, s.avgPeriod) // (4 + 4 + 1) / 3
        assertEquals(28, s.shortest)
        assertEquals(28, s.longest)
        // Solo i cicli che cominciano nel periodo scelto, ma la durata arriva fino al ciclo dopo.
        assertEquals(listOf(d(2, 3)), CycleReport.cycles(periods, d(2, 1), d(2, 28)).map { it.start })
        assertEquals(28, CycleReport.cycles(periods, d(2, 1), d(2, 28)).single().cycleDays)
    }

    @Test
    fun daysAreThePeriodDaysAndTheDiaryDays() {
        val diary = mapOf(
            d(1, 7) to CycleDay(d(1, 7), flow = 3),
            d(1, 20) to CycleDay(d(1, 20), symptoms = mapOf(CycleSymptom.HEADACHE to 2)),
            d(1, 25) to CycleDay(d(1, 25), sex = 1, protectedSex = false),
        )
        val all = CycleReport.dayRows(periods, diary, d(1, 1), d(1, 31), withIntimacy = true)
        assertEquals(listOf(d(1, 6), d(1, 7), d(1, 8), d(1, 9), d(1, 20), d(1, 25)), all.map { it.date })
        assertEquals(listOf(PeriodMark.START, PeriodMark.DURING, PeriodMark.DURING, PeriodMark.END, null, null), all.map { it.period })
        // Senza i rapporti, il giorno che aveva solo quelli sparisce.
        val noIntimacy = CycleReport.dayRows(periods, diary, d(1, 1), d(1, 31), withIntimacy = false)
        assertFalse(d(1, 25) in noIntimacy.map { it.date })
        // Mestruazioni di un giorno solo e mestruazioni ancora aperte (solo l'inizio: il resto sarebbe una stima).
        assertEquals(PeriodMark.SINGLE, CycleReport.dayRows(periods, emptyMap(), d(3, 1), d(3, 31), true).single().period)
        assertEquals(listOf(d(5, 20)), CycleReport.dayRows(periods, emptyMap(), d(5, 1), d(5, 31), true).map { it.date })
    }

    @Test
    fun dayTextAndCsvSayEverythingInOrder() {
        val day = CycleDay(
            d(1, 7), flow = 2, symptoms = mapOf(CycleSymptom.NAUSEA to 1, CycleSymptom.HEADACHE to 3), moods = setOf(CycleMood.SAD),
            temperature = 36.3, sex = 2, protectedSex = true, orgasm = false, masturbation = true, note = "riga 1\nriga 2",
        )
        assertEquals(
            "Flusso: Medio · Sintomi: headache +++, nausea + · Stato d'animo: sad · Temperatura: 36,3 °C · " +
                "rapporti: 2, con profilattico, senza orgasmo · Masturbazione · Nota: riga 1 riga 2",
            CycleReport.dayText(day, labels, Locale.ITALY),
        )
        val rows = CycleReport.dayRows(periods, mapOf(day.date to day), d(1, 6), d(1, 7), withIntimacy = true)
        val csv = CycleReport.csv(rows, labels, withIntimacy = true, locale = Locale.ITALY).lines()
        assertEquals("\"data\";\"mestruazioni\";\"flusso\";\"sintomi\";\"umore\";\"temp\";\"r\";\"p\";\"o\";\"m\";\"nota\"", csv[0])
        assertEquals("\"2026-01-06\";\"start\";\"\";\"\";\"\";\"\";\"\";\"\";\"\";\"\";\"\"", csv[1])
        assertEquals(
            "\"2026-01-07\";\"during\";\"Medio\";\"headache +++, nausea +\";\"sad\";\"36,3\";\"2\";\"Sì\";\"No\";\"Sì\";\"riga 1\nriga 2\"",
            csv.drop(2).joinToString("\n").trimEnd(),
        )
        // Senza rapporti: niente colonne dei rapporti.
        val short = CycleReport.csv(rows, labels, withIntimacy = false, locale = Locale.ITALY).lines()
        assertTrue(short[0].endsWith("\"temp\";\"nota\""))
        assertNull(rows.first().day)
    }
}
