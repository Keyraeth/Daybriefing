package it.daybriefing.app.data.agenda

import it.daybriefing.app.data.deadlines.DoneDeadline
import it.daybriefing.app.data.health.CycleInfo
import it.daybriefing.app.data.health.Mood
import it.daybriefing.app.data.medicines.DoseDay
import it.daybriefing.app.data.shopping.ShoppingList
import it.daybriefing.app.data.shopping.ShoppingMath
import it.daybriefing.app.data.tasks.DayResult
import it.daybriefing.app.model.Birthday
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.Todo
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Ciclo in un giorno del calendario. */
enum class CycleMark { NONE, PERIOD, PREDICTED, FERTILE }

/** Tutto quello che c'è in un giorno del calendario unico. */
data class AgendaDay(
    val date: LocalDate,
    /** Scadenze di quel giorno (anche le ripetizioni future di quelle ricorrenti). */
    val deadlines: List<Deadline> = emptyList(),
    /** Scadenze segnate come fatte quel giorno. */
    val doneDeadlines: List<DoneDeadline> = emptyList(),
    val birthdays: List<Birthday> = emptyList(),
    val todos: List<Todo> = emptyList(),
    val mood: Mood? = null,
    val cycle: CycleMark = CycleMark.NONE,
    val doses: DoseDay? = null,
    val habits: DayResult? = null,
    /** Liste della spesa previste o fatte quel giorno (stanno con le cose da fare). */
    val shopping: List<ShoppingList> = emptyList(),
) {
    val isEmpty: Boolean
        get() = deadlines.isEmpty() && doneDeadlines.isEmpty() && birthdays.isEmpty() && todos.isEmpty() && mood == null &&
            cycle == CycleMark.NONE && (doses == null || doses.scheduled == 0) && (habits == null || habits.scheduled == 0) &&
            shopping.isEmpty()
}

/**
 * Cosa mostrare: l'utente può spegnere le categorie che non gli interessano. I nomi sono salvati (colori scelti
 * dall'utente): valori nuovi in fondo, mai rinominare. [defaultColor] = colore di base (ARGB), tonalità ben distinte.
 */
enum class AgendaKind(val defaultColor: Int) {
    DEADLINES(0xFFF07800.toInt()), // arancione
    BIRTHDAYS(0xFF7A4CC9.toInt()), // viola
    TODOS(0xFF3B82F6.toInt()), // blu
    MEDICINES(0xFF2E9E5B.toInt()), // verde
    HABITS(0xFF0097A7.toInt()), // azzurro petrolio
    MOOD(0xFFE6B000.toInt()), // giallo
    CYCLE(0xFFD7263D.toInt()), // rosso
}

data class AgendaInputs(
    val deadlines: List<Deadline> = emptyList(),
    val done: List<DoneDeadline> = emptyList(),
    val birthdays: List<Birthday> = emptyList(),
    val todos: List<Todo> = emptyList(),
    /** null = umore non attivo. */
    val moods: Map<LocalDate, Mood>? = null,
    /** null = ciclo non attivo. */
    val cycle: CycleInfo? = null,
    val doseDays: Map<LocalDate, DoseDay> = emptyMap(),
    val habitDays: Map<LocalDate, DayResult> = emptyMap(),
    val shopping: List<ShoppingList> = emptyList(),
    val zone: ZoneId = ZoneId.systemDefault(),
)

object Agenda {

    /** I giorni di un mese con tutto quello che contengono (solo le categorie scelte). */
    fun month(month: YearMonth, inputs: AgendaInputs, today: LocalDate, kinds: Set<AgendaKind> = AgendaKind.entries.toSet()): Map<LocalDate, AgendaDay> {
        val first = month.atDay(1)
        val last = month.atEndOfMonth()
        val days = generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.associateWith { AgendaDay(it) }.toMutableMap()
        fun update(d: LocalDate, f: (AgendaDay) -> AgendaDay) { days[d]?.let { days[d] = f(it) } }

        if (AgendaKind.DEADLINES in kinds) {
            inputs.deadlines.forEach { d -> occurrences(d, first, last).forEach { date -> update(date) { it.copy(deadlines = it.deadlines + d) } } }
            inputs.done.forEach { d -> update(d.doneOn) { it.copy(doneDeadlines = it.doneDeadlines + d) } }
        }
        if (AgendaKind.BIRTHDAYS in kinds) {
            inputs.birthdays.forEach { b ->
                if (b.month == month.monthValue) {
                    val day = minOf(b.day, month.lengthOfMonth())
                    update(month.atDay(day)) { it.copy(birthdays = it.birthdays + b) }
                }
            }
        }
        if (AgendaKind.TODOS in kinds) {
            // Le fatte arrivano già spostate nel giorno in cui sono state fatte (vedi TodoRepository.between).
            inputs.todos.forEach { t -> update(t.day) { it.copy(todos = it.todos + t) } }
            inputs.shopping.forEach { l -> ShoppingMath.day(l, inputs.zone)?.let { d -> update(d) { it.copy(shopping = it.shopping + l) } } }
        }
        if (AgendaKind.MOOD in kinds) inputs.moods?.forEach { (date, m) -> update(date) { it.copy(mood = m) } }
        if (AgendaKind.CYCLE in kinds) inputs.cycle?.let { c ->
            val logged = c.loggedDays(today)
            val predicted = c.predictedDays()
            val fertile = c.fertileDays()
            days.keys.toList().forEach { date ->
                val mark = when {
                    date in logged -> CycleMark.PERIOD
                    date in predicted && date.isAfter(today) -> CycleMark.PREDICTED
                    date in fertile && date.isAfter(today) -> CycleMark.FERTILE
                    else -> CycleMark.NONE
                }
                if (mark != CycleMark.NONE) update(date) { it.copy(cycle = mark) }
            }
        }
        if (AgendaKind.MEDICINES in kinds) inputs.doseDays.forEach { (date, dd) -> if (dd.scheduled > 0) update(date) { it.copy(doses = dd) } }
        if (AgendaKind.HABITS in kinds) inputs.habitDays.forEach { (date, r) -> if (r.scheduled > 0) update(date) { it.copy(habits = r) } }
        return days
    }

    /** Date di una scadenza nel periodo: la data prevista e, se si ripete, le ripetizioni successive. */
    fun occurrences(d: Deadline, from: LocalDate, to: LocalDate): List<LocalDate> {
        val out = mutableListOf<LocalDate>()
        var date = d.dueDate
        var i = 0
        while (!date.isAfter(to) && i < 500) {
            if (!date.isBefore(from)) out += date
            if (!d.isRecurring) break
            i++
            // Le stesse date che darà «fatta» (a mesi si torna al giorno scelto).
            date = d.dateAfter(i)
        }
        return out
    }
}
