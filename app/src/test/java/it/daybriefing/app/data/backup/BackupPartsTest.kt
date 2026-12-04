package it.daybriefing.app.data.backup

import it.daybriefing.app.data.theme.AppTheme
import it.daybriefing.app.data.theme.ThemeFont
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupPartsTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun file(parts: List<String>?, health: Boolean) = BackupFile(
        version = 1, createdAt = 0, parts = parts, cities = emptyList(), useGps = false,
        settings = BackupSettings("DYNAMIC", "", "", false, 0, false, 0, false),
        includesMedicines = health, deadlines = emptyList(), medicines = emptyList(), intakes = emptyList(),
        tasks = emptyList(), completions = emptyList(), newsSources = emptyList(),
    )

    @Test fun fullBackupLeavesHealthOutUnlessChosen() {
        val noHealth = BackupPart.full(includeHealth = false)
        assertFalse(noHealth.any { it.health })
        assertTrue(BackupPart.THEMES in noHealth)
        assertEquals(BackupPart.entries.toSet(), BackupPart.full(includeHealth = true))
    }

    /**
     * Un file senza l'elenco delle parti non contiene niente da ripristinare (scelta dell'utente del 24/11/2026: prima
     * valeva «tutto tranne i temi»). Non ci arriva comunque: la lettura lo rifiuta (`BackupFormatTest`).
     */
    @Test fun fileWithoutPartsContainsNothing() {
        assertTrue(file(parts = null, health = true).includedParts().isEmpty())
        assertTrue(file(parts = null, health = false).includedParts().isEmpty())
    }

    /** Le parti di salute ci sono solo se il file le elenca, qualunque cosa dica il vecchio `includesMedicines`. */
    @Test fun healthPartsOnlyWhenListed() {
        assertEquals(setOf(BackupPart.NOTES), file(parts = listOf("NOTES"), health = true).includedParts())
        assertEquals(setOf(BackupPart.MOOD), file(parts = listOf("MOOD"), health = false).includedParts())
    }

    @Test fun shoppingAndDietsSurviveTheFileRoundTrip() {
        val l = BShoppingList(3, "Settimana", 20_000, 1_700_000_000_000, 1L, "receipt-a.jpg")
        val i = BShoppingItem(3, "Latte", "item-b.jpg", 129, true, 0, 2L)
        val photo = BAudio("item-b.jpg", "AAEC")
        val food = BFood(7, "Yogurt greco", brand = "Fage", barcode = "520", kcal = 54.0, proteins = 10.3, createdAt = 1L)
        val d = BDiet(1, "Inverno", byWeekday = true, createdAt = 1L)
        val di = BDietItem(1, 7, "BREAKFAST", 2, 150.0, 0, 1L)
        val r = BRecipe(4, "Pasta con la salsa", 2, "Cuoci la pasta.", "item-r.jpg", 1L)
        val ri = BRecipeIngredient(4, "Pasta", "320 g", "item-p.jpg", 0)
        val dr = BDietRecipe(1, 4, "LUNCH", 3, 0, 1L)
        val f = file(parts = listOf("SHOPPING", "DIETS"), health = false).copy(
            shoppingLists = listOf(l), shoppingItems = listOf(i), shoppingPhotos = listOf(photo),
            foods = listOf(food), diets = listOf(d), dietItems = listOf(di),
            recipes = listOf(r), recipeIngredients = listOf(ri), dietRecipes = listOf(dr),
        )
        val back = json.decodeFromString(BackupFile.serializer(), json.encodeToString(BackupFile.serializer(), f))
        assertEquals(listOf(l), back.shoppingLists)
        assertEquals(listOf(i), back.shoppingItems)
        assertEquals(listOf(photo), back.shoppingPhotos)
        assertEquals(listOf(food), back.foods)
        assertEquals(listOf(d), back.diets)
        assertEquals(listOf(di), back.dietItems)
        assertEquals(listOf(r), back.recipes)
        assertEquals(listOf(ri), back.recipeIngredients)
        assertEquals(listOf(dr), back.dietRecipes)
        assertEquals(setOf(BackupPart.SHOPPING, BackupPart.DIETS), back.includedParts())
        assertEquals(listOf("shopping_lists", "shopping_items"), BackupPart.tables(BackupPart.SHOPPING))
        assertEquals(setOf("diets", "diet_items", "foods", "recipes", "recipe_ingredients", "diet_recipes"), BackupPart.tables(BackupPart.DIETS).toSet())
        // Nel backup completo ci sono anche loro.
        assertTrue(BackupPart.SHOPPING in BackupPart.full(includeHealth = false) && BackupPart.DIETS in BackupPart.full(includeHealth = false))
    }

    @Test fun loyaltyCardsAndListStoreSurviveTheFileRoundTrip() {
        val l = BShoppingList(3, "", null, null, 1L, null, store = "Esselunga")
        val card = BLoyaltyCard("Esselunga", "4006381333931", "EAN_13", "item-f.jpg", null, "Fidaty", 5L)
        val photo = BAudio("item-f.jpg", "AAEC")
        val f = file(parts = listOf("SHOPPING", "LOYALTY"), health = false).copy(shoppingLists = listOf(l), loyaltyCards = listOf(card), loyaltyPhotos = listOf(photo))
        val back = json.decodeFromString(BackupFile.serializer(), json.encodeToString(BackupFile.serializer(), f))
        assertEquals(listOf(l), back.shoppingLists)
        assertEquals(listOf(card), back.loyaltyCards)
        assertEquals(listOf(photo), back.loyaltyPhotos)
        assertEquals(setOf(BackupPart.SHOPPING, BackupPart.LOYALTY), back.includedParts())
        assertEquals(listOf("loyalty_cards"), BackupPart.tables(BackupPart.LOYALTY))
    }

    @Test fun newsHistorySurvivesTheFileRoundTrip() {
        val h = BHistory("https://x.it/a", "Titolo", "Il Post", null, 1L, 2L, "PAGE\thttps://x.it/feed\t\tIl Post")
        val f = file(parts = listOf("NEWS_HISTORY"), health = false).copy(newsHistory = listOf(h))
        val back = json.decodeFromString(BackupFile.serializer(), json.encodeToString(BackupFile.serializer(), f))
        assertEquals(listOf(h), back.newsHistory)
        assertEquals(setOf(BackupPart.NEWS_HISTORY), back.includedParts())
        assertEquals(listOf("news_history"), BackupPart.tables(BackupPart.NEWS_HISTORY))
    }

    @Test fun parcelsSurviveTheFileRoundTripInTheMoneyPart() {
        val p = BParcel("1Z999AA10123456784", "ups", null, "Scarpe", "TRANSIT", """[{"at":1,"text":"In transito"}]""", 5L, 1L, null)
        val f = file(parts = listOf("MONEY"), health = false).copy(parcels = listOf(p))
        val back = json.decodeFromString(BackupFile.serializer(), json.encodeToString(BackupFile.serializer(), f))
        assertEquals(listOf(p), back.parcels)
        assertTrue("parcels" in BackupPart.tables(BackupPart.MONEY))
    }

    @Test fun chosenPartsAreReadBackAndUnknownNamesIgnored() {
        val f = file(parts = listOf("WEATHER", "CYCLE", "NEWS", "MONEY", "SOMETHING_NEW"), health = false)
        assertEquals(setOf(BackupPart.WEATHER, BackupPart.CYCLE, BackupPart.NEWS, BackupPart.MONEY), f.includedParts())
    }

    @Test fun onlyTablesOfChosenPartsAreCleared() {
        // Meteo, temi e impostazioni non stanno nel database: nessuna tabella da svuotare.
        assertTrue(BackupPart.tables(BackupPart.WEATHER).isEmpty())
        assertTrue(BackupPart.tables(BackupPart.THEMES).isEmpty())
        // Ogni tabella appartiene a una sola parte.
        val all = BackupPart.entries.flatMap { BackupPart.tables(it) }
        assertEquals(all.size, all.toSet().size)
        assertTrue("medicine_intakes" in BackupPart.tables(BackupPart.MEDICINES))
    }

    @Test fun themesSurviveTheFileRoundTrip() {
        val t = AppTheme("custom-1", "Mio", false, 1, 2, 3, 4, 5, 6, font = ThemeFont.MONO)
        val f = file(parts = listOf("THEMES"), health = false).copy(themes = listOf(t), themeLightId = "custom-1")
        val back = json.decodeFromString(BackupFile.serializer(), json.encodeToString(BackupFile.serializer(), f))
        assertEquals(listOf(t), back.themes)
        assertEquals("custom-1", back.themeLightId)
        assertEquals(setOf(BackupPart.THEMES), back.includedParts())
    }

    @Test fun oldFileWithoutNewFieldsStillReads() {
        val old = """{"version":1,"createdAt":0,"parts":["WEATHER","SETTINGS"],"cities":[],"useGps":true,
            "settings":{"orderMode":"DYNAMIC","manualOrder":"","weights":"","remindersEnabled":false,"remindersMinute":0,"morningEnabled":false,"morningMinute":0,"birthdaysEnabled":false},
            "includesMedicines":false,"deadlines":[],"medicines":[],"intakes":[],"tasks":[],"completions":[],"newsSources":[]}"""
        val f = json.decodeFromString(BackupFile.serializer(), old)
        assertTrue(f.themes.isEmpty())
        assertEquals(setOf(BackupPart.WEATHER, BackupPart.SETTINGS), f.includedParts())
    }
}
