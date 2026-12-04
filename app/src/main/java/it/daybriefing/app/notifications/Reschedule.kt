package it.daybriefing.app.notifications

import android.content.Context
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.widget.WidgetMidnight
import java.time.ZonedDateTime

/**
 * Riprogrammazione di sveglie e lavori dopo avvio dell'app, riavvio del telefono, cambio d'ora o di fuso e ripristino
 * di un backup: una funzione sola (consolidamento del codice, capitolo 6, 24/11/2026). Prima era scritta tre volte
 * (`DaybriefingApp.onCreate`, `BootReceiver`, `BackupViewModel.afterRestore`), con differenze che si vedevano solo
 * confrontando i tre elenchi; ora sono in [reschedulePlan], con il loro test.
 *
 * Ogni passo è a sé ([runLogged]): un errore in uno (un database non leggibile, un permesso tolto a metà) va nel
 * registro e non ferma gli altri. Prima all'avvio e al riavvio chiudeva l'app, e dopo un ripristino faceva dire
 * «File non valido: nessun dato è stato cambiato» a dati già ripristinati.
 */
object Reschedule {

    suspend fun after(context: Context, cause: RescheduleCause, notesRestored: Boolean = false) {
        val c = (context.applicationContext as DaybriefingApp).container
        val plan = reschedulePlan(cause, notesRestored)

        // Sveglie di sistema: istanti fissi, perse al riavvio e calcolate con l'orologio di prima. Medicine, cose da fare
        // e note sono esatte solo se il telefono lo permette ([MedicineAlarms.canBeExact], dentro `setReminderAlarm`),
        // altrimenti entro una finestra; l'umore ha sempre una finestra di 15 minuti; i prodotti prioritari decidono in
        // `PriceAlarm.schedule`.
        runLogged("Promemoria delle medicine non riprogrammati") { MedicineAlarms.rescheduleAll(context) }
        runLogged("Promemoria delle cose da fare non riprogrammati") { TodoAlarms.rescheduleAll(context) }
        runLogged("Promemoria delle note non riprogrammati") { NoteReminders.rescheduleAll(context, plan.notifyMissedNotes) }
        runLogged("Promemoria dell'umore non riprogrammato") { MoodReminder.schedule(context) }
        // Widget ridisegnati a mezzanotte anche con l'app chiusa (revisione, punto 115).
        runLogged("Aggiornamento dei widget a mezzanotte non programmato") { WidgetMidnight.schedule(context) }
        // Prodotti seguiti: lavoro in background e sveglia dei prodotti prioritari (che non sopravvive al riavvio).
        runLogged("Controlli dei prezzi non riprogrammati") { c.prices.reschedule() }
        // Spedizioni: solo WorkManager (vedi [ReschedulePlan.parcels]).
        if (plan.parcels) runLogged("Controlli delle spedizioni non riprogrammati") { c.parcels.reschedule() }

        // Avvisi delle scadenze e «Buongiorno»: lavori di WorkManager all'orario scelto.
        runLogged("Avvisi giornalieri non riprogrammati") {
            val s = c.settings.current()
            val m = c.settings.morningNow()
            when (plan.daily) {
                DailyWork.KEEP_EXISTING -> {
                    if (m.enabled) MorningBrief.schedule(context, m.hour, m.minute)
                    if (s.enabled) DeadlineReminders.schedule(context, s.hour, s.minute)
                }
                DailyWork.UNTOUCHED -> Unit
                // Ora o fuso cambiati: tornano all'orario scelto sul nuovo orologio (il lavoro ogni 24 ore restava
                // sull'orologio di prima). Mai un giro immediato (anche la correzione automatica dell'ora manda questo
                // avviso) e mai saltare quello di oggi: `DailyTime.realignOnClockChange`.
                DailyWork.REALIGN -> {
                    val now = ZonedDateTime.now()
                    val today = now.toLocalDate().toEpochDay()
                    if (s.enabled && DailyTime.realignOnClockChange(now, s.hour, s.minute, c.settings.lastReminderRun() == today)) {
                        DeadlineReminders.realign(context, s.hour, s.minute)
                    }
                    if (m.enabled && DailyTime.realignOnClockChange(now, m.hour, m.minute, c.settings.morningLastRun() == today)) {
                        MorningBrief.realign(context, m.hour, m.minute)
                    }
                }
                DailyWork.FROM_SETTINGS -> {
                    DeadlineReminders.apply(context, s.enabled, s.hour, s.minute)
                    MorningBrief.apply(context, m.enabled, m.hour, m.minute)
                }
            }
        }
    }
}
