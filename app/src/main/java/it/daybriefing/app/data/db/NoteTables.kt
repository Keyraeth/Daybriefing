package it.daybriefing.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Una nota: titolo, descrizione, testo formattato (HTML), disegno (JSON), cartella, categoria, tag e aspetto. */
@Entity(tableName = "notes", indices = [Index("folderId"), Index("categoryId")])
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String = "",
    val description: String = "",
    /** Testo formattato (grassetto, colori, elenchi, collegamenti ad altre note). */
    val html: String = "",
    /** Solo testo, per la ricerca e l'anteprima. */
    val plain: String = "",
    /** Disegno a mano libera e righe di testo posizionate (JSON), vuoto se non c'è. */
    val drawing: String = "",
    val folderId: Long? = null,
    val categoryId: Long? = null,
    /** Tag separati da virgola, senza "#". */
    val tags: String = "",
    /** Colore dello sfondo (ARGB), 0 = quello del tema. */
    val color: Int = 0,
    /** Motivo dello sfondo: NONE, LINES, GRID, DOTS. */
    val background: String = "NONE",
    val pinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** Lista di controllo (JSON: testo e spuntata), vuoto se non c'è. */
    @ColumnInfo(defaultValue = "") val checklist: String = "",
    /** Promemoria (millisecondi), null = nessuno. */
    val remindAt: Long? = null,
    /** Note vocali (JSON: file nella cartella dell'app e durata), vuoto se non ce ne sono. */
    @ColumnInfo(defaultValue = "") val audio: String = "",
    /** Carattere di tutta la nota (nome di ThemeFont); vuoto = quello dell'app. */
    @ColumnInfo(defaultValue = "") val font: String = "",
)

@Entity(tableName = "note_folders")
data class NoteFolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val color: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "note_categories")
data class NoteCategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val color: Int,
)

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes")
    fun observeNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes")
    suspend fun notes(): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun note(id: Long): NoteEntity?

    /** Note con un promemoria (per riprogrammarli dopo un riavvio o un ripristino). */
    @Query("SELECT * FROM notes WHERE remindAt IS NOT NULL")
    suspend fun withReminder(): List<NoteEntity>

    /** Toglie il promemoria solo se è ancora quello delle [at]: restituisce quante note ha cambiato (0 o 1). */
    @Query("UPDATE notes SET remindAt = NULL WHERE id = :id AND remindAt = :at")
    suspend fun clearReminder(id: Long, at: Long): Int

    @Insert
    suspend fun insert(n: NoteEntity): Long

    @Update
    suspend fun update(n: NoteEntity)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun delete(id: Long)

    // Spostare in una cartella non conta come modifica (scelta dell'utente del 21/11/2026): prima cambiava anche
    // `updatedAt` e la nota saliva in cima all'elenco, fuori dalla parte visibile.
    @Query("UPDATE notes SET folderId = :folderId WHERE id = :id")
    suspend fun moveToFolder(id: Long, folderId: Long?)

    @Query("SELECT * FROM note_folders ORDER BY name COLLATE NOCASE")
    fun observeFolders(): Flow<List<NoteFolderEntity>>

    @Query("SELECT * FROM note_folders")
    suspend fun folders(): List<NoteFolderEntity>

    @Insert
    suspend fun insertFolder(f: NoteFolderEntity): Long

    @Update
    suspend fun updateFolder(f: NoteFolderEntity)

    @Query("DELETE FROM note_folders WHERE id = :id")
    suspend fun deleteFolder(id: Long)

    /** Eliminando una cartella le note non si perdono: restano senza cartella. */
    @Query("UPDATE notes SET folderId = NULL WHERE folderId = :id")
    suspend fun clearFolder(id: Long)

    @Query("SELECT * FROM note_categories ORDER BY name COLLATE NOCASE")
    fun observeCategories(): Flow<List<NoteCategoryEntity>>

    @Query("SELECT * FROM note_categories")
    suspend fun categories(): List<NoteCategoryEntity>

    @Insert
    suspend fun insertCategory(c: NoteCategoryEntity): Long

    @Update
    suspend fun updateCategory(c: NoteCategoryEntity)

    @Query("DELETE FROM note_categories WHERE id = :id")
    suspend fun deleteCategory(id: Long)

    @Query("UPDATE notes SET categoryId = NULL WHERE categoryId = :id")
    suspend fun clearCategory(id: Long)
}
