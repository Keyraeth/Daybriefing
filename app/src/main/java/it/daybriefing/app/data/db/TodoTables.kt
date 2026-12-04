package it.daybriefing.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Un'attività "una tantum" da fare in un giorno (es. "Chiamare il dentista alle 15:00"),
 * diversa dalle abitudini che si ripetono. Se non viene fatta, passa al giorno dopo.
 */
@Entity(tableName = "todos")
data class TodoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    /** Giorno previsto (epochDay). */
    val epochDay: Long,
    /** Orario (minuti dalla mezzanotte), null = in giornata, senza orario. */
    val minuteOfDay: Int? = null,
    /** Promemoria all'orario (solo se c'è un orario). */
    val remind: Boolean = true,
    /** Giorno in cui è stata fatta (epochDay), null = ancora da fare. */
    val doneEpochDay: Long? = null,
    val doneAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Senza data ("quando puoi"): [epochDay] è il giorno in cui è stata creata. */
    @ColumnInfo(defaultValue = "0") val undated: Boolean = false,
)

@Dao
interface TodoDao {
    /** Da fare (anche rimaste indietro dai giorni prima) + fatte in quel giorno. */
    @Query(
        "SELECT * FROM todos WHERE (doneEpochDay IS NULL AND epochDay <= :day) OR doneEpochDay = :day " +
            "ORDER BY CASE WHEN minuteOfDay IS NULL THEN 1 ELSE 0 END, minuteOfDay, createdAt",
    )
    fun observeDay(day: Long): Flow<List<TodoEntity>>

    /** Quelle future (pianificate per domani o oltre), per mostrarle a parte. */
    @Query("SELECT * FROM todos WHERE doneEpochDay IS NULL AND epochDay > :day ORDER BY epochDay, minuteOfDay")
    fun observeUpcoming(day: Long): Flow<List<TodoEntity>>

    /** Calendario: previste nel periodo (non fatte) o fatte nel periodo. */
    @Query(
        "SELECT * FROM todos WHERE (doneEpochDay IS NULL AND undated = 0 AND epochDay BETWEEN :from AND :to) OR doneEpochDay BETWEEN :from AND :to " +
            "ORDER BY CASE WHEN minuteOfDay IS NULL THEN 1 ELSE 0 END, minuteOfDay, createdAt",
    )
    fun observeBetween(from: Long, to: Long): Flow<List<TodoEntity>>

    @Query("SELECT * FROM todos WHERE doneEpochDay IS NULL")
    suspend fun pending(): List<TodoEntity>

    @Query("SELECT * FROM todos")
    suspend fun all(): List<TodoEntity>

    @Query("SELECT * FROM todos WHERE id = :id")
    suspend fun get(id: Long): TodoEntity?

    @Insert
    suspend fun insert(t: TodoEntity): Long

    @Update
    suspend fun update(t: TodoEntity)

    @Query("UPDATE todos SET doneEpochDay = :day, doneAt = :at WHERE id = :id")
    suspend fun setDone(id: Long, day: Long?, at: Long?)

    @Query("DELETE FROM todos WHERE id = :id")
    suspend fun delete(id: Long)

}
