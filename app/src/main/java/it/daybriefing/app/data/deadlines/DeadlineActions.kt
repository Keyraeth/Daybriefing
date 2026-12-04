package it.daybriefing.app.data.deadlines

import android.content.Context
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.notifications.BudgetAlerts
import it.daybriefing.app.notifications.DeadlineReminders
import it.daybriefing.app.widget.WidgetUpdates

/**
 * Le azioni su una scadenza che arrivano da più ingressi, in un posto solo (consolidamento del codice, capitolo 6,
 * 24/11/2026). Prima «Fatta» era scritto due volte: nell'app (`DashboardViewModel.markDeadlineDone`) e nella notifica
 * (`DeadlineDoneReceiver`).
 */
object DeadlineActions {

    /** Esito di «Fatta», per «Annulla» nell'app: la scadenza com'era e la spesa registrata (spesa ricorrente pagata). */
    data class Done(val result: DoneResult, val expenseId: Long?)

    /**
     * Segna fatta la scadenza: le ricorrenti passano alla data dopo, le altre si chiudono (`DeadlineRepository.markDone`);
     * toglie la sua notifica; una spesa ricorrente pagata registra la spesa e controlla il budget; chiede i widget.
     * Il calendario del telefono lo sincronizza chi chiama, dopo: nell'app non deve ritardare il messaggio con «Annulla».
     * Null se la scadenza non c'è più.
     */
    suspend fun markDone(context: Context, id: Long): Done? {
        val c = (context.applicationContext as DaybriefingApp).container
        val done = c.deadlines.markDone(id)
        DeadlineReminders.dismiss(context, id)
        // L'id della spesa parte con il messaggio di «Annulla»: prima «Annulla» rimetteva solo la scadenza e la spesa
        // restava (revisione del 17/11/2026, parte 3 punto 5).
        val expenseId = if (done != null) {
            runLogged("Spesa della scadenza fatta non registrata") { BudgetAlerts.onDeadlineDone(context, id, done) }.getOrNull()
        } else {
            null
        }
        WidgetUpdates.request(context)
        return done?.let { Done(it, expenseId) }
    }
}
