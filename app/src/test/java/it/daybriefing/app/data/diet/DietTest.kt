package it.daybriefing.app.data.diet

import it.daybriefing.app.data.db.DietItemEntity
import it.daybriefing.app.data.db.FoodEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DietTest {
    private val pasta = FoodEntity(id = 1, name = "Pasta", kcal = 350.0, proteins = 12.0, carbs = 70.0, fat = 1.5)
    private val mela = FoodEntity(id = 2, name = "Mela", kcal = 52.0, sugars = 10.0)
    private val sconosciuto = FoodEntity(id = 3, name = "Torta della nonna")

    @Test fun portionScalesValuesPer100Grams() {
        val p = DietMath.portion(pasta, 80.0)!!
        assertEquals(280.0, p.kcal!!, 0.001)
        assertEquals(9.6, p.proteins!!, 0.001)
        assertNull(p.sugars)
        assertNull(DietMath.portion(pasta, null))
    }

    @Test fun totalCountsOnlyFoodsWithPortionAndValues() {
        val entries = listOf(
            DietEntry(1, Meal.LUNCH, 0, 80.0, pasta),
            DietEntry(2, Meal.SNACK, 0, 150.0, mela),
            DietEntry(3, Meal.DINNER, 0, null, pasta),
            DietEntry(4, Meal.DINNER, 0, 100.0, sconosciuto),
        )
        val t = DietMath.total(entries)
        assertEquals(358.0, t.nutrients.kcal!!, 0.001)
        assertEquals(15.0, t.nutrients.sugars!!, 0.001)
        assertEquals(2, t.counted)
        assertTrue(t.partial)
        assertFalse(DietMath.total(entries.take(2)).partial)
    }

    @Test fun weeklyDietShowsOnlyTheChosenDay() {
        val d = Diet(1, "Inverno", byWeekday = true, entries = listOf(
            DietEntry(1, Meal.BREAKFAST, 1, null, mela),
            DietEntry(2, Meal.BREAKFAST, 2, null, pasta),
        ))
        assertEquals(listOf("Mela"), d.day(1).map { it.food.name })
        assertEquals(listOf("Pasta"), d.day(2).map { it.food.name })
        val generic = d.copy(byWeekday = false)
        assertEquals(2, generic.day(5).size)
    }

    @Test fun todayShowsChosenDietsWithFoodForToday() {
        val saturday = java.time.LocalDate.of(2026, 11, 14) // sabato = 6
        val weekly = Diet(1, "Settimana", byWeekday = true, entries = listOf(DietEntry(1, Meal.LUNCH, 6, null, pasta)))
        val mondayOnly = Diet(2, "Lunedì", byWeekday = true, entries = listOf(DietEntry(2, Meal.LUNCH, 1, null, pasta)))
        val generic = Diet(3, "Generica", byWeekday = false, entries = listOf(DietEntry(3, Meal.SNACK, 0, null, mela)))
        val hidden = generic.copy(id = 4, showToday = false)
        val empty = Diet(5, "Vuota", byWeekday = false, entries = emptyList())
        assertEquals(listOf(1L, 3L), DietMath.forToday(listOf(weekly, mondayOnly, generic, hidden, empty), saturday).map { it.id })
    }

    @Test fun splittingAGenericDietCopiesItsFoodsToEveryDay() {
        val items = listOf(
            DietItemEntity(id = 10, dietId = 1, foodId = 1, meal = "LUNCH", grams = 80.0),
            DietItemEntity(id = 11, dietId = 1, foodId = 2, meal = "SNACK"),
        )
        val week = DietMath.spreadOverWeek(items)
        assertEquals(14, week.size)
        assertEquals((1..7).toSet(), week.map { it.weekday }.toSet())
        assertTrue(week.all { it.id == 0L })
        assertEquals(7, week.count { it.foodId == 1L && it.grams == 80.0 && it.meal == "LUNCH" })
    }

    @Test fun unknownMealNamesFallBackAndMissingFoodsAreSkipped() {
        val items = listOf(
            DietItemEntity(id = 1, dietId = 1, foodId = 1, meal = "BRUNCH"),
            DietItemEntity(id = 2, dietId = 1, foodId = 99, meal = "DINNER"),
        )
        val e = DietMath.entries(items, mapOf(1L to pasta))
        assertEquals(1, e.size)
        assertEquals(Meal.LUNCH, e[0].meal)
    }

    @Test fun numbersWithCommaOrDot() {
        assertEquals(12.5, DietMath.parseNumber("12,5")!!, 0.0)
        assertEquals(12.5, DietMath.parseNumber(" 12.5 ")!!, 0.0)
        assertNull(DietMath.parseNumber(""))
        assertNull(DietMath.parseNumber("abc"))
        assertNull(DietMath.parseNumber("-3"))
    }

    @Test fun openFoodFactsResultsAreRead() {
        val body = """{"hits":[
            {"code":"5201054017616","brands":["Fage"],"product_name":"Greek yogurt","product_name_it":"Yogurt greco","quantity":"170 g",
             "image_small_url":"https://images.openfoodfacts.org/x.jpg","ingredients_text_it":"Latte scremato, fermenti lattici vivi",
             "allergens_tags":["en:milk","it:PROTÉINES DE LAIT"],"nutriscore_grade":"a","nova_group":1,
             "nutriments":{"energy-kcal_100g":54,"proteins_100g":10.3,"fat_100g":0,"sugars_100g":3,"salt_100g":0.1}},
            {"code":"1","brands":"Marca A, Marca B","product_name":"Biscotti","nutriscore_grade":"unknown",
             "nutriments":{"energy-kj_100g":2092}},
            {"code":"2","product_name":"  "}
        ]}"""
        val r = OpenFoodFacts.parse(body, "it")
        assertEquals(2, r.size)
        val y = r[0]
        assertEquals("Yogurt greco", y.name)
        assertEquals("Fage", y.brand)
        assertEquals("5201054017616", y.barcode)
        assertEquals("milk", y.allergens)
        assertEquals("a", y.nutriScore)
        assertEquals(1, y.nova)
        assertEquals(54.0, y.kcal!!, 0.0)
        assertEquals(0.0, y.fat!!, 0.0)
        assertEquals("Latte scremato, fermenti lattici vivi", y.ingredients)
        val b = r[1]
        assertEquals("Marca A, Marca B", b.brand)
        assertEquals("", b.nutriScore)
        assertEquals(500.0, b.kcal!!, 0.1) // dai kJ
    }

    @Test fun searchTextCannotBecomeACommand() {
        assertEquals("yogurt greco 0", OpenFoodFacts.clean("""yogurt: greco "0%" (*)"""))
        assertEquals("en:italy", OpenFoodFacts.countryTag("IT"))
        assertEquals("en:united-kingdom", OpenFoodFacts.countryTag("GB"))
        assertNull(OpenFoodFacts.countryTag(""))
    }
}
