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

/** Una spesa (o un'entrata): solo importo, valuta, categoria, nota e da quale app è arrivata. */
@Entity(tableName = "expenses", indices = [Index("epochDay")])
data class ExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Importo in centesimi, sempre positivo. */
    val amountCents: Long,
    /** Simbolo della valuta (un carattere, es. "€"). */
    val currency: String,
    /** True = entrata (accredito, rimborso...), false = spesa. */
    val income: Boolean = false,
    /** Null = categoria da assegnare. */
    val categoryId: Long? = null,
    val note: String = "",
    /** App da cui è stata letta (etichetta), null se inserita a mano. */
    val sourceApp: String? = null,
    /** Momento della spesa (millisecondi). */
    val at: Long,
    /** Giorno della spesa (epochDay), per i report. */
    val epochDay: Long,
    /** Letta in automatico da una notifica. */
    val auto: Boolean = false,
)

/** Categoria delle spese (es. "🛒 Spesa"), personalizzabile. */
@Entity(tableName = "expense_categories")
data class ExpenseCategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val emoji: String,
    /** Colore ARGB. */
    val color: Int,
    val position: Int = 0,
    /**
     * Eliminata: non si sceglie più e i suoi movimenti passano a «Da assegnare» o a un'altra categoria
     * (`MoneyRepository.moveCategory`, scelta dell'utente del 17/11/2026). La riga resta (nel backup c'è).
     */
    @ColumnInfo(defaultValue = "0") val deleted: Boolean = false,
)

/** Budget mensile di una categoria (categoryId = 0: tutte le spese insieme). */
@Entity(tableName = "money_budgets")
data class BudgetEntity(
    @PrimaryKey val categoryId: Long,
    val cents: Long,
    val currency: String,
)

/** Abbonamento o spesa che si ripete: ha una scadenza collegata (promemoria) e, se scelto, si registra da solo. */
@Entity(tableName = "money_subscriptions")
data class SubscriptionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val cents: Long,
    val currency: String,
    val categoryId: Long? = null,
    /** Ogni quanti mesi si paga (1 = mensile, 12 = annuale). */
    val everyMonths: Int = 1,
    /** Scadenza collegata (la data del prossimo pagamento è lì). */
    val deadlineId: Long? = null,
    /** Quando la scadenza si segna come pagata, la spesa si registra da sola. */
    @ColumnInfo(defaultValue = "1") val autoRecord: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    /** Quando è stato eliminato (disdetto): resta nel totale dei mesi prima. Null = attivo. */
    @ColumnInfo(defaultValue = "NULL") val deletedAt: Long? = null,
    /** Giorno dell'ultimo pagamento (mutuo, debito); null = senza fine. Dopo l'ultimo pagamento finisce da sola. */
    @ColumnInfo(defaultValue = "NULL") val endEpochDay: Long? = null,
    /** Interessi all'anno in centesimi di punto (250 = +2,5%), solo per il conto di quanto resta. */
    @ColumnInfo(defaultValue = "0") val interestBp: Int = 0,
)

@Dao
interface MoneyDao {
    @Query("SELECT * FROM money_budgets")
    fun observeBudgets(): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM money_budgets")
    suspend fun budgets(): List<BudgetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putBudget(b: BudgetEntity)

    @Query("DELETE FROM money_budgets WHERE categoryId = :categoryId")
    suspend fun deleteBudget(categoryId: Long)

    @Query("SELECT * FROM money_subscriptions WHERE deletedAt IS NULL ORDER BY name COLLATE NOCASE")
    fun observeSubscriptions(): Flow<List<SubscriptionEntity>>

    /** Anche quelli eliminati (totale degli abbonamenti dei mesi passati). */
    @Query("SELECT * FROM money_subscriptions ORDER BY name COLLATE NOCASE")
    fun observeAllSubscriptions(): Flow<List<SubscriptionEntity>>

    @Query("SELECT * FROM money_subscriptions")
    suspend fun subscriptions(): List<SubscriptionEntity>

    @Query("SELECT * FROM money_subscriptions WHERE deadlineId = :deadlineId AND deletedAt IS NULL LIMIT 1")
    suspend fun subscriptionOfDeadline(deadlineId: Long): SubscriptionEntity?

    @Insert
    suspend fun insertSubscription(s: SubscriptionEntity): Long

    @Update
    suspend fun updateSubscription(s: SubscriptionEntity)

    @Query("UPDATE money_subscriptions SET deletedAt = :at WHERE id = :id")
    suspend fun markSubscriptionDeleted(id: Long, at: Long)

    /** Spesa ricorrente finita con l'ultimo pagamento ([finishedAt] = la sua ora di fine): torna attiva («Annulla»). */
    @Query("UPDATE money_subscriptions SET deletedAt = NULL WHERE deadlineId = :deadlineId AND endEpochDay IS NOT NULL AND deletedAt = :finishedAt")
    suspend fun reopenFinishedSubscription(deadlineId: Long, finishedAt: Long)

    /** Stesso importo nello stesso periodo (per non registrare due volte un abbonamento già letto da una notifica). */
    @Query("SELECT COUNT(*) FROM expenses WHERE amountCents = :cents AND currency = :currency AND income = 0 AND epochDay BETWEEN :from AND :to")
    suspend fun countSameAmount(cents: Long, currency: String, from: Long, to: Long): Int

    @Query("SELECT * FROM expenses WHERE epochDay BETWEEN :from AND :to ORDER BY at DESC")
    fun observeBetween(from: Long, to: Long): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expenses WHERE epochDay BETWEEN :from AND :to ORDER BY at")
    suspend fun between(from: Long, to: Long): List<ExpenseEntity>

    @Query("SELECT * FROM expenses")
    suspend fun all(): List<ExpenseEntity>

    /** Primo e ultimo giorno con movimenti (per l'archivio degli anni). */
    @Query("SELECT MIN(epochDay) FROM expenses")
    fun observeFirstDay(): Flow<Long?>

    /** Stesso importo dalla stessa app in un intervallo di tempo (per scartare le notifiche ripetute). */
    @Query("SELECT COUNT(*) FROM expenses WHERE amountCents = :cents AND currency = :currency AND sourceApp = :app AND at BETWEEN :from AND :to")
    suspend fun countBetween(cents: Long, currency: String, app: String, from: Long, to: Long): Int

    @Insert
    suspend fun insert(e: ExpenseEntity): Long

    @Update
    suspend fun update(e: ExpenseEntity)

    @Query("DELETE FROM expenses WHERE id = :id")
    suspend fun delete(id: Long)

    /** Solo quelle attive (da scegliere). */
    @Query("SELECT * FROM expense_categories WHERE deleted = 0 ORDER BY position, id")
    fun observeCategories(): Flow<List<ExpenseCategoryEntity>>

    /** Anche quelle eliminate: per i nomi dei movimenti passati. */
    @Query("SELECT * FROM expense_categories ORDER BY position, id")
    fun observeAllCategories(): Flow<List<ExpenseCategoryEntity>>

    @Query("SELECT * FROM expense_categories")
    suspend fun categories(): List<ExpenseCategoryEntity>

    @Query("SELECT COUNT(*) FROM expense_categories")
    suspend fun categoryCount(): Int

    @Insert
    suspend fun insertCategory(c: ExpenseCategoryEntity): Long

    @Update
    suspend fun updateCategory(c: ExpenseCategoryEntity)

    /** Eliminata: sparisce dalle scelte; la riga resta (i movimenti si spostano con [moveExpensesCategory]). */
    @Query("UPDATE expense_categories SET deleted = 1 WHERE id = :id")
    suspend fun markCategoryDeleted(id: Long)

    @Query("SELECT COUNT(*) FROM expenses WHERE categoryId = :id")
    suspend fun countInCategory(id: Long): Int

    /** Sposta i movimenti di una categoria in un'altra ([to] null = da assegnare). */
    @Query("UPDATE expenses SET categoryId = :to WHERE categoryId = :from")
    suspend fun moveExpensesCategory(from: Long, to: Long?)

    @Query("UPDATE money_subscriptions SET categoryId = :to WHERE categoryId = :from")
    suspend fun moveSubscriptionsCategory(from: Long, to: Long?)
}
