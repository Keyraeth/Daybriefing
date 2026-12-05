package it.daybriefing.app.data.sharing

import it.daybriefing.app.data.runLogged
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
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
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json

// ---------------- Server ----------------

/** Le chiavi delle liste: un file a parte, fuori dai backup (valgono solo su questo telefono). */
private val Context.splitsStore by preferencesDataStore(name = "splits")

/**
 * Spese in comune: liste indipendenti dalla condivisione della giornata, ognuna con le sue persone, il suo invito e
 * la sua chiave. Sul server (Firestore): `splits/{id}` (membri + nome cifrato), `invites`, `profiles` (nomi cifrati),
 * `expenses` (una per documento, cifrata). Accesso, rete e nome dell'utente sono quelli di [SharingRepository].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SplitsRepository(context: Context, private val sharing: SharingRepository) {
    private val store = context.applicationContext.splitsStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val db get() = sharing.db
    private val json = Json { ignoreUnknownKeys = true }

    private object K {
        val ids = stringSetPreferencesKey("ids")
        val beat = longPreferencesKey("beat")
        fun key(id: String) = stringPreferencesKey("key_$id")
    }

    private val ids: Flow<Set<String>> = store.data.map { it[K.ids].orEmpty() }.distinctUntilChanged()

    private suspend fun keyOf(id: String): ByteArray? = store.data.first()[K.key(id)]?.let(KeyVault::unwrap)

    /** Le mie liste in tempo reale. Quelle di cui non faccio più parte vengono dimenticate. */
    val lists: Flow<List<SplitList>> = watchLists(withExpenses = true).shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    /**
     * [withExpenses] false: solo liste e persone, per la pulizia in background. Prima la pulizia, ogni 6 ore, rileggeva
     * dal server anche tutte le spese di ogni lista, che non le servono: una lettura per spesa nel tetto giornaliero
     * del piano gratuito di Firebase.
     */
    private fun watchLists(withExpenses: Boolean): Flow<List<SplitList>> = ids.flatMapLatest { set ->
        if (set.isEmpty()) flowOf(emptyList()) else combine(set.sorted().map { id -> watch(id, withExpenses).onEach { if (it.removed) forget(id) } }) { arr ->
            arr.filterNot { it.removed }.sortedBy { it.meta?.name?.lowercase() ?: "" }
        }
    }

    private fun watch(id: String, withExpenses: Boolean): Flow<SplitList> = callbackFlow {
        val uid = sharing.auth.currentUser?.uid
        val key = keyOf(id)
        if (uid == null || key == null) {
            trySend(SplitList(id, removed = true))
            awaitClose {}
            return@callbackFlow
        }
        var list = SplitList(id)
        var members: List<String>? = null
        var owner: String? = null
        var profiles: Map<String, Pair<String?, Long?>> = emptyMap()
        fun push() {
            val m = members ?: return
            list = list.copy(
                members = m.map { u -> SplitMember(u, profiles[u]?.first, u == uid, u == owner, profiles[u]?.second) }.sortedByDescending { it.me },
            )
            trySend(list)
        }
        // Fuori dal thread principale: qui si decifra (revisione, punto 51).
        val regList = db.document("splits/$id").addSnapshotListener(sharing.listenerExecutor) { snap, err ->
            when {
                err != null -> if (err.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) trySend(SplitList(id, removed = true))
                snap == null || snap.metadata.isFromCache && !snap.exists() -> Unit
                !snap.exists() -> trySend(SplitList(id, removed = true))
                else -> {
                    val m = snap.memberUids()
                    if (uid !in m) {
                        trySend(SplitList(id, removed = true))
                    } else {
                        members = m
                        owner = snap.getString("owner")
                        val meta = snap.getString("box")?.let { ShareCrypto.open(key, metaPlace(id), it) }
                            ?.let { runCatching { json.decodeFromString(SplitMeta.serializer(), String(it)) }.getOrNull() }
                        list = list.copy(meta = meta, max = snap.getLong("max")?.toInt() ?: SHARE_MAX_PEOPLE)
                        push()
                    }
                }
            }
        }
        val regProfiles = db.collection("splits/$id/profiles").addSnapshotListener(sharing.listenerExecutor) { snap, err ->
            if (err?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) trySend(SplitList(id, removed = true))
            snap ?: return@addSnapshotListener
            profiles = snap.documents.associate { d ->
                val name = d.getString("box")?.let { ShareCrypto.open(key, profilePlace(id, d.id), it) }
                    ?.let { runCatching { json.decodeFromString(ShareProfile.serializer(), String(it)).name }.getOrNull() }
                d.id to (name to d.getTimestamp("updated")?.toDate()?.time)
            }
            push()
            // Come per il gruppo: chi viene tolto lo capisce dal proprio profilo che sparisce.
            if (!snap.metadata.isFromCache && snap.documents.none { it.id == uid }) {
                launch { if (sharing.lostAccess("splits/$id", uid)) trySend(SplitList(id, removed = true)) }
            }
        }
        val regExpenses = if (!withExpenses) null else db.collection("splits/$id/expenses").addSnapshotListener(sharing.listenerExecutor) { snap, _ ->
            snap ?: return@addSnapshotListener
            val expenses = snap.documents.mapNotNull { d ->
                val entry = d.getString("box")?.let { ShareCrypto.open(key, expensePlace(id, d.id), it) }
                    ?.let { runCatching { json.decodeFromString(SplitEntry.serializer(), String(it)) }.getOrNull() } ?: return@mapNotNull null
                // Appena scritta il server non ha ancora l'ora: la si stima, così finisce in cima.
                val at = d.getTimestamp("updated", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
                SplitExpense(d.id, d.getString("by").orEmpty(), entry, at)
            }.sortedWith(compareByDescending<SplitExpense> { it.entry.day }.thenByDescending { it.updatedAt ?: Long.MAX_VALUE })
            list = list.copy(expenses = expenses)
            if (members != null) trySend(list)
        }
        awaitClose {
            regList.remove()
            regProfiles.remove()
            regExpenses?.remove()
        }
    }

    /** Nuova lista (io solo, finché non invito qualcuno). */
    suspend fun create(meta: SplitMeta): String = sharing.remote {
        val uid = sharing.signIn()
        val id = ShareCrypto.newId()
        val key = ShareCrypto.newKey()
        db.document("splits/$id").set(
            mapOf(
                "owner" to uid, "members" to listOf(uid), "max" to SHARE_MAX_PEOPLE, "created" to FieldValue.serverTimestamp(),
                "box" to sealMeta(key, id, meta),
            ),
        ).await()
        saveKey(id, key)
        publishProfile(id, key, uid, wait = true)
        id
    }

    suspend fun rename(id: String, meta: SplitMeta) = sharing.remote {
        sharing.signIn()
        val key = keyOf(id) ?: throw ShareException(ShareProblem.FAILED)
        db.document("splits/$id").update("box", sealMeta(key, id, meta)).await()
    }

    suspend fun newInvite(id: String): Invite = sharing.remote {
        val uid = sharing.signIn()
        val key = keyOf(id) ?: throw ShareException(ShareProblem.FAILED)
        Invite(id, sharing.writeInvite("splits/$id", uid), key, InviteKind.SPLIT)
    }

    suspend fun join(code: String) {
        val invite = Invite.parse(code)?.takeIf { it.kind == InviteKind.SPLIT } ?: throw ShareException(ShareProblem.BAD_CODE)
        sharing.remote {
            val uid = sharing.signIn()
            sharing.enter("splits/${invite.groupId}", uid, invite.inviteId)
            saveKey(invite.groupId, invite.key)
            publishProfile(invite.groupId, invite.key, uid, wait = true)
        }
    }

    /** Aggiunge (id null) o modifica una spesa. Senza rete parte appena torna la connessione. */
    suspend fun save(listId: String, expenseId: String?, entry: SplitEntry) {
        val key = keyOf(listId) ?: return
        val uid = sharing.auth.currentUser?.uid ?: sharing.remote { sharing.signIn() }
        val id = expenseId ?: ShareCrypto.newId()
        val box = ShareCrypto.seal(key, expensePlace(listId, id), json.encodeToString(SplitEntry.serializer(), entry).toByteArray())
        db.document(expensePlace(listId, id)).set(mapOf("by" to uid, "box" to box, "updated" to FieldValue.serverTimestamp()))
    }

    suspend fun delete(listId: String, expenseId: String) {
        db.document(expensePlace(listId, expenseId)).delete()
    }

    /** Esce dalla lista; se era l'ultima persona, la lista viene eliminata con tutte le spese. */
    suspend fun leave(id: String) {
        sharing.remote {
            val uid = sharing.signIn()
            val snap = sharing.readIfStillAllowed("splits/$id")
            val members = snap?.memberUids().orEmpty()
            if (snap != null && uid in members) {
                db.document(profilePlace(id, uid)).delete().await()
                if (members == listOf(uid)) {
                    listOf("expenses", "invites").forEach { sub ->
                        db.collection("splits/$id/$sub").get(Source.SERVER).await().documents.forEach { it.reference.delete().await() }
                    }
                    db.document("splits/$id").delete().await()
                } else {
                    val changes = mutableMapOf<String, Any>("members" to FieldValue.arrayRemove(uid))
                    if (snap.getString("owner") == uid) changes["owner"] = members.first { it != uid }
                    db.document("splits/$id").update(changes).await()
                }
            }
        }
        forget(id)
    }

    /** Chi ha creato la lista toglie una persona (le sue spese restano: servono ai conti). */
    suspend fun remove(id: String, memberUid: String) = sharing.remote {
        sharing.signIn()
        db.document("splits/$id").update("members", FieldValue.arrayRemove(memberUid)).await()
        runLogged("Spese in comune: profilo non tolto") { db.document(profilePlace(id, memberUid)).delete().await() }
    }

    /** Il mio nome (quello della Condivisione) in tutte le liste. */
    suspend fun publishName() {
        val uid = sharing.auth.currentUser?.uid ?: return
        store.data.first()[K.ids].orEmpty().forEach { id -> keyOf(id)?.let { runLogged("Spese in comune: nome non inviato") { publishProfile(id, it, uid, wait = false) } } }
    }

    /** Segno di vita ogni pochi giorni e pulizia di chi non ne dà da 60 giorni (come per il gruppo). */
    suspend fun heartbeatAndCleanup() {
        val p = store.data.first()
        if (p[K.ids].isNullOrEmpty()) return
        val last = p[K.beat] ?: 0L
        if (System.currentTimeMillis() - last > SharingRepository.BEAT_EVERY_MS) {
            publishName()
            store.edit { it[K.beat] = System.currentTimeMillis() }
        }
        val limit = System.currentTimeMillis() - SharingRepository.STALE_DAYS * 86_400_000L
        withTimeoutOrNull(20_000) { watchLists(withExpenses = false).first { l -> l.all { it.members.isNotEmpty() } } }?.forEach { l ->
            val me = l.me ?: return@forEach
            l.members.filter { !it.me && (it.lastSeen ?: Long.MAX_VALUE) < limit }.forEach { gone ->
                runLogged("Spese in comune: persona inattiva non tolta dalla lista") {
                    val changes = mutableMapOf<String, Any>("members" to FieldValue.arrayRemove(gone.uid), "removing" to gone.uid)
                    if (gone.owner) changes["owner"] = me.uid
                    db.document("splits/${l.id}").update(changes).await()
                    db.document(profilePlace(l.id, gone.uid)).delete().await()
                }
            }
        }
    }

    private suspend fun publishProfile(id: String, key: ByteArray, uid: String, wait: Boolean) {
        val name = sharing.local.first().name
        val box = ShareCrypto.seal(key, profilePlace(id, uid), json.encodeToString(ShareProfile.serializer(), ShareProfile(name)).toByteArray())
        val task = db.document(profilePlace(id, uid)).set(mapOf("box" to box, "updated" to FieldValue.serverTimestamp()))
        if (wait) task.await()
    }

    private fun sealMeta(key: ByteArray, id: String, meta: SplitMeta) =
        ShareCrypto.seal(key, metaPlace(id), json.encodeToString(SplitMeta.serializer(), meta).toByteArray())

    private suspend fun saveKey(id: String, key: ByteArray) {
        val wrapped = KeyVault.wrap(key)
        store.edit {
            it[K.ids] = it[K.ids].orEmpty() + id
            it[K.key(id)] = wrapped
        }
    }

    private suspend fun forget(id: String) {
        store.edit {
            it[K.ids] = it[K.ids].orEmpty() - id
            it.remove(K.key(id))
        }
    }

    companion object {
        fun metaPlace(id: String) = "splits/$id"
        fun profilePlace(id: String, uid: String) = "splits/$id/profiles/$uid"
        fun expensePlace(id: String, eid: String) = "splits/$id/expenses/$eid"
    }
}
