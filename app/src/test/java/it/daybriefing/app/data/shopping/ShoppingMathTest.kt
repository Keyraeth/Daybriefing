package it.daybriefing.app.data.shopping

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

class ShoppingMathTest {
    private val zone = ZoneId.of("Europe/Rome")

    private fun item(price: Long?, bought: Boolean = true, id: Long = 0) = ShoppingItem(id, 1, "x", null, price, bought)

    private fun list(id: Long, at: LocalDateTime?, vararg prices: Long?) = ShoppingList(
        id = id, name = "", plannedDay = null, completedAt = at?.atZone(zone)?.toInstant()?.toEpochMilli(), createdAt = 0,
        items = prices.map { item(it) },
    )

    @Test fun totalIsFullPartialOrMissing() {
        val full = ShoppingMath.total(listOf(item(150), item(250)))
        assertEquals(400, full.cents)
        assertFalse(full.partial || full.none)

        val partial = ShoppingMath.total(listOf(item(150), item(null), item(100)))
        assertEquals(250, partial.cents)
        assertTrue(partial.partial)
        assertEquals(1, partial.missing)

        val none = ShoppingMath.total(listOf(item(null), item(null)))
        assertTrue(none.none)
        assertFalse(none.partial)
    }

    @Test fun historyGroupsCompletedListsByMonthWithTotals() {
        val lists = listOf(
            list(1, LocalDateTime.of(2026, 11, 10, 18, 0), 1000, 500),
            list(2, LocalDateTime.of(2026, 11, 3, 9, 0), 300, null),
            list(3, LocalDateTime.of(2026, 10, 28, 12, 0), 700),
            list(4, null, 999), // ancora aperta: non è nello storico
            // Mezzanotte e mezza in Italia è ancora il 31 ottobre in UTC: conta il giorno italiano.
            list(5, LocalDateTime.of(2026, 11, 1, 0, 30), null),
        )
        val h = ShoppingMath.history(lists, zone)
        assertEquals(listOf(YearMonth.of(2026, 11), YearMonth.of(2026, 10)), h.map { it.month })
        val nov = h[0]
        assertEquals(listOf(1L, 2L, 5L), nov.lists.map { it.id })
        assertEquals(1800, nov.total.cents)
        assertTrue(nov.total.partial) // due articoli senza prezzo nel mese
        assertEquals(700, h[1].total.cents)
        assertFalse(h[1].total.partial)
    }

    @Test fun todayShowsListsPlannedForTodayAndThoseDoneToday() {
        val today = java.time.LocalDate.of(2026, 11, 14)
        val lists = listOf(
            list(1, LocalDateTime.of(2026, 11, 14, 10, 0), 100), // fatta oggi
            list(2, null).copy(plannedDay = today, createdAt = 5), // da fare oggi
            list(3, null).copy(plannedDay = today.plusDays(1)), // domani
            list(4, LocalDateTime.of(2026, 11, 13, 10, 0)).copy(plannedDay = today), // prevista oggi ma già fatta ieri
            list(5, null), // senza data
            list(6, null).copy(plannedDay = today, createdAt = 1),
        )
        // Prima le aperte (in ordine di creazione), poi le fatte.
        assertEquals(listOf(6L, 2L, 1L), ShoppingMath.ofDay(lists, today, zone).map { it.id })
    }

    @Test fun namesForANewListHaveNoDuplicates() {
        // Vince la prima scrittura; spazi e righe vuote spariscono.
        assertEquals(
            listOf(NewShoppingItem("Latte", "a.jpg"), NewShoppingItem("pane")),
            ShoppingMath.distinctItems(listOf(NewShoppingItem(" Latte", "a.jpg"), NewShoppingItem("pane"), NewShoppingItem(""), NewShoppingItem("latte ", "b.jpg"), NewShoppingItem("Pane"))),
        )
    }
}
