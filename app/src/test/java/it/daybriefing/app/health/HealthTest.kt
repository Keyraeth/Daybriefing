package it.daybriefing.app.health

import it.daybriefing.app.data.health.CycleMath
import it.daybriefing.app.data.health.Mood
import it.daybriefing.app.data.health.MoodFactor
import it.daybriefing.app.data.health.MoodStats
import it.daybriefing.app.data.health.Period
import it.daybriefing.app.data.health.moodFaceFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class HealthTest {
    private val d = LocalDate.of(2026, 11, 11)

    @Test
    fun averageFaceIsRounded() {
        // La stessa media dà la stessa faccina in «Il tuo mese», «La tua settimana» e nel promemoria della domenica
        // (prima il mese troncava: 3,8 → 😐, la settimana arrotondava: 3,8 → 🙂).
        assertEquals("🙂", moodFaceFor(3.8))
        assertEquals("😐", moodFaceFor(3.4))
        assertEquals("😐", moodFaceFor(2.5))
        assertEquals("😞", moodFaceFor(1.0))
        assertEquals("😄", moodFaceFor(5.0))
    }

    @Test
    fun cycleAveragesAndPrediction() {
        val periods = listOf(
            Period(1, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 5)),
            Period(2, LocalDate.of(2026, 8, 31), LocalDate.of(2026, 9, 4)),
            Period(3, LocalDate.of(2026, 9, 30), LocalDate.of(2026, 10, 3)),
            Period(4, LocalDate.of(2026, 10, 30), LocalDate.of(2026, 11, 3)),
        )
        val c = CycleMath.compute(periods, d)
        assertEquals(30, c.avgCycle)
        assertEquals(5, c.avgPeriod) // 5, 5, 4, 5 → 4.75 → 5
        assertEquals(13, c.dayOfCycle)
        assertFalse(c.inPeriod)
        assertEquals(LocalDate.of(2026, 11, 29), c.nextStart)
        assertEquals(18, c.daysToNext(d))
        assertEquals(LocalDate.of(2026, 11, 15), c.ovulation)
        assertTrue(LocalDate.of(2026, 11, 29) in c.predictedDays())
        assertTrue(LocalDate.of(2026, 11, 12) in c.fertileDays())
        // Fase luteale: dal giorno dopo la finestra fertile (16/11) al giorno prima delle mestruazioni (28/11).
        val luteal = c.lutealDays(1)
        assertEquals(LocalDate.of(2026, 11, 17), luteal.min())
        assertEquals(LocalDate.of(2026, 11, 28), luteal.max())
        assertEquals(12, luteal.size)
        assertTrue(luteal.none { it in c.fertileDays() || it in c.predictedDays() })
    }

    @Test
    fun noDataUsesDefaultsAndOpenPeriod() {
        val empty = CycleMath.compute(emptyList(), d)
        assertNull(empty.nextStart)
        assertEquals(28, empty.avgCycle)
        val open = CycleMath.compute(listOf(Period(1, d.minusDays(2), null)), d)
        assertTrue(open.inPeriod)
        assertEquals(3, open.dayOfCycle)
        assertEquals(3, open.loggedDays(d).size) // fino a oggi
    }

    @Test
    fun moodWeek() {
        val moods = mapOf(
            d to Mood(d, 5, factors = setOf(MoodFactor.SPORT, MoodFactor.SLEEP)),
            d.minusDays(1) to Mood(d.minusDays(1), 4, factors = setOf(MoodFactor.SPORT)),
            d.minusDays(2) to Mood(d.minusDays(2), 1, factors = setOf(MoodFactor.WORK)),
            d.minusDays(8) to Mood(d.minusDays(8), 2),
        )
        val w = MoodStats.week(moods, d)
        assertEquals(7, w.days.size)
        assertEquals(10 / 3.0, w.average!!, 0.001)
        assertEquals(2.0, w.previousAverage!!, 0.001)
        assertEquals(MoodFactor.SPORT, w.goodFactors.first())
        assertEquals(listOf(MoodFactor.WORK), w.badFactors)
    }
}
