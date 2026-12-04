package it.daybriefing.app.report

import it.daybriefing.app.data.health.Mood
import it.daybriefing.app.data.medicines.DoseDay
import it.daybriefing.app.data.money.Expense
import it.daybriefing.app.data.money.Subscription
import it.daybriefing.app.data.report.MonthInputs
import it.daybriefing.app.data.report.MonthLink
import it.daybriefing.app.data.report.MonthReportMath
import it.daybriefing.app.model.TaskDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class MonthReportTest {
    private val month = YearMonth.of(2026, 10)
    private val today = LocalDate.of(2026, 11, 11)
    private fun day(d: Int) = month.atDay(d)
    private fun spend(d: Int, cents: Long) = Expense(0, cents, "€", false, null, "", null, day(d).atTime(12, 0), false)

    private fun inputs(moods: Map<LocalDate, Mood>, expenses: List<Expense>) = MonthInputs(
        month, today, moods, expenses, emptyList(), emptyMap(), emptyList(), emptyList(), emptyMap(), emptyMap(), emptyList(), emptyList(),
    )

    @Test
    fun spendingByMoodNeedsThreeDaysPerGroup() {
        val moods = (1..3).associate { day(it) to Mood(day(it), 1) } + (4..6).associate { day(it) to Mood(day(it), 5) }
        val expenses = (1..3).map { spend(it, 3000) } + (4..6).map { spend(it, 1000) }
        val r = MonthReportMath.build(inputs(moods, expenses), "€")
        val link = r.links.filterIsInstance<MonthLink.SpendByMood>().single()
        assertEquals(3000, link.lowAvg)
        assertEquals(1000, link.goodAvg)
        assertEquals(12000, r.spent)

        val few = MonthReportMath.build(inputs(moods.filterKeys { it != day(1) && it != day(2) }, expenses), "€")
        assertTrue(few.links.isEmpty())
    }

    @Test
    fun otherCurrenciesHaveTheirOwnTotal() {
        // Scelta dell'utente del 20/11/2026: una spesa di 30 $ con il mese in € compare in «Altre valute», non sparisce.
        // Le entrate e le spese fuori dal mese non contano; le valute non si sommano tra loro.
        val other = { d: Int, cents: Long, cur: String, income: Boolean -> spend(d, cents).copy(currency = cur, income = income) }
        val expenses = listOf(
            spend(1, 5000),
            other(2, 3000, "$", false),
            other(3, 1000, "$", false),
            other(4, 1200, "£", false),
            other(5, 9900, "$", true),
            other(6, 700, "£", false).copy(at = YearMonth.of(2026, 9).atDay(6).atTime(12, 0)),
        )
        val r = MonthReportMath.build(inputs(emptyMap(), expenses), "€")
        assertEquals(5000, r.spent)
        assertEquals(listOf("$" to 4000L, "£" to 1200L), r.otherSpent)
        assertTrue(MonthReportMath.build(inputs(emptyMap(), listOf(spend(1, 5000))), "€").otherSpent.isEmpty())
    }

    @Test
    fun otherCurrenciesShowTheirCategories() {
        // Scelta dell'utente del 21/11/2026 (collaudo giro 11, test 3.1): per ogni altra valuta anche le sue categorie,
        // dalla più alta, al massimo tre come per la valuta principale; senza categoria = nome nullo.
        val names = mapOf(1L to "🍝 Ristoranti", 2L to "🚌 Trasporti", 3L to "🎁 Regali", 4L to "🏨 Hotel")
        val other = { d: Int, cents: Long, cur: String, cat: Long? -> spend(d, cents).copy(currency = cur, categoryId = cat) }
        val expenses = listOf(
            spend(1, 5000).copy(categoryId = 1),
            other(2, 2000, "$", 1), other(3, 1000, "$", 1), other(4, 1000, "$", 2), other(5, 500, "$", 3), other(6, 200, "$", 4),
            other(7, 1200, "£", null),
        )
        val r = MonthReportMath.build(inputs(emptyMap(), expenses).copy(categoryNames = names), "€")
        assertEquals(
            mapOf(
                "$" to listOf("🍝 Ristoranti" to 3000L, "🚌 Trasporti" to 1000L, "🎁 Regali" to 500L),
                "£" to listOf(null to 1200L),
            ),
            r.otherTop,
        )
        assertEquals(listOf("🍝 Ristoranti" to 5000L), r.topCategories)
    }

    @Test
    fun countsOnlyDaysOfTheMonthUntilToday() {
        val r = MonthReportMath.build(inputs(emptyMap(), emptyList()), "€")
        assertEquals(31, r.days)
        val current = MonthReportMath.build(inputs(emptyMap(), emptyList()).copy(month = YearMonth.of(2026, 11)), "€")
        assertEquals(11, current.days)
    }

    @Test
    fun todayCountsOnlyWhenAlreadyComplete() {
        // Oggi (11 novembre) è in corso: abitudine non ancora fatta e dosi della sera non ancora prese non sono
        // «giorni mancati»; conta solo se è già completo, come nello Storico.
        val nov = YearMonth.of(2026, 11)
        val water = TaskDef(1, "Acqua", createdOn = nov.atDay(10))
        val doses = mapOf(
            nov.atDay(10) to DoseDay(nov.atDay(10), 2, 2),
            today to DoseDay(today, 2, 1),
        )
        val base = inputs(emptyMap(), emptyList()).copy(
            month = nov, taskDefs = listOf(water), taskHistory = mapOf(nov.atDay(10) to setOf(1L)), doseDays = doses,
        )
        val inProgress = MonthReportMath.build(base, "€")
        assertEquals(1, inProgress.habitDays)
        assertEquals(1, inProgress.habitCompleteDays)
        assertEquals(2, inProgress.dosesScheduled)
        assertEquals(2, inProgress.dosesTaken)

        val done = MonthReportMath.build(
            base.copy(
                taskHistory = mapOf(nov.atDay(10) to setOf(1L), today to setOf(1L)),
                doseDays = doses + (today to DoseDay(today, 2, 2)),
            ),
            "€",
        )
        assertEquals(2, done.habitDays)
        assertEquals(2, done.habitCompleteDays)
        assertEquals(4, done.dosesScheduled)
        assertEquals(4, done.dosesTaken)
    }

    @Test
    fun cancelledSubscriptionStillCountsInEarlierMonths() {
        // Disdetto il 5 novembre: conta in ottobre, non a novembre.
        val cancelled = Subscription(1, "Musica", 1000, "€", deletedAt = LocalDate.of(2026, 11, 5).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
        val active = Subscription(2, "Film", 500, "€")
        val oct = MonthReportMath.build(inputs(emptyMap(), emptyList()).copy(subscriptions = listOf(cancelled, active)), "€")
        assertEquals(1500, oct.subscriptionsMonthly)
        val nov = MonthReportMath.build(inputs(emptyMap(), emptyList()).copy(month = YearMonth.of(2026, 11), subscriptions = listOf(cancelled, active)), "€")
        assertEquals(500, nov.subscriptionsMonthly)
    }

    @Test
    fun subscriptionStartedLaterDoesNotCountInEarlierMonths() {
        // Iniziato il 1° novembre: non conta in ottobre, conta a novembre.
        val newer = Subscription(3, "Palestra", 3000, "€", createdAt = LocalDate.of(2026, 11, 1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
        val oct = MonthReportMath.build(inputs(emptyMap(), emptyList()).copy(subscriptions = listOf(newer)), "€")
        assertEquals(0, oct.subscriptionsMonthly)
        val nov = MonthReportMath.build(inputs(emptyMap(), emptyList()).copy(month = YearMonth.of(2026, 11), subscriptions = listOf(newer)), "€")
        assertEquals(3000, nov.subscriptionsMonthly)
    }

    @Test
    fun recurringExpenseWithAnEndDoesNotCountAfterTheLastPayment() {
        // Ultimo pagamento il 15 ottobre: conta a ottobre, non a novembre (anche se non è stato segnato come fatto).
        val loan = Subscription(4, "Prestito", 2000, "€", endDay = LocalDate.of(2026, 10, 15))
        val oct = MonthReportMath.build(inputs(emptyMap(), emptyList()).copy(subscriptions = listOf(loan)), "€")
        assertEquals(2000, oct.subscriptionsMonthly)
        val nov = MonthReportMath.build(inputs(emptyMap(), emptyList()).copy(month = YearMonth.of(2026, 11), subscriptions = listOf(loan)), "€")
        assertEquals(0, nov.subscriptionsMonthly)
    }

    @Test
    fun recurringExpenseFinishedEarlyStillCountsUntilItsLastMonth() {
        // Ultimo pagamento di novembre segnato in anticipo: finisce dal 1° dicembre (MoneyRepository.finishSubscription).
        val dec1 = LocalDate.of(2026, 12, 1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val loan = Subscription(5, "Prestito", 2000, "€", deletedAt = dec1, endDay = LocalDate.of(2026, 11, 30))
        val nov = MonthReportMath.build(inputs(emptyMap(), emptyList()).copy(month = YearMonth.of(2026, 11), subscriptions = listOf(loan)), "€")
        assertEquals(2000, nov.subscriptionsMonthly)
    }
}
