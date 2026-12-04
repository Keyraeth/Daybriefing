package it.daybriefing.app.sharing

import it.daybriefing.app.data.health.CycleDay
import it.daybriefing.app.data.health.CycleMood
import it.daybriefing.app.data.health.CycleSymptom
import it.daybriefing.app.data.health.Period
import it.daybriefing.app.data.sharing.AreaPayload
import it.daybriefing.app.data.sharing.CycleDiaryShare
import it.daybriefing.app.data.sharing.PeerTodayMath
import it.daybriefing.app.data.sharing.SCycleDay
import it.daybriefing.app.data.sharing.SPeriod
import it.daybriefing.app.data.sharing.SharedArea
import it.daybriefing.app.data.sharing.SharedCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Condivisione del diario del ciclo (scelte dell'utente del 23/11/2026): chi condivide decide niente, solo oggi o
 * tutto il calendario, e a parte rapporti e masturbazione; chi guarda vede solo quello.
 */
class CycleShareTest {
    private val today = LocalDate.of(2026, 11, 23)
    private val periods = listOf(Period(1, LocalDate.of(2026, 11, 20), null))
    private val days = mapOf(
        today to CycleDay(today, flow = 2, symptoms = mapOf(CycleSymptom.HEADACHE to 3), sex = 1, protectedSex = false, orgasm = true),
        today.minusDays(3) to CycleDay(today.minusDays(3), moods = setOf(CycleMood.HAPPY), note = "ieri l'altro"),
        today.minusDays(5) to CycleDay(today.minusDays(5), masturbation = true),
    )

    private fun roundTrip(p: AreaPayload) = SharedCodec.decode(SharedCodec.encode(p))!!

    @Test
    fun nothingFromTheDiaryByDefault() {
        val p = roundTrip(SharedCodec.cycle(periods, days, today = today))
        assertNull(p.cycleDays)
        assertNull(p.cycleDiary)
        val seen = PeerTodayMath.compute(mapOf(SharedArea.CYCLE to p), today)
        assertTrue(seen.cycleDays.isEmpty())
        assertNull(seen.cycleDiary)
        assertEquals(1, seen.cycle!!.periods.size)
    }

    @Test
    fun todayOnlyWithoutIntimacy() {
        val p = roundTrip(SharedCodec.cycle(periods, days, CycleDiaryShare.TODAY, intimacy = false, today = today))
        val seen = PeerTodayMath.compute(mapOf(SharedArea.CYCLE to p), today)
        assertEquals(CycleDiaryShare.TODAY, seen.cycleDiary)
        assertEquals(listOf(today), seen.cycleDays.keys.toList())
        val d = seen.cycleDays.getValue(today)
        assertEquals(2, d.flow)
        assertEquals(mapOf(CycleSymptom.HEADACHE to 3), d.symptoms)
        // I rapporti non partono.
        assertEquals(0, d.sex)
        assertNull(d.protectedSex)
        assertNull(d.orgasm)
        // Il giorno dopo, chi guarda non vede più quello di ieri come «oggi».
        assertTrue(PeerTodayMath.compute(mapOf(SharedArea.CYCLE to p), today.plusDays(1)).cycleDays.isEmpty())
    }

    @Test
    fun wholeCalendarWithAndWithoutIntimacy() {
        val without = roundTrip(SharedCodec.cycle(periods, days, CycleDiaryShare.ALL, intimacy = false, today = today))
        // Il giorno che aveva solo la masturbazione non parte.
        assertEquals(listOf(today.minusDays(3).toEpochDay(), today.toEpochDay()), without.cycleDays!!.map { it.day })
        assertTrue(without.cycleDays!!.all { it.sex == 0 && it.protectedSex == null && it.orgasm == null && !it.masturbation })
        val with = roundTrip(SharedCodec.cycle(periods, days, CycleDiaryShare.ALL, intimacy = true, today = today))
        val seen = PeerTodayMath.compute(mapOf(SharedArea.CYCLE to with), today).cycleDays
        assertEquals(3, seen.size)
        assertEquals(days, seen)
    }

    @Test
    fun malformedDiaryFromTheOtherPersonIsSkippedOrClamped() {
        val p = AreaPayload(
            periods = listOf(SPeriod(1, today.toEpochDay())),
            cycleDiary = "ALL",
            cycleDays = listOf(
                SCycleDay(day = Long.MAX_VALUE, flow = 2),
                SCycleDay(day = today.toEpochDay(), flow = 99, symptoms = "HEADACHE:7,FUTURO:2", temperature = 99.0, sex = -5),
                SCycleDay(day = today.minusDays(1).toEpochDay()), // vuoto
            ),
        )
        val seen = PeerTodayMath.compute(mapOf(SharedArea.CYCLE to p), today).cycleDays
        assertEquals(listOf(today), seen.keys.toList())
        val d = seen.getValue(today)
        assertEquals(4, d.flow)
        assertEquals(mapOf(CycleSymptom.HEADACHE to 4), d.symptoms)
        assertNull(d.temperature)
        assertEquals(0, d.sex)
        // Un modo sconosciuto (versione futura) vale come «niente diario».
        assertTrue(PeerTodayMath.compute(mapOf(SharedArea.CYCLE to p.copy(cycleDiary = "WEEK")), today).cycleDays.isEmpty())
    }

    @Test
    fun wholeCalendarKeepsTheLatestDaysOnly() {
        val many = (0 until SharedCodec.MAX_CYCLE_DAYS + 50).associate { i ->
            val d = today.minusDays(i.toLong())
            d to CycleDay(d, flow = 1, note = "x".repeat(1_000))
        }
        val p = SharedCodec.cycle(periods, many, CycleDiaryShare.ALL, today = today)
        assertEquals(SharedCodec.MAX_CYCLE_DAYS, p.cycleDays!!.size)
        assertEquals(today.toEpochDay(), p.cycleDays!!.last().day)
        assertTrue(p.cycleDays!!.all { it.note.length == SharedCodec.MAX_CYCLE_NOTE })
        // Resta sotto il limite di un documento (950 000 caratteri cifrati, circa 4/3 del testo).
        assertTrue(SharedCodec.encode(p).size * 4 / 3 < 950_000)
    }

    @Test
    fun heavyAlphabetsStillFitInOneDocument() {
        // Revisione della tappa 5: note in cirillico e in cinese (2-3 byte a carattere) e tanti sintomi ogni giorno.
        val heavy = (0 until SharedCodec.MAX_CYCLE_DAYS).associate { i ->
            val d = today.minusDays(i.toLong())
            d to CycleDay(
                d, flow = 2, symptoms = CycleSymptom.entries.associateWith { 4 }, moods = CycleMood.entries.toSet(),
                note = (if (i % 2 == 0) "Ж" else "痛").repeat(1_000), sex = 1, protectedSex = true, orgasm = true,
            )
        }
        val p = SharedCodec.cycle(periods, heavy, CycleDiaryShare.ALL, intimacy = true, today = today)
        assertTrue(SharedCodec.encode(p).size * 4 / 3 + 100 < 950_000)
        // Si tengono i giorni più recenti, in ordine di data.
        assertEquals(today.toEpochDay(), p.cycleDays!!.last().day)
        assertTrue(p.cycleDays!!.zipWithNext().all { (a, b) -> a.day < b.day })
        assertTrue(p.cycleDays!!.size < SharedCodec.MAX_CYCLE_DAYS)
    }

    @Test
    fun absurdPeriodsFromTheOtherPersonLoseTheirEnd() {
        val p = AreaPayload(
            periods = listOf(
                SPeriod(1, LocalDate.of(1900, 1, 1).toEpochDay(), LocalDate.of(2199, 12, 31).toEpochDay()),
                SPeriod(2, today.toEpochDay(), today.minusDays(3).toEpochDay()),
                SPeriod(3, today.minusDays(30).toEpochDay(), today.minusDays(26).toEpochDay()),
            ),
        )
        val periods = SharedCodec.periodsOf(p)
        assertEquals(listOf(null, null, today.minusDays(26)), periods.map { it.end })
    }
}
