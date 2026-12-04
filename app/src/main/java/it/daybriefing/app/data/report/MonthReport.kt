package it.daybriefing.app.data.report

import it.daybriefing.app.data.deadlines.DoneDeadline
import it.daybriefing.app.data.health.Mood
import it.daybriefing.app.data.medicines.DoseDay
import it.daybriefing.app.data.money.Expense
import it.daybriefing.app.data.money.Subscription
import it.daybriefing.app.model.TaskDef
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Tutto quello che serve per il riepilogo di un mese (letto dai vari archivi). */
data class MonthInputs(
    val month: YearMonth,
    val today: LocalDate,
    /** null = umore non attivo. */
    val moods: Map<LocalDate, Mood>?,
    val expenses: List<Expense>,
    val prevExpenses: List<Expense>,
    /** Nomi (con emoji) delle categorie delle spese. */
    val categoryNames: Map<Long, String>,
    /** Anche quelli eliminati ([Subscription.deletedAt]). */
    val subscriptions: List<Subscription>,
    val taskDefs: List<TaskDef>,
    val taskHistory: Map<LocalDate, Set<Long>>,
    val doseDays: Map<LocalDate, DoseDay>,
    val doneDeadlines: List<DoneDeadline>,
    /** Momenti di creazione delle note (millisecondi). */
    val notesCreatedAt: List<Long>,
)

/** Un legame tra due cose del mese, descritto con i numeri (niente giudizi). */
sealed interface MonthLink {
    /** Spesa media nei giorni con umore basso (1-2) e buono (4-5). */
    data class SpendByMood(val lowAvg: Long, val goodAvg: Long, val currency: String) : MonthLink
    /** Umore medio nei giorni con tutte le abitudini fatte e negli altri. */
    data class MoodByHabits(val withAll: Double, val without: Double) : MonthLink
    /** Umore medio nei giorni con tutte le dosi prese e negli altri. */
    data class MoodByMedicines(val withAll: Double, val without: Double) : MonthLink
}

data class MonthReport(
    val month: YearMonth,
    /** Giorni considerati (del mese, fino a oggi). */
    val days: Int,
    val moodDays: Int,
    val moodAvg: Double?,
    /** Quanti giorni per ogni faccina (1..5). */
    val moodCounts: List<Int>,
    val currency: String,
    val spent: Long,
    val income: Long,
    val prevSpent: Long,
    val topCategories: List<Pair<String?, Long>>,
    val subscriptionsMonthly: Long,
    val habitDays: Int,
    val habitCompleteDays: Int,
    val dosesScheduled: Int,
    val dosesTaken: Int,
    val deadlinesDone: Int,
    val notesCreated: Int,
    val links: List<MonthLink>,
    /**
     * Uscite del mese nelle altre valute, una riga per valuta (dalla più alta), senza sommarle a [spent]: «Altre
     * valute: $30,00» (scelta dell'utente del 20/11/2026; prima sparivano da «Il tuo mese»).
     */
    val otherSpent: List<Pair<String, Long>> = emptyList(),
    /**
     * Le categorie di ogni altra valuta, dalla più alta, al massimo tre come [topCategories] (scelta dell'utente del
     * 21/11/2026, collaudo giro 11, test 3.1: con la sola riga dei totali non si vedeva in cosa si era speso).
     */
    val otherTop: Map<String, List<Pair<String?, Long>>> = emptyMap(),
)

object MonthReportMath {
    /** Almeno tanti giorni per gruppo, altrimenti un confronto non dice nulla. */
    const val MIN_DAYS = 3

    fun build(i: MonthInputs, currency: String): MonthReport {
        val first = i.month.atDay(1)
        val end = i.month.atEndOfMonth()
        val last = minOf(end, i.today)
        val days = if (last.isBefore(first)) emptyList() else generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList()
        val inMonth = { d: LocalDate -> !d.isBefore(first) && !d.isAfter(end) }

        val moods = i.moods?.filterKeys(inMonth).orEmpty()
        val moodAvg = moods.values.map { it.level }.takeIf { it.isNotEmpty() }?.average()
        val moodCounts = (1..5).map { lvl -> moods.values.count { it.level == lvl } }

        val spending = i.expenses.filter { !it.income && it.currency == currency && inMonth(it.at.toLocalDate()) }
        val spent = spending.sumOf { it.cents }
        val otherSpending = i.expenses.filter { !it.income && it.currency != currency && inMonth(it.at.toLocalDate()) }.groupBy { it.currency }
        val otherSpent = otherSpending.map { (cur, l) -> cur to l.sumOf { it.cents } }
            .filter { it.second > 0 }.sortedByDescending { it.second }
        val income = i.expenses.filter { it.income && it.currency == currency && inMonth(it.at.toLocalDate()) }.sumOf { it.cents }
        val prevSpent = i.prevExpenses.filter { !it.income && it.currency == currency }.sumOf { it.cents }
        val topOf = { l: List<Expense> ->
            l.groupBy { it.categoryId }.map { (id, g) -> id?.let { c -> i.categoryNames[c] } to g.sumOf { it.cents } }
                .sortedByDescending { it.second }.take(3)
        }
        val top = topOf(spending)
        val otherTop = otherSpent.associate { (cur, _) -> cur to topOf(otherSpending.getValue(cur)) }
        // Un abbonamento eliminato (disdetto) conta nei mesi prima, non in quello in cui lo si elimina né dopo; uno
        // iniziato dopo il mese non conta (prima un abbonamento nuovo contava anche nei mesi passati).
        val monthEnd = last.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        // Una spesa ricorrente con una fine (mutuo, debito) non conta nei mesi dopo l'ultimo pagamento, anche se
        // l'ultimo pagamento non è stato ancora segnato come fatto (23/11/2026).
        val subs = i.subscriptions.filter {
            it.currency == currency && it.createdAt < monthEnd && (it.deletedAt == null || it.deletedAt >= monthEnd) &&
                (it.endDay == null || !it.endDay.isBefore(first))
        }.sumOf { it.monthlyCents }

        // Oggi è ancora in corso: abitudini e dosi contano solo se è già completo, come nello Storico (TaskStats,
        // MedicineStats). Prima contava sempre e a metà giornata il mese risultava con un giorno «non fatto» in più.
        val habitResults = days.map { d ->
            val due = i.taskDefs.filter { it.isDueOn(d) }
            val done = i.taskHistory[d].orEmpty()
            d to (due.size to due.count { it.id in done })
        }.filter { (d, r) -> r.first > 0 && !(d == i.today && r.second < r.first) }
        val habitComplete = habitResults.filter { (_, r) -> r.second >= r.first }

        val doses = days.mapNotNull { d -> i.doseDays[d]?.takeIf { it.scheduled > 0 && (d != i.today || it.complete) }?.let { d to it } }

        // ---- Legami (solo con abbastanza giorni in ogni gruppo) ----
        val links = mutableListOf<MonthLink>()
        if (moods.isNotEmpty()) {
            val spendByDay = spending.groupBy { it.at.toLocalDate() }.mapValues { (_, l) -> l.sumOf { it.cents } }
            val low = moods.filterValues { it.level <= 2 }.keys
            val good = moods.filterValues { it.level >= 4 }.keys
            if (low.size >= MIN_DAYS && good.size >= MIN_DAYS) {
                links += MonthLink.SpendByMood(
                    lowAvg = low.sumOf { spendByDay[it] ?: 0L } / low.size,
                    goodAvg = good.sumOf { spendByDay[it] ?: 0L } / good.size,
                    currency = currency,
                )
            }
            val habitByDay = habitResults.toMap()
            val withAll = moods.filterKeys { d -> habitByDay[d]?.let { it.second >= it.first } == true }
            val without = moods.filterKeys { d -> habitByDay[d]?.let { it.second < it.first } == true }
            if (withAll.size >= MIN_DAYS && without.size >= MIN_DAYS) {
                links += MonthLink.MoodByHabits(withAll.values.map { it.level }.average(), without.values.map { it.level }.average())
            }
            val doseByDay = doses.toMap()
            val medOk = moods.filterKeys { d -> doseByDay[d]?.complete == true }
            val medMissed = moods.filterKeys { d -> doseByDay[d]?.let { !it.complete } == true }
            if (medOk.size >= MIN_DAYS && medMissed.size >= MIN_DAYS) {
                links += MonthLink.MoodByMedicines(medOk.values.map { it.level }.average(), medMissed.values.map { it.level }.average())
            }
        }

        val zone = ZoneId.systemDefault()
        return MonthReport(
            month = i.month,
            days = days.size,
            moodDays = moods.size,
            moodAvg = moodAvg,
            moodCounts = moodCounts,
            currency = currency,
            spent = spent,
            income = income,
            prevSpent = prevSpent,
            topCategories = top,
            subscriptionsMonthly = subs,
            habitDays = habitResults.size,
            habitCompleteDays = habitComplete.size,
            dosesScheduled = doses.sumOf { it.second.scheduled },
            dosesTaken = doses.sumOf { minOf(it.second.taken, it.second.scheduled) },
            deadlinesDone = i.doneDeadlines.count { inMonth(it.doneOn) },
            notesCreated = i.notesCreatedAt.count { ms -> inMonth(Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()) },
            links = links,
            otherSpent = otherSpent,
            otherTop = otherTop,
        )
    }
}
