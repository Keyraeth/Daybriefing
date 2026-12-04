package it.daybriefing.app.data.medicines

import it.daybriefing.app.model.Intake
import it.daybriefing.app.model.Medicine
import java.time.LocalDate
import java.time.LocalTime

/** Com'è andato un giorno per le medicine selezionate. */
data class DoseDay(val date: LocalDate, val scheduled: Int, val taken: Int) {
    val complete: Boolean get() = scheduled > 0 && taken >= scheduled
}

/** Una dose di un certo giorno, con lo stato, per il dettaglio del calendario. */
data class DoseRecord(val medicine: Medicine, val time: LocalTime, val intake: Intake?)

data class MedicineStatsResult(
    val days: Map<LocalDate, DoseDay>,
    /** Assunzioni registrate in tutto (per le medicine selezionate). */
    val totalIntakes: Int,
    /** Giorni in cui tutte le dosi previste sono state prese. */
    val successDays: Int,
    /** Giorni conclusi con almeno una dose saltata. */
    val missedDays: Int,
    /** Giorni completi consecutivi fino a oggi (oggi conta solo se già completo). */
    val currentRun: Int,
    val longestRun: Int,
    val firstDay: LocalDate?,
)

/**
 * Statistiche sulle medicine, nello stesso spirito analitico delle attività:
 * - un giorno è "riuscito" se tutte le dosi previste quel giorno sono state prese;
 * - "perso" se ne manca almeno una (oggi non conta finché è in corso);
 * - i giorni senza dosi previste (es. medicina solo nel weekend) non interrompono la serie.
 */
object MedicineStats {

    fun compute(meds: List<Medicine>, intakes: List<Intake>, today: LocalDate): MedicineStatsResult {
        val ids = meds.map { it.id }.toSet()
        val mine = intakes.filter { it.medicineId in ids }
        // Prese indicizzate per giorno → (medicina, orario).
        val takenByDay = mine.groupBy { it.date }.mapValues { (_, l) -> l.map { it.medicineId to it.time }.toSet() }
        val first = meds.mapNotNull { it.addedAt?.toLocalDate() }.minOrNull() ?: mine.minOfOrNull { it.date }

        val days = mutableMapOf<LocalDate, DoseDay>()
        var run = 0
        var longest = 0
        var success = 0
        var missed = 0
        if (first != null) {
            var d: LocalDate = first
            while (!d.isAfter(today)) {
                val taken = takenByDay[d].orEmpty()
                var scheduled = 0
                var done = 0
                meds.forEach { m ->
                    m.times.forEach { t ->
                        if (m.hasDose(d, t)) {
                            scheduled++
                            if ((m.id to t) in taken) done++
                        }
                    }
                }
                val day = DoseDay(d, scheduled, done)
                days[d] = day
                when {
                    scheduled == 0 -> Unit
                    day.complete -> { success++; run++; longest = maxOf(longest, run) }
                    d == today -> Unit // giornata in corso
                    else -> { missed++; run = 0 }
                }
                d = d.plusDays(1)
            }
        }
        return MedicineStatsResult(days, mine.size, success, missed, run, longest, first)
    }

    /** Dosi previste in un giorno, ciascuna con l'eventuale assunzione registrata. */
    fun dosesOf(meds: List<Medicine>, intakes: List<Intake>, date: LocalDate): List<DoseRecord> {
        val ofDay = intakes.filter { it.date == date }
        val byKey = ofDay.associateBy { it.medicineId to it.time }
        val scheduled = meds.filter { !it.asNeeded }.flatMap { m -> m.times.filter { m.hasDose(date, it) }.map { t -> DoseRecord(m, t, byKey[m.id to t]) } }
        // Al bisogno: solo le prese effettive.
        val asNeeded = meds.filter { it.asNeeded }.flatMap { m -> ofDay.filter { it.medicineId == m.id }.map { DoseRecord(m, it.time, it) } }
        return (scheduled + asNeeded)
            .sortedWith(compareBy<DoseRecord> { it.time }.thenBy { it.medicine.name.lowercase() })
    }
}
