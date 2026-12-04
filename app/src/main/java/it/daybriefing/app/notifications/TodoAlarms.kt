package it.daybriefing.app.notifications

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.R
import it.daybriefing.app.data.tasks.TodoActions
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.model.Todo
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * Promemoria delle attività di oggi all'orario scelto, con il pulsante "Fatta".
 * Come per le medicine: al minuto esatto se l'utente lo consente, altrimenti entro 10 minuti.
 */
object TodoAlarms {

    const val CHANNEL_ID = "todos"
    internal const val ACTION_FIRE = "it.daybriefing.app.TODO_ALARM"
    const val ACTION_DONE = "it.daybriefing.app.TODO_DONE"
    const val EXTRA_ID = "todoId"
    internal const val NOTIFICATION_BASE = 700_000

    fun createChannel(context: Context) =
        registerChannel(context, CHANNEL_ID, R.string.channel_todos, NotificationManager.IMPORTANCE_HIGH, R.string.channel_todos_desc)

    fun schedule(context: Context, t: Todo) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = pending(context, t.id, ACTION_FIRE)
        am.cancel(pi)
        val now = ZonedDateTime.now()
        val at = t.nextReminder(now.toLocalDateTime())?.atZone(now.zone) ?: return
        setReminderAlarm(context, am, at.toInstant().toEpochMilli(), pi)
    }

    fun cancel(context: Context, id: Long) {
        context.getSystemService(AlarmManager::class.java).cancel(pending(context, id, ACTION_FIRE))
        dismiss(context, id)
    }

    fun dismiss(context: Context, id: Long) = NotificationManagerCompat.from(context).cancel(NOTIFICATION_BASE + id.toInt())

    suspend fun rescheduleAll(context: Context) {
        val app = context.applicationContext as DaybriefingApp
        app.container.todos.pending().forEach { schedule(context, it) }
    }

    private fun pending(context: Context, id: Long, action: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            NOTIFICATION_BASE + id.toInt(),
            Intent(context, TodoAlarmReceiver::class.java).setAction(action).putExtra(EXTRA_ID, id),
            PENDING_FLAGS,
        )

    fun show(context: Context, t: Todo) {
        if (!DeadlineReminders.canNotify(context)) return
        val time = t.time?.let(::hhmm).orEmpty()
        val n = notificationBuilder(context, CHANNEL_ID, t.title, context.getString(R.string.notif_todo_text, time), openAppIntent(context))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, context.getString(R.string.notif_todo_done), pending(context, t.id, ACTION_DONE))
            .build()
        postNotification(context, NOTIFICATION_BASE + t.id.toInt(), n)
    }
}

/** Riceve l'orario del promemoria e il tocco su "Fatta". */
class TodoAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(TodoAlarms.EXTRA_ID, -1)
        if (id < 0) return
        runAsync(context) { app ->
            val repo = app.container.todos
            when (intent.action) {
                // Come «fatta» dall'app; il giorno è quello dell'orologio (il ricevitore gira anche ad app chiusa).
                TodoAlarms.ACTION_DONE -> TodoActions.setDone(context, id, true, LocalDate.now())
                else -> {
                    // Può essere stata cambiata, fatta o eliminata nel frattempo.
                    val t = repo.get(id)
                    if (t != null && !t.done && t.remind && t.time != null) {
                        TodoAlarms.show(context, t)
                        // Se resta da fare, domani risuona alla stessa ora.
                        TodoAlarms.schedule(context, t)
                    }
                }
            }
        }
    }
}
