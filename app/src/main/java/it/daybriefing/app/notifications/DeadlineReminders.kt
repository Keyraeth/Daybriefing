package it.daybriefing.app.notifications

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import it.daybriefing.app.data.deadlines.DeadlineActions
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.R
import it.daybriefing.app.widget.WidgetUpdates
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Avvisi delle scadenze: un controllo al giorno all'orario scelto (predefinito 09:00),
 * con un'unica notifica che raccoglie tutto quello che c'è da ricordare.
 */
object DeadlineReminders {

    const val CHANNEL_ID = "deadlines"
    internal const val PERIODIC_WORK = "deadline-reminders"
    internal const val NOW_WORK = "deadline-reminders-now"
    private const val NOTIFICATION_ID = 1001
    private const val TAG = "deadline"
    private const val GROUP = "deadlines"
    const val EXTRA_ID = "deadline_id"

    fun createChannel(context: Context) =
        registerChannel(context, CHANNEL_ID, R.string.channel_deadlines, NotificationManager.IMPORTANCE_DEFAULT, R.string.channel_deadlines_desc)

    /**
     * Programma il controllo giornaliero. [reschedule] = true quando l'utente cambia orario:
     * il vecchio lavoro viene sostituito. All'avvio dell'app si mantiene quello esistente.
     */
    fun schedule(context: Context, hour: Int, minute: Int, reschedule: Boolean = false) =
        scheduleDaily<DeadlineReminderWorker>(context, PERIODIC_WORK, hour, minute, reschedule)

    /** Prossimo controllo all'orario scelto (a fine giro e al cambio d'ora o di fuso): [realignDaily]. */
    fun realign(context: Context, hour: Int, minute: Int) =
        realignDaily<DeadlineReminderWorker>(context, PERIODIC_WORK, hour, minute)

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK)
    }

    /** Avvisi all'ora scelta (lavoro rifatto), oppure nessun avviso: dalle impostazioni e dopo un ripristino. */
    fun apply(context: Context, on: Boolean, hour: Int, minute: Int) {
        if (on) schedule(context, hour, minute, reschedule = true) else cancel(context)
    }

    /** "Controlla adesso" dalle impostazioni: ignora il limite di un controllo al giorno. */
    fun runNow(context: Context) = runForcedNow<DeadlineReminderWorker>(context, NOW_WORK)

    /** Da Android 13 serve il permesso esplicito; prima basta che l'utente non abbia spento le notifiche. */
    fun canNotify(context: Context): Boolean {
        val permitted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return permitted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /**
     * Mostra le notifiche del giorno: una per scadenza (ognuna con il suo "Fatta"),
     * raggruppate sotto un riepilogo quando sono più di una.
     * Restituisce false se non c'è nulla da dire o mancano i permessi.
     */
    fun show(context: Context, reminders: List<Reminder>, today: LocalDate): Boolean {
        if (!canNotify(context)) return false
        val nm = NotificationManagerCompat.from(context)
        // Via quelle dei giorni precedenti che non servono più.
        val keep = reminders.map { it.deadline.id.toInt() }.toSet()
        context.getSystemService(NotificationManager::class.java).activeNotifications
            .filter { it.tag == TAG && it.id !in keep }
            .forEach { nm.cancel(TAG, it.id) }
        if (reminders.isEmpty()) {
            nm.cancel(NOTIFICATION_ID)
            return false
        }

        val openApp = openAppIntent(context)
        val grouped = reminders.size > 1
        reminders.forEach { r ->
            val text = whenText(context, r).replaceFirstChar { it.titlecase(Locale.getDefault()) }
            val done = PendingIntent.getBroadcast(
                context,
                r.deadline.id.toInt(),
                Intent(context, DeadlineDoneReceiver::class.java).putExtra(EXTRA_ID, r.deadline.id),
                PENDING_FLAGS,
            )
            val n = notificationBuilder(context, CHANNEL_ID, r.deadline.title, text, openApp)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .addAction(0, context.getString(R.string.notif_deadline_done), done)
                .apply { if (grouped) setGroup(GROUP).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY) }
                .build()
            postNotification(context, r.deadline.id.toInt(), n, tag = TAG)
        }
        if (grouped) {
            val lines = reminders.map { "${it.deadline.title} · ${whenText(context, it)}" }
            val summary = notificationBuilder(
                context, CHANNEL_ID, context.resources.getQuantityString(R.plurals.notif_deadlines_title, reminders.size, reminders.size), lines.joinToString(", "), openApp,
            )
                .setStyle(NotificationCompat.InboxStyle().also { s -> lines.forEach { s.addLine(it) } })
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setGroup(GROUP)
                .setGroupSummary(true)
                .build()
            postNotification(context, NOTIFICATION_ID, summary)
        } else {
            nm.cancel(NOTIFICATION_ID)
        }
        return true
    }

    /** Toglie la notifica di una scadenza (fatta dall'app o dalla notifica stessa). */
    fun dismiss(context: Context, deadlineId: Long) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.cancel(TAG, deadlineId.toInt())
        // Se non resta nessuna scadenza, via anche il riepilogo.
        if (nm.activeNotifications.none { it.tag == TAG }) nm.cancel(NOTIFICATION_ID)
    }

    private fun whenText(context: Context, r: Reminder): String = when {
        r.daysLeft < 0 -> context.getString(R.string.notif_overdue_yesterday)
        r.daysLeft == 0 -> context.getString(R.string.notif_due_today)
        r.daysLeft == 1 -> context.getString(R.string.notif_due_tomorrow)
        else -> context.resources.getQuantityString(
            R.plurals.notif_due_in_days,
            r.daysLeft,
            r.daysLeft,
            r.deadline.dueDate.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())),
        )
    }
}

class DeadlineReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as DaybriefingApp).container
        val settings = container.settings.current()
        val force = inputData.getBoolean(KEY_FORCE, false)
        val today = LocalDate.now()

        if (!settings.enabled && !force) return Result.success()
        if (!force && container.settings.lastReminderRun() == today.toEpochDay()) {
            DeadlineReminders.realign(applicationContext, settings.hour, settings.minute)
            return Result.success()
        }

        val reminders = ReminderPlanner.remindersFor(container.deadlines.activeNow(), today)
        DeadlineReminders.show(applicationContext, reminders, today)
        if (!force) {
            container.settings.setLastReminderRun(today.toEpochDay())
            DeadlineReminders.realign(applicationContext, settings.hour, settings.minute)
        }
        // Il controllo del mattino è anche un buon momento per rinfrescare il widget (nuovo giorno).
        WidgetUpdates.request(applicationContext)
        WidgetUpdates.settle()
        return Result.success()
    }
}

/** "Fatta" dalla notifica: come il pulsante nell'app (`DeadlineActions`; le ricorrenti passano alla prossima data). */
class DeadlineDoneReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(DeadlineReminders.EXTRA_ID, -1)
        if (id < 0) return
        runAsync(context) { app ->
            DeadlineActions.markDone(context, id)
            runLogged("Calendario del telefono non sincronizzato") { app.container.calendar.syncAll() }
        }
    }
}
