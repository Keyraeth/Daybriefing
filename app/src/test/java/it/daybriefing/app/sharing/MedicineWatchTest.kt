package it.daybriefing.app.sharing

import it.daybriefing.app.data.sharing.MedicineWatch
import it.daybriefing.app.data.sharing.ShareGroup
import it.daybriefing.app.data.sharing.ShareMember
import it.daybriefing.app.data.sharing.SharedArea
import it.daybriefing.app.model.Dose
import it.daybriefing.app.model.Medicine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    // ---------------- Quando leggere il server ----------------

    private val today = LocalDate.of(2026, 12, 6)
    private fun at(h: Int, m: Int = 0) = LocalTime.of(h, m)
    private fun min(h: Int, m: Int = 0) = h * 60 + m

    /** Letta alle [readH]:[readM] con attesa 30 minuti e la dose delle 9:00 ancora da segnare. */
    private fun plan(readH: Int, readM: Int = 0, open: List<Int> = listOf(min(9)), grace: Int = 30, day: LocalDate = today) =
        MedicineWatch.Plan("a", day.toEpochDay(), min(readH, readM), grace, open)

    @Test
    fun readsWhenNothingIsKnownYet() {
        assertTrue(MedicineWatch.needsRead(null, today, at(3), 30))
    }

    @Test
    fun readsWhenADoseReachesItsWait() {
        assertFalse(MedicineWatch.needsRead(plan(8), today, at(9, 15), 30))
        assertFalse(MedicineWatch.needsRead(plan(8), today, at(9, 29), 30))
        assertTrue(MedicineWatch.needsRead(plan(8), today, at(9, 30), 30))
        // Anche se il controllo arriva in ritardo (telefono addormentato).
        assertTrue(MedicineWatch.needsRead(plan(8), today, at(9, 50), 30))
    }

    @Test
    fun doesNotReadAgainForADoseAlreadyLookedAt() {
        // Letta alle 9:30: la dose delle 9:00 è già stata guardata (avvisata o segnata).
        assertFalse(MedicineWatch.needsRead(plan(9, 30), today, at(9, 45), 30))
        assertFalse(MedicineWatch.needsRead(plan(9, 30, open = emptyList()), today, at(11, 0), 30))
    }

    @Test
    fun readsAgainEveryTwoHoursForChangesOfTheOtherPerson() {
        assertFalse(MedicineWatch.needsRead(plan(10, open = emptyList()), today, at(11, 59), 30))
        assertTrue(MedicineWatch.needsRead(plan(10, open = emptyList()), today, at(12, 0), 30))
    }

    @Test
    fun readsOnANewDayAfterAClockChangeOrWithADifferentWait() {
        assertTrue(MedicineWatch.needsRead(plan(23, open = emptyList(), day = today.minusDays(1)), today, at(0, 10), 30))
        assertTrue(MedicineWatch.needsRead(plan(10, open = emptyList()), today, at(9, 50), 30))
        assertTrue(MedicineWatch.needsRead(plan(8), today, at(8, 15), 60))
    }

    @Test
    fun lateEveningDosesDoNotCauseAReadForTomorrow() {
        assertFalse(MedicineWatch.needsRead(plan(23, 46, open = listOf(min(23, 50))), today, at(23, 59), 30))
    }

    @Test
    fun readsOnceMoreBeforeMidnight() {
        // Letta alle 22:00: una medicina aggiunta dopo, con la dose alle 22:30, si scopre prima che il giorno finisca.
        assertFalse(MedicineWatch.needsRead(plan(22, open = emptyList()), today, at(23, 44), 30))
        assertTrue(MedicineWatch.needsRead(plan(22, open = emptyList()), today, at(23, 50), 30))
        assertFalse(MedicineWatch.needsRead(plan(23, 45, open = emptyList()), today, at(23, 59), 30))
    }

    @Test
    fun aDoseReachingItsWaitExactlyAtTheReadIsNotReadAgain() {
        // Alle 9:30 `missed` ha già guardato la dose delle 9:00 (attesa 30 minuti).
        assertFalse(MedicineWatch.needsRead(plan(9, 30), today, at(9, 31), 30))
        assertTrue(MedicineWatch.needsRead(plan(9, 29), today, at(9, 31), 30))
    }

    private fun member(uid: String, name: String?, vararg areas: SharedArea) = ShareMember(uid, name, areas.toSet(), me = false, owner = false)
    private val me = ShareMember("io", "Io", emptySet(), me = true, owner = true)

    @Test
    fun onlyPeopleSurelyNotSharingWaitForTheNextRead() {
        val groups = listOf(
            ShareGroup("g1", members = listOf(me, member("meds", "Anna", SharedArea.MEDICINES), member("noMeds", "Luca", SharedArea.TASKS))),
            // Profilo non ancora arrivato: non si sa cosa condivide.
            ShareGroup("g2", members = listOf(me, member("unknown", null))),
        )
        val due = setOf("meds", "noMeds", "unknown", "gone")
        assertEquals(setOf("noMeds", "gone"), MedicineWatch.notSharing(due, groups))
    }

    @Test
    fun plansSurviveSavingAndReading() {
        val p = MedicineWatch.Plan("uidA", today.toEpochDay(), min(9, 30), 60, listOf(min(13), min(20, 15)))
        assertEquals(p, MedicineWatch.Plan.decode(p.encode()))
        val empty = p.copy(open = emptyList())
        assertEquals(empty, MedicineWatch.Plan.decode(empty.encode()))
        assertNull(MedicineWatch.Plan.decode("rotto"))
        assertNull(MedicineWatch.Plan.decode("a|x|1|30|"))
    }
}
