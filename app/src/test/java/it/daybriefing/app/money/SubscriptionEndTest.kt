package it.daybriefing.app.money

import it.daybriefing.app.data.money.SubscriptionEnd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SubscriptionEndTest {
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)

    @Test
    fun yearlyPaymentsUpToTheEndCountTheNextOne() {
        // Esempio dell'utente: 1000 € all'anno, restano 5 anni → 5000 €.
        val list = SubscriptionEnd.payments(d(2027, 1, 1), 12, d(2031, 1, 1))
        assertEquals(5, list.size)
        assertEquals(500_000, SubscriptionEnd.remainingCents(100_000, list, 0, d(2026, 1, 1)))
    }

    @Test
    fun endBetweenTwoPaymentsStopsAtTheLastOneBeforeIt() {
        val list = SubscriptionEnd.payments(d(2026, 12, 1), 1, d(2027, 3, 15))
        assertEquals(listOf(d(2026, 12, 1), d(2027, 1, 1), d(2027, 2, 1), d(2027, 3, 1)), list)
    }

    @Test
    fun endBeforeTheNextPaymentMeansNothingLeft() {
        assertTrue(SubscriptionEnd.payments(d(2026, 12, 1), 1, d(2026, 11, 30)).isEmpty())
    }

    @Test
    fun paymentsKeepTheChosenDayAfterShortMonths() {
        // Come le scadenze: 31 gennaio → 28 febbraio → 31 marzo.
        val list = SubscriptionEnd.payments(d(2027, 2, 28), 1, d(2027, 4, 30), monthDay = 31)
        assertEquals(listOf(d(2027, 2, 28), d(2027, 3, 31), d(2027, 4, 30)), list)
        // Con il 30 aprile come fine e il giorno 31: marzo c'è, aprile (30) anche.
        assertEquals(2, SubscriptionEnd.payments(d(2027, 2, 28), 1, d(2027, 3, 31), monthDay = 31).size)
        assertEquals(1, SubscriptionEnd.payments(d(2027, 2, 28), 1, d(2027, 3, 30), monthDay = 31).size)
    }

    @Test
    fun numberOfPaymentsGivesTheLastPaymentDate() {
        assertEquals(d(2031, 11, 1), SubscriptionEnd.lastPayment(d(2026, 12, 1), 1, 60))
        assertEquals(d(2026, 12, 1), SubscriptionEnd.lastPayment(d(2026, 12, 1), 1, 1))
        assertEquals(d(2030, 6, 10), SubscriptionEnd.lastPayment(d(2026, 6, 10), 12, 5))
        // E tornando indietro si ritrovano le stesse rate.
        assertEquals(60, SubscriptionEnd.payments(d(2026, 12, 1), 1, d(2031, 11, 1)).size)
    }

    @Test
    fun lastPaymentIsTheOneWithNoOtherBeforeTheEnd() {
        assertTrue(SubscriptionEnd.isLast(d(2031, 1, 1), 12, d(2031, 1, 1)))
        assertTrue(SubscriptionEnd.isLast(d(2027, 3, 1), 1, d(2027, 3, 31)))
        assertFalse(SubscriptionEnd.isLast(d(2027, 3, 1), 1, d(2027, 4, 1)))
        assertFalse(SubscriptionEnd.isLast(d(2027, 2, 28), 1, d(2027, 3, 31), monthDay = 31))
    }

    @Test
    fun interestChangesTheInstallmentsOfTheFollowingYears() {
        // Iniziata il 1° gennaio 2026, +10% all'anno: le rate del 2027 valgono il 10% in più di quelle del 2026.
        val start = d(2026, 1, 1)
        val yearly = SubscriptionEnd.payments(d(2026, 6, 1), 12, d(2028, 6, 1))
        assertEquals(100_000 + 110_000 + 121_000, SubscriptionEnd.remainingCents(100_000, yearly, 1000, start))
        // −10%: calano.
        assertEquals(100_000 + 90_000 + 81_000, SubscriptionEnd.remainingCents(100_000, yearly, -1000, start))
        // Mensile: cambia solo una volta all'anno, all'anniversario dell'inizio.
        val monthly = SubscriptionEnd.payments(d(2026, 11, 1), 1, d(2027, 2, 1))
        assertEquals(10_000 * 2 + 11_000 * 2, SubscriptionEnd.remainingCents(10_000, monthly, 1000, start))
    }

    @Test
    fun theWrittenInstallmentIsTheOneOfTheNextPayment() {
        // Iniziata 3 anni fa: la rata scritta è quella di adesso, non quella del primo anno.
        val start = d(2023, 3, 1)
        val list = SubscriptionEnd.payments(d(2026, 12, 1), 12, d(2027, 12, 1))
        assertEquals(100_000 + 102_000, SubscriptionEnd.remainingCents(100_000, list, 200, start))
    }

    @Test
    fun interestTypedByHand() {
        assertEquals(0, SubscriptionEnd.parseInterest(""))
        assertEquals(250, SubscriptionEnd.parseInterest("2,5"))
        assertEquals(250, SubscriptionEnd.parseInterest("2.5"))
        assertEquals(-300, SubscriptionEnd.parseInterest("-3"))
        assertEquals(1, SubscriptionEnd.parseInterest("0,01"))
        assertEquals(10_000, SubscriptionEnd.parseInterest("100"))
        assertNull(SubscriptionEnd.parseInterest("-"))
        assertNull(SubscriptionEnd.parseInterest("2,5,1"))
        assertNull(SubscriptionEnd.parseInterest("-100"))
        assertNull(SubscriptionEnd.parseInterest("100,5"))
        assertNull(SubscriptionEnd.parseInterest("0,001"))
    }

    @Test
    fun interestFilterKeepsOnlyOneLeadingMinus() {
        assertEquals("-2,5", SubscriptionEnd.interestChars("-2,5"))
        assertEquals("25", SubscriptionEnd.interestChars("2-5"))
        assertEquals("-3", SubscriptionEnd.interestChars("--3"))
        assertEquals("3", SubscriptionEnd.interestChars("3%"))
    }
}
