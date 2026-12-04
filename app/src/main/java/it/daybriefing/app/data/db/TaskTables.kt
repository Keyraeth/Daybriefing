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

/** Un'attività quotidiana (es. "Bere 2 litri d'acqua"). */
@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    /** Giorni come bit (lunedì = 1 ... domenica = 64); 127 = tutti i giorni. */
    val weekdaysMask: Int = 127,
    /** Ordine di visualizzazione. */
    val position: Int = 0,
    /** Giorno (epochDay) da cui l'attività esiste: i giorni prima non contano nelle statistiche. */
    val createdEpochDay: Long,
    /** Primo giorno (epochDay) in cui non è più prevista perché eliminata; null = attiva. Eliminata resta per lo storico. */
    @ColumnInfo(defaultValue = "NULL") val deletedEpochDay: Long? = null,
)

/** Un'attività fatta in un certo giorno. Lo storico serve alla vista analitica. */
@Entity(
    tableName = "task_completions",
    // epochDay: le attività di oggi si cercano per giorno (l'indice composto parte da taskId e non basta).
    indices = [Index(value = ["taskId", "epochDay"], unique = true), Index("epochDay")],
)
data class TaskCompletionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val epochDay: Long,
    val doneAt: Long = System.currentTimeMillis(),
)

@Dao
interface TaskDao {
    /** Anche quelle eliminate (storico, statistiche, calendario). */
    @Query("SELECT * FROM tasks ORDER BY position, id")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks")
    suspend fun allTasks(): List<TaskEntity>

    @Query("SELECT * FROM task_completions")
    suspend fun allCompletions(): List<TaskCompletionEntity>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun get(id: Long): TaskEntity?

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM tasks")
    suspend fun nextPosition(): Int

    @Insert
    suspend fun insert(t: TaskEntity): Long

    @Update
    suspend fun update(t: TaskEntity)

    @Query("UPDATE tasks SET position = :position WHERE id = :id")
    suspend fun setPosition(id: Long, position: Int)

    @Query("UPDATE tasks SET deletedEpochDay = :day WHERE id = :id")
    suspend fun markDeleted(id: Long, day: Long)

    @Query("SELECT COUNT(*) FROM task_completions WHERE taskId = :taskId AND epochDay = :day")
    suspend fun doneCount(taskId: Long, day: Long): Int

    @Query("SELECT * FROM task_completions WHERE epochDay = :day")
    fun observeCompletions(day: Long): Flow<List<TaskCompletionEntity>>

    @Query("SELECT * FROM task_completions")
    fun observeAllCompletions(): Flow<List<TaskCompletionEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCompletion(c: TaskCompletionEntity): Long

    @Query("DELETE FROM task_completions WHERE taskId = :taskId AND epochDay = :day")
    suspend fun deleteCompletion(taskId: Long, day: Long): Int

}
