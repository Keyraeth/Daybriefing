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

/** Articolo di un negozio di cui si segue il prezzo (Spese › Prodotti seguiti). */
@Entity(tableName = "price_items")
data class PriceItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Pagina del prodotto (già ripulita: per Amazon `…/dp/CODICE`). */
    val url: String,
    val title: String,
    val imageUrl: String? = null,
    /** Simbolo o codice della valuta ("€", "$", "CHF"). */
    val currency: String = "€",
    /** Ultimo prezzo letto, in centesimi; null = mai letto. */
    val cents: Long? = null,
    /** "Avvisami sotto": null = avvisa a ogni ribasso. */
    val targetCents: Long? = null,
    @ColumnInfo(defaultValue = "1") val available: Boolean = true,
    /** Ultimo controllo riuscito (millisecondi). */
    val checkedAt: Long? = null,
    /** Controlli falliti di fila (pagina bloccata o cambiata). */
    @ColumnInfo(defaultValue = "0") val failures: Int = 0,
    /** Prezzo dell'ultimo avviso, per non ripetere la stessa notifica. */
    val notifiedCents: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** "Prodotto prioritario": controllato molto più spesso (vedi PricePlan). */
    @ColumnInfo(defaultValue = "0") val priority: Boolean = false,
    /** Ultimo tentativo di controllo, riuscito o no (per sapere quando tocca di nuovo). */
    val attemptAt: Long? = null,
)

/** Storico: un punto ogni volta che il prezzo cambia. */
@Entity(tableName = "price_points", indices = [Index("itemId")])
data class PricePointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val at: Long,
    val cents: Long,
)

@Dao
interface PriceDao {
    @Query("SELECT * FROM price_items ORDER BY createdAt")
    fun observeItems(): Flow<List<PriceItemEntity>>

    @Query("SELECT * FROM price_points ORDER BY at")
    fun observePoints(): Flow<List<PricePointEntity>>

    @Query("SELECT * FROM price_items ORDER BY createdAt")
    suspend fun items(): List<PriceItemEntity>

    @Query("SELECT * FROM price_points")
    suspend fun points(): List<PricePointEntity>

    @Query("SELECT * FROM price_items WHERE id = :id")
    suspend fun item(id: Long): PriceItemEntity?

    @Query("SELECT * FROM price_items WHERE url = :url LIMIT 1")
    suspend fun byUrl(url: String): PriceItemEntity?

    @Insert
    suspend fun insert(e: PriceItemEntity): Long

    /** Righe cambiate: 0 se nel frattempo il prodotto è stato eliminato. */
    @Update
    suspend fun update(e: PriceItemEntity): Int

    @Insert
    suspend fun insertPoint(p: PricePointEntity): Long

    @Query("DELETE FROM price_items WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM price_points WHERE itemId = :id")
    suspend fun deletePoints(id: Long)

    @Query("UPDATE price_items SET priority = :on WHERE id = :id")
    suspend fun setPriority(id: Long, on: Boolean)
}
