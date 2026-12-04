package it.daybriefing.app.news

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.AppContainer
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.ui.stateWhileSubscribed
import it.daybriefing.app.data.settings.NewsPreview
import it.daybriefing.app.data.settings.ReadMode
import it.daybriefing.app.data.news.HistoryArticle
import it.daybriefing.app.data.news.SavedArticle
import it.daybriefing.app.model.NewsItem
import it.daybriefing.app.model.NewsSource
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers

/** Un sito con quante notizie ha e se è nascosto. */
data class NewsSite(val name: String, val count: Int, val hidden: Boolean)

/** Genere / sottogenere di una fonte seguita (le pagine RSS stanno in "Pagine seguite"). */
data class SourceGenre(val genre: String, val sub: String)

data class NewsTabState(
    val items: List<NewsItem> = emptyList(),
    val sources: List<NewsSource> = emptyList(),
    val sites: List<NewsSite> = emptyList(),
    val hidden: Set<String> = emptySet(),
    val loaded: Boolean = false,
    /** Articoli salvati per dopo. */
    val saved: List<SavedArticle> = emptyList(),
    /** Notizie aperte, dalla più recente. */
    val history: List<HistoryArticle> = emptyList(),
)

class NewsTabViewModel(private val c: AppContainer) : ViewModel() {
    private val sitesInfo = combine(c.news.hiddenSites, c.news.knownSites) { h, k -> h to k }

    val state: StateFlow<NewsTabState> = combine(c.news.all, c.news.raw, c.news.sources, sitesInfo, c.news.saved) { all, raw, sources, (hidden, known), saved ->
        // Siti con articoli adesso + siti visti di recente (anche senza articoli) + siti spenti: nessuno sparisce.
        val counts = raw.groupingBy { it.site }.eachCount()
        val sites = (counts.keys + known.keys + hidden)
            .map { name -> NewsSite(name, counts[name] ?: 0, name in hidden) }
            .sortedWith(compareByDescending<NewsSite> { it.count }.thenBy { it.name.lowercase() })
        // Solo per data (scelta dell'utente del 17/11/2026): una notizia aperta resta al suo posto, senza «NUOVO».
        // In 'Oggi' invece restano prima le nuove.
        NewsTabState(all.sortedByDescending { it.published }, sources, sites, hidden, loaded = true, saved = saved)
    }.combine(c.news.history) { st, history -> st.copy(history = history) }
        .flowOn(Dispatchers.Default).stateWhileSubscribed(viewModelScope, NewsTabState())

    fun clearHistory() { viewModelScope.launch { c.news.clearHistory() } }

    /** Come si vedono e si aprono le notizie (le stesse di Impostazioni › Lettura delle notizie). */
    val reading = c.settings.reading
    fun setReadMode(m: ReadMode) { viewModelScope.launch { c.settings.setReadMode(m) } }
    fun setReaderImages(on: Boolean) { viewModelScope.launch { c.settings.setReaderImages(on) } }
    fun setNewsPreview(p: NewsPreview) { viewModelScope.launch { c.settings.setNewsPreview(p) } }

    /** Parole da nascondere (richiesta dell'utente del 23/11/2026) e quante notizie nascondono adesso. */
    val mutedWords = c.news.mutedWords
    val mutedCount = c.news.mutedCount
    fun addMutedWord(word: String) { viewModelScope.launch { c.news.addMutedWord(word) } }
    fun removeMutedWord(word: String) { viewModelScope.launch { c.news.removeMutedWord(word) } }

    init {
        // I siti degli articoli già presenti (anche prima di questa novità) si ricordano subito.
        viewModelScope.launch { runLogged("Siti delle notizie non ricordati") { c.news.rememberSites(c.news.raw.first().map { it.site }.toSet()) } }
    }

    fun unsave(link: String) { viewModelScope.launch { c.news.unsave(link) } }

    fun markRead(item: NewsItem) { viewModelScope.launch { c.news.markRead(item.id) } }
    fun markRead(items: List<NewsItem>) { viewModelScope.launch { c.news.markRead(items.filter { it.isNew }.map { it.id }) } }
    fun setHidden(sites: Set<String>) { viewModelScope.launch { c.news.setHiddenSites(sites) } }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { NewsTabViewModel((this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DaybriefingApp).container) }
        }
    }
}
