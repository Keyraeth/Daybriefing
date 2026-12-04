package it.daybriefing.app.notifications

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.R
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.model.onTheHour
import it.daybriefing.app.data.settings.WeatherSnapshot
import it.daybriefing.app.model.Birthday
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.Dose
import it.daybriefing.app.model.formatTemp
import it.daybriefing.app.ordering.Urgency
import it.daybriefing.app.widget.WidgetUpdates
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Notifica del buongiorno: ogni mattina, all'orario scelto, un riepilogo del giorno.
 * È spenta di base e si attiva dalla prima configurazione o dalle impostazioni.
 */
object MorningBrief {

    const val CHANNEL_ID = "morning"
    internal const val WORK = "morning-brief"
    internal const val NOW_WORK = "morning-brief-now"
    private const val NOTIFICATION_ID = 1002

    fun createChannel(context: Context) =
        registerChannel(context, CHANNEL_ID, R.string.channel_morning, NotificationManager.IMPORTANCE_DEFAULT, R.string.channel_morning_desc)

    fun schedule(context: Context, hour: Int, minute: Int, reschedule: Boolean = false) =
        scheduleDaily<MorningBriefWorker>(context, WORK, hour, minute, reschedule)

    /** Prossimo riepilogo all'orario scelto (a fine giro e al cambio d'ora o di fuso): [realignDaily]. */
    fun realign(context: Context, hour: Int, minute: Int) =
        realignDaily<MorningBriefWorker>(context, WORK, hour, minute)

    fun cancel(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(WORK)

    /** Buongiorno all'ora scelta (lavoro rifatto), oppure nessuno: dalle impostazioni e dopo un ripristino. */
    fun apply(context: Context, on: Boolean, hour: Int, minute: Int) {
        if (on) schedule(context, hour, minute, reschedule = true) else cancel(context)
    }

    /** "Mostra un'anteprima" dalle impostazioni o dalla prima configurazione. */
    fun runNow(context: Context) = runForcedNow<MorningBriefWorker>(context, NOW_WORK)

    /** Le righe del riepilogo, in ordine: meteo, scadenze, compleanni, medicine, attività, notizie. */
    fun lines(
        context: Context,
        today: LocalDate,
        weather: WeatherSnapshot?,
        deadlines: List<Deadline>,
        birthdays: List<Birthday>,
        doses: List<Dose>,
        tasksTodo: Int,
        newArticles: Int,
        fahrenheit: Boolean = false,
    ): List<String> {
        val out = mutableListOf<String>()
        weather?.let { w ->
            val rain = when {
                w.rainingNow -> context.getString(R.string.summary_raining_now)
                w.rainHour != null -> context.getString(R.string.summary_rain_at, onTheHour(w.rainHour))
                else -> context.getString(R.string.summary_no_rain)
            }
            val alert = when (w.alert) {
                "RED" -> context.getString(R.string.alert_level_red)
                "ORANGE" -> context.getString(R.string.alert_level_orange)
                "YELLOW" -> context.getString(R.string.alert_level_yellow)
                else -> null
            }
            val city = w.city.ifBlank { context.getString(R.string.weather_current_location) }
            out += listOfNotNull("$city " + formatTemp(w.temp, fahrenheit), rain, alert).joinToString(" · ")
        }
        if (deadlines.isNotEmpty()) {
            val items = deadlines.take(2).joinToString(", ") { d ->
                val days = ChronoUnit.DAYS.between(today, d.dueDate).toInt()
                val whenText = when {
                    // Come DeadlinesCard e il widget: «scaduta ieri» solo per ieri (revisione 111).
                    days < -1 -> context.resources.getQuantityString(R.plurals.due_overdue_days, -days, -days)
                    days == -1 -> context.getString(R.string.due_overdue_yesterday)
                    days == 0 -> context.getString(R.string.due_today)
                    days == 1 -> context.getString(R.string.due_tomorrow)
                    else -> context.resources.getQuantityString(R.plurals.due_in_days, days, days)
                }.lowercase(Locale.getDefault())
                "${d.title} ($whenText)"
            }
            val more = if (deadlines.size > 2) " " + context.getString(R.string.widget_more, deadlines.size - 2) else ""
            out += context.getString(R.string.morning_deadlines, items + more)
        }
        birthdays.filter { it.daysUntil(today) == 0 }.takeIf { it.isNotEmpty() }?.let { list ->
            out += context.getString(R.string.morning_birthdays, list.joinToString(", ") { it.name })
        }
        if (doses.isNotEmpty()) {
            val t = hhmm(doses.first().time)
            out += if (doses.size == 1) context.getString(R.string.morning_dose_one, t)
            else context.resources.getQuantityString(R.plurals.morning_doses, doses.size, doses.size, t)
        }
        if (tasksTodo > 0) out += context.getString(R.string.morning_tasks, tasksTodo)
        if (newArticles > 0) out += context.resources.getQuantityString(R.plurals.summary_news, newArticles, newArticles)
        return out
    }

    fun show(context: Context, lines: List<String>, today: LocalDate) {
        if (!DeadlineReminders.canNotify(context)) return
        val title = context.getString(
            R.string.morning_title,
            today.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault())),
        )
        val body = lines.ifEmpty { listOf(context.getString(R.string.widget_all_good)) }
        val n = notificationBuilder(context, CHANNEL_ID, title, body.first(), openAppIntent(context, 2))
            .setStyle(NotificationCompat.InboxStyle().also { s -> body.forEach { s.addLine(it) } })
            .build()
        postNotification(context, NOTIFICATION_ID, n)
    }
}

class MorningBriefWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val c = (applicationContext as DaybriefingApp).container
        val force = inputData.getBoolean(KEY_FORCE, false)
        val today = LocalDate.now()
        val morning = c.settings.morningNow()
        if (!force) {
            if (!morning.enabled) return Result.success()
            if (c.settings.morningLastRun() == today.toEpochDay()) {
                MorningBrief.realign(applicationContext, morning.hour, morning.minute)
                return Result.success()
            }
        }

        // Meteo fresco e notizie aggiornate.
        refreshWeatherSnapshot(c)
        runLogged("Notizie del buongiorno non aggiornate") { c.news.refreshAll() }

        val weather = c.settings.weatherSnapshot()?.takeIf { it.epochDay == today.toEpochDay() }
        val deadlines = Urgency.visibleDeadlines(c.deadlines.activeNow(), today)
        val birthdays = runLogged("Compleanni del buongiorno non letti") { c.birthdays.upcoming(today) }.getOrDefault(emptyList())
        val doses = c.medicines.dosesOn(today).first().filterNot { it.taken }
        val tasksTodo = c.tasks.tasksOn(today).first().count { !it.done }
        val unread = if (c.news.hasSources()) c.news.unreadCount() else 0

        MorningBrief.show(
            applicationContext,
            MorningBrief.lines(applicationContext, today, weather, deadlines, birthdays, doses, tasksTodo, unread, c.settings.appearanceNow().tempUnit.isFahrenheit()),
            today,
        )
        if (!force) {
            c.settings.setMorningLastRun(today.toEpochDay())
            MorningBrief.realign(applicationContext, morning.hour, morning.minute)
        }
        WidgetUpdates.request(applicationContext)
        WidgetUpdates.settle()
        return Result.success()
    }
}
