package it.daybriefing.app.agenda

import it.daybriefing.app.data.agenda.Agenda
import it.daybriefing.app.data.agenda.AgendaInputs
import it.daybriefing.app.data.agenda.AgendaKind
import it.daybriefing.app.data.shopping.ShoppingList
import it.daybriefing.app.model.Birthday
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.Todo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class AgendaTest {
    private val today = LocalDate.of(2026, 11, 11)

    @Test
    fun recurringDeadlineRepeatsInsideTheMonth() {
        val weekly = Deadline(1, "Spesa", LocalDate.of(2026, 11, 2), 0, repeatDays = 7)
        val dates = Agenda.occurrences(weekly, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30))
        assertEquals(listOf(2, 9, 16, 23, 30), dates.map { it.dayOfMonth })
    }

    @Test
    fun monthlyDeadlineKeepsTheDayAndDoesNotGoBackwards() {
        val monthly = Deadline(2, "Affitto", LocalDate.of(2026, 10, 31), 0, repeatMonths = 1)
        assertEquals(listOf(LocalDate.of(2026, 11, 30)), Agenda.occurrences(monthly, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
        assertTrue(Agenda.occurrences(monthly, LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30)).isEmpty())
    }

    @Test
    fun leapDayBirthdayFallsOnTheLastDayOfFebruary() {
        val days = Agenda.month(YearMonth.of(2027, 2), AgendaInputs(birthdays = listOf(Birthday("Ada", 2, 29, null))), today)
        assertEquals(1, days.getValue(LocalDate.of(2027, 2, 28)).birthdays.size)
    }

    @Test
    fun hiddenKindsAreLeftOut() {
        val inputs = AgendaInputs(
            deadlines = listOf(Deadline(3, "Bollo", LocalDate.of(2026, 11, 20), 3)),
            todos = listOf(Todo(4, "Dentista", LocalDate.of(2026, 11, 20))),
        )
        val all = Agenda.month(YearMonth.of(2026, 11), inputs, today).getValue(LocalDate.of(2026, 11, 20))
        assertEquals(1, all.deadlines.size)
        assertEquals(1, all.todos.size)
        val noTodos = Agenda.month(YearMonth.of(2026, 11), inputs, today, AgendaKind.entries.toSet() - AgendaKind.TODOS)
            .getValue(LocalDate.of(2026, 11, 20))
        assertTrue(noTodos.todos.isEmpty())
        assertEquals(1, noTodos.deadlines.size)
    }

    @Test
    fun shoppingGoesWithTodos() {
        val zone = ZoneId.of("Europe/Rome")
        val doneOn = LocalDate.of(2026, 11, 12).atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        val inputs = AgendaInputs(
            shopping = listOf(
                ShoppingList(1, "Sabato", LocalDate.of(2026, 11, 21), null, 0, emptyList()),
                // Prevista per il 10 ma fatta il 12: sta nel giorno in cui è stata fatta.
                ShoppingList(2, "Fatta", LocalDate.of(2026, 11, 10), doneOn, 0, emptyList()),
                ShoppingList(3, "Senza data", null, null, 0, emptyList()),
            ),
            zone = zone,
        )
        val days = Agenda.month(YearMonth.of(2026, 11), inputs, today)
        assertEquals(listOf(1L), days.getValue(LocalDate.of(2026, 11, 21)).shopping.map { it.id })
        assertEquals(listOf(2L), days.getValue(LocalDate.of(2026, 11, 12)).shopping.map { it.id })
        assertTrue(days.getValue(LocalDate.of(2026, 11, 10)).isEmpty)
        assertEquals(2, days.values.sumOf { it.shopping.size })
        val noTodos = Agenda.month(YearMonth.of(2026, 11), inputs, today, AgendaKind.entries.toSet() - AgendaKind.TODOS)
        assertTrue(noTodos.values.all { it.shopping.isEmpty() })
    }

    @Test
    fun defaultColorsAreAllDifferent() {
        assertEquals(AgendaKind.entries.size, AgendaKind.entries.map { it.defaultColor }.distinct().size)
    }
}
