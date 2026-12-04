package it.daybriefing.app.data.backup

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.R
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.data.settings.BackupDestination
import it.daybriefing.app.notifications.DeadlineReminders
import it.daybriefing.app.notifications.KEY_FORCE
import it.daybriefing.app.notifications.PENDING_FLAGS
import it.daybriefing.app.notifications.notificationBuilder
import it.daybriefing.app.notifications.openAppIntent
import it.daybriefing.app.notifications.postNotification
import it.daybriefing.app.notifications.registerChannel
import it.daybriefing.app.notifications.runForcedNow
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Backup secondo le scelte dell'utente: un controllo al giorno; quando è passato il periodo scelto
 * il backup si fa da solo (cartella o Google Drive) oppure arriva un promemoria per farlo.
 */
object AutoBackup {
    internal const val WORK = "auto-backup"
    internal const val NOW = "auto-backup-now"
    const val CHANNEL_ID = "backup"
    private const val NOTIFICATION_ID = 1003

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(2, TimeUnit.HOURS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** "Esegui ora": backup subito nella destinazione scelta. Restituisce l'id del lavoro, per sapere quando finisce. */
    fun runNow(context: Context): UUID = runForcedNow<AutoBackupWorker>(context, NOW)

    fun createChannel(context: Context) =
        registerChannel(context, CHANNEL_ID, R.string.channel_backup, NotificationManager.IMPORTANCE_DEFAULT)

    /** Promemoria: "È ora di fare il backup", con "Fallo ora" se una destinazione è già scelta. Il tocco apre il backup. */
    fun showReminder(context: Context, canRunNow: Boolean) {
        if (!DeadlineReminders.canNotify(context)) return
        val b = notificationBuilder(
            context, CHANNEL_ID,
            context.getString(R.string.backup_reminder_title), context.getString(R.string.backup_reminder_text),
            openAppIntent(context, NOTIFICATION_ID, shortcut = "backup"),
        )
        if (canRunNow) {
            val now = PendingIntent.getBroadcast(context, NOTIFICATION_ID, Intent(context, BackupNowReceiver::class.java), PENDING_FLAGS)
            b.addAction(0, context.getString(R.string.backup_now), now)
        }
        postNotification(context, NOTIFICATION_ID, b.build())
    }

    fun dismissReminder(context: Context) = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
}

/** "Esegui ora" dalla notifica di promemoria. */
class BackupNowReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AutoBackup.dismissReminder(context)
        AutoBackup.runNow(context)
    }
}

class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val c = (applicationContext as DaybriefingApp).container
        val prefs = c.settings.backupNow()
        val force = inputData.getBoolean(KEY_FORCE, false)
        val now = System.currentTimeMillis()

        if (!force && prefs.isReminderDue(now)) {
            AutoBackup.showReminder(applicationContext, prefs.hasDestination)
            c.settings.setBackupReminded(now)
            return Result.success()
        }
        if (!force && !prefs.isDue(now)) return Result.success()
        if (!prefs.hasDestination) return Result.success()

        // Il lavoro fermato da Android (annullamento) non è un backup non riuscito: prima lo diventava e le Impostazioni
        // dicevano «Ultimo backup non riuscito».
        val ok = runLogged("Backup automatico non riuscito") {
            when (prefs.destination) {
                BackupDestination.FOLDER -> c.backup.exportToFolder(checkNotNull(prefs.folderUri).toUri(), prefs.parts)
                BackupDestination.DRIVE -> {
                    // In background il consenso non si può chiedere: se è scaduto, lo si segnala nelle impostazioni.
                    val token = DriveBackup.silentToken(applicationContext) ?: error("Drive consent needed")
                    c.backup.exportToDrive(token, prefs.parts)
                }
            }
        }.isSuccess
        c.settings.setBackupResult(now, failed = !ok)
        return Result.success()
    }
}
