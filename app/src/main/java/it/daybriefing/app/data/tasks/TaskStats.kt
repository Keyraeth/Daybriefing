package it.daybriefing.app.data.tasks

import it.daybriefing.app.model.TaskDef
import java.time.LocalDate

/** Com'è andato un giorno: quante attività previste e quante fatte (con i nomi, anche delle abitudini eliminate). */
data class DayResult(
    val date: LocalDate,
    val scheduled: Int,
    val done: Int,
    val doneTitles: List<String> = emptyList(),
    val notDoneTitles: List<String> = emptyList(),
) {
    val complete: Boolean get() = scheduled > 0 && done >= scheduled
}

data class TaskStatsResult(
    /** Ultimi giorni (dal più vecchio a oggi), per il calendario. */
    val days: List<DayResult>,
    /** Giorni consecutivi completi fino a oggi (oggi conta solo se è già completo). */
    val currentRun: Int,
    /** Serie più lunga di giorni completi di sempre. */
    val longestRun: Int,
    /** Negli ultimi 30 giorni: giorni completi su giorni con attività previste. */
    val completeLast30: Int,
    val scheduledLast30: Int,
    /** Per ogni attività: percentuale fatta negli ultimi 30 giorni (in cui era prevista). */
    val perTask: Map<Long, Int>,
)

/**
 * Vista analitica, non "motivazionale": conta i fatti.
 * - Un giorno è completo se tutte le attività previste quel giorno sono state fatte.
 * - I giorni senza attività previste non interrompono la serie (es. attività solo nei feriali).
 * - Oggi è ancora in corso: se non è completo non interrompe la serie, semplicemente non conta ancora.
 */
object TaskStats {

    /** Com'è andato un giorno, con le abitudini passate in [defs] (anche eliminate, per lo storico). */
    private fun dayResult(defs: List<TaskDef>, history: Map<LocalDate, Set<Long>>, date: LocalDate): DayResult {
        val done = history[date].orEmpty()
        // Fatta quel giorno = prevista, anche se è prima della creazione o dopo l'eliminazione (dati di un backup).
        val due = defs.filter { it.isDueOn(date) || it.id in done }
        val (yes, no) = due.partition { it.id in done }
        return DayResult(date, due.size, yes.size, yes.map { it.title }, no.map { it.title })
    }

    /**
     * I giorni da [from] a [to] compresi, per il calendario di un mese qualsiasi: prima prendeva quelli di [compute],
     * che coprono solo gli ultimi 56 giorni, e nei mesi più vecchi le abitudini non comparivano.
     */
    fun between(defs: List<TaskDef>, history: Map<LocalDate, Set<Long>>, from: LocalDate, to: LocalDate): List<DayResult> =
        generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.map { dayResult(defs, history, it) }.toList()

    fun compute(defs: List<TaskDef>, history: Map<LocalDate, Set<Long>>, today: LocalDate, calendarDays: Int = 56): TaskStatsResult {
        fun result(date: LocalDate): DayResult = dayResult(defs, history, date)

        var run = 0
        var longest = 0
        val first = defs.minOfOrNull { it.createdOn }
        if (first != null) {
            var d: LocalDate = first
            while (!d.isAfter(today)) {
                val r = result(d)
                when {
                    r.scheduled == 0 -> Unit // giorno neutro
                    r.complete -> { run++; longest = maxOf(longest, run) }
                    d == today -> Unit // in corso
                    else -> run = 0
                }
                d = d.plusDays(1)
            }
        }

        val last30 = (0 until 30).map { today.minusDays(it.toLong()) }
        val last30Results = last30.map(::result).filter { it.scheduled > 0 && !(it.date == today && !it.complete) }
        val perTask = defs.associate { t ->
            val dueDays = last30.filter { t.isDueOn(it) && !(it == today && t.id !in history[it].orEmpty()) }
            val done = dueDays.count { t.id in history[it].orEmpty() }
            t.id to if (dueDays.isEmpty()) 0 else done * 100 / dueDays.size
        }

        return TaskStatsResult(
            days = (calendarDays - 1 downTo 0).map { result(today.minusDays(it.toLong())) },
            currentRun = run,
            longestRun = longest,
            completeLast30 = last30Results.count { it.complete },
            scheduledLast30 = last30Results.size,
            perTask = perTask,
        )
    }
}
