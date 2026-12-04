package it.daybriefing.app.notifications

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.R
import it.daybriefing.app.data.notes.Note

/**
 * Promemoria di una nota: all'ora scelta una notifica che apre la nota. Al minuto esatto se l'utente lo consente,
 * altrimenti entro 10 minuti (come le medicine). Dopo che suona, il promemoria si toglie dalla nota.
 */
object NoteReminders {
    const val CHANNEL_ID = "notes"
    internal const val ACTION_FIRE = "it.daybriefing.app.NOTE_REMINDER"
    const val EXTRA_ID = "noteId"
    /** Numero dell'allarme e dell'apertura della nota: 800 000 + id della nota. */
    internal const val BASE = 800_000
    /** Etichetta delle notifiche: il loro numero è l'id della nota e non si scontra con le altre notifiche. */
    private const val TAG = "note"

    fun createChannel(context: Context) =
        registerChannel(context, CHANNEL_ID, R.string.channel_notes, NotificationManager.IMPORTANCE_HIGH)

    /** Allinea l'allarme alla nota (da chiamare a ogni salvataggio): programma, sposta o cancella. */
    fun sync(context: Context, n: Note) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = pending(context, n.id)
        am.cancel(pi)
        val at = n.remindAt ?: return
        if (at <= System.currentTimeMillis()) return
        setReminderAlarm(context, am, at, pi)
    }

    fun cancel(context: Context, id: Long) {
        cancelAlarm(context, id)
        cancelNotification(context, TAG, id.toInt())
    }

    /** Solo la sveglia, non la notifica già arrivata (note sostituite da un ripristino, `BackupManager.restore`). */
    fun cancelAlarm(context: Context, id: Long) {
        context.getSystemService(AlarmManager::class.java).cancel(pending(context, id))
    }

    /**
     * Riprogramma tutti i promemoria (avvio dell'app, riavvio del telefono, cambio d'ora, ripristino). Un promemoria
     * già passato non ha più una sveglia (telefono spento a quell'ora): prima restava nella nota per sempre senza
     * avvisare. Ora con [notifyMissed] arriva in ritardo, dopo un ripristino si toglie senza avvisare (scelte
     * dell'utente del 18/11/2026: i promemoria vecchi di un backup sono già suonati sul telefono di prima).
     */
    suspend fun rescheduleAll(context: Context, notifyMissed: Boolean = true) {
        val app = context.applicationContext as DaybriefingApp
        val now = System.currentTimeMillis()
        app.container.notes.withReminder().forEach { n ->
            val at = n.remindAt ?: return@forEach
            when {
                at > now -> sync(context, n)
                notifyMissed -> fire(context, n)
                else -> app.container.notes.clearReminder(n.id, at)
            }
        }
    }

    /** Promemoria arrivato: si toglie dalla nota e si avvisa, una volta sola anche se due strade ci arrivano insieme. */
    suspend fun fire(context: Context, n: Note) {
        val at = n.remindAt ?: return
        val app = context.applicationContext as DaybriefingApp
        if (app.container.notes.clearReminder(n.id, at)) show(context, n)
    }

    private fun pending(context: Context, id: Long): PendingIntent = PendingIntent.getBroadcast(
        context, BASE + id.toInt(),
        Intent(context, NoteReminderReceiver::class.java).setAction(ACTION_FIRE).putExtra(EXTRA_ID, id),
        PENDING_FLAGS,
    )

    fun show(context: Context, n: Note) {
        if (!DeadlineReminders.canNotify(context)) return
        val title = n.title.ifBlank { context.getString(R.string.note_untitled) }
        val text = listOf(n.description, n.plain, n.checklist.filterNot { it.done }.joinToString(", ") { it.text })
            .firstOrNull { it.isNotBlank() }?.take(200).orEmpty()
            .ifBlank { context.getString(R.string.note_reminder_text) }
        val open = openAppIntent(context, BASE + n.id.toInt(), shortcut = "note:" + n.id)
        val notification = notificationBuilder(context, CHANNEL_ID, title, text, open)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        postNotification(context, n.id.toInt(), notification, tag = TAG)
    }
}

class NoteReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(NoteReminders.EXTRA_ID, -1)
        if (id < 0) return
        runAsync(context) { app ->
            val n = app.container.notes.get(id) ?: return@runAsync
            NoteReminders.fire(context, n)
        }
    }
}
