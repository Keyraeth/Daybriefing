package it.daybriefing.app.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.data.Coalescer
import it.daybriefing.app.data.runLogged
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/**
 * Aggiornamento dei widget sulla home: un modo solo (consolidamento del codice, capitolo 6, 24/11/2026).
 *
 * - Dopo un salvataggio che un widget mostra, chi salva chiama [request]: da 'Oggi' (l'osservatore di
 *   `DashboardViewModel`), dalle Spese, dalle Note, dalle notifiche, dai lavori in background.
 *   Le richieste di tutta l'app ravvicinate diventano **un** aggiornamento, un secondo dopo l'ultima, nell'ambito
 *   dell'app: uscire subito dall'app non lo perde (revisione, punto 69). Dal tocco su un widget (`now = true`)
 *   l'aggiornamento parte subito, come prima: chi tocca sta guardando il widget.
 * - Chi deve finire prima che Android fermi l'app (ricevitori con `runAsync`, l'azione del widget, i lavori in
 *   background, la lettura delle notifiche delle banche) chiama [settle] alla fine: aspetta che l'aggiornamento
 *   chiesto sia fatto.
 *
 * Prima: a mano e subito in alcuni posti, con un'attesa di un secondo in altri; con l'app aperta, una dose segnata
 * dalla notifica aggiornava i widget due volte (il ricevitore subito, 'Oggi' un secondo dopo).
 */
object WidgetUpdates {
    private const val WAIT_MS = 1_000L
    /** Un ricevitore non aspetta più di così (Android gli dà 10 secondi). */
    private const val SETTLE_MS = 5_000L

    @Volatile private var coalescer: Coalescer? = null

    private val _day = MutableStateFlow(LocalDate.now())

    /**
     * Il giorno che i widget mostrano, riletto a ogni aggiornamento ([refreshDay]). I widget lo osservano invece di
     * leggere la data una volta sola: una sessione di Glance resta aperta un po' dopo ogni aggiornamento, e un cambio di
     * data in quel momento (mezzanotte, ora spostata) ridisegnava il giorno vecchio (revisione, punto 64).
     */
    val day: StateFlow<LocalDate> = _day.asStateFlow()

    /** Rilegge la data dall'orologio; la usano l'aggiornamento dei widget e ogni widget che si apre. */
    fun refreshDay(): LocalDate = LocalDate.now().also { _day.value = it }

    private fun coalescer(context: Context): Coalescer = coalescer ?: synchronized(this) {
        coalescer ?: run {
            val app = context.applicationContext as DaybriefingApp
            Coalescer(app.appScope, WAIT_MS) { updateAllWidgets(app) }.also { coalescer = it }
        }
    }

    /** I dati di un widget sono cambiati: aggiornamento fra un secondo (subito con [now]), insieme alle altre richieste. */
    fun request(context: Context, now: Boolean = false) = coalescer(context).request(if (now) 0 else WAIT_MS)

    /** Aspetta che gli aggiornamenti chiesti fin qui siano fatti (al massimo 5 secondi). */
    suspend fun settle() {
        coalescer?.settle(SETTLE_MS)
    }

    private suspend fun updateAllWidgets(context: Context) {
        refreshDay()
        listOf(DaybriefingWidget(), MedicineWidget(), MoneyWidget(), DeadlinesWidget(), PinnedNoteWidget())
            .forEach { runLogged("Widget non aggiornato") { it.updateAll(context) } }
    }
}
