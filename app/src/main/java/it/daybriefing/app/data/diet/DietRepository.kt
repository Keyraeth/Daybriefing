package it.daybriefing.app.data.diet

import androidx.room.withTransaction
import it.daybriefing.app.data.db.AppDatabase
import it.daybriefing.app.data.db.DietEntity
import it.daybriefing.app.data.db.DietItemEntity
import it.daybriefing.app.data.db.DietRecipeEntity
import it.daybriefing.app.data.db.FoodEntity
import it.daybriefing.app.data.db.RecipeEntity
import it.daybriefing.app.data.db.RecipeIngredientEntity
import it.daybriefing.app.model.enumOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn

/** Diete dell'utente, alimenti salvati (dalla ricerca su Open Food Facts o inseriti a mano) e ricette. */
class DietRepository(private val db: AppDatabase) {
    private val dao = db.diets()

    val foods: Flow<List<FoodEntity>> = dao.observeFoods()

    /** Ricette con i loro ingredienti, per nome. */
    val recipes: Flow<List<Recipe>> = combine(dao.observeRecipes(), dao.observeIngredients()) { recipes, ingredients ->
        val byRecipe = ingredients.groupBy { it.recipeId }
        recipes.map { r -> r.toRecipe(byRecipe[r.id].orEmpty()) }
    }.flowOn(Dispatchers.Default)

    val diets: Flow<List<Diet>> = combine(dao.observeDiets(), dao.observeItems(), dao.observeFoods(), recipes, dao.observeDietRecipes()) { diets, items, foods, recipes, dietRecipes ->
        val byId = foods.associateBy { it.id }
        val byDiet = items.groupBy { it.dietId }
        val recipeById = recipes.associateBy { it.id }
        val recipesByDiet = dietRecipes.groupBy { it.dietId }
        diets.map { d ->
            Diet(
                d.id, d.name, d.byWeekday, DietMath.entries(byDiet[d.id].orEmpty(), byId), d.showToday,
                recipes = recipesByDiet[d.id].orEmpty().mapNotNull { e ->
                    val r = recipeById[e.recipeId] ?: return@mapNotNull null
                    DietRecipe(e.id, enumOrNull<Meal>(e.meal) ?: Meal.LUNCH, e.weekday, r)
                },
            )
        }
    }.flowOn(Dispatchers.Default)

    suspend fun createDiet(name: String, byWeekday: Boolean): Long = dao.insertDiet(DietEntity(name = name.trim(), byWeekday = byWeekday))

    private suspend fun diet(id: Long): DietEntity? = dao.diets().firstOrNull { it.id == id }

    suspend fun renameDiet(id: Long, name: String) {
        val d = diet(id) ?: return
        dao.updateDiet(d.copy(name = name.trim()))
    }

    suspend fun setShowToday(id: Long, show: Boolean) {
        val d = diet(id) ?: return
        dao.updateDiet(d.copy(showToday = show))
    }

    /** Da generica a divisa per giorni: gli alimenti e le ricette già inseriti valgono per tutti i giorni. */
    suspend fun splitByWeekday(id: Long) = db.withTransaction {
        val d = diet(id) ?: return@withTransaction
        if (d.byWeekday) return@withTransaction
        val items = dao.itemsOf(id)
        dao.deleteItemsOfDiet(id)
        dao.insertItems(DietMath.spreadOverWeek(items))
        val recipes = dao.dietRecipesOf(id)
        dao.deleteDietRecipesOfDiet(id)
        dao.insertDietRecipes((1..7).flatMap { day -> recipes.filter { it.weekday == 0 }.map { it.copy(id = 0, weekday = day) } })
        dao.updateDiet(d.copy(byWeekday = true))
    }

    suspend fun deleteDiet(id: Long) = db.withTransaction {
        dao.deleteItemsOfDiet(id)
        dao.deleteDietRecipesOfDiet(id)
        dao.deleteDietOnly(id)
    }

    /**
     * Salva un alimento: nuovo ([FoodEntity.id] = 0) o modificato. Un prodotto di Open Food Facts già salvato (stesso
     * codice a barre) non si duplica: si aggiorna quello.
     */
    suspend fun saveFood(f: FoodEntity): Long {
        val food = f.copy(name = f.name.trim())
        if (food.id != 0L) {
            dao.updateFood(food)
            return food.id
        }
        val same = dao.foodByBarcode(food.barcode)
        if (same != null) {
            // La foto scelta dall'utente per quel prodotto resta, se non ne ha data una nuova.
            dao.updateFood(food.copy(id = same.id, createdAt = same.createdAt, photo = food.photo ?: same.photo))
            return same.id
        }
        return dao.insertFood(food)
    }

    /** Elimina l'alimento anche da tutte le diete in cui c'è. */
    suspend fun deleteFood(id: Long) = db.withTransaction {
        dao.deleteItemsOfFood(id)
        dao.deleteFoodOnly(id)
    }

    suspend fun addToDiet(dietId: Long, foodId: Long, meal: Meal, weekday: Int, grams: Double?) {
        dao.insertItem(DietItemEntity(dietId = dietId, foodId = foodId, meal = meal.name, weekday = weekday, grams = grams, position = dao.nextPosition(dietId)))
    }

    suspend fun setGrams(itemId: Long, grams: Double?) = dao.setGrams(itemId, grams)

    suspend fun removeFromDiet(itemId: Long) = dao.deleteItem(itemId)

    suspend fun search(query: String): Result<List<FoodEntity>> = OpenFoodFacts.search(query)

    // ---------------- Ricette ----------------

    /**
     * Salva una ricetta nuova ([Recipe.id] 0) o modificata, con i suoi ingredienti (quelli vuoti si saltano).
     * Restituisce l'id e le foto che la ricetta usava prima e ora non usa più (da togliere, se nessun altro le usa).
     * Una ricetta eliminata nel frattempo non si ricrea: id 0.
     */
    suspend fun saveRecipe(r: Recipe): Pair<Long, Set<String>> = db.withTransaction {
        val entity = RecipeEntity(
            id = r.id, name = r.name.trim(), servings = r.servings?.takeIf { it > 0 }, steps = r.steps.trim(), photo = r.photo,
            createdAt = r.createdAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
        )
        val old = if (r.id == 0L) null else dao.recipe(r.id)
        if (r.id != 0L && old == null) return@withTransaction 0L to emptySet()
        val oldPhotos = if (old == null) emptySet() else (dao.ingredientsOf(old.id).mapNotNull { it.photo } + listOfNotNull(old.photo)).toSet()
        val id = if (old == null) dao.insertRecipe(entity.copy(id = 0)) else old.id.also { dao.updateRecipe(entity.copy(createdAt = old.createdAt)) }
        dao.deleteIngredientsOf(id)
        val ingredients = r.ingredients.filter { it.name.isNotBlank() }
        dao.insertIngredients(ingredients.mapIndexed { i, x -> RecipeIngredientEntity(recipeId = id, name = x.name.trim(), quantity = x.quantity.trim(), photo = x.photo, position = i) })
        val newPhotos = (ingredients.mapNotNull { it.photo } + listOfNotNull(r.photo)).toSet()
        id to (oldPhotos - newPhotos)
    }

    /** Elimina la ricetta anche dai pasti delle diete. Restituisce le sue foto (da togliere). */
    suspend fun deleteRecipe(id: Long): Set<String> = db.withTransaction {
        val r = dao.recipe(id) ?: return@withTransaction emptySet()
        val photos = (dao.ingredientsOf(id).mapNotNull { it.photo } + listOfNotNull(r.photo)).toSet()
        dao.deleteDietRecipesOfRecipe(id)
        dao.deleteIngredientsOf(id)
        dao.deleteRecipeOnly(id)
        photos
    }

    suspend fun addRecipeToDiet(dietId: Long, recipeId: Long, meal: Meal, weekday: Int) {
        dao.insertDietRecipe(DietRecipeEntity(dietId = dietId, recipeId = recipeId, meal = meal.name, weekday = weekday, position = dao.nextRecipePosition(dietId)))
    }

    suspend fun removeRecipeFromDiet(id: Long) = dao.deleteDietRecipe(id)

    private fun RecipeEntity.toRecipe(ingredients: List<RecipeIngredientEntity>) = Recipe(
        id = id, name = name, servings = servings, steps = steps, photo = photo, createdAt = createdAt,
        ingredients = ingredients.map { RecipeIngredient(it.id, it.name, it.quantity, it.photo) },
    )
}
