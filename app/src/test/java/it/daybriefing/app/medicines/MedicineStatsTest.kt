package it.daybriefing.app.medicines

import it.daybriefing.app.data.medicines.MedicinePlan
import it.daybriefing.app.data.medicines.MedicineStats
import it.daybriefing.app.model.Intake
import it.daybriefing.app.model.Medicine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

class MedicineStatsTest {

    private val today = LocalDate.of(2026, 11, 10)
    private val t8 = LocalTime.of(8, 0)
    private val t20 = LocalTime.of(20, 0)
    private val start = today.minusDays(6)

    private val a = Medicine(1, "A", "", listOf(t8, t20), addedAt = start.atStartOfDay())
    private val b = Medicine(2, "B", "", listOf(t8), addedAt = start.atStartOfDay())

    private fun took(id: Long, daysAgo: Long, t: LocalTime) = Intake(id, today.minusDays(daysAgo), t, Instant.EPOCH)

    // 6 giorni fa → ieri: A presa sempre 2 volte, tranne 3 giorni fa (solo mattina). B presa sempre. Oggi: solo A mattina.
    private val intakes = (1L..6L).flatMap { d ->
        listOfNotNull(took(1, d, t8), if (d != 3L) took(1, d, t20) else null, took(2, d, t8))
    } + took(1, 0, t8)

    @Test
    fun allMedicines() {
        val s = MedicineStats.compute(listOf(a, b), intakes, today)
        assertEquals(18, s.totalIntakes)
        assertEquals(5, s.successDays)
        assertEquals(1, s.missedDays)  // 3 giorni fa
        assertEquals(2, s.currentRun)  // ieri e l'altro ieri; oggi in corso non interrompe
        assertEquals(3, s.longestRun)  // 6, 5, 4 giorni fa
        assertEquals(2, s.days.getValue(today.minusDays(3)).taken) // A mattina + B
        assertEquals(3, s.days.getValue(today.minusDays(3)).scheduled)
    }

    @Test
    fun filterOnlyB() {
        val s = MedicineStats.compute(listOf(b), intakes, today)
        assertEquals(6, s.totalIntakes)
        assertEquals(6, s.successDays)
        assertEquals(0, s.missedDays)
        assertEquals(6, s.currentRun)
    }

    @Test
    fun dayDetail() {
        val d = MedicineStats.dosesOf(listOf(a, b), intakes, today.minusDays(3))
        assertEquals(3, d.size)
        assertNull(d.last { it.medicine.id == 1L }.intake) // la sera di A è saltata
    }

    // Cambio di piano oggi alle 15:00 (08:00 + 20:00 → 09:00 + 20:00): due periodi, lo storico resta com'era.
    private fun changedAt(cut: LocalTime, oldTimes: List<LocalTime>, newTimes: List<LocalTime>): Pair<Medicine, Medicine> {
        val old = Medicine(10, "C", "", oldTimes, addedAt = start.atStartOfDay())
        val (closed, next) = MedicinePlan.split(old, old.copy(times = newTimes), today.atTime(cut))
        return closed to next.copy(id = 11)
    }

    @Test
    fun planChangedTodayKeepsTheOldDosesUntilTheCut() {
        val (old, new) = changedAt(LocalTime.of(15, 0), listOf(t8, t20), listOf(LocalTime.of(9, 0), t20))
        val meds = listOf(old, new)
        val taken = listOf(took(10, 0, t8), took(10, 1, t8), took(10, 1, t20))
        assertEquals(listOf(10L to t8, 11L to t20), MedicineStats.dosesOf(meds, taken, today).map { it.medicine.id to it.time })
        assertNotNull(MedicineStats.dosesOf(meds, taken, today).first().intake) // 08:00 presa, della vecchia
        assertEquals(listOf(10L to t8, 10L to t20), MedicineStats.dosesOf(meds, taken, today.minusDays(1)).map { it.medicine.id to it.time })
        assertTrue(MedicineStats.compute(meds, taken, today).days.getValue(today.minusDays(1)).complete)
    }

    @Test
    fun aDoseAtTheExactMinuteOfTheCutCountsOnce() {
        val t15 = LocalTime.of(15, 0)
        val (old, new) = changedAt(t15, listOf(t8, t15), listOf(t15, t20))
        val doses = MedicineStats.dosesOf(listOf(old, new), emptyList(), today)
        assertEquals(listOf(10L to t8, 11L to t15, 11L to t20), doses.map { it.medicine.id to it.time })
    }
}
