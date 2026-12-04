package it.daybriefing.app.data.parcels

import android.content.Context
import android.util.Log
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
import it.daybriefing.app.data.db.ParcelDao
import it.daybriefing.app.data.db.ParcelEntity
import it.daybriefing.app.data.prices.PriceFrequency
import it.daybriefing.app.data.prices.PricePlan
import it.daybriefing.app.data.web.HeadlessPage
import it.daybriefing.app.model.enumOrNull
import it.daybriefing.app.notifications.ParcelAlerts
import it.daybriefing.app.notifications.networkConstraints
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Una spedizione seguita, con i passaggi letti l'ultima volta (dal più recente). */
data class Parcel(
    val id: Long,
    val number: String,
    /** null = pagina scelta dall'utente ([customUrl]). */
    val carrier: Carrier?,
    val customUrl: String?,
    val title: String,
    val status: ParcelStatus,
    val events: List<TrackEvent>,
    val checkedAt: Long?,
    val failures: Int,
    val createdAt: Long,
    val deliveredAt: Long?,
    /** Scelta come "Spedizione prioritaria" dall'utente. */
    val priority: Boolean = false,
    /** Controllata con la frequenza delle prioritarie (vedi [ParcelPlan.fastIds]). */
    val fast: Boolean = false,
) {
    val latest: TrackEvent? get() = events.firstOrNull()
    /** Pagina da leggere e da aprire. */
    fun page(country: String): String? = customUrl ?: carrier?.url(number, country)
    /** Si è provato a leggerla ma lo stato non si capisce (pagina bloccata, numero non trovato, pagina diversa). */
    val unreadable: Boolean get() = events.isEmpty() && status == ParcelStatus.UNKNOWN && failures > 0
}

data class ParcelPrefs(
    /** Spedizioni non prioritarie: Normale ([ParcelPlan.NORMAL]) o Spesso ([ParcelPlan.OFTEN]). */
    val frequency: PriceFrequency = PriceFrequency.NORMAL,
    /** "Massima frequenza per ogni spedizione". */
    val allFast: Boolean = false,
    /** Ogni quanti minuti si controllano le spedizioni prioritarie ([ParcelPlan.FAST_CHOICES]). */
    val fastMinutes: Int = ParcelPlan.FAST_DEFAULT,
)

/** Quando controllare, quando avvisare e cosa mostrare in Oggi (logica pura, provata nei test). */
object ParcelPlan {
    /** Dopo tanti giorni senza consegna si smette di controllare (numero sbagliato o spedizione persa). */
    const val MAX_DAYS = 60L
    /** Aprendo il dettaglio si rilegge se l'ultima lettura è più vecchia di così. */
    val FRESH: Long = TimeUnit.MINUTES.toMillis(30)

    /** Minuti tra un controllo e l'altro delle prioritarie: 15 è il minimo di WorkManager (niente sveglie speciali). */
    val FAST_CHOICES = listOf(15, 30)
    const val FAST_DEFAULT = 30
    val NORMAL: Long = TimeUnit.HOURS.toMillis(2)
    val OFTEN: Long = TimeUnit.HOURS.toMillis(1)

    fun tracking(status: ParcelStatus, createdAt: Long, now: Long): Boolean =
        status != ParcelStatus.DELIVERED && now - createdAt < TimeUnit.DAYS.toMillis(MAX_DAYS)

    /** Prioritarie davvero, tra quelle ancora da seguire ([tracking]): stessa regola dei prodotti seguiti. */
    fun fastIds(tracked: List<PricePlan.Entry>, allFast: Boolean): Set<Long> =
        PricePlan.fastIds(tracked, allFast)

    fun interval(fast: Boolean, fastMinutes: Int, frequency: PriceFrequency): Long = when {
        fast -> TimeUnit.MINUTES.toMillis(fastMinutes.toLong())
        frequency == PriceFrequency.OFTEN -> OFTEN
        else -> NORMAL
    }

    /** Tocca controllare? Un po' di anticipo è ammesso: Android non fa partire i lavori al minuto esatto. */
    fun due(lastAttempt: Long?, interval: Long, now: Long): Boolean = PricePlan.due(lastAttempt, interval, now)

    /** Ogni quanto deve svegliarsi il lavoro in background (minuti; WorkManager non scende sotto 15). */
    fun workerMinutes(anyFast: Boolean, fastMinutes: Int, frequency: PriceFrequency): Long =
        TimeUnit.MILLISECONDS.toMinutes(interval(anyFast, fastMinutes, frequency)).coerceAtLeast(15)

    /**
     * Da mostrare in Oggi: in consegna oggi (l'ultimo passaggio è di oggi) o consegnata oggi. Un "in consegna" di ieri
     * non conta: la consegna potrebbe non essere riuscita.
     */
    fun arrivingToday(p: Parcel, today: LocalDate, zone: ZoneId): Boolean {
        fun isToday(ms: Long?) = ms != null && Instant.ofEpochMilli(ms).atZone(zone).toLocalDate() == today
        return when (p.status) {
            ParcelStatus.OUT_FOR_DELIVERY -> isToday(p.latest?.at ?: p.checkedAt)
            ParcelStatus.DELIVERED -> isToday(p.latest?.at ?: p.deliveredAt)
            // Tutti gli altri stati, anche quelli che si aggiungeranno: non arriva oggi.
            else -> false
        }
    }

    /** Cosa identifica lo stato attuale: l'ultimo passaggio o, senza passaggi, lo stato. */
    fun key(events: List<TrackEvent>, status: ParcelStatus): String? =
        events.firstOrNull()?.let { "${it.at}|${it.text}" } ?: status.takeIf { it != ParcelStatus.UNKNOWN }?.name

    /**
     * Lettura senza passaggi quando ce ne sono di salvati: pagina caricata a metà (rete lenta, passaggi disegnati dopo,
     * tempo di [it.daybriefing.app.data.web.HeadlessPage.poll] scaduto con lo stato vicino al numero). Non sostituisce
     * i passaggi salvati: prima li cancellava e mandava un avviso, poi un altro alla lettura buona dopo (18/11/2026).
     * «Consegnata» invece vale anche da sola, come prima: altrimenti la consegna non si vedrebbe (e dopo i controlli
     * si fermano, quindi niente secondo avviso).
     */
    fun partial(saved: List<TrackEvent>, read: TrackRead): Boolean =
        read.events.isEmpty() && saved.isNotEmpty() && read.status != ParcelStatus.DELIVERED

    /** Avviso se c'è un passaggio nuovo, ma non alla prima lettura (appena aggiunta la spedizione). */
    fun shouldNotify(readBefore: Boolean, oldKey: String?, newKey: String?): Boolean = readBefore && newKey != null && newKey != oldKey
}

sealed interface ParcelAdd {
    data class Added(val id: Long) : ParcelAdd
    data class Already(val id: Long) : ParcelAdd
}

/**
 * Spedizioni seguite: tutto sul telefono. La pagina di tracciamento del corriere si legge dal telefono stesso, in un
 * browser invisibile ([ParcelPages]); in background ([ParcelWorker]) con la frequenza scelta finché la spedizione non è
 * consegnata, le prioritarie più spesso (quante si vuole). Avviso a ogni passaggio nuovo.
 */
class ParcelRepository(
    private val context: Context,
    private val dao: ParcelDao,
    private val store: DataStore<Preferences>,
) {
    /** Una lettura alla volta per spedizione (aggiornamento a mano e in background insieme). */
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val eventsSerializer = ListSerializer(TrackEvent.serializer())
    private val frequencyKey = stringPreferencesKey("parcel_frequency")
    private val allFastKey = booleanPreferencesKey("parcel_all_fast")
    private val fastMinutesKey = intPreferencesKey("parcel_fast_minutes")

    /** Paese dell'utente: ordine dei corrieri proposti e sito locale del corriere. */
    fun country(): String = context.resources.configuration.locales[0].country.uppercase().ifEmpty { Locale.getDefault().country.uppercase() }

    val prefs: Flow<ParcelPrefs> = store.data.map { p ->
        ParcelPrefs(
            frequency = PriceFrequency.of(p[frequencyKey]),
            allFast = p[allFastKey] ?: false,
            fastMinutes = p[fastMinutesKey]?.takeIf { it in ParcelPlan.FAST_CHOICES } ?: ParcelPlan.FAST_DEFAULT,
        )
    }

    /** Spedizioni con il segno di quelle controllate come prioritarie (cambia con "Massima frequenza"). */
    val parcels: Flow<List<Parcel>> = combine(dao.observe(), prefs) { list, p ->
        val models = list.map { it.toModel() }
        val fast = fastIds(list, p.allFast)
        models.map { it.copy(fast = it.id in fast) }
    }.flowOn(Dispatchers.Default)

    suspend fun setFrequency(f: PriceFrequency) {
        store.edit { it[frequencyKey] = f.name }
        reschedule()
    }

    suspend fun setAllFast(on: Boolean) {
        store.edit { it[allFastKey] = on }
        reschedule()
    }

    suspend fun setFastMinutes(minutes: Int) {
        if (minutes !in ParcelPlan.FAST_CHOICES) return
        store.edit { it[fastMinutesKey] = minutes }
        reschedule()
    }

    suspend fun setPriority(id: Long, on: Boolean) {
        dao.setPriority(id, on)
        reschedule()
    }

    private fun fastIds(list: List<ParcelEntity>, allFast: Boolean): Set<Long> {
        val now = System.currentTimeMillis()
        val tracked = list.filter { ParcelPlan.tracking(status(it.status), it.createdAt, now) }
        return ParcelPlan.fastIds(tracked.map { PricePlan.Entry(it.id, it.createdAt, it.priority) }, allFast)
    }

    /** [number] già ripulito ("" se si segue solo [link]); [carrierId] null solo con un link. */
    suspend fun add(number: String, carrierId: String?, link: String?, title: String): ParcelAdd {
        val n = Carriers.normalize(number)
        if (n.isNotEmpty()) dao.byNumber(n)?.let { return ParcelAdd.Already(it.id) }
        val id = dao.insert(ParcelEntity(number = n, carrier = carrierId, url = link?.takeIf { it.isNotBlank() }, title = title.trim()))
        reschedule()
        return ParcelAdd.Added(id)
    }

    suspend fun setCarrier(id: Long, carrierId: String) {
        val e = dao.get(id) ?: return
        dao.update(e.copy(carrier = carrierId, url = null, status = ParcelStatus.UNKNOWN.name, events = "[]", checkedAt = null, failures = 0, deliveredAt = null))
        reschedule()
    }

    suspend fun rename(id: Long, title: String) {
        val e = dao.get(id) ?: return
        dao.update(e.copy(title = title.trim()))
    }

    suspend fun delete(id: Long) {
        dao.delete(id)
        reschedule()
    }

    /**
     * Rilegge la pagina; true se si è capito lo stato. Avvisa con una notifica se c'è un passaggio nuovo.
     * [every]: dal controllo in background, si legge solo se tocca ancora (vedi [checkDue]).
     */
    suspend fun refresh(id: Long, every: Long? = null): Boolean = mutex.withLock {
        var start = dao.get(id) ?: return@withLock false
        // Il controllo in background prende l'elenco prima di mettersi in fila: una spedizione appena letta dal dettaglio
        // (o da un altro controllo) si leggeva una seconda volta. Qui, in fila, si guarda l'ultimo tentativo (18/11/2026).
        if (every != null && !ParcelPlan.due(start.attemptAt, every, System.currentTimeMillis())) return@withLock false
        // La lettura dura fino a 35 s e intanto l'utente può rinominare, cambiare la priorità o il corriere, eliminare:
        // si scrive sempre sulla riga riletta dopo la lettura. Corriere, link o numero cambiati: il risultato è della
        // pagina vecchia, si rilegge una volta (se la lettura in corso è partita dalla schermata, quella chiesta da
        // ParcelViewModel.setCarrier viene saltata). Prima la riga letta all'inizio si riscriveva per intero (18/11/2026).
        repeat(2) {
            val page = readPage(start) ?: return@withLock false
            val fresh = dao.get(id) ?: return@withLock false
            if (fresh.carrier == start.carrier && fresh.url == start.url && fresh.number == start.number) return@withLock save(fresh, page)
            start = fresh
        }
        false
    }

    private class PageResult(val read: TrackRead?, val carrierId: String?)

    /** null: nessuna pagina da leggere (come prima, non conta come lettura fallita). */
    private suspend fun readPage(e: ParcelEntity): PageResult? {
        val carrier = Carriers.byId(e.carrier)
        val url = e.url ?: carrier?.url(e.number, country()) ?: return null
        var result = if (carrier?.id == Carriers.CAINIAO) CainiaoTracking.read(e.number) else ParcelPages.read(context, url, e.number, carrier?.monthFirst == true)
        var carrierId = e.carrier
        // Il corriere scelto non la trova: i numeri AliExpress somigliano a quelli dei corrieri locali, si prova Cainiao.
        if (!useful(result) && e.url == null && carrier?.id != Carriers.CAINIAO && CainiaoTracking.worthTrying(e.number)) {
            CainiaoTracking.read(e.number)?.takeIf { useful(it) }?.let { result = it; carrierId = Carriers.CAINIAO }
        }
        return PageResult(result, carrierId)
    }

    private fun useful(r: TrackRead?) = r != null && r.found && (r.events.isNotEmpty() || r.status != ParcelStatus.UNKNOWN)

    /** Applica la lettura [page] alla riga [e] appena riletta dal database. */
    private suspend fun save(e: ParcelEntity, page: PageResult): Boolean {
        val result = page.read
        val carrierId = page.carrierId
        val now = System.currentTimeMillis()
        if (!useful(result)) {
            dao.update(e.copy(failures = e.failures + 1, attemptAt = now))
            return false
        }
        val read = result!!
        val old = e.toModel()
        // Pagina caricata a metà: restano passaggi e stato salvati, conta solo come controllo riuscito.
        if (ParcelPlan.partial(old.events, read)) {
            return dao.update(e.copy(checkedAt = now, attemptAt = now, failures = 0)) > 0
        }
        val oldKey = ParcelPlan.key(old.events, old.status)
        val newKey = ParcelPlan.key(read.events, read.status)
        // 0 righe: eliminata un attimo fa, niente avviso.
        val saved = dao.update(
            e.copy(
                carrier = carrierId,
                status = read.status.name,
                events = json.encodeToString(eventsSerializer, read.events),
                checkedAt = now,
                attemptAt = now,
                failures = 0,
                deliveredAt = if (read.status == ParcelStatus.DELIVERED) e.deliveredAt ?: now else null,
            ),
        ) > 0
        if (saved && ParcelPlan.shouldNotify(e.checkedAt != null, oldKey, newKey)) {
            val name = e.title.ifBlank { Carriers.byId(carrierId)?.name ?: e.number }
            ParcelAlerts.notify(context, e.id, name, read.status, read.events.firstOrNull()?.text)
        }
        return saved
    }

    /** Controllo in background: solo le spedizioni non ancora consegnate a cui tocca (le prioritarie più spesso). */
    suspend fun checkDue() {
        val list = dao.all()
        val p = prefs.first()
        val fast = fastIds(list, p.allFast)
        val now = System.currentTimeMillis()
        list.filter { ParcelPlan.tracking(status(it.status), it.createdAt, now) }
            .map { it to ParcelPlan.interval(it.id in fast, p.fastMinutes, p.frequency) }
            .filter { (parcel, every) -> ParcelPlan.due(parcel.attemptAt, every, now) }
            .let { due -> PricePlan.mostOverdueFirst(due) { (parcel, every) -> parcel.attemptAt?.plus(every) } }
            .forEach { (parcel, every) -> runLogged("Spedizione non aggiornata") { refresh(parcel.id, every) } }
        // Tutte consegnate: il lavoro in background si toglie; una prioritaria consegnata: si torna più lenti.
        reschedule()
    }

    /** Lavoro in background solo se c'è qualcosa da seguire, ogni quanto serve alla spedizione più frequente. */
    suspend fun reschedule() {
        val list = dao.all()
        val now = System.currentTimeMillis()
        if (list.none { ParcelPlan.tracking(status(it.status), it.createdAt, now) }) {
            ParcelWorker.cancel(context)
            return
        }
        val p = prefs.first()
        val anyFast = fastIds(list, p.allFast).isNotEmpty()
        ParcelWorker.schedule(context, ParcelPlan.workerMinutes(anyFast, p.fastMinutes, p.frequency))
    }

    private fun status(name: String) = enumOrNull<ParcelStatus>(name) ?: ParcelStatus.UNKNOWN

    private fun ParcelEntity.toModel() = Parcel(
        id = id, number = number, carrier = Carriers.byId(carrier), customUrl = url, title = title, status = status(status),
        events = runCatching { json.decodeFromString(eventsSerializer, events) }.getOrDefault(emptyList()),
        checkedAt = checkedAt, failures = failures, createdAt = createdAt, deliveredAt = deliveredAt, priority = priority,
    )
}

/**
 * Lettura di una pagina di tracciamento qualsiasi nel browser invisibile: si nascondono menu, piè di pagina e
 * avvisi dei cookie, poi si prendono il testo visibile e quello dei singoli elementi (righe, voci di elenchi...)
 * che [TrackingText] trasforma in passaggi. Solo con un browser di sistema recente ([HeadlessPage.usable]).
 */
object ParcelPages {
    private val json = Json { ignoreUnknownKeys = true }

    private const val SCRIPT = """(function(){
try{
document.querySelectorAll('nav,footer,[role=navigation],[role=contentinfo]').forEach(function(e){e.style.setProperty('display','none','important');});
document.querySelectorAll('#onetrust-consent-sdk,[aria-modal=true],[id*=cookie i],[class*=cookie i],[id*=consent i],[class*=consent i]').forEach(function(e){
if(e!==document.body&&e!==document.documentElement&&(e.innerText||'').length<4000)e.style.setProperty('display','none','important');});
}catch(x){}
var b=document.body;if(!b)return JSON.stringify({t:'',r:[]});
var sel='li,tr,dd,article,[class*=event i],[class*=timeline i],[class*=step i],[class*=history i],[class*=activity i],[class*=scan i],[class*=milestone i],[class*=progress i],[class*=tracking i],[class*=status i],[class*=row i],[class*=item i]';
var r=[];var els=b.querySelectorAll(sel);
for(var i=0;i<els.length&&r.length<600;i++){var s=els[i].innerText;if(s&&s.length>5&&s.length<500)r.push(s);}
return JSON.stringify({t:(b.innerText||'').slice(0,200000),r:r});
})()"""

    suspend fun read(context: Context, url: String, number: String, monthFirst: Boolean): TrackRead? {
        if (!HeadlessPage.usable(context)) return null
        val zone = ZoneId.systemDefault()
        return runLogged("Pagina del corriere non letta") {
            HeadlessPage.poll(context, url, SCRIPT, { raw, _ ->
                val o = json.parseToJsonElement(raw).jsonObject
                val text = o["t"]?.jsonPrimitive?.content.orEmpty()
                val rows = o["r"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                TrackingText.read(text, rows, number, LocalDate.now(zone), zone, monthFirst)
            }) { it.found && it.events.isNotEmpty() }?.second
        }.getOrNull()
            .also { Log.i("DbParcels", "found=${it?.found} events=${it?.events?.size} status=${it?.status}") }
    }
}

/**
 * Lavoro in background delle spedizioni: si sveglia ogni 15-30 minuti se c'è una prioritaria, altrimenti ogni 1 o 2
 * ore, e controlla solo quelle a cui tocca. Solo con la rete e la batteria non scarica.
 */
class ParcelWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        (applicationContext as DaybriefingApp).container.parcels.checkDue()
        return Result.success()
    }

    companion object {
        internal const val WORK = "parcels"

        fun schedule(context: Context, minutes: Long) {
            val request = PeriodicWorkRequestBuilder<ParcelWorker>(minutes, TimeUnit.MINUTES)
                .setConstraints(networkConstraints(batteryNotLow = true))
                .build()
            // UPDATE: se cambia la frequenza si aggiorna il lavoro già programmato (senza ripartire da zero).
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        fun cancel(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(WORK)
    }
}
