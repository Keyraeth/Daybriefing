package it.daybriefing.app.data.diet

import it.daybriefing.app.data.db.DietItemEntity
import it.daybriefing.app.data.db.FoodEntity
import it.daybriefing.app.model.enumOrNull
import java.time.LocalDate

/** Pasti in cui si divide una dieta (ogni giorno li ha tutti). I nomi sono salvati nel database: non rinominarli. */
enum class Meal { BREAKFAST, LUNCH, SNACK, DINNER }

/** Un alimento in un pasto, con la porzione scelta. [weekday]: 1 = lunedì … 7 = domenica, 0 = dieta generica. */
data class DietEntry(val id: Long, val meal: Meal, val weekday: Int, val grams: Double?, val food: FoodEntity)

data class Diet(
    val id: Long,
    val name: String,
    val byWeekday: Boolean,
    val entries: List<DietEntry>,
    val showToday: Boolean = true,
    /** Ricette messe nei pasti (dal 01/12/2026). */
    val recipes: List<DietRecipe> = emptyList(),
) {
    /** Alimenti di un giorno (per la dieta generica [weekday] non conta). */
    fun day(weekday: Int): List<DietEntry> = if (byWeekday) entries.filter { it.weekday == weekday } else entries

    /** Ricette di un giorno (per la dieta generica [weekday] non conta). */
    fun recipesOn(weekday: Int): List<DietRecipe> = if (byWeekday) recipes.filter { it.weekday == weekday } else recipes
}

/** Valori di una porzione o di un totale. null = nessun alimento con quel valore. */
data class Nutrients(
    val kcal: Double? = null,
    val proteins: Double? = null,
    val carbs: Double? = null,
    val sugars: Double? = null,
    val fat: Double? = null,
    val fiber: Double? = null,
    val salt: Double? = null,
)

/** Totale di più alimenti: [counted] su [count] hanno grammi e calorie (gli altri non entrano nel conto). */
data class NutritionTotal(val nutrients: Nutrients, val counted: Int, val count: Int) {
    val partial: Boolean get() = counted < count
}

/** Conti della dieta (logica pura, provata nei test). I valori degli alimenti sono per 100 g. */
object DietMath {
    fun portion(food: FoodEntity, grams: Double?): Nutrients? {
        if (grams == null || grams <= 0) return null
        fun p(v: Double?) = v?.let { it * grams / 100.0 }
        return Nutrients(p(food.kcal), p(food.proteins), p(food.carbs), p(food.sugars), p(food.fat), p(food.fiber), p(food.salt))
    }

    fun total(entries: List<DietEntry>): NutritionTotal {
        val portions = entries.mapNotNull { e -> portion(e.food, e.grams) }
        fun sum(pick: (Nutrients) -> Double?): Double? = portions.mapNotNull(pick).takeIf { it.isNotEmpty() }?.sum()
        return NutritionTotal(
            nutrients = Nutrients(sum { it.kcal }, sum { it.proteins }, sum { it.carbs }, sum { it.sugars }, sum { it.fat }, sum { it.fiber }, sum { it.salt }),
            counted = portions.count { it.kcal != null },
            count = entries.size,
        )
    }

    fun entries(items: List<DietItemEntity>, foods: Map<Long, FoodEntity>): List<DietEntry> =
        items.mapNotNull { i ->
            val food = foods[i.foodId] ?: return@mapNotNull null
            DietEntry(i.id, enumOrNull<Meal>(i.meal) ?: Meal.LUNCH, i.weekday, i.grams, food)
        }

    /**
     * Da dieta generica a dieta per giorni: ogni alimento viene copiato in tutti i 7 giorni, così si parte da ciò che
     * c'era e si cambia solo quello che serve.
     */
    fun spreadOverWeek(items: List<DietItemEntity>): List<DietItemEntity> =
        (1..7).flatMap { day -> items.filter { it.weekday == 0 }.map { it.copy(id = 0, weekday = day) } }

    /** Diete da mostrare in Oggi: quelle scelte che hanno qualcosa da mangiare (alimenti o ricette) nel giorno [date]. */
    fun forToday(diets: List<Diet>, date: LocalDate): List<Diet> = diets.filter {
        val w = date.dayOfWeek.value
        it.showToday && (it.day(w).isNotEmpty() || it.recipesOn(w).isNotEmpty())
    }

    /** "12,5" o "12.5" → 12.5; vuoto o non valido → null. */
    fun parseNumber(raw: String): Double? = raw.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() }
}
