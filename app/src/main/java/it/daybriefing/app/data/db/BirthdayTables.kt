package it.daybriefing.app.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Compleanno importato (da Google Calendar o da un file di testo). Quelli della rubrica si leggono al volo. */
@Entity(tableName = "birthdays", indices = [Index(value = ["name", "month", "day"], unique = true)])
data class BirthdayEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val month: Int,
    val day: Int,
    val year: Int?,
    /** "CALENDAR" o "FILE". */
    val source: String,
)

@Dao
interface BirthdayDao {
    @Query("SELECT * FROM birthdays ORDER BY month, day")
    fun observeAll(): Flow<List<BirthdayEntity>>

    @Query("SELECT * FROM birthdays")
    suspend fun all(): List<BirthdayEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(list: List<BirthdayEntity>): List<Long>

    @Query("DELETE FROM birthdays WHERE source = :source")
    suspend fun deleteSource(source: String)

    @Query("DELETE FROM birthdays")
    suspend fun deleteAll()
}