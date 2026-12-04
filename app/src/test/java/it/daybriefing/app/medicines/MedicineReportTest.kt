package it.daybriefing.app.medicines

import it.daybriefing.app.data.medicines.MedicineReport
import it.daybriefing.app.data.medicines.ReportLabels
import it.daybriefing.app.data.medicines.ReportRow
import it.daybriefing.app.model.Intake
import it.daybriefing.app.model.Medicine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class MedicineReportTest {
    private val today = LocalDate.of(2026, 11, 11)
    private val t8 = LocalTime.of(8, 0)
    private val labels = ReportLabels("T", "P", listOf("Data", "Orario", "Medicina", "Dose", "Stato", "Presa alle"), "Presa", "Saltata", "Al bisogno", "Da prendere", "S", "F")

    @Test
    fun rowsAndCsv() {
        val m = Medicine(1, "Vit \"D\"", "1 cp", listOf(t8), addedAt = today.minusDays(1).atStartOfDay())
        val at = today.minusDays(1).atTime(8, 12).atZone(ZoneId.systemDefault()).toInstant()
        val intakes = listOf(Intake(1, today.minusDays(1), t8, at))
        val rows = MedicineReport.rows(listOf(m), intakes, today.minusDays(1), today, today.atTime(12, 0))
        assertEquals(listOf(ReportRow.Status.TAKEN, ReportRow.Status.MISSED), rows.map { it.status })
        assertEquals(LocalTime.of(8, 12), rows[0].takenAt)
        val csv = MedicineReport.csv(rows, labels).lines()
        assertEquals("\"Data\";\"Orario\";\"Medicina\";\"Dose\";\"Stato\";\"Presa alle\"", csv[0])
        assertTrue(csv[1].contains("\"Vit \"\"D\"\"\"")) // virgolette raddoppiate
        assertTrue(csv[1].endsWith("\"08:12\""))
    }
}
