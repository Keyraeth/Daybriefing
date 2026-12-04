package it.daybriefing.app.dashboard

import it.daybriefing.app.data.diet.Diet
import it.daybriefing.app.data.health.HealthRepository
import it.daybriefing.app.data.health.Mood
import it.daybriefing.app.data.parcels.Parcel
import it.daybriefing.app.data.parcels.ParcelStatus
import it.daybriefing.app.data.prices.PriceItem
import it.daybriefing.app.data.shopping.ShoppingList
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.Dose
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.model.SectionType
import it.daybriefing.app.model.SectionType.*
import it.daybriefing.app.model.TaskDef
import it.daybriefing.app.model.Todo
import it.daybriefing.app.ordering.OrderMode
import it.daybriefing.app.ordering.OrderSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/**
 * Rete del consolidamento (capitolo 1, 24/11/2026): `DashboardUiState.withSections` deve dare la sua urgenza a ogni
 * [SectionType]. Una sezione nuova dimenticata lì non compariva mai in 'Oggi', senza nessun errore: dal capitolo 4 un
 * `when` completo la fa mancare già alla compilazione, e questo test controlla che il suo ramo dia davvero la sezione.
 * Fissa anche l'ordine di oggi.
 */
class DashboardSectionsTest {

    private val today = LocalDate.now()

    /** Uno stato in cui ogni sezione ha qualcosa da mostrare. */
    private fun everything(order: OrderSettings) = DashboardUiState(
        deadlines = listOf(Deadline(1, "Bollo", today.plusDays(1), notifyDaysBefore = 7)),
        medicines = listOf(Medicine(1, "Vitamina", "1", listOf(LocalTime.NOON))),
        taskDefs = listOf(TaskDef(1, "Camminare")),
        followsSomething = true,
        health = HealthRepository.Prefs(mood = true, cycle = true),
        shoppingToday = listOf(ShoppingList(1, "Spesa", today, null, 0, emptyList())),
        dietsToday = listOf(Diet(1, "Dieta", byWeekday = false, entries = emptyList())),
        parcelsToday = listOf(Parcel(1, "123", null, null, "Scarpe", ParcelStatus.OUT_FOR_DELIVERY, emptyList(), null, 0, 0, null)),
        pricesBelow = listOf(PriceItem(1, "https://x.it", "Lampada", null, "x.it", "€", 900, 1000, true, null, 0, 0, emptyList())),
        orderSettings = order,
    ).withSections()

    @Test fun everySectionTypeCanAppearInToday() {
        val sections = everything(OrderSettings(OrderMode.DYNAMIC)).sections
        assertEquals(SectionType.entries.toSet(), sections.toSet())
        assertEquals(SectionType.entries.size, sections.size)
    }

    @Test fun fixedOrderOfToday() {
        assertEquals(
            listOf(WEATHER, MEDICINES, TASKS, DEADLINES, PARCELS, SHOPPING, DIET, CYCLE, MOOD, NEWS, PRICES),
            everything(OrderSettings(OrderMode.FIXED_DEFAULT)).sections,
        )
    }

    @Test fun manualOrderPutsTheMissingSectionsAtTheEndInTheDefaultOrder() {
        val sections = everything(OrderSettings(OrderMode.MANUAL, manualOrder = listOf(PRICES, NEWS))).sections
        assertEquals(listOf(PRICES, NEWS, WEATHER, MEDICINES, TASKS, DEADLINES, PARCELS, SHOPPING, DIET, CYCLE, MOOD), sections)
    }

    /** All'inizio il meteo sta in cima anche quando altre sezioni sono più urgenti (scelta dell'utente del 30/11/2026). */
    @Test fun weatherOnTopByDefault() {
        assertEquals(WEATHER, everything(OrderSettings()).sections.first())
    }

    /** Senza dati e senza sezioni facoltative accese resta solo il meteo (che invita a scegliere le città). */
    @Test fun withNothingOnlyTheWeatherIsShown() {
        assertEquals(listOf(WEATHER), DashboardUiState().withSections().sections)
    }

    /**
     * Il giorno lo dà chi ricalcola (capitolo 5: la data unica dell'app, `Today`). Prima `withSections` leggeva
     * `LocalDate.now()` da sola e dopo mezzanotte `today` poteva essere già domani mentre dosi e cose da fare erano
     * ancora quelle di ieri.
     */
    @Test fun recomputingUsesTheGivenDay() {
        val day = LocalDate.of(2026, 11, 25)
        assertEquals(day, DashboardUiState(today = LocalDate.of(2020, 1, 1)).withSections(day, LocalTime.NOON).today)
    }

    /**
     * L'umore segnato ieri non conta come segnato oggi: passata la mezzanotte la sezione torna da fare e sale sopra il
     * meteo senza città (15 contro 5); finché è segnata, è completata e va in fondo. «Meteo sempre in cima» spento,
     * altrimenti il meteo resterebbe primo comunque.
     */
    @Test fun moodOfYesterdayIsNotTodays() {
        val yesterday = LocalDate.of(2026, 11, 24)
        val state = DashboardUiState(
            health = HealthRepository.Prefs(mood = true),
            moods = mapOf(yesterday to Mood(yesterday, 4)),
            orderSettings = OrderSettings(OrderMode.DYNAMIC, weatherOnTop = false),
        )
        assertEquals(listOf(WEATHER, MOOD), state.withSections(yesterday, LocalTime.of(23, 59)).sections)
        assertEquals(listOf(MOOD, WEATHER), state.withSections(yesterday.plusDays(1), LocalTime.of(0, 1)).sections)
    }

    /**
     * Le dosi si giudicano con l'ora data: una dose delle 22:00 non presa vale 40 alle 19:00 (sotto una cosa da fare
     * in ritardo, 70) e 85 alle 22:31, quando è in ritardo anche lei (sopra).
     */
    @Test fun doseLatenessUsesTheGivenTime() {
        val day = LocalDate.of(2026, 11, 24)
        val med = Medicine(1, "Vitamina", "1", listOf(LocalTime.of(22, 0)))
        val state = DashboardUiState(
            medicines = listOf(med),
            doses = listOf(Dose(med, LocalTime.of(22, 0), taken = false)),
            todos = listOf(Todo(1, "Chiamare", day, LocalTime.of(9, 0))),
            orderSettings = OrderSettings(OrderMode.DYNAMIC, weatherOnTop = false),
        )
        assertEquals(listOf(TASKS, MEDICINES, WEATHER), state.withSections(day, LocalTime.of(19, 0)).sections)
        assertEquals(listOf(MEDICINES, TASKS, WEATHER), state.withSections(day, LocalTime.of(22, 31)).sections)
    }

    /** Una scadenza di oggi resta tra quelle da mostrare anche passata la mezzanotte (scaduta, non fatta). */
    @Test fun deadlineOfYesterdayStaysVisibleAfterMidnight() {
        val day = LocalDate.of(2026, 11, 30)
        val state = DashboardUiState(deadlines = listOf(Deadline(1, "Bollo", day, notifyDaysBefore = 0)))
        assertEquals(state.deadlines, state.withSections(day.plusDays(1), LocalTime.of(0, 1)).visibleDeadlines)
        assertEquals(LocalDate.of(2026, 12, 1), state.withSections(day.plusDays(1), LocalTime.of(0, 1)).today)
    }
}
