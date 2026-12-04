package it.daybriefing.app.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import it.daybriefing.app.notifications.DailyTime
import it.daybriefing.app.notifications.MedicineAlarms
import it.daybriefing.app.notifications.PENDING_FLAGS
import it.daybriefing.app.notifications.WINDOW_MS
import it.daybriefing.app.notifications.runAsync
import java.time.ZonedDateTime

/**
 * Aggiornamento dei widget a mezzanotte (revisione, punto 115): con l'app chiusa nessuno li ridisegnava e restavano sul
 * giorno prima fino all'aggiornamento di Android ogni 30 minuti. Passa da [WidgetUpdates.request], che rilegge anche il
 * giorno dei widget ([WidgetUpdates.day]).
 *
 * Sveglia che non accende il telefono (`RTC`): se dorme arriva quando si riaccende lo schermo, cioè quando i widget si
 * tornano a vedere. Al minuto se le sveglie esatte sono consentite ([MedicineAlarms.canBeExact]), altrimenti entro
 * [WINDOW_MS]. Si programma da `Reschedule.after` (avvio dell'app, riavvio del telefono, ora o fuso cambiati,
 * ripristino) e da sola per la mezzanotte dopo.
 */
object WidgetMidnight {
    /** Numero della sveglia: salvato da Android, non si cambia (`SavedNamesTest`). */
    internal const val REQUEST = 7400

    private fun pending(context: Context) = PendingIntent.getBroadcast(
        context, REQUEST, Intent(context, WidgetMidnightReceiver::class.java), PENDING_FLAGS,
    )

    fun schedule(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        val at = DailyTime.next(ZonedDateTime.now(), 0, 0).toInstant().toEpochMilli()
        if (MedicineAlarms.canBeExact(context)) {
            am.setExact(AlarmManager.RTC, at, pending(context))
        } else {
            am.setWindow(AlarmManager.RTC, at, WINDOW_MS, pending(context))
        }
    }
}

class WidgetMidnightReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        runAsync(context) {
            WidgetUpdates.request(context, now = true)
            WidgetMidnight.schedule(context) // la mezzanotte dopo
        }
    }
}
