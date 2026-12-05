package it.daybriefing.app.shopping

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import it.daybriefing.app.AppContainer
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.data.db.FoodEntity
import it.daybriefing.app.data.db.ShoppingItemEntity
import it.daybriefing.app.data.diet.Diet
import it.daybriefing.app.data.diet.Meal
import it.daybriefing.app.data.diet.Recipe
import it.daybriefing.app.data.diet.RecipeMath
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.shopping.LoyaltyCard
import it.daybriefing.app.data.shopping.LoyaltyMath
import it.daybriefing.app.data.shopping.ReceiptLine
import it.daybriefing.app.data.shopping.ReceiptMatch
import it.daybriefing.app.data.shopping.ReceiptMatcher
import it.daybriefing.app.data.shopping.ReceiptRead
import it.daybriefing.app.data.shopping.ReceiptReader
import it.daybriefing.app.data.shopping.ShoppingList
import it.daybriefing.app.data.sharing.SharedArea
import it.daybriefing.app.data.sharing.SharedCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.LocalDate
import it.daybriefing.app.ui.stateWhileSubscribed

/** Dove aggiungere l'alimento cercato: dieta, pasto e giorno (0 = dieta generica). */
data class FoodTarget(val dietId: Long, val meal: Meal, val weekday: Int)

data class FoodSearchState(
    val loading: Boolean = false,
    /** null = nessuna ricerca fatta. */
    val results: List<FoodEntity>? = null,
    val failed: Boolean = false,
)

/** Lettura dello scontrino di una lista. */
sealed interface ReceiptState {
    val listId: Long
    data class Reading(override val listId: Long) : ReceiptState
    data class Review(override val listId: Long, val matches: List<ReceiptMatch>, val totalCents: Long?) : ReceiptState
    data class Failed(override val listId: Long, val unavailable: Boolean) : ReceiptState
}

data class ShoppingOps(
    val openListId: Long? = null,
    val showHistory: Boolean = false,
    val showDiets: Boolean = false,
    val openDietId: Long? = null,
    val search: FoodTarget? = null,
    val receipt: ReceiptState? = null,
    /** Pannello con tutte le carte fedeltà. */
    val showCards: Boolean = false,
    /** Carta aperta (codice a barre a tutto schermo): [LoyaltyCard.key]. */
    val openCardKey: String? = null,
    /** Carta da modificare: 0 = nuova (con il negozio [newCardStore] già scritto). */
    val editCardId: Long? = null,
    val newCardStore: String = "",
    /** Pannello con tutte le ricette. */
    val showRecipes: Boolean = false,
    /** Ricetta aperta; null = nessuna. */
    val openRecipe: RecipeOpen? = null,
    /** Ricetta da modificare: 0 = nuova. */
    val editRecipeId: Long? = null,
)

/**
 * Ricetta aperta ([recipeKey] = [Recipe.key]: anche quelle degli altri); [dietRecipeId] = la sua riga nel pasto di una
 * dieta, se è stata aperta da lì (per «Togli dal pasto»).
 */
data class RecipeOpen(val recipeKey: String, val dietRecipeId: Long? = null)

/** Lista della spesa, storico e diete (riquadro nella scheda Spese e i suoi pannelli). */
class ShoppingViewModel(private val c: AppContainer) : ViewModel() {
    val lists: StateFlow<List<ShoppingList>?> = c.shopping.lists.stateWhileSubscribed(viewModelScope, null)
    val diets: StateFlow<List<Diet>?> = c.diets.diets.stateWhileSubscribed(viewModelScope, null)
    val foods: StateFlow<List<FoodEntity>> = c.diets.foods.stateWhileSubscribed(viewModelScope, emptyList())
    /** Le mie ricette, per nome; null = non ancora lette. Sono quelle che entrano nelle mie diete. */
    val recipes: StateFlow<List<Recipe>?> = c.diets.recipes.stateWhileSubscribed(viewModelScope, null)
    /**
     * Le mie ricette e poi quelle che gli altri dei miei gruppi condividono con me (01/12/2026, come le carte
     * fedeltà): si guardano e se ne fa la lista della spesa, non si modificano né si mettono nelle diete.
     */
    val allRecipes: StateFlow<List<Recipe>?> = combine(c.diets.recipes, c.sharing.peerRecipes) { mine, peers ->
        mine + peers.flatMap { p -> p.areas[SharedArea.RECIPES]?.let { SharedCodec.recipesOf(it, p.key, p.member.name) }.orEmpty() }
            .sortedWith(compareBy<Recipe, String>(String.CASE_INSENSITIVE_ORDER) { it.name.trim() }.thenBy { it.ownerName.orEmpty() })
    }
        .flowOn(Dispatchers.Default)
        .stateWhileSubscribed(viewModelScope, null)
    /**
     * Le mie carte e poi quelle che gli altri dei miei gruppi condividono con me (Impostazioni › Condivisione). Senza
     * gruppi Firebase non parte. Le carte condivise restano nella cache di Firestore: alla cassa vanno anche senza rete.
     */
    val cards: StateFlow<List<LoyaltyCard>> = combine(c.shopping.cards, c.sharing.peerCards) { mine, peers ->
        LoyaltyMath.withShared(mine, peers.flatMap { p -> p.areas[SharedArea.LOYALTY]?.let { SharedCodec.loyaltyOf(it, p.key, p.member.name) }.orEmpty() })
    }
        .flowOn(Dispatchers.Default)
        .stateWhileSubscribed(viewModelScope, emptyList())
    /** Negozi già usati nelle liste e nelle carte, dal più recente (da scegliere invece di riscriverli). */
    val stores: StateFlow<List<String>> = combine(c.shopping.lists, c.shopping.cards) { l, k -> LoyaltyMath.stores(l, k) }
        .flowOn(Dispatchers.Default)
        .stateWhileSubscribed(viewModelScope, emptyList())
    /** Simbolo della valuta principale delle spese. */
    val currency: StateFlow<String> = c.money.prefs.map { it.symbols.firstOrNull()?.let(Currencies::currencyOf) ?: Currencies.default() }
        .stateWhileSubscribed(viewModelScope, Currencies.default())

    private val _ops = MutableStateFlow(ShoppingOps())
    val ops = _ops.asStateFlow()
    private val _search = MutableStateFlow(FoodSearchState())
    val search = _search.asStateFlow()
    private var searchJob: Job? = null

    init {
        // Foto rimaste senza articolo (finestra chiusa a metà, app chiusa durante una modifica).
        viewModelScope.launch { c.shopping.cleanPhotos() }
    }

    fun photoFile(name: String): File = c.shopping.photoFile(name)

    // ---------------- Liste ----------------

    fun newList() {
        viewModelScope.launch {
            val id = c.shopping.create()
            _ops.update { it.copy(openListId = id) }
        }
    }

    fun openList(id: Long?) = _ops.update { it.copy(openListId = id) }

    /** Chiudendo una lista nuova rimasta vuota (nessun articolo, nome, data, negozio o scontrino) la si toglie. */
    fun closeList() {
        val id = _ops.value.openListId
        _ops.update { it.copy(openListId = null) }
        val l = lists.value?.firstOrNull { it.id == id } ?: return
        if (l.items.isEmpty() && l.name.isBlank() && l.plannedDay == null && l.store.isBlank() && l.receiptPhoto == null && !l.completed) {
            viewModelScope.launch { c.shopping.delete(l.id) }
        }
    }

    fun showHistory(show: Boolean) = _ops.update { it.copy(showHistory = show) }
    fun rename(id: Long, name: String) = launch { c.shopping.rename(id, name) }
    fun setPlannedDay(id: Long, day: LocalDate?) = launch { c.shopping.setPlannedDay(id, day) }
    fun setStore(id: Long, store: String) = launch { c.shopping.setStore(id, store) }
    fun setDoneDay(id: Long, day: LocalDate) = launch { c.shopping.setDoneDay(id, day) }

    fun deleteList(id: Long) {
        _ops.update { it.copy(openListId = null) }
        launch { c.shopping.delete(id) }
    }

    fun addItem(listId: Long, name: String, photo: String?, priceCents: Long?) = launch { c.shopping.addItem(listId, name, photo, priceCents) }
    fun updateItem(itemId: Long, name: String, photo: String?, priceCents: Long?) = launch { c.shopping.updateItem(itemId, name, photo, priceCents) }
    /**
     * Cestino di «Modifica la lista» e «Elimina l'articolo»: l'articolo sparisce subito e [onDeleted] riceve com'era,
     * per «Annulla» (scelte dell'utente del 20/11/2026 e del 21/11/2026). La foto resta finché non si chiama
     * [undoDelete] o [forgetDeleted].
     */
    fun deleteItemUndoable(itemId: Long, onDeleted: (ShoppingItemEntity) -> Unit) {
        viewModelScope.launch { c.shopping.deleteItem(itemId)?.let(onDeleted) }
    }

    fun undoDelete(item: ShoppingItemEntity) = launch { c.shopping.restoreItem(item) }

    /** «Annulla» non toccato: la foto dell'articolo eliminato si toglie (se nessun altro la usa). */
    fun forgetDeleted(item: ShoppingItemEntity) { item.photo?.let(::discardPhoto) }
    fun setBought(itemId: Long, bought: Boolean) = launch { c.shopping.setBought(itemId, bought) }
    fun setFinished(listId: Long, finished: Boolean) = launch { c.shopping.setFinished(listId, finished) }

    /** Copia la foto nella cartella dell'app; la foto appena scattata (file temporaneo) poi si cancella. */
    fun importPhoto(uri: Uri, receipt: Boolean = false, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val name = c.shopping.importPhoto(uri, receipt)
            if (uri.scheme == "file") uri.path?.let { p -> runCatching { File(p).delete() } }
            onDone(name)
        }
    }

    fun discardPhoto(name: String) = launch { c.shopping.discardPhoto(name) }

    // ---------------- Scontrino ----------------

    fun setReceipt(listId: Long, photo: String?) = launch { c.shopping.setReceipt(listId, photo) }

    /** Legge lo scontrino e prepara gli abbinamenti con gli articoli della lista. */
    fun readReceipt(listId: Long) {
        val l = lists.value?.firstOrNull { it.id == listId } ?: return
        val photo = l.receiptPhoto ?: return
        _ops.update { it.copy(receipt = ReceiptState.Reading(listId)) }
        viewModelScope.launch {
            val state = when (val r = ReceiptReader.read(c.appContext, c.shopping.photoFile(photo))) {
                is ReceiptRead.Ok -> ReceiptState.Review(listId, ReceiptMatcher.match(r.receipt.lines, l.items.map { it.id to it.name }), r.receipt.totalCents)
                ReceiptRead.NoText -> ReceiptState.Failed(listId, unavailable = false)
                ReceiptRead.Unavailable -> ReceiptState.Failed(listId, unavailable = true)
            }
            // Se nel frattempo l'utente ha chiuso, non si riapre niente.
            _ops.update { if (it.receipt is ReceiptState.Reading && it.receipt.listId == listId) it.copy(receipt = state) else it }
        }
    }

    fun closeReceipt() = _ops.update { it.copy(receipt = null) }

    fun applyReceipt(listId: Long, prices: Map<Long, Long>, extras: List<ReceiptLine>) {
        _ops.update { it.copy(receipt = null) }
        launch { c.shopping.applyReceipt(listId, prices, extras) }
    }

    // ---------------- Carte fedeltà ----------------

    fun showCards(show: Boolean) = _ops.update { it.copy(showCards = show) }
    /** Apre una carta ([LoyaltyCard.key]: mia o condivisa con me); null = chiude. */
    fun openCard(key: String?) = _ops.update { it.copy(openCardKey = key) }
    /** null = chiude; 0 = carta nuova, con il negozio [store] già scritto (es. quello della lista). */
    fun editCard(id: Long?, store: String = "") = _ops.update { it.copy(editCardId = id, newCardStore = store) }

    /** Salva la carta; una carta nuova si apre subito, così si vede il codice disegnato. */
    fun saveCard(card: LoyaltyCard) {
        viewModelScope.launch {
            val id = c.shopping.saveCard(card)
            if (card.id == 0L) _ops.update { it.copy(openCardKey = LoyaltyCard.keyOf(id)) }
        }
    }

    fun deleteCard(id: Long) {
        _ops.update { it.copy(openCardKey = null) }
        launch { c.shopping.deleteCard(id) }
    }

    // ---------------- Diete ----------------

    fun showDiets(show: Boolean) = _ops.update { it.copy(showDiets = show) }
    fun openDiet(id: Long?) = _ops.update { it.copy(openDietId = id) }

    fun createDiet(name: String, byWeekday: Boolean) {
        viewModelScope.launch {
            val id = c.diets.createDiet(name, byWeekday)
            // Si apre quando l'elenco che vede lo schermo ha già la dieta nuova: prima, se l'elenco arrivava dopo,
            // `DietDialogs` la credeva eliminata e annullava l'apertura (a volte si apriva, a volte no; collaudo giro
            // 10, visto durante 14.7). Al massimo 5 secondi, poi si apre lo stesso.
            withTimeoutOrNull(5_000) { diets.first { list -> list?.any { it.id == id } == true } }
            _ops.update { it.copy(openDietId = id) }
        }
    }

    fun renameDiet(id: Long, name: String) = launch { c.diets.renameDiet(id, name) }
    fun setShowToday(id: Long, show: Boolean) = launch { c.diets.setShowToday(id, show) }
    fun splitByWeekday(id: Long) = launch { c.diets.splitByWeekday(id) }

    fun deleteDiet(id: Long) {
        _ops.update { it.copy(openDietId = null) }
        launch { c.diets.deleteDiet(id) }
    }

    fun setGrams(itemId: Long, grams: Double?) = launch { c.diets.setGrams(itemId, grams) }
    fun removeFromDiet(itemId: Long) = launch { c.diets.removeFromDiet(itemId) }
    /** Salva le modifiche; la foto sostituita ([previousPhoto]) si cancella se nessuno la usa più. */
    fun saveFood(food: FoodEntity, previousPhoto: String?) = launch {
        c.diets.saveFood(food)
        dropPhoto(previousPhoto, food.photo)
    }

    fun deleteFood(food: FoodEntity) = launch {
        c.diets.deleteFood(food.id)
        dropPhoto(food.photo, null)
    }

    private suspend fun dropPhoto(old: String?, new: String?) {
        if (old != null && old != new) c.shopping.discardPhoto(old)
    }

    /**
     * Nuova lista della spesa con tutti gli alimenti della dieta e gli ingredienti delle sue ricette (senza doppioni),
     * per il giorno scelto.
     */
    fun shoppingFromDiet(diet: Diet, day: LocalDate?) {
        viewModelScope.launch {
            val id = c.shopping.createWith(RecipeMath.dietShoppingNames(diet), day, diet.name)
            _ops.update { it.copy(openListId = id) }
        }
    }

    // ---------------- Ricette ----------------

    fun showRecipes(show: Boolean) = _ops.update { it.copy(showRecipes = show) }
    /** Apre una ricetta ([Recipe.key]); [dietRecipeId] = la sua riga nel pasto, se la si apre da una dieta. null = chiude. */
    fun openRecipe(key: String?, dietRecipeId: Long? = null) = _ops.update { it.copy(openRecipe = key?.let { k -> RecipeOpen(k, dietRecipeId) }) }
    /** null = chiude; 0 = ricetta nuova. */
    fun editRecipe(id: Long?) = _ops.update { it.copy(editRecipeId = id) }

    /**
     * Salva la ricetta; le foto che non usa più si tolgono (se nessun altro le usa). Una ricetta nuova si apre quando
     * l'elenco che vede lo schermo ce l'ha (come la dieta nuova, [createDiet]).
     */
    fun saveRecipe(r: Recipe) {
        _ops.update { it.copy(editRecipeId = null) }
        viewModelScope.launch {
            val (id, dropped) = c.diets.saveRecipe(r)
            dropped.forEach { c.shopping.discardPhoto(it) }
            if (r.id == 0L && id != 0L) {
                // L'elenco che guarda lo schermo ([RecipeDialogs]) è [allRecipes]: se non l'ha ancora, la chiuderebbe.
                withTimeoutOrNull(5_000) { allRecipes.first { list -> list?.any { it.mine && it.id == id } == true } }
                _ops.update { it.copy(openRecipe = RecipeOpen(Recipe.keyOf(id))) }
            }
        }
    }

    fun deleteRecipe(id: Long) {
        _ops.update { it.copy(openRecipe = null, editRecipeId = null) }
        launch { c.diets.deleteRecipe(id).forEach { c.shopping.discardPhoto(it) } }
    }

    /** Mette la ricetta nel pasto scelto della dieta. */
    fun addRecipe(target: FoodTarget, recipeId: Long) {
        openSearch(null)
        launch { c.diets.addRecipeToDiet(target.dietId, recipeId, target.meal, target.weekday) }
    }

    fun removeRecipeFromDiet(dietRecipeId: Long) {
        _ops.update { it.copy(openRecipe = null) }
        launch { c.diets.removeRecipeFromDiet(dietRecipeId) }
    }

    /**
     * Nuova lista della spesa con gli ingredienti della ricetta (quantità e foto comprese), per il giorno scelto.
     * [open] = la apre (non dalla giornata dell'altra persona, dove i pannelli della spesa non ci sono).
     */
    fun shoppingFromRecipe(r: Recipe, day: LocalDate?, open: Boolean = true) {
        viewModelScope.launch {
            val id = c.shopping.createWithItems(RecipeMath.shoppingItems(r), day, r.name)
            if (open) _ops.update { it.copy(openListId = id) }
        }
    }

    // ---------------- Ricerca alimenti ----------------

    fun openSearch(target: FoodTarget?) {
        searchJob?.cancel()
        _search.value = FoodSearchState()
        _ops.update { it.copy(search = target) }
    }

    fun search(query: String) {
        if (query.isBlank()) return
        searchJob?.cancel()
        _search.value = FoodSearchState(loading = true)
        searchJob = viewModelScope.launch {
            val r = c.diets.search(query)
            _search.value = FoodSearchState(results = r.getOrNull(), failed = r.isFailure)
        }
    }

    /** Salva l'alimento (se nuovo) e lo mette nel pasto scelto. */
    fun addFood(target: FoodTarget, food: FoodEntity, grams: Double?, previousPhoto: String? = null) {
        openSearch(null)
        launch {
            val id = c.diets.saveFood(food)
            c.diets.addToDiet(target.dietId, id, target.meal, target.weekday, grams)
            dropPhoto(previousPhoto, food.photo)
        }
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { ShoppingViewModel((this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DaybriefingApp).container) }
        }
    }
}
