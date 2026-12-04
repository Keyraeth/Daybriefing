package it.daybriefing.app.dashboard

import it.daybriefing.app.data.backup.RestoreReport
import it.daybriefing.app.data.db.DeadlineEntity
import it.daybriefing.app.data.deadlines.DoneResult
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.ui.Outcome
import java.time.LocalDateTime

/** Messaggi una tantum per la schermata (snackbar con "Annulla"). */
sealed interface DashboardEvent {
    /** [expenseId]: spesa registrata da un abbonamento pagato, da togliere con «Annulla». */
    data class DeadlineDone(val title: String, val result: DoneResult, val expenseId: Long? = null) : DashboardEvent
    data class DeadlineDeleted(val title: String, val previous: DeadlineEntity) : DashboardEvent
    data class AsNeededTaken(val medicine: Medicine, val at: LocalDateTime) : DashboardEvent
    /** Passata su una notizia: salvata ([alreadySaved] = lo era già, niente «Annulla»). */
    data class NewsSaved(val link: String, val alreadySaved: Boolean, val hiddenIds: List<Long>) : DashboardEvent
    /** Passata su una notizia: ignorata (tolta dagli elenchi), con i doppioni [ids]. */
    data class NewsHidden(val ids: List<Long>) : DashboardEvent
    /**
     * Esito di backup, ripristino o Drive: testo [text] con i suoi [args]; [toast] = come Toast, che si vede anche
     * durante la prima configurazione. Il lavoro gira nel ViewModel e il messaggio arriva da qui perché, con il blocco
     * dell'app, la schermata sparisce se si resta nel selettore dei file più del tempo di blocco (17/11/2026).
     * [missing]: dopo un ripristino, foto e note vocali non rimesse, aggiunte al testo (revisione, punto 85).
     * [quantity]: [text] è un plurale (`R.plurals`) per quel numero (revisione, punto 103).
     */
    data class BackupMessage(
        val text: Int, val args: List<Any> = emptyList(), val toast: Boolean = false, val missing: RestoreReport = RestoreReport(),
        val quantity: Int? = null,
    ) : DashboardEvent
    /**
     * Esito di un'operazione che non è il backup (resoconti di ciclo e medicine, importazione del ciclo e dei
     * compleanni da file), come striscia in basso. Prima passava da [BackupMessage] (consolidamento, capitolo 3).
     */
    data class Message(val outcome: Outcome) : DashboardEvent
    /** Compleanni importati da un file: [count] salvati, [skipped] righe non riconosciute. */
    data class BirthdaysImported(val count: Int, val skipped: Int) : DashboardEvent
}
