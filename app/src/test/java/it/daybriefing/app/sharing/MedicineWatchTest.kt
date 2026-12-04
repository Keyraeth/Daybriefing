package it.daybriefing.app.sharing

import it.daybriefing.app.data.sharing.MedicineWatch
import it.daybriefing.app.model.Dose
import it.daybriefing.app.model.Medicine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class MedicineWatchTest {
    private val med = Medicine(1, "Vitamina D", "1", listOf(LocalTime.of(9, 0)))
    private fun dose(h: Int, m: Int = 0, taken: Boolean = false) = Dose(med, LocalTime.of(h, m), taken)

    @Test
    fun alertsOnlyAfterTheChosenWait() {
        val doses = listOf(dose(9), dose(13), dose(8, taken = true))
        assertEquals(emptyList<Dose>(), MedicineWatch.missed(doses, LocalTime.of(9, 29), 30))
        assertEquals(listOf(dose(9)), MedicineWatch.missed(doses, LocalTime.of(9, 30), 30))
        assertEquals(listOf(dose(9), dose(13)), MedicineWatch.missed(doses, LocalTime.of(15, 0), 120))
    }

    @Test
    fun lateEveningDosesDoNotWrapToTheMorning() {
        // 23:50 + 30 minuti sarebbe domani: oggi non si avvisa (né alle 23:55, né subito dopo mezzanotte).
        assertEquals(emptyList<Dose>(), MedicineWatch.missed(listOf(dose(23, 50)), LocalTime.of(23, 55), 30))
    }

    @Test
    fun keysAreDifferentPerPersonDayAndDose() {
        val today = LocalDate.of(2026, 11, 13)
        assertNotEquals(MedicineWatch.key("a", today, dose(9)), MedicineWatch.key("b", today, dose(9)))
        assertNotEquals(MedicineWatch.key("a", today, dose(9)), MedicineWatch.key("a", today.plusDays(1), dose(9)))
        assertNotEquals(MedicineWatch.key("a", today, dose(9)), MedicineWatch.key("a", today, dose(13)))
    }
}
