package it.daybriefing.app.data.money

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.widget.WidgetUpdates
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Legge le notifiche SOLO delle app scelte dall'utente, cerca un importo accanto a un simbolo di valuta
 * e salva la spesa. Il testo della notifica non viene salvato né inviato: si tiene solo importo, valuta,
 * nome dell'app e ora. Le notifiche delle altre app vengono ignorate subito.
 */
class MoneyListenerService : NotificationListenerService() {

    /** Scelte dell'utente tenute in memoria: ogni notifica del telefono passa di qui, va scartata subito se non serve. */
    @Volatile private var prefs: MoneyPrefs? = null
    private var watch: Job? = null

    override fun onListenerConnected() {
        connected.value = true
        val app = applicationContext as? DaybriefingApp ?: return
        watch?.cancel()
        watch = app.appScope.launch { app.container.money.prefs.collect { prefs = it } }
    }

    override fun onListenerDisconnected() {
        connected.value = false
        watch?.cancel()
        watch = null
    }

    override fun onDestroy() {
        connected.value = false
        watch?.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val cached = prefs
        // App non scelta: nessun lavoro (niente lettura del testo, niente coroutine).
        if (cached != null && sbn.packageName !in cached.apps) return
        val n = sbn.notification ?: return
        // I riepiloghi di gruppo ripetono le notifiche singole.
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val app = applicationContext as? DaybriefingApp ?: return
        val pkg = sbn.packageName
        val extras = n.extras
        val text = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT)
            .mapNotNull { extras.getCharSequence(it)?.toString() }
            .distinct()
            .joinToString("\n")
        // Ora del pagamento: quella scritta nella notifica ("when"), che resta uguale se l'app la ripubblica
        // dopo un riavvio; altrimenti l'ora di arrivo.
        val postTime = n.`when`.takeIf { it > 0 && it <= System.currentTimeMillis() + 60_000 } ?: sbn.postTime
        app.appScope.launch {
            val money = app.container.money
            val p = cached ?: money.prefs.first()
            if (pkg !in p.apps) return@launch
            val amount = MoneyParser.find(text, p.symbols) ?: return@launch
            val label = MoneyApps.label(this@MoneyListenerService, pkg)
            // La categoria si sceglie adesso con le regole (es. "Esselunga" → Spesa); il testo poi si scarta.
            val category = if (p.rules.isNotEmpty()) MoneyRules.match(app.container.money.activeRules(p.rules), text, label) else null
            if (money.addAuto(amount, label, postTime, MoneyParser.looksLikeIncome(text), category)) {
                // Avvisi del budget e widget «Spese del mese» con la spesa nuova (revisione, parte 3 punto 13), come
                // per una spesa scritta a mano; l'aggiornamento si aspetta (Android può fermare l'app dopo).
                MoneyActions.afterSpending(app)
                WidgetUpdates.settle()
            }
        }
    }

    companion object {
        /**
         * Android ha collegato la lettura in questo processo. Accesso concesso ma lettura non collegata = ferma: su
         * Android 8 succede dopo un aggiornamento dell'app e solo il riavvio del telefono la sblocca (revisione,
         * punto 72); la scheda Spese lo dice (scelta dell'utente del 21/11/2026).
         */
        val connected = MutableStateFlow(false)

        fun isEnabled(context: Context): Boolean =
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

        /** Apre le impostazioni di sistema dove l'utente concede (o toglie) l'accesso alle notifiche. */
        fun settingsIntent(context: Context): Intent =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(
                        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        ComponentName(context, MoneyListenerService::class.java).flattenToString(),
                    )
            } else {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            }
    }
}

/** Un'app installata che l'utente può scegliere. */
data class InstalledApp(val packageName: String, val label: String, val icon: Drawable?, val suggested: Boolean)

object MoneyApps {
    /** Banche, carte e pagamenti: proposte per prime. */
    private val hints = Regex(
        """(bank|banca|banco|pay|wallet|revolut|paypal|satispay|n26|intesa|unicredit|fineco|poste|bbva|hype|credit|crédit|\bing\b|mediolanum|bper|widiba|amex|american express|nexi|mooney|buddybank|illimity|bancoposta|sella|carige|monzo|wise|klarna|scalapay|vivid|lydia|bunq|santander|sparkasse|chase|visa|mastercard|cash)""",
        RegexOption.IGNORE_CASE,
    )

    fun label(context: Context, pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /** App con un'icona nel menu del telefono (le uniche che l'utente riconosce). */
    fun installed(context: Context): List<InstalledApp> {
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val list = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(launcher, PackageManager.ResolveInfoFlags.of(0))
        } else {
            pm.queryIntentActivities(launcher, 0)
        }
        return list.map { it.activityInfo.packageName }
            .distinct()
            .filter { it != context.packageName }
            .map { pkg ->
                val label = label(context, pkg)
                InstalledApp(pkg, label, runCatching { pm.getApplicationIcon(pkg) }.getOrNull(), hints.containsMatchIn("$label $pkg"))
            }
            .plus(testApp(context))
            .sortedWith(compareByDescending<InstalledApp> { it.suggested }.thenBy { it.label.lowercase() })
    }

    /** Solo nelle versioni di prova: la shell di Android, che può inviare notifiche finte per provare la lettura. */
    private fun testApp(context: Context): List<InstalledApp> =
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            listOf(InstalledApp("com.android.shell", "Shell (test)", null, suggested = false))
        } else {
            emptyList()
        }
}
