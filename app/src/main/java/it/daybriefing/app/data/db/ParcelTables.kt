package it.daybriefing.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Spedizione seguita (Spese › Spedizioni). */
@Entity(tableName = "parcels")
data class ParcelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Numero di spedizione (lettere e cifre maiuscole); "" se si segue solo un link. */
    val number: String,
    /** Corriere ([it.daybriefing.app.data.parcels.Carrier.id]); null = pagina scelta dall'utente ([url]). */
    val carrier: String? = null,
    /** Pagina di tracciamento incollata dall'utente; null = quella del corriere. */
    val url: String? = null,
    /** Nome dato dall'utente ("Scarpe"); "" = nessuno. */
    @ColumnInfo(defaultValue = "") val title: String = "",
    /** [it.daybriefing.app.data.parcels.ParcelStatus] (nome). */
    @ColumnInfo(defaultValue = "UNKNOWN") val status: String = "UNKNOWN",
    /** Passaggi letti l'ultima volta (JSON di [it.daybriefing.app.data.parcels.TrackEvent], dal più recente). */
    @ColumnInfo(defaultValue = "[]") val events: String = "[]",
    /** Ultima lettura riuscita (millisecondi). */
    val checkedAt: Long? = null,
    /** Ultimo tentativo, riuscito o no (per sapere quando tocca di nuovo). */
    val attemptAt: Long? = null,
    /** Letture non riuscite di fila (pagina bloccata, numero non trovato...). */
    @ColumnInfo(defaultValue = "0") val failures: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    /** Quando è risultata consegnata (da lì non si controlla più). */
    val deliveredAt: Long? = null,
    /** Scelta come "Spedizione prioritaria" dall'utente (controllata più spesso). */
    @ColumnInfo(defaultValue = "0") val priority: Boolean = false,
)

@Dao
interface ParcelDao {
    @Query("SELECT * FROM parcels ORDER BY createdAt DESC")
    fun observe(): Flow<List<ParcelEntity>>

    @Query("SELECT * FROM parcels ORDER BY createdAt DESC")
    suspend fun all(): List<ParcelEntity>

    @Query("SELECT * FROM parcels WHERE id = :id")
    suspend fun get(id: Long): ParcelEntity?

    @Query("SELECT * FROM parcels WHERE number = :number AND number != '' LIMIT 1")
    suspend fun byNumber(number: String): ParcelEntity?

    @Insert
    suspend fun insert(e: ParcelEntity): Long

    /** Righe cambiate: 0 se nel frattempo la spedizione è stata eliminata. */
    @Update
    suspend fun update(e: ParcelEntity): Int

    @Query("DELETE FROM parcels WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE parcels SET priority = :on WHERE id = :id")
    suspend fun setPriority(id: Long, on: Boolean)
}
