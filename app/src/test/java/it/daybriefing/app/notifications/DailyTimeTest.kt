package it.daybriefing.app.notifications

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime

class DailyTimeTest {

    private val rome = ZoneId.of("Europe/Rome")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0) = ZonedDateTime.of(y, mo, d, h, mi, s, 0, rome)

    @Test
    fun beforeTheChosenTime_isToday() {
        assertEquals(at(2026, 11, 18, 9, 0), DailyTime.next(at(2026, 11, 18, 7, 0), 9, 0))
    }

    @Test
    fun atOrAfterTheChosenTime_isTomorrow() {
        assertEquals(at(2026, 11, 19, 9, 0), DailyTime.next(at(2026, 11, 18, 9, 0), 9, 0))
        assertEquals(at(2026, 11, 19, 9, 0), DailyTime.next(at(2026, 11, 18, 9, 0, 5), 9, 0))
    }

    @Test
    fun nextMidnight_forTheWidgets() {
        // L'aggiornamento dei widget a mezzanotte (revisione, punto 115): un attimo prima è la mezzanotte che arriva;
        // quando suona (00:00 o un po' dopo) la prossima è quella del giorno dopo, mai di nuovo subito.
        assertEquals(at(2026, 11, 27, 0, 0), DailyTime.next(at(2026, 11, 26, 23, 59, 59), 0, 0))
        assertEquals(at(2026, 11, 28, 0, 0), DailyTime.next(at(2026, 11, 27, 0, 0), 0, 0))
        assertEquals(at(2026, 11, 28, 0, 0), DailyTime.next(at(2026, 11, 27, 0, 0, 3), 0, 0))
        // Fine mese e fine anno.
        assertEquals(at(2027, 1, 1, 0, 0), DailyTime.next(at(2026, 12, 31, 20, 0), 0, 0))
    }

    @Test
    fun followsTheEndOfSummerTime() {
        // 25 ottobre 2026: le 3:00 tornano le 2:00. Dal giro delle 9:00 del giorno prima alle 9:00 passano 25 ore.
        val now = at(2026, 10, 24, 9, 0)
        val next = DailyTime.next(now, 9, 0)
        assertEquals(at(2026, 10, 25, 9, 0), next)
        assertEquals(Duration.ofHours(25), Duration.between(now, next))
    }

    @Test
    fun followsTheStartOfSummerTime() {
        // 29 marzo 2026: le 2:00 diventano le 3:00. Dalle 9:00 alle 9:00 passano 23 ore.
        val now = at(2026, 3, 28, 9, 0)
        val next = DailyTime.next(now, 9, 0)
        assertEquals(at(2026, 3, 29, 9, 0), next)
        assertEquals(Duration.ofHours(23), Duration.between(now, next))
    }

    @Test
    fun clockChange_realignsOnlyWithoutSkippingToday() {
        // Atterrati ad Atene alle 9:30, il giro delle 9:00 (di Roma) non ancora fatto: non si sposta a domani.
        assertEquals(false, DailyTime.realignOnClockChange(at(2026, 11, 18, 9, 30), 9, 0, doneToday = false))
        // Giro di oggi già fatto: si riallinea a domani.
        assertEquals(true, DailyTime.realignOnClockChange(at(2026, 11, 18, 9, 30), 9, 0, doneToday = true))
        // Orario di oggi ancora da venire: si riallinea a oggi.
        assertEquals(true, DailyTime.realignOnClockChange(at(2026, 11, 18, 8, 30), 9, 0, doneToday = false))
    }

    @Test
    fun aDelayedRunDoesNotMoveTheNextOne() {
        // Giro arrivato con 40 minuti di ritardo: il prossimo resta alle 9:00, non alle 9:40.
        assertEquals(at(2026, 11, 19, 9, 0), DailyTime.next(at(2026, 11, 18, 9, 40), 9, 0))
    }
}
