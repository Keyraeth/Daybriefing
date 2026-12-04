package it.daybriefing.app.data.notes

import androidx.room.withTransaction
import it.daybriefing.app.data.db.AppDatabase
import it.daybriefing.app.data.db.NoteCategoryEntity
import it.daybriefing.app.data.db.NoteEntity
import it.daybriefing.app.data.db.NoteFolderEntity
import it.daybriefing.app.data.theme.ThemeFont
import it.daybriefing.app.model.enumOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Motivo disegnato dietro il testo e il disegno. */
enum class NoteBackground { NONE, LINES, GRID, DOTS }

data class Note(
    val id: Long = 0,
    val title: String = "",
    val description: String = "",
    val html: String = "",
    val plain: String = "",
    val drawing: Drawing = Drawing(),
    val folderId: Long? = null,
    val categoryId: Long? = null,
    val tags: List<String> = emptyList(),
    val color: Int = 0,
    val background: NoteBackground = NoteBackground.NONE,
    val pinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** Lista di controllo (caselle da spuntare). */
    val checklist: List<CheckItem> = emptyList(),
    /** Promemoria (millisecondi), null = nessuno. */
    val remindAt: Long? = null,
    /** Note vocali registrate sul telefono. */
    val audio: List<VoiceClip> = emptyList(),
    /** Carattere di tutta la nota ([ThemeFont.SYSTEM] = quello dell'app). */
    val font: ThemeFont = ThemeFont.SYSTEM,
) {
    val isEmpty: Boolean get() = title.isBlank() && description.isBlank() && plain.isBlank() && drawing.isEmpty && checklist.isEmpty() && audio.isEmpty()

    /** Testo della lista di controllo, per la ricerca. */
    val checklistText: String get() = checklist.joinToString("\n") { it.text }

    /** Contiene il testo cercato (titolo, descrizione, testo, lista o tag). */
    fun matches(q: String): Boolean {
        if (q.isBlank()) return true
        val s = q.trim().removePrefix("#")
        return title.contains(s, true) || description.contains(s, true) || plain.contains(s, true) ||
            checklist.any { it.text.contains(s, true) } || tags.any { it.contains(s, true) }
    }
}

/** Una casella della lista di controllo. */
@Serializable
data class CheckItem(val text: String, val done: Boolean = false)

/** Una nota vocale: il file (nella cartella privata dell'app) e quanto dura. */
@Serializable
data class VoiceClip(val file: String, val durationMs: Long, val createdAt: Long = System.currentTimeMillis())

data class NoteFolder(val id: Long, val name: String, val color: Int = 0)
data class NoteCategory(val id: Long, val name: String, val color: Int)

/** Un tratto di penna (coordinate in dp). */
@Serializable
data class Stroke(
    val color: Int,
    val width: Float,
    val highlighter: Boolean = false,
    /** x0, y0, x1, y1, ... */
    val points: List<Float>,
)

/** Una riga di testo messa dove si vuole sopra il disegno. */
@Serializable
data class CanvasText(val x: Float, val y: Float, val text: String, val color: Int, val size: Float = 18f)

/** Colore del foglio da disegno predefinito: bianco (0xFFFFFFFF). */
const val PAPER_WHITE: Int = -1

/** Foglio "lavagna" (0xFF263238), uno dei fogli da scegliere. */
const val PAPER_SLATE: Int = 0xFF263238.toInt()

@Serializable
data class Drawing(
    val strokes: List<Stroke> = emptyList(),
    val texts: List<CanvasText> = emptyList(),
    /** Colore del foglio (ARGB). */
    @SerialName("paper") val paper: Int = PAPER_WHITE,
) {
    /** Nessun tratto né testo (il colore del foglio da solo non conta). */
    val isEmpty: Boolean get() = strokes.isEmpty() && texts.isEmpty()
}

/** Testo semplice → HTML dell'editor: un paragrafo per riga, caratteri speciali protetti. */
fun plainToHtml(text: String): String = text.lines().joinToString("") { line ->
    val safe = line.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    "<p>${safe.ifEmpty { "<br>" }}</p>"
}

/** Link interni tra note: "note://123". */
object NoteLinks {
    const val SCHEME = "note://"
    fun of(id: Long) = "$SCHEME$id"
    fun idOf(url: String?): Long? = url?.takeIf { it.startsWith(SCHEME) }?.removePrefix(SCHEME)?.toLongOrNull()

    private val SCHEMED = Regex("""^(https?://|mailto:|tel:)\S+$""", RegexOption.IGNORE_CASE)
    private val BARE = Regex("""^[\p{L}\d-]+(\.[\p{L}\d-]+)+(:\d+)?([/?#]\S*)?$""")

    /**
     * Indirizzo scritto dall'utente per un link nella nota: "www.sito.it" diventa "https://www.sito.it";
     * null se non sembra un indirizzo (spazi, senza punto...).
     */
    fun web(input: String): String? {
        val s = input.trim()
        return when {
            SCHEMED.matches(s) -> s
            BARE.matches(s) -> "https://$s"
            else -> null
        }
    }
}

/** [audioDir]: cartella privata dove stanno le note vocali (si cancellano con la nota). */
class NotesRepository(private val db: AppDatabase, val audioDir: File? = null) {
    private val dao = db.notes()
    // encodeDefaults: il colore del foglio si scrive sempre, anche bianco.
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val checklistSerializer = ListSerializer(CheckItem.serializer())
    private val audioSerializer = ListSerializer(VoiceClip.serializer())

    // Decodificare i disegni (JSON) di tutte le note: lavoro da fare fuori dal thread dell'interfaccia.
    val notes: Flow<List<Note>> = dao.observeNotes().map { list -> list.map { it.toModel() } }.flowOn(Dispatchers.Default)
    val folders: Flow<List<NoteFolder>> = dao.observeFolders().map { list -> list.map { NoteFolder(it.id, it.name, it.color) } }
    val categories: Flow<List<NoteCategory>> = dao.observeCategories().map { list -> list.map { NoteCategory(it.id, it.name, it.color) } }

    /*
     * Ripristini delle Note fatti con l'app aperta (revisione, punto 48). Un editor aperto durante un ripristino aveva in
     * memoria la nota di prima e, uscendo, la riscriveva sopra quella ripristinata con lo stesso numero (e riprogrammava
     * il suo promemoria anche se il backup non aveva quella nota). [restoredInDb] cambia dentro la transazione del
     * ripristino: da lì i salvataggi degli editor aperti prima non valgono ([unlessRestoredSince]). [restores] cambia
     * a transazione chiusa: l'elenco ([notesSinceRestore]) e gli editor ripartono dalle note ripristinate.
     */
    private val restoredInDb = AtomicInteger()
    private val restores = MutableStateFlow(0)

    /** Dentro la transazione del ripristino delle Note, alla fine. */
    fun markRestored() { restoredInDb.incrementAndGet() }

    /** Ripristino delle Note finito (transazione chiusa). */
    fun publishRestored() { restores.update { maxOf(it, restoredInDb.get()) } }

    /**
     * Le note con il numero dell'ultimo ripristino: l'elenco si rilegge dopo ogni ripristino, così il numero va sempre
     * con le note che lo seguono (mai le note di prima con il numero nuovo).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val notesSinceRestore: Flow<Pair<Int, List<Note>>> = restores.flatMapLatest { r -> notes.map { r to it } }

    /**
     * Fa [block] (salvataggio o eliminazione dall'editor) solo se non c'è stato un ripristino delle Note dopo [since]
     * (il numero con cui l'editor si è aperto); altrimenti null. Nella stessa transazione: un ripristino non può
     * mettersi in mezzo tra il controllo e la scrittura.
     */
    suspend fun <T> unlessRestoredSince(since: Int, block: suspend () -> T): T? = db.withTransaction {
        if (restoredInDb.get() != since) null else block()
    }

    suspend fun get(id: Long): Note? = dao.note(id)?.toModel()

    /** Nuova nota vuota (si apre subito nell'editor); restituisce l'id. */
    suspend fun create(folderId: Long?, categoryId: Long?): Long = dao.insert(NoteEntity(folderId = folderId, categoryId = categoryId))

    /** Nuova nota con un testo già scritto (es. condiviso da un'altra app); restituisce l'id. */
    suspend fun createWithText(title: String, text: String): Long =
        dao.insert(NoteEntity(title = title, html = plainToHtml(text), plain = text))

    /**
     * Uscendo dall'editor la nota si salva sempre: se niente è cambiato tiene la sua ora di modifica (prima prendeva
     * l'ora attuale e saliva in cima a «Modificate di recente» anche solo aprendola). Lettura e scrittura insieme.
     */
    suspend fun save(n: Note) = db.withTransaction {
        val entity =
            NoteEntity(
                id = n.id,
                title = n.title,
                description = n.description,
                html = n.html,
                plain = n.plain,
                // Un foglio colorato senza tratti si salva lo stesso (per non perdere il colore scelto).
                drawing = if (n.drawing.isEmpty && n.drawing.paper == PAPER_WHITE) "" else json.encodeToString(Drawing.serializer(), n.drawing),
                folderId = n.folderId,
                categoryId = n.categoryId,
                tags = n.tags.map { it.trim().removePrefix("#") }.filter { it.isNotEmpty() }.distinct().joinToString(","),
                color = n.color,
                background = n.background.name,
                pinned = n.pinned,
                createdAt = n.createdAt,
                updatedAt = System.currentTimeMillis(),
                checklist = if (n.checklist.isEmpty()) "" else json.encodeToString(checklistSerializer, n.checklist),
                remindAt = n.remindAt,
                audio = if (n.audio.isEmpty()) "" else json.encodeToString(audioSerializer, n.audio),
                font = if (n.font == ThemeFont.SYSTEM) "" else n.font.name,
            )
        dao.update(withUpdatedAt(dao.note(n.id), entity))
    }

    /**
     * Salva la nota lasciando il promemoria com'è nel database. Per l'editor con un promemoria già passato: se è già
     * suonato (tolto dalla nota) non torna, e se sta per suonare (sveglia non esatta, fino a 10 minuti dopo) resta.
     * Lettura e scrittura insieme, così il promemoria che suona proprio adesso non viene rimesso.
     */
    suspend fun saveKeepingReminder(n: Note) = db.withTransaction {
        val current = dao.note(n.id) ?: return@withTransaction
        save(n.copy(remindAt = current.remindAt))
    }

    /** Note con un promemoria (per riprogrammarli). */
    suspend fun withReminder(): List<Note> = dao.withReminder().map { it.toModel() }

    /**
     * Promemoria suonato (o passato): si toglie dalla nota. Vero solo per chi lo toglie davvero: se l'avviso arriva
     * insieme dalla sveglia e dall'avvio dell'app, uno solo dei due mostra la notifica.
     */
    suspend fun clearReminder(id: Long, at: Long): Boolean = dao.clearReminder(id, at) > 0

    /** File di una nota vocale. */
    fun audioFile(name: String): File? = audioDir?.let { File(it, name) }

    /** Nota vocale tolta dalla nota: si cancella anche il file. */
    fun deleteAudioFile(name: String) { audioFile(name)?.delete() }

    suspend fun setPinned(id: Long, pinned: Boolean) {
        val n = dao.note(id) ?: return
        dao.update(n.copy(pinned = pinned))
    }

    /** Eliminando la nota si cancellano anche le sue note vocali. */
    suspend fun delete(id: Long) {
        dao.note(id)?.toModel()?.audio?.forEach { deleteAudioFile(it.file) }
        dao.delete(id)
    }
    suspend fun move(id: Long, folderId: Long?) = dao.moveToFolder(id, folderId)

    suspend fun saveFolder(f: NoteFolder): Long =
        if (f.id == 0L) dao.insertFolder(NoteFolderEntity(name = f.name.trim(), color = f.color))
        else { dao.updateFolder(NoteFolderEntity(f.id, f.name.trim(), f.color)); f.id }

    suspend fun deleteFolder(id: Long) { dao.clearFolder(id); dao.deleteFolder(id) }

    suspend fun saveCategory(c: NoteCategory): Long =
        if (c.id == 0L) dao.insertCategory(NoteCategoryEntity(name = c.name.trim(), color = c.color))
        else { dao.updateCategory(NoteCategoryEntity(c.id, c.name.trim(), c.color)); c.id }

    suspend fun deleteCategory(id: Long) { dao.clearCategory(id); dao.deleteCategory(id) }

    private fun NoteEntity.toModel() = Note(
        id = id,
        title = title,
        description = description,
        html = html,
        plain = plain,
        drawing = if (drawing.isBlank()) Drawing() else runCatching { json.decodeFromString(Drawing.serializer(), drawing) }.getOrDefault(Drawing()),
        folderId = folderId,
        categoryId = categoryId,
        tags = tags.split(',').map { it.trim() }.filter { it.isNotEmpty() },
        color = color,
        background = enumOrNull<NoteBackground>(background) ?: NoteBackground.NONE,
        pinned = pinned,
        createdAt = createdAt,
        updatedAt = updatedAt,
        checklist = if (checklist.isBlank()) emptyList() else runCatching { json.decodeFromString(checklistSerializer, checklist) }.getOrDefault(emptyList()),
        remindAt = remindAt,
        audio = if (audio.isBlank()) emptyList() else runCatching { json.decodeFromString(audioSerializer, audio) }.getOrDefault(emptyList()),
        font = enumOrNull<ThemeFont>(font) ?: ThemeFont.SYSTEM,
    )

    companion object {
        private val audioJson = Json { ignoreUnknownKeys = true }
        private val clipsSerializer = ListSerializer(VoiceClip.serializer())

        /**
         * Nomi dei file delle note vocali citati dalle note ([columns]: la colonna `audio` di ognuna). null se una nota
         * non si legge: allora non si sa quali file servono e non se ne deve scartare nessuno (backup, ripristino).
         */
        fun audioNames(columns: List<String>): Set<String>? {
            val out = mutableSetOf<String>()
            for (column in columns) {
                if (column.isBlank()) continue
                val clips = runCatching { audioJson.decodeFromString(clipsSerializer, column) }.getOrNull() ?: return null
                clips.mapTo(out) { File(it.file).name }
            }
            return out
        }

        /**
         * La nota da scrivere ([new], con l'ora attuale) tiene l'ora di modifica di quella salvata ([old]) se niente
         * è cambiato (scelta dell'utente del 21/11/2026): aprire e chiudere una nota non la porta in cima.
         */
        fun withUpdatedAt(old: NoteEntity?, new: NoteEntity): NoteEntity =
            if (old != null && old.copy(updatedAt = 0) == new.copy(updatedAt = 0)) new.copy(updatedAt = old.updatedAt) else new
    }
}
