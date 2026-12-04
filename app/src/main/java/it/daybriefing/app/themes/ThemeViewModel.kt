package it.daybriefing.app.themes

import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.NonCancellable
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.ui.Outcome
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import it.daybriefing.app.AppContainer
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.R
import it.daybriefing.app.data.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ThemeViewModel(private val c: AppContainer) : ViewModel() {
    val state = c.themes.state
    fun select(t: AppTheme) { viewModelScope.launch { c.themes.select(t) } }
    fun save(t: AppTheme, andSelect: Boolean) { viewModelScope.launch { val saved = c.themes.save(t); if (andSelect) c.themes.select(saved) } }
    fun deleteOrReset(id: String) { viewModelScope.launch { c.themes.deleteOrReset(id) } }

    private val _outcomes = Channel<Outcome>(Channel.BUFFERED)
    /**
     * Esiti di [export] e [import], per la striscia in basso (fino al 24/11/2026 Toast mostrati da qui con il `Context`
     * della schermata). Arrivano anche se le Impostazioni erano uscite di scena (blocco dell'app nel selettore).
     */
    val outcomes: Flow<Outcome> = _outcomes.receiveAsFlow()

    /**
     * Esporta i temi [ids] rileggendoli da quelli salvati: dopo che Android ha chiuso l'app mentre si sceglieva il file,
     * lo stato della schermata può non essere ancora letto (revisione, parte 3 punto 56). Cominciata, la scrittura va
     * fino in fondo (come resoconti e backup).
     */
    fun export(uri: Uri, ids: List<String>) {
        viewModelScope.launch {
            val ok = withContext(NonCancellable) {
                runLogged("Temi non esportati") {
                    val all = c.themes.state.first().all
                    val themes = ids.mapNotNull { id -> all.firstOrNull { it.id == id } }
                    withContext(Dispatchers.IO) {
                        c.appContext.contentResolver.openOutputStream(uri, "wt")?.use { it.write(c.themes.export(themes).toByteArray()) } ?: error("cannot write")
                    }
                }.isSuccess
            }
            _outcomes.send(Outcome(if (ok) R.string.themes_exported else R.string.themes_io_failed))
        }
    }

    fun import(uri: Uri) {
        viewModelScope.launch {
            val r = withContext(NonCancellable) {
                runLogged("Temi non importati") {
                    val text = withContext(Dispatchers.IO) { c.appContext.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } } ?: error("cannot read")
                    c.themes.import(text)
                }
            }
            _outcomes.send(r.fold({ n -> Outcome(R.plurals.themes_imported, listOf(n), quantity = n) }, { Outcome(R.string.themes_io_failed) }))
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { ThemeViewModel((this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DaybriefingApp).container) }
        }
    }
}
