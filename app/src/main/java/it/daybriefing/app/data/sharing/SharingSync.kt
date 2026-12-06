package it.daybriefing.app.data.sharing

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import it.daybriefing.app.AppContainer
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.data.notes.Drawing
import it.daybriefing.app.data.tasks.TaskStats
import it.daybriefing.app.notifications.NudgeNotifications
import it.daybriefing.app.notifications.networkConstraints
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.TimeUnit

/**
 * Tiene aggiornati sul server i dati delle sezioni che l'utente condivide: quando cambiano (con una piccola attesa,
 * così una raffica di modifiche diventa un solo invio) e, in background, ogni qualche ora.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class SharingSync(private val c: AppContainer) {

    /** Gira finché l'app è aperta; non avvia Firebase se l'utente non è in un gruppo. */
    fun start(scope: CoroutineScope) = scope.launch {
        // "Ricordaglielo" ad app chiusa: controllo ogni 15 minuti, solo mentre si è in un gruppo.
        launch {
            c.sharing.local.map { it.grouped }.distinctUntilChanged().collect { grouped ->
                if (grouped) {
                    scheduleNudges(c.appContext)
                } else {
                    WorkManager.getInstance(c.appContext).cancelUniqueWork(NUDGE_WORK)
                    // Senza il controllo la Veglia non butterebbe più gli orari delle dosi che conosceva.
                    if (c.sharing.watchPlans().isNotEmpty()) c.sharing.saveWatchPlans(emptySet())
                }
            }
        }
        // Per ogni gruppo, le sezioni che ci condivido (ognuna parte per conto suo quando cambia).
        // Si riparte anche al cambio di giorno: i flussi delle sezioni prendono «oggi» e il mese quando nascono, e fino
        // al 18/11/2026 restavano quelli dell'avvio dell'app (cose fatte oggi mandate come fatte ieri, spese del mese
        // nuovo che non partivano). Le sezioni non cambiate non si riscrivono: `publishArea` confronta l'impronta.
        c.sharing.local.map { l -> l.groups }.distinctUntilChanged()
            .flatMapLatest { groups -> if (groups.isEmpty()) flowOf(groups) else days().map { groups } }
            .collectLatest { groups ->
            coroutineScope {
                groups.forEach { g ->
                    g.areas.forEach { area ->
                        launch { payloads(area, g).debounce(2_000).collect { runLogged("Condivisione: invio di $area non riuscito") { c.sharing.publishArea(g.id, area, it) } } }
                    }
                    if (SharedArea.NOTES in g.areas) launch {
                        drawings().debounce(2_000).collect { runLogged("Condivisione: invio dei disegni non riuscito") { c.sharing.publishDrawings(g.id, it) } }
                    }
                }
            }
        }
    }

    /** Invio di tutto (se cambiato), segno di vita e pulizia di chi ha lasciato il gruppo senza uscire. */
    suspend fun runOnce() {
        // Spese in comune: segno di vita e pulizia (indipendenti dal gruppo della giornata).
        runLogged("Spese in comune: pulizia non riuscita") { c.splits.heartbeatAndCleanup() }
        if (!c.sharing.isGrouped()) return
        c.sharing.local.first().groups.forEach { g ->
            g.areas.forEach { area ->
                runLogged("Condivisione: invio di $area non riuscito") { c.sharing.publishArea(g.id, area, payloads(area, g).first()) }
            }
            if (SharedArea.NOTES in g.areas) {
                runLogged("Condivisione: invio dei disegni non riuscito") { c.sharing.publishDrawings(g.id, drawings().first()) }
            }
        }
        c.sharing.heartbeat()
        c.sharing.loadedGroups()?.forEach { g -> runLogged("Condivisione: pulizia del gruppo non riuscita") { c.sharing.cleanupStale(g) } }
    }

    /** La data di oggi, riletta ogni minuto: cambia a mezzanotte e anche quando si spostano data o fuso del telefono. */
    private fun days(): Flow<LocalDate> = flow {
        while (true) {
            emit(LocalDate.now())
            delay(60_000)
        }
    }.distinctUntilChanged()

    /** I disegni delle note condivise; cambia solo quando cambia un disegno (non il testo di una nota). */
    private fun drawings(): Flow<Map<Long, Drawing>> =
        c.notes.notes.map { SharedCodec.drawingsOf(it) }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /** Il pacchetto di una sezione per il gruppo [g] (per il Ciclo contano le scelte del diario di quel gruppo). */
    private fun payloads(area: SharedArea, g: LocalGroup): Flow<AreaPayload> = when (area) {
        SharedArea.DEADLINES -> combine(c.deadlines.active, c.birthdays.enabled, c.birthdays.importedCount) { d, _, _ -> d }
            .mapLatest { d ->
                val birthdays = runLogged("Condivisione: compleanni non letti") { c.birthdays.upcoming(LocalDate.now(), withinDays = 7) }.getOrDefault(emptyList())
                SharedCodec.deadlines(d, birthdays)
            }
        SharedArea.TASKS -> {
            val today = LocalDate.now()
            combine(c.tasks.defs, c.tasks.history, c.todos.on(today), c.todos.upcoming(today)) { defs, history, now, next ->
                val todos = (now + next).filterNot { it.undated }
                SharedCodec.tasks(
                    defs, history, TaskStats.compute(defs, history, today).currentRun,
                    todos, todos.filter { it.done }.associate { it.id to today.toEpochDay() }, today,
                )
            }
        }
        SharedArea.MEDICINES -> combine(c.medicines.all, c.medicines.intakes) { m, i -> SharedCodec.medicines(m, i, LocalDate.now()) }
        SharedArea.MOOD -> c.health.moods.map { SharedCodec.moods(it, LocalDate.now()) }
        // Diario del ciclo solo se scelto per questo gruppo; «solo oggi» prende la data quando il flusso nasce, e il
        // flusso riparte a ogni cambio di giorno (vedi `start`).
        SharedArea.CYCLE -> if (g.cycleDiary == CycleDiaryShare.NONE) c.health.periods.map { SharedCodec.cycle(it) } else {
            val today = LocalDate.now()
            combine(c.health.periods, c.health.cycleDays) { p, d -> SharedCodec.cycle(p, d, g.cycleDiary, g.cycleIntimacy, today) }
        }
        SharedArea.MONEY -> {
            val month = YearMonth.now()
            combine(c.money.between(month.minusMonths(1).atDay(1), month.atEndOfMonth()), c.money.allCategories) { e, k -> SharedCodec.money(e, k) }
        }
        SharedArea.NOTES -> c.notes.notes.map { SharedCodec.notes(it) }
        SharedArea.SHOPPING -> combine(c.shopping.lists, c.money.prefs.map { it.symbols.firstOrNull()?.let(Currencies::currencyOf) ?: Currencies.default() }) { l, cur ->
            SharedCodec.shopping(l, cur, System.currentTimeMillis())
        }
        SharedArea.DIET -> c.diets.diets.map { SharedCodec.diets(it) }
        SharedArea.PARCELS -> c.parcels.parcels.map { SharedCodec.parcels(it, System.currentTimeMillis()) }
        SharedArea.PRICES -> c.prices.items.map { SharedCodec.prices(it) }
        // Solo le carte salvate sul telefono: quelle che altri condividono con me non ripartono.
        SharedArea.LOYALTY -> c.shopping.cards.map { SharedCodec.loyalty(it) }
        SharedArea.RECIPES -> c.diets.recipes.map { SharedCodec.recipes(it) }
    }.flowOn(Dispatchers.Default)

    companion object {
        internal const val WORK = "sharing-sync"
        internal const val NUDGE_WORK = "sharing-nudges"

        /**
         * Il minimo che Android concede per un lavoro periodico è 15 minuti: è il ritardo massimo di un promemoria ad
         * app chiusa (senza un server che lo spinga). Con l'app aperta arriva subito.
         */
        private fun scheduleNudges(context: Context) {
            val request = PeriodicWorkRequestBuilder<NudgeWorker>(15, TimeUnit.MINUTES)
                .setConstraints(networkConstraints())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NUDGE_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /** In background ogni 6 ore circa, solo con la rete. Se l'utente non è in un gruppo il lavoro finisce subito. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<SharingWorker>(6, TimeUnit.HOURS, 1, TimeUnit.HOURS)
                .setConstraints(networkConstraints())
                .setInitialDelay(1, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}

/** Prende i "Ricordaglielo" arrivati mentre l'app era chiusa e li mostra. */
class NudgeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runLogged("Promemoria del gruppo non letti") { NudgeNotifications.deliver(applicationContext) }
        // Veglia sulle medicine di chi si segue.
        runLogged("Veglia sulle medicine non riuscita") { MedicineWatch.check(applicationContext) }
        return Result.success()
    }
}

class SharingWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as DaybriefingApp).container
        runLogged("Condivisione in background non riuscita") { c.sharingSync.runOnce() }
        return Result.success()
    }
}
