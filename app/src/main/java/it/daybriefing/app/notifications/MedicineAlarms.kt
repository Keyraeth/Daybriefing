package it.daybriefing.app.notifications

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.R
import it.daybriefing.app.model.Clock
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.model.minuteOfDayToTime
import it.daybriefing.app.widget.WidgetUpdates
import it.daybriefing.app.model.toMinuteOfDay
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.data.medicines.MedicineActions
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Promemoria delle medicine all'orario di ogni dose.
 * - Con il permesso "sveglie e promemoria" l'avviso arriva al minuto esatto;
 *   senza, Android lo consegna entro una finestra di 10 minuti.
 * - Ogni allarme, quando suona, programma quello del giorno dopo.
 * - Se la dose è già stata segnata come presa, non disturba.
 */
object MedicineAlarms {

    const val CHANNEL_ID = "medicines"
    internal const val ACTION_FIRE = "it.daybriefing.app.MEDICINE_ALARM"
    const val ACTION_TAKEN = "it.daybriefing.app.MEDICINE_TAKEN"
    /** 30 minuti prima della dose: conto alla rovescia (Live Update, Android 16). */
    const val ACTION_PRE = "it.daybriefing.app.MEDICINE_PRE"
    private const val LIVE_LEAD_MINUTES = 30L
    private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
    const val EXTRA_ID = "medicineId"
    const val EXTRA_MINUTE = "minuteOfDay"
    /** Giorno della dose (epochDay): per una dose dopo mezzanotte il conto alla rovescia parte il giorno prima. */
    const val EXTRA_DAY = "epochDay"
    private const val STOCK_NOTIFICATION_BASE = 500_000
    /** Etichetta delle notifiche delle dosi: i loro numeri non si scontrano con quelli delle altre notifiche. */
    private const val TAG = "dose"

    fun createChannel(context: Context) =
        registerChannel(context, CHANNEL_ID, R.string.channel_medicines, NotificationManager.IMPORTANCE_HIGH, R.string.channel_medicines_desc)

    /** Il permesso per gli allarmi esatti esiste da Android 12; prima sono sempre consentiti. */
    fun canBeExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** Prossimo momento in cui suonare per questa dose (oggi se non è ancora passato, altrimenti il primo giorno previsto). */
    fun nextTrigger(m: Medicine, time: LocalTime, now: ZonedDateTime): ZonedDateTime? {
        for (offset in 0L..31L) { // "ogni N giorni" può arrivare a una volta al mese
            val date = now.toLocalDate().plusDays(offset)
            val at = date.atTime(time).atZone(now.zone)
            if (at.isAfter(now) && m.isScheduledOn(date)) return at
        }
        return null
    }

    /** Live Updates esistono da Android 16 (API 36). */
    fun liveUpdatesSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA

    suspend fun schedule(context: Context, m: Medicine) {
        val app = context.applicationContext as DaybriefingApp
        val live = liveUpdatesSupported() && app.container.settings.liveUpdates.first()
        val am = context.getSystemService(AlarmManager::class.java)
        val now = ZonedDateTime.now()
        m.times.forEach { t ->
            cancelAlarms(context, am, m.id, t)
            if (!m.remind || m.asNeeded) return@forEach
            val next = nextTrigger(m, t, now) ?: return@forEach
            val day = next.toLocalDate()
            setReminderAlarm(context, am, next.toInstant().toEpochMilli(), receiverIntent(context, m.id, t, ACTION_FIRE, day))
            if (live) {
                val preAt = next.minusMinutes(LIVE_LEAD_MINUTES)
                if (preAt.isAfter(now)) {
                    setReminderAlarm(context, am, preAt.toInstant().toEpochMilli(), receiverIntent(context, m.id, t, ACTION_PRE, day))
                } else if (!app.container.medicines.isTaken(m.id, day, t)) {
                    // Siamo già dentro la mezz'ora prima della dose: il conto alla rovescia parte subito.
                    showLiveUpdate(context, m, t, next.toInstant().toEpochMilli())
                }
            }
        }
    }

    fun cancel(context: Context, m: Medicine) = cancel(context, m.id, m.times)

    /** Spegne allarmi e notifiche di alcuni orari di una medicina. */
    fun cancel(context: Context, id: Long, times: List<LocalTime>) {
        val am = context.getSystemService(AlarmManager::class.java)
        times.forEach {
            cancelAlarms(context, am, id, it)
            dismissNotification(context, id, it)
        }
    }

    /**
     * Orari della versione salvata prima ([before]) i cui allarmi vanno spenti dopo un salvataggio: tutti se è nata una
     * terapia nuova (id nuovo, cambio di piano con storico) o la medicina non c'è più, altrimenti quelli tolti.
     * [schedule] riprogramma solo gli orari attuali: prima un orario cambiato senza storico (stesso id) lasciava
     * programmata la sveglia di quello vecchio (revisione, punto 92).
     */
    fun timesToTurnOff(before: Medicine, after: Medicine?): List<LocalTime> =
        if (after == null || after.id != before.id) before.times else before.times - after.times.toSet()

    private fun cancelAlarms(context: Context, am: AlarmManager, id: Long, time: LocalTime) {
        am.cancel(receiverIntent(context, id, time, ACTION_FIRE))
        am.cancel(receiverIntent(context, id, time, ACTION_PRE))
    }

    suspend fun rescheduleAll(context: Context) {
        val app = context.applicationContext as DaybriefingApp
        app.container.medicines.allNow().forEach { schedule(context, it) }
    }

    fun dismissNotification(context: Context, medicineId: Long, time: LocalTime) {
        val id = notificationId(medicineId, time)
        cancelNotification(context, TAG, id)
    }

    /** Promemoria e conto alla rovescia di una dose (stesso numero: il secondo sostituisce il primo). */
    private fun postDose(context: Context, medicineId: Long, time: LocalTime, n: Notification) {
        val id = notificationId(medicineId, time)
        postNotification(context, id, n, tag = TAG)
    }

    /** Numero di una dose; è anche il numero dei suoi allarmi. Senza [TAG] coinciderebbe con budget, prezzi, pioggia... */
    internal fun notificationId(id: Long, time: LocalTime) = (id * 1440 + time.toMinuteOfDay()).toInt()

    /** Allarme della dose, conto alla rovescia o "Presa": stesso ricevitore, distinti dall'azione. */
    private fun receiverIntent(context: Context, id: Long, time: LocalTime, action: String, date: LocalDate? = null): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            notificationId(id, time),
            Intent(context, MedicineAlarmReceiver::class.java)
                .setAction(action)
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_MINUTE, time.toMinuteOfDay())
                .apply { if (date != null) putExtra(EXTRA_DAY, date.toEpochDay()) },
            PENDING_FLAGS,
        )

    /**
     * Live Update (Android 16): notifica "in corso" promossa in cima, con conto alla rovescia fino alla dose
     * e pulsante "Presa". All'orario della dose viene sostituita dal promemoria normale.
     */
    fun showLiveUpdate(context: Context, m: Medicine, time: LocalTime, doseAtMillis: Long) {
        if (!liveUpdatesSupported() || !DeadlineReminders.canNotify(context)) return
        val at = hhmm(time)
        val day = Instant.ofEpochMilli(doseAtMillis).atZone(ZoneId.systemDefault()).toLocalDate()
        val taken = receiverIntent(context, m.id, time, ACTION_TAKEN, day)
        val icon = Icon.createWithResource(context, R.drawable.ic_notification_medicine)
        val n = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(icon)
            .setContentTitle(context.getString(R.string.widget_next_dose, m.name, at))
            .setContentText(m.dose.ifBlank { context.getString(R.string.medicine_default_dose) })
            .setOngoing(true)
            .setOnlyAlertOnce(true) // riprogrammando (es. all'avvio dell'app) non deve suonare di nuovo
            // Richiesta di "promozione" a Live Update (Notification.EXTRA_REQUEST_PROMOTED_ONGOING).
            .addExtras(Bundle().apply { putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true) })
            .setShortCriticalText(at)
            .setWhen(doseAtMillis)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setContentIntent(openAppIntent(context))
            .addAction(Notification.Action.Builder(icon, context.getString(R.string.notif_medicine_taken), taken).build())
            .build()
        postDose(context, m.id, time, n)
    }

    /** Dopo una presa: se la scorta è scesa sotto la soglia, un avviso (una volta sola finché non si ricarica). */
    suspend fun checkStock(context: Context, medicineId: Long) {
        val app = context.applicationContext as DaybriefingApp
        val m = app.container.medicines.takeStockAlert(medicineId) ?: return
        if (!DeadlineReminders.canNotify(context)) return
        val days = m.daysOfStock()
        val text = if (days != null) {
            (m.pillsLeft ?: 0).let { n -> context.getString(R.string.notif_stock_days, context.resources.getQuantityString(R.plurals.notif_stock_pills, n, n), context.resources.getQuantityString(R.plurals.med_stock_about_days, days, days)) }
        } else {
            (m.pillsLeft ?: 0).let { n -> context.resources.getQuantityString(R.plurals.medicine_low_stock, n, n) }
        }
        val n = notificationBuilder(
            context, CHANNEL_ID, context.getString(R.string.notif_stock_title, m.name), text, openAppIntent(context),
            icon = R.drawable.ic_notification_medicine,
        )
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        postNotification(context, STOCK_NOTIFICATION_BASE + m.id.toInt(), n)
    }

    fun showReminder(context: Context, m: Medicine, time: LocalTime, day: LocalDate = LocalDate.now()) {
        if (!DeadlineReminders.canNotify(context)) return
        val text = buildString {
            append(m.dose.ifBlank { context.getString(R.string.medicine_default_dose) })
            append(" · ")
            append(hhmm(time))
            if (m.lowStock) {
                append("\n")
                append((m.pillsLeft ?: 0).let { n -> context.resources.getQuantityString(R.plurals.medicine_low_stock, n, n) })
            }
        }
        val n = notificationBuilder(
            context, CHANNEL_ID, context.getString(R.string.notif_medicine_title, m.name), text.lineSequence().first(),
            openAppIntent(context), icon = R.drawable.ic_notification_medicine,
        )
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, context.getString(R.string.notif_medicine_taken), receiverIntent(context, m.id, time, ACTION_TAKEN, day))
            .build()
        postDose(context, m.id, time, n)
    }
}

/** Riceve sia l'allarme della dose sia il tocco su "Presa" nella notifica. */
class MedicineAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(MedicineAlarms.EXTRA_ID, -1)
        val minute = intent.getIntExtra(MedicineAlarms.EXTRA_MINUTE, -1)
        if (id < 0 || minute < 0) return
        val time = minuteOfDayToTime(minute)
        val day = if (intent.hasExtra(MedicineAlarms.EXTRA_DAY)) LocalDate.ofEpochDay(intent.getLongExtra(MedicineAlarms.EXTRA_DAY, 0)) else LocalDate.now()
        runAsync(context) { app ->
            val repo = app.container.medicines
            val m = repo.get(id)
            when (intent.action) {
                MedicineAlarms.ACTION_PRE -> {
                    if (m != null && m.remind && time in m.times && !repo.isTaken(id, day, time)) {
                        val at = day.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        MedicineAlarms.showLiveUpdate(context, m, time, at)
                    }
                }
                // «Presa» dalla notifica o dal conto alla rovescia: come da 'Oggi' (il widget mostra la prossima dose).
                MedicineAlarms.ACTION_TAKEN -> MedicineActions.markTaken(context, id, day, time)
                else -> {
                    // La medicina può essere stata cambiata o eliminata: in quel caso l'allarme si spegne da solo.
                    if (m != null && m.remind && time in m.times) {
                        if (!repo.isTaken(id, day, time)) MedicineAlarms.showReminder(context, m, time, day)
                        MedicineAlarms.schedule(context, m) // programma la prossima dose
                    }
                }
            }
        }
    }
}

/**
 * Dopo un riavvio del telefono gli allarmi vanno riprogrammati. Lo stesso quando cambia il fuso orario o l'ora del
 * telefono (un viaggio): gli allarmi sono istanti fissi calcolati col fuso di prima, e la dose delle 08:00 suonava
 * all'ora del paese di partenza. Cosa si rifà in ogni caso: [Reschedule] e [reschedulePlan].
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val cause = when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> RescheduleCause.PHONE_RESTART
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> RescheduleCause.EXACT_ALARMS_PERMISSION
            Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED -> RescheduleCause.CLOCK_CHANGED
            else -> return
        }
        // Android manda TIME_SET anche quando si passa tra 12 e 24 ore nel telefono: con «Ora: Automatica» le ore
        // dell'app e dei widget seguono subito (orologio a 12 ore, 25/11/2026).
        if (cause == RescheduleCause.CLOCK_CHANGED) {
            Clock.refreshPhone()
            WidgetUpdates.request(context)
        }
        runAsync(context) { Reschedule.after(context, cause) }
    }
}
