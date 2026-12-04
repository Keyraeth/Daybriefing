package it.daybriefing.app.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** "Come ti senti oggi?": un valore al giorno (1 = male ... 5 = benissimo), con nota e fattori facoltativi. */
@Entity(tableName = "moods")
data class MoodEntity(
    @PrimaryKey val epochDay: Long,
    val level: Int,
    val note: String = "",
    /** Chiavi dei fattori separate da virgola (es. "SLEEP,WORK"). */
    val factors: String = "",
    val at: Long = System.currentTimeMillis(),
)

/** Un ciclo mestruale: inizio e fine (null = ancora in corso). */
@Entity(tableName = "periods")
data class PeriodEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startEpochDay: Long,
    val endEpochDay: Long? = null,
)

/**
 * Diario del ciclo: un giorno, con quello che si è segnato oltre alle mestruazioni (DB v33, 23/11/2026).
 * Sintomi e stati d'animo come testo ([it.daybriefing.app.data.health.CycleDayCodec]).
 */
@Entity(tableName = "cycle_days")
data class CycleDayEntity(
    @PrimaryKey val epochDay: Long,
    /** 0 = non segnato, 1..4 da leggero a molto abbondante. */
    val flow: Int = 0,
    /** "HEADACHE:3,NAUSEA:1" (intensità 1..4). */
    val symptoms: String = "",
    /** "HAPPY,SAD". */
    val moods: String = "",
    /** Temperatura basale in °C. */
    val temperature: Double? = null,
    /** Rapporti: quante volte (0 = nessuno). */
    val sex: Int = 0,
    val protectedSex: Boolean? = null,
    val orgasm: Boolean? = null,
    val masturbation: Boolean = false,
    val note: String = "",
    val at: Long = System.currentTimeMillis(),
)

@Dao
interface HealthDao {
    @Query("SELECT * FROM cycle_days ORDER BY epochDay")
    fun observeCycleDays(): Flow<List<CycleDayEntity>>

    @Query("SELECT * FROM cycle_days ORDER BY epochDay")
    suspend fun cycleDays(): List<CycleDayEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putCycleDay(d: CycleDayEntity)

    /** Importazione: tutti insieme (una sola transazione). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putCycleDays(list: List<CycleDayEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putPeriods(list: List<PeriodEntity>)

    @Query("DELETE FROM cycle_days WHERE epochDay = :day")
    suspend fun deleteCycleDay(day: Long)

    @Query("DELETE FROM cycle_days")
    suspend fun deleteAllCycleDays()

    @Query("SELECT * FROM moods ORDER BY epochDay")
    fun observeMoods(): Flow<List<MoodEntity>>

    @Query("SELECT * FROM moods")
    suspend fun moods(): List<MoodEntity>

    @Query("SELECT * FROM moods WHERE epochDay = :day")
    suspend fun mood(day: Long): MoodEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putMood(m: MoodEntity)

    @Query("SELECT * FROM periods ORDER BY startEpochDay")
    fun observePeriods(): Flow<List<PeriodEntity>>

    @Query("SELECT * FROM periods ORDER BY startEpochDay")
    suspend fun periods(): List<PeriodEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putPeriod(p: PeriodEntity): Long

    @Query("DELETE FROM periods WHERE id = :id")
    suspend fun deletePeriod(id: Long)
}
