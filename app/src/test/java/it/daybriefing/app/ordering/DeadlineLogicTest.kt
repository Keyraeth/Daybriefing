package it.daybriefing.app.ordering

import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.SectionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DeadlineLogicTest {

    private val today = LocalDate.of(2026, 11, 10)
    private fun d(id: Long, inDays: Long, notify: Int, repeat: Int = 0) =
        Deadline(id, "d$id", today.plusDays(inDays), notify, repeat)

    @Test
    fun windowIncludesOverdue_excludesFarAway() {
        assertTrue(d(1, 0, 0).isInWindow(today))      // oggi, avviso il giorno stesso
        assertTrue(d(2, 3, 3).isInWindow(today))      // esattamente al limite
        assertFalse(d(3, 4, 3).isInWindow(today))     // un giorno prima della finestra
        assertTrue(d(4, -2, 0).isInWindow(today))     // scaduta: resta visibile finché non è fatta
    }

    @Test
    fun visibleAreSortedByDate() {
        val list = listOf(d(1, 2, 5), d(2, -1, 0), d(3, 30, 7), d(4, 0, 1))
        assertEquals(listOf(2L, 4L, 1L), Urgency.visibleDeadlines(list, today).map { it.id })
    }

    @Test
    fun urgencyScores() {
        assertNull(Urgency.deadlines(emptyList(), today)) // nessuna scadenza: sezione nascosta
        assertEquals(95, Urgency.deadlines(listOf(d(1, -1, 0)), today)!!.urgency)
        assertEquals(90, Urgency.deadlines(listOf(d(1, 0, 0)), today)!!.urgency)
        assertEquals(65, Urgency.deadlines(listOf(d(1, 1, 3)), today)!!.urgency)
        val quiet = Urgency.deadlines(listOf(d(1, 30, 3)), today)!!
        assertTrue(quiet.completed)
        assertEquals(SectionType.DEADLINES, quiet.type)
    }

    @Test
    fun recurrenceAdvancesByMonths_clampingMonthEnd() {
        val endOfJan = Deadline(1, "x", LocalDate.of(2027, 1, 31), 3, repeatMonths = 1)
        assertEquals(LocalDate.of(2027, 2, 28), endOfJan.nextDueDate())
        val biennial = Deadline(2, "x", LocalDate.of(2026, 11, 10), 14, repeatMonths = 24)
        assertEquals(LocalDate.of(2028, 11, 10), biennial.nextDueDate())
        assertNull(d(3, 0, 0).nextDueDate())
    }

    @Test
    fun repeatsEveryNDaysOrWeeks() {
        val weekly = Deadline(3, "x", LocalDate.of(2026, 11, 10), 1, repeatDays = 7)
        assertEquals(LocalDate.of(2026, 11, 17), weekly.nextDueDate())
        assertEquals(true, weekly.isRecurring)
        val tenDays = Deadline(4, "x", LocalDate.of(2026, 11, 25), 1, repeatDays = 10)
        assertEquals(LocalDate.of(2026, 12, 5), tenDays.nextDueDate())
        // I mesi hanno la precedenza (come salvato dall'editor).
        assertEquals(LocalDate.of(2026, 12, 10), Deadline(5, "x", LocalDate.of(2026, 11, 10), 1, repeatMonths = 1, repeatDays = 7).nextDueDate())
    }

    /** Scadenza mensile del 31: dopo un mese corto torna al 31 (prima restava al 28 per sempre). */
    @Test
    fun monthlyDeadlineGoesBackToTheChosenDay() {
        val jan = Deadline(1, "Affitto", LocalDate.of(2027, 1, 31), 3, repeatMonths = 1, monthDay = 31)
        assertEquals(LocalDate.of(2027, 2, 28), jan.nextDueDate())
        val feb = jan.copy(dueDate = LocalDate.of(2027, 2, 28))
        assertEquals(LocalDate.of(2027, 3, 31), feb.nextDueDate())
        assertEquals(LocalDate.of(2027, 4, 30), feb.dateAfter(2))
        assertEquals(LocalDate.of(2027, 2, 28), feb.dateAfter(0))
        // Anno bisestile e scadenza del 30.
        assertEquals(LocalDate.of(2028, 2, 29), Deadline(2, "x", LocalDate.of(2028, 1, 30), 1, repeatMonths = 1, monthDay = 30).nextDueDate())
        // Ogni 2 mesi dal 31 dicembre.
        assertEquals(LocalDate.of(2027, 2, 28), Deadline(3, "x", LocalDate.of(2026, 12, 31), 1, repeatMonths = 2, monthDay = 31).nextDueDate())
    }

    /** Scadenze nate prima che il giorno venisse salvato (monthDay = 0): vale il giorno della data, come prima. */
    @Test
    fun withoutAChosenDayTheCurrentDayIsUsed() {
        assertEquals(LocalDate.of(2027, 3, 28), Deadline(1, "x", LocalDate.of(2027, 2, 28), 1, repeatMonths = 1).nextDueDate())
        assertEquals(LocalDate.of(2027, 2, 28), Deadline(2, "x", LocalDate.of(2027, 1, 31), 1, repeatMonths = 1).nextDueDate())
        assertNull(Deadline(3, "x", LocalDate.of(2027, 1, 31), 1).nextDueDate())
    }
}
