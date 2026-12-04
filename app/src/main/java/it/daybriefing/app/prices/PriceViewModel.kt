package it.daybriefing.app.prices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import it.daybriefing.app.data.Failures
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.AppContainer
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.ui.stateWhileSubscribed
import it.daybriefing.app.data.prices.AddResult
import it.daybriefing.app.data.prices.PriceFrequency
import it.daybriefing.app.data.prices.PriceItem
import it.daybriefing.app.data.prices.PricePlan
import it.daybriefing.app.data.prices.PricePrefs
import it.daybriefing.app.data.prices.ProductLinks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PriceOps(
    /** Finestra "Segui un prezzo" aperta, con il testo scritto o incollato. */
    val showAdd: Boolean = false,
    val addText: String = "",
    /** Articolo aperto nel pannello di dettaglio. */
    val openId: Long? = null,
    /** Lettura in corso del link appena incollato. */
    val adding: Boolean = false,
    val addResult: AddResult? = null,
    /** Articoli che si stanno aggiornando a mano. */
    val refreshing: Set<Long> = emptySet(),
    /** Ultimo aggiornamento a mano non riuscito. */
    val refreshFailed: Long? = null,
    /** Finestra "Ogni quanto controllare" aperta. */
    val showSettings: Boolean = false,
    /** Avviso sui dati mobili dopo aver reso più frequenti i controlli: megabyte al giorno, all'incirca. */
    val dataWarning: Int? = null,
)

class PriceViewModel(private val c: AppContainer) : ViewModel() {
    val prefs: StateFlow<PricePrefs> = c.prices.prefs.stateWhileSubscribed(viewModelScope, PricePrefs())
    val items: StateFlow<List<PriceItem>?> = combine(c.prices.items, c.prices.prefs) { list, pr -> c.prices.withPlan(list, pr) }
        .stateWhileSubscribed(viewModelScope, null)
    private val _ops = MutableStateFlow(PriceOps())
    val ops = _ops.asStateFlow()

    /** Dati mobili in questo momento (per l'avviso nel riquadro). */
    val metered: StateFlow<Boolean> = c.network.metered.stateWhileSubscribed(viewModelScope, false)

    fun showSettings(on: Boolean) = _ops.update { it.copy(showSettings = on) }
    fun setFrequency(f: PriceFrequency) { viewModelScope.launch { c.prices.setFrequency(f) } }
    fun setAllFast(on: Boolean) {
        viewModelScope.launch { c.prices.setAllFast(on) }
        if (on) warnIfMetered(items.value.orEmpty().size, prefs.value.fastMinutes)
    }
    fun setFastMinutes(minutes: Int) {
        viewModelScope.launch { c.prices.setFastMinutes(minutes) }
        if (minutes < prefs.value.fastMinutes) warnIfMetered(items.value.orEmpty().count { it.fast }, minutes)
    }

    /** Con i dati mobili si avvisa quanto consumano i controlli frequenti; la frequenza la cambia l'utente. */
    private fun warnIfMetered(fastCount: Int, minutes: Int) {
        if (fastCount > 0 && c.network.meteredNow()) {
            _ops.update { it.copy(dataWarning = PricePlan.megabytesPerDay(fastCount, minutes)) }
        }
    }

    fun closeDataWarning() = _ops.update { it.copy(dataWarning = null) }

    fun setPriority(id: Long, on: Boolean) {
        val others = items.value.orEmpty().count { it.fast && it.id != id }
        viewModelScope.launch { c.prices.setPriority(id, on) }
        if (on) warnIfMetered(others + 1, prefs.value.fastMinutes)
    }

    fun showAdd(text: String = "") = _ops.update { it.copy(showAdd = true, addText = ProductLinks.cleanInput(text), addResult = null) }
    fun setAddText(text: String) = _ops.update { it.copy(addText = ProductLinks.cleanInput(text), addResult = null) }

    /** Chiude "Segui un prezzo"; se il prezzo si sta ancora leggendo, la lettura si ferma. */
    fun closeAdd() {
        addJob?.cancel()
        addJob = null
        _ops.update { it.copy(showAdd = false, adding = false, addText = "", addResult = null) }
    }

    /**
     * Apre (o chiude, con null) il dettaglio di un prodotto. Il «non riuscito» di un aggiornamento finito a dettaglio
     * chiuso non si mostra più riaprendolo, anche ore dopo (revisione, punto 97; scelta dell'utente del 25/11/2026,
     * «Togliere la striscia vecchia», come `ParcelViewModel.open`).
     */
    fun open(id: Long?) = _ops.update { it.copy(openId = id, refreshFailed = null) }
    /** Il «non riuscito» di [refresh] è stato mostrato (striscia in basso): non va ripetuto. */
    fun refreshFailedShown() = _ops.update { it.copy(refreshFailed = null) }

    private var addJob: Job? = null

    /** Legge il prezzo del link scritto; se va bene si chiude la finestra e si apre l'articolo. */
    fun add() {
        val text = _ops.value.addText
        if (_ops.value.adding || text.isBlank()) return
        addJob = viewModelScope.launch {
            _ops.update { it.copy(adding = true, addResult = null) }
            val r = try {
                c.prices.add(text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Per l'utente resta «il negozio non ha mostrato il prezzo»; l'errore vero va nel registro (capitolo 9).
                Failures.log("Prodotto non aggiunto", e)
                AddResult.NoPrice
            }
            // Annullata mentre leggeva: il risultato non serve più.
            ensureActive()
            _ops.update {
                when (r) {
                    is AddResult.Added -> it.copy(adding = false, showAdd = false, addText = "", openId = r.id)
                    // Prodotto già seguito: si apre il suo dettaglio, senza un «non riuscito» vecchio (come [open]).
                    is AddResult.Already -> it.copy(adding = false, showAdd = false, addText = "", openId = r.id, refreshFailed = null)
                    else -> it.copy(adding = false, addResult = r)
                }
            }
        }
    }

    fun refresh(id: Long) {
        if (id in _ops.value.refreshing) return
        viewModelScope.launch {
            _ops.update { it.copy(refreshing = it.refreshing + id, refreshFailed = null) }
            val ok = runLogged("Prezzo non aggiornato") { c.prices.refresh(id) }.getOrDefault(false)
            _ops.update { it.copy(refreshing = it.refreshing - id, refreshFailed = if (ok) null else id) }
        }
    }

    fun setTarget(id: Long, cents: Long?) { viewModelScope.launch { c.prices.setTarget(id, cents) } }
    fun delete(id: Long) {
        _ops.update { it.copy(openId = null) }
        viewModelScope.launch { c.prices.delete(id) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { PriceViewModel((this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DaybriefingApp).container) }
        }
    }
}
