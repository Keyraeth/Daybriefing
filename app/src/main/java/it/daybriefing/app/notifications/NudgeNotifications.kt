package it.daybriefing.app.notifications

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.R
import it.daybriefing.app.data.sharing.Nudge
import it.daybriefing.app.data.tasks.TodoActions
import it.daybriefing.app.widget.WidgetUpdates
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

/**
 * "Ricordaglielo": la notifica che arriva quando un'altra persona del gruppo ricorda una cosa da fare o un'abitudine.
 * Con il pulsante "Fatta". Se nel frattempo è già stata fatta, non si mostra nulla.
 */
object NudgeNotifications {
    const val CHANNEL_ID = "nudges"
    const val ACTION_DONE = "it.daybriefing.app.NUDGE_DONE"
    internal const val EXTRA_ID = "itemId"
    internal const val EXTRA_TODO = "isTodo"
    private const val NOTIFICATION_BASE = 800_000

    /**
     * Etichetta delle notifiche: senza, il numero (800 000 + id) di una cosa da fare con id 1 coincideva con quello del
     * promemoria dell'umore e una notifica sostituiva o cancellava l'altra (corretto il 18/11/2026).
     */
    private const val TAG = "nudge"

    fun createChannel(context: Context) =
        registerChannel(context, CHANNEL_ID, R.string.channel_nudges, NotificationManager.IMPORTANCE_HIGH, R.string.channel_nudges_desc)

    /** Un giro alla volta (ascolto con l'app aperta e controllo in background): lo stesso promemoria non si legge due volte. */
    private val delivering = Mutex()

    /**
     * Prende i promemoria arrivati, li mostra e solo dopo li elimina dal server (revisione, punto 82: prima eliminati
     * prima di mostrarli, e un'interruzione in mezzo li perdeva). Interrotto prima dell'eliminazione, il promemoria
     * torna al giro dopo: ha lo stesso numero di notifica, quindi sostituisce quella già mostrata e non si raddoppia.
     */
    suspend fun deliver(context: Context) = delivering.withLock {
        val c = (context.applicationContext as DaybriefingApp).container
        c.sharing.takeNudges().forEach { a ->
            a.nudge?.let { show(context, it) }
            a.remove()
        }
    }

    /**
     * Toglie il «Ricordaglielo» di una cosa da fare segnata fatta (`TodoActions.setDone`), come il suo promemoria con un
     * orario: prima restava nella tendina finché non lo si toccava (scelta dell'utente del 26/11/2026, revisione 122).
     */
    fun dismissTodo(context: Context, todoId: Long) = cancelNotification(context, TAG, notificationId(true, todoId))

    private fun notificationId(isTodo: Boolean, itemId: Long) = NOTIFICATION_BASE + (if (isTodo) 0 else 50_000) + (itemId % 50_000).toInt()

    private suspend fun show(context: Context, n: Nudge) {
        if (!DeadlineReminders.canNotify(context)) return
        val c = (context.applicationContext as DaybriefingApp).container
        val stillToDo = if (n.isTodo) {
            c.todos.get(n.itemId)?.let { !it.done } ?: false
        } else {
            c.tasks.tasksOn(LocalDate.now()).first().any { it.id == n.itemId && !it.done }
        }
        if (!stillToDo) return
        val id = notificationId(n.isTodo, n.itemId)
        val done = PendingIntent.getBroadcast(
            context, id,
            Intent(context, NudgeReceiver::class.java).setAction(ACTION_DONE).putExtra(EXTRA_ID, n.itemId).putExtra(EXTRA_TODO, n.isTodo),
            PENDING_FLAGS,
        )
        val notification = notificationBuilder(
            context, CHANNEL_ID, context.getString(R.string.nudge_title, n.fromName.ifBlank { "?" }), n.title, openAppIntent(context),
        )
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, context.getString(R.string.notif_todo_done), done)
            .build()
        postNotification(context, id, notification, tag = TAG)
    }

    internal suspend fun handleDone(context: Context, intent: Intent) {
        val itemId = intent.getLongExtra(EXTRA_ID, -1)
        if (itemId < 0) return
        val isTodo = intent.getBooleanExtra(EXTRA_TODO, true)
        val app = context.applicationContext as DaybriefingApp
        val id = notificationId(isTodo, itemId)
        cancelNotification(context, TAG, id)
        if (isTodo) {
            // Come «fatta» dall'app (`TodoActions`), con il giorno dell'orologio: gira anche ad app chiusa.
            TodoActions.setDone(context, itemId, true, LocalDate.now())
        } else {
            app.container.tasks.toggle(itemId, LocalDate.now(), true)
            WidgetUpdates.request(context)
        }
    }
}

/** Il tocco su "Fatta" nella notifica di un promemoria. */
class NudgeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != NudgeNotifications.ACTION_DONE) return
        runAsync(context) { NudgeNotifications.handleDone(context, intent) }
    }
}
