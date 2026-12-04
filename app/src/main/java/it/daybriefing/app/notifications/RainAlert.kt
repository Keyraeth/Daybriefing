package it.daybriefing.app.notifications

import android.app.NotificationManager
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import it.daybriefing.app.data.CacheAge
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.R
import it.daybriefing.app.data.ItalianAd
import kotlinx.coroutines.flow.first
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * "Pioggia in arrivo": ogni 15 minuti (il minimo concesso da Android) si guardano le precipitazioni dei prossimi
 * 60 minuti per la prima città. Se sta per piovere e adesso non piove, una notifica; poi silenzio per 3 ore.
 * Mai di notte (22-7). Spento di base: lo attiva l'utente.
 */
object RainAlert {
    const val CHANNEL_ID = "rain_soon"
    internal const val WORK = "rain_alert"
    private const val NOTIFICATION_ID = 7301
    private const val QUIET_MS = 3 * 60 * 60_000L

    fun createChannel(context: Context) =
        registerChannel(context, CHANNEL_ID, R.string.channel_rain, NotificationManager.IMPORTANCE_DEFAULT)

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<RainAlertWorker>(15, TimeUnit.MINUTES)
            .setConstraints(networkConstraints())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun cancel(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(WORK)

    fun isQuietHour(t: LocalTime): Boolean = t.hour >= 22 || t.hour < 7

    /**
     * Ancora nelle 3 ore di silenzio dopo l'ultimo avviso. Con `CacheAge.fresh`: un avviso salvato «nel futuro»
     * (orologio del telefono tornato indietro) non conta; prima non arrivava più nessun avviso finché l'orologio non
     * raggiungeva l'ora salvata (revisione, punto 98, stesso errore del punto 65).
     */
    internal fun paused(lastAt: Long, now: Long): Boolean = CacheAge.fresh(lastAt, now, QUIET_MS)

    internal suspend fun check(context: Context) {
        val c = (context.applicationContext as DaybriefingApp).container
        if (!c.settings.weatherExtras.first().rainAlert) return
        if (isQuietHour(LocalTime.now())) return
        if (paused(c.settings.rainAlertLast(), System.currentTimeMillis())) return
        if (!DeadlineReminders.canNotify(context)) return
        val (lat, lon, name) = c.weather.firstPlace(c.cities.cities.first(), c.cities.useGps.first()) ?: return
        val minutes = c.weather.rainSoonAt(lat, lon) ?: return
        val text = if (name.isBlank()) context.resources.getQuantityString(R.plurals.rain_soon_text_here, minutes, minutes) else ItalianAd.text(context.resources, context.resources.getQuantityString(R.plurals.rain_soon_text, minutes, name, minutes), name)
        val n = notificationBuilder(context, CHANNEL_ID, context.getString(R.string.rain_soon_title), text, openAppIntent(context, 5))
            .setTimeoutAfter(90 * 60_000L)
            .build()
        postNotification(context, NOTIFICATION_ID, n)
        c.settings.setRainAlertLast(System.currentTimeMillis())
    }
}

class RainAlertWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runLogged("Avviso di pioggia non controllato") { RainAlert.check(applicationContext) }
        return Result.success()
    }
}
