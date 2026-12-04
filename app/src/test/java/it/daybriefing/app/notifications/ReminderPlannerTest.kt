package it.daybriefing.app.notifications

import it.daybriefing.app.model.Deadline
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ReminderPlannerTest {

    private val today = LocalDate.of(2026, 11, 10)
    private fun d(id: Long, inDays: Long, notify: Int) = Deadline(id, "d$id", today.plusDays(inDays), notify)

    @Test
    fun remindsAtWindowStart_onTheDay_andDayAfter() {
        val list = listOf(
            d(1, 7, 7),   // entra oggi nella finestra → sì
            d(2, 5, 7),   // già nella finestra da due giorni → no (avvisata quando è entrata)
            d(3, 0, 3),   // oggi → sì
            d(4, -1, 0),  // scaduta ieri e non fatta → sì
            d(5, -3, 0),  // scaduta da giorni → no (resta evidenziata nell'app, senza insistere)
            d(6, 30, 7),  // lontana → no
        )
        assertEquals(listOf(4L, 3L, 1L), ReminderPlanner.remindersFor(list, today).map { it.deadline.id })
    }

    @Test
    fun sameDayOnlyDeadlineIsNotRemindedTwice() {
        // notifyDaysBefore = 0: finestra e giorno stesso coincidono → un solo avviso.
        assertEquals(1, ReminderPlanner.remindersFor(listOf(d(1, 0, 0)), today).size)
    }
}
