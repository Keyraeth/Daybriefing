package it.daybriefing.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Una fonte seguita: una pagina (feed RSS/Atom) o un topic (ricerca su Google News). */
@Entity(tableName = "news_sources")
data class NewsSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** "PAGE" oppure "TOPIC". */
    val type: String,
    val title: String,
    /** Indirizzo del feed da scaricare. */
    val feedUrl: String,
    /** Per i topic: le parole cercate. */
    val query: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val lastFetchedAt: Long? = null,
    val lastError: String? = null,
)

@Entity(
    tableName = "news_items",
    // (read, publishedAt): l'elenco "prima i nuovi, poi per data" si legge già ordinato.
    indices = [Index(value = ["sourceId", "guid"], unique = true), Index("publishedAt"), Index(value = ["read", "publishedAt"])],
)
data class NewsItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    val guid: String,
    val title: String,
    val link: String,
    /** Testata (per i topic di Google News: "Il Post", "ANSA"...). */
    val publisher: String? = null,
    val publishedAt: Long,
    val read: Boolean = false,
    val fetchedAt: Long = System.currentTimeMillis(),
    /** Immagine di anteprima: null = non ancora cercata, "" = cercata e non trovata. */
    val imageUrl: String? = null,
    /** Ignorata con una passata: non si mostra più (la riga resta, così agli aggiornamenti non torna come nuova). */
    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
    /**
     * Testo della notizia nel feed (`FeedItem.text`, al massimo 2000 caratteri), solo per le parole da nascondere: gli
     * elenchi non lo leggono ([NewsDao.observeRecent]). Vuoto per le notizie scaricate prima della v32.
     */
    @ColumnInfo(defaultValue = "") val summary: String = "",
    /** Contiene una delle parole da nascondere (`NewsMute`): non si mostra finché la parola resta nell'elenco. */
    @ColumnInfo(defaultValue = "0") val muted: Boolean = false,
)

/** Quello che serve per ricalcolare le parole da nascondere su una notizia già salvata. */
data class NewsMuteRow(val id: Long, val title: String, val summary: String, val muted: Boolean)

/**
 * Articolo salvato per dopo: non si cancella mai da solo (solo togliendolo a mano). [content] è il testo estratto
 * (JSON della modalità lettura) per leggerlo senza internet; vuoto se non si è riusciti a scaricarlo.
 * [sources] = le fonti da cui arrivava, come in [NewsHistoryEntity], per i filtri di categoria.
 */
@Entity(tableName = "saved_articles", indices = [Index("savedAt")])
data class SavedArticleEntity(
    @PrimaryKey val link: String,
    val title: String,
    val source: String,
    val publisher: String? = null,
    val publishedAt: Long,
    val savedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "") val content: String = "",
    @ColumnInfo(defaultValue = "") val sources: String = "",
)

/**
 * Storico: le notizie che l'utente ha aperto (non quelle solo segnate come lette), dalla più recente.
 * Resta anche quando le notizie vecchie si cancellano. [sources] = le fonti da cui arrivava (una per riga,
 * "TIPO\tindirizzo del feed\tricerca\tnome"), per filtrarlo per categoria anche dopo aver smesso di seguirle.
 */
@Entity(tableName = "news_history", indices = [Index("openedAt")])
data class NewsHistoryEntity(
    @PrimaryKey val link: String,
    val title: String,
    val source: String,
    val publisher: String? = null,
    val publishedAt: Long,
    val openedAt: Long = System.currentTimeMillis(),
    val sources: String = "",
)

@Dao
interface NewsDao {
    @Query("SELECT * FROM news_history ORDER BY openedAt DESC")
    fun observeHistory(): Flow<List<NewsHistoryEntity>>

    @Query("SELECT * FROM news_history")
    suspend fun history(): List<NewsHistoryEntity>

    @Query("SELECT * FROM news_history WHERE link = :link")
    suspend fun historyOne(link: String): NewsHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putHistory(e: NewsHistoryEntity)

    @Query("DELETE FROM news_history")
    suspend fun clearHistory()

    @Query("SELECT * FROM saved_articles ORDER BY savedAt DESC")
    fun observeSaved(): Flow<List<SavedArticleEntity>>

    @Query("SELECT * FROM saved_articles")
    suspend fun saved(): List<SavedArticleEntity>

    @Query("SELECT * FROM saved_articles WHERE link = :link")
    suspend fun savedOne(link: String): SavedArticleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSaved(a: SavedArticleEntity)

    @Query("UPDATE saved_articles SET content = :content WHERE link = :link")
    suspend fun setSavedContent(link: String, content: String)

    @Query("DELETE FROM saved_articles WHERE link = :link")
    suspend fun deleteSaved(link: String)

    @Query("SELECT * FROM news_sources ORDER BY createdAt")
    fun observeSources(): Flow<List<NewsSourceEntity>>

    @Query("SELECT * FROM news_sources")
    suspend fun sources(): List<NewsSourceEntity>

    @Insert
    suspend fun insertSource(s: NewsSourceEntity): Long

    @Update
    suspend fun updateSource(s: NewsSourceEntity)

    @Query("DELETE FROM news_sources WHERE id = :id")
    suspend fun deleteSource(id: Long)

    @Query("DELETE FROM news_items WHERE sourceId = :sourceId")
    suspend fun deleteItemsOf(sourceId: Long)

    @Query("SELECT COUNT(*) FROM news_items WHERE sourceId = :sourceId")
    suspend fun countItems(sourceId: Long): Int

    /**
     * Articoli recenti: prima i non letti, poi per data. Senza il testo del feed (`summary` vuoto): serve solo alle
     * parole da nascondere e con 1000 notizie peserebbe in memoria a ogni cambiamento.
     */
    @Query(
        "SELECT id, sourceId, guid, title, link, publisher, publishedAt, read, fetchedAt, imageUrl, hidden, muted, " +
            "'' AS summary FROM news_items WHERE hidden = 0 ORDER BY read, publishedAt DESC LIMIT :limit",
    )
    fun observeRecent(limit: Int): Flow<List<NewsItemEntity>>

    /** Tutte le notizie con titolo e testo, per ricalcolare le parole da nascondere quando cambia l'elenco. */
    @Query("SELECT id, title, summary, muted FROM news_items")
    suspend fun muteRows(): List<NewsMuteRow>

    @Query("UPDATE news_items SET muted = :muted WHERE id IN (:ids)")
    suspend fun setMuted(ids: List<Long>, muted: Boolean)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertItems(items: List<NewsItemEntity>): List<Long>

    @Query("UPDATE news_items SET read = 1 WHERE read = 0")
    suspend fun markAllRead()

    @Query("UPDATE news_items SET read = 1 WHERE id IN (:ids)")
    suspend fun markReadIds(ids: List<Long>)

    @Query("UPDATE news_items SET hidden = :hidden WHERE id IN (:ids)")
    suspend fun setHidden(ids: List<Long>, hidden: Boolean)

    /** Immagine di anteprima trovata dopo (dalla pagina dell'articolo); "" = cercata e non trovata. */
    @Query("UPDATE news_items SET imageUrl = :url WHERE id = :id")
    suspend fun setImage(id: Long, url: String)

    /** Lascia "nuovi" solo i [keep] articoli più recenti della fonte (usato quando si inizia a seguirla). */
    @Query(
        "UPDATE news_items SET read = 1 WHERE sourceId = :sourceId AND id NOT IN " +
            "(SELECT id FROM news_items WHERE sourceId = :sourceId ORDER BY publishedAt DESC LIMIT :keep)",
    )
    suspend fun keepOnlyLatestNew(sourceId: Long, keep: Int)

    /**
     * Pulizia: gli articoli letti, ignorati o nascosti dalle parole più vecchi di [before] non servono più (quelli
     * nascosti dalle parole, mai letti, sarebbero rimasti per sempre).
     */
    @Query("DELETE FROM news_items WHERE (read = 1 OR hidden = 1 OR muted = 1) AND publishedAt < :before")
    suspend fun pruneRead(before: Long)
}
