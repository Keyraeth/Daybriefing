package it.daybriefing.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

/**
 * La data di oggi dell'app (consolidamento, capitolo 5): una sola fonte, che cambia solo quando qualcuno la ricontrolla
 * ([Today.check]), con un orologio finto al posto di quello del telefono.
 */
class TodayTest {

    private val rome = ZoneId.of("Europe/Rome")
    private var clock = at(LocalDateTime.of(2026, 11, 24, 23, 59, 30), rome)
    private val today = Today { clock }

    private fun at(t: LocalDateTime, zone: ZoneId): Clock = Clock.fixed(t.atZone(zone).toInstant(), zone)

    @Test fun startsFromTheClock() {
        assertEquals(LocalDate.of(2026, 11, 24), today.date.value)
        assertEquals(LocalTime.of(23, 59, 30), today.time())
    }

    @Test fun sameDayIsNotAChange() {
        clock = at(LocalDateTime.of(2026, 11, 24, 23, 59, 59), rome)
        assertFalse(today.check())
        assertEquals(LocalDate.of(2026, 11, 24), today.date.value)
    }

    /** Passata la mezzanotte la data resta quella di ieri finché qualcuno non ricontrolla: poi cambia per tutti. */
    @Test fun midnightChangesTheDateOnlyWhenChecked() {
        clock = at(LocalDateTime.of(2026, 11, 25, 0, 0, 10), rome)
        assertEquals(LocalDate.of(2026, 11, 24), today.date.value)
        assertTrue(today.check())
        assertEquals(LocalDate.of(2026, 11, 25), today.date.value)
        assertFalse(today.check())
    }

    /** Il fuso si rilegge a ogni controllo: verso ovest a mezzanotte e mezza di Roma è ancora ieri. */
    @Test fun changingTheTimeZoneCanGoBackADay() {
        clock = at(LocalDateTime.of(2026, 11, 25, 0, 30), rome)
        assertTrue(today.check())
        clock = Clock.fixed(clock.instant(), ZoneId.of("Europe/London"))
        assertTrue(today.check())
        assertEquals(LocalDate.of(2026, 11, 24), today.date.value)
    }

    @Test fun shownMonthFollowsTheEndOfTheMonthWhenItWasTheCurrentOne() {
        val shown = YearMonth.of(2026, 11)
        assertEquals(YearMonth.of(2026, 12), Today.followingMonth(shown, LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 1)))
    }

    @Test fun shownMonthFollowsTheEndOfTheYear() {
        val shown = YearMonth.of(2026, 12)
        assertEquals(YearMonth.of(2027, 1), Today.followingMonth(shown, LocalDate.of(2026, 12, 31), LocalDate.of(2027, 1, 1)))
    }

    /** Un mese passato scelto dall'utente resta quello. */
    @Test fun anotherShownMonthStays() {
        val shown = YearMonth.of(2026, 10)
        assertEquals(shown, Today.followingMonth(shown, LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 1)))
    }

    @Test fun aDayChangeInsideTheMonthKeepsTheMonth() {
        val shown = YearMonth.of(2026, 11)
        assertEquals(shown, Today.followingMonth(shown, LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 25)))
    }
}
