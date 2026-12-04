package it.daybriefing.app.dashboard.tabs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import it.daybriefing.app.AppContainer
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.ui.stateWhileSubscribed
import it.daybriefing.app.data.Today
import it.daybriefing.app.data.deadlines.DoneDeadline
import it.daybriefing.app.data.medicines.MedicineStats
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.money.MoneyRepository
import it.daybriefing.app.data.money.Subscription
import it.daybriefing.app.data.report.MonthInputs
import it.daybriefing.app.data.report.MonthReport
import it.daybriefing.app.data.report.MonthReportMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.YearMonth

/** Riepilogo del mese: legge dagli archivi e calcola tutto fuori dal thread dell'interfaccia. */
class MonthReportViewModel(private val c: AppContainer) : ViewModel() {
    val month = MutableStateFlow(YearMonth.from(c.today.date.value))

    init {
        // Fine mese con l'app aperta (o ritorno nell'app il mese dopo): chi guardava il mese corrente passa al nuovo.
        // Prima il mese si prendeva una volta alla nascita del ViewModel e restava quello (capitolo 5).
        viewModelScope.launch {
            var before = c.today.date.value
            c.today.date.collect { d ->
                month.update { Today.followingMonth(it, before, d) }
                before = d
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val money = month.flatMapLatest { m -> c.money.between(m.minusMonths(1).atDay(1), m.atEndOfMonth()) }

    private val health = combine(c.health.prefs, c.health.moods) { p, m -> if (p.mood) m else null }
    private val tasks = combine(c.tasks.withDeleted, c.tasks.history) { d, h -> d to h }
    private val meds = combine(c.medicines.withDeleted, c.medicines.intakes) { m, i -> m to i }
    private val misc = combine(c.deadlines.archive, c.notes.notes, c.money.allCategories, c.money.allSubscriptions) { a, n, cats, subs ->
        // Solo le note con qualcosa dentro: una «Nuova nota» lasciata vuota non è una nota creata.
        Misc(a, n.filterNot { it.isEmpty }.map { it.createdAt }, cats.associate { it.id to "${it.emoji} ${it.name}" }, subs)
    }

    private data class Misc(
        val archive: List<DoneDeadline>,
        val notes: List<Long>,
        val cats: Map<Long, String>,
        val subs: List<Subscription>,
    )

    // Con il giorno: «oggi conta solo se è già completo» si ricalcola anche a mezzanotte, non solo quando cambia un dato.
    val report: StateFlow<MonthReport?> = combine(combine(month, c.today.date) { m, d -> m to d }, money, health, combine(tasks, meds) { t, m -> t to m }, misc) { (m, today), exp, moods, tm, x ->
        val (defs, history) = tm.first
        val (medicines, intakes) = tm.second
        val prevFirst = m.minusMonths(1).atDay(1)
        val prevLast = m.minusMonths(1).atEndOfMonth()
        val current = exp.filter { !it.at.toLocalDate().isBefore(m.atDay(1)) }
        val previous = exp.filter { e -> val d = e.at.toLocalDate(); !d.isBefore(prevFirst) && !d.isAfter(prevLast) }
        val currency = MoneyRepository.totals(current).firstOrNull()?.currency ?: x.subs.firstOrNull()?.currency ?: Currencies.default()
        MonthReportMath.build(
            MonthInputs(
                month = m, today = today, moods = moods,
                expenses = current, prevExpenses = previous, categoryNames = x.cats, subscriptions = x.subs,
                taskDefs = defs, taskHistory = history,
                doseDays = if (medicines.isEmpty()) emptyMap() else MedicineStats.compute(medicines, intakes, today).days,
                doneDeadlines = x.archive, notesCreatedAt = x.notes,
            ),
            currency,
        )
    }.flowOn(Dispatchers.Default).stateWhileSubscribed(viewModelScope, null)

    fun shift(delta: Long) { month.value = month.value.plusMonths(delta) }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { MonthReportViewModel((this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DaybriefingApp).container) }
        }
    }
}
