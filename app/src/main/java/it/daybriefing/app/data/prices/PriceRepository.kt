package it.daybriefing.app.data.prices

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.data.db.PriceDao
import it.daybriefing.app.data.db.PriceItemEntity
import it.daybriefing.app.data.db.PricePointEntity
import it.daybriefing.app.model.enumOrNull
import it.daybriefing.app.notifications.PriceAlerts
import it.daybriefing.app.notifications.networkConstraints
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

data class PricePoint(val at: Long, val cents: Long)

/** Un articolo seguito, con lo storico dei prezzi (dal più vecchio). */
data class PriceItem(
    val id: Long,
    val url: String,
    val title: String,
    val image: String?,
    val store: String,
    val currency: String,
    val cents: Long?,
    val target: Long?,
    val available: Boolean,
    val checkedAt: Long?,
    val failures: Int,
    val createdAt: Long,
    val points: List<PricePoint>,
    /** Scelto come "Prodotto prioritario" dall'utente. */
    val priority: Boolean = false,
    /** Controllato con la frequenza dei prioritari (vedi [PricePlan.fastIds]). */
    val fast: Boolean = false,
) {
    val lowest: PricePoint? get() = points.minByOrNull { it.cents }
    val highest: PricePoint? get() = points.maxByOrNull { it.cents }
    /** Variazione rispetto al prezzo precedente (negativa = è sceso). */
    val change: Long? get() = if (points.size >= 2) points.last().cents - points[points.size - 2].cents else null
    val targetReached: Boolean get() = target != null && cents != null && cents <= target
}

sealed interface AddResult {
    data class Added(val id: Long) : AddResult
    data class Already(val id: Long) : AddResult
    /** Pagina non raggiungibile o senza prezzo leggibile. */
    data object NoPrice : AddResult
    /** Negozio che blocca la lettura dei prezzi (AliExpress): non si prova nemmeno. */
    data object Blocked : AddResult
}

/** Ogni quanto si controllano i prodotti (e le spedizioni) non prioritari. I nomi sono salvati: non rinominarli. */
enum class PriceFrequency {
    NORMAL, OFTEN;

    companion object {
        /** Dal nome salvato; sconosciuto o assente = [NORMAL]. */
        fun of(name: String?): PriceFrequency = enumOrNull<PriceFrequency>(name) ?: NORMAL
    }
}

data class PricePrefs(
    val frequency: PriceFrequency = PriceFrequency.NORMAL,
    /** "Massima frequenza per ogni prodotto". */
    val allFast: Boolean = false,
    /** Ogni quanti minuti si controllano i prodotti prioritari ([PricePlan.FAST_CHOICES]). */
    val fastMinutes: Int = PricePlan.FAST_DEFAULT,
)

/** Quando avvisare (logica pura, provata nei test). */
object PriceRules {
    /**
     * Con [target]: avviso quando il prezzo arriva sotto (o uguale), poi di nuovo solo se scende ancora.
     * Senza: avviso a ogni ribasso rispetto al prezzo precedente.
     */
    fun shouldNotify(previous: Long?, now: Long, target: Long?, lastNotified: Long?): Boolean = when {
        target != null -> now <= target && (lastNotified == null || now < lastNotified)
        else -> previous != null && now < previous
    }

    /** Prezzo dell'ultimo avviso da ricordare dopo questo controllo (si azzera se il prezzo risale sopra la soglia). */
    fun nextNotified(now: Long, target: Long?, notified: Boolean, lastNotified: Long?): Long? = when {
        notified -> now
        target != null && now > target -> null
        target == null -> null
        else -> lastNotified
    }
}

/** Quali prodotti controllare e ogni quanto (logica pura, provata nei test). */
object PricePlan {
    /** Minuti tra un controllo e l'altro dei prodotti prioritari: sceglie l'utente (anche con i dati mobili). */
    val FAST_CHOICES = listOf(5, 10)
    const val FAST_DEFAULT = 10
    val OFTEN: Long = TimeUnit.HOURS.toMillis(2)
    val NORMAL: Long = TimeUnit.HOURS.toMillis(8)

    /** Un prodotto (o una spedizione) per il piano. */
    data class Entry(val id: Long, val createdAt: Long, val priority: Boolean)

    /**
     * Controllati come prioritari: tutti quelli scelti, o tutti con "Massima frequenza". Senza limiti dal 02/12/2026
     * (prima, senza Premium, solo il primo scelto e i primi 5 prodotti). Stessa regola per le spedizioni.
     */
    fun fastIds(items: List<Entry>, allFast: Boolean): Set<Long> =
        items.filter { allFast || it.priority }.map { it.id }.toSet()

    /** Ogni quanto controllare un prodotto. Uguale con Wi-Fi e dati mobili: l'app avvisa, non decide. */
    fun interval(fast: Boolean, fastMinutes: Int, frequency: PriceFrequency): Long = when {
        fast -> TimeUnit.MINUTES.toMillis(fastMinutes.toLong())
        frequency == PriceFrequency.OFTEN -> OFTEN
        else -> NORMAL
    }

    /** Dati al giorno, all'incirca, per [count] prodotti controllati ogni [minutes] minuti (mezzo MB a controllo). */
    fun megabytesPerDay(count: Int, minutes: Int): Int = (24 * 60 / minutes.coerceAtLeast(1)) * count / 2

    /** Tocca controllare? Un po' di anticipo è ammesso: Android non fa partire i lavori al minuto esatto. */
    fun due(lastAttempt: Long?, interval: Long, now: Long): Boolean =
        lastAttempt == null || now - lastAttempt >= interval - minOf(interval / 3, TimeUnit.MINUTES.toMillis(30))

    /**
     * Ordine dei controlli in background: prima chi è più in ritardo sul suo turno ([dueAt] = ultimo tentativo +
     * intervallo; null = mai provato, subito); a parità l'ordine di prima. Android ferma un lavoro dopo circa 10 minuti:
     * con l'ordine fisso di creazione e decine di pagine lente si rileggevano sempre i primi e gli ultimi non arrivavano
     * mai (18/11/2026). Il turno, non solo l'ultimo tentativo, così i prioritari non finiscono sempre in fondo.
     */
    fun <T> mostOverdueFirst(items: List<T>, dueAt: (T) -> Long?): List<T> =
        items.sortedBy { dueAt(it) ?: Long.MIN_VALUE }

    /**
     * Ogni quanto deve svegliarsi il lavoro in background (in minuti). Con prodotti prioritari 15 (il minimo di
     * WorkManager): fa da riserva alla sveglia di 5-10 minuti ([PriceAlarm]).
     */
    fun workerMinutes(anyFast: Boolean, frequency: PriceFrequency): Long = when {
        anyFast -> 15
        frequency == PriceFrequency.OFTEN -> 120
        else -> 480
    }
}

/**
 * Prodotti seguiti: tutto sul telefono. Le pagine dei negozi si leggono dal telefono stesso ([PricePages]), in
 * background ([PriceWorker]) con la frequenza scelta; i prodotti prioritari molto più spesso.
 * Senza limiti di numero né di prioritari (dal 02/12/2026).
 */
class PriceRepository(
    private val context: Context,
    private val dao: PriceDao,
    private val store: DataStore<Preferences>,
) {
    /** Un controllo alla volta (il browser invisibile è uno solo). */
    private val mutex = Mutex()
    private val frequencyKey = stringPreferencesKey("price_frequency")
    private val allFastKey = booleanPreferencesKey("price_all_fast")
    private val fastMinutesKey = intPreferencesKey("price_fast_minutes")

    val prefs: Flow<PricePrefs> = store.data.map { p ->
        PricePrefs(
            frequency = PriceFrequency.of(p[frequencyKey]),
            allFast = p[allFastKey] ?: false,
            fastMinutes = p[fastMinutesKey]?.takeIf { it in PricePlan.FAST_CHOICES } ?: PricePlan.FAST_DEFAULT,
        )
    }

    suspend fun setFastMinutes(minutes: Int) {
        if (minutes !in PricePlan.FAST_CHOICES) return
        store.edit { it[fastMinutesKey] = minutes }
        reschedule()
    }

    val items: Flow<List<PriceItem>> = combine(dao.observeItems(), dao.observePoints()) { items, points ->
        val byItem = points.groupBy { it.itemId }
        items.map { it.toModel(byItem[it.id].orEmpty()) }
    }.flowOn(Dispatchers.Default)

    /** Segna i prodotti controllati come prioritari. */
    fun withPlan(list: List<PriceItem>, prefs: PricePrefs): List<PriceItem> {
        val fast = PricePlan.fastIds(list.map { PricePlan.Entry(it.id, it.createdAt, it.priority) }, prefs.allFast)
        return list.map { it.copy(fast = it.id in fast) }
    }

    suspend fun setFrequency(f: PriceFrequency) {
        store.edit { it[frequencyKey] = f.name }
        reschedule()
    }

    suspend fun setAllFast(on: Boolean) {
        store.edit { it[allFastKey] = on }
        reschedule()
    }

    suspend fun setPriority(id: Long, on: Boolean) {
        dao.setPriority(id, on)
        reschedule()
    }

    suspend fun add(text: String): AddResult {
        val raw = ProductLinks.find(text) ?: text.trim().takeIf { it.startsWith("www.") }?.let { "https://$it" } ?: return AddResult.NoPrice
        if (ProductLinks.blocked(raw)) return AddResult.Blocked
        val normalized = ProductLinks.normalize(raw)
        dao.byUrl(normalized)?.let { return AddResult.Already(it.id) }
        val read = mutex.withLock { PricePages.read(context, normalized) } ?: return AddResult.NoPrice
        val cents = read.info.cents ?: return AddResult.NoPrice
        dao.byUrl(read.url)?.let { return AddResult.Already(it.id) }
        // Letto il prezzo, il salvataggio si completa anche se intanto l'utente annulla (niente articoli senza prezzo).
        return withContext(NonCancellable) { insert(read, cents) }
    }

    private suspend fun insert(read: PageRead, cents: Long): AddResult {
        val now = System.currentTimeMillis()
        val id = dao.insert(
            PriceItemEntity(
                url = read.url,
                title = read.info.title ?: ProductLinks.store(read.url),
                imageUrl = read.info.image,
                currency = read.info.currency ?: "€",
                cents = cents,
                available = read.info.available,
                checkedAt = now,
                attemptAt = now,
                createdAt = now,
            ),
        )
        dao.insertPoint(PricePointEntity(itemId = id, at = now, cents = cents))
        reschedule()
        return AddResult.Added(id)
    }

    /**
     * Rilegge il prezzo; restituisce true se l'ha trovato. Avvisa con una notifica se è sceso (vedi [PriceRules]).
     * [every]: dal controllo in background, si legge solo se tocca ancora (vedi [checkDue]).
     */
    suspend fun refresh(id: Long, every: Long? = null): Boolean = mutex.withLock {
        val before = dao.item(id) ?: return@withLock false
        // Due controlli in background insieme (quello periodico e quello della sveglia dei prioritari, che partono tutti e
        // due quando torna la rete) avevano preso l'elenco prima di mettersi in fila: ogni prodotto si leggeva due volte.
        // Qui, in fila, si guarda l'ultimo tentativo vero (18/11/2026).
        if (every != null && !PricePlan.due(before.attemptAt ?: before.checkedAt, every, System.currentTimeMillis())) return@withLock false
        val url = before.url
        val read = PricePages.read(context, url)
        // La lettura dura fino a 35 s e intanto l'utente può cambiare «Avvisami», la priorità o smettere di seguirlo: si
        // scrive sulla riga riletta adesso. Prima si riscriveva quella letta all'inizio, annullando le modifiche, e un
        // prodotto eliminato lasciava un punto orfano in price_points e mandava l'avviso lo stesso (18/11/2026).
        // Link diverso: un ripristino ha messo un altro prodotto con lo stesso id, il prezzo letto non è il suo.
        val e = dao.item(id)?.takeIf { it.url == url } ?: return@withLock false
        val cents = read?.info?.cents
        val now = System.currentTimeMillis()
        if (read == null || cents == null) {
            dao.update(e.copy(failures = e.failures + 1, attemptAt = now))
            return@withLock false
        }
        val notify = PriceRules.shouldNotify(e.cents, cents, e.targetCents, e.notifiedCents)
        val saved = dao.update(
            e.copy(
                cents = cents,
                currency = read.info.currency ?: e.currency,
                imageUrl = e.imageUrl ?: read.info.image,
                available = read.info.available,
                checkedAt = now,
                attemptAt = now,
                failures = 0,
                notifiedCents = PriceRules.nextNotified(cents, e.targetCents, notify, e.notifiedCents),
            ),
        ) > 0
        // 0 righe: eliminato un attimo fa, niente punto né avviso.
        if (!saved) return@withLock false
        if (cents != e.cents) dao.insertPoint(PricePointEntity(itemId = id, at = now, cents = cents))
        if (notify) PriceAlerts.notify(context, e.id, e.title, ProductLinks.store(e.url), e.url, e.cents, cents, e.currency, e.targetCents)
        true
    }

    /** Controllo in background: solo i prodotti a cui tocca (prioritari spesso, gli altri come scelto). */
    suspend fun checkDue() {
        val list = dao.items()
        val p = prefs.first()
        val fast = PricePlan.fastIds(list.map { it.planEntry() }, p.allFast)
        val now = System.currentTimeMillis()
        list.map { it to PricePlan.interval(it.id in fast, p.fastMinutes, p.frequency) }
            .filter { (item, every) -> PricePlan.due(item.attemptAt ?: item.checkedAt, every, now) }
            .let { due -> PricePlan.mostOverdueFirst(due) { (item, every) -> (item.attemptAt ?: item.checkedAt)?.plus(every) } }
            .forEach { (item, every) -> runLogged("Prezzo non aggiornato") { refresh(item.id, every) } }
    }

    /** Programma il lavoro in background con la frequenza che serve (o lo toglie se non c'è nulla da seguire). */
    suspend fun reschedule() {
        val list = dao.items()
        if (list.isEmpty()) {
            PriceWorker.cancel(context)
            PriceAlarm.cancel(context)
            return
        }
        val p = prefs.first()
        PriceWorker.schedule(context, PricePlan.workerMinutes(anyFast(list), p.frequency))
        armAlarm()
    }

    /** Sveglia di 5-10 minuti solo se c'è almeno un prodotto prioritario. */
    suspend fun armAlarm() {
        if (anyFast(dao.items())) PriceAlarm.schedule(context, prefs.first().fastMinutes) else PriceAlarm.cancel(context)
    }

    private suspend fun anyFast(list: List<PriceItemEntity>): Boolean =
        PricePlan.fastIds(list.map { it.planEntry() }, prefs.first().allFast).isNotEmpty()

    suspend fun setTarget(id: Long, cents: Long?) {
        val e = dao.item(id) ?: return
        dao.update(e.copy(targetCents = cents?.takeIf { it > 0 }, notifiedCents = null))
    }

    suspend fun delete(id: Long) {
        dao.deletePoints(id)
        dao.delete(id)
        reschedule()
    }

    private fun PriceItemEntity.planEntry() = PricePlan.Entry(id, createdAt, priority)

    private fun PriceItemEntity.toModel(points: List<PricePointEntity>) = PriceItem(
        id = id, url = url, title = title, image = imageUrl, store = ProductLinks.store(url), currency = currency,
        cents = cents, target = targetCents, available = available, checkedAt = checkedAt, failures = failures,
        createdAt = createdAt, points = points.sortedBy { it.at }.map { PricePoint(it.at, it.cents) }, priority = priority,
    )
}

/**
 * Lavoro in background dei prezzi: si sveglia ogni 15 minuti se c'è un prodotto prioritario, altrimenti ogni 2 o 8
 * ore, e controlla solo i prodotti a cui tocca. Solo con la rete e la batteria non scarica.
 */
class PriceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        (applicationContext as DaybriefingApp).container.prices.checkDue()
        return Result.success()
    }

    companion object {
        internal const val WORK = "prices"

        fun schedule(context: Context, minutes: Long) {
            val request = PeriodicWorkRequestBuilder<PriceWorker>(minutes, TimeUnit.MINUTES)
                .setConstraints(networkConstraints(batteryNotLow = true))
                .build()
            // UPDATE: se cambia la frequenza si aggiorna il lavoro già programmato (senza ripartire da zero).
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        fun cancel(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(WORK)
    }
}
