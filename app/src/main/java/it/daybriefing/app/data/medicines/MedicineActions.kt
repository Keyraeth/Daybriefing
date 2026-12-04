package it.daybriefing.app.data.medicines

import android.content.Context
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.notifications.MedicineAlarms
import it.daybriefing.app.widget.WidgetUpdates
import java.time.LocalDate
import java.time.LocalTime

/**
 * Le azioni su una dose che arrivano da più ingressi, in un posto solo (consolidamento del codice, capitolo 6,
 * 24/11/2026). Prima «Presa» era scritto quattro volte: in 'Oggi' (`DashboardViewModel.toggleDose`), nello Storico dosi
 * (`HealthViewModel.setIntake`), nella notifica e nel conto alla rovescia (`MedicineAlarmReceiver`) e nel widget
 * (`TakeDoseAction`).
 */
object MedicineActions {

    /**
     * Segna presa la dose delle [time] del giorno [day] (quello della lista, della notifica o del widget da cui arriva):
     * salva (la scorta cala), toglie la notifica della dose, avvisa se la scorta è bassa, chiede i widget.
     * [dismissNotification] = false dallo Storico per un giorno passato: la notifica di quell'ora, se c'è, è di oggi.
     * [widgetNow]: dal widget, che si aggiorna subito (chi tocca lo sta guardando).
     */
    suspend fun markTaken(
        context: Context,
        medicineId: Long,
        day: LocalDate,
        time: LocalTime,
        dismissNotification: Boolean = true,
        widgetNow: Boolean = false,
    ) {
        val c = (context.applicationContext as DaybriefingApp).container
        c.medicines.markTaken(medicineId, day, time)
        if (dismissNotification) MedicineAlarms.dismissNotification(context, medicineId, time)
        MedicineAlarms.checkStock(context, medicineId)
        WidgetUpdates.request(context, now = widgetNow)
    }
}
