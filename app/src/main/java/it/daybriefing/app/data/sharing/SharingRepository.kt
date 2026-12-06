package it.daybriefing.app.data.sharing

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import it.daybriefing.app.data.Failures
import it.daybriefing.app.data.NetworkMonitor
import it.daybriefing.app.data.notes.Drawing
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.model.enumOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.time.LocalDate
import java.util.Base64
import java.util.Date
import java.util.concurrent.Executor

/** File separato dalle impostazioni: non entra nei backup (le chiavi valgono solo su questo telefono). */
private val Context.sharingStore by preferencesDataStore(name = "sharing")

/**
 * Un gruppo della giornata su questo telefono: l'id, le sezioni che ci condivido e, per il Ciclo, quanto del diario
 * ([cycleDiary]) e se anche rapporti e masturbazione ([cycleIntimacy]). Di base niente diario (23/11/2026).
 */
data class LocalGroup(
    val id: String,
    val areas: Set<SharedArea> = emptySet(),
    val cycleDiary: CycleDiaryShare = CycleDiaryShare.NONE,
    val cycleIntimacy: Boolean = false,
)

/** Quello che il telefono ricorda: il mio nome (uguale per tutti i gruppi) e i gruppi. */
data class ShareLocal(val name: String = "", val groups: List<LocalGroup> = emptyList()) {
    val grouped: Boolean get() = groups.isNotEmpty()
    fun areas(gid: String): Set<SharedArea> = groups.firstOrNull { it.id == gid }?.areas.orEmpty()
}

/** [lastSeen]: ultimo segno di vita (millisecondi), null se non ancora noto. */
data class ShareMember(
    val uid: String,
    val name: String?,
    val areas: Set<SharedArea>,
    val me: Boolean,
    val owner: Boolean,
    val lastSeen: Long? = null,
)

/**
 * Quante persone al massimo in un gruppo della giornata o in una lista di spese in comune (scelta dell'utente del
 * 02/12/2026, «Fino a 4», per restare nella quota gratuita di Firebase). Lo stesso
 * numero sta in `firestore.rules` (`max == 4`): si cambiano insieme.
 */
const val SHARE_MAX_PEOPLE = 4

/**
 * Un gruppo visto dal server. [name]: il nome scelto ("Coppia", "Famiglia"), null per i gruppi creati prima dei nomi.
 * [removed] = non ne faccio più parte (tolto, gruppo eliminato, chiave persa).
 */
data class ShareGroup(
    val id: String = "",
    val name: String? = null,
    val members: List<ShareMember> = emptyList(),
    val max: Int = SHARE_MAX_PEOPLE,
    val removed: Boolean = false,
) {
    val iAmOwner: Boolean get() = members.any { it.me && it.owner }
    val others: List<ShareMember> get() = members.filterNot { it.me }
}

/**
 * I dati che un'altra persona mi lascia vedere in un gruppo, sezione per sezione, e quando li ha aggiornati.
 * [drawings]: i disegni delle sue note (id della nota → disegno), che viaggiano a parte.
 * [loaded]: è arrivata la prima risposta (dalla copia sul telefono o dal server); prima le sezioni vuote non vogliono
 * dire «niente», ma «non ancora letto».
 */
data class PeerView(
    val member: ShareMember,
    val groupId: String,
    val groupName: String?,
    val areas: Map<SharedArea, AreaPayload>,
    val updatedAt: Long?,
    val drawings: Map<Long, Drawing> = emptyMap(),
    val loaded: Boolean = false,
) {
    /** La stessa persona può essere in due gruppi (con sezioni diverse): la chiave è gruppo + persona. */
    val key: String get() = "$groupId|${member.uid}"
}

/** Veglia sulle medicine: le persone seguite (uid) e dopo quanti minuti avvisare. */
data class WatchPrefs(val uids: Set<String> = emptySet(), val minutes: Int = 30)

/** Un "Ricordaglielo" arrivato: chi lo manda, cosa, e l'id della cosa da fare o dell'abitudine sul mio telefono. */
data class Nudge(val fromName: String, val title: String, val isTodo: Boolean, val itemId: Long)

/** Un promemoria letto dal server: [nudge] è null se non si decifra; [remove] lo elimina dal server. */
class ArrivedNudge(val nudge: Nudge?, val remove: () -> Unit)

@Serializable
private data class NudgeBox(
    @SerialName("n") val from: String,
    @SerialName("t") val title: String,
    @SerialName("k") val kind: String,
    @SerialName("i") val itemId: Long,
)

/** Nome del gruppo (cifrato sul server). */
@Serializable
private data class GroupMeta(@SerialName("n") val name: String)

enum class ShareProblem { OFFLINE, BAD_CODE, INVITE_UNUSABLE, FAILED }

class ShareException(val problem: ShareProblem, cause: Throwable? = null) : Exception(problem.name, cause)

/**
 * Condivisione tra persone, anche in più gruppi. Sul server (Firestore) per ogni gruppo:
 * - `groups/{id}`: proprietario, identificativi anonimi dei membri, quanti possono entrare, nome (cifrato);
 * - `groups/{id}/invites/{id}`: biglietti d'ingresso usa e getta, validi 24 ore;
 * - `groups/{id}/profiles/{uid}`: nome e scelte di ogni persona (cifrati); `updated` fa da segno di vita;
 * - `groups/{id}/shared/{uid}/areas/{SEZIONE}` e `.../drawings/{idNota}`: i dati condivisi (cifrati);
 * - `groups/{id}/nudges/{id}`: i "Ricordaglielo" (cifrati), eliminati appena letti.
 * Ogni gruppo ha la sua chiave, che viaggia solo dentro il codice d'invito. Le regole sono in `firestore.rules`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SharingRepository(context: Context, private val network: NetworkMonitor) {
    private val store = context.applicationContext.sharingStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    // Firebase si avvia solo quando si usa la condivisione.
    internal val auth by lazy { FirebaseAuth.getInstance() }
    internal val db by lazy { FirebaseFirestore.getInstance() }

    /**
     * Dove girano gli ascolti del server (anche quelli delle spese in comune). Senza indicarlo Firestore li fa girare
     * sul thread principale, che così decifrava e leggeva tutti i dati dell'altra persona, disegni compresi, e poteva
     * far scattare lo schermo (revisione, punto 51, 18/11/2026). Uno alla volta, come prima: gli ascolti di uno
     * stesso flusso cambiano le stesse variabili e non devono accavallarsi.
     */
    internal val listenerExecutor: Executor = Dispatchers.Default.limitedParallelism(1).asExecutor()

    private object K {
        val name = stringPreferencesKey("name")
        val ids = stringSetPreferencesKey("groups")
        fun key(gid: String) = stringPreferencesKey("key_$gid")
        fun areas(gid: String) = stringSetPreferencesKey("areas_$gid")
        /** Ciclo: quanto del diario parte ([CycleDiaryShare]) e se anche rapporti e masturbazione. */
        fun cycleDiary(gid: String) = stringPreferencesKey("cycle_diary_$gid")
        fun cycleIntimacy(gid: String) = booleanPreferencesKey("cycle_intimacy_$gid")
        fun hash(gid: String, a: SharedArea) = stringPreferencesKey("hash_${gid}_${a.name}")
        /** Impronte dei disegni già mandati (id della nota → impronta), in JSON. */
        fun drawings(gid: String) = stringPreferencesKey("drawings_$gid")
        /** Ultimo segno di vita mandato (millisecondi). */
        val beat = longPreferencesKey("beat")
        /** Veglia sulle medicine: chi seguo, dopo quanti minuti, dosi già avvisate. */
        val watch = stringSetPreferencesKey("watch")
        val watchMinutes = intPreferencesKey("watch_minutes")
        val watchDone = stringSetPreferencesKey("watch_done")
        val watchPlans = stringSetPreferencesKey("watch_plans")
    }

    private val data: Flow<Preferences> = store.data

    private suspend fun prefs(): Preferences = data.first()

    val local: Flow<ShareLocal> = data.map { p ->
        ShareLocal(
            name = p[K.name].orEmpty(),
            groups = p[K.ids].orEmpty().sorted().map { gid ->
                LocalGroup(
                    gid, p[K.areas(gid)].orEmpty().mapNotNull(SharedArea::byName).toSet(),
                    cycleDiary = enumOrNull<CycleDiaryShare>(p[K.cycleDiary(gid)]) ?: CycleDiaryShare.NONE,
                    cycleIntimacy = p[K.cycleIntimacy(gid)] ?: false,
                )
            },
        )
    }.distinctUntilChanged()

    suspend fun isGrouped(): Boolean = prefs()[K.ids].orEmpty().isNotEmpty()

    private suspend fun groupKey(gid: String): ByteArray? = prefs()[K.key(gid)]?.let(KeyVault::unwrap)

    /**
     * I miei gruppi in tempo reale (quelli di cui non faccio più parte vengono dimenticati). Un solo ascolto del
     * server per tutta l'app, anche se lo guardano più schermate.
     */
    val groups: Flow<List<ShareGroup>> = local.map { l -> l.groups.map { it.id } }.distinctUntilChanged().flatMapLatest { ids ->
        if (ids.isEmpty()) {
            flowOf(emptyList())
        } else {
            combine(ids.map { gid -> watch(gid).onEach { g -> if (g.removed) forgetGroup(gid) } }) { arr -> arr.filterNot { it.removed } }
        }
    }.shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    /** Le altre persone dei miei gruppi con tutti i dati che mi lasciano vedere, disegni compresi. */
    val peers: Flow<List<PeerView>> = peersWith(null)

    /**
     * Solo le carte fedeltà (o le ricette) delle altre persone, per 'Oggi' e per le mie carte e ricette. Prima queste
     * schermate ascoltavano tutte le sezioni e tutti i disegni degli altri: a ogni apertura di 'Oggi' dopo più di mezz'ora
     * il server contava una lettura per ogni sezione e ogni disegno di ogni persona, anche se servivano solo le carte.
     * Il piano gratuito di Firebase ha un tetto di letture al giorno per tutta l'app.
     */
    val peerCards: Flow<List<PeerView>> = peersWith(setOf(SharedArea.LOYALTY))
    val peerRecipes: Flow<List<PeerView>> = peersWith(setOf(SharedArea.RECIPES))

    /** [only]: le sole sezioni da leggere (null = tutte, con i disegni). */
    private fun peersWith(only: Set<SharedArea>?): Flow<List<PeerView>> = groups.flatMapLatest { list ->
        val flows = list.flatMap { g ->
            val key = groupKey(g.id) ?: return@flatMap emptyList()
            g.others.map { m -> watchAreas(g, m, key, only) }
        }
        if (flows.isEmpty()) flowOf(emptyList()) else combine(flows) { it.toList() }
    }.shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private fun watch(gid: String): Flow<ShareGroup> = callbackFlow {
        val uid = auth.currentUser?.uid
        val key = groupKey(gid)
        if (uid == null || key == null) {
            // Accesso o chiave persi (es. dati di Google Play cancellati): serve un nuovo invito.
            trySend(ShareGroup(gid, removed = true))
            awaitClose {}
            return@callbackFlow
        }
        var members: List<String>? = null
        var owner: String? = null
        var name: String? = null
        var max = SHARE_MAX_PEOPLE
        var profiles: Map<String, Pair<ShareProfile?, Long?>> = emptyMap()
        fun push() {
            val m = members ?: return
            trySend(
                ShareGroup(
                    id = gid,
                    name = name,
                    members = m.map { id ->
                        val (p, seen) = profiles[id] ?: (null to null)
                        ShareMember(id, p?.name, p?.areas.orEmpty().mapNotNull(SharedArea::byName).toSet(), id == uid, id == owner, seen)
                    }.sortedByDescending { it.me },
                    max = max,
                ),
            )
        }
        val groupReg = db.document("groups/$gid").addSnapshotListener(listenerExecutor) { snap, err ->
            when {
                // Le regole non fanno più leggere il gruppo: sono stato tolto o il gruppo non c'è più.
                err != null -> if (err.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) trySend(ShareGroup(gid, removed = true))
                snap == null || snap.metadata.isFromCache && !snap.exists() -> Unit
                !snap.exists() -> trySend(ShareGroup(gid, removed = true))
                else -> {
                    val list = snap.memberUids()
                    if (uid !in list) {
                        trySend(ShareGroup(gid, removed = true))
                    } else {
                        members = list
                        owner = snap.getString("owner")
                        max = snap.getLong("max")?.toInt() ?: SHARE_MAX_PEOPLE
                        name = snap.getString("box")?.let { ShareCrypto.open(key, metaPlace(gid), it) }
                            ?.let { runCatching { json.decodeFromString(GroupMeta.serializer(), String(it)).name }.getOrNull() }
                        push()
                    }
                }
            }
        }
        val profilesReg = db.collection("groups/$gid/profiles").addSnapshotListener(listenerExecutor) { snap, err ->
            if (err?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) trySend(ShareGroup(gid, removed = true))
            snap ?: return@addSnapshotListener
            profiles = snap.documents.associate { d ->
                d.id to (d.getString("box")?.let { ShareCrypto.openProfile(key, gid, d.id, it) } to d.getTimestamp("updated")?.toDate()?.time)
            }
            push()
            // Chi viene tolto non riceve un avviso dal server (smette solo di ricevere aggiornamenti del gruppo), ma
            // vede sparire il proprio profilo: allora si chiede al server se si è ancora nel gruppo.
            if (!snap.metadata.isFromCache && snap.documents.none { it.id == uid }) {
                launch { if (lostAccess("groups/$gid", uid)) trySend(ShareGroup(gid, removed = true)) }
            }
        }
        awaitClose {
            groupReg.remove()
            profilesReg.remove()
        }
    }

    /**
     * Le sezioni che [m] condivide in [g]: solo quelle ancora attive nel suo profilo e, se c'è [only], solo quelle.
     * I disegni solo con le Note e solo quando si leggono tutte le sezioni.
     */
    private fun watchAreas(g: ShareGroup, m: ShareMember, key: ByteArray, only: Set<SharedArea>?): Flow<PeerView> = callbackFlow {
        val gid = g.id
        val wanted = if (only == null) m.areas else m.areas intersect only
        val all = db.collection(areasPath(gid, m.uid))
        // Con [only] si chiedono al server solo quei documenti; se la persona non ne condivide nessuno, niente ascolto.
        val query: Query? = when {
            only == null -> all
            wanted.isEmpty() -> null
            else -> all.whereIn(FieldPath.documentId(), wanted.map { it.name })
        }
        var view = PeerView(m, gid, g.name, emptyMap(), null, loaded = query == null)
        trySend(view)
        val reg = query?.addSnapshotListener(listenerExecutor) { snap, _ ->
            if (snap == null) {
                // Lettura rifiutata o non riuscita: niente da aspettare, si mostra quello che c'è.
                if (!view.loaded) {
                    view = view.copy(loaded = true)
                    trySend(view)
                }
                return@addSnapshotListener
            }
            val areas = snap.documents.mapNotNull { d ->
                val area = SharedArea.byName(d.id)?.takeIf { it in wanted } ?: return@mapNotNull null
                val payload = d.getString("box")?.let { ShareCrypto.open(key, areaPlace(gid, m.uid, area), it) }?.let(SharedCodec::decode)
                payload?.let { area to it }
            }.toMap()
            val updated = snap.documents.mapNotNull { it.getTimestamp("updated")?.toDate()?.time }.maxOrNull()
            view = view.copy(areas = areas, updatedAt = updated, loaded = true)
            trySend(view)
        }
        val drawingsReg = if (only != null || SharedArea.NOTES !in m.areas) null else db.collection(drawingsPath(gid, m.uid)).addSnapshotListener(listenerExecutor) { snap, _ ->
            snap ?: return@addSnapshotListener
            val drawings = snap.documents.mapNotNull { d ->
                val id = d.id.toLongOrNull() ?: return@mapNotNull null
                d.getString("box")?.let { ShareCrypto.open(key, drawingPlace(gid, m.uid, id), it) }?.let(SharedCodec::decodeDrawing)?.let { id to it }
            }.toMap()
            view = view.copy(drawings = drawings)
            trySend(view)
        }
        awaitClose {
            reg?.remove()
            drawingsReg?.remove()
        }
    }

    // ---------------- Nome, sezioni e dati ----------------

    suspend fun setName(name: String) {
        store.edit { it[K.name] = name.trim() }
        publishProfiles()
    }

    /** Accende o spegne una sezione in un gruppo; spenta, i suoi dati vengono eliminati dal server. */
    suspend fun setArea(gid: String, area: SharedArea, on: Boolean) {
        store.edit { p ->
            val now = p[K.areas(gid)].orEmpty()
            p[K.areas(gid)] = if (on) now + area.name else now - area.name
            p.remove(K.hash(gid, area))
            if (area == SharedArea.NOTES) p.remove(K.drawings(gid))
            // Spento il Ciclo, anche le scelte del diario tornano a «niente»: riaccendendolo si riparte dalle date.
            if (area == SharedArea.CYCLE && !on) {
                p.remove(K.cycleDiary(gid))
                p.remove(K.cycleIntimacy(gid))
            }
        }
        publishProfile(gid, wait = false)
        if (!on) {
            val uid = auth.currentUser?.uid ?: return
            runCatching { db.document(areaPlace(gid, uid, area)).delete() }
            if (area == SharedArea.NOTES) {
                runLogged("Condivisione: disegni non tolti dal server") { db.collection(drawingsPath(gid, uid)).get().await().documents.forEach { it.reference.delete() } }
            }
        }
    }

    /**
     * Ciclo: quanto del diario condividere in un gruppo e se anche rapporti e masturbazione. Il pacchetto del Ciclo si
     * rimanda da solo (`SharingSync` riparte quando cambiano le scelte dei gruppi) e sostituisce quello sul server:
     * spegnendo, il diario sparisce con l'invio dopo (il pacchetto resta sempre sotto il limite, `MAX_CYCLE_BYTES`).
     */
    suspend fun setCycleShare(gid: String, diary: CycleDiaryShare, intimacy: Boolean) {
        store.edit { p ->
            p[K.cycleDiary(gid)] = diary.name
            p[K.cycleIntimacy(gid)] = intimacy && diary != CycleDiaryShare.NONE
        }
    }

    /**
     * Manda i dati di una sezione in un gruppo, se sono cambiati dall'ultima volta (si confronta un'impronta del
     * contenuto, così non si riscrive nulla per niente). Senza rete Firestore li tiene da parte e li invia appena torna.
     */
    suspend fun publishArea(gid: String, area: SharedArea, payload: AreaPayload) {
        if (area !in local.first().areas(gid)) return
        val key = groupKey(gid) ?: return
        val uid = auth.currentUser?.uid ?: return
        val plain = SharedCodec.encode(payload)
        val hash = fingerprint(plain)
        if (prefs()[K.hash(gid, area)] == hash) return
        val box = ShareCrypto.seal(key, areaPlace(gid, uid, area), plain)
        if (box.length > MAX_BOX) return // troppo grande per un documento: si salta (succede solo con moltissime note)
        runLogged("Condivisione: invio di $area non riuscito") {
            db.document(areaPlace(gid, uid, area)).set(mapOf("box" to box, "updated" to FieldValue.serverTimestamp()))
            store.edit { it[K.hash(gid, area)] = hash }
        }
    }

    /**
     * Manda i disegni delle note condivise che sono cambiati ed elimina dal server quelli che non ci sono più.
     * Come per le sezioni, si confronta un'impronta del contenuto: aprire o spostare una nota non manda nulla.
     */
    suspend fun publishDrawings(gid: String, drawings: Map<Long, Drawing>) {
        if (SharedArea.NOTES !in local.first().areas(gid)) return
        val key = groupKey(gid) ?: return
        val uid = auth.currentUser?.uid ?: return
        val old = prefs()[K.drawings(gid)]?.let { runCatching { json.decodeFromString(hashesSerializer, it) }.getOrNull() }.orEmpty()
        val now = mutableMapOf<String, String>()
        drawings.forEach { (id, d) ->
            val plain = SharedCodec.encodeDrawing(d)
            val hash = fingerprint(plain)
            if (old[id.toString()] == hash) {
                now[id.toString()] = hash
                return@forEach
            }
            val box = ShareCrypto.seal(key, drawingPlace(gid, uid, id), plain)
            if (box.length > MAX_BOX) return@forEach // disegno enorme: resta solo sul telefono
            runCatching {
                db.document(drawingPlace(gid, uid, id)).set(mapOf("box" to box, "updated" to FieldValue.serverTimestamp()))
                now[id.toString()] = hash
            }
        }
        (old.keys - now.keys).forEach { id -> runCatching { db.document("${drawingsPath(gid, uid)}/$id").delete() } }
        store.edit { it[K.drawings(gid)] = json.encodeToString(hashesSerializer, now) }
    }

    /** Segno di vita: ogni pochi giorni si riscrive il profilo (la data serve a capire chi ha lasciato un gruppo). */
    suspend fun heartbeat() {
        if (!isGrouped()) return
        val last = prefs()[K.beat] ?: 0L
        if (System.currentTimeMillis() - last < BEAT_EVERY_MS) return
        publishProfiles()
        store.edit { it[K.beat] = System.currentTimeMillis() }
    }

    /**
     * Pulizia automatica: chi non dà segni di vita da [STALE_DAYS] giorni (app disinstallata senza uscire, telefono
     * perso) viene tolto dal gruppo e i suoi dati vengono eliminati dal server. Le regole del server controllano la
     * data, quindi nessuno può togliere chi è ancora attivo.
     */
    suspend fun cleanupStale(g: ShareGroup) {
        val limit = System.currentTimeMillis() - STALE_DAYS * 86_400_000L
        val me = g.members.firstOrNull { it.me } ?: return
        g.others.filter { (it.lastSeen ?: Long.MAX_VALUE) < limit }.forEach { gone ->
            runLogged("Condivisione: persona inattiva non tolta dal gruppo") {
                val changes = mutableMapOf<String, Any>("members" to FieldValue.arrayRemove(gone.uid), "removing" to gone.uid)
                if (gone.owner) changes["owner"] = me.uid
                db.document("groups/${g.id}").update(changes).await()
                deleteMemberData(g.id, gone.uid)
            }
        }
    }

    // ---------------- Veglia sulle medicine ----------------

    /** Chi seguo (uid) e dopo quanti minuti avvisare. */
    val watch: Flow<WatchPrefs> = data.map { p -> WatchPrefs(p[K.watch].orEmpty(), p[K.watchMinutes] ?: 30) }.distinctUntilChanged()

    suspend fun setWatch(uid: String, on: Boolean) = store.edit { p ->
        val now = p[K.watch].orEmpty()
        p[K.watch] = if (on) now + uid else now - uid
    }

    suspend fun setWatchMinutes(minutes: Int) = store.edit { it[K.watchMinutes] = minutes }

    /** Dosi già avvisate oggi (le chiavi dei giorni passati si buttano). */
    suspend fun watchNotified(today: LocalDate): Set<String> {
        val day = "|${today.toEpochDay()}|"
        val all = prefs()[K.watchDone].orEmpty()
        val keep = all.filter { day in it }.toSet()
        if (keep.size != all.size) store.edit { it[K.watchDone] = keep }
        return keep
    }

    suspend fun markWatchNotified(key: String) = store.edit { it[K.watchDone] = it[K.watchDone].orEmpty() + key }

    /** Cosa la Veglia sa di ogni persona seguita dall'ultima lettura (righe di [MedicineWatch.Plan]). */
    suspend fun watchPlans(): Set<String> = prefs()[K.watchPlans].orEmpty()

    suspend fun saveWatchPlans(plans: Set<String>) = store.edit { it[K.watchPlans] = plans }

    /** I dati di una sezione di un'altra persona, letti adesso dal server (per i controlli in background). */
    suspend fun fetchArea(gid: String, uid: String, area: SharedArea): AreaPayload? {
        val key = groupKey(gid) ?: return null
        val ref = db.document(areaPlace(gid, uid, area))
        val snap = runCatching { ref.get(Source.SERVER).await() }.getOrElse { ref.get().await() }
        return snap.getString("box")?.let { ShareCrypto.open(key, areaPlace(gid, uid, area), it) }?.let(SharedCodec::decode)
    }

    // ---------------- Ricordaglielo ----------------

    /** Manda a [toUid] (nel gruppo [gid]) il promemoria di una sua cosa da fare o abitudine, con il mio nome (cifrato). */
    suspend fun sendNudge(gid: String, toUid: String, title: String, isTodo: Boolean, itemId: Long) = remote {
        val uid = signIn()
        val key = groupKey(gid) ?: throw ShareException(ShareProblem.FAILED)
        val id = ShareCrypto.newId()
        val plain = json.encodeToString(NudgeBox.serializer(), NudgeBox(local.first().name, title, if (isTodo) "todo" else "habit", itemId))
        val box = ShareCrypto.seal(key, nudgePlace(gid, id), plain.toByteArray())
        db.document(nudgePlace(gid, id)).set(mapOf("to" to toUid, "from" to uid, "box" to box, "created" to FieldValue.serverTimestamp())).await()
    }

    /**
     * Segnale "è arrivato qualcosa per me" (in qualsiasi gruppo) mentre l'app è aperta, così il promemoria arriva
     * subito. Il contenuto si prende con [takeNudges]; si elimina dal server dopo averlo mostrato ([ArrivedNudge.remove]).
     */
    val nudgeSignals: Flow<Unit> = local.map { l -> l.groups.map { it.id } }.distinctUntilChanged().flatMapLatest { ids ->
        val uid = if (ids.isEmpty()) null else auth.currentUser?.uid
        if (uid == null) flowOf() else merge(*ids.map { gid -> nudgeSignal(gid, uid) }.toTypedArray())
    }

    private fun nudgeSignal(gid: String, uid: String): Flow<Unit> = callbackFlow {
        val reg = db.collection("groups/$gid/nudges").whereEqualTo("to", uid).addSnapshotListener { snap, _ ->
            if (snap != null && !snap.isEmpty && !snap.metadata.isFromCache) trySend(Unit)
        }
        awaitClose { reg.remove() }
    }

    /**
     * I promemoria arrivati per me in tutti i gruppi, decifrati. Restano sul server finché chi li mostra non chiama
     * [ArrivedNudge.remove]: prima si eliminavano qui, prima di mostrarli, e se l'app andava in sottofondo in quel
     * momento (ascolto fermato con `repeatOnLifecycle`) il promemoria era perso (revisione, punto 82).
     */
    suspend fun takeNudges(): List<ArrivedNudge> {
        val uid = auth.currentUser?.uid ?: return emptyList()
        return local.first().groups.flatMap { g ->
            val key = groupKey(g.id) ?: return@flatMap emptyList()
            // La lettura che non riesce si scrive nel registro (solo il tipo di errore): prima spariva in silenzio e sul
            // collaudo 20.7 (Android 16, app in background) non si è potuto sapere perché il promemoria non arrivava.
            val docs = try {
                db.collection("groups/${g.id}/nudges").whereEqualTo("to", uid).get(Source.SERVER).await().documents
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Failures.log("Promemoria del gruppo: lettura dal server non riuscita (${(e as? FirebaseFirestoreException)?.code})", e, onlyType = true)
                emptyList()
            }
            docs.map { d ->
                val box = d.getString("box")?.let { ShareCrypto.open(key, nudgePlace(g.id, d.id), it) }
                val n = box?.let { runCatching { json.decodeFromString(NudgeBox.serializer(), String(it)) }.getOrNull() }
                // Uno che non si decifra si elimina e basta (come prima), senza notifica.
                ArrivedNudge(n?.let { Nudge(it.from, it.title, it.kind == "todo", it.itemId) }) { runCatching { d.reference.delete() } }
            }
        }
    }

    // ---------------- Gruppi: creare, invitare, entrare, uscire ----------------

    /** Nuovo gruppo con il suo nome (es. "Coppia"); restituisce l'id. */
    suspend fun createGroup(name: String): String = remote {
        val uid = signIn()
        val gid = ShareCrypto.newId()
        val key = ShareCrypto.newKey()
        db.document("groups/$gid").set(
            mapOf(
                "owner" to uid, "members" to listOf(uid), "max" to SHARE_MAX_PEOPLE, "created" to FieldValue.serverTimestamp(),
                "box" to sealMeta(key, gid, name),
            ),
        ).await()
        saveGroup(gid, key)
        publishProfile(gid, wait = true)
        gid
    }

    /** Cambia il nome del gruppo (solo chi l'ha creato). */
    suspend fun rename(gid: String, name: String) = remote {
        signIn()
        val key = groupKey(gid) ?: throw ShareException(ShareProblem.FAILED)
        db.document("groups/$gid").update("box", sealMeta(key, gid, name)).await()
    }

    /** Nuovo invito per un gruppo. */
    suspend fun newInvite(gid: String): Invite = remote {
        val uid = signIn()
        val key = groupKey(gid) ?: throw ShareException(ShareProblem.FAILED)
        Invite(gid, writeInvite("groups/$gid", uid), key)
    }

    /** Entra nel gruppo dell'invito. */
    suspend fun join(code: String) {
        val invite = Invite.parse(code)?.takeIf { it.kind == InviteKind.GROUP } ?: throw ShareException(ShareProblem.BAD_CODE)
        remote {
            val uid = signIn()
            enter("groups/${invite.groupId}", uid, invite.inviteId)
            saveGroup(invite.groupId, invite.key)
            publishProfile(invite.groupId, wait = true)
        }
    }

    /** Esce da un gruppo eliminando i propri dati dal server; se era l'ultimo, il gruppo viene eliminato. */
    suspend fun leave(gid: String) {
        remote {
            val uid = signIn()
            val snap = readIfStillAllowed("groups/$gid")
            val members = snap?.memberUids().orEmpty()
            if (snap != null && uid in members) {
                deleteMemberData(gid, uid)
                // Promemoria ancora da leggere, ricevuti o mandati.
                listOf("to", "from").forEach { field ->
                    db.collection("groups/$gid/nudges").whereEqualTo(field, uid).get(Source.SERVER).await()
                        .documents.forEach { it.reference.delete().await() }
                }
                if (members == listOf(uid)) {
                    db.collection("groups/$gid/invites").get().await().documents.forEach { it.reference.delete().await() }
                    db.document("groups/$gid").delete().await()
                } else {
                    val changes = mutableMapOf<String, Any>("members" to FieldValue.arrayRemove(uid))
                    // Chi crea il gruppo e se ne va lascia il ruolo a un'altra persona.
                    if (snap.getString("owner") == uid) changes["owner"] = members.first { it != uid }
                    db.document("groups/$gid").update(changes).await()
                }
            }
        }
        forgetGroup(gid)
    }

    /** Il proprietario toglie una persona dal gruppo; poi i suoi dati vengono eliminati dal server. */
    suspend fun remove(gid: String, memberUid: String) = remote {
        signIn()
        db.document("groups/$gid").update("members", FieldValue.arrayRemove(memberUid)).await()
        deleteMemberData(gid, memberUid)
    }

    /** Profilo e dati condivisi di una persona in un gruppo. */
    private suspend fun deleteMemberData(gid: String, uid: String) {
        db.collection(areasPath(gid, uid)).get(Source.SERVER).await().documents.forEach { it.reference.delete().await() }
        db.collection(drawingsPath(gid, uid)).get(Source.SERVER).await().documents.forEach { it.reference.delete().await() }
        db.document(ShareCrypto.profilePlace(gid, uid)).delete().await()
    }

    private suspend fun saveGroup(gid: String, key: ByteArray) {
        val wrapped = KeyVault.wrap(key)
        store.edit {
            it[K.ids] = it[K.ids].orEmpty() + gid
            it[K.key(gid)] = wrapped
            it[K.beat] = System.currentTimeMillis()
        }
    }

    /** Dimentica un gruppo su questo telefono (nome e altri gruppi restano). */
    private suspend fun forgetGroup(gid: String) {
        store.edit { p -> removeGroupKeys(p, gid) }
    }

    private fun removeGroupKeys(p: MutablePreferences, gid: String) {
        p[K.ids] = p[K.ids].orEmpty() - gid
        p.remove(K.key(gid))
        p.remove(K.areas(gid))
        p.remove(K.drawings(gid))
        p.remove(K.cycleDiary(gid))
        p.remove(K.cycleIntimacy(gid))
        SharedArea.entries.forEach { a -> p.remove(K.hash(gid, a)) }
    }

    /** Il mio profilo (nome e sezioni condivise in quel gruppo) in tutti i gruppi. */
    private suspend fun publishProfiles() {
        local.first().groups.forEach { g -> runLogged("Condivisione: profilo non inviato") { publishProfile(g.id, wait = false) } }
    }

    private suspend fun publishProfile(gid: String, wait: Boolean) {
        val key = groupKey(gid) ?: return
        val uid = auth.currentUser?.uid ?: return
        val l = local.first()
        val box = ShareCrypto.sealProfile(key, gid, uid, ShareProfile(l.name, l.areas(gid).map { it.name }))
        // Senza rete Firestore la tiene da parte e la invia appena torna (se non si aspetta la conferma).
        val task = db.document(ShareCrypto.profilePlace(gid, uid)).set(mapOf("box" to box, "updated" to FieldValue.serverTimestamp()))
        if (wait) task.await()
    }

    private fun sealMeta(key: ByteArray, gid: String, name: String) =
        ShareCrypto.seal(key, metaPlace(gid), json.encodeToString(GroupMeta.serializer(), GroupMeta(name.trim().take(40))).toByteArray())

    /** Biglietto d'ingresso usa e getta per il gruppo (o la lista) [parent], valido [INVITE_HOURS] ore; restituisce l'id. */
    internal suspend fun writeInvite(parent: String, uid: String): String {
        val inviteId = ShareCrypto.newId()
        val expires = Timestamp(Date(System.currentTimeMillis() + INVITE_HOURS * 3_600_000L))
        db.document("$parent/invites/$inviteId").set(mapOf("by" to uid, "expires" to expires)).await()
        return inviteId
    }

    /**
     * Entra nel gruppo (o nella lista) [path] con il biglietto [inviteId], eliminandolo nella stessa scrittura:
     * le regole del server (`joining`) lo pretendono, così un codice vale per una persona sola. Prima lo si
     * eliminava dopo, a parte: se quel passo falliva il codice restava valido fino alla scadenza.
     */
    internal suspend fun enter(path: String, uid: String, inviteId: String) {
        try {
            db.batch()
                .update(db.document(path), mapOf("members" to FieldValue.arrayUnion(uid), "joinedWith" to inviteId))
                .delete(db.document("$path/invites/$inviteId"))
                .commit().await()
        } catch (e: FirebaseFirestoreException) {
            // Invito scaduto o già usato, gruppo al completo o eliminato: le regole rifiutano.
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED || e.code == FirebaseFirestoreException.Code.NOT_FOUND) {
                throw ShareException(ShareProblem.INVITE_UNUSABLE, e)
            }
            throw e
        }
    }

    /**
     * Chi viene tolto non riceve un avviso dal server: si chiede se [uid] può ancora leggere [path] ed è tra i membri.
     * true = non più (regole che rifiutano, documento eliminato o persona tolta); un errore di rete non conta.
     */
    internal suspend fun lostAccess(path: String, uid: String): Boolean {
        val res = runCatching { db.document(path).get(Source.SERVER).await() }
        val denied = (res.exceptionOrNull() as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
        val gone = res.getOrNull()?.let { s -> !s.exists() || uid !in s.memberUids() } == true
        return denied || gone
    }

    /**
     * Il gruppo (o la lista) [path] letto dal server per uscirne; null se le regole rifiutano la lettura, cioè se si è
     * già stati tolti o il gruppo non c'è più: allora sul server non resta niente da fare. Ogni altro errore (rete,
     * tempo scaduto) si rilancia, così «Esci» non dimentica il gruppo sul telefono lasciando i dati sul server
     * (fino al 18/11/2026 un `runCatching` ingoiava anche gli errori di rete).
     */
    internal suspend fun readIfStillAllowed(path: String): DocumentSnapshot? = try {
        db.document(path).get(Source.SERVER).await()
    } catch (e: FirebaseFirestoreException) {
        if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) null else throw e
    }

    /** I gruppi appena arrivati dal server con tutte le persone (null se non arrivano entro 20 secondi). */
    internal suspend fun loadedGroups(): List<ShareGroup>? =
        withTimeoutOrNull(20_000) { groups.first { l -> l.isNotEmpty() && l.all { it.members.isNotEmpty() } } }

    internal suspend fun signIn(): String =
        auth.currentUser?.uid ?: auth.signInAnonymously().await().user?.uid ?: throw ShareException(ShareProblem.FAILED)

    /**
     * Operazioni che devono arrivare al server adesso (creare, entrare, uscire): senza rete Firestore le terrebbe in
     * coda all'infinito, quindi si controlla prima la connessione e si mette un limite di tempo.
     */
    internal suspend fun <T> remote(block: suspend () -> T): T {
        val online = withTimeoutOrNull(4_000) { network.online.first() } ?: false
        if (!online) throw ShareException(ShareProblem.OFFLINE)
        return try {
            withTimeout(30_000) { block() }
        } catch (e: ShareException) {
            throw e
        } catch (e: TimeoutCancellationException) {
            throw ShareException(ShareProblem.OFFLINE, e)
        } catch (e: FirebaseNetworkException) {
            throw ShareException(ShareProblem.OFFLINE, e)
        } catch (e: FirebaseFirestoreException) {
            throw ShareException(if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE) ShareProblem.OFFLINE else ShareProblem.FAILED, e)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            throw ShareException(ShareProblem.FAILED, e)
        }
    }

    companion object {
        const val INVITE_HOURS = 24
        /** Dopo quanti giorni senza segni di vita una persona viene tolta dal gruppo (deve combaciare con le regole). */
        const val STALE_DAYS = 60L
        /** Ogni quanto si rinnova il segno di vita (anche per le spese in comune). */
        internal const val BEAT_EVERY_MS = 3 * 86_400_000L
        /** Un documento di Firestore arriva a 1 MiB: si resta sotto con margine. */
        private const val MAX_BOX = 950_000

        fun metaPlace(gid: String) = "groups/$gid"
        fun areasPath(gid: String, uid: String) = "groups/$gid/shared/$uid/areas"
        fun areaPlace(gid: String, uid: String, area: SharedArea) = "${areasPath(gid, uid)}/${area.name}"
        fun drawingsPath(gid: String, uid: String) = "groups/$gid/shared/$uid/drawings"
        fun drawingPlace(gid: String, uid: String, noteId: Long) = "${drawingsPath(gid, uid)}/$noteId"
        fun nudgePlace(gid: String, id: String) = "groups/$gid/nudges/$id"
        private val json = Json { ignoreUnknownKeys = true }
        private val hashesSerializer = MapSerializer(String.serializer(), String.serializer())

        /** Impronta del contenuto (SHA-256), per non rimandare dati uguali. */
        private fun fingerprint(plain: ByteArray): String = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(plain))
    }
}

/** I membri scritti nel documento di un gruppo o di una lista. */
internal fun DocumentSnapshot.memberUids(): List<String> = (get("members") as? List<*>).orEmpty().filterIsInstance<String>()
