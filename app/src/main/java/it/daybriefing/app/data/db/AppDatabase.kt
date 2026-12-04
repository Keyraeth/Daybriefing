package it.daybriefing.app.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Database locale dell'app: tutto resta sul telefono. */
@Database(
    entities = [
        DeadlineEntity::class,
        MedicineEntity::class, MedicineIntakeEntity::class,
        TaskEntity::class, TaskCompletionEntity::class,
        NewsSourceEntity::class, NewsItemEntity::class,
        DeadlineDoneEntity::class,
        BirthdayEntity::class,
        TodoEntity::class,
        ExpenseEntity::class, ExpenseCategoryEntity::class,
        MoodEntity::class, PeriodEntity::class,
        NoteEntity::class, NoteFolderEntity::class, NoteCategoryEntity::class,
        BudgetEntity::class, SubscriptionEntity::class,
        SavedArticleEntity::class,
        NewsHistoryEntity::class,
        PriceItemEntity::class, PricePointEntity::class,
        ParcelEntity::class,
        ShoppingListEntity::class, ShoppingItemEntity::class,
        FoodEntity::class, DietEntity::class, DietItemEntity::class,
        LoyaltyCardEntity::class,
        CycleDayEntity::class,
        RecipeEntity::class, RecipeIngredientEntity::class, DietRecipeEntity::class,
    ],
    version = 35,
    exportSchema = true,
    // Migrazioni automatiche: i dati già salvati restano.
    // v2: medicine. v3: attività giornaliere. v4: notizie. v5: collegamento scadenze ↔ Google Calendar.
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        // v6: terapie a termine, ogni N giorni, al bisogno, avviso scorte; scadenze ogni N giorni e archivio.
        AutoMigration(from = 5, to = 6),
        // v7: compleanni importati da Google Calendar o da file.
        AutoMigration(from = 6, to = 7),
        // v8: attività una tantum di oggi, con orario e promemoria.
        AutoMigration(from = 7, to = 8),
        // v9: spese ed entrate (anche lette dalle notifiche), categorie.
        AutoMigration(from = 8, to = 9),
        // v10: diario dell'umore e calendario del ciclo.
        AutoMigration(from = 9, to = 10),
        // v11: note (testo formattato e disegni), cartelle e categorie.
        AutoMigration(from = 10, to = 11),
        // v12: solo indici (dosi e attività per giorno, notizie per letto/data): più veloce, dati invariati.
        AutoMigration(from = 11, to = 12),
        // v13: budget mensili per categoria e abbonamenti (spese che si ripetono, con scadenza collegata).
        AutoMigration(from = 12, to = 13),
        // v14: articoli salvati per dopo (con il testo, per leggerli senza internet).
        AutoMigration(from = 13, to = 14),
        // v15: note con lista di controllo, promemoria e note vocali (colonne nuove con valore predefinito).
        AutoMigration(from = 14, to = 15),
        // v16: storico delle notizie aperte.
        AutoMigration(from = 15, to = 16),
        // v17: immagine di anteprima delle notizie.
        AutoMigration(from = 16, to = 17),
        // v18: prezzi seguiti (articoli dei negozi e storico dei prezzi).
        AutoMigration(from = 17, to = 18),
        // v19: prodotti prioritari e ora dell'ultimo tentativo di controllo.
        AutoMigration(from = 18, to = 19),
        // v20: spedizioni seguite.
        AutoMigration(from = 19, to = 20),
        // v21: liste della spesa (con storico) e diete con i loro alimenti.
        AutoMigration(from = 20, to = 21),
        // v22: foto scelta per un alimento, dieta mostrata in Oggi.
        AutoMigration(from = 21, to = 22),
        // v23: fonti delle notizie salvate (per filtrarle per categoria).
        AutoMigration(from = 22, to = 23),
        // v24: spedizioni prioritarie.
        AutoMigration(from = 23, to = 24),
        // v25: carte fedeltà e negozio della lista della spesa.
        AutoMigration(from = 24, to = 25),
        // v26: medicine eliminate che restano nello storico delle dosi.
        AutoMigration(from = 25, to = 26),
        // v27: abitudini eliminate che restano nello storico; cose da fare senza data.
        AutoMigration(from = 26, to = 27),
        // v28: categorie delle spese e abbonamenti eliminati che restano per i mesi passati.
        AutoMigration(from = 27, to = 28),
        // v29: notizie ignorate con una passata (tolte dall'elenco).
        AutoMigration(from = 28, to = 29),
        // v30: giorno del mese scelto per le scadenze che si ripetono a mesi (31 gennaio → 28 febbraio → 31 marzo).
        AutoMigration(from = 29, to = 30),
        // v31: medicine, periodo chiuso da un cambio di piano (lo storico resta con gli orari di allora).
        AutoMigration(from = 30, to = 31),
        // v32: testo del feed delle notizie e notizie nascoste dalle parole scelte dall'utente.
        AutoMigration(from = 31, to = 32),
        // v33: diario del ciclo (sintomi, stato d'animo, temperatura, rapporti di ogni giorno).
        AutoMigration(from = 32, to = 33),
        // v34: spese ricorrenti con una fine (ultimo pagamento) e interessi all'anno.
        AutoMigration(from = 33, to = 34),
        // v35: ricette con i loro ingredienti, ricette nei pasti delle diete.
        AutoMigration(from = 34, to = 35),
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun deadlines(): DeadlineDao
    abstract fun medicines(): MedicineDao
    abstract fun tasks(): TaskDao
    abstract fun news(): NewsDao
    abstract fun birthdays(): BirthdayDao
    abstract fun todos(): TodoDao
    abstract fun money(): MoneyDao
    abstract fun health(): HealthDao
    abstract fun notes(): NoteDao
    abstract fun prices(): PriceDao
    abstract fun parcels(): ParcelDao
    abstract fun shopping(): ShoppingDao
    abstract fun diets(): DietDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "daybriefing.db").build()
    }
}

@Entity(tableName = "deadlines")
data class DeadlineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    /** Data di scadenza come giorni dal 1970-01-01 (LocalDate.toEpochDay). */
    val dueEpochDay: Long,
    val notifyDaysBefore: Int,
    /** 0 = non si ripete; altrimenti ogni N mesi (1, 2, 3, 6, 12, 24...). */
    val repeatMonths: Int,
    val category: String,
    val createdAt: Long = System.currentTimeMillis(),
    /** Valorizzato quando una scadenza non ricorrente è stata segnata come fatta. */
    val completedAt: Long? = null,
    /** Evento collegato nel calendario del telefono (Google Calendar), se la sincronizzazione è attiva. */
    val calendarEventId: Long? = null,
    /** Ripetizione in giorni (7 = ogni settimana); usata quando repeatMonths = 0. */
    @ColumnInfo(defaultValue = "0") val repeatDays: Int = 0,
    /** Giorno del mese scelto (1-31) per le ripetizioni a mesi; 0 = non noto (vale il giorno della data). */
    @ColumnInfo(defaultValue = "0") val monthDay: Int = 0,
)

/** Archivio: ogni volta che una scadenza viene segnata come fatta (anche le ricorrenti). */
@Entity(tableName = "deadline_done")
data class DeadlineDoneEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deadlineId: Long,
    val title: String,
    val category: String,
    val dueEpochDay: Long,
    val doneAt: Long = System.currentTimeMillis(),
)

@Dao
interface DeadlineDao {
    @Query("SELECT * FROM deadlines WHERE completedAt IS NULL ORDER BY dueEpochDay")
    fun observeActive(): Flow<List<DeadlineEntity>>

    @Query("SELECT * FROM deadlines WHERE completedAt IS NULL ORDER BY dueEpochDay")
    suspend fun activeList(): List<DeadlineEntity>

    @Query("SELECT * FROM deadlines")
    suspend fun all(): List<DeadlineEntity>

    @Query("UPDATE deadlines SET calendarEventId = :eventId WHERE id = :id")
    suspend fun setCalendarEvent(id: Long, eventId: Long?)

    @Query("SELECT * FROM deadlines WHERE id = :id")
    suspend fun get(id: Long): DeadlineEntity?

    @Insert
    suspend fun insert(e: DeadlineEntity): Long

    @Update
    suspend fun update(e: DeadlineEntity)

    @Delete
    suspend fun delete(e: DeadlineEntity)

    @Insert
    suspend fun insertDone(d: DeadlineDoneEntity): Long

    @Query("DELETE FROM deadline_done WHERE id = :id")
    suspend fun deleteDone(id: Long)

    @Query("SELECT * FROM deadline_done ORDER BY doneAt DESC")
    fun observeDone(): Flow<List<DeadlineDoneEntity>>

    @Query("SELECT * FROM deadline_done")
    suspend fun allDone(): List<DeadlineDoneEntity>
}
