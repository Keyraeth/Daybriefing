package it.daybriefing.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Promemoria delle cose da fare: suona ogni giorno all'orario scelto finché la cosa non è fatta. */
class TodoReminderTest {
    private val today = LocalDate.of(2026, 11, 17)
    private fun at(day: LocalDate, h: Int, m: Int = 0) = LocalDateTime.of(day, LocalTime.of(h, m))
    private fun todo(day: LocalDate, time: LocalTime? = LocalTime.of(17, 0), remind: Boolean = true, done: Boolean = false, undated: Boolean = false) =
        Todo(1, "Chiamare il dentista", day, time, remind, done, undated)

    @Test fun todayBeforeTheTimeRingsToday() {
        assertEquals(at(today, 17), todo(today).nextReminder(at(today, 9)))
    }

    @Test fun aFutureDayRingsThatDay() {
        assertEquals(at(today.plusDays(3), 17), todo(today.plusDays(3)).nextReminder(at(today, 20)))
    }

    /** Rimasta da ieri: prima non suonava più, nemmeno con un orario nuovo. */
    @Test fun carriedOverRingsTodayAtItsTime() {
        assertEquals(at(today, 17), todo(today.minusDays(1)).nextReminder(at(today, 9)))
        assertEquals(at(today, 18), todo(today.minusDays(4), LocalTime.of(18, 0)).nextReminder(at(today, 17, 30)))
    }

    @Test fun afterTheTimeItRingsTomorrow() {
        assertEquals(at(today.plusDays(1), 17), todo(today).nextReminder(at(today, 17)))
        assertEquals(at(today.plusDays(1), 17), todo(today.minusDays(1)).nextReminder(at(today, 21)))
    }

    @Test fun noReminderWhenDoneOffUndatedOrWithoutTime() {
        val now = at(today, 9)
        assertNull(todo(today, done = true).nextReminder(now))
        assertNull(todo(today, remind = false).nextReminder(now))
        assertNull(todo(today, undated = true).nextReminder(now))
        assertNull(todo(today, time = null).nextReminder(now))
    }
}
