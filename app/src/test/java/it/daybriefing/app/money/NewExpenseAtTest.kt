package it.daybriefing.app.money

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

/** Data proposta per una spesa nuova (revisione, punti 102 e 114). */
class NewExpenseAtTest {
    @Test
    fun currentMonthUsesTheDayOfTheAppWithTheRealTime() {
        // 'Oggi' mostra ancora il 27, l'orologio è già alle 00:00:10 del 28: si propone il 27 alle 00:00.
        val at = newExpenseAt(YearMonth.of(2026, 11), LocalDate.of(2026, 11, 27), LocalDateTime.of(2026, 11, 28, 0, 0, 10))
        assertEquals(LocalDateTime.of(2026, 11, 27, 0, 0, 10), at)
    }

    @Test
    fun currentMonthOnAnOrdinaryMomentIsNow() {
        val now = LocalDateTime.of(2026, 11, 26, 21, 15)
        assertEquals(now, newExpenseAt(YearMonth.of(2026, 11), LocalDate.of(2026, 11, 26), now))
    }

    @Test
    fun anotherMonthUsesItsLastDayAtNoon() {
        val at = newExpenseAt(YearMonth.of(2026, 9), LocalDate.of(2026, 11, 26), LocalDateTime.of(2026, 11, 26, 21, 15))
        assertEquals(LocalDateTime.of(2026, 9, 30, 12, 0), at)
    }

    @Test
    fun lastNightOfTheMonthStaysInTheMonthShown() {
        // Fine mese: 'Oggi' (e la scheda) ancora al 30/11, orologio al 1/12.
        val at = newExpenseAt(YearMonth.of(2026, 11), LocalDate.of(2026, 11, 30), LocalDateTime.of(2026, 12, 1, 0, 0, 5))
        assertEquals(LocalDateTime.of(2026, 11, 30, 0, 0, 5), at)
    }
}
