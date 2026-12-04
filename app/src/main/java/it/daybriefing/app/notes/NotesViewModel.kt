package it.daybriefing.app.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import it.daybriefing.app.AppContainer
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.data.notes.Note
import it.daybriefing.app.data.notes.NoteCategory
import it.daybriefing.app.data.notes.NoteFolder
import it.daybriefing.app.notifications.NoteReminders
import it.daybriefing.app.widget.pinnedNote
import it.daybriefing.app.widget.WidgetUpdates
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import it.daybriefing.app.ui.stateWhileSubscribed

enum class NoteSort { UPDATED, CREATED, TITLE }
enum class NoteView { LIST, GRID, FOLDERS }

data class NotesUiState(
    val notes: List<Note> = emptyList(),
    val folders: List<NoteFolder> = emptyList(),
    val categories: List<NoteCategory> = emptyList(),
    val loaded: Boolean = false,
    /** Ripristini delle Note fatti con l'app aperta: l'editor riparte dalla nota ripristinata (revisione, punto 48). */
    val restores: Int = 0,
) {
    /** Tutti i tag usati, dal più frequente. */
    val tags: List<String> get() = notes.flatMap { it.tags }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    fun note(id: Long?) = id?.let { i -> notes.firstOrNull { it.id == i } }
    fun folder(id: Long?) = id?.let { i -> folders.firstOrNull { it.id == i } }
    fun category(id: Long?) = id?.let { i -> categories.firstOrNull { it.id == i } }
}

class NotesViewModel(private val c: AppContainer) : ViewModel() {

    val state: StateFlow<NotesUiState> = combine(c.notes.notesSinceRestore, c.notes.folders, c.notes.categories) { (r, n), f, cat ->
        NotesUiState(n, f, cat, loaded = true, restores = r)
    }.stateWhileSubscribed(viewModelScope, NotesUiState())

    init {
        // Widget «Nota fissata» aggiornato subito quando la nota che mostra cambia (testo, o un'altra nota fissata):
        // prima restava indietro fino a 30 minuti (collaudo giro 10, test 22.5; scelta dell'utente del 20/11/2026). Il
        // primo valore è la nota di adesso, già sul widget. [WidgetUpdates] raccoglie le lettere scritte di fila in un
        // solo aggiornamento, nell'ambito dell'app: uscire subito dall'app non lo perde (revisione, punto 69).
        viewModelScope.launch {
            c.notes.notes
                .map { pinnedNote(it) }
                .distinctUntilChanged()
                .drop(1)
                .collect { WidgetUpdates.request(c.appContext) }
        }
    }

    /** Crea una nota vuota e la apre. */
    fun create(folderId: Long?, categoryId: Long?, open: (Long) -> Unit) {
        viewModelScope.launch { open(c.notes.create(folderId, categoryId)) }
    }

    fun createWithText(title: String, text: String, open: (Long) -> Unit) {
        viewModelScope.launch { open(c.notes.createWithText(title, text)) }
    }

    /*
     * Salvataggi ed eliminazioni dell'editor portano [NotesUiState.restores] di quando l'editor si è aperto ([since]):
     * dopo un ripristino delle Note non valgono più, perché la nota in memoria è quella di prima (revisione, punto 48).
     */

    fun save(n: Note, since: Int) {
        viewModelScope.launch { persist(n, since) }
    }

    /** All'uscita dall'editor: una nota rimasta vuota non si tiene. */
    fun close(n: Note, since: Int) {
        viewModelScope.launch {
            if (n.isEmpty) dropEmpty(n.id, since)
            else persist(n, since)
        }
    }

    /**
     * L'editor è uscito di scena senza «indietro» (cambio di scheda, altra nota aperta da fuori): come [close]. Una nota
     * vuota però resta se l'editor tornerà: schermata ricreata ([comingBack]) o app appena bloccata, che dopo lo
     * sblocco riapre la nota com'era.
     */
    fun leave(n: Note, comingBack: Boolean, since: Int) {
        val drop = n.isEmpty && !comingBack && !c.lockSession.locked.value
        if (drop) dropped += n.id
        viewModelScope.launch {
            if (drop) dropEmpty(n.id, since)
            else persist(n, since)
        }
    }

    private suspend fun dropEmpty(id: Long, since: Int) {
        if (c.notes.unlessRestoredSince(since) { c.notes.delete(id) } != null) NoteReminders.cancel(c.appContext, id)
    }

    /** Note vuote tolte da [leave]: con «Schede in alto» la scheda Note può riaprirle, e allora si torna subito all'elenco. */
    private val dropped = mutableSetOf<Long>()
    fun wasDropped(id: Long) = id in dropped

    /**
     * L'editor tiene in memoria l'ora del promemoria anche dopo che è suonato (e tolto dalla nota). Un promemoria già
     * passato non si riscrive e la sua sveglia non si tocca: prima tornava nella nota e suonava una seconda volta al
     * riavvio, oppure la sveglia non ancora arrivata (fino a 10 minuti dopo l'ora) veniva cancellata.
     */
    private suspend fun persist(n: Note, since: Int) {
        val at = n.remindAt
        if (at != null && at <= System.currentTimeMillis()) {
            c.notes.unlessRestoredSince(since) { c.notes.saveKeepingReminder(n) }
        } else {
            if (c.notes.unlessRestoredSince(since) { c.notes.save(n) } != null) NoteReminders.sync(c.appContext, n)
        }
    }

    /*
     * [since] anche per eliminare, fissare e spostare dall'elenco (revisione, punto 57): un'azione partita sulla nota di
     * prima mentre un ripristino delle Note è in corso aspettava la fine del ripristino e poi toccava la nota ripristinata
     * con lo stesso numero. Come «Elimina» nell'editor di prima, dopo un ripristino non fa niente.
     */

    fun delete(id: Long, since: Int) {
        viewModelScope.launch {
            if (c.notes.unlessRestoredSince(since) { c.notes.delete(id) } != null) NoteReminders.cancel(c.appContext, id)
        }
    }

    /** Nuovo file per una nota vocale (nella cartella privata dell'app). */
    fun newAudioFile(): java.io.File? = c.notes.audioDir?.let { dir ->
        dir.mkdirs()
        java.io.File(dir, "voice-" + java.util.UUID.randomUUID().toString().take(12) + ".m4a")
    }

    fun audioFile(name: String): java.io.File? = c.notes.audioFile(name)
    fun deleteAudio(name: String) = c.notes.deleteAudioFile(name)
    fun setPinned(id: Long, pinned: Boolean, since: Int) {
        viewModelScope.launch { c.notes.unlessRestoredSince(since) { c.notes.setPinned(id, pinned) } }
    }
    fun move(id: Long, folderId: Long?, since: Int) {
        viewModelScope.launch { c.notes.unlessRestoredSince(since) { c.notes.move(id, folderId) } }
    }

    fun saveFolder(f: NoteFolder) { viewModelScope.launch { c.notes.saveFolder(f) } }
    fun deleteFolder(id: Long) { viewModelScope.launch { c.notes.deleteFolder(id) } }
    fun saveCategory(cat: NoteCategory, then: (Long) -> Unit = {}) { viewModelScope.launch { then(c.notes.saveCategory(cat)) } }
    fun deleteCategory(id: Long) { viewModelScope.launch { c.notes.deleteCategory(id) } }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DaybriefingApp
                NotesViewModel(app.container)
            }
        }
    }
}
