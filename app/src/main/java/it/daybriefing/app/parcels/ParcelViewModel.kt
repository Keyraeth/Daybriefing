package it.daybriefing.app.parcels

import it.daybriefing.app.data.runLogged
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import it.daybriefing.app.AppContainer
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.ui.stateWhileSubscribed
import it.daybriefing.app.data.parcels.Parcel
import it.daybriefing.app.data.parcels.ParcelAdd
import it.daybriefing.app.data.parcels.ParcelPlan
import it.daybriefing.app.data.parcels.ParcelPrefs
import it.daybriefing.app.data.prices.PriceFrequency
import it.daybriefing.app.data.web.HeadlessPage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ParcelOps(
    /** Finestra "Segui una spedizione" aperta, con il testo di partenza. */
    val showAdd: Boolean = false,
    val addText: String = "",
    /** Spedizione aperta nel pannello di dettaglio. */
    val openId: Long? = null,
    /** Spedizioni che si stanno leggendo adesso. */
    val refreshing: Set<Long> = emptySet(),
    /** Ultimo aggiornamento a mano non riuscito. */
    val refreshFailed: Long? = null,
    /** Finestra "Ogni quanto controllare" aperta. */
    val showSettings: Boolean = false,
)

class ParcelViewModel(private val c: AppContainer) : ViewModel() {
    /** Attive prima (le più recenti in alto), poi quelle consegnate. */
    val parcels: StateFlow<List<Parcel>?> = c.parcels.parcels
        .stateWhileSubscribed(viewModelScope, null)
    val prefs: StateFlow<ParcelPrefs> = c.parcels.prefs.stateWhileSubscribed(viewModelScope, ParcelPrefs())
    val country: String = c.parcels.country()
    /** Il browser di sistema sa leggere le pagine dei corrieri (altrimenti solo Cainiao, che non lo usa). */
    val canRead: Boolean = HeadlessPage.usable(c.appContext)
    private val _ops = MutableStateFlow(ParcelOps())
    val ops = _ops.asStateFlow()

    fun showSettings(on: Boolean) = _ops.update { it.copy(showSettings = on) }
    /** Il «non riuscito» di [refresh] è stato mostrato (striscia in basso): non va ripetuto. */
    fun refreshFailedShown() = _ops.update { it.copy(refreshFailed = null) }
    fun setFrequency(f: PriceFrequency) { viewModelScope.launch { c.parcels.setFrequency(f) } }
    fun setAllFast(on: Boolean) { viewModelScope.launch { c.parcels.setAllFast(on) } }
    fun setFastMinutes(minutes: Int) { viewModelScope.launch { c.parcels.setFastMinutes(minutes) } }

    fun setPriority(id: Long, on: Boolean) { viewModelScope.launch { c.parcels.setPriority(id, on) } }

    fun showAdd(text: String = "") = _ops.update { it.copy(showAdd = true, addText = text) }
    fun closeAdd() = _ops.update { it.copy(showAdd = false, addText = "") }

    /** Aprendo il dettaglio si rilegge la pagina se l'ultima lettura non è recente. */
    fun open(id: Long?) {
        _ops.update { it.copy(openId = id, refreshFailed = null) }
        val p = parcels.value?.firstOrNull { it.id == id } ?: return
        val now = System.currentTimeMillis()
        if (ParcelPlan.tracking(p.status, p.createdAt, now) && (p.checkedAt == null || now - p.checkedAt > ParcelPlan.FRESH)) refresh(p.id)
    }

    fun add(number: String, carrierId: String?, link: String?, title: String) {
        viewModelScope.launch {
            val r = c.parcels.add(number, carrierId, link, title)
            val id = when (r) {
                is ParcelAdd.Added -> r.id
                is ParcelAdd.Already -> r.id
            }
            _ops.update { it.copy(showAdd = false, addText = "", openId = id) }
            if (r is ParcelAdd.Added) refresh(id)
        }
    }

    fun refresh(id: Long) {
        if (id in _ops.value.refreshing) return
        viewModelScope.launch {
            _ops.update { it.copy(refreshing = it.refreshing + id, refreshFailed = null) }
            val ok = runLogged("Spedizione non aggiornata") { c.parcels.refresh(id) }.getOrDefault(false)
            // Con lo stato non leggibile il dettaglio lo dice già nella sua nota: niente «non riuscito» in più. Si
            // decide qui, sulla riga appena riletta, e non nel pannello, dove la riga aggiornata poteva arrivare dopo
            // (revisore, capitolo 3 del consolidamento).
            val failed = !ok && c.parcels.parcels.first().firstOrNull { it.id == id }?.unreadable != true
            _ops.update { it.copy(refreshing = it.refreshing - id, refreshFailed = if (failed) id else null) }
        }
    }

    fun setCarrier(id: Long, carrierId: String) {
        viewModelScope.launch {
            c.parcels.setCarrier(id, carrierId)
            refresh(id)
        }
    }

    fun rename(id: Long, title: String) { viewModelScope.launch { c.parcels.rename(id, title) } }

    fun delete(id: Long) {
        _ops.update { it.copy(openId = null) }
        viewModelScope.launch { c.parcels.delete(id) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { ParcelViewModel((this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DaybriefingApp).container) }
        }
    }
}
