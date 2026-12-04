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
import it.daybriefing.app.data.health.MoodStats
import it.daybriefing.app.data.health.moodFaceFor
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.Locale

/**
 * Promemoria serale (facoltativo) "Come ti senti oggi?": arriva solo se l'umore del giorno non è ancora segnato.
 * La domenica contiene anche il riepilogo della settimana.
 */
object MoodReminder {
    const val CHANNEL_ID = "mood"
    internal const val NOTIFICATION_ID = 800_001

    fun createChannel(context: Context) =
        registerChannel(context, CHANNEL_ID, R.string.channel_mood, NotificationManager.IMPORTANCE_DEFAULT, R.string.channel_mood_desc)

    private fun pending(context: Context) = PendingIntent.getBroadcast(
        context, NOTIFICATION_ID, Intent(context, MoodReminderReceiver::class.java), PENDING_FLAGS,
    )

    /** Programma il prossimo promemoria (o lo toglie). Non serve la precisione al minuto: finestra di 15 minuti. */
    suspend fun schedule(context: Context) {
        val app = context.applicationContext as DaybriefingApp
        val p = app.container.health.prefsNow()
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(pending(context))
        if (!p.mood || !p.moodReminder) return
        val now = ZonedDateTime.now()
        var at = now.toLocalDate().atTime(p.moodMinute / 60, p.moodMinute % 60).atZone(now.zone)
        if (!at.isAfter(now)) at = at.plusDays(1)
        am.setWindow(AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(), 15 * 60_000L, pending(context))
    }

    fun dismiss(context: Context) = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)

    suspend fun show(context: Context) {
        if (!DeadlineReminders.canNotify(context)) return
        val app = context.applicationContext as DaybriefingApp
        val today = LocalDate.now()
        if (app.container.health.moodOn(today) != null) return
        var text = context.getString(R.string.notif_mood_text)
        if (today.dayOfWeek == DayOfWeek.SUNDAY) {
            MoodStats.week(app.container.health.moodsNow(), today).average?.let { avg ->
                text = context.getString(R.string.notif_mood_week, moodFaceFor(avg), String.format(Locale.getDefault(), "%.1f", avg))
            }
        }
        val n = notificationBuilder(context, CHANNEL_ID, context.getString(R.string.mood_question), text, openAppIntent(context, 3, shortcut = "mood"))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .build()
        postNotification(context, NOTIFICATION_ID, n)
    }
}

class MoodReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        runAsync(context) {
            MoodReminder.show(context)
            MoodReminder.schedule(context) // il giorno dopo
        }
    }
}
