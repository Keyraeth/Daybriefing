package it.daybriefing.app.tasks

import it.daybriefing.app.data.tasks.TaskStats
import it.daybriefing.app.model.TaskDef
import it.daybriefing.app.model.Todo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

class TaskStatsTest {

    private val today = LocalDate.of(2026, 11, 10) // martedì
    private fun day(back: Long) = today.minusDays(back)

    private val water = TaskDef(1, "Acqua", createdOn = day(9))
    private val stretch = TaskDef(2, "Stretching", createdOn = day(9))

    @Test
    fun runsCountOnlyCompleteDays_todayInProgressDoesNotBreak() {
        // Da 9 giorni fa a ieri: tutto fatto tranne 5 giorni fa (solo acqua). Oggi: niente ancora.
        val history = (1L..9L).associate { b ->
            day(b) to if (b == 5L) setOf(1L) else setOf(1L, 2L)
        }
        val s = TaskStats.compute(listOf(water, stretch), history, today)
        assertEquals(4, s.currentRun)  // ieri..4 giorni fa
        assertEquals(4, s.longestRun)  // 9..6 giorni fa = 4, 4..1 = 4
        assertFalse(s.days.last().complete) // oggi non ancora
        assertEquals(8, s.completeLast30)
        assertEquals(9, s.scheduledLast30) // oggi escluso perché in corso
        assertEquals(100, s.perTask[1L])
        assertEquals(88, s.perTask[2L]) // 8 su 9
    }

    @Test
    fun todayCountsWhenComplete() {
        val history = mapOf(day(1) to setOf(1L, 2L), today to setOf(1L, 2L))
        val s = TaskStats.compute(listOf(water.copy(createdOn = day(1)), stretch.copy(createdOn = day(1))), history, today)
        assertEquals(2, s.currentRun)
        assertTrue(s.days.last().complete)
    }

    @Test
    fun daysWithoutScheduledTasksAreNeutral() {
        // Solo nei feriali: il weekend in mezzo non interrompe la serie.
        val weekdaysOnly = TaskDef(
            3, "Lavoro",
            weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY),
            createdOn = LocalDate.of(2026, 11, 5), // giovedì
        )
        val done = listOf(5, 6, 9).associate { LocalDate.of(2026, 11, it) to setOf(3L) } // gio, ven, lun
        val s = TaskStats.compute(listOf(weekdaysOnly), done, today)
        assertEquals(3, s.currentRun)
    }

    @Test
    fun beforeCreationNothingCounts() {
        val s = TaskStats.compute(listOf(water.copy(createdOn = today)), emptyMap(), today)
        assertEquals(0, s.scheduledLast30)
        assertEquals(0, s.days.count { it.scheduled > 0 && it.date != today })
    }

    @Test
    fun deletedHabitKeepsItsPastDays() {
        // Stretching eliminato 3 giorni fa: prima resta nello storico (fatto o saltato), dopo non è più previsto.
        val deleted = stretch.copy(deletedOn = day(3))
        val history = (1L..9L).associate { b -> day(b) to if (b >= 4L) setOf(1L, 2L) else setOf(1L) }
        val s = TaskStats.compute(listOf(water, deleted), history, today)
        val byDate = s.days.associateBy { it.date }
        assertEquals(2, byDate.getValue(day(4)).scheduled) // c'era ancora: conta
        assertEquals(2, byDate.getValue(day(4)).done)
        assertEquals(listOf("Acqua", "Stretching"), byDate.getValue(day(4)).doneTitles) // il nome resta nel calendario
        assertEquals(listOf("Acqua"), byDate.getValue(today).notDoneTitles)
        assertEquals(1, byDate.getValue(day(3)).scheduled) // eliminato quel giorno: non più previsto
        assertTrue(byDate.getValue(day(1)).complete)
        assertEquals(9, s.currentRun) // eliminarlo non rompe la serie
        assertFalse(deleted.isDueOn(today))
    }

    @Test
    fun habitDoneBeforeItsCreationDayStillShowsItsName() {
        // Es. dati ripristinati da un backup: fatta 2 giorni fa ma creata oggi.
        val s = TaskStats.compute(listOf(water.copy(createdOn = today)), mapOf(day(2) to setOf(1L)), today)
        val d = s.days.single { it.date == day(2) }
        assertEquals(listOf("Acqua"), d.doneTitles)
        assertTrue(d.complete)
    }

    @Test
    fun calendarMonthWorksBeyondTheLast56Days() {
        // Calendario di agosto (tre mesi prima): prima le abitudini comparivano solo negli ultimi 56 giorni.
        val old = TaskDef(1, "Acqua", createdOn = LocalDate.of(2026, 7, 1), deletedOn = LocalDate.of(2026, 10, 1))
        val aug3 = LocalDate.of(2026, 8, 3)
        val days = TaskStats.between(listOf(old, stretch), mapOf(aug3 to setOf(1L)), LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 31))
        assertEquals(31, days.size)
        val d = days.associateBy { it.date }.getValue(aug3)
        assertEquals(1, d.scheduled) // l'abitudine eliminata a ottobre c'era; Stretching non ancora
        assertEquals(listOf("Acqua"), d.doneTitles)
        assertFalse(days.associateBy { it.date }.getValue(LocalDate.of(2026, 8, 4)).complete)
        // Stessi risultati delle statistiche, dove i giorni si sovrappongono.
        val s = TaskStats.compute(listOf(water, stretch), mapOf(day(2) to setOf(1L)), today)
        assertEquals(s.days.takeLast(5), TaskStats.between(listOf(water, stretch), mapOf(day(2) to setOf(1L)), day(4), today))
    }

    @Test
    fun undatedTodoIsNeverLateNorCarriedOver() {
        val t = Todo(1, "Finire il libro", day = day(5), undated = true)
        assertFalse(t.carriedOver(today))
        assertFalse(t.isLate(today, LocalTime.NOON))
        assertTrue(t.copy(undated = false).carriedOver(today))
    }
}
