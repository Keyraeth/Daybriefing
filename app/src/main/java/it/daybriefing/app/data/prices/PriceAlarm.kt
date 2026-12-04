package it.daybriefing.app.data.prices

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import it.daybriefing.app.notifications.MedicineAlarms
import it.daybriefing.app.notifications.PENDING_FLAGS
import it.daybriefing.app.notifications.networkConstraints
import it.daybriefing.app.notifications.runAsync

/**
 * Sveglia dei prodotti prioritari (ogni 5 o 10 minuti, a scelta): WorkManager non scende sotto i 15 minuti, quindi
 * una sveglia di sistema fa partire il controllo e si riprogramma. Precisa solo se il telefono lo permette
 * ([MedicineAlarms.canBeExact]); con il telefono fermo a lungo Android la ritarda comunque (risparmio energetico).
 */
object PriceAlarm {
    internal const val REQUEST = 7300

    fun schedule(context: Context, minutes: Int) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val at = SystemClock.elapsedRealtime() + minutes * 60_000L
        val pi = pending(context)
        if (MedicineAlarms.canBeExact(context)) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(pending(context))
    }

    private fun pending(context: Context): PendingIntent =
        PendingIntent.getBroadcast(context, REQUEST, Intent(context, PriceAlarmReceiver::class.java), PENDING_FLAGS)
}

/** Alla sveglia: un controllo (solo con la rete) e la sveglia successiva. */
class PriceAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val request = OneTimeWorkRequestBuilder<PriceWorker>()
            .setConstraints(networkConstraints())
            .build()
        // KEEP: se il controllo precedente è ancora in corso non se ne aggiunge un altro.
        WorkManager.getInstance(context).enqueueUniqueWork(NOW_WORK, ExistingWorkPolicy.KEEP, request)
        runAsync(context) { it.container.prices.armAlarm() }
    }

    companion object {
        internal const val NOW_WORK = "prices_now"
    }
}
