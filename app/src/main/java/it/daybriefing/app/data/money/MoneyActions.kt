package it.daybriefing.app.data.money

import android.content.Context
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.notifications.BudgetAlerts
import it.daybriefing.app.widget.WidgetUpdates

/**
 * Le azioni sulle spese che arrivano da più ingressi, in un posto solo (consolidamento del codice, capitolo 6,
 * 24/11/2026). Prima il controllo del budget e l'aggiornamento del widget erano scritti in ogni ingresso
 * (`MoneyViewModel.save` e `setBudget`, `MoneyListenerService`, `BudgetAlerts.onDeadlineDone`).
 */
object MoneyActions {

    /**
     * Dopo una spesa salvata (a mano, letta dalla notifica della banca, registrata da una spesa ricorrente pagata), un
     * budget cambiato o spese già salvate che prendono una categoria dalle regole («Applica alle spese senza categoria»,
     * `MoneyViewModel.applyRules`, dal 24/11/2026) o i movimenti di una categoria eliminata spostati in un'altra
     * (`MoneyViewModel.reassignTo`, dal 25/11/2026): avvisi del budget all'80% e al 100% ([BudgetAlerts.check]) e widget «Spese del mese». Un errore
     * negli avvisi va nel registro e non ferma chi chiama (la spesa è già salvata).
     */
    suspend fun afterSpending(context: Context) {
        runLogged("Controllo del budget non riuscito") { BudgetAlerts.check(context) }
        WidgetUpdates.request(context)
    }
}
