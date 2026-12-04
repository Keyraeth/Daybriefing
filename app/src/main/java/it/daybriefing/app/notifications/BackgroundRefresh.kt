package it.daybriefing.app.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.AppContainer
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.data.settings.toSnapshot
import it.daybriefing.app.widget.WidgetUpdates
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Aggiornamento leggero in background, ogni 3 ore circa e solo con la rete:
 * notizie, meteo (ultima posizione nota, niente GPS in background) e widget.
 * Android decide il momento esatto per risparmiare batteria.
 */
object BackgroundRefresh {
    internal const val WORK = "background-refresh"

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<BackgroundRefreshWorker>(3, TimeUnit.HOURS, 30, TimeUnit.MINUTES)
            .setConstraints(networkConstraints(batteryNotLow = true))
            .setInitialDelay(1, TimeUnit.HOURS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }
}

/** Meteo fresco della prima città (ultima posizione nota, senza GPS in background), salvato per widget e notifiche. */
internal suspend fun refreshWeatherSnapshot(c: AppContainer) {
    val saved = c.cities.cities.first()
    val useGps = c.cities.useGps.first()
    if (saved.isEmpty() && !useGps) return
    runLogged("Meteo in background non riuscito") { c.weather.load(saved, useGps, inBackground = true) }
        .getOrNull()
        // Senza rete arriva la copia salvata su disco (stale): non va presentata a widget e riepilogo del mattino
        // come meteo di adesso. Resta quello salvato l'ultima volta, con la sua data.
        ?.takeIf { !it.stale }
        ?.cities?.firstOrNull()?.let { c.settings.saveWeatherSnapshot(it.toSnapshot()) }
}

class BackgroundRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val c = (applicationContext as DaybriefingApp).container
        refreshWeatherSnapshot(c)
        if (c.news.hasSources()) {
            runLogged("Notizie in background non riuscite") { c.news.refreshAll() }
        }
        WidgetUpdates.request(applicationContext)
        WidgetUpdates.settle()
        return Result.success()
    }
}
