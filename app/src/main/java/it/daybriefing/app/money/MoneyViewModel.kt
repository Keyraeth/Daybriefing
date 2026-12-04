package it.daybriefing.app.money

import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import it.daybriefing.app.ui.Outcome
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import it.daybriefing.app.data.Today
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.AppContainer
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.R
import it.daybriefing.app.ui.stateWhileSubscribed
import it.daybriefing.app.data.money.Budget
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.money.Subscription
import it.daybriefing.app.data.money.SubscriptionEnd
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.DeadlineCategory
import it.daybriefing.app.widget.WidgetUpdates
import it.daybriefing.app.data.money.MoneyActions
import it.daybriefing.app.data.money.Expense
import it.daybriefing.app.data.money.ExpenseCategory
import it.daybriefing.app.data.money.MoneyListenerService
import it.daybriefing.app.data.money.MoneyPrefs
import it.daybriefing.app.data.money.MoneyReport
import it.daybriefing.app.data.money.MoneyReportLabels
import it.daybriefing.app.data.money.MoneyRepository
import it.daybriefing.app.data.money.MoneyRule
import it.daybriefing.app.data.money.MoneyRules
import kotlinx.coroutines.flow.first
import it.daybriefing.app.data.money.MoneyTotals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

data class MoneyUiState(
    val month: YearMonth,
    val expenses: List<Expense> = emptyList(),
    /** Categorie da scegliere (attive). */
    val categories: List<ExpenseCategory> = emptyList(),
    /** Anche le eliminate, per i movimenti passati. */
    val allCategories: List<ExpenseCategory> = emptyList(),
    val prefs: MoneyPrefs = MoneyPrefs(),
    val listenerOn: Boolean = false,
    /** La lettura è collegata (o lo si aspetta ancora per qualche secondo dopo l'apertura). */
    val listenerLive: Boolean = true,
    val firstYear: Int? = null,
    /** Budget mensili per categoria (0 = totale). */
    val budgets: Map<Long, Budget> = emptyMap(),
    val subscriptions: List<Subscription> = emptyList(),
    /**
     * Scadenza di ogni spesa ricorrente, per id: prossimo pagamento e giorno del mese scelto (serve a contare le rate
     * che restano fino alla fine, [it.daybriefing.app.data.money.SubscriptionEnd]).
     */
    val subscriptionDeadlines: Map<Long, Deadline> = emptyMap(),
    /** Movimenti con data futura (riquadro «In arrivo»): non sono in [expenses] finché non arriva il giorno. */
    val upcoming: List<Expense> = emptyList(),
    /** false finché i dati salvati non sono stati letti (stato iniziale, prima del primo valore dal database). */
    val loaded: Boolean = false,
) {
    val totals: List<MoneyTotals> get() = MoneyRepository.totals(expenses)
    /** Valuta principale del mese (la più usata), per il grafico delle categorie. */
    val mainCurrency: String get() = totals.firstOrNull()?.currency ?: Currencies.currencyOf(prefs.symbols.first())
    /** Accesso alle notifiche concesso e app scelte, ma Android non fa partire la lettura: va riavviato il telefono. */
    val listenerStopped: Boolean get() = listenerOn && !listenerLive && prefs.apps.isNotEmpty()
    fun category(id: Long?): ExpenseCategory? = id?.let { i -> allCategories.firstOrNull { it.id == i } }
}

/** Categoria eliminata con [count] movimenti da riassegnare; [onMoved] avvisa l'editor aperto. */
class CategoryReassign(val id: Long, val name: String, val count: Int, val onMoved: (Long?) -> Unit)

class MoneyViewModel(private val c: AppContainer, private val saved: SavedStateHandle) : ViewModel() {

    // Il mese mostrato si ricorda se Android chiude l'app: un movimento di un altro mese aperto nell'editor si riapre
    // al ritorno (revisione, parte 3 punto 43; prima si tornava al mese corrente e l'editor si chiudeva).
    private val month = MutableStateFlow(saved.get<String>(MONTH)?.let(YearMonth::parse) ?: YearMonth.from(c.today.date.value))
    private val listenerOn = MutableStateFlow(MoneyListenerService.isEnabled(c.appContext))
    // Android collega la lettura qualche istante dopo l'avvio dell'app o dopo che l'accesso è stato concesso: prima di
    // dire che è ferma si aspettano alcuni secondi ([LISTENER_GRACE_MS]), altrimenti l'avviso lampeggerebbe a ogni avvio.
    private val listenerGraceOver = MutableStateFlow(false)
    private var graceJob: Job? = null
    private val listener = combine(listenerOn, MoneyListenerService.connected, listenerGraceOver) { on, connected, graceOver ->
        on to (connected || !graceOver)
    }

    private data class Extras(
        val budgets: Map<Long, Budget>, val subs: List<Subscription>, val dates: Map<Long, Deadline>,
        val allCats: List<ExpenseCategory>, val upcoming: List<Expense>,
    )

    // «In arrivo» e i movimenti del mese seguono la data unica dell'app (capitolo 5): cambiano insieme a mezzanotte,
    // anche con la scheda aperta. Con la data presa una volta sola, lasciando l'app aperta fino al giorno dopo una
    // spesa compariva sia tra i movimenti sia qui (17/11/2026); poi la si rileggeva solo tornando nella scheda.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val upcoming = c.today.date.flatMapLatest { c.money.upcoming(it) }

    private val extras = combine(c.money.budgets, c.money.subscriptions, c.deadlines.active, c.money.allCategories, upcoming) { b, s, d, all, up ->
        Extras(b, s, d.associateBy { dl -> dl.id }, all, up)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<MoneyUiState> = combine(
        month,
        combine(month, c.today.date) { m, d -> m to d }.flatMapLatest { (m, d) -> c.money.month(m, d) },
        c.money.categories,
        c.money.prefs,
        combine(listener, c.money.firstYear, extras) { a, b, x -> Triple(a, b, x) },
    ) { m, list, cats, prefs, (l, first, x) ->
        MoneyUiState(m, list, cats, x.allCats, prefs, l.first, l.second, first, x.budgets, x.subs, x.dates, x.upcoming, loaded = true)
    }.stateWhileSubscribed(viewModelScope, MoneyUiState(month = month.value))

    init {
        // Fine mese con la scheda aperta, o ritorno il mese dopo (scelta dell'utente del 24/11/2026: «passano da
        // soli», come 'Oggi'): chi guardava il mese corrente passa al nuovo; un altro mese scelto resta.
        viewModelScope.launch {
            var before = c.today.date.value
            c.today.date.collect { d ->
                val m = Today.followingMonth(month.value, before, d)
                if (m != month.value) setMonth(m)
                before = d
            }
        }
        startListenerGrace()
        viewModelScope.launch {
            val names = c.appContext.resources.getStringArray(R.array.money_default_categories).map { s ->
                s.substringBefore('|') to s.substringAfter('|')
            }
            c.money.ensureDefaultCategories(names)
        }
    }

    /** Al ritorno dalle impostazioni di sistema: l'accesso alle notifiche può essere cambiato. */
    fun refreshListener() {
        val on = MoneyListenerService.isEnabled(c.appContext)
        // Accesso appena concesso: Android collega la lettura tra poco, si aspetta di nuovo prima dell'avviso.
        if (on && !listenerOn.value) startListenerGrace()
        listenerOn.value = on
    }

    private fun startListenerGrace() {
        graceJob?.cancel()
        listenerGraceOver.value = false
        graceJob = viewModelScope.launch { delay(LISTENER_GRACE_MS); listenerGraceOver.value = true }
    }

    fun setMonth(m: YearMonth) { month.value = m; saved[MONTH] = m.toString() }
    fun shiftMonth(delta: Long) = setMonth(month.value.plusMonths(delta))

    /** Movimenti dell'anno per l'archivio: nell'anno in corso fino a oggi, come la scheda Movimenti (scelta del 17/11/2026). */
    fun year(y: Int, today: LocalDate): Flow<List<Expense>> = c.money.between(LocalDate.of(y, 1, 1), minOf(LocalDate.of(y, 12, 31), today))

    fun save(e: Expense) {
        viewModelScope.launch {
            // Una spesa nuova senza categoria la prende dalle regole (dalla nota).
            val rules = c.money.activeRules(state.value.prefs.rules)
            val ruled = if (e.id == 0L && e.categoryId == null && !e.income && rules.isNotEmpty()) {
                e.copy(categoryId = MoneyRules.match(rules, e.note))
            } else {
                e
            }
            c.money.save(ruled)
            // Avvisi del budget e widget «Spese del mese», che non segue il database da solo: senza, restava al totale
            // vecchio fino al giro in background (revisione, parte 3 punto 13). Lo stesso in setBudget e (solo il widget)
            // in delete.
            MoneyActions.afterSpending(c.appContext)
        }
    }

    // ---------------- Regole automatiche ----------------

    fun setRules(rules: List<MoneyRule>) { viewModelScope.launch { c.money.setRules(rules) } }

    /**
     * Applica le regole alle spese già salvate senza categoria; restituisce quante sono state sistemate. Una spesa che
     * prende una categoria può far passare a quella categoria l'80% o il 100% del suo budget: per questo, come ogni
     * altro ingresso delle spese, passa da [MoneyActions.afterSpending] (revisione, punto 90: prima l'avviso non
     * arrivava; scelta dell'utente del 24/11/2026). «N spese sistemate» arriva alla schermata come esito su [outcomes]
     * (prima una funzione della schermata passata qui: consolidamento, capitolo 9).
     */
    fun applyRules() {
        viewModelScope.launch {
            val fixed = c.money.applyRulesToUncategorized()
            _outcomes.send(Outcome(R.plurals.rules_applied, listOf(fixed), quantity = fixed))
            if (fixed > 0) MoneyActions.afterSpending(c.appContext)
        }
    }

    // ---------------- Budget e abbonamenti ----------------

    fun setBudget(categoryId: Long, cents: Long?, currency: String) {
        viewModelScope.launch {
            c.money.setBudget(categoryId, cents, currency)
            MoneyActions.afterSpending(c.appContext)
        }
    }

    /** Salva l'abbonamento e la sua scadenza (ricorrente, ricorda il pagamento 3 giorni prima). */
    fun saveSubscription(s: Subscription, next: LocalDate) {
        viewModelScope.launch {
            val title = s.name.trim() + " · " + Currencies.format(s.cents, s.currency)
            // I giorni di preavviso scelti dall'utente nella scadenza restano (prima tornavano a 3 a ogni modifica).
            // Solo una scadenza ancora da fare conta: una completata in Scadenze (messa a «non si ripete» e segnata
            // «fatta») si tratta come mancante e ne nasce una nuova, come promette «Senza promemoria (aprilo e salva
            // per ricrearlo)». Prima la si aggiornava e restava completata, senza promemoria (revisione, punto 79).
            val old = s.deadlineId?.let { id -> c.deadlines.activeNow().firstOrNull { it.id == id } }
            // Il preavviso scelto resta anche nella scadenza ricreata al posto di una completata.
            val daysBefore = (old ?: s.deadlineId?.let { c.deadlines.get(it) })?.notifyDaysBefore ?: 3
            val every = s.everyMonths.coerceAtLeast(1)
            // Con una fine: se il prossimo è già l'ultimo pagamento, la scadenza non si ripete più (scelta dell'utente
            // del 23/11/2026). Il giorno scelto resta quello della scadenza se la data non cambia (DeadlineRepository.save).
            val monthDay = if (old != null && old.monthDay > 0 && old.dueDate == next) old.monthDay else next.dayOfMonth
            val last = s.endDay?.let { end -> SubscriptionEnd.isLast(next, every, end, monthDay) } ?: false
            val d = Deadline(
                id = old?.id ?: 0L, title = title, dueDate = next, notifyDaysBefore = daysBefore,
                repeatMonths = if (last) 0 else every, category = DeadlineCategory.SUBSCRIPTION,
            )
            var id = c.deadlines.save(d)
            // La scadenza era stata eliminata: se ne crea una nuova.
            if (id == 0L) id = c.deadlines.save(d.copy(id = 0L))
            // Con un pagamento nel passato l'abbonamento è iniziato allora: conta in «Il tuo mese» da quel mese
            // (collaudo del 17/11/2026: «Sigh» pagato da agosto ma creato a novembre).
            val start = next.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            val created = minOf(s.createdAt.takeIf { it > 0 } ?: System.currentTimeMillis(), start)
            c.money.saveSubscription(s.copy(deadlineId = id, createdAt = created))
            runLogged("Calendario del telefono non sincronizzato") { c.calendar.syncAll() }
        }
    }

    fun deleteSubscription(s: Subscription) {
        viewModelScope.launch {
            c.money.deleteSubscription(s.id)
            s.deadlineId?.let { id -> c.deadlines.delete(id) }
            runLogged("Calendario del telefono non sincronizzato") { c.calendar.syncAll() }
        }
    }
    fun delete(id: Long) {
        viewModelScope.launch {
            c.money.delete(id)
            WidgetUpdates.request(c.appContext)
        }
    }

    fun saveCategory(cat: ExpenseCategory, then: (Long) -> Unit = {}) {
        viewModelScope.launch { then(c.money.saveCategory(cat)) }
    }
    /**
     * Elimina la categoria: i suoi movimenti diventano «Da assegnare»; se sono più di [ASK_OVER] si chiede prima se
     * spostarli tutti in un'altra ([reassign], scelta dell'utente del 17/11/2026). [onMoved] dice dove sono finiti
     * (null = da assegnare), così una spesa aperta nell'editor segue i suoi movimenti.
     */
    fun deleteCategory(id: Long, onMoved: (Long?) -> Unit = {}) {
        viewModelScope.launch {
            val n = c.money.countInCategory(id)
            val name = state.value.category(id)?.name.orEmpty()
            if (n > ASK_OVER) {
                // Si elimina solo con la risposta (revisione, parte 3 punto 41): prima si eliminava subito e, se Android
                // chiudeva l'app con la domanda aperta, la domanda spariva e i movimenti tenevano la categoria eliminata.
                // La domanda si ricorda anche dopo la chiusura ([saved]); se si perde (app tolta dalle recenti) la
                // categoria resta com'era.
                saved[REASSIGN_ID] = id
                saved[REASSIGN_NAME] = name
                saved[REASSIGN_COUNT] = n
                _reassign.value = CategoryReassign(id, name, n, onMoved)
            } else {
                c.money.deleteCategory(id)
                c.money.moveCategory(id, null)
                onMoved(null)
            }
        }
    }

    private val _reassign = MutableStateFlow(
        saved.get<Long>(REASSIGN_ID)?.let { id ->
            // Domanda ripresa dopo che Android aveva chiuso l'app: nessuno da avvisare (l'editor riaperto segue da
            // solo la sua spesa, `ExpenseSheet`).
            CategoryReassign(id, saved.get<String>(REASSIGN_NAME).orEmpty(), saved.get<Int>(REASSIGN_COUNT) ?: 0) {}
        },
    )
    /** Categoria da eliminare con molti movimenti: in attesa della risposta «riassegnarli?». */
    val reassign: StateFlow<CategoryReassign?> = _reassign

    /**
     * Risposta: [to] = categoria in cui spostarli tutti, null = da assegnare. Solo ora la categoria si elimina. I
     * movimenti spostati possono far passare [to] all'80% o al 100% del suo budget: come ogni altro ingresso delle spese
     * passa da [MoneyActions.afterSpending] (revisione, punto 94: prima l'avviso non arrivava; scelta dell'utente del
     * 25/11/2026, «Avvisa anche qui», come per il punto 90).
     */
    fun reassignTo(to: Long?) {
        val r = _reassign.value ?: return
        _reassign.value = null
        saved.remove<Long>(REASSIGN_ID)
        viewModelScope.launch {
            c.money.deleteCategory(r.id)
            c.money.moveCategory(r.id, to)
            r.onMoved(to)
            if (to != null) MoneyActions.afterSpending(c.appContext)
        }
    }

    fun setApps(apps: Set<String>) { viewModelScope.launch { c.money.setApps(apps) } }
    fun setSymbols(symbols: List<String>) { viewModelScope.launch { c.money.setSymbols(symbols) } }
    /** Chiude per sempre il riquadro "Lettura automatica" (si configura sempre dal menu ⋮). */
    fun hideSetupCard() { viewModelScope.launch { c.money.setSetupHidden(true) } }

    private val _outcomes = Channel<Outcome>(Channel.BUFFERED)
    /** Esiti di [export] e [applyRules], per la striscia in basso della scheda: arrivano anche se la scheda era uscita di scena. */
    val outcomes: Flow<Outcome> = _outcomes.receiveAsFlow()

    /**
     * Scrive il resoconto nel file scelto. Gira qui e non nella scheda (revisione, parte 3 punto 42): al ritorno dal
     * selettore dei file la scheda può essere uscita di scena (app chiusa da Android, blocco dell'app) e il file
     * restava vuoto senza nessun messaggio, come il backup del punto 2. Cominciata, la scrittura va fino in fondo
     * (`NonCancellable`, come resoconti e backup: consolidamento, capitolo 3).
     */
    fun export(uri: Uri, from: LocalDate, to: LocalDate, pdf: Boolean, yearly: Boolean, labels: MoneyReportLabels) {
        viewModelScope.launch {
            val r = withContext(NonCancellable) {
                runLogged("Esportazione delle spese non riuscita") {
                    val list = c.money.listBetween(from, to)
                    val cats = c.money.allCategories.first().associateBy { it.id }
                    if (pdf) MoneyReport.writePdf(c.appContext, uri, list, cats, labels, yearly)
                    else MoneyReport.writeCsv(c.appContext, uri, list, cats, labels)
                }
            }
            _outcomes.send(Outcome(if (r.isSuccess) R.string.money_exported else R.string.money_export_failed))
        }
    }

    companion object {
        /** Oltre questo numero di movimenti, eliminando una categoria si chiede se riassegnarli. */
        const val ASK_OVER = 5

        private const val REASSIGN_ID = "reassign_id"
        private const val REASSIGN_NAME = "reassign_name"
        private const val REASSIGN_COUNT = "reassign_count"
        private const val MONTH = "month"
        /** Attesa prima di dire che la lettura automatica è ferma (Android la collega di solito in meno di un secondo). */
        private const val LISTENER_GRACE_MS = 5_000L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DaybriefingApp
                MoneyViewModel(app.container, createSavedStateHandle())
            }
        }
    }
}
