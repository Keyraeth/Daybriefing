package it.daybriefing.app.sharing

import it.daybriefing.app.data.db.FoodEntity
import it.daybriefing.app.data.diet.Diet
import it.daybriefing.app.data.diet.DietEntry
import it.daybriefing.app.data.diet.DietMath
import it.daybriefing.app.data.diet.DietRecipe
import it.daybriefing.app.data.diet.Meal
import it.daybriefing.app.data.diet.Recipe
import it.daybriefing.app.data.diet.RecipeIngredient
import it.daybriefing.app.data.parcels.Carriers
import it.daybriefing.app.data.parcels.Parcel
import it.daybriefing.app.data.parcels.ParcelStatus
import it.daybriefing.app.data.parcels.TrackEvent
import it.daybriefing.app.data.prices.PriceItem
import it.daybriefing.app.data.prices.PricePoint
import it.daybriefing.app.data.shopping.LoyaltyCard
import it.daybriefing.app.data.shopping.ShoppingItem
import it.daybriefing.app.data.shopping.ShoppingList
import it.daybriefing.app.data.health.Mood
import it.daybriefing.app.data.health.Period
import it.daybriefing.app.data.notes.CanvasText
import it.daybriefing.app.data.notes.Drawing
import it.daybriefing.app.data.notes.Note
import it.daybriefing.app.data.notes.Stroke
import it.daybriefing.app.data.sharing.AreaPayload
import it.daybriefing.app.data.sharing.PeerTodayMath
import it.daybriefing.app.data.sharing.SBirthday
import it.daybriefing.app.data.sharing.SDeadline
import it.daybriefing.app.data.sharing.SIntake
import it.daybriefing.app.data.sharing.SMedicine
import it.daybriefing.app.data.sharing.SMood
import it.daybriefing.app.data.sharing.SPeriod
import it.daybriefing.app.data.sharing.SRecipe
import it.daybriefing.app.data.sharing.SShopList
import it.daybriefing.app.data.sharing.STaskDef
import it.daybriefing.app.data.sharing.STodo
import it.daybriefing.app.data.sharing.SharedArea
import it.daybriefing.app.data.sharing.SharedCodec
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.Intake
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.model.SectionType
import it.daybriefing.app.model.TaskDef
import it.daybriefing.app.model.Todo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class PeerTodayTest {
    private val today = LocalDate.of(2026, 11, 13)

    /** Il pacchetto passa dal JSON (come sul server) prima di essere letto. */
    private fun roundTrip(p: it.daybriefing.app.data.sharing.AreaPayload) = SharedCodec.decode(SharedCodec.encode(p))!!

    @Test
    fun dosesAreRecomputedForTheViewersDay() {
        val med = Medicine(7, "Vitamina D", "1 compressa", listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)), addedAt = LocalDateTime.of(2026, 1, 1, 7, 0))
        val intakes = listOf(Intake(7, today, LocalTime.of(8, 0), Instant.EPOCH), Intake(7, today.minusDays(1), LocalTime.of(20, 0), Instant.EPOCH))
        val p = roundTrip(SharedCodec.medicines(listOf(med), intakes, today))

        val d = PeerTodayMath.compute(mapOf(SharedArea.MEDICINES to p), today, LocalTime.of(12, 0))
        assertEquals(listOf(true, false), d.doses.map { it.taken })
        // Il giorno dopo le dosi ripartono da zero, anche se il telefono dell'altra persona non ha ancora rimandato nulla.
        val tomorrow = PeerTodayMath.compute(mapOf(SharedArea.MEDICINES to p), today.plusDays(1), LocalTime.of(7, 0))
        assertTrue(tomorrow.doses.none { it.taken })
        assertEquals(listOf(SectionType.MEDICINES), d.sections)
    }

    @Test
    fun tasksAndTodosFollowTheTodayRules() {
        val defs = listOf(TaskDef(1, "Leggere", createdOn = today.minusDays(10)))
        val history = mapOf(today to setOf(1L), today.minusDays(100) to setOf(1L))
        val todos = listOf(
            Todo(10, "Chiamare il dentista", today.minusDays(2)), // rimasta indietro
            Todo(11, "Spesa", today, done = true), // fatta oggi
            Todo(12, "Bollette", today.plusDays(3)), // prossimi giorni
        )
        val p = roundTrip(SharedCodec.tasks(defs, history, 5, todos, mapOf(11L to today.toEpochDay()), today))
        assertEquals(1, p.taskDone!!.size) // lo storico vecchio non parte

        val d = PeerTodayMath.compute(mapOf(SharedArea.TASKS to p), today, LocalTime.of(9, 0))
        assertEquals(listOf(true), d.tasks.map { it.done })
        assertEquals(setOf(10L, 11L), d.todos.map { it.id }.toSet())
        assertEquals(listOf(12L), d.upcomingTodos.map { it.id })
        assertEquals(5, d.taskRun)
        // Il giorno dopo la cosa fatta oggi non compare più, quella rimasta indietro sì.
        val next = PeerTodayMath.compute(mapOf(SharedArea.TASKS to p), today.plusDays(1), LocalTime.of(9, 0))
        assertEquals(listOf(10L), next.todos.map { it.id })
        assertFalse(next.tasks.single().done)
    }

    @Test
    fun deadlinesMoodCycleAndOnlySharedSections() {
        val deadlines = SharedCodec.deadlines(listOf(Deadline(1, "Bollo auto", today.plusDays(1), notifyDaysBefore = 7)), emptyList())
        val mood = SharedCodec.moods(mapOf(today to Mood(today, 4), today.minusDays(200) to Mood(today.minusDays(200), 1)), today)
        val cycle = SharedCodec.cycle(listOf(Period(1, today.minusDays(3), null)))
        val d = PeerTodayMath.compute(
            mapOf(SharedArea.DEADLINES to roundTrip(deadlines), SharedArea.MOOD to roundTrip(mood), SharedArea.CYCLE to roundTrip(cycle)),
            today, LocalTime.of(10, 0),
        )
        assertEquals(listOf("Bollo auto"), d.visibleDeadlines.map { it.title })
        assertEquals(4, d.moodToday?.level)
        assertEquals(4, d.cycle?.dayOfCycle)
        assertEquals(setOf(SectionType.DEADLINES, SectionType.MOOD, SectionType.CYCLE), d.sections.toSet())
        assertFalse(d.hasMoney)

        val nothing = PeerTodayMath.compute(emptyMap(), today)
        assertTrue(nothing.sections.isEmpty())
        assertNull(nothing.cycle)
    }

    @Test
    fun drawingsTravelCompressedAndComeBackTheSame() {
        val random = java.util.Random(1)
        // Un disegno "pieno": 300 tratti da 100 punti, più una scritta, su foglio giallo.
        val strokes = (0 until 300).map { _ ->
            Stroke(color = -16777216, width = 4f, points = (0 until 200).map { _ -> random.nextFloat() * 400f })
        }
        val drawing = Drawing(strokes, listOf(CanvasText(10.04f, 20f, "Ciao", -16777216)), paper = 0xFFFFF4B8.toInt())
        val raw = kotlinx.serialization.json.Json.encodeToString(Drawing.serializer(), drawing).length
        val bytes = SharedCodec.encodeDrawing(drawing)
        assertTrue("compresso: ${bytes.size} su $raw", bytes.size < raw / 2)
        assertTrue(bytes.size < 700_000) // ben sotto il limite di un documento anche dopo cifratura e base64

        val back = SharedCodec.decodeDrawing(bytes)!!
        assertEquals(drawing.paper, back.paper)
        assertEquals(300, back.strokes.size)
        assertEquals(drawing.strokes[5].points[7], back.strokes[5].points[7], 0.051f) // arrotondato al decimo
        assertEquals("Ciao", back.texts.single().text)
    }

    @Test
    fun onlySharedNotesSendTheirDrawings() {
        val sketch = Drawing(listOf(Stroke(0, 3f, points = listOf(1f, 2f, 3f, 4f))))
        val notes = listOf(
            Note(id = 1, title = "Schizzo", drawing = sketch),
            Note(id = 2, title = "Solo testo", plain = "ciao"),
        )
        assertEquals(setOf(1L), SharedCodec.drawingsOf(notes).keys)
    }

    @Test
    fun shoppingDietParcelsAndPricesTravelWithoutPrivateBits() {
        val zone = java.time.ZoneId.of("Europe/Rome")
        val noon = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val day = 24 * 60 * 60 * 1000L
        fun item(id: Long, bought: Boolean) = ShoppingItem(id, 1, "Latte $id", photo = "foto.jpg", priceCents = 150, bought = bought)
        val lists = listOf(
            ShoppingList(1, "Domani", today.plusDays(1), null, 1, listOf(item(1, false), item(2, true)), receiptPhoto = "s.jpg"),
            ShoppingList(2, "Fatta oggi", null, noon - 3_600_000, 2, listOf(item(3, true))),
            ShoppingList(3, "Fatta ieri", null, noon - day, 3, listOf(item(4, true))),
            ShoppingList(4, "Vecchia", null, noon - 10 * day, 4, emptyList()),
        )
        val shop = roundTrip(SharedCodec.shopping(lists, "EUR", noon))
        assertEquals(listOf(1L, 2L, 3L), shop.shopping!!.map { it.id }) // le vecchie non partono

        val food = FoodEntity(id = 9, name = "Riso", kcal = 350.0, photo = "riso.jpg")
        val diets = SharedCodec.diets(
            listOf(
                Diet(1, "Mia", byWeekday = false, entries = listOf(DietEntry(1, Meal.LUNCH, 0, 80.0, food))),
                Diet(2, "Nascosta", byWeekday = false, entries = listOf(DietEntry(2, Meal.DINNER, 0, null, food)), showToday = false),
            ),
        )
        assertEquals(listOf("Mia"), diets.diets!!.map { it.name })

        fun parcel(id: Long, delivered: Long?) = Parcel(
            id, "123456789012", Carriers.byId("brt"), null, "Scarpe", if (delivered != null) ParcelStatus.DELIVERED else ParcelStatus.TRANSIT,
            listOf(TrackEvent(noon, "In viaggio", ParcelStatus.TRANSIT)), noon, 0, 0, delivered,
        )
        val parcels = roundTrip(SharedCodec.parcels(listOf(parcel(1, null), parcel(2, noon - 60_000), parcel(3, noon - day)), noon))
        assertFalse(SharedCodec.encode(parcels).decodeToString().contains("123456789012")) // il numero resta sul telefono

        val price = PriceItem(
            1, "https://negozio.it/p/1?ref=segreto", "Cuffie", null, "Amazon", "EUR", 4999, 5500, true, noon, 0, 0,
            listOf(PricePoint(1, 6999), PricePoint(2, 4999)),
        )
        val prices = roundTrip(SharedCodec.prices(listOf(price)))
        assertFalse(SharedCodec.encode(prices).decodeToString().contains("negozio.it"))

        val loyalty = roundTrip(
            SharedCodec.loyalty(
                listOf(
                    LoyaltyCard(1, "Esselunga", "4006381333931", "EAN_13", "front.jpg", null, "PIN 1234"),
                    LoyaltyCard(2, "coop", "77"),
                    LoyaltyCard(3, "Lidl", "88", owner = "g|anna"), // di un'altra persona: non riparte
                ),
            ),
        )
        val sent = SharedCodec.encode(loyalty).decodeToString()
        assertFalse(sent.contains("PIN") || sent.contains("front.jpg") || sent.contains("Lidl")) // nota e foto restano sul telefono

        val d = PeerTodayMath.compute(
            mapOf(
                SharedArea.SHOPPING to shop, SharedArea.DIET to roundTrip(diets), SharedArea.PARCELS to parcels, SharedArea.PRICES to prices,
                SharedArea.LOYALTY to loyalty,
            ),
            today, LocalTime.of(12, 0), zone,
        )
        // Carte fedeltà: per negozio, con numero e tipo di codice per mostrarle alla cassa; mai "mie" per chi guarda.
        assertEquals(listOf("coop", "Esselunga"), d.loyalty!!.map { it.store })
        assertEquals("EAN_13", d.loyalty!!.last().format)
        assertEquals("4006381333931", d.loyalty!!.last().number)
        assertTrue(d.loyalty!!.none { it.mine })
        // Spesa: quella ancora da fare e quella fatta oggi (non quella di ieri); senza foto.
        assertEquals(listOf(1L, 2L), d.shopping!!.map { it.id })
        assertTrue(d.shopping!!.flatMap { it.items }.all { it.photo == null })
        assertEquals(350.0 * 80 / 100, DietMath.total(d.diets!!.single().day(today.dayOfWeek.value)).nutrients.kcal!!, 0.01)
        // Spedizioni: in viaggio e consegnata oggi; il corriere torna, il numero no.
        assertEquals(listOf(1L, 2L), d.parcels!!.map { it.id })
        assertEquals("BRT", d.parcels!!.first().carrier?.name)
        assertEquals("", d.parcels!!.first().number)
        // Prodotti: la freccia del calo (-20 €) e la soglia raggiunta.
        assertEquals(-2000L, d.prices!!.single().change)
        assertTrue(d.prices!!.single().targetReached)
        assertFalse(d.isEmpty)
        assertTrue(PeerTodayMath.compute(emptyMap(), today).isEmpty)
    }

    /**
     * Ricette (01/12/2026): tutte le mie, senza foto, con ingredienti e procedimento; quella nel pasto di una dieta
     * condivisa ha la stessa chiave di quella ricevuta, così chi guarda la apre dal pasto.
     */
    @Test
    fun recipesTravelWithoutPhotosAndOpenFromTheDiet() {
        val pasta = Recipe(
            5, " Pasta con la salsa ", servings = 2, steps = "Cuoci la pasta.", photo = "ricetta.jpg",
            ingredients = listOf(RecipeIngredient(1, "Pasta", "320 g", "pasta.jpg"), RecipeIngredient(2, " ", "1"), RecipeIngredient(3, "Basilico", "q.b.")),
        )
        val theirs = Recipe(6, "Zuppa", owner = "g|anna") // di un'altra persona: non riparte
        val sent = roundTrip(SharedCodec.recipes(listOf(theirs, pasta, Recipe(7, "  "))))
        val text = SharedCodec.encode(sent).decodeToString()
        assertFalse(text.contains(".jpg") || text.contains("Zuppa"))
        val diet = Diet(1, "Dieta", byWeekday = false, entries = emptyList(), recipes = listOf(DietRecipe(9, Meal.LUNCH, 0, pasta)))

        val d = PeerTodayMath.compute(mapOf(SharedArea.RECIPES to sent, SharedArea.DIET to roundTrip(SharedCodec.diets(listOf(diet)))), today)
        val r = d.recipes!!.single()
        assertEquals("Pasta con la salsa", r.name)
        assertEquals(2, r.servings)
        assertEquals("Cuoci la pasta.", r.steps)
        assertEquals(listOf("Pasta" to "320 g", "Basilico" to "q.b."), r.ingredients.map { it.name to it.quantity })
        assertTrue(r.photo == null && r.ingredients.all { it.photo == null } && !r.mine)
        // Nel pasto è una ricetta, non un alimento, e si trova tra quelle ricevute.
        val inMeal = d.diets!!.single()
        assertTrue(inMeal.entries.isEmpty())
        assertEquals(r.key, inMeal.recipes.single().recipe.key)
        assertEquals(Meal.LUNCH, inMeal.recipes.single().meal)
        assertFalse(d.isEmpty)
        // Persone impossibili non passano; un'app di prima (senza l'id nel pasto) vede un alimento.
        assertNull(PeerTodayMath.compute(mapOf(SharedArea.RECIPES to AreaPayload(recipes = listOf(SRecipe(1, "X", servings = 5000)))), today).recipes!!.single().servings)
        val old = AreaPayload(diets = roundTrip(SharedCodec.diets(listOf(diet))).diets!!.map { s -> s.copy(entries = s.entries.map { it.copy(recipe = null) }) })
        assertEquals(pasta.name, PeerTodayMath.compute(mapOf(SharedArea.DIET to old), today).diets!!.single().entries.single().food.name)
    }

    /** Tante ricette lunghe: il pacchetto resta sotto il limite del server, le prime per nome partono. */
    @Test
    fun recipesStayUnderTheServerLimit() {
        val many = (1..200).map { Recipe(it.toLong(), "Ricetta %03d".format(it), steps = "è".repeat(20_000)) }
        val p = SharedCodec.recipes(many)
        assertTrue(SharedCodec.encode(p).size < SharedCodec.MAX_RECIPE_BYTES + 1_000)
        assertTrue(p.recipes!!.size in 1 until 200)
        assertEquals("Ricetta 001", p.recipes!!.first().name)
        assertEquals(SharedCodec.MAX_RECIPE_STEPS, p.recipes!!.first().steps.length)
    }

    /**
     * Revisione, punto 52: i dati arrivano dal telefono di un'altra persona (un'altra versione dell'app, o un'app
     * modificata) e non si possono dare per buoni. Un orario oltre le 24 ore, una data fuori da ogni calendario, un
     * compleanno al mese 13 o un umore «9» chiudevano l'app di chi guarda: ora si scarta solo la voce che non si legge.
     */
    @Test
    fun malformedDataFromTheOtherPersonIsSkippedNotFatal() {
        val t = today.toEpochDay()
        val huge = Long.MAX_VALUE / 2
        val areas = mapOf(
            SharedArea.DEADLINES to AreaPayload(
                deadlines = listOf(SDeadline("Bollo", t + 1, 7), SDeadline("Rotta", huge, 7)),
                birthdays = listOf(
                    SBirthday("Anna", today.monthValue, today.dayOfMonth), SBirthday("Mese 13", 13, 1), SBirthday("Giorno 0", 5, 0),
                    SBirthday("Giorno 40", 5, 40),
                ),
            ),
            SharedArea.TASKS to AreaPayload(
                taskDefs = listOf(STaskDef(1, "Leggere", created = t - 5), STaskDef(2, "Rotta", created = huge)),
                todos = listOf(
                    STodo(10, "Buona", t, minute = 9 * 60), STodo(11, "Ora 25", t, minute = 25 * 60), STodo(12, "Negativa", t, minute = -5),
                    STodo(13, "Data rotta", -huge), STodo(14, "Fatta rotta", t, doneDay = huge),
                ),
            ),
            SharedArea.MEDICINES to AreaPayload(
                medicines = listOf(
                    SMedicine(7, "Buona", "1", times = listOf(8 * 60, 3000), start = t - 10),
                    SMedicine(8, "Inizio rotto", "1", times = listOf(8 * 60), start = huge),
                ),
                intakes = listOf(SIntake(7, t, 8 * 60), SIntake(7, t, 99_999), SIntake(7, huge, 8 * 60)),
            ),
            SharedArea.MOOD to AreaPayload(moods = listOf(SMood(t, 4), SMood(t - 1, 9), SMood(t - 2, 0), SMood(huge, 3))),
            SharedArea.CYCLE to AreaPayload(periods = listOf(SPeriod(1, t - 3), SPeriod(2, t - 40, end = huge), SPeriod(3, -huge))),
            SharedArea.SHOPPING to AreaPayload(shopping = listOf(SShopList(1, "Buona", plannedDay = t), SShopList(2, "Rotta", plannedDay = huge))),
        )

        val d = PeerTodayMath.compute(areas, today, LocalTime.of(12, 0))

        assertEquals(listOf("Bollo"), d.visibleDeadlines.map { it.title })
        assertEquals(listOf("Anna"), d.birthdays.map { it.name })
        assertEquals(listOf(1L), d.tasks.map { it.id })
        assertEquals(listOf(10L), d.todos.map { it.id })
        assertEquals(listOf(7L), d.medicines.map { it.id })
        assertEquals(listOf(LocalTime.of(8, 0)), d.doses.map { it.time }) // l'orario rotto non diventa una dose
        assertTrue(d.doses.single().taken)
        assertEquals(4, d.moodToday?.level)
        assertTrue(d.moodWeek!!.days.mapNotNull { it.second }.all { it.level in 1..5 })
        assertEquals(4, d.cycle?.dayOfCycle)
        assertEquals(listOf(1L), d.cycle!!.periods.map { it.id })
        assertEquals(listOf(1L), d.shopping!!.map { it.id })
    }

    @Test
    fun notesSkipEmptyOnesAndCapLongText() {
        val long = "x".repeat(5_000)
        val notes = listOf(
            it.daybriefing.app.data.notes.Note(id = 1, title = "Lista", plain = long),
            it.daybriefing.app.data.notes.Note(id = 2), // vuota: non parte
        )
        val p = roundTrip(SharedCodec.notes(notes))
        assertEquals(1, p.notes!!.size)
        assertEquals(SharedCodec.MAX_NOTE_CHARS, p.notes!!.single().text.length)
    }
}
