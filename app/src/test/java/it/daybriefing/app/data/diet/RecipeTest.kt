package it.daybriefing.app.data.diet

import it.daybriefing.app.data.db.FoodEntity
import it.daybriefing.app.data.shopping.NewShoppingItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RecipeTest {
    private val salsa = Recipe(
        id = 1, name = "Pasta con la salsa",
        ingredients = listOf(
            RecipeIngredient(1, "Pasta", "320 g", photo = "pasta.jpg"),
            RecipeIngredient(2, "Pomodori pelati", "400 g"),
            RecipeIngredient(3, "Aglio", "1 spicchio"),
            RecipeIngredient(4, "Basilico", "q.b."),
            RecipeIngredient(5, "Sale", "Q.B."),
            RecipeIngredient(6, "Olio", "quanto basta"),
        ),
    )
    private val frittata = Recipe(
        id = 2, name = "Frittata di zucchine",
        ingredients = listOf(RecipeIngredient(7, "Uova", "4"), RecipeIngredient(8, "Zucchine", "2"), RecipeIngredient(9, "Sale", "")),
    )
    private val soloPasta = Recipe(id = 3, name = "Pasta in bianco", ingredients = listOf(RecipeIngredient(10, "Pasta", "100 g"), RecipeIngredient(11, "Burro", "q.b.")))
    private val all = listOf(salsa, frittata, soloPasta)

    private fun food(id: Long, name: String) = FoodEntity(id = id, name = name)

    @Test fun searchFindsByNameOrIngredient() {
        assertEquals(listOf(salsa), RecipeMath.search("salsa", all))
        assertEquals(listOf(salsa), RecipeMath.search("  AGLIO ", all))
        assertEquals(listOf(salsa, soloPasta), RecipeMath.search("pasta", all))
        // Accenti e maiuscole non contano.
        assertEquals(listOf(frittata), RecipeMath.search("zucchinè", all))
        assertEquals(all, RecipeMath.search("", all))
        assertTrue(RecipeMath.search("pesce", all).isEmpty())
    }

    @Test fun toTasteQuantities() {
        listOf("q.b.", "QB", "q.b", "q. b.", "quanto basta", "A piacere", "to taste", "as needed").forEach { assertTrue(it, RecipeMath.toTaste(it)) }
        listOf("", "1", "200 g", "qualche foglia").forEach { assertFalse(it, RecipeMath.toTaste(it)) }
    }

    @Test fun aMealWithAllTheMainIngredientsIsTheRecipe() {
        // Basilico, sale e olio sono «q.b.»: non servono per riconoscere la ricetta.
        val meal = listOf("Pomodori pelati Mutti", "pasta", "Aglio")
        assertEquals(listOf(salsa), RecipeMath.recognize(meal, all))
        // Manca l'aglio: non è la ricetta.
        assertTrue(RecipeMath.recognize(listOf("Pasta", "Pomodori pelati"), all).isEmpty())
    }

    @Test fun anIngredientWithoutQuantityStillCounts() {
        // Il sale della frittata non ha quantità ma non è «q.b.»: serve anche lui.
        assertTrue(RecipeMath.recognize(listOf("Uova", "Zucchine"), all).isEmpty())
        assertEquals(listOf(frittata), RecipeMath.recognize(listOf("Uova fresche", "Zucchine", "Sale fino"), all))
    }

    @Test fun aRecipeWithOnlyOneMainIngredientIsNeverRecognized() {
        // «Pasta in bianco» ha un solo ingrediente vero: ogni pasto con la pasta sembrerebbe lei.
        assertTrue(RecipeMath.recognize(listOf("Pasta"), all).isEmpty())
    }

    @Test fun wordsMustMatchFromTheStart() {
        assertTrue(RecipeMath.sameFood("Pasta", "Pasta di semola Barilla"))
        assertTrue(RecipeMath.sameFood("pomodori pelati", "Pomodori"))
        assertFalse(RecipeMath.sameFood("Pasta", "Pastasciutta"))
        assertFalse(RecipeMath.sameFood("Pomodoro", "Pomodori"))
        assertFalse(RecipeMath.sameFood("", "Pasta"))
    }

    @Test fun recognitionSkipsRecipesAlreadyInTheMeal() {
        val meal = listOf("Pasta", "Pomodori pelati", "Aglio")
        assertTrue(RecipeMath.recognize(meal, all, exclude = setOf(salsa.id)).isEmpty())
    }

    @Test fun recognizedInAMealOfTheDiet() {
        val d = Diet(
            1, "Settimana", byWeekday = true,
            entries = listOf(
                DietEntry(1, Meal.LUNCH, 1, null, food(1, "Pasta")),
                DietEntry(2, Meal.LUNCH, 1, null, food(2, "Pomodori pelati")),
                DietEntry(3, Meal.LUNCH, 1, null, food(3, "Aglio")),
                DietEntry(4, Meal.DINNER, 1, null, food(3, "Aglio")),
                DietEntry(5, Meal.LUNCH, 2, null, food(1, "Pasta")),
            ),
        )
        assertEquals(listOf(salsa), RecipeMath.recognizedIn(d, 1, Meal.LUNCH, all))
        assertTrue(RecipeMath.recognizedIn(d, 1, Meal.DINNER, all).isEmpty())
        assertTrue(RecipeMath.recognizedIn(d, 2, Meal.LUNCH, all).isEmpty())
        // Già messa nel pasto come ricetta: non si ripete come «riconosciuta».
        val withRecipe = d.copy(recipes = listOf(DietRecipe(9, Meal.LUNCH, 1, salsa)))
        assertTrue(RecipeMath.recognizedIn(withRecipe, 1, Meal.LUNCH, all).isEmpty())
    }

    @Test fun aDietWithOnlyARecipeTodayIsShownInToday() {
        val monday = LocalDate.of(2026, 11, 30)
        val d = Diet(1, "Settimana", byWeekday = true, entries = emptyList(), recipes = listOf(DietRecipe(1, Meal.DINNER, 1, frittata)))
        assertEquals(listOf(d), DietMath.forToday(listOf(d), monday))
        assertTrue(DietMath.forToday(listOf(d), monday.plusDays(1)).isEmpty())
        assertTrue(DietMath.forToday(listOf(d.copy(showToday = false)), monday).isEmpty())
    }

    @Test fun shoppingListFromARecipeHasQuantitiesAndPhotos() {
        assertEquals(
            listOf(
                NewShoppingItem("Pasta (320 g)", "pasta.jpg"),
                NewShoppingItem("Pomodori pelati (400 g)"),
                NewShoppingItem("Aglio (1 spicchio)"),
                NewShoppingItem("Basilico"),
                NewShoppingItem("Sale"),
                NewShoppingItem("Olio"),
            ),
            RecipeMath.shoppingItems(salsa),
        )
    }

    @Test fun shoppingListFromADietHasFoodsAndRecipeIngredients() {
        val d = Diet(
            1, "Generica", byWeekday = false,
            entries = listOf(DietEntry(1, Meal.BREAKFAST, 0, 30.0, food(1, "Fette biscottate")), DietEntry(2, Meal.LUNCH, 0, null, food(2, "pasta"))),
            recipes = listOf(DietRecipe(1, Meal.DINNER, 0, frittata)),
        )
        // Nomi soltanto (le quantità di più giorni non si sommano); i doppioni li toglie la lista.
        assertEquals(listOf("Fette biscottate", "pasta", "Uova", "Zucchine", "Sale"), RecipeMath.dietShoppingNames(d))
    }

    @Test fun recipesOfADayFollowTheDietKind() {
        val generic = Diet(1, "G", byWeekday = false, entries = emptyList(), recipes = listOf(DietRecipe(1, Meal.LUNCH, 0, salsa)))
        assertEquals(1, generic.recipesOn(3).size)
        val weekly = Diet(2, "S", byWeekday = true, entries = emptyList(), recipes = listOf(DietRecipe(1, Meal.LUNCH, 2, salsa)))
        assertEquals(1, weekly.recipesOn(2).size)
        assertTrue(weekly.recipesOn(3).isEmpty())
    }
}
