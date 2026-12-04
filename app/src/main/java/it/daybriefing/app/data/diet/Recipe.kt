package it.daybriefing.app.data.diet

import it.daybriefing.app.data.shopping.NewShoppingItem
import java.text.Normalizer
import java.util.Locale

/** Ingrediente di una ricetta: nome, quantità scritta a mano ("320 g", "q.b.") e foto facoltativa. */
data class RecipeIngredient(val id: Long, val name: String, val quantity: String = "", val photo: String? = null)

/**
 * Ricetta dell'utente (Spese › Lista della spesa › Ricette). [servings] = per quante persone (null = non detto);
 * [photo] = foto nella cartella delle foto della spesa.
 */
data class Recipe(
    val id: Long,
    val name: String,
    val servings: Int? = null,
    val steps: String = "",
    val photo: String? = null,
    val ingredients: List<RecipeIngredient> = emptyList(),
    val createdAt: Long = 0,
    /** Ricetta di un'altra persona del gruppo ("gruppo|persona", 01/12/2026); null = mia. Quelle degli altri si guardano soltanto. */
    val owner: String? = null,
    /** Nome di chi la condivide (solo per le ricette degli altri). */
    val ownerName: String? = null,
) {
    val mine: Boolean get() = owner == null

    /** Unica anche tra telefoni diversi: gli id delle ricette degli altri possono coincidere con i miei. */
    val key: String get() = keyOf(id, owner)

    companion object {
        fun keyOf(id: Long, owner: String? = null) = "${owner ?: "me"}#$id"
    }
}

/** Ricetta messa in un pasto di una dieta. [weekday]: 1 = lunedì … 7 = domenica, 0 = dieta generica. */
data class DietRecipe(val id: Long, val meal: Meal, val weekday: Int, val recipe: Recipe)

/** Ricerca e riconoscimento delle ricette (logica pura, provata in `RecipeTest`). */
object RecipeMath {
    private val accents = "\\p{Mn}+".toRegex()
    private val spaces = "\\s+".toRegex()

    /** Testo da confrontare: minuscolo, senza accenti, spazi in più tolti ("  Caffè " → "caffe"). */
    fun key(s: String): String =
        Normalizer.normalize(s.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(accents, "").replace(spaces, " ")

    private fun words(s: String) = key(s).split(' ').filter { it.isNotEmpty() }

    /**
     * Stesso alimento: le parole di uno sono l'inizio di quelle dell'altro ("Pasta" = "Pasta di semola Barilla",
     * "Pomodori pelati" = "Pomodori"). Parole intere: "Pasta" non è "Pastasciutta", "Pomodoro" non è "Pomodori".
     */
    fun sameFood(a: String, b: String): Boolean {
        val wa = words(a)
        val wb = words(b)
        if (wa.isEmpty() || wb.isEmpty()) return false
        val (short, long) = if (wa.size <= wb.size) wa to wb else wb to wa
        return long.subList(0, short.size) == short
    }

    private val toTasteWords = setOf("qb", "quantobasta", "apiacere", "totaste", "asneeded", "asrequired")

    /** Quantità «q.b.», «q. b.» (o simili): l'ingrediente non serve per riconoscere la ricetta in un pasto. */
    fun toTaste(quantity: String): Boolean = key(quantity).replace(".", "").replace(" ", "") in toTasteWords

    /** Ricette con [query] nel nome o in un ingrediente; vuota = tutte. */
    fun search(query: String, recipes: List<Recipe>): List<Recipe> {
        val q = key(query)
        if (q.isEmpty()) return recipes
        return recipes.filter { r -> q in key(r.name) || r.ingredients.any { q in key(it.name) } }
    }

    /**
     * Ricette che un pasto fatto di [foodNames] contiene: ci sono tutti i loro ingredienti, tranne quelli «q.b.».
     * Servono almeno due ingredienti veri: con uno solo ("Pasta in bianco") ogni pasto con la pasta sembrerebbe lei.
     * [exclude] = ricette già messe in quel pasto.
     */
    fun recognize(foodNames: List<String>, recipes: List<Recipe>, exclude: Set<Long> = emptySet()): List<Recipe> =
        recipes.filter { r ->
            if (r.id in exclude) return@filter false
            val main = r.ingredients.filter { !toTaste(it.quantity) && key(it.name).isNotEmpty() }
            main.size >= 2 && main.all { i -> foodNames.any { sameFood(i.name, it) } }
        }

    /** Ricette riconosciute negli alimenti di un pasto della dieta [d] nel giorno [weekday]. */
    fun recognizedIn(d: Diet, weekday: Int, meal: Meal, recipes: List<Recipe>): List<Recipe> {
        val foods = d.day(weekday).filter { it.meal == meal }.map { it.food.name }
        if (foods.isEmpty()) return emptyList()
        val already = d.recipesOn(weekday).filter { it.meal == meal }.map { it.recipe.id }.toSet()
        return recognize(foods, recipes, already)
    }

    /** Articoli per la lista della spesa di una ricetta: nome con la quantità ("Pasta (320 g)") e la foto. */
    fun shoppingItems(r: Recipe): List<NewShoppingItem> = r.ingredients.filter { it.name.isNotBlank() }.map { i ->
        val q = i.quantity.trim()
        NewShoppingItem(if (q.isEmpty() || toTaste(q)) i.name.trim() else "${i.name.trim()} ($q)", i.photo)
    }

    /**
     * Nomi per la lista della spesa di tutta la dieta: gli alimenti e gli ingredienti delle ricette dei pasti. Senza
     * quantità: per più giorni non si possono sommare. I doppioni li toglie la lista ([it.daybriefing.app.data.shopping.ShoppingMath.distinctItems]).
     */
    fun dietShoppingNames(d: Diet): List<String> =
        d.entries.map { it.food.name } + d.recipes.flatMap { dr -> dr.recipe.ingredients.map { it.name } }
}
