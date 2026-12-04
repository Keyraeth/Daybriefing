package it.daybriefing.app.notifications

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import it.daybriefing.app.R
import it.daybriefing.app.data.parcels.ParcelStatus

/** Avviso "novità sulla spedizione": toccandolo si apre la spedizione nella scheda Spese. */
object ParcelAlerts {
    const val CHANNEL_ID = "parcels"

    fun createChannel(context: Context) =
        registerChannel(context, CHANNEL_ID, R.string.channel_parcels, NotificationManager.IMPORTANCE_DEFAULT)

    fun notify(context: Context, id: Long, name: String, status: ParcelStatus, event: String?) {
        if (!DeadlineReminders.canNotify(context)) return
        val notificationId = (4_000_000 + id).toInt()
        val title = context.getString(R.string.parcel_alert_title, name, context.getString(statusLabel(status)))
        val n = notificationBuilder(context, CHANNEL_ID, title, event, openAppIntent(context, notificationId, shortcut = "parcel:$id"))
            .apply { if (event != null) setStyle(NotificationCompat.BigTextStyle().bigText(event)) }
            .build()
        postNotification(context, notificationId, n)
    }

    /** Nome breve dello stato ("In consegna", "Consegnato"...), uguale nella scheda e nelle notifiche. */
    fun statusLabel(status: ParcelStatus): Int = when (status) {
        ParcelStatus.UNKNOWN -> R.string.parcel_status_unknown
        ParcelStatus.INFO -> R.string.parcel_status_info
        ParcelStatus.TRANSIT -> R.string.parcel_status_transit
        ParcelStatus.PICKUP -> R.string.parcel_status_pickup
        ParcelStatus.OUT_FOR_DELIVERY -> R.string.parcel_status_out
        ParcelStatus.DELIVERED -> R.string.parcel_status_delivered
        ParcelStatus.PROBLEM -> R.string.parcel_status_problem
    }
}
