package it.daybriefing.app.data.health

import java.time.LocalDate
import java.time.temporal.ChronoUnit

// ---------------- Umore ----------------

/** Cosa ha influito sulla giornata (facoltativo). */
enum class MoodFactor(val emoji: String) {
    SLEEP("😴"), WORK("💼"), FAMILY("👨‍👩‍👧"), FRIENDS("🫂"), HEALTH("🩺"), SPORT("🏃"),
    WEATHER("🌦️"), MONEY("💶"), FOOD("🍝"), RELAX("🧘"), LOVE("❤️"), STUDY("📚"),
}

data class Mood(val date: LocalDate, val level: Int, val note: String = "", val factors: Set<MoodFactor> = emptySet())

/** Le 5 facce, dalla peggiore alla migliore. */
val moodFaces = listOf("😞", "😕", "😐", "🙂", "😄")

/**
 * Faccina di una media (1..5), arrotondata. Una sola formula per «Il tuo mese», «La tua settimana» e il promemoria
 * della domenica: prima il mese troncava (3,8 → 😐) e la settimana arrotondava (3,8 → 🙂).
 */
fun moodFaceFor(avg: Double): String = moodFaces[(Math.round(avg).toInt() - 1).coerceIn(0, 4)]

/** Riepilogo di una settimana (gli ultimi 7 giorni fino a [end]). */
data class WeekRecap(
    val days: List<Pair<LocalDate, Mood?>>,
    val average: Double?,
    val previousAverage: Double?,
    /** Fattori più frequenti nei giorni buoni (4-5) e in quelli difficili (1-2). */
    val goodFactors: List<MoodFactor>,
    val badFactors: List<MoodFactor>,
    /** Umore medio nei giorni con tutte le medicine prese e in quelli con dosi saltate (null = non abbastanza dati). */
    val withMedicines: Double?,
    val missedMedicines: Double?,
)

object MoodStats {
    fun week(moods: Map<LocalDate, Mood>, end: LocalDate, medicinesOk: Map<LocalDate, Boolean> = emptyMap()): WeekRecap {
        val days = (6 downTo 0).map { end.minusDays(it.toLong()) }.map { it to moods[it] }
        val prev = (13 downTo 7).mapNotNull { moods[end.minusDays(it.toLong())] }
        val logged = days.mapNotNull { it.second }
        fun top(list: List<Mood>) = list.flatMap { it.factors }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(3).map { it.key }
        // Medicine: confronto su 30 giorni (in 7 ci sono troppo pochi dati).
        val last30 = (0 until 30).map { end.minusDays(it.toLong()) }.mapNotNull { d -> moods[d]?.let { m -> medicinesOk[d]?.let { ok -> ok to m.level } } }
        val okLevels = last30.filter { it.first }.map { it.second }
        val missedLevels = last30.filterNot { it.first }.map { it.second }
        return WeekRecap(
            days = days,
            average = logged.takeIf { it.isNotEmpty() }?.map { it.level }?.average(),
            previousAverage = prev.takeIf { it.isNotEmpty() }?.map { it.level }?.average(),
            goodFactors = top(logged.filter { it.level >= 4 }),
            badFactors = top(logged.filter { it.level <= 2 }),
            withMedicines = okLevels.takeIf { it.size >= 3 && missedLevels.size >= 2 }?.average(),
            missedMedicines = missedLevels.takeIf { it.size >= 2 && okLevels.size >= 3 }?.average(),
        )
    }
}

// ---------------- Ciclo ----------------

data class Period(val id: Long, val start: LocalDate, val end: LocalDate?)

/** Stima del ciclo: medie degli ultimi cicli, giorno attuale, prossimo inizio e finestra fertile (solo indicativa). */
data class CycleInfo(
    val periods: List<Period>,
    val avgCycle: Int,
    val avgPeriod: Int,
    /** Giorno del ciclo oggi (1 = primo giorno delle mestruazioni), null se non c'è nessun ciclo registrato. */
    val dayOfCycle: Int?,
    val inPeriod: Boolean,
    val nextStart: LocalDate?,
    val ovulation: LocalDate?,
    val fertileStart: LocalDate?,
    val fertileEnd: LocalDate?,
) {
    fun daysToNext(today: LocalDate): Int? = nextStart?.let { ChronoUnit.DAYS.between(today, it).toInt() }

    /** Giorni di mestruazioni registrati (con la fine stimata per un ciclo ancora aperto). */
    fun loggedDays(today: LocalDate): Set<LocalDate> = periods.flatMap { p ->
        val end = p.end ?: minOf(today, p.start.plusDays(avgPeriod - 1L)).let { if (it.isBefore(p.start)) p.start else it }
        generateSequence(p.start) { it.plusDays(1) }.takeWhile { !it.isAfter(end) }.toList()
    }.toSet()

    /** Mestruazioni previste per i prossimi [cycles] cicli. */
    fun predictedDays(cycles: Int = 3): Set<LocalDate> {
        val first = nextStart ?: return emptySet()
        return (0 until cycles).flatMap { c ->
            val s = first.plusDays(c.toLong() * avgCycle)
            (0 until avgPeriod).map { s.plusDays(it.toLong()) }
        }.toSet()
    }

    /** Finestre fertili stimate per i prossimi [cycles] cicli. */
    fun fertileDays(cycles: Int = 3): Set<LocalDate> {
        val first = nextStart ?: return emptySet()
        return (0 until cycles).flatMap { c ->
            val ov = first.plusDays(c.toLong() * avgCycle - 14)
            (-5..1).map { ov.plusDays(it.toLong()) }
        }.toSet()
    }

    /**
     * Fasi luteali stimate per i prossimi [cycles] cicli: dal giorno dopo la finestra fertile
     * (ovulazione + 2) al giorno prima delle mestruazioni previste.
     */
    fun lutealDays(cycles: Int = 3): Set<LocalDate> {
        val first = nextStart ?: return emptySet()
        return (0 until cycles).flatMap { c ->
            val next = first.plusDays(c.toLong() * avgCycle)
            generateSequence(next.minusDays(12)) { it.plusDays(1) }.takeWhile { it.isBefore(next) }.toList()
        }.toSet()
    }
}

object CycleMath {
    const val DEFAULT_CYCLE = 28
    const val DEFAULT_PERIOD = 5

    fun compute(periods: List<Period>, today: LocalDate): CycleInfo {
        val sorted = periods.filter { !it.start.isAfter(today) }.sortedBy { it.start }
        val cycles = sorted.zipWithNext { a, b -> ChronoUnit.DAYS.between(a.start, b.start).toInt() }.filter { it in 15..60 }.takeLast(6)
        val lengths = sorted.mapNotNull { p -> p.end?.let { ChronoUnit.DAYS.between(p.start, it).toInt() + 1 } }.filter { it in 1..12 }.takeLast(6)
        val avgCycle = cycles.takeIf { it.isNotEmpty() }?.average()?.let { Math.round(it).toInt() } ?: DEFAULT_CYCLE
        val avgPeriod = lengths.takeIf { it.isNotEmpty() }?.average()?.let { Math.round(it).toInt() } ?: DEFAULT_PERIOD
        val last = sorted.lastOrNull()
            ?: return CycleInfo(periods, avgCycle, avgPeriod, null, false, null, null, null, null)
        val day = ChronoUnit.DAYS.between(last.start, today).toInt() + 1
        val end = last.end ?: last.start.plusDays(avgPeriod - 1L)
        val inPeriod = !today.isAfter(end) && (last.end != null || day <= avgPeriod)
        val next = last.start.plusDays(avgCycle.toLong())
        val ovulation = next.minusDays(14)
        return CycleInfo(
            periods = sorted,
            avgCycle = avgCycle,
            avgPeriod = avgPeriod,
            dayOfCycle = day,
            inPeriod = inPeriod,
            nextStart = next,
            ovulation = ovulation,
            fertileStart = ovulation.minusDays(5),
            fertileEnd = ovulation.plusDays(1),
        )
    }
}

