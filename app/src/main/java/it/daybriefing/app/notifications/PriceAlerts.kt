package it.daybriefing.app.notifications

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import it.daybriefing.app.R
import it.daybriefing.app.data.money.Currencies

/** Avviso "prezzo sceso" di un articolo seguito: toccandolo si apre la pagina del prodotto (o l'app del negozio). */
object PriceAlerts {
    const val CHANNEL_ID = "prices"

    fun createChannel(context: Context) =
        registerChannel(context, CHANNEL_ID, R.string.channel_prices, NotificationManager.IMPORTANCE_DEFAULT)

    fun notify(context: Context, id: Long, title: String, store: String, url: String, before: Long?, now: Long, currency: String, target: Long?) {
        if (!DeadlineReminders.canNotify(context)) return
        val notificationId = (9000 + id).toInt()
        val open = PendingIntent.getActivity(
            context, notificationId,
            Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PENDING_FLAGS,
        )
        val price = Currencies.format(now, currency)
        val text = when {
            before != null && before > now -> context.getString(R.string.price_alert_was, price, Currencies.format(before, currency), store)
            target != null -> context.getString(R.string.price_alert_target, price, Currencies.format(target, currency), store)
            else -> "$price · $store"
        }
        val n = notificationBuilder(context, CHANNEL_ID, context.getString(R.string.price_alert_title, title), text, open)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .build()
        postNotification(context, notificationId, n)
    }
}
