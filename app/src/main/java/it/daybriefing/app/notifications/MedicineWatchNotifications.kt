package it.daybriefing.app.notifications

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import it.daybriefing.app.R
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.model.Dose

/** Avviso della veglia sulle medicine: "Giulia non ha ancora segnato Vitamina D delle 9:00". */
object MedicineWatchNotifications {
    const val CHANNEL_ID = "medicine_watch"
    private const val NOTIFICATION_BASE = 900_000

    fun createChannel(context: Context) =
        registerChannel(context, CHANNEL_ID, R.string.channel_watch, NotificationManager.IMPORTANCE_HIGH, R.string.channel_watch_desc)

    fun show(context: Context, name: String, d: Dose) {
        if (!DeadlineReminders.canNotify(context)) return
        val n = notificationBuilder(
            context, CHANNEL_ID, context.getString(R.string.watch_title, name),
            context.getString(R.string.watch_text, d.medicine.name, hhmm(d.time)), openAppIntent(context),
        )
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        val id = NOTIFICATION_BASE + ((d.medicine.id * 1440 + d.time.hour * 60 + d.time.minute) % 90_000).toInt()
        postNotification(context, id, n)
    }
}
