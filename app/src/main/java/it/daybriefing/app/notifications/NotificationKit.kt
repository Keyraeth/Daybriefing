package it.daybriefing.app.notifications

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.MainActivity
import it.daybriefing.app.R
import it.daybriefing.app.widget.WidgetUpdates
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.TimeUnit

// Pezzi comuni a tutte le notifiche e gli allarmi dell'app.

/** Flag di tutti i PendingIntent dell'app. */
internal const val PENDING_FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

/** Margine concesso ad Android quando gli allarmi esatti non sono consentiti. */
internal const val WINDOW_MS = 10 * 60_000L

/** Dato in ingresso dei lavori lanciati a mano ("Controlla adesso", anteprima): ignorano il limite di uno al giorno. */
internal const val KEY_FORCE = "force"

/** Crea (o aggiorna) un canale di notifica. */
internal fun registerChannel(context: Context, id: String, name: Int, importance: Int, description: Int? = null) {
    val channel = NotificationChannel(id, context.getString(name), importance)
    if (description != null) channel.description = context.getString(description)
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
}

/** Tocco che apre l'app; con [shortcut] anche una scorciatoia ("money", "note:12"...) gestita da 'Oggi'. */
internal fun openAppIntent(context: Context, requestCode: Int = 0, shortcut: String? = null): PendingIntent =
    PendingIntent.getActivity(
        context,
        requestCode,
        Intent(context, MainActivity::class.java)
            .apply { if (shortcut != null) action = MainActivity.SHORTCUT_PREFIX + shortcut }
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PENDING_FLAGS,
    )

/** Base di quasi tutte le notifiche: icona, titolo, testo, tocco che apre [open]; sparisce quando la si tocca. */
internal fun notificationBuilder(
    context: Context,
    channelId: String,
    title: CharSequence,
    text: CharSequence?,
    open: PendingIntent,
    icon: Int = R.drawable.ic_notification,
): NotificationCompat.Builder = NotificationCompat.Builder(context, channelId)
    .setSmallIcon(icon)
    .setContentTitle(title)
    .setContentText(text)
    .setContentIntent(open)
    .setAutoCancel(true)

/** Mostra una notifica: chi chiama ha già controllato [DeadlineReminders.canNotify]. */
@SuppressLint("MissingPermission")
internal fun postNotification(context: Context, id: Int, notification: Notification, tag: String? = null) =
    NotificationManagerCompat.from(context).notify(tag, id, notification)

/** Toglie la notifica [tag]/[id]. */
internal fun cancelNotification(context: Context, tag: String, id: Int) = NotificationManagerCompat.from(context).cancel(tag, id)

/** Allarme al minuto esatto se l'utente lo consente ([MedicineAlarms.canBeExact]), altrimenti entro 10 minuti. */
internal fun setReminderAlarm(context: Context, am: AlarmManager, at: Long, pi: PendingIntent) {
    if (MedicineAlarms.canBeExact(context)) {
        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    } else {
        am.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW_MS, pi)
    }
}

/**
 * Lavoro breve di un ricevitore fuori dal thread principale: il ricevitore resta vivo finché non finisce, compreso
 * l'aggiornamento dei widget chiesto dal lavoro ([WidgetUpdates.settle]): dopo `finish` Android può fermare l'app.
 */
internal fun BroadcastReceiver.runAsync(context: Context, block: suspend (DaybriefingApp) -> Unit) {
    val app = context.applicationContext as DaybriefingApp
    val pending = goAsync()
    app.appScope.launch {
        try {
            block(app)
        } finally {
            WidgetUpdates.settle()
            pending.finish()
        }
    }
}

/**
 * Lavoro giornaliero all'orario scelto. [reschedule] = true quando l'utente cambia orario:
 * il vecchio lavoro viene sostituito. All'avvio dell'app si mantiene quello esistente.
 */
internal inline fun <reified W : CoroutineWorker> scheduleDaily(context: Context, name: String, hour: Int, minute: Int, reschedule: Boolean) {
    // Attesa calcolata con il fuso (prima con LocalDateTime: un'ora in più o in meno a cavallo del cambio dell'ora).
    val now = ZonedDateTime.now()
    val next = DailyTime.next(now, hour, minute)
    val request = PeriodicWorkRequestBuilder<W>(1, TimeUnit.DAYS)
        .setInitialDelay(Duration.between(now, next).toMinutes(), TimeUnit.MINUTES)
        .build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(
        name,
        if (reschedule) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE else ExistingPeriodicWorkPolicy.KEEP,
        request,
    )
}

/**
 * Riallinea il lavoro giornaliero [name] all'orario scelto: lo chiama il lavoro stesso alla fine del suo giro e
 * `Reschedule.after` (da `BootReceiver`) quando cambiano l'ora o il fuso. Un lavoro «ogni 24 ore» conta dal giro prima: col cambio dell'ora
 * legale l'avviso delle 9:00 arrivava alle 8:00 o alle 10:00 e ogni ritardo di Android si sommava ai successivi.
 * `UPDATE` non ferma il giro in corso; `setNextScheduleTimeOverride` vale per il giro successivo.
 */
internal inline fun <reified W : CoroutineWorker> realignDaily(context: Context, name: String, hour: Int, minute: Int) {
    val next = DailyTime.next(ZonedDateTime.now(), hour, minute)
    val request = PeriodicWorkRequestBuilder<W>(1, TimeUnit.DAYS)
        .setNextScheduleTimeOverride(next.toInstant().toEpochMilli())
        .build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.UPDATE, request)
}

/** Vincoli dei lavori che usano internet: partono solo con la rete e, con [batteryNotLow], non con la batteria scarica. */
internal fun networkConstraints(batteryNotLow: Boolean = false): Constraints =
    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(batteryNotLow).build()

/**
 * Lancia subito il lavoro [W] con [KEY_FORCE] (sostituisce un eventuale lancio precedente non ancora finito).
 * Restituisce l'id del lavoro, per chi vuole sapere quando finisce («Esegui ora» del backup).
 */
internal inline fun <reified W : CoroutineWorker> runForcedNow(context: Context, name: String): UUID {
    val request = OneTimeWorkRequestBuilder<W>().setInputData(workDataOf(KEY_FORCE to true)).build()
    WorkManager.getInstance(context).enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, request)
    return request.id
}
