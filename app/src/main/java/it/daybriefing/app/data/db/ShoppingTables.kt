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

/** Lista della spesa (Spese › Lista della spesa). Completata = finisce nello storico. */
@Entity(tableName = "shopping_lists")
data class ShoppingListEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Nome dato dall'utente; "" = nessuno (si mostra la data). */
    val name: String = "",
    /** Giorno previsto per la spesa (LocalDate.toEpochDay), scelto dall'utente; null = nessuno. */
    val plannedEpochDay: Long? = null,
    /** Quando la spesa è stata fatta (millisecondi); null = lista ancora aperta. */
    val completedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Foto dello scontrino (file nella cartella privata dell'app); null = nessuna. */
    val receiptPhoto: String? = null,
    /** Negozio della spesa ("" = nessuno): collega la lista alla carta fedeltà dello stesso negozio. */
    @ColumnInfo(defaultValue = "") val store: String = "",
)

/**
 * Carta fedeltà (Spese › Carte fedeltà). Solo il negozio è obbligatorio. [format] = tipo di codice da disegnare
 * (nome di `com.google.zxing.BarcodeFormat`, es. "EAN_13"); null = si mostra solo il numero.
 */
@Entity(tableName = "loyalty_cards")
data class LoyaltyCardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val store: String,
    val number: String = "",
    val format: String? = null,
    /** Foto del fronte e del retro (file nella cartella delle foto della spesa); null = nessuna. */
    val frontPhoto: String? = null,
    val backPhoto: String? = null,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

/** Articolo di una lista: solo il nome è obbligatorio. */
@Entity(tableName = "shopping_items", indices = [Index("listId")])
data class ShoppingItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val listId: Long,
    val name: String,
    /** Nome del file della foto nella cartella privata dell'app; null = nessuna foto. */
    val photo: String? = null,
    /** Prezzo in centesimi; null = non inserito. */
    val priceCents: Long? = null,
    val bought: Boolean = false,
    val position: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

@Dao
interface ShoppingDao {
    @Query("SELECT * FROM shopping_lists")
    fun observeLists(): Flow<List<ShoppingListEntity>>

    @Query("SELECT * FROM shopping_items ORDER BY position, id")
    fun observeItems(): Flow<List<ShoppingItemEntity>>

    @Query("SELECT * FROM shopping_lists")
    suspend fun lists(): List<ShoppingListEntity>

    @Query("SELECT * FROM shopping_items")
    suspend fun items(): List<ShoppingItemEntity>

    @Query("SELECT * FROM shopping_lists WHERE id = :id")
    suspend fun list(id: Long): ShoppingListEntity?

    @Query("SELECT * FROM shopping_items WHERE listId = :listId ORDER BY position, id")
    suspend fun itemsOf(listId: Long): List<ShoppingItemEntity>

    @Query("SELECT * FROM shopping_items WHERE id = :id")
    suspend fun item(id: Long): ShoppingItemEntity?

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM shopping_items WHERE listId = :listId")
    suspend fun nextPosition(listId: Long): Int

    @Insert
    suspend fun insertList(e: ShoppingListEntity): Long

    @Update
    suspend fun updateList(e: ShoppingListEntity)

    @Insert
    suspend fun insertItem(e: ShoppingItemEntity): Long

    @Insert
    suspend fun insertItems(e: List<ShoppingItemEntity>)

    @Update
    suspend fun updateItem(e: ShoppingItemEntity)

    @Query("UPDATE shopping_items SET bought = :bought WHERE listId = :listId")
    suspend fun setAllBought(listId: Long, bought: Boolean)

    @Query("DELETE FROM shopping_items WHERE id = :id")
    suspend fun deleteItem(id: Long)

    @Query("DELETE FROM shopping_items WHERE listId = :listId")
    suspend fun deleteItemsOf(listId: Long)

    @Query("DELETE FROM shopping_lists WHERE id = :id")
    suspend fun deleteListOnly(id: Long)

    // ---- Carte fedeltà ----

    @Query("SELECT * FROM loyalty_cards ORDER BY store COLLATE NOCASE, id")
    fun observeCards(): Flow<List<LoyaltyCardEntity>>

    @Query("SELECT * FROM loyalty_cards")
    suspend fun cards(): List<LoyaltyCardEntity>

    @Query("SELECT * FROM loyalty_cards WHERE id = :id")
    suspend fun card(id: Long): LoyaltyCardEntity?

    @Insert
    suspend fun insertCard(e: LoyaltyCardEntity): Long

    @Update
    suspend fun updateCard(e: LoyaltyCardEntity)

    @Query("DELETE FROM loyalty_cards WHERE id = :id")
    suspend fun deleteCard(id: Long)
}

/**
 * Alimento salvato (dalla ricerca su Open Food Facts o inserito a mano), riusabile in più diete.
 * Valori nutrizionali per 100 g (o 100 ml); null = non noto.
 */
@Entity(tableName = "foods")
data class FoodEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val brand: String = "",
    /** Codice a barre (Open Food Facts); "" = inserito a mano. */
    val barcode: String = "",
    val imageUrl: String? = null,
    /** Confezione ("500 g"). */
    val quantity: String = "",
    val servingSize: String = "",
    val ingredients: String = "",
    /** Allergeni separati da virgola. */
    val allergens: String = "",
    /** Nutri-Score (a-e); "" = non noto. */
    val nutriScore: String = "",
    /** Gruppo NOVA (1-4). */
    val nova: Int? = null,
    val kcal: Double? = null,
    val fat: Double? = null,
    val saturatedFat: Double? = null,
    val carbs: Double? = null,
    val sugars: Double? = null,
    val fiber: Double? = null,
    val proteins: Double? = null,
    val salt: Double? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Foto scelta dall'utente (file in `shopping_photos`): si mostra al posto di [imageUrl]. */
    val photo: String? = null,
)

/** Dieta dell'utente (se ne possono avere più di una). */
@Entity(tableName = "diets")
data class DietEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** true = ogni giorno della settimana ha i suoi pasti; false = dieta generica (gli stessi pasti ogni giorno). */
    val byWeekday: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    /** I pasti di oggi compaiono nella scheda Oggi. */
    @ColumnInfo(defaultValue = "1") val showToday: Boolean = true,
)

/** Un alimento in un pasto di una dieta. */
@Entity(tableName = "diet_items", indices = [Index("dietId"), Index("foodId")])
data class DietItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dietId: Long,
    val foodId: Long,
    /** [it.daybriefing.app.data.diet.Meal] (nome). */
    val meal: String,
    /** Giorno della settimana (1 = lunedì … 7 = domenica); 0 = dieta generica. */
    val weekday: Int = 0,
    /** Grammi (o ml) della porzione; null = non indicati. */
    val grams: Double? = null,
    val position: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Ricetta dell'utente (dal 01/12/2026). Solo il nome è obbligatorio. */
@Entity(tableName = "recipes")
data class RecipeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Per quante persone; null = non detto. */
    val servings: Int? = null,
    /** Procedimento ("" = nessuno). */
    @ColumnInfo(defaultValue = "") val steps: String = "",
    /** Foto della ricetta (file in `shopping_photos`); null = nessuna. */
    val photo: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Ingrediente di una ricetta, nell'ordine scelto ([position]). */
@Entity(tableName = "recipe_ingredients", indices = [Index("recipeId")])
data class RecipeIngredientEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recipeId: Long,
    val name: String,
    /** Quantità scritta a mano ("320 g", "q.b."); "" = nessuna. */
    @ColumnInfo(defaultValue = "") val quantity: String = "",
    /** Foto dell'ingrediente (file in `shopping_photos`); null = nessuna. */
    val photo: String? = null,
    val position: Int = 0,
)

/** Una ricetta in un pasto di una dieta (come [DietItemEntity] per gli alimenti). */
@Entity(tableName = "diet_recipes", indices = [Index("dietId"), Index("recipeId")])
data class DietRecipeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dietId: Long,
    val recipeId: Long,
    /** [it.daybriefing.app.data.diet.Meal] (nome). */
    val meal: String,
    /** Giorno della settimana (1 = lunedì … 7 = domenica); 0 = dieta generica. */
    val weekday: Int = 0,
    val position: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

@Dao
interface DietDao {
    @Query("SELECT * FROM diets ORDER BY createdAt")
    fun observeDiets(): Flow<List<DietEntity>>

    @Query("SELECT * FROM diet_items ORDER BY position, id")
    fun observeItems(): Flow<List<DietItemEntity>>

    @Query("SELECT * FROM foods ORDER BY name COLLATE NOCASE")
    fun observeFoods(): Flow<List<FoodEntity>>

    @Query("SELECT * FROM diets")
    suspend fun diets(): List<DietEntity>

    @Query("SELECT * FROM diet_items")
    suspend fun items(): List<DietItemEntity>

    @Query("SELECT * FROM foods")
    suspend fun foods(): List<FoodEntity>

    @Query("SELECT * FROM foods WHERE barcode = :barcode AND barcode != '' LIMIT 1")
    suspend fun foodByBarcode(barcode: String): FoodEntity?

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM diet_items WHERE dietId = :dietId")
    suspend fun nextPosition(dietId: Long): Int

    @Query("SELECT * FROM diet_items WHERE dietId = :dietId")
    suspend fun itemsOf(dietId: Long): List<DietItemEntity>

    @Insert
    suspend fun insertItems(e: List<DietItemEntity>)

    @Insert
    suspend fun insertDiet(e: DietEntity): Long

    @Update
    suspend fun updateDiet(e: DietEntity)

    @Insert
    suspend fun insertFood(e: FoodEntity): Long

    @Update
    suspend fun updateFood(e: FoodEntity)

    @Insert
    suspend fun insertItem(e: DietItemEntity): Long

    @Query("UPDATE diet_items SET grams = :grams WHERE id = :id")
    suspend fun setGrams(id: Long, grams: Double?)

    @Query("DELETE FROM diet_items WHERE id = :id")
    suspend fun deleteItem(id: Long)

    @Query("DELETE FROM diet_items WHERE dietId = :dietId")
    suspend fun deleteItemsOfDiet(dietId: Long)

    @Query("DELETE FROM diets WHERE id = :id")
    suspend fun deleteDietOnly(id: Long)

    @Query("DELETE FROM diet_items WHERE foodId = :foodId")
    suspend fun deleteItemsOfFood(foodId: Long)

    @Query("DELETE FROM foods WHERE id = :id")
    suspend fun deleteFoodOnly(id: Long)

    // ---- Ricette ----

    @Query("SELECT * FROM recipes ORDER BY name COLLATE NOCASE, id")
    fun observeRecipes(): Flow<List<RecipeEntity>>

    @Query("SELECT * FROM recipe_ingredients ORDER BY position, id")
    fun observeIngredients(): Flow<List<RecipeIngredientEntity>>

    @Query("SELECT * FROM diet_recipes ORDER BY position, id")
    fun observeDietRecipes(): Flow<List<DietRecipeEntity>>

    @Query("SELECT * FROM recipes")
    suspend fun recipes(): List<RecipeEntity>

    @Query("SELECT * FROM recipe_ingredients")
    suspend fun ingredients(): List<RecipeIngredientEntity>

    @Query("SELECT * FROM diet_recipes")
    suspend fun dietRecipes(): List<DietRecipeEntity>

    @Query("SELECT * FROM recipes WHERE id = :id")
    suspend fun recipe(id: Long): RecipeEntity?

    @Query("SELECT * FROM recipe_ingredients WHERE recipeId = :recipeId")
    suspend fun ingredientsOf(recipeId: Long): List<RecipeIngredientEntity>

    @Query("SELECT * FROM diet_recipes WHERE dietId = :dietId")
    suspend fun dietRecipesOf(dietId: Long): List<DietRecipeEntity>

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM diet_recipes WHERE dietId = :dietId")
    suspend fun nextRecipePosition(dietId: Long): Int

    @Insert
    suspend fun insertRecipe(e: RecipeEntity): Long

    @Update
    suspend fun updateRecipe(e: RecipeEntity)

    @Insert
    suspend fun insertIngredients(e: List<RecipeIngredientEntity>)

    @Insert
    suspend fun insertDietRecipe(e: DietRecipeEntity): Long

    @Insert
    suspend fun insertDietRecipes(e: List<DietRecipeEntity>)

    @Query("DELETE FROM recipe_ingredients WHERE recipeId = :recipeId")
    suspend fun deleteIngredientsOf(recipeId: Long)

    @Query("DELETE FROM recipes WHERE id = :id")
    suspend fun deleteRecipeOnly(id: Long)

    @Query("DELETE FROM diet_recipes WHERE id = :id")
    suspend fun deleteDietRecipe(id: Long)

    @Query("DELETE FROM diet_recipes WHERE dietId = :dietId")
    suspend fun deleteDietRecipesOfDiet(dietId: Long)

    @Query("DELETE FROM diet_recipes WHERE recipeId = :recipeId")
    suspend fun deleteDietRecipesOfRecipe(recipeId: Long)
}
