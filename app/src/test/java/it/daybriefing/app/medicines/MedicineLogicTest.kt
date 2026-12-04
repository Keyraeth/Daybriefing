package it.daybriefing.app.medicines

import it.daybriefing.app.data.medicines.DoseCalculator
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.notifications.MedicineAlarms
import it.daybriefing.app.ordering.Urgency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class MedicineLogicTest {

    private val tuesday = LocalDate.of(2026, 11, 10) // martedì
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)

    private val vitD = Medicine(1, "Vitamina D", "1 compressa", listOf(t(8)))
    private val anti = Medicine(2, "Antistaminico", "1 compressa", listOf(t(8), t(20)), pillsLeft = 6, pillsPerDose = 1)
    private val weekend = Medicine(3, "Integratore", "", listOf(t(9)), weekdays = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY))

    @Test
    fun dosesOfTheDay_sortedByTime_respectingWeekdays() {
        val doses = DoseCalculator.dosesOn(tuesday, listOf(vitD, anti, weekend), taken = setOf(1L to 480))
        assertEquals(listOf("Antistaminico" to t(8), "Vitamina D" to t(8), "Antistaminico" to t(20)), doses.map { it.medicine.name to it.time })
        assertTrue(doses.first { it.medicine.id == 1L }.taken)
        assertFalse(doses.first { it.medicine.id == 2L }.taken)
    }

    @Test
    fun dosesBeforeTheMedicineWasAddedDoNotCount() {
        val addedThisEvening = anti.copy(addedAt = tuesday.atTime(12, 30))
        val today = DoseCalculator.dosesOn(tuesday, listOf(addedThisEvening), emptySet())
        assertEquals(listOf(t(20)), today.map { it.time }) // la dose delle 08:00 di oggi non esiste
        val tomorrow = DoseCalculator.dosesOn(tuesday.plusDays(1), listOf(addedThisEvening), emptySet())
        assertEquals(listOf(t(8), t(20)), tomorrow.map { it.time })
    }

    @Test
    fun stockInDays() {
        assertEquals(3, anti.daysOfStock()) // 6 pillole, 2 al giorno
        assertTrue(anti.lowStock)
        assertNull(vitD.daysOfStock())
        assertFalse(vitD.lowStock)
        // Solo nel weekend: 14 pillole durano 7 settimane = 49 giorni.
        assertEquals(49, weekend.copy(pillsLeft = 14).daysOfStock())
    }

    @Test
    fun lateAfterHalfAnHour() {
        val d = DoseCalculator.dosesOn(tuesday, listOf(vitD), emptySet()).single()
        assertFalse(d.isLate(t(8, 30)))
        assertTrue(d.isLate(t(8, 31)))
    }

    @Test
    fun urgency() {
        val meds = listOf(vitD)
        val pending = DoseCalculator.dosesOn(tuesday, meds, emptySet())
        assertEquals(85, Urgency.medicines(meds, pending, t(9))!!.urgency)      // in ritardo
        assertEquals(75, Urgency.medicines(meds, pending, t(7, 30))!!.urgency)  // entro un'ora
        assertEquals(40, Urgency.medicines(meds, pending, t(6))!!.urgency)      // più tardi
        val done = DoseCalculator.dosesOn(tuesday, meds, setOf(1L to 480))
        assertTrue(Urgency.medicines(meds, done, t(9))!!.completed)
        assertNull(Urgency.medicines(emptyList(), emptyList(), t(9)))
    }

    /** Dopo le 23:00 «fra un'ora» passa la mezzanotte (00:15): una dose delle 23:45 è lo stesso entro un'ora (punto 29). */
    @Test
    fun urgencyWithinAnHourLateInTheEvening() {
        val night = Medicine(4, "Melatonina", "", listOf(t(23, 45)))
        val pending = DoseCalculator.dosesOn(tuesday, listOf(night), emptySet())
        assertEquals(75, Urgency.medicines(listOf(night), pending, t(23, 15))!!.urgency)
        assertEquals(40, Urgency.medicines(listOf(night), pending, t(22, 30))!!.urgency) // ancora più di un'ora
    }

    @Test
    fun nextAlarm_todayOrNextScheduledDay() {
        val zone = ZoneId.of("Europe/Rome")
        val morning = tuesday.atTime(7, 0).atZone(zone)
        assertEquals(tuesday.atTime(8, 0).atZone(zone), MedicineAlarms.nextTrigger(vitD, t(8), morning))
        val evening = tuesday.atTime(21, 0).atZone(zone)
        assertEquals(tuesday.plusDays(1).atTime(8, 0).atZone(zone), MedicineAlarms.nextTrigger(vitD, t(8), evening))
        // Solo weekend: da martedì la prossima è sabato.
        assertEquals(LocalDate.of(2026, 11, 14).atTime(9, 0).atZone(zone), MedicineAlarms.nextTrigger(weekend, t(9), morning))
    }
}
