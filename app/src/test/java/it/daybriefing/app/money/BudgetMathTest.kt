package it.daybriefing.app.money

import it.daybriefing.app.data.money.Budget
import it.daybriefing.app.data.money.BudgetMath
import it.daybriefing.app.data.money.Expense
import it.daybriefing.app.data.money.Subscription
import it.daybriefing.app.data.money.SubscriptionPayment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class BudgetMathTest {
    private val at = LocalDateTime.of(2026, 11, 11, 12, 0)
    private fun e(cents: Long, cat: Long?, income: Boolean = false, cur: String = "€") = Expense(0, cents, cur, income, cat, "", null, at, false)

    @Test
    fun spentCountsOnlyExpensesOfTheCategoryAndCurrency() {
        val list = listOf(e(1000, 1), e(500, 2), e(700, 1, income = true), e(300, 1, cur = "$"))
        assertEquals(1000, BudgetMath.spent(list, Budget(1, 5000, "€")))
        assertEquals(1500, BudgetMath.spent(list, Budget(0, 5000, "€")))
    }

    @Test
    fun thresholdsAreAnnouncedOnce() {
        val b = Budget(0, 10_000, "€")
        assertNull(BudgetMath.newThreshold(7_900, b, emptySet()))
        assertEquals(80, BudgetMath.newThreshold(8_000, b, emptySet()))
        assertNull(BudgetMath.newThreshold(9_000, b, setOf(80)))
        assertEquals(100, BudgetMath.newThreshold(10_500, b, setOf(80)))
        assertEquals(100, BudgetMath.newThreshold(10_500, b, emptySet()))
    }

    @Test
    fun thresholdsNoLongerReachedAreForgotten() {
        // Revisione, parte 3 punto 40: «Annulla» dopo un abbonamento «fatto» toglie la spesa; le soglie che non sono
        // più raggiunte tornano da avvisare, le altre restano.
        val budgets = listOf(Budget(0, 10_000, "€"), Budget(1, 5_000, "€"), Budget(2, 1_000, "€"))
        val alerted = setOf(
            "2026-11|0|80", "2026-11|0|100", // totale: dopo l'annullamento 85% → resta solo l'80%
            "2026-11|1|80", // Alimentari: 50% → torna da avvisare
            "2026-11|2|80", "2026-11|2|100", // Trasporti: 150% → restano tutte e due
            "2026-11|9|100", // budget non più esistente: non si tocca
            "2026-10|1|100", // altro mese: non si tocca
        )
        val list = listOf(e(2_500, 1), e(4_500, null), e(1_500, 2))
        assertEquals(
            setOf("2026-11|0|80", "2026-11|2|80", "2026-11|2|100", "2026-11|9|100", "2026-10|1|100"),
            BudgetMath.stillReached(alerted, "2026-11", budgets, list),
        )
    }

    @Test
    fun monthlyCostOfSubscriptions() {
        val subs = listOf(
            Subscription(name = "Netflix", cents = 1299, currency = "€"),
            Subscription(name = "Assicurazione", cents = 12_000, currency = "€", everyMonths = 12),
        )
        assertEquals(mapOf("€" to 2299L), BudgetMath.monthlySubscriptions(subs))
    }

    private fun d(m: Int, day: Int) = LocalDate.of(2026, m, day)

    @Test
    fun latePaymentIsRecordedToday() {
        // Affitto entro il 5 novembre pagato il 7: la spesa va al 7; i doppioni si cercano dal 2 al 7.
        assertEquals(d(11, 7), SubscriptionPayment.day(d(11, 5), d(12, 5), d(11, 7)))
        assertEquals(d(11, 2)..d(11, 7), SubscriptionPayment.duplicateRange(d(11, 5), d(12, 5), d(11, 7)))
    }

    @Test
    fun paymentsInArrearsGoToTheirDueDate() {
        // Segnati il 17 novembre: agosto, settembre e ottobre nel loro giorno (anche il pagamento dopo è passato),
        // novembre oggi (il prossimo, 1° dicembre, non è ancora arrivato).
        val today = d(11, 17)
        assertEquals(d(8, 1), SubscriptionPayment.day(d(8, 1), d(9, 1), today))
        assertEquals(d(10, 1), SubscriptionPayment.day(d(10, 1), d(11, 1), today))
        assertEquals(today, SubscriptionPayment.day(d(11, 1), d(12, 1), today))
        // I doppioni di agosto si cercano solo in agosto (dal 29 luglio), non nel periodo dopo.
        assertEquals(d(7, 29)..d(8, 31), SubscriptionPayment.duplicateRange(d(8, 1), d(9, 1), today))
        // Novembre: dal 29 ottobre a oggi, così non trova il pagamento di ottobre.
        assertEquals(d(10, 29)..today, SubscriptionPayment.duplicateRange(d(11, 1), d(12, 1), today))
    }

    @Test
    fun earlyPaymentIsRecordedToday() {
        // Segnato in anticipo (dalla notifica 3 giorni prima): oggi.
        assertEquals(d(11, 28), SubscriptionPayment.day(d(12, 1), d(1, 1).plusYears(1), d(11, 28)))
        assertEquals(d(11, 25)..d(11, 28), SubscriptionPayment.duplicateRange(d(12, 1), d(1, 1).plusYears(1), d(11, 28)))
    }
}
