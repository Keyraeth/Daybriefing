package it.daybriefing.app.data.shopping

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class LoyaltyTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 11, 15)

    private fun card(id: Long, store: String, at: Long = id) = LoyaltyCard(id = id, store = store, number = "123", createdAt = at)
    private fun list(id: Long, store: String, planned: LocalDate?, at: Long = id, completedAt: Long? = null) =
        ShoppingList(id, "", planned, completedAt, at, emptyList(), store = store)

    @Test fun theCardOfTheListStoreIsFoundWhateverTheSpelling() {
        val cards = listOf(card(1, "Esselunga"), card(2, "Coop"))
        assertEquals(1L, LoyaltyMath.cardFor("  esselunga ", cards)?.id)
        assertEquals(2L, LoyaltyMath.cardFor("COOP", cards)?.id)
        assertNull(LoyaltyMath.cardFor("", cards))
        assertNull(LoyaltyMath.cardFor("Lidl", cards))
    }

    @Test fun cardsOfTodaysShoppingComeFirstTheRestAlphabetically() {
        val cards = listOf(card(1, "Esselunga"), card(2, "coop"), card(3, "Lidl"), card(4, "Bennet"))
        val lists = listOf(
            list(10, "Lidl", today),
            list(11, "Esselunga", today.plusDays(1)), // domani: non conta
            list(12, "", today), // senza negozio
        )
        val o = LoyaltyMath.ordered(cards, lists, today, zone)
        assertEquals(listOf(3L, 4L, 2L, 1L), o.cards.map { it.id })
        assertEquals(setOf("me#3"), o.forToday)
    }

    @Test fun aShoppingDoneTodayStillPutsItsCardFirst() {
        val doneToday = today.atTime(10, 0).toInstant(zone).toEpochMilli()
        val o = LoyaltyMath.ordered(listOf(card(1, "Coop"), card(2, "Esselunga")), listOf(list(10, "Esselunga", null, completedAt = doneToday)), today, zone)
        assertEquals(listOf(2L, 1L), o.cards.map { it.id })
        assertEquals(setOf("me#2"), o.forToday)
    }

    @Test fun sharedCardsFollowMineWithoutDuplicatesAndMineWinsForTheList() {
        val mine = listOf(card(1, "Esselunga"))
        val shared = listOf(
            LoyaltyCard(id = 1, store = "Coop", number = "9", owner = "g|anna", ownerName = "Anna"), // stesso id della mia: chiave diversa
            LoyaltyCard(id = 2, store = " esselunga", number = "123", owner = "g|anna"), // uguale alla mia: non si ripete
            LoyaltyCard(id = 3, store = "Esselunga", number = "555", owner = "g|anna"), // altra carta dello stesso negozio
            LoyaltyCard(id = 1, store = "Coop", number = "9", owner = "h|anna"), // la stessa da un altro gruppo
        )
        val all = LoyaltyMath.withShared(mine, shared)
        assertEquals(listOf("me#1", "g|anna#1", "g|anna#3"), all.map { it.key })
        assertTrue(LoyaltyMath.cardFor("Esselunga", all)!!.mine)
        assertEquals("g|anna#1", LoyaltyMath.cardFor("coop", all)?.key)
        // Oggi da Esselunga: prima la mia, poi quella condivisa.
        val o = LoyaltyMath.ordered(all, listOf(list(10, "Esselunga", today)), today, zone)
        assertEquals(listOf("me#1", "g|anna#3", "g|anna#1"), o.cards.map { it.key })
        assertEquals(setOf("me#1", "g|anna#3"), o.forToday)
    }

    @Test fun storesUsedBeforeAreDistinctAndMostRecentFirst() {
        val lists = listOf(list(1, "Esselunga", null, at = 10), list(2, "esselunga ", null, at = 30), list(3, "", null, at = 40))
        val cards = listOf(card(5, "Coop", at = 20))
        assertEquals(listOf("esselunga", "Coop"), LoyaltyMath.stores(lists, cards))
    }

    @Test fun barcodesAreDrawnOnlyWhenTheNumberFitsTheirType() {
        assertNotNull(LoyaltyBarcode.encode("4006381333931", "EAN_13"))
        assertNull(LoyaltyBarcode.encode("4006381333932", "EAN_13")) // cifra di controllo sbagliata
        assertNull(LoyaltyBarcode.encode("ABC", "EAN_13"))
        val bars = LoyaltyBarcode.encode("FID-0042 77", LoyaltyBarcode.BARCODE)
        assertNotNull(bars)
        assertEquals(1, bars!!.height)
        val qr = LoyaltyBarcode.encode("https://esempio.it/carta/0042", LoyaltyBarcode.QR)
        assertNotNull(qr)
        assertEquals(qr!!.width, qr.height)
        assertNull(LoyaltyBarcode.encode("123", null))
        assertNull(LoyaltyBarcode.encode("   ", LoyaltyBarcode.BARCODE))
        assertNull(LoyaltyBarcode.encode("123", "SCONOSCIUTO"))
        assertTrue(LoyaltyBarcode.isSquare("QR_CODE") && !LoyaltyBarcode.isSquare("EAN_13"))
    }
}
