package it.daybriefing.app.notifications

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationManagerCompat
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.R
import it.daybriefing.app.data.money.BudgetMath
import it.daybriefing.app.data.deadlines.DoneResult
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.money.MoneyActions
import it.daybriefing.app.data.money.SubscriptionEnd
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.YearMonth

/**
 * Avvisi del budget: una notifica quando le spese del mese di una categoria (o in totale) arrivano all'80% e al 100%
 * del budget scelto. Ogni soglia si avvisa una volta al mese. Si controlla dopo ogni spesa salvata.
 */
object BudgetAlerts {
    const val CHANNEL_ID = "budget"

    fun createChannel(context: Context) =
        registerChannel(context, CHANNEL_ID, R.string.channel_budget, NotificationManager.IMPORTANCE_DEFAULT)

    /**
     * Un controllo alla volta: salvando più budget insieme (o una spesa mentre arriva quella della banca) partivano più
     * controlli insieme, ognuno leggeva le soglie prima che l'altro le segnasse e lo stesso avviso arrivava due volte
     * (revisione, parte 3 punto 39).
     */
    private val lock = Mutex()

    suspend fun check(context: Context): Unit = lock.withLock {
        val c = (context.applicationContext as DaybriefingApp).container
        val budgets = c.money.budgetsNow()
        if (budgets.isEmpty()) return@withLock
        val month = YearMonth.now()
        val tag = month.toString()
        // Fino a oggi: le spese con data futura contano dal loro giorno.
        val expenses = c.money.listBetween(month.atDay(1), java.time.LocalDate.now())
        val names = c.money.categories.first().associate { it.id to "${it.emoji} ${it.name}" }
        // Si tengono solo le soglie del mese in corso.
        val now = c.money.budgetAlerted().filter { it.startsWith("$tag|") }.toMutableSet()
        budgets.forEach { b ->
            val prefix = "$tag|${b.categoryId}|"
            val done = now.filter { it.startsWith(prefix) }.mapNotNull { it.substringAfterLast('|').toIntOrNull() }.toSet()
            val spent = BudgetMath.spent(expenses, b)
            val th = BudgetMath.newThreshold(spent, b, done) ?: return@forEach
            now += "$prefix$th"
            if (th == 100) now += "${prefix}80"
            val name = if (b.categoryId == 0L) context.getString(R.string.budget_total) else names[b.categoryId] ?: return@forEach
            notify(context, b.categoryId, name, th, Currencies.format(spent, b.currency), Currencies.format(b.cents, b.currency))
        }
        c.money.setBudgetAlerted(now)
    }

    /**
     * Dopo «Annulla» su un abbonamento «fatto» (la sua spesa è stata tolta): le soglie del mese non più superate
     * tornano da avvisare e la loro notifica sparisce. Prima la notifica restava e la soglia risultava già avvisata
     * per il resto del mese (revisione, parte 3 punto 40).
     */
    suspend fun afterExpenseRemoved(context: Context): Unit = lock.withLock {
        val c = (context.applicationContext as DaybriefingApp).container
        val month = YearMonth.now()
        val alerted = c.money.budgetAlerted()
        val expenses = c.money.listBetween(month.atDay(1), LocalDate.now())
        val keep = BudgetMath.stillReached(alerted, month.toString(), c.money.budgetsNow(), expenses)
        if (keep == alerted) return@withLock
        c.money.setBudgetAlerted(keep)
        val nm = NotificationManagerCompat.from(context)
        (alerted - keep).forEach { key ->
            val parts = key.split('|')
            nm.cancel("budget-${parts[2]}", parts[1].toInt())
        }
    }

    private fun notify(context: Context, categoryId: Long, name: String, percent: Int, spent: String, budget: String) {
        if (!DeadlineReminders.canNotify(context)) return
        val title = context.getString(if (percent >= 100) R.string.budget_over_title else R.string.budget_near_title, name)
        val n = notificationBuilder(
            context, CHANNEL_ID, title, context.getString(R.string.budget_alert_text, spent, budget),
            openAppIntent(context, 6, shortcut = "money"),
        ).build()
        // Un'etichetta per soglia: prima con lo stesso numero la notifica del 100% prendeva il posto di quella dell'80%
        // (collaudo del 17/11/2026).
        postNotification(context, categoryId.toInt(), n, tag = "budget-$percent")
    }

    /**
     * Scadenza segnata come fatta ([done]): se è un abbonamento si registra la spesa (oggi, o nel giorno della scadenza
     * se è un pagamento arretrato: [it.daybriefing.app.data.money.SubscriptionPayment]) e si controlla il budget.
     * Restituisce l'id della spesa registrata (null se non ne ha registrata una), così «Annulla» la può togliere.
     */
    suspend fun onDeadlineDone(context: Context, deadlineId: Long, done: DoneResult): Long? {
        val c = (context.applicationContext as DaybriefingApp).container
        val sub = c.money.subscriptionOfDeadline(deadlineId) ?: return null
        val due = LocalDate.ofEpochDay(done.previous.dueEpochDay)
        val next = (done as? DoneResult.Rescheduled)?.next
        val recorded = c.money.recordPayment(sub, due, next)
        // Spesa ricorrente con una fine (scelta dell'utente del 23/11/2026): segnato l'ultimo pagamento finisce da sola;
        // arrivati all'ultimo, la sua scadenza smette di ripetersi (le scadenze non hanno una fine loro). «Annulla»
        // rimette la scadenza com'era e riapre la spesa ricorrente (DashboardViewModel.undo).
        // Come per il budget: un errore qui non deve far perdere l'id della spesa già salvata.
        sub.endDay?.let { end ->
            runLogged("Fine della spesa ricorrente non aggiornata") {
                if (next == null) {
                    // Solo se era davvero l'ultimo: con la scadenza messa a «non si ripete» a mano in Scadenze la
                    // spesa ricorrente non deve sparire con altre rate da pagare (revisione del 23/11/2026).
                    if (SubscriptionEnd.isLast(due, sub.everyMonths, end, done.previous.monthDay)) c.money.finishSubscription(sub.id, due)
                } else {
                    val d = c.deadlines.get(deadlineId)
                    if (d != null && d.repeatMonths > 0 && SubscriptionEnd.isLast(d.dueDate, d.repeatMonths, end, d.monthDay)) {
                        c.deadlines.save(d.copy(repeatMonths = 0))
                    }
                }
            }
        }
        // Come ogni spesa salvata (`MoneyActions`): un errore negli avvisi del budget non fa perdere l'id della spesa.
        if (recorded != null) MoneyActions.afterSpending(context)
        currentCoroutineContext().ensureActive()
        return recorded
    }
}
