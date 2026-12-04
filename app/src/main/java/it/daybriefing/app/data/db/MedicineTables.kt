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

@Entity(tableName = "medicines")
data class MedicineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Testo libero: "1 compressa", "10 gocce"... */
    val dose: String,
    /** Orari come minuti dalla mezzanotte, separati da virgola: "480,1200" = 08:00 e 20:00. */
    val times: String,
    /** Giorni della settimana come bit (lunedì = 1, martedì = 2, ... domenica = 64). 127 = tutti i giorni. */
    val weekdaysMask: Int = 127,
    /** Pillole rimaste; null = l'utente non vuole contarle. */
    val pillsLeft: Int? = null,
    val pillsPerDose: Int = 1,
    /** Notifica all'orario di ogni dose. */
    val remind: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    /** Primo giorno della terapia (epochDay); null = dal giorno in cui è stata aggiunta. */
    val startEpochDay: Long? = null,
    /** Ultimo giorno della terapia (epochDay); null = senza fine. */
    val endEpochDay: Long? = null,
    /** Ogni quanti giorni (1 = ogni giorno, 2 = un giorno sì e uno no). Se > 1 i giorni della settimana non contano. */
    @ColumnInfo(defaultValue = "1") val everyDays: Int = 1,
    /** "Ogni N ore" scelto nell'editor (solo per ricordarlo: gli orari sono già in [times]). 0 = orari liberi. */
    @ColumnInfo(defaultValue = "0") val intervalHours: Int = 0,
    /** Al bisogno: nessun orario, si segna quando la si prende. */
    @ColumnInfo(defaultValue = "0") val asNeeded: Boolean = false,
    /** Avviso "scorta in esaurimento" già mandato (si azzera quando si ricarica la scorta). */
    @ColumnInfo(defaultValue = "0") val stockAlerted: Boolean = false,
    /** Eliminata dall'utente: sparisce ovunque tranne che nello storico delle dosi, che resta (scelta dell'utente). */
    @ColumnInfo(defaultValue = "0") val deleted: Boolean = false,
    /**
     * Periodo chiuso da un cambio di piano (millisecondi, uguale al [createdAt] della terapia nuova): le dosi da qui in
     * poi sono della nuova. null = attiva o eliminata dall'utente.
     */
    @ColumnInfo(defaultValue = "NULL") val endedAt: Long? = null,
)

/** Una dose presa. Lo storico resta: servirà per la vista analitica dei giorni. */
@Entity(
    tableName = "medicine_intakes",
    // epochDay: le dosi di oggi si cercano per giorno.
    indices = [Index(value = ["medicineId", "epochDay", "minuteOfDay"], unique = true), Index("epochDay")],
)
data class MedicineIntakeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val medicineId: Long,
    val epochDay: Long,
    val minuteOfDay: Int,
    val takenAt: Long = System.currentTimeMillis(),
)

@Dao
interface MedicineDao {
    @Query("SELECT * FROM medicines WHERE deleted = 0 ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<MedicineEntity>>

    @Query("SELECT * FROM medicines WHERE deleted = 0")
    suspend fun all(): List<MedicineEntity>

    /** Anche quelle eliminate: per lo storico delle dosi e per il backup. */
    @Query("SELECT * FROM medicines ORDER BY name COLLATE NOCASE")
    fun observeWithDeleted(): Flow<List<MedicineEntity>>

    @Query("SELECT * FROM medicines")
    suspend fun allWithDeleted(): List<MedicineEntity>

    /** Eliminazione che tiene lo storico: niente più promemoria, e la terapia finisce oggi (se non finiva prima). */
    @Query("UPDATE medicines SET deleted = 1, remind = 0, endEpochDay = MIN(COALESCE(endEpochDay, :today), :today) WHERE id = :id")
    suspend fun markDeleted(id: Long, today: Long)

    @Query("SELECT * FROM medicines WHERE id = :id")
    suspend fun get(id: Long): MedicineEntity?

    @Insert
    suspend fun insert(m: MedicineEntity): Long

    @Update
    suspend fun update(m: MedicineEntity)

    /** Prese registrate di una medicina (per sapere se ha uno storico da tenere). */
    @Query("SELECT COUNT(*) FROM medicine_intakes WHERE medicineId = :id")
    suspend fun intakeCountOf(id: Long): Int

    @Query("SELECT * FROM medicine_intakes WHERE epochDay = :day")
    fun observeIntakes(day: Long): Flow<List<MedicineIntakeEntity>>

    @Query("SELECT COUNT(*) FROM medicine_intakes WHERE medicineId = :medicineId AND epochDay = :day AND minuteOfDay = :minute")
    suspend fun intakeCount(medicineId: Long, day: Long, minute: Int): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIntake(i: MedicineIntakeEntity): Long

    @Query("DELETE FROM medicine_intakes WHERE medicineId = :medicineId AND epochDay = :day AND minuteOfDay = :minute")
    suspend fun deleteIntake(medicineId: Long, day: Long, minute: Int): Int

    @Query("SELECT * FROM medicine_intakes")
    suspend fun allIntakes(): List<MedicineIntakeEntity>

    @Query("SELECT * FROM medicine_intakes")
    fun observeAllIntakes(): Flow<List<MedicineIntakeEntity>>
}
