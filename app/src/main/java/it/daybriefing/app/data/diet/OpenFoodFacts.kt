package it.daybriefing.app.data.diet

import it.daybriefing.app.data.runLogged
import it.daybriefing.app.BuildConfig
import it.daybriefing.app.data.bodyText
import it.daybriefing.app.data.db.FoodEntity
import it.daybriefing.app.data.httpGet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.net.URLEncoder
import java.util.Locale

/**
 * Ricerca degli alimenti su Open Food Facts (banca dati libera, licenza ODbL, gratuita e senza chiave): si invia solo
 * il nome cercato, la lingua e il paese del telefono. Prima i prodotti venduti nel paese, poi in tutto il mondo.
 */
object OpenFoodFacts {
    private val json = Json { ignoreUnknownKeys = true }
    /** Open Food Facts chiede di identificare l'app con un contatto: quello pubblico di Daybriefing. */
    private val UA = "Daybriefing/${BuildConfig.VERSION_NAME} (Android; daybriefingSupport@gmail.com)"
    private const val PAGE = 20

    suspend fun search(query: String, locale: Locale = Locale.getDefault()): Result<List<FoodEntity>> = withContext(Dispatchers.IO) {
        runLogged("Ricerca degli alimenti non riuscita") {
            val words = clean(query)
            if (words.isEmpty()) return@runLogged emptyList()
            val lang = locale.language.ifEmpty { "en" }
            val country = countryTag(locale.country)
            val local = country?.let { fetch("$words countries_tags:\"$it\"", lang) }.orEmpty()
            local.ifEmpty { fetch(words, lang) }
        }
    }

    private suspend fun fetch(q: String, lang: String): List<FoodEntity> {
        val fields = "code,product_name,product_name_$lang,brands,quantity,serving_size,image_small_url,ingredients_text," +
            "ingredients_text_$lang,allergens_tags,nutriscore_grade,nova_group,nutriments"
        val url = "https://search.openfoodfacts.org/search?q=${URLEncoder.encode(q, "UTF-8")}&langs=$lang&page_size=$PAGE&fields=$fields"
        val headers = mapOf("User-Agent" to UA, "Accept" to "application/json")
        return parse(httpGet(url, readTimeout = 15_000, connectTimeout = 10_000, headers = headers) { it.bodyText().take(3_000_000) }, lang)
    }

    /** Solo lettere, cifre, spazi, apostrofi e trattini: il testo non deve diventare un comando della ricerca. */
    fun clean(query: String): String = query.replace(Regex("""[^\p{L}\p{N}\s'-]"""), " ").trim().replace(Regex("""\s+"""), " ")

    /** "IT" → "en:italy" (come Open Food Facts chiama i paesi). */
    fun countryTag(cc: String): String? {
        if (cc.length != 2) return null
        // Sigla non valida (Locale.Builder la rifiuta): paese sconosciuto.
        val region = runCatching { Locale.Builder().setRegion(cc).build() }.getOrNull() ?: return null
        val name = region.getDisplayCountry(Locale.ENGLISH).takeIf { it.isNotBlank() && !it.equals(cc, true) } ?: return null
        return "en:" + name.lowercase(Locale.ROOT).replace(Regex("""[^a-z]+"""), "-").trim('-')
    }

    /** Dal JSON della ricerca agli alimenti (logica pura, provata nei test). Senza nome il risultato si scarta. */
    fun parse(body: String, lang: String): List<FoodEntity> {
        val root = json.parseToJsonElement(body).jsonObject
        val hits = (root["hits"] ?: root["products"])?.jsonArray.orEmpty()
        return hits.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val name = (o.str("product_name_$lang") ?: o.str("product_name"))?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val n = o["nutriments"] as? JsonObject
            fun nut(key: String): Double? = n?.get(key)?.num()?.takeIf { it >= 0 }
            val kcal = nut("energy-kcal_100g") ?: nut("energy-kj_100g")?.let { it / 4.184 }
            FoodEntity(
                name = name,
                brand = o.list("brands").joinToString(", "),
                barcode = o.str("code").orEmpty(),
                imageUrl = o.str("image_small_url")?.takeIf { it.startsWith("https://") },
                quantity = o.str("quantity").orEmpty().trim(),
                servingSize = o.str("serving_size").orEmpty().trim(),
                ingredients = (o.str("ingredients_text_$lang") ?: o.str("ingredients_text")).orEmpty().trim(),
                allergens = o.list("allergens_tags").filter { it.startsWith("en:") }.map { it.removePrefix("en:") }.distinct().joinToString(","),
                nutriScore = o.str("nutriscore_grade")?.lowercase()?.takeIf { it.length == 1 && it[0] in 'a'..'e' }.orEmpty(),
                nova = (o["nova_group"] as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }?.takeIf { it in 1..4 },
                kcal = kcal,
                fat = nut("fat_100g"),
                saturatedFat = nut("saturated-fat_100g"),
                carbs = nut("carbohydrates_100g"),
                sugars = nut("sugars_100g"),
                fiber = nut("fiber_100g"),
                proteins = nut("proteins_100g"),
                salt = nut("salt_100g"),
            )
        }
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    /** Campo che può essere un testo ("a, b") o un elenco (["a", "b"]). */
    private fun JsonObject.list(key: String): List<String> = when (val v = this[key]) {
        is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
        is JsonPrimitive -> v.contentOrNull?.split(',')?.map { it.trim() }.orEmpty()
        else -> emptyList()
    }.filter { it.isNotEmpty() }

    private fun JsonElement.num(): Double? = (this as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.replace(',', '.')?.toDoubleOrNull() }
}
