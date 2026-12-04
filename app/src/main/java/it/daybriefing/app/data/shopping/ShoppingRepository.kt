package it.daybriefing.app.data.shopping

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.data.db.AppDatabase
import it.daybriefing.app.data.db.LoyaltyCardEntity
import it.daybriefing.app.data.db.ShoppingItemEntity
import it.daybriefing.app.data.db.ShoppingListEntity
import it.daybriefing.app.data.photo.saveScaledPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

/**
 * Liste della spesa e loro storico. Regola: una lista è "Completata" solo se tutti i suoi articoli sono comprati
 * (spuntandoli uno a uno o con "Spesa terminata"); togliendo la spunta a un articolo la lista si riapre.
 * Le foto degli articoli stanno nella cartella privata dell'app ([photoDir]), ridotte.
 */
class ShoppingRepository(private val context: Context, private val db: AppDatabase) {
    private val dao = db.shopping()
    val photoDir: File = Companion.photoDir(context)

    val lists: Flow<List<ShoppingList>> = combine(dao.observeLists(), dao.observeItems()) { lists, items ->
        val byList = items.groupBy { it.listId }
        lists.map { l ->
            ShoppingList(
                id = l.id,
                name = l.name,
                plannedDay = l.plannedEpochDay?.let(LocalDate::ofEpochDay),
                completedAt = l.completedAt,
                createdAt = l.createdAt,
                items = byList[l.id].orEmpty().map { ShoppingItem(it.id, it.listId, it.name, it.photo, it.priceCents, it.bought) },
                receiptPhoto = l.receiptPhoto,
                store = l.store,
            )
        }
    }.flowOn(Dispatchers.Default)

    /** Carte fedeltà, per negozio. */
    val cards: Flow<List<LoyaltyCard>> = dao.observeCards().map { list -> list.map { it.toCard() } }.flowOn(Dispatchers.Default)

    suspend fun create(name: String = "", plannedDay: LocalDate? = null): Long =
        dao.insertList(ShoppingListEntity(name = name.trim(), plannedEpochDay = plannedDay?.toEpochDay()))

    /** Nuova lista con questi articoli (es. gli alimenti di una dieta), senza doppioni. */
    suspend fun createWith(names: List<String>, plannedDay: LocalDate?, name: String = ""): Long =
        createWithItems(names.map { NewShoppingItem(it) }, plannedDay, name)

    /**
     * Nuova lista con questi articoli (es. gli ingredienti di una ricetta), senza doppioni (vince il primo). Le foto si
     * copiano: ogni articolo ha la sua, così eliminarlo non toglie la foto all'ingrediente. Una copia non riuscita
     * lascia l'articolo senza foto.
     */
    suspend fun createWithItems(items: List<NewShoppingItem>, plannedDay: LocalDate?, name: String = ""): Long {
        val unique = ShoppingMath.distinctItems(items)
        val photos = unique.map { it.photo?.let { p -> copyPhoto(p) } }
        return db.withTransaction {
            val id = create(name, plannedDay)
            dao.insertItems(unique.mapIndexed { i, n -> ShoppingItemEntity(listId = id, name = n.name, photo = photos[i], position = i) })
            id
        }
    }

    private suspend fun copyPhoto(name: String): String? = withContext(Dispatchers.IO) {
        runLogged("Foto non copiata") {
            val from = photoFile(name)
            if (!from.exists()) return@runLogged null
            val copy = "item-${UUID.randomUUID()}.jpg"
            from.copyTo(File(photoDir, copy))
            copy
        }.getOrNull()
    }

    /** Cambia una lista salvata (se c'è ancora). */
    private suspend fun updateList(id: Long, change: (ShoppingListEntity) -> ShoppingListEntity) {
        val l = dao.list(id) ?: return
        dao.updateList(change(l))
    }

    suspend fun rename(id: Long, name: String) = updateList(id) { it.copy(name = name.trim()) }

    /** Negozio della spesa ("" = toglierlo). */
    suspend fun setStore(id: Long, store: String) = updateList(id) { it.copy(store = store.trim()) }

    suspend fun setPlannedDay(id: Long, day: LocalDate?) = updateList(id) { it.copy(plannedEpochDay = day?.toEpochDay()) }

    /** Cambia il giorno in cui la spesa è stata fatta (si tiene l'ora). */
    suspend fun setDoneDay(id: Long, day: LocalDate) {
        val l = dao.list(id) ?: return
        val at = l.completedAt ?: return
        val zone = ZoneId.systemDefault()
        val time = LocalDateTime.ofInstant(Instant.ofEpochMilli(at), zone).toLocalTime()
        dao.updateList(l.copy(completedAt = day.atTime(time).atZone(zone).toInstant().toEpochMilli()))
    }

    /** Allega (o toglie, con null) la foto dello scontrino. */
    suspend fun setReceipt(id: Long, photo: String?) {
        val l = dao.list(id) ?: return
        dao.updateList(l.copy(receiptPhoto = photo))
        if (l.receiptPhoto != null && l.receiptPhoto != photo) deletePhoto(l.receiptPhoto)
    }

    /**
     * Prezzi letti dallo scontrino e confermati dall'utente: [prices] = articolo → centesimi (più righe sullo stesso
     * articolo sono già sommate), [extras] = prodotti da aggiungere. Tutti risultano comprati.
     */
    suspend fun applyReceipt(listId: Long, prices: Map<Long, Long>, extras: List<ReceiptLine>) = db.withTransaction {
        prices.forEach { (itemId, cents) ->
            val item = dao.item(itemId)?.takeIf { it.listId == listId } ?: return@forEach
            dao.updateItem(item.copy(priceCents = cents, bought = true))
        }
        var pos = dao.nextPosition(listId)
        dao.insertItems(extras.map { ShoppingItemEntity(listId = listId, name = it.text, priceCents = it.cents, bought = true, position = pos++) })
        syncCompletion(listId)
    }

    suspend fun delete(id: Long) {
        val photos = dao.itemsOf(id).mapNotNull { it.photo } + listOfNotNull(dao.list(id)?.receiptPhoto)
        db.withTransaction {
            dao.deleteItemsOf(id)
            dao.deleteListOnly(id)
        }
        photos.forEach { deletePhoto(it) }
    }

    /** In una lista già completata un articolo aggiunto è già comprato (ci si era dimenticati di segnarlo). */
    suspend fun addItem(listId: Long, name: String, photo: String?, priceCents: Long?) {
        val l = dao.list(listId) ?: return
        dao.insertItem(
            ShoppingItemEntity(
                listId = listId, name = name.trim(), photo = photo, priceCents = priceCents,
                bought = l.completedAt != null, position = dao.nextPosition(listId),
            ),
        )
    }

    suspend fun updateItem(itemId: Long, name: String, photo: String?, priceCents: Long?) {
        val old = dao.item(itemId) ?: return
        dao.updateItem(old.copy(name = name.trim(), photo = photo, priceCents = priceCents))
        if (old.photo != null && old.photo != photo) deletePhoto(old.photo)
    }

    /**
     * Elimina un articolo e restituisce com'era (per «Annulla»). La sua foto resta finché non si decide
     * ([restoreItem] o [discardPhoto]); se l'app si chiude prima, la toglie [cleanPhotos] al prossimo avvio.
     */
    suspend fun deleteItem(itemId: Long): ShoppingItemEntity? {
        val old = dao.item(itemId) ?: return null
        db.withTransaction {
            dao.deleteItem(itemId)
            syncCompletion(old.listId)
        }
        return old
    }

    /**
     * «Annulla» dopo il cestino: rimette l'articolo al suo posto nella lista (se la lista c'è ancora). Con un id nuovo:
     * quello vecchio può essere già stato preso da un articolo aggiunto nel frattempo.
     */
    suspend fun restoreItem(e: ShoppingItemEntity) = db.withTransaction {
        dao.list(e.listId) ?: return@withTransaction
        dao.insertItem(e.copy(id = 0, photo = e.photo?.takeIf { photoFile(it).exists() }))
        syncCompletion(e.listId)
    }

    suspend fun setBought(itemId: Long, bought: Boolean) = db.withTransaction {
        val item = dao.item(itemId) ?: return@withTransaction
        dao.updateItem(item.copy(bought = bought))
        syncCompletion(item.listId)
    }

    /** "Spesa terminata": tutto comprato e lista nello storico con la data di oggi; spento, la lista si riapre. */
    suspend fun setFinished(listId: Long, finished: Boolean) = db.withTransaction {
        val l = dao.list(listId) ?: return@withTransaction
        if (finished) {
            if (dao.itemsOf(listId).isEmpty()) return@withTransaction
            dao.setAllBought(listId, true)
            if (l.completedAt == null) dao.updateList(l.copy(completedAt = System.currentTimeMillis()))
        } else {
            dao.updateList(l.copy(completedAt = null))
        }
    }

    /** Completa la lista quando l'ultimo articolo viene comprato, la riapre se uno torna da comprare. */
    private suspend fun syncCompletion(listId: Long) {
        val l = dao.list(listId) ?: return
        val items = dao.itemsOf(listId)
        val all = items.isNotEmpty() && items.all { it.bought }
        when {
            all && l.completedAt == null -> dao.updateList(l.copy(completedAt = System.currentTimeMillis()))
            !all && l.completedAt != null && items.isNotEmpty() -> dao.updateList(l.copy(completedAt = null))
        }
    }

    // ---------------- Carte fedeltà ----------------

    /** Salva una carta nuova ([LoyaltyCard.id] 0) o modificata; le foto sostituite si cancellano. Restituisce l'id. */
    suspend fun saveCard(card: LoyaltyCard): Long {
        val e = LoyaltyCardEntity(
            id = card.id, store = card.store.trim(), number = card.number.trim(), format = card.format,
            frontPhoto = card.frontPhoto, backPhoto = card.backPhoto, note = card.note.trim(), createdAt = card.createdAt,
        )
        val old = if (card.id == 0L) null else dao.card(card.id)
        if (old == null) return dao.insertCard(e.copy(id = 0))
        dao.updateCard(e.copy(createdAt = old.createdAt))
        listOfNotNull(old.frontPhoto, old.backPhoto).filter { it != e.frontPhoto && it != e.backPhoto }.forEach { deletePhoto(it) }
        return old.id
    }

    suspend fun deleteCard(id: Long) {
        val old = dao.card(id) ?: return
        dao.deleteCard(id)
        listOfNotNull(old.frontPhoto, old.backPhoto).forEach { deletePhoto(it) }
    }

    private fun LoyaltyCardEntity.toCard() = LoyaltyCard(id, store, number, format, frontPhoto, backPhoto, note, createdAt)

    // ---------------- Foto ----------------

    fun photoFile(name: String): File = Companion.photoFile(context, name)

    /**
     * Copia la foto scelta (galleria o fotocamera) nella cartella dell'app, raddrizzata e ridotta. Gli scontrini
     * ([receipt]) restano più grandi, perché il testo minuto si deve poter leggere. null = non riuscito.
     */
    suspend fun importPhoto(uri: Uri, receipt: Boolean = false): String? = withContext(Dispatchers.IO) {
        runLogged("Foto non salvata") {
            val name = (if (receipt) "receipt-" else "item-") + "${UUID.randomUUID()}.jpg"
            val saved = saveScaledPhoto(context, uri, File(photoDir, name), if (receipt) RECEIPT_SIDE else MAX_SIDE, if (receipt) 85 else 80)
            if (saved) name else null
        }.getOrNull()
    }

    /** Foto scelta ma poi non usata (finestra annullata). */
    suspend fun discardPhoto(name: String) = withContext(Dispatchers.IO) {
        if (name !in usedPhotos()) deletePhoto(name)
    }

    /** Toglie le foto che nessun articolo, lista o alimento usa più (dopo un ripristino o una finestra chiusa a metà). */
    suspend fun cleanPhotos() = withContext(Dispatchers.IO) {
        val used = usedPhotos()
        photoDir.listFiles().orEmpty().filter { it.isFile && it.name !in used }.forEach { it.delete() }
    }

    /** Foto ancora usate: articoli, scontrini, alimenti delle diete, ricette e carte fedeltà (stessa cartella). */
    private suspend fun usedPhotos(): Set<String> = listPhotos() + foodPhotos() + recipePhotos() + cardPhotos()

    /** Foto delle carte fedeltà (backup: parte Carte fedeltà). */
    suspend fun cardPhotos(): Set<String> = dao.cards().flatMap { listOfNotNull(it.frontPhoto, it.backPhoto) }.toSet()

    /** Foto di articoli e scontrini (backup: parte Liste della spesa). */
    suspend fun listPhotos(): Set<String> = dao.items().mapNotNull { it.photo }.toSet() + dao.lists().mapNotNull { it.receiptPhoto }

    /** Foto scelte per gli alimenti (backup: parte Diete). */
    suspend fun foodPhotos(): Set<String> = db.diets().foods().mapNotNull { it.photo }.toSet()

    /** Foto delle ricette e dei loro ingredienti (backup: parte Diete). */
    suspend fun recipePhotos(): Set<String> =
        (db.diets().recipes().mapNotNull { it.photo } + db.diets().ingredients().mapNotNull { it.photo }).toSet()

    private suspend fun deletePhoto(name: String) = withContext(Dispatchers.IO) { runCatching { photoFile(name).delete() } }

    companion object {
        /** Lato più lungo delle foto salvate: basta per riconoscere un prodotto e tiene leggero il backup. */
        private const val MAX_SIDE = 1024
        /** Scontrini: lunghi e con caratteri piccoli. */
        private const val RECEIPT_SIDE = 2400

        /** Cartella delle foto di articoli, scontrini e alimenti. */
        fun photoDir(context: Context): File = File(context.filesDir, "shopping_photos")

        /** Solo il nome del file, niente percorsi. */
        fun photoFile(context: Context, name: String): File = File(photoDir(context), File(name).name)
    }
}
