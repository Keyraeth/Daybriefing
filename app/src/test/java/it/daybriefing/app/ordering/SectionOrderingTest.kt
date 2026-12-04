package it.daybriefing.app.ordering

import it.daybriefing.app.model.CityWeather
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.SectionType
import it.daybriefing.app.model.SectionType.*
import it.daybriefing.app.model.Todo
import it.daybriefing.app.model.WeatherKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class SectionOrderingTest {

    private val statuses = listOf(
        SectionStatus(WEATHER, urgency = 45, completed = false),
        SectionStatus(DEADLINES, urgency = 90, completed = false),
        SectionStatus(MEDICINES, urgency = 70, completed = false),
        SectionStatus(TASKS, urgency = 0, completed = true),
        SectionStatus(NEWS, urgency = 20, completed = false),
    )

    /** Con «Meteo sempre in cima» spento il meteo segue l'urgenza come le altre. */
    private val byUrgencyOnly = OrderSettings(OrderMode.DYNAMIC, weatherOnTop = false)

    @Test
    fun dynamic_sortsByUrgency_completedLast() {
        val order = SectionOrdering.order(statuses, byUrgencyOnly)
        assertEquals(listOf(DEADLINES, MEDICINES, WEATHER, NEWS, TASKS), order)
    }

    /**
     * Scelta dell'utente del 30/11/2026: all'inizio il meteo sta sempre in cima, così lo si trova sempre nello stesso
     * posto; le altre sezioni seguono l'urgenza.
     */
    @Test
    fun weatherIsOnTopByDefault_theRestByUrgency() {
        assertTrue(OrderSettings().weatherOnTop)
        val calm = statuses.map { if (it.type == WEATHER) it.copy(urgency = 5) else it }
        assertEquals(listOf(WEATHER, DEADLINES, MEDICINES, NEWS, TASKS), SectionOrdering.order(calm, OrderSettings()))
    }

    /** Toccare una priorità del meteo spegne «Meteo sempre in cima»: il meteo torna a seguire l'urgenza. */
    @Test
    fun choosingAWeatherPriorityTurnsOffWeatherOnTop() {
        val high = OrderSettings().withPriority(WEATHER, SectionPriority.HIGH)
        assertFalse(high.weatherOnTop)
        assertEquals(SectionPriority.HIGH, high.priorityOf(WEATHER))
        // La priorità di un'altra sezione non lo tocca.
        val meds = OrderSettings().withPriority(MEDICINES, SectionPriority.LOW)
        assertTrue(meds.weatherOnTop)
        assertEquals(SectionPriority.LOW, meds.priorityOf(MEDICINES))
    }

    /** Dopo le 23:00 «fra un'ora» passa la mezzanotte: una cosa da fare delle 23:50 è lo stesso entro un'ora (punto 29). */
    @Test
    fun tasksWithinAnHourLateInTheEvening() {
        val today = LocalDate.of(2026, 11, 18)
        val todo = Todo(1, "Chiamare", today, LocalTime.of(23, 50))
        assertEquals(60, Urgency.tasks(emptyList(), todos = listOf(todo), today = today, now = LocalTime.of(23, 20))!!.urgency)
        assertEquals(30, Urgency.tasks(emptyList(), todos = listOf(todo), today = today, now = LocalTime.of(22, 40))!!.urgency)
    }

    /**
     * Revisione del 30/11/2026 (approvata dall'utente): ciò che non riguarda oggi (una scadenza oltre domani, un prezzo
     * sotto la soglia) sta sotto le cose da fare di oggi; il meteo di una giornata tranquilla sopra notizie e umore.
     */
    @Test
    fun thingsNotForTodayStayBelowTodaysTasks() {
        val today = LocalDate.of(2026, 11, 30)
        val todo = Todo(1, "Chiamare", today, null)
        val tasks = Urgency.tasks(emptyList(), todos = listOf(todo), today = today, now = LocalTime.of(7, 30))!!.urgency
        val farDeadline = Urgency.deadlines(listOf(Deadline(1, "Bollo", today.plusDays(5), notifyDaysBefore = 7)), today)!!.urgency
        val price = Urgency.prices(1)!!.urgency
        val calm = Urgency.weather(listOf(CityWeather("x", "Bologna", false, WeatherKind.SUNNY, tempNow = 10, tempMin = 5, tempMax = 14, rain = emptyList()))).urgency
        val news = Urgency.news(listOf(), followsSomething = true)!!.urgency
        val mood = Urgency.mood(enabled = true, loggedToday = false, now = LocalTime.of(7, 30))!!.urgency
        assertTrue(farDeadline < tasks)
        assertTrue(price < tasks)
        assertTrue(calm < tasks)
        assertTrue(calm > news && calm > mood)
        // Scadenze di domani, di oggi e scadute restano in alto come prima.
        assertEquals(65, Urgency.deadlines(listOf(Deadline(1, "Bollo", today.plusDays(1), notifyDaysBefore = 7)), today)!!.urgency)
    }

    @Test
    fun dynamic_respectsUserWeights() {
        val settings = byUrgencyOnly.copy(weights = mapOf(WEATHER to 3f))
        val order = SectionOrdering.order(statuses, settings)
        assertEquals(WEATHER, order.first())
    }

    @Test
    fun fixed_neverReorders() {
        val order = SectionOrdering.order(statuses.shuffled(), OrderSettings(OrderMode.FIXED_DEFAULT))
        assertEquals(listOf(WEATHER, MEDICINES, TASKS, DEADLINES, NEWS), order)
    }

    @Test
    fun moveAndSaveRoundTrip() {
        val moved = OrderSettings(OrderMode.MANUAL).move(NEWS, -1).move(NEWS, -1)
        assertEquals(
            listOf(WEATHER, MEDICINES, TASKS, DEADLINES, PARCELS, SHOPPING, DIET, NEWS, SectionType.CYCLE, SectionType.MOOD, PRICES),
            moved.manualOrder,
        )
        assertEquals(moved.manualOrder, OrderSettingsCodec.decodeOrder(OrderSettingsCodec.encodeOrder(moved.manualOrder)))
        // Il primo non sale oltre la cima.
        assertEquals(moved, moved.move(WEATHER, -1))

        val weights = mapOf(MEDICINES to SectionPriority.HIGH.weight, NEWS to SectionPriority.LOW.weight)
        assertEquals(weights, OrderSettingsCodec.decodeWeights(OrderSettingsCodec.encodeWeights(weights)))
        assertEquals(SectionPriority.HIGH, OrderSettings(weights = weights).priorityOf(MEDICINES))
        assertEquals(SectionPriority.NORMAL, OrderSettings(weights = weights).priorityOf(WEATHER))
    }

    @Test
    fun corruptedSettingsFallBackToDefaults() {
        assertEquals(SectionType.entries, OrderSettingsCodec.decodeOrder("NEWS,???,WEATHER").sorted())
        assertEquals(NEWS, OrderSettingsCodec.decodeOrder("NEWS,???,WEATHER").first())
        assertEquals(emptyMap<SectionType, Float>(), OrderSettingsCodec.decodeWeights("garbage"))
    }

    @Test
    fun shoppingAndDietOnlyWhenThereIsSomethingToday() {
        assertEquals(null, Urgency.shopping(open = 0, done = 0))
        assertEquals(30, Urgency.shopping(open = 1, done = 1)!!.urgency)
        assertEquals(true, Urgency.shopping(open = 0, done = 2)!!.completed)
        assertEquals(null, Urgency.diet(false))
        assertEquals(DIET, Urgency.diet(true)!!.type)
    }

    @Test
    fun parcelsAndPricesOnlyWhenThereIsSomethingToday() {
        assertEquals(null, Urgency.parcels(arriving = 0, delivered = 0))
        assertEquals(50, Urgency.parcels(arriving = 1, delivered = 1)!!.urgency)
        assertEquals(true, Urgency.parcels(arriving = 0, delivered = 1)!!.completed)
        assertEquals(null, Urgency.prices(0))
        assertEquals(PRICES, Urgency.prices(2)!!.type)
    }

    @Test
    fun manual_usesUserOrder_andHidesMissingSections() {
        val visible = statuses.filter { it.type != NEWS } // nessun topic seguito
        val settings = OrderSettings(OrderMode.MANUAL, manualOrder = listOf(TASKS, NEWS, WEATHER))
        val order = SectionOrdering.order(visible, settings)
        assertEquals(listOf(TASKS, WEATHER, MEDICINES, DEADLINES), order)
    }
}
