package it.daybriefing.app.data.money

import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * Spesa ricorrente con una fine (mutuo, restituzione di un debito; scelta dell'utente del 23/11/2026): quali pagamenti
 * restano fino all'ultimo e quanto costano in tutto, con gli interessi all'anno (positivi o negativi).
 *
 * Le date seguono la stessa regola delle scadenze a mesi ([it.daybriefing.app.model.Deadline.dateAfter]): si torna al
 * giorno scelto ([monthDay]) appena il mese lo permette (31 gennaio → 28 febbraio → 31 marzo).
 */
object SubscriptionEnd {
    /** Oltre non si conta (100 anni di rate mensili): una fine lontanissima non blocca l'app. */
    const val MAX_PAYMENTS = 1200

    /** Data del pagamento numero [index] (0 = [next]). */
    fun paymentDate(next: LocalDate, everyMonths: Int, index: Int, monthDay: Int = next.dayOfMonth): LocalDate {
        val month = YearMonth.from(next).plusMonths(everyMonths.coerceAtLeast(1).toLong() * index)
        return month.atDay(minOf(monthDay.takeIf { it > 0 } ?: next.dayOfMonth, month.lengthOfMonth()))
    }

    /** Pagamenti che restano, dal prossimo ([next], compreso) all'ultimo non dopo [end]. Vuoto se [end] è prima. */
    fun payments(next: LocalDate, everyMonths: Int, end: LocalDate, monthDay: Int = next.dayOfMonth): List<LocalDate> =
        (0 until MAX_PAYMENTS).asSequence()
            .map { paymentDate(next, everyMonths, it, monthDay) }
            .takeWhile { !it.isAfter(end) }
            .toList()

    /** Data dell'ultimo pagamento quando ne restano [count] (compreso il prossimo). */
    fun lastPayment(next: LocalDate, everyMonths: Int, count: Int, monthDay: Int = next.dayOfMonth): LocalDate =
        paymentDate(next, everyMonths, count.coerceIn(1, MAX_PAYMENTS) - 1, monthDay)

    /** [due] è l'ultimo pagamento: il successivo andrebbe dopo [end]. */
    fun isLast(due: LocalDate, everyMonths: Int, end: LocalDate, monthDay: Int = due.dayOfMonth): Boolean =
        paymentDate(due, everyMonths, 1, monthDay).isAfter(end)

    /**
     * Quanto resta da pagare: la rata scritta ([cents]) è quella di adesso e vale per i pagamenti dello stesso anno del
     * prossimo; ogni anno dopo cambia di [interestBp] centesimi di punto (250 = +2,5%, −300 = −3%). Gli anni si contano
     * dall'inizio della spesa ricorrente ([start]): il conto cambia solo all'anniversario, quando l'utente aggiorna la
     * rata. Serve solo al conto (scelta dell'utente del 23/11/2026: la rata registrata e il promemoria restano quella
     * scritta, «quando la rata cambia davvero la aggiorni tu»); se non la aggiorna, all'anniversario il totale riparte
     * dalla rata scritta.
     */
    fun remainingCents(cents: Long, payments: List<LocalDate>, interestBp: Int, start: LocalDate): Long {
        val first = payments.firstOrNull() ?: return 0
        if (interestBp == 0) return cents * payments.size
        val rate = 1 + interestBp / 10_000.0
        val base = ChronoUnit.YEARS.between(start, first)
        return payments.sumOf { d ->
            val years = (ChronoUnit.YEARS.between(start, d) - base).coerceAtLeast(0)
            (cents * rate.pow(years.toDouble())).roundToLong()
        }
    }

    /**
     * Interessi scritti a mano, in centesimi di punto: vuoto = 0; «2,5» = 250; «-3» = −300. Null se non è un numero,
     * se ha più di due decimali o se è fuori da −100% (escluso: la rata sparirebbe) … +100%.
     */
    fun parseInterest(text: String): Int? {
        val t = text.trim().replace(',', '.')
        if (t.isEmpty()) return 0
        val n = t.toBigDecimalOrNull() ?: return null
        if (n.scale() > 2) return null
        if (n <= BigDecimal(-100) || n > BigDecimal(100)) return null
        return n.movePointRight(2).toInt()
    }

    /** Filtro del campo degli interessi: cifre, virgola, punto e un solo «-» all'inizio. */
    fun interestChars(text: String): String {
        val minus = text.startsWith("-")
        val rest = text.filter { it.isDigit() || it == ',' || it == '.' }
        return ((if (minus) "-" else "") + rest).take(7)
    }

    /** Interessi da rimettere nel campo riaprendo la spesa ricorrente (0 = campo vuoto). */
    fun interestText(bp: Int, decimalComma: Boolean): String {
        if (bp == 0) return ""
        val text = BigDecimal(bp).movePointLeft(2).stripTrailingZeros().toPlainString()
        return if (decimalComma) text.replace('.', ',') else text
    }
}
