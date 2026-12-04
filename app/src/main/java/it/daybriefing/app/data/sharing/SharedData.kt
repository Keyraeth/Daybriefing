package it.daybriefing.app.data.sharing

import it.daybriefing.app.data.health.CycleDay
import it.daybriefing.app.data.health.CycleDayCodec
import it.daybriefing.app.data.health.CycleInfo
import it.daybriefing.app.data.health.CycleMath
import it.daybriefing.app.data.health.Mood
import it.daybriefing.app.data.health.MoodFactor
import it.daybriefing.app.data.health.MoodStats
import it.daybriefing.app.data.health.Period
import it.daybriefing.app.data.health.WeekRecap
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
import it.daybriefing.app.data.shopping.ShoppingMath
import it.daybriefing.app.data.medicines.DoseCalculator
import it.daybriefing.app.data.medicines.MedicineStats
import it.daybriefing.app.data.money.Expense
import it.daybriefing.app.data.money.ExpenseCategory
import it.daybriefing.app.data.notes.Drawing
import it.daybriefing.app.data.notes.Note
import it.daybriefing.app.model.Birthday
import it.daybriefing.app.model.DailyTask
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.DeadlineCategory
import it.daybriefing.app.model.Dose
import it.daybriefing.app.model.Intake
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.model.SectionType
import it.daybriefing.app.model.TaskDef
import it.daybriefing.app.model.Todo
import it.daybriefing.app.model.enumOrNull
import it.daybriefing.app.model.minuteOfDayToTime
import it.daybriefing.app.model.toMinuteOfDay
import it.daybriefing.app.ordering.OrderSettings
import it.daybriefing.app.ordering.SectionOrdering
import it.daybriefing.app.ordering.Urgency
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.net.URI

/**
 * Quello che una persona manda agli altri del gruppo per una sezione: dati "grezzi" (non già calcolati), così chi li
 * guarda ricalcola la giornata con la sua data e non vede i conti di ieri. Solo il necessario, con lo storico recente.
 * Si salva cifrato: i nomi dei campi (`@SerialName`) non vanno cambiati, i campi nuovi sempre con valore predefinito.
 */
@Serializable
data class AreaPayload(
    @SerialName("deadlines") val deadlines: List<SDeadline>? = null,
    @SerialName("birthdays") val birthdays: List<SBirthday>? = null,
    @SerialName("taskDefs") val taskDefs: List<STaskDef>? = null,
    /** Giorno (epoch) → attività fatte. */
    @SerialName("taskDone") val taskDone: Map<Long, List<Long>>? = null,
    @SerialName("taskRun") val taskRun: Int = 0,
    @SerialName("todos") val todos: List<STodo>? = null,
    @SerialName("medicines") val medicines: List<SMedicine>? = null,
    @SerialName("intakes") val intakes: List<SIntake>? = null,
    @SerialName("moods") val moods: List<SMood>? = null,
    @SerialName("periods") val periods: List<SPeriod>? = null,
    @SerialName("expenses") val expenses: List<SExpense>? = null,
    @SerialName("categories") val categories: List<SCategory>? = null,
    @SerialName("notes") val notes: List<SNote>? = null,
    @SerialName("shopping") val shopping: List<SShopList>? = null,
    /** Valuta dei prezzi della lista della spesa. */
    @SerialName("shopCur") val shopCurrency: String? = null,
    @SerialName("diets") val diets: List<SDiet>? = null,
    @SerialName("parcels") val parcels: List<SParcel>? = null,
    @SerialName("prices") val prices: List<SPrice>? = null,
    @SerialName("loyalty") val loyalty: List<SLoyalty>? = null,
    /** Ricette (01/12/2026): tutte quelle salvate, senza foto. */
    @SerialName("recipes") val recipes: List<SRecipe>? = null,
    /** Ciclo: diario dei giorni (23/11/2026), solo se chi condivide lo sceglie; [cycleDiary] = TODAY o ALL. */
    @SerialName("cdays") val cycleDays: List<SCycleDay>? = null,
    @SerialName("cdiary") val cycleDiary: String? = null,
)

/**
 * Un giorno del diario del ciclo: sintomi e stati d'animo con i nomi salvati ([it.daybriefing.app.data.health.CycleDayCodec]).
 * Rapporti, profilattico, orgasmo e masturbazione partono solo se chi condivide lo sceglie.
 */
@Serializable data class SCycleDay(
    @SerialName("d") val day: Long, @SerialName("f") val flow: Int = 0, @SerialName("s") val symptoms: String = "",
    @SerialName("m") val moods: String = "", @SerialName("t") val temperature: Double? = null, @SerialName("x") val sex: Int = 0,
    @SerialName("p") val protectedSex: Boolean? = null, @SerialName("o") val orgasm: Boolean? = null,
    @SerialName("b") val masturbation: Boolean = false, @SerialName("n") val note: String = "",
)

/** Una carta fedeltà senza foto né nota: negozio, numero e tipo di codice (quanto serve per mostrarla alla cassa). */
@Serializable data class SLoyalty(
    @SerialName("i") val id: Long, @SerialName("s") val store: String, @SerialName("n") val number: String = "",
    @SerialName("f") val format: String? = null,
)

@Serializable data class SShopList(
    @SerialName("i") val id: Long, @SerialName("n") val name: String, @SerialName("p") val plannedDay: Long? = null,
    @SerialName("x") val completedAt: Long? = null, @SerialName("c") val createdAt: Long = 0, @SerialName("l") val items: List<SShopItem> = emptyList(),
)
@Serializable data class SShopItem(@SerialName("i") val id: Long, @SerialName("n") val name: String, @SerialName("p") val priceCents: Long? = null, @SerialName("b") val bought: Boolean = false)
@Serializable data class SDiet(@SerialName("i") val id: Long, @SerialName("n") val name: String, @SerialName("w") val byWeekday: Boolean = false, @SerialName("e") val entries: List<SDietEntry> = emptyList())
/**
 * Un alimento di un pasto: nome, porzione e calorie per 100 g (bastano per il totale del giorno). Una ricetta del pasto
 * parte come un alimento con il suo nome e, dal 01/12/2026, il suo id in [recipe]: chi guarda la apre se riceve anche
 * le ricette. Le app di prima ignorano [recipe] e la mostrano come un alimento.
 */
@Serializable data class SDietEntry(
    @SerialName("m") val meal: String, @SerialName("w") val weekday: Int = 0, @SerialName("g") val grams: Double? = null,
    @SerialName("n") val food: String, @SerialName("k") val kcal: Double? = null, @SerialName("r") val recipe: Long? = null,
)

/** Una ricetta senza foto: nome, persone, ingredienti (nome e quantità) e procedimento. */
@Serializable data class SRecipe(
    @SerialName("i") val id: Long, @SerialName("n") val name: String, @SerialName("s") val servings: Int? = null,
    @SerialName("t") val steps: String = "", @SerialName("g") val ingredients: List<SRecipeIngredient> = emptyList(),
)
@Serializable data class SRecipeIngredient(@SerialName("n") val name: String, @SerialName("q") val quantity: String = "")
/** Una spedizione senza numero né link: nome, corriere (o solo il sito) e ultimo passaggio. */
@Serializable data class SParcel(
    @SerialName("i") val id: Long, @SerialName("t") val title: String = "", @SerialName("c") val carrier: String? = null,
    @SerialName("h") val host: String? = null, @SerialName("s") val status: String = "UNKNOWN", @SerialName("e") val latest: SEvent? = null,
    @SerialName("f") val unreadable: Boolean = false, @SerialName("d") val deliveredAt: Long? = null, @SerialName("a") val createdAt: Long = 0,
)
@Serializable data class SEvent(@SerialName("a") val at: Long? = null, @SerialName("t") val text: String, @SerialName("s") val status: String = "UNKNOWN", @SerialName("h") val hasTime: Boolean = true)
/** Un prodotto seguito senza link: nome, immagine, negozio, prezzo attuale e precedente, soglia. */
@Serializable data class SPrice(
    @SerialName("i") val id: Long, @SerialName("t") val title: String, @SerialName("m") val image: String? = null,
    @SerialName("s") val store: String = "", @SerialName("v") val currency: String, @SerialName("c") val cents: Long? = null,
    @SerialName("p") val previous: Long? = null, @SerialName("g") val target: Long? = null, @SerialName("a") val available: Boolean = true,
)

@Serializable data class SDeadline(
    @SerialName("t") val title: String, @SerialName("d") val due: Long, @SerialName("n") val notify: Int,
    @SerialName("rm") val repeatMonths: Int = 0, @SerialName("rd") val repeatDays: Int = 0, @SerialName("c") val category: String = "OTHER",
)
@Serializable data class SBirthday(@SerialName("n") val name: String, @SerialName("m") val month: Int, @SerialName("d") val day: Int, @SerialName("y") val year: Int? = null)
@Serializable data class STaskDef(@SerialName("i") val id: Long, @SerialName("t") val title: String, @SerialName("w") val weekdays: List<Int> = emptyList(), @SerialName("c") val created: Long)
@Serializable data class STodo(
    @SerialName("i") val id: Long, @SerialName("t") val title: String, @SerialName("d") val day: Long,
    @SerialName("m") val minute: Int? = null, @SerialName("x") val doneDay: Long? = null,
)
@Serializable data class SMedicine(
    @SerialName("i") val id: Long, @SerialName("n") val name: String, @SerialName("d") val dose: String,
    @SerialName("t") val times: List<Int>, @SerialName("w") val weekdays: List<Int> = emptyList(),
    @SerialName("p") val pillsLeft: Int? = null, @SerialName("pd") val pillsPerDose: Int = 1,
    @SerialName("a") val addedAt: String? = null, @SerialName("s") val start: Long? = null, @SerialName("e") val end: Long? = null,
    @SerialName("ed") val everyDays: Int = 1, @SerialName("ih") val intervalHours: Int = 0, @SerialName("an") val asNeeded: Boolean = false,
)
@Serializable data class SIntake(@SerialName("i") val medicineId: Long, @SerialName("d") val day: Long, @SerialName("m") val minute: Int)
@Serializable data class SMood(@SerialName("d") val day: Long, @SerialName("l") val level: Int, @SerialName("n") val note: String = "", @SerialName("f") val factors: List<String> = emptyList())
@Serializable data class SPeriod(@SerialName("i") val id: Long, @SerialName("s") val start: Long, @SerialName("e") val end: Long? = null)
@Serializable data class SExpense(
    @SerialName("c") val cents: Long, @SerialName("v") val currency: String, @SerialName("in") val income: Boolean = false,
    @SerialName("k") val categoryId: Long? = null, @SerialName("n") val note: String = "", @SerialName("a") val at: String,
)
@Serializable data class SCategory(@SerialName("i") val id: Long, @SerialName("n") val name: String, @SerialName("e") val emoji: String, @SerialName("c") val color: Int)
@Serializable data class SNote(
    @SerialName("i") val id: Long, @SerialName("t") val title: String, @SerialName("x") val text: String = "",
    @SerialName("l") val checklist: List<SCheck> = emptyList(), @SerialName("p") val pinned: Boolean = false,
    @SerialName("u") val updated: Long = 0, @SerialName("d") val hasDrawing: Boolean = false,
)
@Serializable data class SCheck(@SerialName("t") val text: String, @SerialName("d") val done: Boolean = false)

/** Da modelli dell'app a pacchetto (chi condivide) e ritorno (chi guarda). */
object SharedCodec {
    /** Storico recente che si manda (dosi, attività, umore): basta per oggi, la settimana e i confronti a 30 giorni. */
    const val HISTORY_DAYS = 35L
    const val MAX_NOTES = 200
    const val MAX_NOTE_CHARS = 2_000
    const val MAX_RECIPE_NAME = 200
    const val MAX_RECIPE_STEPS = 10_000
    const val MAX_RECIPE_INGREDIENTS = 100
    const val MAX_INGREDIENT_CHARS = 200
    /** Peso massimo delle ricette nel pacchetto (byte del testo), come per il diario del ciclo ([MAX_CYCLE_BYTES]). */
    const val MAX_RECIPE_BYTES = 600_000
    /** Liste della spesa fatte e spedizioni consegnate restano visibili per poco. */
    private const val RECENT_MS = 2 * 24 * 60 * 60 * 1000L

    val json = Json { ignoreUnknownKeys = true }

    fun encode(p: AreaPayload): ByteArray = json.encodeToString(AreaPayload.serializer(), p).toByteArray()
    fun decode(bytes: ByteArray): AreaPayload? = runCatching { json.decodeFromString(AreaPayload.serializer(), String(bytes)) }.getOrNull()

    private fun Set<DayOfWeek>.toInts() = map { it.value }.sorted()
    private fun List<Int>.toDays() = mapNotNull { runCatching { DayOfWeek.of(it) }.getOrNull() }.toSet()

    fun deadlines(list: List<Deadline>, birthdays: List<Birthday>) = AreaPayload(
        deadlines = list.map { SDeadline(it.title, it.dueDate.toEpochDay(), it.notifyDaysBefore, it.repeatMonths, it.repeatDays, it.category.name) },
        birthdays = birthdays.map { SBirthday(it.name, it.month, it.day, it.year) },
    )

    fun tasks(defs: List<TaskDef>, history: Map<LocalDate, Set<Long>>, currentRun: Int, todos: List<Todo>, doneDays: Map<Long, Long>, today: LocalDate): AreaPayload {
        val from = today.minusDays(HISTORY_DAYS)
        return AreaPayload(
            taskDefs = defs.map { STaskDef(it.id, it.title, it.weekdays.toInts(), it.createdOn.toEpochDay()) },
            taskDone = history.filterKeys { !it.isBefore(from) }.entries.associate { (d, ids) -> d.toEpochDay() to ids.sorted() },
            taskRun = currentRun,
            todos = todos.map { t -> STodo(t.id, t.title, t.day.toEpochDay(), t.time?.toMinuteOfDay(), doneDays[t.id]) },
        )
    }

    fun medicines(meds: List<Medicine>, intakes: List<Intake>, today: LocalDate): AreaPayload {
        val from = today.minusDays(HISTORY_DAYS)
        return AreaPayload(
            medicines = meds.map { m ->
                SMedicine(
                    m.id, m.name, m.dose, m.times.map { it.toMinuteOfDay() }, m.weekdays.toInts(), m.pillsLeft, m.pillsPerDose,
                    m.addedAt?.toString(), m.startDate?.toEpochDay(), m.endDate?.toEpochDay(), m.everyDays, m.intervalHours, m.asNeeded,
                )
            },
            intakes = intakes.filter { !it.date.isBefore(from) }.map { SIntake(it.medicineId, it.date.toEpochDay(), it.time.toMinuteOfDay()) },
        )
    }

    fun moods(moods: Map<LocalDate, Mood>, today: LocalDate): AreaPayload {
        val from = today.minusDays(HISTORY_DAYS)
        return AreaPayload(moods = moods.values.filter { !it.date.isBefore(from) }.map { SMood(it.date.toEpochDay(), it.level, it.note, it.factors.map { f -> f.name }) })
    }

    /** Giorni del diario che partono con «tutto il calendario»: i più recenti. */
    const val MAX_CYCLE_DAYS = 1_000
    const val MAX_CYCLE_NOTE = 300
    /**
     * Peso massimo del diario nel pacchetto (byte del testo): cifrato diventa circa 4/3 e il server ne accetta 950 000
     * caratteri. Contato sul peso vero, non sui caratteri: in cirillico, cinese o con le emoji un carattere pesa 2-4 byte
     * e un pacchetto troppo grande non partirebbe più, lasciando sul server quello di prima anche dopo aver tolto i
     * rapporti (revisione della tappa 5).
     */
    const val MAX_CYCLE_BYTES = 600_000

    /**
     * Ciclo: le date delle mestruazioni e, se chi condivide lo sceglie ([diary]), il diario di oggi o di tutti i
     * giorni; rapporti e masturbazione solo con [intimacy] (scelte dell'utente del 23/11/2026).
     */
    fun cycle(
        periods: List<Period>,
        days: Map<LocalDate, CycleDay> = emptyMap(),
        diary: CycleDiaryShare = CycleDiaryShare.NONE,
        intimacy: Boolean = false,
        today: LocalDate = LocalDate.now(),
    ): AreaPayload {
        val chosen = when (diary) {
            CycleDiaryShare.NONE -> emptyList()
            CycleDiaryShare.TODAY -> listOfNotNull(days[today])
            CycleDiaryShare.ALL -> days.values.sortedByDescending { it.date }.take(MAX_CYCLE_DAYS)
        }.map { if (intimacy) it else it.copy(sex = 0, protectedSex = null, orgasm = null, masturbation = false) }
            .filterNot { it.isEmpty }
        // Dal giorno più recente in giù finché il peso resta sotto il limite; poi in ordine di data (impronta stabile).
        var used = 0
        val kept = mutableListOf<SCycleDay>()
        for (d in chosen.sortedByDescending { it.date }) {
            val s = SCycleDay(
                d.date.toEpochDay(), d.flow, CycleDayCodec.encodeSymptoms(d.symptoms), CycleDayCodec.encodeMoods(d.moods),
                d.temperature, d.sex, d.protectedSex, d.orgasm, d.masturbation, d.note.trim().take(MAX_CYCLE_NOTE),
            )
            val size = json.encodeToString(SCycleDay.serializer(), s).toByteArray().size + 1
            if (used + size > MAX_CYCLE_BYTES) break
            used += size
            kept += s
        }
        return AreaPayload(
            periods = periods.map { SPeriod(it.id, it.start.toEpochDay(), it.end?.toEpochDay()) },
            cycleDays = kept.reversed().takeIf { diary != CycleDiaryShare.NONE },
            cycleDiary = diary.name.takeIf { diary != CycleDiaryShare.NONE },
        )
    }

    fun money(expenses: List<Expense>, categories: List<ExpenseCategory>) = AreaPayload(
        expenses = expenses.map { SExpense(it.cents, it.currency, it.income, it.categoryId, it.note, it.at.toString()) },
        categories = categories.map { SCategory(it.id, it.name, it.emoji, it.color) },
    )

    /** Le note senza disegni né audio (troppo pesanti): titolo, testo e lista di controllo. */
    fun notes(notes: List<Note>) = AreaPayload(
        notes = notes.filterNot { it.isEmpty }
            .sortedWith(compareByDescending<Note> { it.pinned }.thenByDescending { it.updatedAt })
            .take(MAX_NOTES)
            .map { n ->
                SNote(
                    n.id, n.title, (n.description.takeIf { it.isNotBlank() }?.let { "$it\n" }.orEmpty() + n.plain).take(MAX_NOTE_CHARS),
                    n.checklist.map { SCheck(it.text, it.done) }, n.pinned, n.updatedAt, hasDrawing = !n.drawing.isEmpty,
                )
            },
    )

    /** Liste ancora da fare e quelle fatte da poco (chi guarda mostra quelle fatte oggi). Senza foto. */
    fun shopping(lists: List<ShoppingList>, currency: String, now: Long) = AreaPayload(
        shopping = lists.filter { l -> l.completedAt.let { it == null || now - it < RECENT_MS } }.map { l ->
            SShopList(l.id, l.name, l.plannedDay?.toEpochDay(), l.completedAt, l.createdAt, l.items.map { SShopItem(it.id, it.name, it.priceCents, it.bought) })
        },
        shopCurrency = currency,
    )

    /**
     * Le diete che l'utente mostra in 'Oggi': alimenti, porzioni e calorie. Senza foto. Le ricette dei pasti partono
     * solo con il nome, come un alimento senza porzione (01/12/2026: né ingredienti né procedimento).
     */
    fun diets(diets: List<Diet>) = AreaPayload(
        diets = diets.filter { it.showToday }.map { d ->
            SDiet(
                d.id, d.name, d.byWeekday,
                d.recipes.map { r -> SDietEntry(r.meal.name, r.weekday, null, r.recipe.name, null, recipe = r.recipe.id) } +
                    d.entries.map { e -> SDietEntry(e.meal.name, e.weekday, e.grams, e.food.name, e.food.kcal) },
            )
        },
    )

    /**
     * Spedizioni non consegnate e quelle consegnate da poco: nome, corriere (o solo il sito della pagina scelta) e ultimo
     * passaggio. Il numero e il link non partono.
     */
    fun parcels(list: List<Parcel>, now: Long) = AreaPayload(
        parcels = list.filter { p -> p.deliveredAt.let { it == null || now - it < RECENT_MS } }.map { p ->
            SParcel(
                p.id, p.title, p.carrier?.id, p.customUrl?.let { u -> runCatching { URI(u).host?.removePrefix("www.") }.getOrNull() },
                p.status.name, p.latest?.let { SEvent(it.at, it.text, it.status.name, it.hasTime) }, p.unreadable, p.deliveredAt, p.createdAt,
            )
        },
    )

    /**
     * Prodotti seguiti senza link: prezzo attuale e precedente (per la freccia su/giù) e soglia. L'ora dell'ultimo
     * controllo no: cambia a ogni controllo (anche ogni 5 minuti) e farebbe ripartire tutto per niente.
     */
    fun prices(items: List<PriceItem>) = AreaPayload(
        prices = items.map { i ->
            SPrice(
                i.id, i.title, i.image, i.store, i.currency, i.cents,
                i.points.takeIf { it.size >= 2 }?.let { it[it.size - 2].cents }, i.target, i.available,
            )
        },
    )

    /** Carte fedeltà: negozio, numero e tipo di codice. Foto e nota restano sul telefono. */
    fun loyalty(cards: List<LoyaltyCard>) = AreaPayload(
        loyalty = cards.filter { it.mine }.map { SLoyalty(it.id, it.store, it.number, it.format) },
    )

    /**
     * Ricette (01/12/2026, scelte dell'utente: tutte, senza foto): nome, persone, ingredienti con la quantità e
     * procedimento, con dei limiti di lunghezza. In ordine di nome finché il peso resta sotto [MAX_RECIPE_BYTES]
     * (un pacchetto troppo grande il server non lo accetta e resterebbe quello di prima).
     */
    fun recipes(recipes: List<Recipe>): AreaPayload {
        var used = 0
        val kept = mutableListOf<SRecipe>()
        val ordered = recipes.filter { it.mine && it.name.isNotBlank() }
            .sortedWith(compareBy<Recipe, String>(String.CASE_INSENSITIVE_ORDER) { it.name.trim() }.thenBy { it.id })
        for (r in ordered) {
            val s = SRecipe(
                r.id, r.name.trim().take(MAX_RECIPE_NAME), r.servings, r.steps.trim().take(MAX_RECIPE_STEPS),
                r.ingredients.filter { it.name.isNotBlank() }.take(MAX_RECIPE_INGREDIENTS)
                    .map { SRecipeIngredient(it.name.trim().take(MAX_INGREDIENT_CHARS), it.quantity.trim().take(MAX_INGREDIENT_CHARS)) },
            )
            val size = json.encodeToString(SRecipe.serializer(), s).toByteArray().size + 1
            if (used + size > MAX_RECIPE_BYTES) break
            used += size
            kept += s
        }
        return AreaPayload(recipes = kept)
    }

    /** Le note condivise (le stesse di [notes]) che hanno un disegno: id → disegno. */
    fun drawingsOf(notes: List<Note>): Map<Long, Drawing> {
        val shared = notes(notes).notes.orEmpty().filter { it.hasDrawing }.map { it.id }.toSet()
        return notes.filter { it.id in shared }.associate { it.id to it.drawing }
    }

    /**
     * Un disegno viaggia da solo (un documento per disegno, così non si sfora il limite di 1 MB): coordinate arrotondate
     * al decimo (invisibile a occhio) e testo compresso, che per gli elenchi di punti si riduce di parecchie volte.
     */
    fun encodeDrawing(d: Drawing): ByteArray {
        fun r(f: Float) = Math.round(f * 10f) / 10f
        val light = d.copy(
            strokes = d.strokes.map { s -> s.copy(width = r(s.width), points = s.points.map(::r)) },
            texts = d.texts.map { t -> t.copy(x = r(t.x), y = r(t.y)) },
        )
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(drawingJson.encodeToString(Drawing.serializer(), light).toByteArray()) }
        return out.toByteArray()
    }

    fun decodeDrawing(bytes: ByteArray): Drawing? = runCatching {
        val text = GZIPInputStream(bytes.inputStream()).use { String(it.readBytes()) }
        drawingJson.decodeFromString(Drawing.serializer(), text)
    }.getOrNull()

    // Il colore del foglio si scrive sempre, anche quando è bianco.
    private val drawingJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    // ---------------- Lato di chi guarda ----------------
    //
    // I dati arrivano dal telefono di un'altra persona (un'altra versione dell'app, o un'app modificata) e non si danno
    // per buoni: una voce con una data fuori dagli anni possibili, un orario oltre le 24 ore, un compleanno al mese 13
    // o un umore fuori da 1-5 si scarta, le altre si mostrano. Prima queste voci facevano andare in errore il calcolo
    // della giornata (o il disegno delle faccine) e l'app di chi guardava si chiudeva (revisione, punto 52).

    /** Primo e ultimo giorno accettati: larghi per ogni dato vero, stretti abbastanza da non far esplodere i conti. */
    private val FIRST_DAY = LocalDate.of(1900, 1, 1).toEpochDay()
    private val LAST_DAY = LocalDate.of(2199, 12, 31).toEpochDay()

    private fun dayOf(epochDay: Long): LocalDate? = if (epochDay in FIRST_DAY..LAST_DAY) LocalDate.ofEpochDay(epochDay) else null
    private fun timeOf(minute: Int): LocalTime? = if (minute in 0 until 24 * 60) minuteOfDayToTime(minute) else null

    fun deadlinesOf(p: AreaPayload) = p.deadlines.orEmpty().mapIndexedNotNull { i, d ->
        Deadline(
            id = i + 1L, title = d.title, dueDate = dayOf(d.due) ?: return@mapIndexedNotNull null, notifyDaysBefore = d.notify,
            repeatMonths = d.repeatMonths, category = enumOrNull<DeadlineCategory>(d.category) ?: DeadlineCategory.OTHER,
            repeatDays = d.repeatDays,
        )
    }

    fun birthdaysOf(p: AreaPayload) = p.birthdays.orEmpty()
        .filter { it.month in 1..12 && it.day in 1..31 }
        .map { Birthday(it.name, it.month, it.day, it.year) }

    fun taskDefsOf(p: AreaPayload) = p.taskDefs.orEmpty().mapNotNull {
        TaskDef(it.id, it.title, it.weekdays.toDays(), dayOf(it.created) ?: return@mapNotNull null)
    }

    fun todosOf(p: AreaPayload) = p.todos.orEmpty().mapNotNull { t ->
        val day = dayOf(t.doneDay ?: t.day) ?: return@mapNotNull null
        val time = t.minute?.let { timeOf(it) ?: return@mapNotNull null }
        Todo(t.id, t.title, day, time, remind = false, done = t.doneDay != null)
    }

    fun medicinesOf(p: AreaPayload) = p.medicines.orEmpty().mapNotNull { m ->
        Medicine(
            // Un orario che non si legge non diventa una dose; le altre dosi della medicina restano.
            id = m.id, name = m.name, dose = m.dose, times = m.times.sorted().mapNotNull(::timeOf),
            weekdays = m.weekdays.toDays(), pillsLeft = m.pillsLeft, pillsPerDose = m.pillsPerDose, remind = false,
            addedAt = m.addedAt?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() },
            startDate = m.start?.let { dayOf(it) ?: return@mapNotNull null }, endDate = m.end?.let { dayOf(it) ?: return@mapNotNull null },
            everyDays = m.everyDays.coerceAtLeast(1), intervalHours = m.intervalHours, asNeeded = m.asNeeded,
        )
    }

    fun intakesOf(p: AreaPayload) = p.intakes.orEmpty().mapNotNull {
        Intake(it.medicineId, dayOf(it.day) ?: return@mapNotNull null, timeOf(it.minute) ?: return@mapNotNull null, Instant.EPOCH)
    }

    fun moodsOf(p: AreaPayload) = p.moods.orEmpty().filter { it.level in 1..5 }.mapNotNull { m ->
        val d = dayOf(m.day) ?: return@mapNotNull null
        d to Mood(d, m.level, m.note, m.factors.mapNotNull { f -> enumOrNull<MoodFactor>(f) }.toSet())
    }.toMap()

    /**
     * Mestruazioni dell'altra persona: una fine prima dell'inizio o più di 60 giorni dopo si toglie (resta l'inizio).
     * Il calendario crea un giorno per ogni giorno di mestruazioni: una fine assurda (dal 1900 al 2199) ne faceva
     * centinaia di migliaia e bloccava chi guarda (revisione della tappa 5).
     */
    fun periodsOf(p: AreaPayload) = p.periods.orEmpty().mapNotNull {
        val start = dayOf(it.start) ?: return@mapNotNull null
        val end = it.end?.let { e -> dayOf(e) ?: return@mapNotNull null }
            ?.takeIf { e -> !e.isBefore(start) && java.time.temporal.ChronoUnit.DAYS.between(start, e) <= 60 }
        Period(it.id, start, end)
    }

    /** Quanto del diario mostra chi condivide; null = solo le date (o un'app di prima). */
    fun cycleDiaryOf(p: AreaPayload): CycleDiaryShare? =
        enumOrNull<CycleDiaryShare>(p.cycleDiary)?.takeIf { it != CycleDiaryShare.NONE }

    /**
     * Il diario del ciclo dell'altra persona: giorno impossibile, flusso o temperatura fuori misura si scartano o si
     * riportano nei limiti; voci sconosciute di sintomi e stati d'animo si saltano (`CycleDayCodec`). Con «solo oggi»
     * si tiene solo il giorno [today] di chi guarda.
     */
    fun cycleDaysOf(p: AreaPayload, today: LocalDate): Map<LocalDate, CycleDay> {
        val mode = cycleDiaryOf(p) ?: return emptyMap()
        return p.cycleDays.orEmpty().mapNotNull { s ->
            val date = dayOf(s.day) ?: return@mapNotNull null
            if (mode == CycleDiaryShare.TODAY && date != today) return@mapNotNull null
            CycleDay(
                date = date,
                flow = s.flow.coerceIn(0, 4),
                symptoms = CycleDayCodec.decodeSymptoms(s.symptoms),
                moods = CycleDayCodec.decodeMoods(s.moods),
                temperature = s.temperature?.takeIf { it in 34.0..43.0 },
                sex = s.sex.coerceIn(0, 20),
                protectedSex = s.protectedSex,
                orgasm = s.orgasm,
                masturbation = s.masturbation,
                note = s.note.take(MAX_CYCLE_NOTE),
            ).takeUnless { it.isEmpty }
        }.associateBy { it.date }
    }

    fun expensesOf(p: AreaPayload) = p.expenses.orEmpty().mapIndexedNotNull { i, e ->
        runCatching { Expense(i + 1L, e.cents, e.currency, e.income, e.categoryId, e.note, null, LocalDateTime.parse(e.at), auto = false) }.getOrNull()
    }

    fun categoriesOf(p: AreaPayload) = p.categories.orEmpty().map { ExpenseCategory(it.id, it.name, it.emoji, it.color) }

    fun shoppingOf(p: AreaPayload) = p.shopping.orEmpty().mapNotNull { l ->
        ShoppingList(
            l.id, l.name, l.plannedDay?.let { dayOf(it) ?: return@mapNotNull null }, l.completedAt, l.createdAt,
            l.items.map { ShoppingItem(it.id, l.id, it.name, photo = null, priceCents = it.priceCents, bought = it.bought) },
        )
    }

    /**
     * Le diete di un'altra persona. Le ricette dei pasti ([SDietEntry.recipe]) tornano ricette con il solo nome e
     * [owner]: si aprono cercandole per [Recipe.key] tra quelle ricevute ([recipesOf] con lo stesso [owner]).
     */
    fun dietsOf(p: AreaPayload, owner: String = "peer") = p.diets.orEmpty().map { d ->
        val (recipes, foods) = d.entries.withIndex().partition { it.value.recipe != null }
        Diet(
            d.id, d.name, d.byWeekday,
            foods.map { (i, e) ->
                DietEntry(i + 1L, enumOrNull<Meal>(e.meal) ?: Meal.LUNCH, e.weekday, e.grams, FoodEntity(id = i + 1L, name = e.food, kcal = e.kcal))
            },
            recipes = recipes.map { (i, e) ->
                DietRecipe(i + 1L, enumOrNull<Meal>(e.meal) ?: Meal.LUNCH, e.weekday, Recipe(id = e.recipe ?: 0, name = e.food, owner = owner))
            },
        )
    }

    /** Le ricette di un'altra persona ([owner] = "gruppo|persona", [ownerName] = il suo nome), solo da guardare. */
    fun recipesOf(p: AreaPayload, owner: String, ownerName: String?) = p.recipes.orEmpty().filter { it.name.isNotBlank() }.map { s ->
        Recipe(
            id = s.id, name = s.name.take(MAX_RECIPE_NAME), servings = s.servings?.takeIf { it in 1..999 },
            steps = s.steps.take(MAX_RECIPE_STEPS),
            ingredients = s.ingredients.filter { it.name.isNotBlank() }.take(MAX_RECIPE_INGREDIENTS)
                .mapIndexed { i, g -> RecipeIngredient(i + 1L, g.name.take(MAX_INGREDIENT_CHARS), g.quantity.take(MAX_INGREDIENT_CHARS)) },
            owner = owner, ownerName = ownerName,
        )
    }

    private fun status(s: String) = enumOrNull<ParcelStatus>(s) ?: ParcelStatus.UNKNOWN

    fun parcelsOf(p: AreaPayload) = p.parcels.orEmpty().map { s ->
        Parcel(
            id = s.id, number = "", carrier = Carriers.byId(s.carrier), customUrl = s.host?.let { "https://$it" }, title = s.title,
            status = status(s.status), events = listOfNotNull(s.latest?.let { TrackEvent(it.at, it.text, status(it.status), it.hasTime) }),
            checkedAt = null, failures = if (s.unreadable) 1 else 0, createdAt = s.createdAt, deliveredAt = s.deliveredAt,
        )
    }

    fun pricesOf(p: AreaPayload) = p.prices.orEmpty().map { s ->
        PriceItem(
            id = s.id, url = "", title = s.title, image = s.image, store = s.store, currency = s.currency, cents = s.cents,
            target = s.target, available = s.available, checkedAt = null, failures = 0, createdAt = 0,
            points = listOfNotNull(s.previous?.let { PricePoint(0, it) }, s.cents?.let { PricePoint(1, it) }),
        )
    }

    /** Le carte di un'altra persona ([owner] = "gruppo|persona", [ownerName] = il suo nome), solo da guardare. */
    fun loyaltyOf(p: AreaPayload, owner: String, ownerName: String?) = p.loyalty.orEmpty().filter { it.store.isNotBlank() }.map { s ->
        LoyaltyCard(id = s.id, store = s.store, number = s.number, format = s.format, createdAt = 0, owner = owner, ownerName = ownerName)
    }
}

/** La giornata di un'altra persona, ricalcolata con la data di chi guarda. Solo le sezioni che condivide. */
data class PeerToday(
    val today: LocalDate,
    val sections: List<SectionType>,
    val visibleDeadlines: List<Deadline> = emptyList(),
    val nextDeadline: Deadline? = null,
    val birthdays: List<Birthday> = emptyList(),
    val medicines: List<Medicine> = emptyList(),
    val doses: List<Dose> = emptyList(),
    val asNeededToday: Map<Long, List<LocalTime>> = emptyMap(),
    val tasks: List<DailyTask> = emptyList(),
    val taskRun: Int = 0,
    val todos: List<Todo> = emptyList(),
    val upcomingTodos: List<Todo> = emptyList(),
    val moodToday: Mood? = null,
    val moodWeek: WeekRecap? = null,
    val cycle: CycleInfo? = null,
    /** Diario del ciclo che l'altra persona lascia vedere ([cycleDiary]: solo oggi o tutto; null = niente). */
    val cycleDays: Map<LocalDate, CycleDay> = emptyMap(),
    val cycleDiary: CycleDiaryShare? = null,
    val expenses: List<Expense> = emptyList(),
    val categories: List<ExpenseCategory> = emptyList(),
    val notes: List<SNote> = emptyList(),
    val hasMoney: Boolean = false,
    val hasNotes: Boolean = false,
    // null = sezione non condivisa; vuota = condivisa ma senza niente da mostrare oggi.
    val shopping: List<ShoppingList>? = null,
    val shopCurrency: String = "EUR",
    val diets: List<Diet>? = null,
    val parcels: List<Parcel>? = null,
    val prices: List<PriceItem>? = null,
    val loyalty: List<LoyaltyCard>? = null,
    val recipes: List<Recipe>? = null,
) {
    /** Nessuna sezione da mostrare (non condivide niente o i dati non sono ancora arrivati). */
    val isEmpty: Boolean
        get() = sections.isEmpty() && !hasMoney && !hasNotes && shopping == null && diets == null && parcels == null && prices == null &&
            loyalty == null && recipes == null
}

object PeerTodayMath {
    fun compute(
        areas: Map<SharedArea, AreaPayload>,
        today: LocalDate,
        now: LocalTime = LocalTime.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): PeerToday {
        val c = SharedCodec
        val deadlines = areas[SharedArea.DEADLINES]?.let(c::deadlinesOf).orEmpty()
        val birthdays = areas[SharedArea.DEADLINES]?.let(c::birthdaysOf).orEmpty().filter { it.daysUntil(today) <= 1 }

        val meds = areas[SharedArea.MEDICINES]?.let(c::medicinesOf).orEmpty()
        val intakes = areas[SharedArea.MEDICINES]?.let(c::intakesOf).orEmpty()
        val takenToday = intakes.filter { it.date == today }.map { it.medicineId to it.time.toMinuteOfDay() }.toSet()
        val doses = DoseCalculator.dosesOn(today, meds, takenToday)

        val tp = areas[SharedArea.TASKS]
        val defs = tp?.let(c::taskDefsOf).orEmpty()
        val doneToday = tp?.taskDone?.get(today.toEpochDay()).orEmpty().toSet()
        val tasks = defs.filter { it.isDueOn(today) }.map { DailyTask(it.id, it.title, it.id in doneToday) }
        val allTodos = tp?.let(c::todosOf).orEmpty()
        // Come nella scheda Oggi: quelle di oggi, quelle rimaste indietro e quelle fatte oggi; a parte le prossime.
        val todos = allTodos.filter { t -> if (t.done) t.day == today else !t.day.isAfter(today) }
            .sortedWith(compareBy<Todo> { it.time == null }.thenBy { it.time })
        val upcoming = allTodos.filter { !it.done && it.day.isAfter(today) }.sortedWith(compareBy<Todo> { it.day }.thenBy { it.time })

        val moods = areas[SharedArea.MOOD]?.let(c::moodsOf)
        val moodWeek = moods?.let { m ->
            val ok = if (meds.isEmpty()) emptyMap() else (0 until 30).map { today.minusDays(it.toLong()) }.mapNotNull { d ->
                val list = MedicineStats.dosesOf(meds, intakes, d)
                if (list.isEmpty()) null else d to list.all { r -> r.intake != null }
            }.toMap()
            MoodStats.week(m, today, ok)
        }
        val cycle = areas[SharedArea.CYCLE]?.let { CycleMath.compute(c.periodsOf(it), today) }

        val month = YearMonth.from(today)
        val money = areas[SharedArea.MONEY]
        val expenses = money?.let(c::expensesOf).orEmpty().filter { YearMonth.from(it.at) == month }.sortedByDescending { it.at }

        val statuses = listOfNotNull(
            if (SharedArea.DEADLINES in areas) Urgency.deadlines(deadlines, today, birthdays) else null,
            if (SharedArea.MEDICINES in areas) Urgency.medicines(meds, doses, now) else null,
            if (SharedArea.TASKS in areas) Urgency.tasks(tasks, defs.isNotEmpty(), todos, today, now) else null,
            if (moods != null) Urgency.mood(true, moods.containsKey(today), now) else null,
            if (cycle != null) Urgency.cycle(true, cycle, today) else null,
        )
        return PeerToday(
            today = today,
            sections = SectionOrdering.order(statuses, OrderSettings()),
            visibleDeadlines = Urgency.visibleDeadlines(deadlines, today),
            nextDeadline = deadlines.filterNot { it.isInWindow(today) }.minByOrNull { it.dueDate },
            birthdays = birthdays,
            medicines = meds,
            doses = doses,
            asNeededToday = intakes.filter { it.date == today }.groupBy({ it.medicineId }, { it.time }),
            tasks = tasks,
            taskRun = tp?.taskRun ?: 0,
            todos = todos,
            upcomingTodos = upcoming,
            moodToday = moods?.get(today),
            moodWeek = moodWeek,
            cycle = cycle,
            cycleDays = areas[SharedArea.CYCLE]?.let { c.cycleDaysOf(it, today) }.orEmpty(),
            cycleDiary = areas[SharedArea.CYCLE]?.let(c::cycleDiaryOf),
            expenses = expenses,
            categories = money?.let(c::categoriesOf).orEmpty(),
            notes = areas[SharedArea.NOTES]?.notes.orEmpty(),
            hasMoney = money != null,
            hasNotes = SharedArea.NOTES in areas,
            // Spesa: le liste ancora da fare (prima quelle con il giorno più vicino) e quelle fatte oggi.
            shopping = areas[SharedArea.SHOPPING]?.let(c::shoppingOf)
                ?.filter { l -> l.completedAt.let { it == null || ShoppingMath.doneDay(it, zone) == today } }
                ?.sortedWith(compareBy<ShoppingList> { it.completed }.thenBy(nullsLast()) { it.plannedDay }.thenBy { it.createdAt }),
            shopCurrency = areas[SharedArea.SHOPPING]?.shopCurrency ?: "EUR",
            diets = areas[SharedArea.DIET]?.let { DietMath.forToday(c.dietsOf(it), today) },
            // Spedizioni: quelle in viaggio e quelle consegnate oggi.
            parcels = areas[SharedArea.PARCELS]?.let(c::parcelsOf)
                ?.filter { p -> p.deliveredAt.let { it == null || ShoppingMath.doneDay(it, zone) == today } },
            prices = areas[SharedArea.PRICES]?.let(c::pricesOf),
            // Una persona sola: la chiave delle carte basta che sia uguale per tutte.
            loyalty = areas[SharedArea.LOYALTY]?.let { c.loyaltyOf(it, owner = "peer", ownerName = null) }
                ?.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.store.trim() }),
            // Come le carte: una persona sola; la stessa chiave delle ricette nei pasti delle diete ([SharedCodec.dietsOf]).
            recipes = areas[SharedArea.RECIPES]?.let { c.recipesOf(it, owner = "peer", ownerName = null) }
                ?.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name.trim() }),
        )
    }
}
