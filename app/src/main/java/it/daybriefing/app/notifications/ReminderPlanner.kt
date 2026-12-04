package it.daybriefing.app.notifications

import it.daybriefing.app.model.Deadline
import java.time.LocalDate

/** Una scadenza da ricordare oggi, con i giorni mancanti (negativo = scaduta). */
data class Reminder(val deadline: Deadline, val daysLeft: Int)

/**
 * Decide quali scadenze meritano un avviso oggi. Pochi avvisi, nei momenti utili:
 * - quando la scadenza entra nella finestra scelta dall'utente ("X giorni prima");
 * - il giorno stesso;
 * - il giorno dopo, se non è stata segnata come fatta.
 * Il controllo gira una volta al giorno, quindi ogni momento produce un solo avviso.
 */
object ReminderPlanner {

    fun remindersFor(active: List<Deadline>, today: LocalDate): List<Reminder> =
        active.mapNotNull { d ->
            val left = d.daysLeft(today)
            val windowStart = d.notifyDaysBefore > 0 && left == d.notifyDaysBefore
            if (windowStart || left == 0 || left == -1) Reminder(d, left) else null
        }.sortedBy { it.daysLeft }
}
