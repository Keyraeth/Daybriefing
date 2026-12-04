package it.daybriefing.app.data.money

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import it.daybriefing.app.data.db.BudgetEntity
import it.daybriefing.app.data.db.ExpenseCategoryEntity
import it.daybriefing.app.data.db.ExpenseEntity
import it.daybriefing.app.data.db.MoneyDao
import it.daybriefing.app.data.db.SubscriptionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

data class Expense(
    val id: Long,
    val cents: Long,
    val currency: String,
    val income: Boolean,
    val categoryId: Long?,
    val note: String,
    val sourceApp: String?,
    val at: LocalDateTime,
    val auto: Boolean,
)

/** [deleted]: eliminata, non si sceglie più (i suoi movimenti sono stati spostati: [MoneyRepository.moveCategory]). */
data class ExpenseCategory(val id: Long, val name: String, val emoji: String, val color: Int, val deleted: Boolean = false)

/** Budget mensile: [categoryId] 0 = tutte le spese. */
data class Budget(val categoryId: Long, val cents: Long, val currency: String)

/** Abbonamento (spesa che si ripete ogni [everyMonths] mesi), con la scadenza che ricorda il pagamento. */
data class Subscription(
    val id: Long = 0,
    val name: String,
    val cents: Long,
    val currency: String,
    val categoryId: Long? = null,
    val everyMonths: Int = 1,
    val deadlineId: Long? = null,
    val autoRecord: Boolean = true,
    val createdAt: Long = 0,
    /** Eliminato (disdetto) in quel momento: conta nei mesi prima, non da quel mese in poi. */
    val deletedAt: Long? = null,
    /** Ultimo pagamento (mutuo, debito): dopo che lo si segna come fatto la spesa ricorrente finisce. Null = senza fine. */
    val endDay: LocalDate? = null,
    /** Interessi all'anno in centesimi di punto (250 = +2,5%), solo per il conto di quanto resta ([SubscriptionEnd]). */
    val interestBp: Int = 0,
) {
    /** Quanto pesa in un mese (un annuale da 120 € = 10 € al mese). */
    val monthlyCents: Long get() = cents / everyMonths.coerceAtLeast(1)
}

object BudgetMath {
    /** Spese del mese per un budget (categoria o tutte), nella sua valuta. */
    fun spent(expenses: List<Expense>, b: Budget): Long =
        expenses.filter { !it.income && it.currency == b.currency && (b.categoryId == 0L || it.categoryId == b.categoryId) }.sumOf { it.cents }

    /** Soglia appena superata (80 o 100 %), tra quelle non ancora avvisate. */
    fun newThreshold(spent: Long, b: Budget, alreadyAlerted: Set<Int>): Int? {
        if (b.cents <= 0) return null
        val pct = spent * 100 / b.cents
        return listOf(100, 80).firstOrNull { pct >= it && it !in alreadyAlerted }
    }

    /**
     * Soglie già avvisate ([alerted], come "2026-11|5|80") che restano dopo aver tolto una spesa: quelle del mese
     * [month] non più raggiunte si tolgono, così tornano da avvisare. Le altre (altri mesi, budget tolti) restano.
     */
    fun stillReached(alerted: Set<String>, month: String, budgets: List<Budget>, expenses: List<Expense>): Set<String> =
        alerted.filterTo(mutableSetOf()) { key ->
            val parts = key.split('|')
            if (parts.size != 3 || parts[0] != month) return@filterTo true
            val b = budgets.firstOrNull { it.categoryId == parts[1].toLongOrNull() } ?: return@filterTo true
            val threshold = parts[2].toIntOrNull() ?: return@filterTo true
            b.cents > 0 && spent(expenses, b) * 100 / b.cents >= threshold
        }

    /** Totale al mese degli abbonamenti, per valuta. */
    fun monthlySubscriptions(list: List<Subscription>): Map<String, Long> =
        list.groupBy { it.currency }.mapValues { (_, l) -> l.sumOf { it.monthlyCents } }
}

/**
 * Pagamento di un abbonamento segnato come fatto (scelta dell'utente del 17/11/2026): [due] = scadenza segnata,
 * [next] = la successiva (null se non si ripete), [today] = quando lo si segna.
 */
object SubscriptionPayment {
    /**
     * Giorno della spesa: oggi (il giorno vero del pagamento, anche se in ritardo: affitto entro il 5 pagato il 7 → il 7),
     * tranne per un pagamento **arretrato**, cioè quando anche la scadenza successiva è già arrivata (segnando di fila
     * agosto, settembre, ottobre a novembre): allora il giorno della sua scadenza, così finisce nel suo mese.
     */
    fun day(due: LocalDate, next: LocalDate?, today: LocalDate): LocalDate =
        if (next != null && !next.isAfter(today) && due.isBefore(today)) due else today

    /**
     * Dove cercare la stessa spesa già registrata (es. letta dalla notifica della banca), per non raddoppiarla: dai 3
     * giorni prima della scadenza fino a oggi, senza entrare nel periodo successivo (lì c'è il pagamento dopo).
     */
    fun duplicateRange(due: LocalDate, next: LocalDate?, today: LocalDate): ClosedRange<LocalDate> {
        val from = minOf(due, today).minusDays(3)
        val to = next?.minusDays(1)?.let { minOf(it, today) } ?: today
        return from..maxOf(from, to)
    }
}

/** Scelte dell'utente per la lettura automatica: da quali app e quali simboli di valuta. */
data class MoneyPrefs(
    val apps: Set<String> = emptySet(),
    val symbols: List<String> = listOf(Currencies.default()),
    /** L'utente ha chiuso il riquadro "Lettura automatica" nella scheda Spese (resta nel menu ⋮). */
    val setupHidden: Boolean = false,
    /** Regole automatiche per le categorie. */
    val rules: List<MoneyRule> = emptyList(),
)

/** Regola: se il testo contiene [keyword] (maiuscole indifferenti), la spesa va in [categoryId]. */
@Serializable
data class MoneyRule(
    @SerialName("k") val keyword: String,
    @SerialName("c") val categoryId: Long,
)

object MoneyRules {
    /** La prima regola che corrisponde a uno dei testi (nota, testo della notifica, nome dell'app), o null. */
    fun match(rules: List<MoneyRule>, vararg texts: String?): Long? =
        rules.firstOrNull { r -> r.keyword.isNotBlank() && texts.any { it?.contains(r.keyword.trim(), ignoreCase = true) == true } }?.categoryId
}

/** Totali di un periodo per una valuta. */
data class MoneyTotals(val currency: String, val spent: Long, val income: Long) {
    val balance: Long get() = income - spent
}

/** Speso in una categoria ([categoryId] null = da assegnare) in una valuta. */
data class CategorySum(val categoryId: Long?, val currency: String, val cents: Long)

/** Spese, categorie e preferenze della lettura automatica. Lo storico non si cancella mai da solo (archivio). */
class MoneyRepository(private val dao: MoneyDao, private val store: DataStore<Preferences>) {

    private val appsKey = stringSetPreferencesKey("money_apps")
    private val symbolsKey = stringPreferencesKey("money_symbols")
    private val setupHiddenKey = booleanPreferencesKey("money_setup_hidden")
    private val rulesKey = stringPreferencesKey("money_rules")
    private val rulesSerializer = ListSerializer(MoneyRule.serializer())

    val prefs: Flow<MoneyPrefs> = store.data.map { p ->
        MoneyPrefs(
            apps = p[appsKey] ?: emptySet(),
            symbols = p[symbolsKey]?.split('\u001F')?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() } ?: listOf(Currencies.default()),
            setupHidden = p[setupHiddenKey] ?: false,
            rules = p[rulesKey]?.let { runCatching { Json.decodeFromString(rulesSerializer, it) }.getOrNull() }.orEmpty(),
        )
    }

    suspend fun setRules(rules: List<MoneyRule>) = store.edit {
        it[rulesKey] = Json.encodeToString(rulesSerializer, rules.filter { r -> r.keyword.isNotBlank() })
    }

    /** Applica le regole alle spese già salvate senza categoria (solo la nota: il testo delle notifiche non si conserva). */
    suspend fun applyRulesToUncategorized(): Int {
        val rules = activeRules(prefs.first().rules)
        if (rules.isEmpty()) return 0
        var n = 0
        listBetween(LocalDate.of(2000, 1, 1), LocalDate.now().plusYears(1)).filter { it.categoryId == null && !it.income }.forEach { e ->
            MoneyRules.match(rules, e.note, e.sourceApp)?.let { cat -> save(e.copy(categoryId = cat)); n++ }
        }
        return n
    }

    suspend fun setApps(apps: Set<String>) = store.edit { it[appsKey] = apps }
    suspend fun setSetupHidden(hidden: Boolean) = store.edit { it[setupHiddenKey] = hidden }
    suspend fun setSymbols(symbols: List<String>) = store.edit { it[symbolsKey] = symbols.distinct().joinToString("\u001F") }

    fun between(from: LocalDate, to: LocalDate): Flow<List<Expense>> =
        dao.observeBetween(from.toEpochDay(), to.toEpochDay()).map { list -> list.map { it.toModel() } }.flowOn(Dispatchers.Default)

    /**
     * Movimenti del mese fino a [today]: quelli con data futura stanno in «In arrivo» e contano nei totali, nel budget
     * e nel widget solo dal loro giorno (scelta dell'utente del 17/11/2026).
     */
    fun month(m: YearMonth, today: LocalDate = LocalDate.now()): Flow<List<Expense>> = between(m.atDay(1), minOf(m.atEndOfMonth(), today))

    /** Movimenti con data dopo [today] (riquadro «In arrivo»), dal più vicino. */
    fun upcoming(today: LocalDate): Flow<List<Expense>> =
        between(today.plusDays(1), LocalDate.of(2999, 12, 31)).map { list -> list.sortedBy { it.at } }

    suspend fun listBetween(from: LocalDate, to: LocalDate): List<Expense> =
        dao.between(from.toEpochDay(), to.toEpochDay()).map { it.toModel() }

    /** Anno del primo movimento (per l'archivio); null se non ce ne sono. */
    val firstYear: Flow<Int?> = dao.observeFirstDay().map { d -> d?.let { LocalDate.ofEpochDay(it).year } }

    /** Categorie da scegliere (attive). */
    val categories: Flow<List<ExpenseCategory>> = dao.observeCategories().map { list ->
        list.map { ExpenseCategory(it.id, it.name, it.emoji, it.color) }
    }

    /** Anche le eliminate: per nomi e colori dei movimenti passati (elenchi, resoconti, "il tuo mese"). */
    val allCategories: Flow<List<ExpenseCategory>> = dao.observeAllCategories().map { list ->
        list.map { ExpenseCategory(it.id, it.name, it.emoji, it.color, it.deleted) }
    }

    /** Regole che puntano a categorie ancora attive (una categoria eliminata non si assegna più). */
    suspend fun activeRules(rules: List<MoneyRule>): List<MoneyRule> {
        val active = dao.categories().filter { !it.deleted }.map { it.id }.toSet()
        return rules.filter { it.categoryId in active }
    }

    /** Al primo uso: categorie di partenza (l'utente può cambiarle o eliminarle). */
    suspend fun ensureDefaultCategories(names: List<Pair<String, String>>) {
        if (dao.categoryCount() > 0) return
        names.forEachIndexed { i, (emoji, name) ->
            dao.insertCategory(ExpenseCategoryEntity(name = name, emoji = emoji, color = CATEGORY_COLORS[i % CATEGORY_COLORS.size], position = i))
        }
    }

    suspend fun saveCategory(c: ExpenseCategory): Long =
        if (c.id == 0L) {
            dao.insertCategory(ExpenseCategoryEntity(name = c.name.trim(), emoji = c.emoji, color = c.color, position = dao.categoryCount()))
        } else {
            val old = dao.categories().firstOrNull { it.id == c.id }
            dao.updateCategory(ExpenseCategoryEntity(c.id, c.name.trim(), c.emoji, c.color, old?.position ?: 0, old?.deleted ?: false))
            c.id
        }

    /** Quanti movimenti (anche passati e futuri) hanno questa categoria. */
    suspend fun countInCategory(id: Long): Int = dao.countInCategory(id)

    /**
     * Sparisce dalle scelte (e il suo budget). I suoi movimenti vanno spostati subito dopo con [moveCategory]
     * (scelta dell'utente del 17/11/2026: diventano «Da assegnare» o vanno tutti in un'altra categoria; prima i
     * movimenti passati la tenevano e sembrava non eliminata).
     */
    suspend fun deleteCategory(id: Long) {
        dao.markCategoryDeleted(id)
        dao.deleteBudget(id)
    }

    /**
     * Sposta movimenti (anche passati), abbonamenti e regole automatiche di una categoria in un'altra
     * (null = da assegnare; le regole senza categoria le toglie già [activeRules]).
     */
    suspend fun moveCategory(from: Long, to: Long?) {
        dao.moveExpensesCategory(from, to)
        dao.moveSubscriptionsCategory(from, to)
        if (to != null) {
            val rules = prefs.first().rules
            if (rules.any { it.categoryId == from }) setRules(rules.map { if (it.categoryId == from) it.copy(categoryId = to) else it })
        }
    }

    suspend fun save(e: Expense): Long {
        val zone = ZoneId.systemDefault()
        val entity = ExpenseEntity(
            id = e.id,
            amountCents = e.cents,
            currency = e.currency,
            income = e.income,
            categoryId = e.categoryId,
            note = e.note.trim(),
            sourceApp = e.sourceApp,
            at = e.at.atZone(zone).toInstant().toEpochMilli(),
            epochDay = e.at.toLocalDate().toEpochDay(),
            auto = e.auto,
        )
        return if (e.id == 0L) dao.insert(entity) else { dao.update(entity); e.id }
    }

    suspend fun delete(id: Long) = dao.delete(id)

    /**
     * Spesa letta da una notifica: salvata subito. La stessa notifica può arrivare più volte (aggiornamenti, oppure
     * ripubblicata dall'app dopo un riavvio del telefono, con la sua ora originale [at]): lo stesso importo dalla
     * stessa app entro 2 minuti da quell'ora si ignora.
     */
    suspend fun addAuto(amount: MoneyParser.Amount, appLabel: String, at: Long, income: Boolean, categoryId: Long? = null): Boolean =
        // Una notifica alla volta: due arrivate insieme (pubblicata e subito aggiornata) passavano tutte e due il
        // controllo dei doppioni, perché ognuna contava prima che l'altra avesse salvato.
        autoLock.withLock {
            if (dao.countBetween(amount.cents, amount.symbol, appLabel, at - 120_000, at + 120_000) > 0) return@withLock false
            save(Expense(0, amount.cents, amount.symbol, income, categoryId, "", appLabel, localDateTimeOf(at), auto = true))
            true
        }

    private val autoLock = Mutex()

    // ---------------- Budget mensili ----------------

    /** Budget per categoria (0 = tutte le spese). */
    val budgets: Flow<Map<Long, Budget>> = dao.observeBudgets().map { list -> list.associate { it.categoryId to it.toModel() } }

    suspend fun budgetsNow(): List<Budget> = dao.budgets().map { it.toModel() }

    /** Imposta (centesimi > 0) o toglie (null/0) il budget di una categoria. */
    suspend fun setBudget(categoryId: Long, cents: Long?, currency: String) {
        if (cents == null || cents <= 0) dao.deleteBudget(categoryId)
        else dao.putBudget(BudgetEntity(categoryId, cents, currency))
    }

    private val budgetAlertedKey = stringSetPreferencesKey("budget_alerted")

    /** Soglie già avvisate, come "2026-11|5|80" (mese, categoria, percentuale). */
    suspend fun budgetAlerted(): Set<String> = store.data.first()[budgetAlertedKey].orEmpty()
    suspend fun setBudgetAlerted(set: Set<String>) = store.edit { it[budgetAlertedKey] = set }

    // ---------------- Abbonamenti ----------------

    val subscriptions: Flow<List<Subscription>> = dao.observeSubscriptions().map { list -> list.map { it.toModel() } }

    /** Anche quelli eliminati: il totale dei mesi passati li conta finché c'erano. */
    val allSubscriptions: Flow<List<Subscription>> = dao.observeAllSubscriptions().map { list -> list.map { it.toModel() } }

    suspend fun subscriptionOfDeadline(deadlineId: Long): Subscription? = dao.subscriptionOfDeadline(deadlineId)?.toModel()

    /** Salva e restituisce l'id. */
    suspend fun saveSubscription(s: Subscription): Long {
        val e = SubscriptionEntity(
            id = s.id, name = s.name.trim(), cents = s.cents, currency = s.currency, categoryId = s.categoryId,
            everyMonths = s.everyMonths.coerceAtLeast(1), deadlineId = s.deadlineId, autoRecord = s.autoRecord,
            // Modificandolo restano la data di creazione e l'eventuale eliminazione.
            createdAt = s.createdAt.takeIf { it > 0 } ?: System.currentTimeMillis(), deletedAt = s.deletedAt,
            endEpochDay = s.endDay?.toEpochDay(), interestBp = s.interestBp,
        )
        return if (s.id == 0L) dao.insertSubscription(e) else { dao.updateSubscription(e); s.id }
    }

    /** Disdetto: non si vede più, ma resta nel totale degli abbonamenti dei mesi prima. */
    suspend fun deleteSubscription(id: Long) = dao.markSubscriptionDeleted(id, System.currentTimeMillis())

    /**
     * Abbonamento pagato (scadenza [due] segnata come fatta, [next] la successiva): si registra la spesa nel giorno di
     * [SubscriptionPayment.day], a meno che lo stesso importo non ci sia già (es. letto dalla notifica della banca,
     * [SubscriptionPayment.duplicateRange]). Restituisce l'id della spesa registrata (serve ad «Annulla»), null se
     * non l'ha registrata.
     */
    suspend fun recordPayment(s: Subscription, due: LocalDate, next: LocalDate?, today: LocalDate = LocalDate.now()): Long? {
        if (!s.autoRecord) return null
        val range = SubscriptionPayment.duplicateRange(due, next, today)
        if (dao.countSameAmount(s.cents, s.currency, range.start.toEpochDay(), range.endInclusive.toEpochDay()) > 0) return null
        val day = SubscriptionPayment.day(due, next, today)
        return save(Expense(0, s.cents, s.currency, false, s.categoryId, s.name, null, LocalDateTime.of(day, LocalTime.now()), auto = false))
    }

    /**
     * Ultimo pagamento ([lastDue]) segnato come fatto: la spesa ricorrente finisce da sola (scelta dell'utente del
     * 23/11/2026), come se fosse eliminata. Conta in «Il tuo mese» fino al mese di quel pagamento compreso, anche se
     * lo si segna in ritardo o in anticipo.
     */
    suspend fun finishSubscription(id: Long, lastDue: LocalDate) = dao.markSubscriptionDeleted(id, finishedAt(lastDue))

    /**
     * «Annulla» dopo aver segnato l'ultimo pagamento ([lastDue], scadenza [deadlineId]): la spesa ricorrente finita in
     * quel momento torna attiva. Si riconosce dall'ora di fine esatta, così non si riapre un'altra spesa finita che
     * dopo un ripristino puntasse alla stessa scadenza.
     */
    suspend fun reopenFinishedSubscription(deadlineId: Long, lastDue: LocalDate) =
        dao.reopenFinishedSubscription(deadlineId, finishedAt(lastDue))

    /** Inizio del mese dopo l'ultimo pagamento: «Il tuo mese» conta la spesa ricorrente fino al mese prima. */
    private fun finishedAt(lastDue: LocalDate): Long =
        YearMonth.from(lastDue).plusMonths(1).atDay(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun SubscriptionEntity.toModel() =
        Subscription(id, name, cents, currency, categoryId, everyMonths, deadlineId, autoRecord, createdAt, deletedAt, endEpochDay?.let(LocalDate::ofEpochDay), interestBp)

    private fun BudgetEntity.toModel() = Budget(categoryId, cents, currency)

    companion object {
        /** Colori delle categorie: quelli delle categorie di partenza e quelli tra cui scegliere modificandone una. */
        val CATEGORY_COLORS: List<Int> = listOf(
            0xFF2E9E5B, 0xFFE08A00, 0xFF3D7BD9, 0xFF8E5CD9, 0xFFD7263D, 0xFF00897B, 0xFFC2185B, 0xFF6D4C41, 0xFF546E7A, 0xFF7CB342,
        ).map { it.toInt() }

        fun totals(list: List<Expense>): List<MoneyTotals> =
            list.groupBy { it.currency }.map { (cur, items) ->
                MoneyTotals(cur, items.filterNot { it.income }.sumOf { it.cents }, items.filter { it.income }.sumOf { it.cents })
            }.sortedByDescending { it.spent + it.income }

        /**
         * Spese (non entrate) per categoria e valuta: la stessa categoria compare una volta per ogni valuta usata
         * (le valute non si sommano tra loro). Prima la valuta più usata, poi dalla spesa più grande.
         */
        fun byCategory(list: List<Expense>): List<CategorySum> {
            val order = totals(list).map { it.currency }
            return list.filter { !it.income }
                .groupBy { it.categoryId to it.currency }
                .map { (key, items) -> CategorySum(key.first, key.second, items.sumOf { it.cents }) }
                .sortedWith(compareBy<CategorySum> { order.indexOf(it.currency) }.thenByDescending { it.cents })
        }
    }
}

private fun ExpenseEntity.toModel() = Expense(
    id = id,
    cents = amountCents,
    currency = currency,
    income = income,
    categoryId = categoryId,
    note = note,
    sourceApp = sourceApp,
    at = localDateTimeOf(at),
    auto = auto,
)

private fun localDateTimeOf(epochMillis: Long): LocalDateTime = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDateTime()
