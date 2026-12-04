package it.daybriefing.app.medicines

import it.daybriefing.app.data.medicines.DoseCalculator
import it.daybriefing.app.data.medicines.MedicineStats
import it.daybriefing.app.model.Intake
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.notifications.MedicineAlarms
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

class MedicineScheduleTest {
    private val today = LocalDate.of(2026, 11, 11)
    private val t8 = LocalTime.of(8, 0)
    private val added = today.minusDays(10).atStartOfDay()

    @Test
    fun everyOtherDayFromFirstDay() {
        val m = Medicine(1, "A", "", listOf(t8), everyDays = 2, startDate = today, addedAt = added)
        assertTrue(m.isScheduledOn(today))
        assertFalse(m.isScheduledOn(today.plusDays(1)))
        assertTrue(m.isScheduledOn(today.plusDays(2)))
        assertFalse(m.isScheduledOn(today.minusDays(2))) // prima dell'inizio
    }

    @Test
    fun therapyWithEndDate() {
        val m = Medicine(1, "Antibiotico", "", listOf(t8), startDate = today, endDate = today.plusDays(6), addedAt = added)
        assertTrue(m.isScheduledOn(today.plusDays(6)))
        assertFalse(m.isScheduledOn(today.plusDays(7)))
        assertTrue(m.isFinished(today.plusDays(7)))
        // 7 pillole per 7 giorni: non serve ricomprarle anche se "finiscono".
        assertFalse(m.copy(pillsLeft = 7).isLowStock(today))
        assertTrue(m.copy(endDate = null, pillsLeft = 3).isLowStock(today))
    }

    @Test
    fun asNeededHasNoDosesButCountsIntakes() {
        val prn = Medicine(2, "Antidolorifico", "", emptyList(), asNeeded = true, addedAt = added, pillsLeft = 4)
        assertTrue(DoseCalculator.dosesOn(today, listOf(prn), emptySet()).isEmpty())
        val intakes = listOf(Intake(2, today, LocalTime.of(14, 3), Instant.EPOCH))
        val s = MedicineStats.compute(listOf(prn), intakes, today)
        assertEquals(1, s.totalIntakes)
        assertEquals(0, s.missedDays)
        assertEquals(1, MedicineStats.dosesOf(listOf(prn), intakes, today).size)
        assertTrue(prn.isLowStock(today)) // 4 dosi o meno
    }

    /** Revisione, punto 92: cambiando l'orario senza storico (stesso id) la sveglia dell'orario vecchio restava. */
    @Test
    fun alarmsOfRemovedTimesAreTurnedOff() {
        val t21 = LocalTime.of(21, 0)
        val t22 = LocalTime.of(22, 0)
        val before = Medicine(1, "A", "", listOf(t8, t21), addedAt = added)
        // Stesso id (nessuna dose segnata): si spengono solo gli orari tolti.
        assertEquals(listOf(t21), MedicineAlarms.timesToTurnOff(before, before.copy(times = listOf(t8, t22))))
        assertTrue(MedicineAlarms.timesToTurnOff(before, before.copy(name = "B")).isEmpty())
        // Terapia nuova (id nuovo, cambio di piano con storico): tutti gli orari della vecchia.
        assertEquals(listOf(t8, t21), MedicineAlarms.timesToTurnOff(before, before.copy(id = 2)))
    }

    @Test
    fun stockAccountsForEveryOtherDay() {
        val m = Medicine(1, "A", "", listOf(t8), everyDays = 2, pillsLeft = 10, addedAt = added)
        assertEquals(20, m.daysOfStock())
    }
}
