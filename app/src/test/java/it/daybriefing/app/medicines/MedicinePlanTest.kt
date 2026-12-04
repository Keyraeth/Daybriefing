package it.daybriefing.app.medicines

import it.daybriefing.app.data.medicines.MedicinePlan
import it.daybriefing.app.model.Medicine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** Cambio di piano di una medicina: la terapia vecchia si chiude e ne nasce una nuova (scelta dell'utente del 17/11/2026). */
class MedicinePlanTest {

    private val today = LocalDate.of(2026, 11, 17)
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)

    private val base = Medicine(
        1, "Antibiotico", "1 compressa", listOf(t(8), t(20)), pillsLeft = 20, remind = true,
        addedAt = today.minusDays(10).atTime(9, 0),
    )

    @Test
    fun whatIsNotPlanDoesNotChangeIt() {
        assertTrue(base.samePlanAs(base.copy(name = "Altro", dose = "2 compresse", pillsLeft = 3, pillsPerDose = 2, remind = false, intervalHours = 12), today))
        assertTrue(base.samePlanAs(base.copy(times = listOf(t(20), t(8))), today)) // gli orari contano come insieme
    }

    @Test
    fun timesDaysRhythmAndStartChangeThePlan() {
        assertFalse(base.samePlanAs(base.copy(times = listOf(t(9), t(20))), today))
        assertFalse(base.samePlanAs(base.copy(weekdays = setOf(DayOfWeek.MONDAY)), today))
        assertFalse(base.samePlanAs(base.copy(everyDays = 2), today))
        assertFalse(base.samePlanAs(base.copy(startDate = today.minusDays(3)), today))
        // Sette giorni scelti = tutti i giorni.
        assertTrue(base.samePlanAs(base.copy(weekdays = DayOfWeek.entries.toSet()), today))
    }

    @Test
    fun endDateOnlyMattersWhenItTouchesThePast() {
        val withEnd = base.copy(startDate = today.minusDays(10), endDate = today.plusDays(2))
        assertTrue(withEnd.samePlanAs(withEnd.copy(endDate = today.plusDays(9)), today)) // antibiotico allungato
        assertTrue(withEnd.samePlanAs(withEnd.copy(endDate = today), today))
        assertTrue(withEnd.samePlanAs(withEnd.copy(endDate = null), today))
        assertFalse(withEnd.samePlanAs(withEnd.copy(endDate = today.minusDays(2)), today)) // portata nel passato
        val finished = withEnd.copy(endDate = today.minusDays(1))
        assertFalse(finished.samePlanAs(finished.copy(endDate = today.plusDays(5)), today)) // i giorni passati cambiano
        // Senza fine → con una fine futura, dal giorno dell'aggiunta (l'editor manda addedAt vuoto): stesso piano.
        val fromEditor = base.copy(addedAt = null, startDate = base.addedAt!!.toLocalDate(), endDate = today.plusDays(4))
        assertTrue(base.samePlanAs(fromEditor, today))
        assertFalse(base.samePlanAs(fromEditor.copy(startDate = today.minusDays(20)), today))
    }

    @Test
    fun asNeededPlans() {
        val prn = base.copy(times = emptyList(), asNeeded = true)
        assertTrue(prn.samePlanAs(prn.copy(name = "Altro", pillsLeft = 2), today))
        assertFalse(base.samePlanAs(prn, today))
        assertFalse(prn.samePlanAs(base, today))
    }

    @Test
    fun keepAnchorKeepsTheHiddenStartOfOpenEndedTherapies() {
        val old = base.copy(everyDays = 3, startDate = today.minusDays(30))
        val edited = old.copy(times = listOf(t(9)), startDate = null)
        assertEquals(today.minusDays(30), MedicinePlan.keepAnchor(old, edited).startDate)
        // Se ora ha una fine, l'inizio è quello scelto nell'editor.
        val withEnd = edited.copy(startDate = today, endDate = today.plusDays(5))
        assertEquals(withEnd, MedicinePlan.keepAnchor(old, withEnd))
        // Se aveva una fine, non si tocca.
        val oldWithEnd = old.copy(endDate = today.plusDays(3))
        assertNull(MedicinePlan.keepAnchor(oldWithEnd, edited).startDate)
    }

    @Test
    fun historyIsAnIntakeOrAPastDose() {
        val addedThisMorning = base.copy(addedAt = today.atTime(9, 0))
        assertFalse(MedicinePlan.hasHistory(addedThisMorning, hasIntakes = false, now = today.atTime(10, 0)))
        assertTrue(MedicinePlan.hasHistory(addedThisMorning, hasIntakes = true, now = today.atTime(10, 0)))
        assertTrue(MedicinePlan.hasHistory(addedThisMorning, hasIntakes = false, now = today.atTime(20, 30)))
        assertTrue(MedicinePlan.hasHistory(base, hasIntakes = false, now = today.atTime(7, 0)))
        // Non ancora iniziata.
        val future = base.copy(startDate = today.plusDays(2), endDate = today.plusDays(8))
        assertFalse(MedicinePlan.hasHistory(future, hasIntakes = false, now = today.atTime(21, 0)))
        // Al bisogno senza prese.
        assertFalse(MedicinePlan.hasHistory(base.copy(times = emptyList(), asNeeded = true), hasIntakes = false, now = today.atTime(21, 0)))
    }

    @Test
    fun splitClosesTheOldAndStartsTheNewNow() {
        val now = today.atTime(15, 0, 30)
        val edited = base.copy(times = listOf(t(9), t(20)), pillsLeft = 18)
        val (closed, next) = MedicinePlan.split(base, edited, now)

        assertEquals(1L, closed.id)
        assertTrue(closed.deleted)
        assertFalse(closed.remind)
        assertNull(closed.pillsLeft)
        assertEquals(now, closed.endedAt)
        assertEquals(today, closed.endDate)
        assertEquals(base.times, closed.times)
        assertEquals(base.addedAt, closed.addedAt)

        assertEquals(0L, next.id)
        assertEquals(now, next.addedAt)
        assertNull(next.endedAt)
        assertFalse(next.deleted)
        assertEquals(18, next.pillsLeft)
        assertEquals(edited.times, next.times)
        assertEquals("Antibiotico", next.name)

        // Una terapia che finiva prima di oggi resta con la sua fine.
        val ended = base.copy(startDate = today.minusDays(10), endDate = today.minusDays(2))
        assertEquals(today.minusDays(2), MedicinePlan.split(ended, edited, now).first.endDate)
    }

    @Test
    fun everyThreeDaysKeepsItsDaysWhenOnlyTheTimeChanges() {
        val old = base.copy(times = listOf(t(8)), everyDays = 3)
        val edited = MedicinePlan.keepAnchor(old, old.copy(times = listOf(t(9))))
        val (_, next) = MedicinePlan.split(old, edited, today.atTime(15, 0))
        val days = (1L..30L).map { today.plusDays(it) }
        assertEquals(days.filter { old.isScheduledOn(it) }, days.filter { next.isScheduledOn(it) })
        // Cambiando anche il ritmo, si riparte da oggi.
        val (_, other) = MedicinePlan.split(old, old.copy(everyDays = 2), today.atTime(15, 0))
        assertNull(other.startDate)
    }

    @Test
    fun replacedOnlyWhenANewTherapyStartedAtTheSameInstant() {
        val now = today.atTime(15, 0)
        val (closed, next) = MedicinePlan.split(base, base.copy(times = listOf(t(9))), now)
        val newOne = next.copy(id = 2)
        assertTrue(MedicinePlan.isReplaced(closed, listOf(closed, newOne)))
        assertFalse(MedicinePlan.isReplaced(newOne, listOf(closed, newOne)))
        // Eliminata dall'utente: niente endedAt.
        val deleted = base.copy(id = 3, deleted = true)
        assertFalse(MedicinePlan.isReplaced(deleted, listOf(closed, newOne, deleted)))
        // Chiusa ma senza la nuova (es. ripristino parziale): non è un cambio di piano visibile.
        assertFalse(MedicinePlan.isReplaced(closed, listOf(closed)))
    }
}
